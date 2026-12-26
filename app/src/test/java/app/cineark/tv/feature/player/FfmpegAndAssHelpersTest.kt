package app.cineark.tv.feature.player

import androidx.media3.common.MimeTypes
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.player.ass.ASS_MAX_RENDER_PIXELS
import app.cineark.tv.feature.player.ass.createCineArkAssHandler
import app.cineark.tv.feature.player.ass.extractAssIntroSegments
import app.cineark.tv.feature.player.ass.isExtraFontAttachment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FfmpegAndAssHelpersTest {

    @Test
    fun jellyfinFfmpegAarReportsSupportedCodecs() {
        // 验证来自 org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1 的音频编解码器映射（避免在 JVM 单测触发原生库加载）
        val getCodec = FfmpegLibrary::class.java.getDeclaredMethod("getCodecName", String::class.java)
            .apply { isAccessible = true }
        fun codec(mime: String): String? = getCodec.invoke(null, mime) as String?

        assertEquals("dca", codec(MimeTypes.AUDIO_DTS))
        assertEquals("dca", codec(MimeTypes.AUDIO_DTS_HD))
        assertEquals("truehd", codec(MimeTypes.AUDIO_TRUEHD))
        assertEquals("eac3", codec(MimeTypes.AUDIO_E_AC3))
        assertEquals("eac3", codec(MimeTypes.AUDIO_E_AC3_JOC))
        assertEquals("ac3", codec(MimeTypes.AUDIO_AC3))
        assertEquals("flac", codec(MimeTypes.AUDIO_FLAC))
        assertEquals("alac", codec(MimeTypes.AUDIO_ALAC))
        assertEquals("opus", codec(MimeTypes.AUDIO_OPUS))
        assertEquals("vorbis", codec(MimeTypes.AUDIO_VORBIS))
        assertEquals("aac", codec(MimeTypes.AUDIO_AAC))
        assertEquals("mp3", codec(MimeTypes.AUDIO_MPEG))
        assertNull(codec("audio/unknown-xyz"))
    }

    @Test
    fun assMediaHandlerCaps4kTo1440pAndPreserves1080p() {
        val h = createCineArkAssHandler()
        val s1080 = h.computeRenderSize(1920, 1080)
        assertEquals(1920, s1080.width)
        assertEquals(1080, s1080.height)

        val s4k = h.computeRenderSize(3840, 2160)
        assertTrue(s4k.width.toLong() * s4k.height.toLong() <= ASS_MAX_RENDER_PIXELS.toLong())
        assertTrue(s4k.width >= 2400 && s4k.height >= 1350)
        assertEquals(0, s4k.width % 2)
        assertEquals(0, s4k.height % 2)
    }

    @Test
    fun extraFontAttachmentFallbackCoversCommonExtensionsAndMimes() {
        assertTrue(isExtraFontAttachment("NotoSansCJK.ttc", "application/octet-stream"))
        assertTrue(isExtraFontAttachment("CustomFont.OTF", null))
        assertTrue(isExtraFontAttachment("unknown.bin", "font/collection"))
        assertTrue(isExtraFontAttachment("unknown.bin", "application/x-font-opentype"))
        assertFalse(isExtraFontAttachment("cover.jpg", "image/jpeg"))
        assertFalse(isExtraFontAttachment("readme.txt", "text/plain"))
    }

    @Test
    fun extractAssIntroSegmentsDetectsOpAndEdLyricStyles() {
        val ass = """
            [Script Info]
            Title: Demo Anime

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:05.00,0:00:08.00,Default,,0,0,0,,Normal line
            Dialogue: 0,0:01:20.00,0:01:25.00,OPJP,,0,0,0,,OP line 1
            Dialogue: 0,0:02:45.00,0:02:50.00,OPCN,,0,0,0,,OP line 2
            Dialogue: 0,0:21:30.00,0:21:35.00,EDJP,,0,0,0,,ED line 1
            Dialogue: 0,0:22:55.00,0:23:00.00,ED,,0,0,0,,ED line 2
        """.trimIndent()
        val segs = extractAssIntroSegments(ass)
        assertEquals(2, segs.size)
        val op = segs.first { it.kind == IntroKind.OP }
        val ed = segs.first { it.kind == IntroKind.ED }
        assertEquals(80_000L, op.startMs)
        assertEquals(170_000L, op.endMs)
        assertEquals("ass_style", op.source)
        assertEquals(1_290_000L, ed.startMs)
        assertEquals(1_380_000L, ed.endMs)
        assertEquals("ass_style", ed.source)
    }
}
