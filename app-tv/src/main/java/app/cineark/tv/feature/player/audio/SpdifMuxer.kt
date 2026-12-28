package app.cineark.tv.feature.player.audio

import app.cineark.tv.feature.player.PlayerDiagnosticLogger
import java.io.ByteArrayOutputStream

/** 纯 Kotlin 抽象接口，便于 JVM 单测替换原生 `libcineark_spdif.so`。 */
internal interface Iec61937Packetizer : AutoCloseable {
    /** 返回 null 表示封装错误；返回空数组表示正在缓冲（TrueHD MAT 2.0 每 24 AU 输出一帧）。 */
    fun writePacket(input: ByteArray, offset: Int, length: Int): ByteArray?
    fun reset(): Boolean
}

/** 原生 FFmpeg `spdif` 复用器桥接抽象，使 [SpdifMuxer] 分包与 TrueHD 同步逻辑可在 JVM 单元测试中直接验证。 */
internal interface SpdifNativeBridge {
    fun writePacket(input: ByteArray, offset: Int, length: Int): ByteArray?
    fun reset(): Boolean
    fun destroy()
}

/**
 * FFmpeg `spdif` 复用器 JNI 封装桥接。
 * 若 APK 未打包 `libcineark_spdif.so`，[isNativeAvailable] 返回 false 并由上层安全降级。
 */
internal class SpdifMuxer internal constructor(
    private val bridge: SpdifNativeBridge,
    private val spec: Iec61937StreamSpec,
) : Iec61937Packetizer {
    private val lock = Any()
    private var closed = false
    private var loggedWriteError = false
    private var awaitingTrueHdMajorSync = spec.splitTrueHdAccessUnits
    private var skippedPreSyncTrueHdAus = 0

    override fun writePacket(input: ByteArray, offset: Int, length: Int): ByteArray? = synchronized(lock) {
        if (closed || offset < 0 || length <= 0 || offset > input.size || length > input.size - offset) {
            return null
        }
        if (!spec.splitTrueHdAccessUnits) {
            val out = bridge.writePacket(input, offset, length)
            if (out == null && !loggedWriteError) {
                loggedWriteError = true
                PlayerDiagnosticLogger.w(
                    PlayerDiagnosticLogger.TAG_AUDIO,
                    "SpdifMuxer writePacket failed: codec=${spec.codecId} len=$length",
                )
            }
            return out
        }
        var singleChunk: ByteArray? = null
        var merged: ByteArrayOutputStream? = null
        var failed = false
        Iec61937FormatResolver.forEachTrueHdAccessUnit(input, offset, length) { auOffset, auLen ->
            if (failed) return@forEachTrueHdAccessUnit
            if (awaitingTrueHdMajorSync) {
                if (!Iec61937FormatResolver.isTrueHdMajorSyncAccessUnit(input, auOffset, auLen)) {
                    skippedPreSyncTrueHdAus += 1
                    if (skippedPreSyncTrueHdAus > MAX_PRE_SYNC_TRUEHD_AUS) {
                        failed = true
                        if (!loggedWriteError) {
                            loggedWriteError = true
                            PlayerDiagnosticLogger.w(
                                PlayerDiagnosticLogger.TAG_AUDIO,
                                "SpdifMuxer exceeded $MAX_PRE_SYNC_TRUEHD_AUS pre-sync TrueHD AUs without major sync (lastAuLen=$auLen)",
                            )
                        }
                    }
                    return@forEachTrueHdAccessUnit
                }
                awaitingTrueHdMajorSync = false
                if (skippedPreSyncTrueHdAus > 0) {
                    PlayerDiagnosticLogger.i(
                        PlayerDiagnosticLogger.TAG_AUDIO,
                        "SpdifMuxer aligned TrueHD major sync after skipping $skippedPreSyncTrueHdAus pre-sync AUs (auLen=$auLen)",
                    )
                    skippedPreSyncTrueHdAus = 0
                }
            }
            val chunk = bridge.writePacket(input, auOffset, auLen)
            if (chunk == null) {
                failed = true
                if (!loggedWriteError) {
                    loggedWriteError = true
                    PlayerDiagnosticLogger.w(
                        PlayerDiagnosticLogger.TAG_AUDIO,
                        "SpdifMuxer writePacket failed: codec=${spec.codecId} auLen=$auLen",
                    )
                }
                return@forEachTrueHdAccessUnit
            }
            if (chunk.isNotEmpty()) {
                when {
                    merged != null -> merged!!.write(chunk)
                    singleChunk == null -> singleChunk = chunk
                    else -> {
                        merged = ByteArrayOutputStream(singleChunk!!.size + chunk.size).apply {
                            write(singleChunk!!)
                            write(chunk)
                        }
                        singleChunk = null
                    }
                }
            }
        }
        return when {
            failed -> null
            merged != null -> merged!!.toByteArray()
            singleChunk != null -> singleChunk
            else -> EMPTY_BYTES
        }
    }

    override fun reset(): Boolean = synchronized(lock) {
        loggedWriteError = false
        awaitingTrueHdMajorSync = spec.splitTrueHdAccessUnits
        skippedPreSyncTrueHdAus = 0
        if (closed) false else bridge.reset()
    }

    override fun close() = synchronized(lock) {
        if (!closed) {
            closed = true
            bridge.destroy()
        }
    }

    private class JniSpdifNativeBridge(
        private var handle: Long,
    ) : SpdifNativeBridge {
        override fun writePacket(input: ByteArray, offset: Int, length: Int): ByteArray? {
            val h = handle
            return if (h == 0L) null else nativeWritePacket(h, input, offset, length)
        }

        override fun reset(): Boolean {
            val h = handle
            return if (h == 0L) false else nativeReset(h)
        }

        override fun destroy() {
            val h = handle
            if (h != 0L) {
                handle = 0L
                nativeDestroy(h)
            }
        }
    }

    companion object {
        private val EMPTY_BYTES = ByteArray(0)
        internal const val MAX_PRE_SYNC_TRUEHD_AUS = 1024

        val isNativeAvailable: Boolean by lazy {
            try {
                System.loadLibrary("cineark_spdif")
                PlayerDiagnosticLogger.i(PlayerDiagnosticLogger.TAG_AUDIO, "Loaded libcineark_spdif.so")
                true
            } catch (t: Throwable) {
                PlayerDiagnosticLogger.w(
                    PlayerDiagnosticLogger.TAG_AUDIO,
                    "libcineark_spdif.so unavailable",
                    t,
                )
                false
            }
        }

        fun create(spec: Iec61937StreamSpec): SpdifMuxer? {
            if (!isNativeAvailable) return null
            val handle = try {
                nativeCreate(
                    codecId = spec.codecId.nativeId,
                    sampleRate = spec.sourceSampleRate,
                    channelCount = spec.carrierChannelCount,
                    dtshdRate = spec.dtshdRate,
                )
            } catch (t: Throwable) {
                PlayerDiagnosticLogger.w(
                    PlayerDiagnosticLogger.TAG_AUDIO,
                    "SpdifMuxer nativeCreate threw for codec=${spec.codecId}",
                    t,
                )
                0L
            }
            return if (handle != 0L) {
                SpdifMuxer(JniSpdifNativeBridge(handle), spec)
            } else {
                PlayerDiagnosticLogger.w(
                    PlayerDiagnosticLogger.TAG_AUDIO,
                    "SpdifMuxer nativeCreate returned 0 for codec=${spec.codecId} sr=${spec.sourceSampleRate} ch=${spec.carrierChannelCount} dtshdRate=${spec.dtshdRate}",
                )
                null
            }
        }

        @JvmStatic
        private external fun nativeCreate(
            codecId: Int,
            sampleRate: Int,
            channelCount: Int,
            dtshdRate: Int,
        ): Long

        @JvmStatic
        private external fun nativeWritePacket(
            handle: Long,
            input: ByteArray,
            offset: Int,
            length: Int,
        ): ByteArray?

        @JvmStatic
        private external fun nativeReset(handle: Long): Boolean

        @JvmStatic
        private external fun nativeDestroy(handle: Long)
    }
}
