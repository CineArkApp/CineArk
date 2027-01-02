package app.cineark.tv.core

import android.content.Context
import androidx.media3.exoplayer.audio.AudioSink
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRouteType
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import java.util.ServiceLoader

/** Declares client-specific preference keys owned outside common AppSettingsStore. */
interface DeviceSettingsSchema {
    val keys: Set<String>
    fun validate(key: String, value: Any?)

    companion object {
        val EMPTY: DeviceSettingsSchema = object : DeviceSettingsSchema {
            override val keys: Set<String> = emptySet()
            override fun validate(key: String, value: Any?) {
                require(false) { "不支持的端侧设置键：$key" }
            }
        }
    }
}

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
    val deviceSettingsSchema: DeviceSettingsSchema get() = DeviceSettingsSchema.EMPTY

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun buildAudioSink(
        context: Context,
        effectiveAudioOutputMode: AudioOutputMode,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
        onAudioOutputRuntimeStateChanged: (AudioOutputRuntimeState) -> Unit,
        onAudioOutputRuntimeEvent: ((Long, Int, AudioOutputRuntimeState) -> Unit)?,
        activeAudioDecoderNameProvider: () -> String?,
        onAudioOutputRouteChanged: (AudioOutputRouteType) -> Unit = {},
        defaultSink: () -> AudioSink?,
    ): AudioSink?
}

val clientPlatform: ClientPlatform by lazy {
    ServiceLoader.load(ClientPlatform::class.java, ClientPlatform::class.java.classLoader).single()
}
