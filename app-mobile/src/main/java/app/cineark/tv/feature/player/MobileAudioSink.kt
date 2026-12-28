package app.cineark.tv.feature.player

import android.content.Context
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun buildDeviceAudioSink(
    context: Context,
    effectiveAudioOutputMode: AudioOutputMode,
    enableFloatOutput: Boolean,
    enableAudioTrackPlaybackParams: Boolean,
    onAudioOutputRuntimeStateChanged: (AudioOutputRuntimeState) -> Unit = {},
    onAudioOutputRuntimeEvent: ((outputToken: Long, sourceEncoding: Int, state: AudioOutputRuntimeState) -> Unit)? = null,
    activeAudioDecoderNameProvider: () -> String? = { null },
    defaultSink: () -> AudioSink?,
): AudioSink? {
    if (effectiveAudioOutputMode != AudioOutputMode.PCM) return defaultSink()
    return DefaultAudioSink.Builder(context)
        .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioOutputPlaybackParameters(false)
        .build()
}
