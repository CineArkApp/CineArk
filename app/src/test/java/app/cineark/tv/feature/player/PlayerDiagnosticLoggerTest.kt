package app.cineark.tv.feature.player

import app.cineark.tv.feature.player.audio.AudioRouteDeviceInfo
import app.cineark.tv.feature.player.audio.Iec61937FormatResolver
import app.cineark.tv.feature.player.audio.Iec61937RoutePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class PlayerDiagnosticLoggerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun formatsAudioEncodingAndDeviceTypeNames() {
        assertEquals("PCM16", PlayerDiagnosticLogger.formatAudioEncodingName(2))
        assertEquals("AC3", PlayerDiagnosticLogger.formatAudioEncodingName(5))
        assertEquals("EAC3", PlayerDiagnosticLogger.formatAudioEncodingName(6))
        assertEquals("DTS", PlayerDiagnosticLogger.formatAudioEncodingName(7))
        assertEquals("DTS_HD", PlayerDiagnosticLogger.formatAudioEncodingName(8))
        assertEquals("IEC61937", PlayerDiagnosticLogger.formatAudioEncodingName(13))
        assertEquals("TRUEHD", PlayerDiagnosticLogger.formatAudioEncodingName(14))
        assertEquals("EAC3_JOC", PlayerDiagnosticLogger.formatAudioEncodingName(18))
        assertEquals("ENC(99)", PlayerDiagnosticLogger.formatAudioEncodingName(99))

        assertEquals("SPEAKER", PlayerDiagnosticLogger.formatAudioDeviceTypeName(2))
        assertEquals("SPDIF", PlayerDiagnosticLogger.formatAudioDeviceTypeName(Iec61937RoutePolicy.TYPE_LINE_DIGITAL))
        assertEquals("BT_A2DP", PlayerDiagnosticLogger.formatAudioDeviceTypeName(Iec61937RoutePolicy.TYPE_BLUETOOTH_A2DP))
        assertEquals("HDMI", PlayerDiagnosticLogger.formatAudioDeviceTypeName(Iec61937RoutePolicy.TYPE_HDMI))
        assertEquals("HDMI_ARC", PlayerDiagnosticLogger.formatAudioDeviceTypeName(Iec61937RoutePolicy.TYPE_HDMI_ARC))
        assertEquals("HDMI_EARC", PlayerDiagnosticLogger.formatAudioDeviceTypeName(Iec61937RoutePolicy.TYPE_HDMI_EARC))
        assertEquals("TYPE(77)", PlayerDiagnosticLogger.formatAudioDeviceTypeName(77))
    }

    @Test
    fun formatsAudioDeviceInventoryConciseAndSorted() {
        val earc = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_HDMI_EARC,
            encodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937, 8, 2),
            channelCounts = setOf(8, 2, 6),
            sampleRates = setOf(192_000, 48_000),
            productName = "AVR-X3800H",
        )
        val bt = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_BLUETOOTH_A2DP,
            productName = "AirPods",
        )
        val summary = PlayerDiagnosticLogger.formatAudioDeviceInventory(
            activeDevices = listOf(earc),
            allDevices = listOf(earc, bt),
        )
        assertTrue(summary.contains("active=[HDMI_EARC(AVR-X3800H){enc=[PCM16,DTS_HD,IEC61937],ch=[2,6,8],sr=[48k,192k]}]"))
        assertTrue(summary.contains("BT_A2DP(AirPods){enc=[],ch=[],sr=[]}"))

        val emptySummary = PlayerDiagnosticLogger.formatAudioDeviceInventory(emptyList(), emptyList())
        assertEquals("active=[none] all=[none]", emptySummary)
    }

    @Test
    fun formatsLogLineWithAndWithoutThrowable() {
        val plain = PlayerDiagnosticLogger.Entry(PlayerDiagnosticLogger.TAG_AUDIO, "hello")
            .formatLogLine(0L, 'I', "main")
        assertTrue(plain.contains("I/CineArkAudio [main]: hello\n"))

        val withError = PlayerDiagnosticLogger.Entry(
            tag = PlayerDiagnosticLogger.TAG_PLAYER,
            message = "boom",
            throwable = IllegalStateException("bad state"),
        ).formatLogLine(0L, 'E', "ExoPlayer")
        assertTrue(withError.contains("E/CineArkPlayer [ExoPlayer]: boom\n"))
        assertTrue(withError.contains("IllegalStateException"))
        assertFalse(withError.contains("bad state"))
    }

    @Test
    fun logcatAndFileOmitNestedExceptionMessagesAndSuppressedErrors() {
        val cause = IOException("https://media.invalid/movie?api_key=EXAMPLE_VALUE")
        cause.addSuppressed(IOException("Cookie: sid=PRIVATE_COOKIE"))
        val error = IOException("PRIVATE_MESSAGE", cause)
        val entry = PlayerDiagnosticLogger.Entry("CineArkPlayer", "Playback error: ERROR_CODE_IO_UNSPECIFIED", error)
        val line = entry.formatLogLine(0L, 'E', "ExoPlayer")
        assertTrue(line.endsWith(entry.body + "\n"))
        for (output in listOf(entry.body, line)) {
            assertTrue(output.contains("ERROR_CODE_IO_UNSPECIFIED"))
            assertTrue(output.contains("Caused by: java.io.IOException"))
            assertTrue(output.contains("PlayerDiagnosticLoggerTest"))
            for (value in listOf("media.invalid", "api_key", "EXAMPLE_VALUE", "PRIVATE_COOKIE", "PRIVATE_MESSAGE")) {
                assertFalse(output.contains(value))
            }
        }
    }

    @Test
    fun redactsPlaybackUrlsQueriesAndCredentialHeadersInOrdinaryMessages() {
        val messages = listOf(
            "redirect HTTPS://user:pass@media.invalid/movie.mkv",
            "location=//media.invalid/stream",
            "https%3A%2F%2Fmedia.invalid%2Fstream",
            "GET /Videos/1/stream?unknownKey=private",
            "api_key=private", "ApiKey: private", "api-key = private",
            "X-Emby-Token: private", "X-MediaBrowser-Token: private", "access_token=private",
            "Authorization: MediaBrowser Client=tv, Token=\"private\"",
            "Bearer private", "Basic private", "Set-Cookie: a=private; b=other",
            "Cookie: a=private; b=other", "password=private", "appSecret=private",
            "untrusted\r\nforged entry",
        )
        for (message in messages) {
            val entry = PlayerDiagnosticLogger.Entry("CineArkAudio", message)
            assertEquals("[redacted]", entry.body)
            assertTrue(entry.formatLogLine(0L, 'W', "main").endsWith(": [redacted]\n"))
        }
    }

    @Test
    fun redactsThreadTagAndStackMetadataWithoutLosingOrdinaryAudioDiagnostics() {
        val event = "audio_track_init enc=AC3 sr=48000 audioSessionId=12"
        val error = IOException().apply {
            stackTrace = arrayOf(StackTraceElement("Player", "open", "https://private.invalid/file", 10))
        }
        val entry = PlayerDiagnosticLogger.Entry("token=private", event, error)
        assertEquals("[redacted]", entry.tag)
        assertTrue(entry.body.startsWith(event))
        assertFalse(entry.formatLogLine(0L, 'W', "OkHttp https://private.invalid/").contains("private"))
    }

    @Test
    fun boundsCyclicCausesAndDoesNotReadExceptionText() {
        val error = object : IOException() {
            override val message: String get() = error("message must not be read")
            override val cause: Throwable get() = this
        }
        val body = PlayerDiagnosticLogger.Entry("CineArkPlayer", "decoder failed", error).body
        assertTrue(body.endsWith("[truncated]"))
        assertTrue(body.length < 2500)
    }

    @Test
    fun appendWithRotationRotatesOnceAndOverwritesOlderBackup() {
        val dir = tempFolder.newFolder("logs")
        val main = dir.resolve("player.log")
        val backup = dir.resolve("player.log.1")

        PlayerDiagnosticLogger.appendWithRotation(main, backup, "line-1\n", maxBytes = 20L)
        assertTrue(main.exists())
        assertFalse(backup.exists())

        PlayerDiagnosticLogger.appendWithRotation(main, backup, "line-2-filling-buffer\n", maxBytes = 20L)
        assertFalse(backup.exists())

        // main.length() >= 20L now -> next append rotates main -> backup
        PlayerDiagnosticLogger.appendWithRotation(main, backup, "line-3\n", maxBytes = 20L)
        assertTrue(backup.exists())
        assertTrue(backup.readText(Charsets.UTF_8).contains("line-1"))
        assertEquals("line-3\n", main.readText(Charsets.UTF_8))

        // Fill main again and rotate -> backup gets overwritten with latest pre-rotation content
        PlayerDiagnosticLogger.appendWithRotation(main, backup, "line-4-filling-buffer\n", maxBytes = 20L)
        PlayerDiagnosticLogger.appendWithRotation(main, backup, "line-5\n", maxBytes = 20L)
        assertTrue(backup.readText(Charsets.UTF_8).contains("line-3"))
        assertFalse(backup.readText(Charsets.UTF_8).contains("line-1"))
        assertEquals("line-5\n", main.readText(Charsets.UTF_8))
    }
}
