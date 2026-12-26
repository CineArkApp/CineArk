package app.cineark.tv.feature.player.audio

import app.cineark.tv.feature.player.PlayerDiagnosticLogger
import java.io.ByteArrayOutputStream

/** 纯 Kotlin 抽象接口，便于 JVM 单测替换原生 `libcineark_spdif.so`。 */
internal interface Iec61937Packetizer : AutoCloseable {
    /** 返回 null 表示封装错误；返回空数组表示正在缓冲（TrueHD MAT 2.0 每 24 AU 输出一帧）。 */
    fun writePacket(input: ByteArray, offset: Int, length: Int): ByteArray?
    fun reset(): Boolean
}

/**
 * FFmpeg `spdif` 复用器 JNI 封装桥接。
 * 若 APK 未打包 `libcineark_spdif.so`，[isNativeAvailable] 返回 false 并由上层安全降级。
 */
internal class SpdifMuxer private constructor(
    private var handle: Long,
    private val spec: Iec61937StreamSpec,
) : Iec61937Packetizer {
    private val lock = Any()
    private var loggedWriteError = false

    override fun writePacket(input: ByteArray, offset: Int, length: Int): ByteArray? = synchronized(lock) {
        val h = handle
        if (h == 0L || offset < 0 || length <= 0 || offset > input.size || length > input.size - offset) {
            return null
        }
        if (!spec.splitTrueHdAccessUnits) {
            val out = nativeWritePacket(h, input, offset, length)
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
            val chunk = nativeWritePacket(h, input, auOffset, auLen)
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
        val h = handle
        if (h == 0L) false else nativeReset(h)
    }

    override fun close() = synchronized(lock) {
        val h = handle
        if (h != 0L) {
            handle = 0L
            nativeDestroy(h)
        }
    }

    companion object {
        private val EMPTY_BYTES = ByteArray(0)

        @Volatile
        private var nativeLoadError: String? = null

        val isNativeAvailable: Boolean by lazy {
            try {
                System.loadLibrary("cineark_spdif")
                PlayerDiagnosticLogger.i(PlayerDiagnosticLogger.TAG_AUDIO, "Loaded libcineark_spdif.so")
                true
            } catch (t: Throwable) {
                nativeLoadError = "${t.javaClass.simpleName}: ${t.message}"
                PlayerDiagnosticLogger.w(
                    PlayerDiagnosticLogger.TAG_AUDIO,
                    "libcineark_spdif.so unavailable: $nativeLoadError",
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
                    "SpdifMuxer nativeCreate threw for codec=${spec.codecId}: ${t.message}",
                    t,
                )
                0L
            }
            return if (handle != 0L) {
                SpdifMuxer(handle, spec)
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
