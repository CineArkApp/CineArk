package app.cineark.tv.core.data.backup

import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.settings.AppSettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class BackupManagerTest {

    private fun rawSettingsSnapshot(entries: Map<String, Pair<String, String>>): String {
        val body = entries.entries.joinToString(",\n") { (k, tv) ->
            """    "$k": { "type": "${tv.first}", "value": ${tv.second} }"""
        }
        return """
            {
              "format": "cineark.backup",
              "version": 1,
              "createdAtUtc": "2026-12-20T00:00:00Z",
              "appVersion": "0.1.10",
              "accounts": [],
              "settings": {
            $body
              }
            }
        """.trimIndent()
    }

    @Test
    fun tvOnlyPreferencesStayOutOfMobileStorage() {
        val tv = clientPlatform.isTv
        val input = mapOf(
            "auto_match_frame_rate" to true, "refresh_rate_switch_delay_ms" to 3000,
            "card_glow_enabled" to true, "card_border_breathing" to true, "exp_unpin_focus" to true,
            "seek_delay_sec" to 3, "seek_step_ms" to 15_000L, "audio_output_mode" to "iec61937",
            "skip_intro" to false,
        )
        val expected = if (tv) input else mapOf("skip_intro" to false)
        val json = BackupManager.encodeSnapshot(emptyList(), input)
        assertEquals(expected, BackupManager.decodeSnapshot(json).settings)
        assertEquals(tv, json.contains("auto_match_frame_rate"))

        val legacyFromTv = rawSettingsSnapshot(
            mapOf(
                "auto_match_frame_rate" to ("BOOLEAN" to "true"),
                "refresh_rate_switch_delay_ms" to ("INT" to "3000"),
                "card_glow_enabled" to ("BOOLEAN" to "true"),
                "card_border_breathing" to ("BOOLEAN" to "true"),
                "exp_unpin_focus" to ("BOOLEAN" to "true"),
                "seek_delay_sec" to ("INT" to "3"),
                "seek_step_ms" to ("LONG" to "15000"),
                "audio_output_mode" to ("STRING" to "\"iec61937\""),
                "skip_intro" to ("BOOLEAN" to "false"),
            ),
        )
        assertEquals(expected, BackupManager.decodeSnapshot(legacyFromTv).settings)
    }

    @Test
    fun invalidTypedSettingsAreRejectedBeforeRestoreButExistingBadValuesUseDefaults() {
        val tv = clientPlatform.isTv
        val badJson = mapOf(
            "danmaku_enabled" to ("STRING" to "\"false\""),
            "seek_delay_sec" to ("LONG" to "3"),
            "seek_step_ms" to ("INT" to "10"),
            "danmaku_opacity" to ("STRING" to "\"0.5\""),
            "startup_page" to ("BOOLEAN" to "false"),
        )
        for ((key, typedVal) in badJson) {
            val json = rawSettingsSnapshot(mapOf(key to typedVal))
            if (!tv && key in setOf("seek_delay_sec", "seek_step_ms")) {
                assertTrue(BackupManager.decodeSnapshot(json).settings.isEmpty())
                continue
            }
            val failure = runCatching { BackupManager.decodeSnapshot(json) }.exceptionOrNull()
            assertTrue(key, failure is IllegalArgumentException && failure.message.orEmpty().contains(key))
        }
        val badValues = mapOf<String, Any?>(
            "danmaku_enabled" to "false",
            "danmaku_opacity" to "0.5",
            "startup_page" to false,
            "skip_intro" to false,
            "trailer_audio_enabled" to true,
        )
        val recovered = AppSettingsStore.decodeSettings(badValues)
        assertEquals(AppSettingsStore.Settings(skipIntro = false, trailerAudioEnabled = true), recovered)
        assertEquals(false, AppSettingsStore.Settings().trailerAudioEnabled)
        assertEquals("", AppSettingsStore.decodeSettings(mapOf("intro_data_source" to "")).introDataSource)
    }

    @Test
    fun incompatibleVersionAndMistypedJsonAreRejected() {
        val json = BackupManager.encodeSnapshot(emptyList(), mapOf("danmaku_enabled" to false))
        for (invalid in listOf(
            json.replace("\"version\": 1", "\"version\": 2"),
            json.replace("\"value\": false", "\"value\": \"false\""),
        )) {
            assertTrue(runCatching { BackupManager.decodeSnapshot(invalid) }.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test
    fun encodeAndDecodeSnapshotRoundTripsAccountsAndTypedSettings() {
        val tv = clientPlatform.isTv
        val avatarJson = AccountAvatarPresets.encodeAvatarOverride(AccountAvatar.Emoji("🦊", 0xFFF5A623L))
        val routesJson = AccountAvatarPresets.encodeRoutes(
            listOf(ServerRoute("r1", "公网", "https://media.example.com")),
        )
        val accounts = listOf(
            ServerAccount(
                id = 1L,
                serverId = "srv-1",
                userId = "u-77",
                name = "家庭媒体库",
                baseUrl = "https://media.example.com",
                accessToken = "tok-secret",
                type = ServerType.EMBY,
                lastUsed = 1700000000000L,
                username = "demo_user",
                avatarTag = "av-1",
                avatarOverrideJson = avatarJson,
                routesJson = routesJson,
                selectedUrl = "https://media.example.com",
                defaultBaseUrl = "https://backup.example.com:443",
            ),
        )
        val prefs = mapOf<String, Any?>(
            "danmaku_enabled" to false,
            "danmaku_opacity" to 0.6f,
            "seek_step_ms" to 15_000L,
            "seek_delay_sec" to 3,
            "tmdb_api_key" to "key-abc",
        )

        val json = BackupManager.encodeSnapshot(
            accounts = accounts,
            prefsMap = prefs,
            appVersion = "0.1.0",
            createdAtUtc = "2026-12-20T00:00:00Z",
        )
        assertTrue(json.contains(BackupManager.BACKUP_FORMAT))

        val restored = BackupManager.decodeSnapshot(json)
        assertEquals("2026-12-20T00:00:00Z", restored.createdAtUtc)
        assertEquals("0.1.0", restored.createdByAppVersion)
        assertEquals(1, restored.accounts.size)
        val acc = restored.accounts[0]
        assertEquals("srv-1", acc.serverId)
        assertEquals("u-77", acc.userId)
        assertEquals("家庭媒体库", acc.name)
        assertEquals("tok-secret", acc.accessToken)
        assertEquals(ServerType.EMBY, acc.type)
        assertEquals(1700000000000L, acc.lastUsed)
        assertEquals("demo_user", acc.username)
        assertEquals("av-1", acc.avatarTag)
        assertEquals(avatarJson, acc.avatarOverrideJson)
        assertEquals(routesJson, acc.routesJson)
        assertEquals("https://media.example.com", acc.selectedUrl)
        assertEquals("https://backup.example.com:443", acc.defaultBaseUrl)

        assertEquals(false, restored.settings["danmaku_enabled"])
        assertEquals(0.6f, restored.settings["danmaku_opacity"])
        assertEquals(if (tv) 15_000L else null, restored.settings["seek_step_ms"])
        assertEquals(if (tv) 3 else null, restored.settings["seek_delay_sec"])
        assertEquals("key-abc", restored.settings["tmdb_api_key"])

        val gzBytes = ByteArrayOutputStream().also { baos ->
            GZIPOutputStream(baos).use { it.write(json.toByteArray(Charsets.UTF_8)) }
        }.toByteArray()
        val fromGz = BackupManager.decodeBackupBytes(gzBytes)
        assertEquals(1, fromGz.accounts.size)
        assertEquals(avatarJson, fromGz.accounts[0].avatarOverrideJson)
    }

    @Test
    fun oneDamagedAccountRejectsTheEntireSnapshotIncludingValidSettings() {
        val good = """{"serverId":"one","userId":"u","baseUrl":"https://one.test","accessToken":"test"}"""
        val second = good.replace("one", "two")
        val json = rawSettingsSnapshot(mapOf("skip_intro" to ("BOOLEAN" to "false")))
        fun snapshot(entry: String) = json.replace("[]", "[$good,$entry]")
        assertEquals(2, BackupManager.decodeSnapshot(snapshot(second)).accounts.size)
        for (broken in listOf(
            second.replace("\"two\"", "\" \""),
            second.replace("https://two.test", " "),
            second.replace("https://two.test", "invalid"),
            second.replace("\"test\"", "\"\""),
            second.replace("\"u\"", "\"\""),
            second.replaceFirst("{", """{"serverType":"UNKNOWN","""),
            good,
        )) {
            assertTrue(runCatching { BackupManager.decodeSnapshot(snapshot(broken)) }
                .exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun decodeSnapshotRejectsUnknownFormat() {
        val bad = """
            {
              "format": "other.backup",
              "version": 1,
              "createdAtUtc": "2026-12-20T00:00:00Z",
              "appVersion": "1.0.0"
            }
        """.trimIndent()
        BackupManager.decodeSnapshot(bad)
    }
}
