package app.cineark.tv.fixture

import android.content.Context
import androidx.media3.exoplayer.audio.AudioSink
import app.cineark.tv.core.ClientPlatform
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRouteType
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState

class TestClient : ClientPlatform {
    override val isTv get() = false
    override val flavorTag get() = "mobile"
    override val versionName get() = "0.1.10"
    override val versionCode get() = 11
    override val embyDeviceId get() = "cineark-app"
    override val embyDeviceName get() = "Android"
    override val tmdbApiKey get() = ""
    override val dandanAppId get() = ""
    override val dandanAppSecret get() = ""

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun buildAudioSink(
        context: Context,
        effectiveAudioOutputMode: AudioOutputMode,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
        onAudioOutputRuntimeStateChanged: (AudioOutputRuntimeState) -> Unit,
        onAudioOutputRuntimeEvent: ((Long, Int, AudioOutputRuntimeState) -> Unit)?,
        activeAudioDecoderNameProvider: () -> String?,
        onAudioOutputRouteChanged: (AudioOutputRouteType) -> Unit,
        defaultSink: () -> AudioSink?,
    ): AudioSink? = defaultSink()
}
