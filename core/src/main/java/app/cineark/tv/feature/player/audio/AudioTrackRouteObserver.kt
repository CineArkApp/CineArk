package app.cineark.tv.feature.player.audio

import android.media.AudioDeviceInfo
import android.media.AudioRouting
import android.os.Handler
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioTrackAudioOutput
import app.cineark.tv.feature.player.PlayerDiagnosticLogger
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** 当前 AudioTrack 实际路由到的音频输出接口类型（由 Android 公开 API `AudioTrack.routedDevice` 实时采集）。 */
enum class AudioOutputRouteType {
    UNKNOWN,
    HDMI_EARC,
    HDMI_ARC,
    HDMI,
    SPDIF,
    SPEAKER,
    BLUETOOTH,
    WIRED_HEADSET,
    USB,
}

/** 将 Android `AudioDeviceInfo.TYPE_*` 映射为跨版本（API 24–36）统一的路由类型枚举。 */
fun resolveAudioOutputRouteType(deviceType: Int): AudioOutputRouteType = when (deviceType) {
    29 -> AudioOutputRouteType.HDMI_EARC          // TYPE_HDMI_EARC (API 31+)
    10 -> AudioOutputRouteType.HDMI_ARC           // TYPE_HDMI_ARC (API 23+)
    9 -> AudioOutputRouteType.HDMI                // TYPE_HDMI
    6 -> AudioOutputRouteType.SPDIF               // TYPE_LINE_DIGITAL (Optical / Coax)
    2, 24 -> AudioOutputRouteType.SPEAKER         // TYPE_BUILTIN_SPEAKER, TYPE_BUILTIN_SPEAKER_SAFE
    7, 8, 26, 27, 30 -> AudioOutputRouteType.BLUETOOTH // SCO, A2DP, BLE headset/speaker/broadcast
    3, 4, 5, 19 -> AudioOutputRouteType.WIRED_HEADSET  // Wired headset/headphones/analog line/aux
    11, 12, 22 -> AudioOutputRouteType.USB        // TYPE_USB_DEVICE, TYPE_USB_ACCESSORY, TYPE_USB_HEADSET
    else -> AudioOutputRouteType.UNKNOWN
}

/**
 * 零反射、全版本（API 24–36）的 `AudioTrack.routedDevice` 路由观察器：
 * - 通过 Media3 公开 API `AudioTrackAudioOutput.audioTrack` 读取当前实际路由设备；
 * - 同时挂接 `AudioTrack.addOnRoutingChangedListener`、`AudioOutput.Listener.onPositionAdvancing`
 *   以及短延迟兜底检查，确保起播建流与热插拔切换设备时 HUD 秒级同步；
 * - 以单调递增 token 防旧轨迟到回调串写新轨，并在 `onReleased` 时彻底摘除监听防泄漏。
 */
@UnstableApi
class RouteObservingAudioOutputProvider(
    private val delegate: AudioOutputProvider,
    private val onRouteChanged: (AudioOutputRouteType) -> Unit,
) : AudioOutputProvider by delegate {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val nextTrackToken = AtomicLong(0L)
    private val activeTrackToken = AtomicLong(0L)
    private val providerReleased = AtomicBoolean(false)

    override fun getAudioOutput(outputConfig: AudioOutputProvider.OutputConfig): AudioOutput {
        val output = delegate.getAudioOutput(outputConfig)
        val track = (output as? AudioTrackAudioOutput)?.audioTrack ?: return output
        val token = nextTrackToken.incrementAndGet()
        activeTrackToken.set(token)
        val outputReleased = AtomicBoolean(false)
        var lastReported: AudioOutputRouteType? = null

        fun syncRoute(device: AudioDeviceInfo?) {
            if (providerReleased.get() || outputReleased.get() || activeTrackToken.get() != token) return
            val resolved = device?.type?.let(::resolveAudioOutputRouteType) ?: AudioOutputRouteType.UNKNOWN
            if (resolved == AudioOutputRouteType.UNKNOWN && lastReported != null) return
            if (resolved != lastReported) {
                lastReported = resolved
                if (resolved != AudioOutputRouteType.UNKNOWN) {
                    PlayerDiagnosticLogger.i(
                        PlayerDiagnosticLogger.TAG_AUDIO,
                        "audio_route route=$resolved rawType=${device?.type ?: 0} (${PlayerDiagnosticLogger.formatAudioDeviceTypeName(device?.type ?: 0)})",
                    )
                }
                onRouteChanged(resolved)
            }
        }

        val routingListener = AudioRouting.OnRoutingChangedListener { routing ->
            syncRoute(runCatching { routing?.routedDevice }.getOrNull())
        }
        val delayedSync = Runnable {
            syncRoute(runCatching { track.routedDevice }.getOrNull())
        }

        runCatching { track.addOnRoutingChangedListener(routingListener, mainHandler) }
        syncRoute(runCatching { track.routedDevice }.getOrNull())
        mainHandler.postDelayed(delayedSync, 180L)

        output.addListener(object : AudioOutput.Listener {
            override fun onPositionAdvancing(playoutStartSystemTimeMs: Long) {
                syncRoute(runCatching { track.routedDevice }.getOrNull())
            }

            override fun onOffloadDataRequest() = Unit
            override fun onOffloadPresentationEnded() = Unit
            override fun onUnderrun() = Unit

            override fun onReleased() {
                outputReleased.set(true)
                mainHandler.removeCallbacks(delayedSync)
                runCatching { track.removeOnRoutingChangedListener(routingListener) }
                activeTrackToken.compareAndSet(token, 0L)
            }
        })
        return output
    }

    override fun release() {
        providerReleased.set(true)
        activeTrackToken.set(0L)
        delegate.release()
    }
}
