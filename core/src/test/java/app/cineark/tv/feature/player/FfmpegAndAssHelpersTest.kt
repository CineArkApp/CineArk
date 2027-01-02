package app.cineark.tv.feature.player

import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.text.SubtitleDecoderFactory
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.SubtitleTranscodingExtractorOutput
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.player.ass.ASS_MAX_RENDER_PIXELS
import app.cineark.tv.feature.player.ass.CineArkAssSubtitleParserFactory
import app.cineark.tv.feature.player.ass.ExtractionBitmapSkipSubtitleParserFactory
import app.cineark.tv.feature.player.ass.MkvCueFilterState
import app.cineark.tv.feature.player.ass.createCineArkAssHandler
import app.cineark.tv.feature.player.ass.extractAssIntroSegments
import app.cineark.tv.feature.player.ass.isExtraFontAttachment
import org.junit.Assert.assertArrayEquals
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

    @Test
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun extractionParserFactorySkipsEmbeddedBitmapSubtitlesButPreservesAssAndText() {
        val assHandler = createCineArkAssHandler()
        val baseFactory = CineArkAssSubtitleParserFactory(assHandler)
        val extractionFactory = ExtractionBitmapSkipSubtitleParserFactory(baseFactory)

        val pgs = Format.Builder()
            .setContainerMimeType(MimeTypes.VIDEO_MATROSKA)
            .setSampleMimeType(MimeTypes.APPLICATION_PGS)
            .build()
        val vobsub = Format.Builder()
            .setContainerMimeType(MimeTypes.VIDEO_MATROSKA)
            .setSampleMimeType(MimeTypes.APPLICATION_VOBSUB)
            .build()
        val dvbsub = Format.Builder()
            .setContainerMimeType(MimeTypes.VIDEO_MATROSKA)
            .setSampleMimeType(MimeTypes.APPLICATION_DVBSUBS)
            .build()
        val mkvAss = Format.Builder()
            .setContainerMimeType(MimeTypes.VIDEO_MATROSKA)
            .setSampleMimeType(MimeTypes.TEXT_SSA)
            .build()
        val srt = Format.Builder()
            .setContainerMimeType(MimeTypes.VIDEO_MATROSKA)
            .setSampleMimeType(MimeTypes.APPLICATION_SUBRIP)
            .build()

        // 解封装阶段跳过图形字幕转码，避免未选中 PGS/VobSub/DVBSub 拖垮 ExoPlayer:Loader
        assertFalse(extractionFactory.supportsFormat(pgs))
        assertFalse(extractionFactory.supportsFormat(vobsub))
        assertFalse(extractionFactory.supportsFormat(dvbsub))
        // 内封 MKV ASS 与纯文本字幕仍走原工厂，保证 assHandler.createTrack() 正常执行
        assertTrue(extractionFactory.supportsFormat(mkvAss))
        assertTrue(extractionFactory.supportsFormat(srt))
        // 外挂字幕工厂继续支持 PGS（懒加载）
        assertTrue(baseFactory.supportsFormat(pgs))
        // TextRenderer 按需解码路径（SubtitleDecoderFactory.DEFAULT）支持原始图形字幕
        assertTrue(SubtitleDecoderFactory.DEFAULT.supportsFormat(pgs))
        assertTrue(SubtitleDecoderFactory.DEFAULT.supportsFormat(vobsub))
        assertTrue(SubtitleDecoderFactory.DEFAULT.supportsFormat(dvbsub))

        // 验证 SubtitleTranscodingExtractorOutput 对 PGS 直接零转码透传原始格式与原始字节
        var emittedFormat: Format? = null
        val emittedBytes = java.io.ByteArrayOutputStream()
        var emittedTimeUs = -1L
        val recordingTrack = object : TrackOutput {
            override fun format(format: Format) { emittedFormat = format }
            override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
                val buf = ByteArray(length)
                val read = input.read(buf, 0, length)
                if (read > 0) emittedBytes.write(buf, 0, read)
                return read
            }
            override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
                val buf = ByteArray(length)
                data.readBytes(buf, 0, length)
                emittedBytes.write(buf)
            }
            override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
                emittedTimeUs = timeUs
            }
        }
        val extractorOutput = SubtitleTranscodingExtractorOutput(
            object : androidx.media3.extractor.ExtractorOutput {
                override fun track(id: Int, type: Int): TrackOutput = recordingTrack
                override fun endTracks() = Unit
                override fun seekMap(seekMap: androidx.media3.extractor.SeekMap) = Unit
            },
            extractionFactory,
        )
        val out = extractorOutput.track(42, androidx.media3.common.C.TRACK_TYPE_TEXT)
        out.format(pgs)
        val rawPgsPayload = byteArrayOf(0x16, 0x00, 0x0B, 0x07, 0x80.toByte(), 0x04, 0x38)
        out.sampleData(ParsableByteArray(rawPgsPayload), rawPgsPayload.size)
        out.sampleMetadata(12_345_000L, androidx.media3.common.C.BUFFER_FLAG_KEY_FRAME, rawPgsPayload.size, 0, null)

        assertEquals(MimeTypes.APPLICATION_PGS, emittedFormat?.sampleMimeType)
        assertArrayEquals(rawPgsPayload, emittedBytes.toByteArray())
        assertEquals(12_345_000L, emittedTimeUs)
    }

    @Test
    fun mkvCueFilterSkipsNonVideoCuesWhilePreservingAllEdgeCases() {
        fun addTrack(state: MkvCueFilterState, number: Int, type: Int) {
            state.onStartMasterElement(MkvCueFilterState.ID_TRACK_ENTRY)
            assertFalse(state.onIntegerElementShouldSkip(MkvCueFilterState.ID_TRACK_NUMBER, number.toLong()))
            assertFalse(state.onIntegerElementShouldSkip(MkvCueFilterState.ID_TRACK_TYPE, type.toLong()))
            assertFalse(state.onEndMasterElementShouldSkip(MkvCueFilterState.ID_TRACK_ENTRY))
        }

        fun feedCueTrackPositions(state: MkvCueFilterState, trackNumber: Int, clusterPos: Long): Boolean {
            state.onStartMasterElement(MkvCueFilterState.ID_CUE_TRACK_POSITIONS)
            assertFalse(state.onIntegerElementShouldSkip(MkvCueFilterState.ID_CUE_TRACK, trackNumber.toLong()))
            val skippedClusterPos = state.onIntegerElementShouldSkip(MkvCueFilterState.ID_CUE_CLUSTER_POSITION, clusterPos)
            val skippedRelPos = state.onIntegerElementShouldSkip(MkvCueFilterState.ID_CUE_RELATIVE_POSITION, 16L)
            val skippedEnd = state.onEndMasterElementShouldSkip(MkvCueFilterState.ID_CUE_TRACK_POSITIONS)
            assertEquals(skippedEnd, skippedClusterPos)
            assertEquals(skippedEnd, skippedRelPos)
            return skippedEnd
        }

        // 1. 常规 79 轨风格 MKV（视频轨 1 + 音轨 2 + PGS 字幕轨 42）：保留视频轨 Cue，跳过音轨与字幕轨 Cue
        val standard = MkvCueFilterState()
        standard.onStartMasterElement(MkvCueFilterState.ID_TRACKS)
        addTrack(standard, 1, MkvCueFilterState.MATROSKA_TRACK_TYPE_VIDEO)
        addTrack(standard, 2, MkvCueFilterState.MATROSKA_TRACK_TYPE_AUDIO)
        addTrack(standard, 42, MkvCueFilterState.MATROSKA_TRACK_TYPE_SUBTITLE)
        standard.onEndMasterElementShouldSkip(MkvCueFilterState.ID_TRACKS)

        standard.onStartMasterElement(MkvCueFilterState.ID_CUES)
        assertFalse("视频轨 1 Cue 必须保留", feedCueTrackPositions(standard, 1, 1000L))
        assertTrue("音轨 2 Cue 应跳过", feedCueTrackPositions(standard, 2, 1000L))
        assertTrue("字幕轨 42 Cue 应跳过", feedCueTrackPositions(standard, 42, 1000L))
        assertFalse("后续视频轨 1 Cue 必须保留", feedCueTrackPositions(standard, 1, 5000L))
        assertTrue("后续字幕轨 42 Cue 应跳过", feedCueTrackPositions(standard, 42, 5000L))
        standard.onEndMasterElementShouldSkip(MkvCueFilterState.ID_CUES)
        assertEquals(3, standard.skippedNonVideoCueCount)

        // 2. 多视频轨 MKV（主视频 1 + 副视频/封面 4 + 字幕 3）：保留全部视频轨 Cue，只跳过字幕轨
        val multiVideo = MkvCueFilterState()
        multiVideo.onStartMasterElement(MkvCueFilterState.ID_TRACKS)
        addTrack(multiVideo, 1, MkvCueFilterState.MATROSKA_TRACK_TYPE_VIDEO)
        addTrack(multiVideo, 3, MkvCueFilterState.MATROSKA_TRACK_TYPE_SUBTITLE)
        addTrack(multiVideo, 4, MkvCueFilterState.MATROSKA_TRACK_TYPE_VIDEO)
        multiVideo.onEndMasterElementShouldSkip(MkvCueFilterState.ID_TRACKS)

        multiVideo.onStartMasterElement(MkvCueFilterState.ID_CUES)
        assertFalse(feedCueTrackPositions(multiVideo, 1, 1000L))
        assertFalse("副视频轨 4 Cue 同样必须保留", feedCueTrackPositions(multiVideo, 4, 2000L))
        assertTrue("字幕轨 3 Cue 应跳过", feedCueTrackPositions(multiVideo, 3, 2000L))
        multiVideo.onEndMasterElementShouldSkip(MkvCueFilterState.ID_CUES)
        assertEquals(1, multiVideo.skippedNonVideoCueCount)

        // 3. 纯音频 MKA/MKV：无视频轨，自动关闭过滤
        val audioOnly = MkvCueFilterState()
        audioOnly.onStartMasterElement(MkvCueFilterState.ID_TRACKS)
        addTrack(audioOnly, 1, MkvCueFilterState.MATROSKA_TRACK_TYPE_AUDIO)
        audioOnly.onEndMasterElementShouldSkip(MkvCueFilterState.ID_TRACKS)
        audioOnly.onStartMasterElement(MkvCueFilterState.ID_CUES)
        assertFalse(feedCueTrackPositions(audioOnly, 1, 1000L))
        assertFalse(feedCueTrackPositions(audioOnly, 1, 5000L))
        audioOnly.onEndMasterElementShouldSkip(MkvCueFilterState.ID_CUES)
        assertEquals(0, audioOnly.skippedNonVideoCueCount)

        // 4. 畸形 MKV（有视频轨 1 但 ID_CUES 里 0 条视频索引，全为音轨 2）：seenAnyVideoCue=false 自动保底保留
        val noVideoCues = MkvCueFilterState()
        noVideoCues.onStartMasterElement(MkvCueFilterState.ID_TRACKS)
        addTrack(noVideoCues, 1, MkvCueFilterState.MATROSKA_TRACK_TYPE_VIDEO)
        addTrack(noVideoCues, 2, MkvCueFilterState.MATROSKA_TRACK_TYPE_AUDIO)
        noVideoCues.onEndMasterElementShouldSkip(MkvCueFilterState.ID_TRACKS)
        noVideoCues.onStartMasterElement(MkvCueFilterState.ID_CUES)
        assertFalse(feedCueTrackPositions(noVideoCues, 2, 1000L))
        assertFalse(feedCueTrackPositions(noVideoCues, 2, 5000L))
        noVideoCues.onEndMasterElementShouldSkip(MkvCueFilterState.ID_CUES)
        assertEquals(0, noVideoCues.skippedNonVideoCueCount)

        // 5. ID_CUES 出现在 ID_TRACKS 之前的罕见 MKV：尚未收集到视频轨，自动关闭过滤
        val cuesBeforeTracks = MkvCueFilterState()
        cuesBeforeTracks.onStartMasterElement(MkvCueFilterState.ID_CUES)
        assertFalse(feedCueTrackPositions(cuesBeforeTracks, 2, 1000L))
        cuesBeforeTracks.onEndMasterElementShouldSkip(MkvCueFilterState.ID_CUES)
        assertEquals(0, cuesBeforeTracks.skippedNonVideoCueCount)
    }
}
