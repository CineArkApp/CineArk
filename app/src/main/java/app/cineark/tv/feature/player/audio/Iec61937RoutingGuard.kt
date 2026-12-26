package app.cineark.tv.feature.player.audio

import android.content.Context
import android.media.AudioAttributes as AndroidAudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import app.cineark.tv.feature.player.PlayerDiagnosticLogger

/** 纯 Kotlin 音频路由设备描述，便于 JVM 单元测试。 */
internal data class AudioRouteDeviceInfo(
    val type: Int,
    val encodings: Set<Int> = emptySet(),
    val channelCounts: Set<Int> = emptySet(),
    val sampleRates: Set<Int> = emptySet(),
    val productName: String = "",
)

internal data class Iec61937RouteDecision(
    val allowed: Boolean,
    val allowHbr8Ch: Boolean,
    val advertisedEncodings: Set<Int>,
    val reason: String,
)

internal interface Iec61937RoutingGuard {
    fun evaluateRoute(): Iec61937RouteDecision
    fun registerListener(onRouteChanged: () -> Unit): () -> Unit
}

internal object Iec61937RoutePolicy {
    // Use raw integer constants matching android.media.AudioDeviceInfo to satisfy minSdk=24 Lint checks.
    const val TYPE_BUILTIN_SPEAKER = 2
    const val TYPE_WIRED_HEADSET = 3
    const val TYPE_WIRED_HEADPHONES = 4
    const val TYPE_LINE_ANALOG = 5
    const val TYPE_LINE_DIGITAL = 6
    const val TYPE_BLUETOOTH_SCO = 7
    const val TYPE_BLUETOOTH_A2DP = 8
    const val TYPE_HDMI = 9
    const val TYPE_HDMI_ARC = 10
    const val TYPE_USB_DEVICE = 11
    const val TYPE_AUX_LINE = 19
    const val TYPE_USB_HEADSET = 22        // API 26
    const val TYPE_HEARING_AID = 23        // API 28
    const val TYPE_BUILTIN_SPEAKER_SAFE = 24 // API 28
    const val TYPE_BLE_HEADSET = 26        // API 31
    const val TYPE_BLE_SPEAKER = 27        // API 31
    const val TYPE_HDMI_EARC = 29          // API 31
    const val TYPE_BLE_BROADCAST = 30      // API 33

    private val UNSAFE_OUTPUT_TYPES = setOf(
        TYPE_WIRED_HEADSET,
        TYPE_WIRED_HEADPHONES,
        TYPE_BLUETOOTH_SCO,
        TYPE_BLUETOOTH_A2DP,
        TYPE_USB_HEADSET,
        TYPE_HEARING_AID,
        TYPE_BLE_HEADSET,
        TYPE_BLE_SPEAKER,
        TYPE_BLE_BROADCAST,
    )

    private val DIGITAL_PASSTHROUGH_TYPES = setOf(
        TYPE_LINE_DIGITAL,
        TYPE_HDMI,
        TYPE_HDMI_ARC,
        TYPE_HDMI_EARC,
    )

    fun isUnsafeOutputType(deviceType: Int): Boolean = deviceType in UNSAFE_OUTPUT_TYPES

    fun isDigitalPassthroughType(deviceType: Int): Boolean = deviceType in DIGITAL_PASSTHROUGH_TYPES

    /** 对正在输出 IEC61937 的活跃 AudioTrack 而言，任何非 HDMI/SPDIF 的已知输出设备（含内置扬声器/模拟输出/USB DAC）都会产生白噪音，必须避让。 */
    fun isUnsafeForActiveIecTrack(deviceType: Int): Boolean =
        deviceType > 0 && deviceType !in DIGITAL_PASSTHROUGH_TYPES

    fun evaluateIec61937Route(
        activeDevices: List<AudioRouteDeviceInfo>,
        allOutputDevices: List<AudioRouteDeviceInfo>,
        hasActiveBluetoothOrHeadsetFlag: Boolean = false,
    ): Iec61937RouteDecision {
        if (hasActiveBluetoothOrHeadsetFlag) {
            return Iec61937RouteDecision(
                allowed = false,
                allowHbr8Ch = false,
                advertisedEncodings = emptySet(),
                reason = "蓝牙或耳机输出中",
            )
        }
        val candidates = if (activeDevices.isNotEmpty()) activeDevices else allOutputDevices
        if (candidates.any { it.type in UNSAFE_OUTPUT_TYPES }) {
            return Iec61937RouteDecision(
                allowed = false,
                allowHbr8Ch = false,
                advertisedEncodings = emptySet(),
                reason = "蓝牙或耳机输出中",
            )
        }
        val digitalDevices = candidates.filter { it.type in DIGITAL_PASSTHROUGH_TYPES }
        if (digitalDevices.isEmpty()) {
            return Iec61937RouteDecision(
                allowed = false,
                allowHbr8Ch = false,
                advertisedEncodings = emptySet(),
                reason = "当前非 HDMI/SPDIF 输出",
            )
        }

        val advertisedEncodings = digitalDevices.flatMapTo(linkedSetOf()) { it.encodings }
        val allowHbr8Ch = digitalDevices.any { dev ->
            val supports192k = dev.sampleRates.isEmpty() || Iec61937FormatResolver.HBR_SAMPLE_RATE_HZ in dev.sampleRates
            when (dev.type) {
                TYPE_HDMI, TYPE_HDMI_EARC -> {
                    val supports8ch = dev.channelCounts.isEmpty() || dev.channelCounts.any { it >= 8 }
                    supports8ch && supports192k
                }
                TYPE_HDMI_ARC -> {
                    // Standard HDMI ARC cannot carry 8ch HBR unless vendor explicitly exposes 8ch @ 192kHz.
                    val explicitlySupports8ch = dev.channelCounts.any { it >= 8 }
                    explicitlySupports8ch && supports192k
                }
                else -> false // TOSLINK / optical / coax SPDIF (TYPE_LINE_DIGITAL) cannot carry 8ch HBR.
            }
        }

        return Iec61937RouteDecision(
            allowed = true,
            allowHbr8Ch = allowHbr8Ch,
            advertisedEncodings = advertisedEncodings,
            reason = "HDMI/SPDIF 就绪",
        )
    }

    fun isSpecAllowedOnRoute(
        spec: Iec61937StreamSpec,
        decision: Iec61937RouteDecision,
    ): Boolean {
        if (!decision.allowed) return false
        if (spec.isHighBitrate && !decision.allowHbr8Ch) return false
        if (decision.advertisedEncodings.isNotEmpty()) {
            return Iec61937FormatResolver.ENCODING_IEC61937 in decision.advertisedEncodings ||
                spec.sourceEncoding in decision.advertisedEncodings
        }
        return true
    }

    fun fallbackReasonForSpec(
        spec: Iec61937StreamSpec,
        decision: Iec61937RouteDecision,
    ): String = when {
        !decision.allowed -> "IEC 路由避让：${decision.reason}"
        spec.isHighBitrate && !decision.allowHbr8Ch -> "IEC 避让：输出不支持 8ch HBR"
        decision.advertisedEncodings.isNotEmpty() &&
            Iec61937FormatResolver.ENCODING_IEC61937 !in decision.advertisedEncodings &&
            spec.sourceEncoding !in decision.advertisedEncodings -> "输出设备仅支持 PCM/其他编码"
        else -> "IEC 直通不可用"
    }
}

internal class AndroidIec61937RoutingGuard(
    context: Context,
) : Iec61937RoutingGuard {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    @Volatile
    private var lastLoggedInventory: String? = null

    override fun evaluateRoute(): Iec61937RouteDecision {
        val am = audioManager ?: return Iec61937RouteDecision(
            allowed = false,
            allowHbr8Ch = false,
            advertisedEncodings = emptySet(),
            reason = "无法读取音频设备",
        )
        val allOutputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map(::toRouteDeviceInfo)
        val activeOutputs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            queryActiveDevicesApi33(am).map(::toRouteDeviceInfo)
        } else {
            emptyList()
        }
        val legacyBtActive = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            @Suppress("DEPRECATION")
            runCatching { am.isBluetoothA2dpOn || am.isBluetoothScoOn }.getOrDefault(false)
        } else {
            false
        }
        val decision = Iec61937RoutePolicy.evaluateIec61937Route(
            activeDevices = activeOutputs,
            allOutputDevices = allOutputs,
            hasActiveBluetoothOrHeadsetFlag = legacyBtActive,
        )
        val inventory = PlayerDiagnosticLogger.formatAudioDeviceInventory(activeOutputs, allOutputs)
        val logKey = "$inventory|legacyBt=$legacyBtActive|allowed=${decision.allowed}|hbr8ch=${decision.allowHbr8Ch}|reason=${decision.reason}"
        if (logKey != lastLoggedInventory) {
            lastLoggedInventory = logKey
            PlayerDiagnosticLogger.i(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "route_check allowed=${decision.allowed} allowHbr8Ch=${decision.allowHbr8Ch} reason=${decision.reason} legacyBt=$legacyBtActive $inventory",
            )
        }
        return decision
    }

    override fun registerListener(onRouteChanged: () -> Unit): () -> Unit {
        val am = audioManager ?: return {}
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                val desc = addedDevices.orEmpty().joinToString(",") { PlayerDiagnosticLogger.formatAudioDeviceTypeName(it.type) }
                PlayerDiagnosticLogger.i(PlayerDiagnosticLogger.TAG_AUDIO, "Audio devices changed: added=[$desc]")
                onRouteChanged()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                val desc = removedDevices.orEmpty().joinToString(",") { PlayerDiagnosticLogger.formatAudioDeviceTypeName(it.type) }
                PlayerDiagnosticLogger.i(PlayerDiagnosticLogger.TAG_AUDIO, "Audio devices changed: removed=[$desc]")
                onRouteChanged()
            }
        }
        val mainHandler = Handler(Looper.getMainLooper())
        runCatching { am.registerAudioDeviceCallback(callback, mainHandler) }
        return {
            runCatching { am.unregisterAudioDeviceCallback(callback) }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun queryActiveDevicesApi33(am: AudioManager): List<AudioDeviceInfo> {
        val attrs = AndroidAudioAttributes.Builder()
            .setUsage(AndroidAudioAttributes.USAGE_MEDIA)
            .setContentType(AndroidAudioAttributes.CONTENT_TYPE_MOVIE)
            .build()
        return runCatching { am.getAudioDevicesForAttributes(attrs) }.getOrDefault(emptyList())
    }

    private fun toRouteDeviceInfo(info: AudioDeviceInfo): AudioRouteDeviceInfo = AudioRouteDeviceInfo(
        type = info.type,
        encodings = info.encodings.toSet(),
        channelCounts = info.channelCounts.toSet(),
        sampleRates = info.sampleRates.toSet(),
        productName = info.productName?.toString().orEmpty(),
    )
}
