package app.cineark.tv.feature.server

import app.cineark.tv.core.auth.store.db.ServerType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFilenameMetadataParserTest {

    private val parser = LibraryItemParser("https://emby.public.test", "tok", emby = true)

    @Test
    fun unprobedStrmVersionsFallbackToFilenameAndPathMetadata() {
        val raw = """
            {
              "Id": "m-aang",
              "Name": "安昂传奇：最后的气宗",
              "OriginalTitle": "The Legend of Aang: The Last Airbender",
              "ProductionYear": 2026,
              "Type": "Movie",
              "MediaSources": [
                {
                  "Id": "v-probed",
                  "Name": "安昂传奇：最后的气宗 (2026) - 2160p.WEB-DL.DV.P8.1.HEVC.DDP5.1",
                  "Container": "mkv",
                  "Bitrate": 23300000,
                  "Size": 17287243366,
                  "MediaStreams": [
                    {"Type": "Video", "Width": 3840, "Height": 2160, "Codec": "hevc", "VideoRange": "DOVI", "DvProfile": 8, "DvBlSignalCompatibilityId": 1},
                    {"Type": "Audio", "Index": 1, "Codec": "eac3", "Channels": 6, "ChannelLayout": "5.1"}
                  ]
                },
                {
                  "Id": "v-unprobed-name",
                  "Name": "安昂传奇：最后的气宗 (2026) - 2160p.WEB-DL.HEVC.10bit.HDR10.DDP5.1.Atmos",
                  "Container": "strm",
                  "MediaStreams": []
                },
                {
                  "Id": "v-unprobed-path",
                  "Name": "安昂传奇：最后的气宗 (2026) - 2160p",
                  "Path": "https://cdn.example.com/media/%E5%AE%89%E6%98%82%E4%BC%A0%E5%A5%87%EF%BC%9A%E6%9C%80%E5%90%8E%E7%9A%84%E6%B0%94%E5%AE%97%20(2026)%20-%202160p.HDR10%2B.DD%2B5.1.H.265.mkv?sign=1080p",
                  "Container": "strm"
                },
                {
                  "Id": "v-unprobed-nospec",
                  "Name": "安昂传奇：最后的气宗 (2026) - 导演剪辑版",
                  "Container": "strm",
                  "MediaStreams": []
                }
              ]
            }
        """.trimIndent()

        val item = parser.mapItem(Json.parseToJsonElement(raw).jsonObject)
        assertEquals(4, item.mediaVersions.size)

        // 1. 已探测版本保持 MediaStreams 真值，副标题剥离重复片名前缀
        val probed = item.mediaVersions[0]
        assertEquals("4K", probed.resolution)
        assertEquals("8.1", probed.dvProfile)
        assertEquals("DD+ 5.1", probed.audioSummary)
        assertEquals("HEVC", probed.videoCodec)
        val probedRow = formatDetailsVersionRow(probed, listOf(item.name, item.originalTitle!!), item.year)
        assertEquals("4K · DV P8.1 · DD+ 5.1", probedRow.primaryText)
        assertEquals("HEVC / 23.3 Mbps / 16.1 GB / 2160p.WEB-DL.DV.P8.1.HEVC.DDP5.1", probedRow.secondaryText)

        // 2. 未探测 .strm 从 Name 提取分辨率、HDR10、DD+ Atmos 5.1、HEVC
        val unprobedName = item.mediaVersions[1]
        assertEquals("4K", unprobedName.resolution)
        assertEquals("HDR10", unprobedName.videoRange)
        assertEquals("DD+ Atmos 5.1", unprobedName.audioSummary)
        assertEquals(listOf("DD+ Atmos"), unprobedName.audioCodecs)
        assertEquals(6, unprobedName.maxAudioChannels)
        assertEquals("HEVC", unprobedName.videoCodec)
        val unprobedRow = formatDetailsVersionRow(unprobedName, listOf(item.name), item.year)
        assertEquals("4K", unprobedRow.leadingText)
        assertEquals("4K · HDR10 · DD+ Atmos 5.1", unprobedRow.primaryText)
        assertEquals("HEVC / 2160p.WEB-DL.HEVC.10bit.HDR10.DDP5.1.Atmos", unprobedRow.secondaryText)

        // 3. Name 仅有 2160p 时继续从 URL Path 补齐 HDR10+ / DD+ 5.1 / HEVC，且忽略 query 里的 1080p
        val unprobedPath = item.mediaVersions[2]
        assertEquals("4K", unprobedPath.resolution)
        assertEquals("HDR10+", unprobedPath.videoRange)
        assertEquals("DD+ 5.1", unprobedPath.audioSummary)
        assertEquals("HEVC", unprobedPath.videoCodec)

        // 4. 无可解析参数版本：主标题仅展示去前缀差异名，副标题不重复显示全名
        val noSpec = item.mediaVersions[3]
        assertNull(noSpec.resolution)
        assertNull(noSpec.videoCodec)
        assertNull(noSpec.audioSummary)
        val noSpecRow = formatDetailsVersionRow(noSpec, listOf(item.name), item.year)
        assertEquals("导演剪辑版", noSpecRow.leadingText)
        assertEquals("导演剪辑版", noSpecRow.primaryText)
        assertEquals("未探测媒体信息", noSpecRow.secondaryText)
        assertEquals("导演剪辑版", formatVersionCapsuleLabel(noSpec, listOf(item.name), item.year))
    }

    @Test
    fun singleVersionUnprobedItemPopulatesLibraryItemBadgesWithoutMediaStreamsKey() {
        val raw = """
            {
              "Id": "m-single-strm",
              "Name": "沙丘2",
              "OriginalTitle": "Dune: Part Two",
              "ProductionYear": 2024,
              "Type": "Movie",
              "MediaSources": [
                {
                  "Id": "src-1",
                  "Name": "Dune.Part.Two.2024.2160p.UHD.BluRay.DV.P8.1.TrueHD.7.1.Atmos.HEVC.strm",
                  "Container": "strm"
                }
              ]
            }
        """.trimIndent()

        val item = parser.mapItem(Json.parseToJsonElement(raw).jsonObject)
        assertEquals("4K", item.resolution)
        assertEquals("DV+HDR10", item.videoRange)
        assertEquals("8.1", item.dvProfile)
        assertEquals("TrueHD | 7.1", item.audioSummary)
    }

    @Test
    fun mediaStreamsAlwaysTakePrecedenceOverFilenameFallback() {
        val raw = """
            {
              "Id": "m-precedence",
              "Name": "Sample",
              "Type": "Movie",
              "MediaSources": [
                {
                  "Id": "v-1",
                  "Name": "Sample.2025.2160p.HEVC.TrueHD.7.1.Atmos.mkv",
                  "MediaStreams": [
                    {"Type": "Video", "Width": 1920, "Height": 1080, "Codec": "h264", "VideoRange": "SDR"},
                    {"Type": "Audio", "Index": 1, "Codec": "aac", "Channels": 2, "ChannelLayout": "2.0"}
                  ]
                }
              ]
            }
        """.trimIndent()

        val ver = parser.mapItem(Json.parseToJsonElement(raw).jsonObject).mediaVersions.single()
        assertEquals("1080p", ver.resolution)
        assertEquals("H264", ver.videoCodec)
        assertEquals("SDR", ver.videoRange)
        assertEquals("AAC 2.0", ver.audioSummary)
    }

    @Test
    fun titlePrefixWordsDoNotCauseFalsePositiveMetadataParsing() {
        val raw = """
            {
              "Id": "m-4k-demo",
              "Name": "4K Demo",
              "ProductionYear": 2024,
              "Type": "Movie",
              "MediaSources": [
                {"Id": "v-bare", "Name": "4K Demo (2024)", "MediaStreams": []},
                {"Id": "v-1080", "Name": "4K Demo (2024) - 1080p.x264.AAC2.0", "MediaStreams": []}
              ]
            }
        """.trimIndent()

        val item = parser.mapItem(Json.parseToJsonElement(raw).jsonObject)
        assertNull(item.mediaVersions[0].resolution)
        assertEquals("1080p", item.mediaVersions[1].resolution)
        assertEquals(listOf(0, 1080), item.mediaVersions.map(::parseVersionHeight))
        val choices = item.mediaVersions + MediaVersion("low", "720p", resolution = "720p")
        assertEquals("v-1080", selectDefaultVideoVersion(choices, VideoVersionRule(resolution = "封顶 1080p"))?.id)
        assertEquals(1080, parseVersionHeight(MediaVersion("v", "8K Remaster 4320p", resolution = "1080p")))
        assertEquals(0, parseVersionHeight(MediaVersion("bare", "4K Demo (2024).mkv")))
        assertEquals(1080, parseVersionHeight(MediaVersion("v", "4K Demo (2024) - 1080p.x264")))
        assertEquals("H264", item.mediaVersions[1].videoCodec)
        assertEquals("AAC 2.0", item.mediaVersions[1].audioSummary)

        val y2kRaw = """
            {
              "Id": "m-y2k",
              "Name": "Y2K",
              "ProductionYear": 2024,
              "Type": "Movie",
              "MediaSources": [{"Id": "v-1", "Name": "Y2K (2024).strm"}]
            }
        """.trimIndent()
        val y2k = parser.mapItem(Json.parseToJsonElement(y2kRaw).jsonObject)
        assertNull(y2k.resolution)
        assertNull(y2k.mediaVersions.single().resolution)
        assertEquals(0, parseVersionHeight(y2k.mediaVersions.single()))
    }

    @Test
    fun resolutionAndVideoCodecParsersCoverRealWorldPatternsAndAvoidFalsePositives() {
        assertEquals("8K", parseResolutionFromText("Demo.4320p.AV1"))
        assertEquals("4K", parseResolutionFromText("2160p.WEB-DL.HEVC"))
        assertEquals("4K", parseResolutionFromText("4K高码率原盘"))
        assertEquals("4K", parseResolutionFromText("UHD.BluRay.REMUX"))
        assertEquals("1440p", parseResolutionFromText("Demo.1440p.VP9"))
        assertEquals("1080p", parseResolutionFromText("1080P国粤双语"))
        assertEquals("1080p", parseResolutionFromText("1080p.UHD.Rip.x264"))
        assertEquals("720p", parseResolutionFromText("Show.S01E01.720p.H264"))
        assertNull(parseResolutionFromText("BluRay.DTS-UHD.7.1"))
        assertNull(parseResolutionFromText("Room.1080.Director.Cut"))

        assertEquals("HEVC", parseVideoCodecFromText("2160p.H.265.10bit"))
        assertEquals("HEVC", parseVideoCodecFromText("2160p.x265.HDR"))
        assertEquals("HEVC", parseVideoCodecFromText("2160p.dvhe.08.06"))
        assertEquals("AV1", parseVideoCodecFromText("2160p.AV1.10bit"))
        assertEquals("H264", parseVideoCodecFromText("1080p.H.264.AAC"))
        assertEquals("H264", parseVideoCodecFromText("1080p.AVC.REMUX"))
        assertEquals("VP9", parseVideoCodecFromText("1440p.VP9"))
        assertEquals("VC1", parseVideoCodecFromText("1080p.VC-1.BluRay"))
        assertEquals("MPEG2", parseVideoCodecFromText("1080i.MPEG-2"))
    }

    @Test
    fun audioFilenameParserMatchesCodecsChannelsAndRejectsFalsePositives() {
        assertEquals("TrueHD Atmos 7.1", parseAudioFromText("2160p.TrueHD.7.1.Atmos.HEVC")?.summary)
        assertEquals("TrueHD Atmos 7.1", parseAudioFromText("2160p.TrueHD.Atmos.7.1.HEVC")?.summary)
        assertEquals("TrueHD Atmos 7.1", parseAudioFromText("2160p.7.1.TrueHD.Atmos.HEVC")?.summary)
        // 双音轨互不串台：TrueHD 不抢 DDP5.1 的 Atmos 或 5.1
        assertEquals("TrueHD 7.1", parseAudioFromText("2160p.TrueHD.7.1.DDP5.1.Atmos")?.summary)
        assertEquals("TrueHD Atmos", parseAudioFromText("2160p.TrueHD.Atmos.DDP5.1")?.summary)
        assertEquals("DD+ Atmos 5.1", parseAudioFromText("2160p.DDP5.1.Atmos.H265")?.summary)
        assertEquals("DD+ Atmos 5.1", parseAudioFromText("2160p.DDPA5.1.H265")?.summary)
        assertEquals("DD+ Atmos 5.1", parseAudioFromText("2160p.DDP5.1.H265.HDR.Atmos")?.summary)
        assertEquals("DD+ 5.1", parseAudioFromText("2160p.DD+5.1.HEVC")?.summary)
        assertEquals("DD+ 7.1", parseAudioFromText("1080p.E-AC-3.7.1.H264")?.summary)
        assertEquals("DD 5.1", parseAudioFromText("1080p.DD5.1.x264")?.summary)
        assertEquals("DD 5.1", parseAudioFromText("1080p.AC-3.5.1.x264")?.summary)
        assertEquals("DTS:X 7.1", parseAudioFromText("2160p.DTS-X.7.1.HEVC")?.summary)
        assertEquals("DTS:X 7.1", parseAudioFromText("2160p.DTS-UHD.7.1.HEVC")?.summary)
        assertEquals("DTS-HD MA 7.1", parseAudioFromText("2160p.DTS-HD.MA.7.1.HEVC")?.summary)
        assertEquals("DTS-HD HRA 5.1", parseAudioFromText("1080p.DTS-HD.HRA.5.1ch.x264")?.summary)
        assertEquals("DTS 5.1", parseAudioFromText("1080p.DTS.5.1.x264")?.summary)
        assertEquals("FLAC 2.0", parseAudioFromText("1080p.FLAC.2.0.x264")?.summary)
        assertEquals("PCM 5.1", parseAudioFromText("1080p.LPCM.5.1.AVC")?.summary)
        assertEquals("Opus 2.0", parseAudioFromText("1080p.OPUS.2.0.AV1")?.summary)
        assertEquals("AAC 2.0", parseAudioFromText("1080p.AAC2.0.H264")?.summary)
        assertEquals("Atmos 5.1", parseAudioFromText("2160p.Dolby.Atmos.5.1.HEVC")?.summary)

        // 假阳性防线
        assertEquals("TrueHD", parseAudioFromText("Evangelion.2.0.2009.1080p.BluRay.TrueHD.HEVC")?.summary)
        assertNull(parseAudioFromText("Classic.1999.1080p.DVDRip.x264"))
        assertNull(parseAudioFromText("Movie.2025.2160p.DV.P8.1.HEVC"))
        assertNull(parseAudioFromText("Movie.2025.2160p.2Audios.HEVC"))
    }

    @Test
    fun stripVersionTitlePrefixAndRowFormattingAvoidDuplication() {
        assertEquals(
            "2160p.WEB-DL.HEVC",
            stripVersionTitlePrefix(
                "安昂传奇：最后的气宗 (2026) - 2160p.WEB-DL.HEVC.mkv",
                listOf("安昂传奇", "安昂传奇：最后的气宗"),
                2026,
            ),
        )
        assertEquals(
            "2160p.Remux",
            stripVersionTitlePrefix(
                "安昂传奇 最后的气宗 (2026) - 2160p.Remux",
                listOf("安昂传奇：最后的气宗"),
                2026,
            ),
        )
        assertEquals(
            "2160p.UHD.BluRay.REMUX",
            stripVersionTitlePrefix(
                "Dune.Part.Two.2024.2160p.UHD.BluRay.REMUX.strm",
                listOf("沙丘2", "Dune: Part Two"),
                2024,
            ),
        )
        assertEquals(
            "2160p.WEB-DL",
            stripVersionTitlePrefix("Unknown Title (2026) - 2160p.WEB-DL"),
        )
        assertEquals(
            "2160p.WEB-DL.HEVC",
            stripVersionTitlePrefix(
                "安昂传奇：最后的气宗 (2026) - S01E01 - 2160p.WEB-DL.HEVC",
                listOf("安昂传奇：最后的气宗"),
                2026,
            ),
        )
        assertEquals(
            "Avatar2 - 1080p",
            stripVersionTitlePrefix("Avatar2 - 1080p", listOf("Avatar")),
        )
        assertEquals(
            "安昂传奇：最后的气宗 (2026)",
            stripVersionTitlePrefix("安昂传奇：最后的气宗 (2026)", listOf("安昂传奇：最后的气宗"), 2026),
        )

        // 缺少分辨率但有 HDR + 音频时，主行不塞入全名，副行展示去前缀版本名
        val hdrOnly = MediaVersion(
            id = "v-hdr",
            name = "安昂传奇：最后的气宗 (2026) - HDR10.DDP5.1",
            videoRange = "HDR10",
            audioSummary = "DD+ 5.1",
        )
        val hdrRow = formatDetailsVersionRow(hdrOnly, listOf("安昂传奇：最后的气宗"), 2026)
        assertNull(hdrRow.leadingText)
        assertEquals("HDR10 · DD+ 5.1", hdrRow.primaryText)
        assertEquals("HDR10.DDP5.1", hdrRow.secondaryText)

        // 分辨率与去前缀名称相同时不重复显示
        val resOnly = MediaVersion(
            id = "v-4k",
            name = "安昂传奇：最后的气宗 (2026) - 4K",
            resolution = "4K",
            container = "strm",
        )
        val resRow = formatDetailsVersionRow(resOnly, listOf("安昂传奇：最后的气宗"), 2026)
        assertEquals("4K", resRow.primaryText)
        assertEquals("未探测媒体信息", resRow.secondaryText)

        // 跨服候选同样剥离重复片名前缀且不把片名塞进 detailSpec
        val server = MediaServer("s1", "公服", "https://emby.test", ServerType.EMBY)
        val item = LibraryItem(
            id = "m1",
            name = "安昂传奇：最后的气宗",
            type = ItemType.MOVIE,
            year = 2026,
            mediaVersions = listOf(
                MediaVersion(
                    id = "v1",
                    name = "安昂传奇：最后的气宗 (2026) - 2160p.WEB-DL.HEVC.HDR10.DDP5.1",
                    container = "strm",
                    resolution = "4K",
                    videoRange = "HDR10",
                    videoCodec = "HEVC",
                    audioSummary = "DD+ 5.1",
                ),
            ),
        )
        val cand = buildCrossServerCandidates(server, item).single()
        assertEquals("4K · HDR10", cand.resolutionSpec)
        assertEquals("HEVC / DD+ 5.1", cand.detailSpec)
        assertFalse(cand.displayName.startsWith("安昂传奇"))
        assertTrue(cand.displayName.startsWith("2160p"))
    }

    @Test
    fun libraryItemParserResolvesCroppedWidescreenFourThreeAnd8kStreams() {
        val raw = """
            {
              "Id": "m-aspect-cases",
              "Name": "Aspect Ratio Test",
              "Type": "Movie",
              "MediaSources": [
                {
                  "Id": "v-4k-scope",
                  "Name": "Scope4K",
                  "MediaStreams": [{"Type": "Video", "Width": 3832, "Height": 1600, "Codec": "hevc"}]
                },
                {
                  "Id": "v-4k-43",
                  "Name": "Academy4K",
                  "MediaStreams": [{"Type": "Video", "Width": 2880, "Height": 2160, "Codec": "hevc"}]
                },
                {
                  "Id": "v-1080-43",
                  "Name": "Classic1080",
                  "MediaStreams": [{"Type": "Video", "Width": 1440, "Height": 1080, "Codec": "h264"}]
                },
                {
                  "Id": "v-8k-scope",
                  "Name": "Scope8K",
                  "MediaStreams": [{"Type": "Video", "Width": 7680, "Height": 3200, "Codec": "av1"}]
                },
                {
                  "Id": "v-1440",
                  "Name": "Qhd1440",
                  "MediaStreams": [{"Type": "Video", "Width": 2560, "Height": 1440, "Codec": "vp9"}]
                },
                {
                  "Id": "v-sd",
                  "Name": "Dvd480",
                  "MediaStreams": [{"Type": "Video", "Width": 854, "Height": 480, "Codec": "mpeg2video"}]
                }
              ]
            }
        """.trimIndent()

        val item = parser.mapItem(Json.parseToJsonElement(raw).jsonObject)
        assertEquals("4K", item.resolution)
        assertEquals(
            listOf("4K", "4K", "1080p", "8K", "1440p", "480p"),
            item.mediaVersions.map { it.resolution },
        )
        assertEquals(4320, parseVersionHeight(item.mediaVersions[3]))
    }
}
