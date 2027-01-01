package app.cineark.tv.feature.server

import androidx.media3.common.PlaybackException
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.model.DvProfileRisk
import app.cineark.tv.core.model.classifyDvProfileRisk
import app.cineark.tv.core.model.extractDvProfileFromCodecs
import app.cineark.tv.core.model.formatDetailedDynamicRangeLabel
import app.cineark.tv.core.model.formatDynamicRangeLabel
import app.cineark.tv.core.model.normalizeDvProfile
import app.cineark.tv.core.model.parseDvProfileFromText
import app.cineark.tv.core.model.parseEmbyDvSubType
import app.cineark.tv.feature.details.DetailsSpecBadgeItem
import app.cineark.tv.feature.details.buildDetailsSpecBadgeItems
import app.cineark.tv.feature.details.buildDetailsSpecBadges
import app.cineark.tv.feature.details.resolveCrossServerCandidateSpec
import app.cineark.tv.feature.player.DecoderFailureContext
import app.cineark.tv.feature.player.DecoderFallbackAction
import app.cineark.tv.feature.player.PlayerMediaStats
import app.cineark.tv.feature.player.decideDecoderFallback
import app.cineark.tv.feature.player.formatHudVideoCodec
import app.cineark.tv.feature.player.formatVideoCodecLabel
import app.cineark.tv.feature.player.isDolbyVisionCodecLabel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DolbyVisionProfileTest {

    private val parser = LibraryItemParser("https://emby.example.com", "tok", emby = true)

    private fun parseDvStream(fields: String): LibraryItem {
        val raw = """
            {"Id":"m","Name":"Movie","Type":"Movie","MediaSources":[
              {"Id":"v","Name":"4K","MediaStreams":[{"Type":"Video","Codec":"hevc",$fields}]}
            ]}
        """.trimIndent()
        return parser.mapItem(Json.parseToJsonElement(raw).jsonObject)
    }

    @Test
    fun preciseSubtypesFillOnlyMatchingMajorAndRespectExplicitCompatibility() {
        fun check(expected: String, fields: String) {
            val item = parseDvStream(fields)
            assertEquals(expected, item.dvProfile)
            assertEquals(expected, item.mediaVersions.single().dvProfile)
        }
        check("8.1", """"DvProfile":8,"ExtendedVideoSubType":"DoviProfile81"""")
        check("8.1", """"DvProfile":"P08","DvBlSignalCompatibilityId":0,"ExtendedVideoSubtype":"DoviProfile81"""")
        check("7.6", """"DvProfile":7,"ExtendedVideoSubType":"DoviProfile76"""")
        check("8.4", """"DvProfile":8,"ExtendedVideoSubTypeDescription":"Profile 8.4 (HLG)"""")
        check("8.4", """"DvProfile":8,"DvBlSignalCompatibilityId":4,"ExtendedVideoSubType":"DoviProfile81"""")
        check("8.2", """"DvProfile":"8.2","ExtendedVideoSubType":"DoviProfile81"""")
        check("5", """"DvProfile":5,"ExtendedVideoSubType":"DoviProfile81","VideoDoViTitle":"DV Profile 7.6"""")
        check("8", """"DvProfile":8,"DvLevel":1,"CodecTag":"dvhe.08.01"""")
    }

    @Test
    fun hlgBaseLayerIsDistinctFromHdr10InBadgesCachedVersionsAndAutomaticSelection() {
        val hlg = parseDvStream(""""ExtendedVideoSubType":"DoviProfile84","ExtendedVideoSubTypeDescription":"HLG"""")
        val hdr = parseDvStream(""""DvProfile":8,"ExtendedVideoSubType":"DoviProfile81"""")
        assertEquals("DV+HLG", hlg.videoRange)
        assertEquals("DV+HDR10", hdr.videoRange)
        val hlgVersion = hlg.mediaVersions.single().copy(id = "hlg")
        val hdrVersion = hdr.mediaVersions.single().copy(id = "hdr")
        assertEquals("DV+HLG", hlgVersion.videoRange)
        assertEquals("DV+HDR10", hdrVersion.videoRange)
        assertEquals("DV+HLG", resolveVersionRangeTag(hlgVersion.copy(videoRange = "DV+HDR10")))
        assertEquals("DV+HDR10", resolveVersionRangeTag(hdrVersion.copy(videoRange = "DV")))
        assertEquals("DV+HLG", inferVideoRangeFromText("Dolby Vision HLG"))
        assertEquals("HLG", inferVideoRangeFromText("HybridLogGamma"))
        assertEquals("DV", inferVideoRangeFromText("DV HDR10", "8.2"))
        assertEquals("DV", inferVideoRangeFromText("DV HDR10", "5"))
        val rule = VideoVersionRule(dynamicRange = "HDR10 优先", priority = "动态范围优先")
        assertEquals("hdr", selectDefaultVideoVersion(listOf(hlgVersion, hdrVersion), rule)?.id)
    }

    @Test
    fun libraryItemParserExtractsStructuredDvProfileAndIgnoresDvLevelAndZeroCompat() {
        val raw = """
            {
              "Id": "m-dv",
              "Name": "Dune Part Two",
              "Type": "Movie",
              "MediaSources": [
                {
                  "Id": "v-p76",
                  "Name": "Dune.2160p.Remux.mkv",
                  "MediaStreams": [
                    {
                      "Type": "Video",
                      "Width": 3840,
                      "Height": 2160,
                      "Codec": "hevc",
                      "VideoRange": "HDR",
                      "VideoRangeType": "DOVIWithHDR10",
                      "DvProfile": 7,
                      "DvBlSignalCompatibilityId": 6,
                      "DvLevel": 9
                    }
                  ]
                },
                {
                  "Id": "v-p81",
                  "Name": "Dune.2160p.WEB.mkv",
                  "MediaStreams": [
                    {
                      "Type": "Video",
                      "Width": 3840,
                      "Height": 2160,
                      "Codec": "hevc",
                      "VideoRange": "DOVI",
                      "DvProfile": 8,
                      "DvBlSignalCompatibilityId": 1,
                      "DvLevel": 6
                    }
                  ]
                },
                {
                  "Id": "v-p5",
                  "Name": "Dune.2160p.MA.mp4",
                  "MediaStreams": [
                    {
                      "Type": "Video",
                      "Width": 3840,
                      "Height": 2160,
                      "Codec": "hevc",
                      "VideoRange": "DOVI",
                      "DvProfile": 5,
                      "DvBlSignalCompatibilityId": 0,
                      "DvLevel": 6
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val item = parser.mapItem(Json.parseToJsonElement(raw).jsonObject)
        assertEquals("7.6", item.dvProfile)
        assertEquals("DV+HDR10", item.videoRange)
        assertEquals("7.6", item.mediaVersions[0].dvProfile)
        assertEquals("8.1", item.mediaVersions[1].dvProfile)
        assertEquals("5", item.mediaVersions[2].dvProfile)
    }

    @Test
    fun libraryItemParserSupportsTextFallbackAndRejectsDdpFalsePositive() {
        val raw = """
            {
              "Id": "m-txt",
              "Name": "Sample",
              "Type": "Movie",
              "MediaSources": [
                {
                  "Id": "v-title",
                  "Name": "Movie.mkv",
                  "MediaStreams": [
                    {
                      "Type": "Video",
                      "Width": 3840,
                      "VideoDoViTitle": "DV Profile 7.6 (HDR10)"
                    }
                  ]
                },
                {
                  "Id": "v-name-81",
                  "Name": "Movie.2160p.DV.P8.1.HDR10.mkv",
                  "MediaStreams": [
                    { "Type": "Video", "Width": 3840 }
                  ]
                },
                {
                  "Id": "v-name-7",
                  "Name": "Movie.2160p.DV.P7.FEL.mkv",
                  "MediaStreams": [
                    { "Type": "Video", "Width": 3840 }
                  ]
                },
                {
                  "Id": "v-ddp51",
                  "Name": "Movie.2160p.DV.DDP5.1.mkv",
                  "MediaStreams": [
                    { "Type": "Video", "Width": 3840, "VideoRange": "DOVI" }
                  ]
                }
              ]
            }
        """.trimIndent()

        val item = parser.mapItem(Json.parseToJsonElement(raw).jsonObject)
        assertEquals("7.6", item.dvProfile)
        assertEquals("7.6", item.mediaVersions[0].dvProfile)
        assertEquals("8.1", item.mediaVersions[1].dvProfile)
        assertEquals("7", item.mediaVersions[2].dvProfile)
        assertNull(item.mediaVersions[3].dvProfile)
        assertEquals("DV", item.mediaVersions[3].videoRange)

        // mergeLibraryItemPreservingExisting preserves dvProfile when fresh lacks it.
        val merged = mergeLibraryItemPreservingExisting(
            base = item,
            fresh = item.copy(dvProfile = null),
        )
        assertEquals("7.6", merged.dvProfile)
    }

    @Test
    fun extractDvProfileFromCodecsExtractsOnlyMajorProfileNeverLevel() {
        assertEquals("7", extractDvProfileFromCodecs("dvhe.07.06"))
        assertEquals("8", extractDvProfileFromCodecs("dvh1.08.09"))
        assertEquals("5", extractDvProfileFromCodecs("dvhe.05.06"))
        assertEquals("9", extractDvProfileFromCodecs("dvav.09.01"))
        assertNull(extractDvProfileFromCodecs("hev1.2.4.L153"))
        assertNull(extractDvProfileFromCodecs(null))
    }

    @Test
    fun formatDynamicRangeLabelAndRiskClassificationMatchSchemeA() {
        assertEquals("DV P7.6", formatDynamicRangeLabel("DV+HDR10", "7.6"))
        assertEquals(DvProfileRisk.WARN, classifyDvProfileRisk("7.6"))

        assertEquals("DV P8.1", formatDynamicRangeLabel("DV+HDR10", "8.1"))
        assertEquals(DvProfileRisk.SAFE, classifyDvProfileRisk("8.1"))

        assertEquals("DV P5", formatDynamicRangeLabel("DV", "5"))
        assertEquals(DvProfileRisk.INFO, classifyDvProfileRisk("5"))

        assertEquals("HDR10+", formatDynamicRangeLabel("HDR10+", null))
        assertEquals(DvProfileRisk.NONE, classifyDvProfileRisk(null))

        assertEquals("DV", formatDynamicRangeLabel("DV", null))
        assertEquals("DV", formatDynamicRangeLabel("DV+HDR10", null))
        assertEquals("DV", formatDynamicRangeLabel("DV+HLG", null))
        assertEquals("Dolby Vision P8.1", formatDetailedDynamicRangeLabel("DV+HDR10", "8.1"))
        assertEquals("DV (HDR10 兼容)", formatDetailedDynamicRangeLabel("DV+HDR10", null))
        assertEquals("DV (HLG 兼容)", formatDetailedDynamicRangeLabel("DV+HLG", null))
        assertEquals("Dolby Vision", formatDetailedDynamicRangeLabel("DV", null))
        assertEquals("HDR10+", formatDetailedDynamicRangeLabel("HDR10+", null))
        assertEquals("5", normalizeDvProfile("5.0"))
        assertEquals("7.6", normalizeDvProfile("P07.06"))
    }

    @Test
    fun versionCapsuleDetailsBadgesAndCrossServerCandidatesUseCompactDvProfile() {
        val vP76 = MediaVersion(
            id = "v-p76",
            name = "UHD Remux",
            resolution = "4K",
            videoRange = "DV+HDR10",
            dvProfile = "7.6",
            audioSummary = "TrueHD Atmos 7.1",
            bitrate = 68_400_000L,
        )
        val vHdr10 = MediaVersion(
            id = "v-hdr",
            name = "HDR10",
            resolution = "4K",
            videoRange = "HDR10",
            dvProfile = null,
            audioSummary = "DD+ 5.1",
            bitrate = 22_000_000L,
        )
        val vDvNoProfile = MediaVersion(
            id = "v-dv-noprofile",
            name = "UHD DV",
            resolution = "4K",
            videoRange = "DV+HDR10",
            dvProfile = null,
            audioSummary = "DD+ 5.1",
            bitrate = 24_500_000L,
        )
        assertEquals("4K · DV P7.6 · 68.4 Mbps", formatVersionCapsuleLabel(vP76))
        assertEquals("4K · DV · 24.5 Mbps", formatVersionCapsuleLabel(vDvNoProfile))
        val noProfileInfo = formatDetailsMediaInfo(
            LibraryItem(id = "m-np", name = "Test", type = ItemType.MOVIE, mediaVersions = listOf(vDvNoProfile)),
            vDvNoProfile,
        )
        assertEquals(
            "DV (HDR10 兼容)",
            noProfileInfo?.videoTiles?.firstOrNull { it.label == "动态范围" }?.value,
        )

        val item = LibraryItem(
            id = "m1",
            name = "Dune 2",
            type = ItemType.MOVIE,
            resolution = "4K",
            videoRange = "DV+HDR10",
            dvProfile = "7.6",
            audioSummary = "TrueHD Atmos 7.1",
            mediaVersions = listOf(vP76, vHdr10),
        )
        val p76Badges = buildDetailsSpecBadgeItems(vP76, null, item, item, hasMultiVersion = true)
        assertEquals(
            listOf(
                DetailsSpecBadgeItem.Plain("4K"),
                DetailsSpecBadgeItem.DolbyVision("7.6"),
                DetailsSpecBadgeItem.Plain("TrueHD Atmos 7.1"),
            ),
            p76Badges,
        )
        assertEquals(
            listOf("4K", "DV P7.6", "TrueHD Atmos 7.1"),
            buildDetailsSpecBadges(vP76, null, item, item, hasMultiVersion = true),
        )

        // Switching to a non-DV version in multi-version mode must not leak Version 0's DV profile.
        val hdrBadges = buildDetailsSpecBadgeItems(vHdr10, null, item, item, hasMultiVersion = true)
        assertEquals(
            listOf(
                DetailsSpecBadgeItem.Plain("4K"),
                DetailsSpecBadgeItem.Plain("HDR10"),
                DetailsSpecBadgeItem.Plain("DD+ 5.1"),
            ),
            hdrBadges,
        )

        val srv = MediaServer("s1", "NAS", "https://nas.local", ServerType.EMBY)
        val candidates = buildCrossServerCandidates(srv, item)
        assertTrue(candidates[0].resolutionSpec.contains("DV P7.6"))
        assertFalse(candidates[1].resolutionSpec.contains("DV"))
    }

    @Test
    fun playerCodecLabelsHudFormattingAndFallbackPolicyStaySafe() {
        assertEquals("DV P7", formatVideoCodecLabel("video/dolby-vision", "dvhe.07.06", dvFallbackActive = false))
        assertEquals("DV P7→HEVC", formatVideoCodecLabel("video/dolby-vision", "dvhe.07.06", dvFallbackActive = true))
        assertEquals("DV P8→HEVC", formatVideoCodecLabel("video/dolby-vision", "dvh1.08.09", dvFallbackActive = true))
        assertEquals("DV P9→AVC", formatVideoCodecLabel("video/dolby-vision", "dvav.09.01", dvFallbackActive = true))

        val normalStats = PlayerMediaStats(
            videoWidth = 3840,
            videoHeight = 2160,
            videoCodec = "DV P7",
            dvProfile = "7",
            dvFallbackActive = false,
            videoBaseCodec = "HEVC",
        )
        assertEquals("DV P7.6 (HEVC)", formatHudVideoCodec(normalStats, serverDvProfile = "7.6"))
        assertEquals("DV P7 (HEVC)", formatHudVideoCodec(normalStats, serverDvProfile = null))

        val fallbackStats = normalStats.copy(videoCodec = "DV P7→HEVC", dvFallbackActive = true)
        assertEquals("DV P7.6→HEVC", formatHudVideoCodec(fallbackStats, serverDvProfile = "7.6"))

        assertTrue(isDolbyVisionCodecLabel("DV"))
        assertTrue(isDolbyVisionCodecLabel("DV P7"))
        assertTrue(isDolbyVisionCodecLabel("DV P7.6 (HEVC)"))
        assertFalse(isDolbyVisionCodecLabel("DV P7.6→HEVC"))
        assertFalse(isDolbyVisionCodecLabel("HEVC"))

        val ambiguousDvFail = DecoderFailureContext(
            errorCode = PlaybackException.ERROR_CODE_DECODING_FAILED,
            errorCodeName = "ERROR_CODE_DECODING_FAILED",
            isVideoDecoderException = true,
            currentVideoCodecLabel = "DV P7",
        )
        assertEquals(
            DecoderFallbackAction.FALLBACK_DOLBY_VISION_TO_BASE,
            decideDecoderFallback(
                failure = ambiguousDvFail,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = false,
            ),
        )
        val alreadyDegraded = ambiguousDvFail.copy(currentVideoCodecLabel = "DV P7.6→HEVC")
        assertEquals(
            DecoderFallbackAction.NONE,
            decideDecoderFallback(
                failure = alreadyDegraded,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = false,
            ),
        )
        val hudLabelFail = ambiguousDvFail.copy(currentVideoCodecLabel = "DV P7.6 (HEVC)")
        assertEquals(
            DecoderFallbackAction.FALLBACK_DOLBY_VISION_TO_BASE,
            decideDecoderFallback(
                failure = hudLabelFail,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = false,
            ),
        )
    }

    @Test
    fun libraryItemParserExtractsEmbyExtendedVideoSubTypesAndDescription() {
        val raw = """
            {
              "Id": "m-emby-dv",
              "Name": "Top Gun: Maverick",
              "Type": "Movie",
              "MediaSources": [
                {
                  "Id": "v-emby-p76",
                  "Name": "4K",
                  "Bitrate": 78400000,
                  "MediaStreams": [
                    {
                      "Type": "Video",
                      "Width": 3840,
                      "Height": 2160,
                      "Codec": "hevc",
                      "VideoRange": "Dolby Vision",
                      "DisplayTitle": "4K HEVC Dolby Vision",
                      "ExtendedVideoType": "DolbyVision",
                      "ExtendedVideoSubType": "DoviProfile76",
                      "ExtendedVideoSubTypeDescription": "Profile 7.6 (HDR10 compatible)"
                    },
                    {
                      "Type": "Audio",
                      "Index": 1,
                      "Codec": "truehd",
                      "Channels": 8,
                      "ChannelLayout": "7.1",
                      "IsDefault": true
                    }
                  ]
                },
                {
                  "Id": "v-emby-hdr10",
                  "Name": "4K HDR",
                  "Bitrate": 25300000,
                  "MediaStreams": [
                    {
                      "Type": "Video",
                      "Width": 3840,
                      "Height": 2160,
                      "Codec": "hevc",
                      "VideoRange": "HDR",
                      "DisplayTitle": "4K HEVC HDR",
                      "ExtendedVideoType": "Hdr10",
                      "ExtendedVideoSubType": "Hdr10",
                      "ExtendedVideoSubTypeDescription": "HDR 10"
                    }
                  ]
                },
                {
                  "Id": "v-emby-p81-desc",
                  "Name": "4K WEB",
                  "MediaStreams": [
                    {
                      "Type": "Video",
                      "Width": 3840,
                      "Height": 2160,
                      "Codec": "hevc",
                      "VideoRange": "Dolby Vision",
                      "ExtendedVideoType": "DolbyVision",
                      "ExtendedVideoSubTypeDescription": "Profile 8.1 (HDR10 compatible)"
                    }
                  ]
                },
                {
                  "Id": "v-emby-p50-lower",
                  "Name": "4K Stream",
                  "MediaStreams": [
                    {
                      "Type": "Video",
                      "Width": 3840,
                      "Height": 2160,
                      "Codec": "hevc",
                      "VideoRange": "Dolby Vision",
                      "ExtendedVideoType": "DolbyVision",
                      "ExtendedVideoSubtype": "DoviProfile50"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val item = parser.mapItem(Json.parseToJsonElement(raw).jsonObject)
        assertEquals("7.6", item.dvProfile)
        assertEquals("DV+HDR10", item.videoRange)

        val v0 = item.mediaVersions[0]
        assertEquals("7.6", v0.dvProfile)
        assertEquals("DV+HDR10", v0.videoRange)
        assertEquals("4K · DV P7.6 · 78.4 Mbps", formatVersionCapsuleLabel(v0))
        assertEquals(
            listOf(
                DetailsSpecBadgeItem.Plain("4K"),
                DetailsSpecBadgeItem.DolbyVision("7.6"),
                DetailsSpecBadgeItem.Plain("TrueHD 7.1"),
            ),
            buildDetailsSpecBadgeItems(v0, null, item, item, hasMultiVersion = true),
        )

        val v1 = item.mediaVersions[1]
        assertNull(v1.dvProfile)
        assertEquals("HDR10", v1.videoRange)

        val v2 = item.mediaVersions[2]
        assertEquals("8.1", v2.dvProfile)
        assertEquals("DV+HDR10", v2.videoRange)

        val v3 = item.mediaVersions[3]
        assertEquals("5", v3.dvProfile)
        assertEquals("DV", v3.videoRange)
    }

    @Test
    fun libraryItemParserFallsBackToPathBasenameWithoutDirectoryLeakage() {
        val raw = """
            {
              "Id": "m-path",
              "Name": "Path Fallback Movie",
              "Type": "Movie",
              "MediaSources": [
                {
                  "Id": "v-path-dv",
                  "Name": "4K",
                  "Path": "/media/movies/Top.Gun.2022/Top.Gun.2022.2160p.UHD.BluRay.DV.Profile.7.6.mkv",
                  "MediaStreams": [
                    { "Type": "Video", "Width": 3840, "Height": 2160, "Codec": "hevc", "VideoRange": "Dolby Vision" }
                  ]
                },
                {
                  "Id": "v-dir-trap",
                  "Name": "4K SDR",
                  "Path": "/media/DV.P7.6/Movie.2022.2160p.SDR.mkv",
                  "MediaStreams": [
                    { "Type": "Video", "Width": 3840, "Height": 2160, "Codec": "hevc", "VideoRange": "SDR" }
                  ]
                }
              ]
            }
        """.trimIndent()

        val item = parser.mapItem(Json.parseToJsonElement(raw).jsonObject)
        assertEquals("7.6", item.dvProfile)
        assertEquals("7.6", item.mediaVersions[0].dvProfile)
        assertNull(item.mediaVersions[1].dvProfile)
        assertEquals("SDR", item.mediaVersions[1].videoRange)
    }

    @Test
    fun parseEmbyDvSubTypeAndTextFallbackCoverVariantsWithoutFalsePositives() {
        assertEquals("7.6", parseEmbyDvSubType("DoviProfile76"))
        assertEquals("8.1", parseEmbyDvSubType("DoviProfile81"))
        assertEquals("8.4", parseEmbyDvSubType("DoviProfile84"))
        assertEquals("5", parseEmbyDvSubType("DoviProfile50"))
        assertEquals("4.2", parseEmbyDvSubType("DoviProfile42"))
        assertEquals("9.2", parseEmbyDvSubType("DoviProfile92"))
        assertEquals("1", parseEmbyDvSubType("DoviProfile10"))
        assertEquals("10", parseEmbyDvSubType("DoviProfile100"))
        assertEquals("10.1", parseEmbyDvSubType("DoviProfile101"))
        assertEquals("7", parseEmbyDvSubType("DoviProfile7"))
        assertEquals("7.6", parseEmbyDvSubType("DoviProfile7.6"))
        assertNull(parseEmbyDvSubType("DoviProfile02"))
        assertNull(parseEmbyDvSubType("Hdr10"))
        assertNull(parseEmbyDvSubType("None"))

        // Text variants that previously failed to match
        assertEquals("8.1", parseDvProfileFromText("Movie.2024.2160p.DV.Profile.8.1.HDR10.mkv"))
        assertEquals("7.6", parseDvProfileFromText("Movie.2024.2160p.DoVi_Profile_7.6.mkv"))
        assertEquals("8.1", parseDvProfileFromText("4K HEVC DV/P8.1"))
        assertEquals("7.6", parseDvProfileFromText("Movie.2024.Dolby.Vision.P07.06.mkv"))
        assertEquals("8.1", parseDvProfileFromText("Movie.2024.2160p.P8.1.DV.mkv"))
        assertEquals("7", parseDvProfileFromText("Movie.2024.2160p.P7.FEL.DV.mkv"))
        assertEquals("8.1", parseDvProfileFromText("Movie.2024.2160p.DV8.1.HDR.mkv"))
        assertEquals("7.6", parseDvProfileFromText("Movie.2024.2160p.DoVi7.6.mkv"))
        assertEquals("7", parseDvProfileFromText("Movie.2024.2160p.DV7.mkv"))
        assertEquals("5", parseDvProfileFromText("Movie.2024.2160p.DV5.mkv"))
        assertEquals("7.6", parseDvProfileFromText("Movie.2024.DV.HDR10Plus.HEVC.TrueHD.Atmos.7.1.P7.6.mkv"))
        assertEquals("8.1", parseDvProfileFromText("Movie.2024.2160p.DV.8.1.mkv"))
        assertEquals("8.1", parseDvProfileFromText("4K Dolby Vision 8.1 HEVC"))
        assertEquals("7.6", parseDvProfileFromText("Movie 2024 DoVi 7.6 HDR.mkv"))
        assertEquals("8.4", parseDvProfileFromText("Movie.2024.DV_8.4.HLG.mkv"))

        // Audio channels, codec profiles, and episode numbers must never false-positive
        assertNull(parseDvProfileFromText("Movie.2024.2160p.DV.DDP5.1.mkv"))
        assertNull(parseDvProfileFromText("Movie.2024.2160p.DV.DDP7.1.mkv"))
        assertNull(parseDvProfileFromText("Movie.2024.2160p.DV.5.1.mkv"))
        assertNull(parseDvProfileFromText("Movie.2024.2160p.DV.7.1.mkv"))
        assertNull(parseDvProfileFromText("Movie.2024.2160p.DV 5.1.mkv"))
        assertNull(parseDvProfileFromText("Movie.2024.2160p.DV 7.1.mkv"))
        assertNull(parseDvProfileFromText("Movie.2024.2160p.DV.8.1.2.mkv"))
        assertNull(parseDvProfileFromText("Movie.2024.2160p.DV5.1.mkv"))
        assertNull(parseDvProfileFromText("Movie.2024.2160p.DV7.1.mkv"))
        assertNull(parseDvProfileFromText("Movie.2024.Dolby.Atmos.High.Profile.5.1.mkv"))
        assertNull(parseDvProfileFromText("Show.S01EP7.DV.2160p.mkv"))
        assertNull(parseDvProfileFromText("Movie.2024.DVDRip.mkv"))
        assertNull(parseDvProfileFromText("HEVC Main Profile 10"))
    }

    @Test
    fun missingDvSubTypeUsesPhysicalTransferForBaseLayerWithoutFabricatingProfile() {
        // Real-world Emby server payload missing ExtendedVideoSubType (e.g. custom/STRM backend):
        // PQ + BT.2020 signals HDR10 base layer (DV+HDR10), without fabricating P7 vs P8.
        val pqDv = parseDvStream(
            """"VideoRange":"DolbyVision","ExtendedVideoType":"DolbyVision","ColorTransfer":"smpte2084","ColorPrimaries":"bt2020","ColorSpace":"bt2020nc","DisplayTitle":"4K Dolby Vision HEVC""""
        )
        assertNull(pqDv.dvProfile)
        assertNull(pqDv.mediaVersions.single().dvProfile)
        assertEquals("DV+HDR10", pqDv.videoRange)
        assertEquals("DV+HDR10", pqDv.mediaVersions.single().videoRange)

        val hlgDv = parseDvStream(
            """"VideoRange":"DolbyVision","ExtendedVideoType":"DolbyVision","ColorTransfer":"arib-std-b67","ColorPrimaries":"bt2020""""
        )
        assertNull(hlgDv.dvProfile)
        assertEquals("DV+HLG", hlgDv.videoRange)

        // Explicit Profile 5 must still resolve to pure DV even if a muxer tags smpte2084.
        val explicitP5 = parseDvStream(
            """"VideoRange":"DolbyVision","ExtendedVideoType":"DolbyVision","ExtendedVideoSubType":"DoviProfile50","ColorTransfer":"smpte2084","ColorPrimaries":"bt2020""""
        )
        assertEquals("5", explicitP5.dvProfile)
        assertEquals("DV", explicitP5.videoRange)

        // Generic Jellyfin DOVI with no ColorTransfer must remain pure DV (not DV+HDR10).
        val genericDv = parseDvStream(
            """"VideoRange":"HDR","VideoRangeType":"DOVI""""
        )
        assertNull(genericDv.dvProfile)
        assertEquals("DV", genericDv.videoRange)

        // Emby 4.11+ DolbyVisionProfile / DolbyVisionBlSignalCompatibilityId alias support.
        val aliasDv = parseDvStream(
            """"VideoRange":"DolbyVision","DolbyVisionProfile":8,"DolbyVisionBlSignalCompatibilityId":1"""
        )
        assertEquals("8.1", aliasDv.dvProfile)
        assertEquals("DV+HDR10", aliasDv.videoRange)
    }

    @Test
    fun crossServerCandidateSpecDoesNotLeakPrimaryVersionDvProfileOntoSdrOrHdrVersions() {
        val vDv = MediaVersion(
            id = "v-dv",
            name = "2160p.DV.HDR.mkv",
            resolution = "4K",
            videoRange = "DV+HDR10",
            dvProfile = "8.1",
            bitrate = 23_334_642L,
            sizeBytes = 17_297_069_129L,
        )
        val vSdr = MediaVersion(
            id = "v-sdr",
            name = "2160p.SDR.mkv",
            resolution = "4K",
            videoRange = "SDR",
            dvProfile = null,
            bitrate = 19_754_666L,
            sizeBytes = 14_643_370_906L,
        )
        val multiItem = LibraryItem(
            id = "1211104",
            name = "Avatar Aang",
            type = ItemType.MOVIE,
            resolution = "4K",
            videoRange = "DV+HDR10",
            dvProfile = "8.1",
            mediaVersions = listOf(vDv, vSdr),
        )
        val srv = MediaServer("s1", "TFTV", "https://tftv.example", ServerType.EMBY)
        val candidates = buildCrossServerCandidates(srv, multiItem, labelPrefix = "本服 · ")
        assertEquals(2, candidates.size)

        val spec0 = resolveCrossServerCandidateSpec(candidates[0])
        assertEquals("4K", spec0.leadingResolution)
        assertEquals("DV+HDR10", spec0.videoRange)
        assertEquals("8.1", spec0.dvProfile)

        // Version 1 (SDR) must NOT inherit Version 0's DV P8.1 profile or DV range.
        val spec1 = resolveCrossServerCandidateSpec(candidates[1])
        assertEquals("4K", spec1.leadingResolution)
        assertEquals("SDR", spec1.videoRange)
        assertNull(spec1.dvProfile)

        // Default candidate without MediaVersion still falls back to item-level DV profile.
        val singleFallbackItem = multiItem.copy(mediaVersions = emptyList())
        val defaultCand = buildCrossServerCandidates(srv, singleFallbackItem).single()
        val defaultSpec = resolveCrossServerCandidateSpec(defaultCand)
        assertEquals("4K", defaultSpec.leadingResolution)
        assertEquals("DV+HDR10", defaultSpec.videoRange)
        assertEquals("8.1", defaultSpec.dvProfile)
    }
}
