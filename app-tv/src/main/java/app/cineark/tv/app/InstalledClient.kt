package app.cineark.tv.app

import android.content.Context
import androidx.media3.exoplayer.audio.AudioSink
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.ClientPlatform
import app.cineark.tv.core.DeviceSettingsSchema
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRouteType
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import app.cineark.tv.feature.player.buildDeviceAudioSink
import app.cineark.tv.feature.settings.TvSettingsStore

class InstalledClient : ClientPlatform {
    override val isTv get() = true
    override val flavorTag get() = "tv"
    override val versionName get() = BuildConfig.VERSION_NAME
    override val versionCode get() = BuildConfig.VERSION_CODE
    override val embyDeviceId get() = BuildConfig.EMBY_DEVICE_ID
    override val embyDeviceName get() = BuildConfig.EMBY_DEVICE_NAME
    override val tmdbApiKey get() = BuildConfig.TMDB_API_KEY
    override val dandanAppId get() = BuildConfig.DANDAN_APP_ID
    override val dandanAppSecret get() = BuildConfig.DANDAN_APP_SECRET
    override val deviceSettingsSchema: DeviceSettingsSchema get() = TvSettingsStore.SCHEMA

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
    ): AudioSink? = buildDeviceAudioSink(
        context, effectiveAudioOutputMode, enableFloatOutput, enableAudioTrackPlaybackParams,
        onAudioOutputRuntimeStateChanged, onAudioOutputRuntimeEvent, activeAudioDecoderNameProvider,
        onAudioOutputRouteChanged, defaultSink,
    )
}
