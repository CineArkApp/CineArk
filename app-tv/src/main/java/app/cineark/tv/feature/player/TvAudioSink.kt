package app.cineark.tv.feature.player

import android.content.Context
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import app.cineark.tv.feature.player.audio.AfterIecAudioOutputProvider
import app.cineark.tv.feature.player.audio.Iec61937AudioOutputProvider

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
    if (effectiveAudioOutputMode != AudioOutputMode.IEC61937) {
        val pcmOnly = effectiveAudioOutputMode == AudioOutputMode.PCM
        val provider = AfterIecAudioOutputProvider(AudioTrackAudioOutputProvider.Builder(context).build(), pcmOnly)
        return DefaultAudioSink.Builder(context)
            .setAudioOutputProvider(provider)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(!pcmOnly && enableAudioTrackPlaybackParams)
            .build()
    }
    val provider = Iec61937AudioOutputProvider(
        context = context,
        onRuntimeStateChanged = onAudioOutputRuntimeStateChanged,
        onRuntimeStateEvent = onAudioOutputRuntimeEvent,
        activeAudioDecoderNameProvider = activeAudioDecoderNameProvider,
    )
    return DefaultAudioSink.Builder(context)
        .setAudioOutputProvider(provider)
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
        .build()
}
