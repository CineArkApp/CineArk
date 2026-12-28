package app.cineark.tv.core

import android.content.Context
import androidx.media3.exoplayer.audio.AudioSink
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import java.util.ServiceLoader

/** The application supplies exactly one provider. Libraries never depend on an app's BuildConfig. */
interface ClientPlatform {
    val isTv: Boolean
    val flavorTag: String
    val versionName: String
    val versionCode: Int
    val embyDeviceId: String
    val embyDeviceName: String
    val tmdbApiKey: String
    val dandanAppId: String
    val dandanAppSecret: String

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun buildAudioSink(
        context: Context,
        effectiveAudioOutputMode: AudioOutputMode,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
        onAudioOutputRuntimeStateChanged: (AudioOutputRuntimeState) -> Unit,
        onAudioOutputRuntimeEvent: ((Long, Int, AudioOutputRuntimeState) -> Unit)?,
        activeAudioDecoderNameProvider: () -> String?,
        defaultSink: () -> AudioSink?,
    ): AudioSink?
}

val clientPlatform: ClientPlatform by lazy {
    ServiceLoader.load(ClientPlatform::class.java, ClientPlatform::class.java.classLoader).single()
}
