package app.cineark.tv.feature.server

import androidx.media3.common.PlaybackException
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.model.DvProfileRisk
import app.cineark.tv.core.model.classifyDvProfileRisk
import app.cineark.tv.core.model.extractDvProfileFromCodecs
import app.cineark.tv.core.model.formatDynamicRangeLabel
import app.cineark.tv.core.model.normalizeDvProfile
import app.cineark.tv.feature.details.DetailsSpecBadgeItem
import app.cineark.tv.feature.details.buildDetailsSpecBadgeItems
import app.cineark.tv.feature.details.buildDetailsSpecBadges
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
        assertEquals("4K · DV P7.6 · 68.4 Mbps", formatVersionCapsuleLabel(vP76))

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
}
