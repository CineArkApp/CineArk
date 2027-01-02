package app.cineark.tv.feature.player

import android.content.Context
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRouteType
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import app.cineark.tv.feature.player.audio.RouteObservingAudioOutputProvider

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun buildDeviceAudioSink(
    context: Context,
    effectiveAudioOutputMode: AudioOutputMode,
    enableFloatOutput: Boolean,
    enableAudioTrackPlaybackParams: Boolean,
    onAudioOutputRuntimeStateChanged: (AudioOutputRuntimeState) -> Unit = {},
    onAudioOutputRuntimeEvent: ((outputToken: Long, sourceEncoding: Int, state: AudioOutputRuntimeState) -> Unit)? = null,
    activeAudioDecoderNameProvider: () -> String? = { null },
    onAudioOutputRouteChanged: (AudioOutputRouteType) -> Unit = {},
    defaultSink: () -> AudioSink?,
): AudioSink? {
    val pcmOnly = effectiveAudioOutputMode == AudioOutputMode.PCM
    val observedBase = RouteObservingAudioOutputProvider(
        delegate = AudioTrackAudioOutputProvider.Builder(context).build(),
        onRouteChanged = onAudioOutputRouteChanged,
    )
    val provider: AudioOutputProvider = if (pcmOnly) {
        object : AudioOutputProvider by observedBase {
            override fun getFormatSupport(formatConfig: AudioOutputProvider.FormatConfig): AudioOutputProvider.FormatSupport {
                if (formatConfig.format.sampleMimeType != MimeTypes.AUDIO_RAW) {
                    return AudioOutputProvider.FormatSupport.Builder()
                        .setFormatSupportLevel(AudioOutputProvider.FORMAT_UNSUPPORTED)
                        .build()
                }
                return observedBase.getFormatSupport(formatConfig)
            }
        }
    } else {
        observedBase
    }
    return DefaultAudioSink.Builder(context)
        .setAudioOutputProvider(provider)
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioOutputPlaybackParameters(!pcmOnly && enableAudioTrackPlaybackParams)
        .build()
}
