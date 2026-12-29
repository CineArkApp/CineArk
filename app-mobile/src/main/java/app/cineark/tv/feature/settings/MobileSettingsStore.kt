package app.cineark.tv.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.cineark.tv.core.DeviceSettingsSchema
import app.cineark.tv.core.settings.AppSettingsStore

@Immutable
data class MobileSettings(
    val autoEnterPip: Boolean = true,
    val backgroundAudioPlayback: Boolean = false,
    val serverLibraryLayouts: String = "",
)

object MobileSettingsStore {
    const val K_AUTO_ENTER_PIP = "mobile_auto_enter_pip"
    const val K_BACKGROUND_AUDIO = "mobile_background_audio"
    const val K_SERVER_LIBRARY_LAYOUTS = "mobile_server_library_layouts"

    val KEYS: Set<String> = setOf(
        K_AUTO_ENTER_PIP,
        K_BACKGROUND_AUDIO,
        K_SERVER_LIBRARY_LAYOUTS,
    )

    val SCHEMA: DeviceSettingsSchema = object : DeviceSettingsSchema {
        override val keys: Set<String> = KEYS

        override fun validate(key: String, value: Any?) {
            val valid = when (key) {
                K_AUTO_ENTER_PIP, K_BACKGROUND_AUDIO -> value is Boolean
                K_SERVER_LIBRARY_LAYOUTS -> value is String
                else -> false
            }
            require(valid) { "备份设置类型或数值错误：$key" }
        }
    }

    private inline fun <reified T : Any> readValue(
        values: Map<String, *>,
        key: String,
        default: T,
        strict: Boolean,
    ): T {
        if (key !in values) return default
        val raw = values[key]
        if (raw is T) return raw
        require(!strict) { "备份设置类型或数值错误：$key" }
        return default
    }

    fun decode(values: Map<String, *>, strict: Boolean = false): MobileSettings = MobileSettings(
        autoEnterPip = readValue(values, K_AUTO_ENTER_PIP, true, strict),
        backgroundAudioPlayback = readValue(values, K_BACKGROUND_AUDIO, false, strict),
        serverLibraryLayouts = readValue(values, K_SERVER_LIBRARY_LAYOUTS, "", strict),
    )

    fun read(store: AppSettingsStore?): MobileSettings =
        if (store == null) MobileSettings() else decode(store.rawPrefsSnapshot())
}

@Composable
fun rememberMobileSettings(store: AppSettingsStore?): MobileSettings {
    if (store == null) return remember { MobileSettings() }
    val revision by store.revision.collectAsState()
    return remember(store, revision) { MobileSettingsStore.read(store) }
}

internal fun AppSettingsStore.setAutoEnterPip(v: Boolean) =
    updateDeviceSetting(MobileSettingsStore.K_AUTO_ENTER_PIP, v)

internal fun AppSettingsStore.setBackgroundAudioPlayback(v: Boolean) =
    updateDeviceSetting(MobileSettingsStore.K_BACKGROUND_AUDIO, v)

internal fun AppSettingsStore.setServerLibraryLayouts(v: String) =
    updateDeviceSetting(MobileSettingsStore.K_SERVER_LIBRARY_LAYOUTS, v)
