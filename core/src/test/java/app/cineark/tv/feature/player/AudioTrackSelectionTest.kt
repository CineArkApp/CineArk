package app.cineark.tv.feature.player

import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioTrackSelectionTest {

    @Test
    fun topGunMaverickPrefersEnglishTrueHd71OverDefaultChineseDd51() {
        val tracks = listOf(
            MediaAudioTrack(
                streamIndex = 1,
                audioOrderIndex = 0,
                language = "chi",
                title = "国语 DD 5.1",
                codec = "AC3",
                channelLayout = "5.1",
                channels = 6,
                isDefault = true,
            ),
            MediaAudioTrack(
                streamIndex = 2,
                audioOrderIndex = 1,
                language = "eng",
                title = "English TrueHD 7.1 Atmos",
                codec = "TrueHD",
                channelLayout = "7.1",
                channels = 8,
                isDefault = false,
            ),
        )

        // 设置「无损源码优先」+ 有原片名线索 -> 选中英语 TrueHD 7.1
        val losslessWithTitle = AudioTrackPreferencePolicy(
            audioCodec = "无损源码优先",
            originalTitleHint = "Top Gun: Maverick",
        )
        assertEquals(1, selectPreferredAudioTrack(tracks, losslessWithTitle)?.audioOrderIndex)

        // 设置「无损源码优先」+ 无原片名/原语言线索 -> 仍因无损编码优先选中 TrueHD 7.1
        val losslessNoMeta = AudioTrackPreferencePolicy(audioCodec = "无损源码优先")
        assertEquals(1, selectPreferredAudioTrack(tracks, losslessNoMeta)?.audioOrderIndex)

        // 编码/声道均为「不限」+ 有英文原片名 -> 原声优先，仍选中英语原声而非默认国语轨
        val autoOriginal = AudioTrackPreferencePolicy(originalTitleHint = "Top Gun: Maverick")
        assertEquals(1, selectPreferredAudioTrack(tracks, autoOriginal)?.audioOrderIndex)
    }

    @Test
    fun prefersOriginalLanguageWhenCodecAndChannelsTieEvenIfDubIsDefault() {
        val tracks = listOf(
            MediaAudioTrack(
                streamIndex = 1,
                audioOrderIndex = 0,
                language = "chi",
                title = "中文 TrueHD 7.1",
                codec = "TrueHD",
                channels = 8,
                isDefault = true,
            ),
            MediaAudioTrack(
                streamIndex = 2,
                audioOrderIndex = 1,
                language = "eng",
                title = "English TrueHD 7.1",
                codec = "TrueHD",
                channels = 8,
                isDefault = false,
            ),
        )
        val policy = AudioTrackPreferencePolicy(
            audioCodec = "无损源码优先",
            originalTitleHint = "Top Gun: Maverick",
        )
        assertEquals(1, selectPreferredAudioTrack(tracks, policy)?.audioOrderIndex)
    }

    @Test
    fun respectsOriginalLanguageForChineseJapaneseKoreanAndCantoneseWorks() {
        // 华语片：国语 TrueHD 7.1 胜过默认国语 DD 5.1 及英语配音 TrueHD 7.1
        val chineseMovieTracks = listOf(
            MediaAudioTrack(1, 0, language = "chi", title = "国语 DD 5.1", codec = "AC3", channels = 6, isDefault = true),
            MediaAudioTrack(2, 1, language = "chi", title = "国语 TrueHD 7.1", codec = "TrueHD", channels = 8, isDefault = false),
            MediaAudioTrack(3, 2, language = "eng", title = "English TrueHD 7.1", codec = "TrueHD", channels = 8, isDefault = false),
        )
        assertEquals(
            1,
            selectPreferredAudioTrack(
                chineseMovieTracks,
                AudioTrackPreferencePolicy(audioCodec = "无损源码优先", originalTitleHint = "流浪地球2"),
            )?.audioOrderIndex,
        )

        // 港片（TMDB original_language = "cn"）：同规格下粤语优先于国语
        val hkTracks = listOf(
            MediaAudioTrack(1, 0, language = "chi", title = "国语 TrueHD 5.1", codec = "TrueHD", channels = 6, isDefault = true),
            MediaAudioTrack(2, 1, language = "chi", title = "粤语 TrueHD 5.1", codec = "TrueHD", channels = 6, isDefault = false),
        )
        assertEquals(
            1,
            selectPreferredAudioTrack(
                hkTracks,
                AudioTrackPreferencePolicy(audioCodec = "无损源码优先", originalLanguageHint = "cn", originalTitleHint = "无间道"),
            )?.audioOrderIndex,
        )

        // 日本动画：日语原声胜过默认国配
        val animeTracks = listOf(
            MediaAudioTrack(1, 0, language = "chi", title = "公映国配 AC3 5.1", codec = "AC3", channels = 6, isDefault = true),
            MediaAudioTrack(2, 1, language = "jpn", title = "日语原声 FLAC 5.1", codec = "FLAC", channels = 6, isDefault = false),
        )
        assertEquals(
            1,
            selectPreferredAudioTrack(
                animeTracks,
                AudioTrackPreferencePolicy(originalTitleHint = "千と千尋の神隠し"),
            )?.audioOrderIndex,
        )

        // 韩国电影：韩语原声胜过默认中文配音
        val koreanTracks = listOf(
            MediaAudioTrack(1, 0, language = "chi", title = "中文 DD+ 5.1", codec = "DD+", channels = 6, isDefault = true),
            MediaAudioTrack(2, 1, language = "kor", title = "Korean DD+ 5.1", codec = "DD+", channels = 6, isDefault = false),
        )
        assertEquals(
            1,
            selectPreferredAudioTrack(
                koreanTracks,
                AudioTrackPreferencePolicy(originalTitleHint = "기생충"),
            )?.audioOrderIndex,
        )
    }

    @Test
    fun avoidsCommentaryAndDubLabelsEvenWithoutOriginalMetadata() {
        val withCommentary = listOf(
            AudioTrackSelectionCandidate(
                index = 0,
                language = "eng",
                title = "English Director Commentary",
                codec = "TrueHD",
                channels = 8,
                isDefault = true,
            ),
            AudioTrackSelectionCandidate(
                index = 1,
                language = "eng",
                title = "English Main",
                codec = "AC3",
                channels = 6,
                isDefault = false,
            ),
        )
        assertEquals(
            1,
            selectPreferredAudioTrackIndex(
                withCommentary,
                AudioTrackPreferencePolicy(audioCodec = "无损源码优先", originalLanguageHint = "en"),
            ),
        )

        val roleFlagCommentary = listOf(
            AudioTrackSelectionCandidate(
                index = 0,
                language = "eng",
                title = "English",
                codec = "TrueHD",
                channels = 8,
                isDefault = true,
                isCommentaryOrDescriptive = true,
            ),
            AudioTrackSelectionCandidate(
                index = 1,
                language = "eng",
                title = "English",
                codec = "EAC3",
                channels = 6,
            ),
        )
        assertEquals(
            1,
            selectPreferredAudioTrackIndex(
                roleFlagCommentary,
                AudioTrackPreferencePolicy(audioCodec = "无损源码优先", originalLanguageHint = "en"),
            ),
        )

        val dubVsNonDubNoMeta = listOf(
            MediaAudioTrack(1, 0, language = "chi", title = "国配 DD 5.1", codec = "AC3", channels = 6, isDefault = true),
            MediaAudioTrack(2, 1, language = "eng", title = "English DD 5.1", codec = "AC3", channels = 6, isDefault = false),
        )
        assertEquals(1, selectPreferredAudioTrack(dubVsNonDubNoMeta, AudioTrackPreferencePolicy())?.audioOrderIndex)
    }

    @Test
    fun honorsCodecAndChannelPreferencesWithinOriginalAudio() {
        val tracks = listOf(
            MediaAudioTrack(1, 0, language = "eng", title = "English TrueHD 7.1", codec = "TrueHD", channels = 8, isDefault = true),
            MediaAudioTrack(2, 1, language = "eng", title = "English DTS-HD MA 7.1", codec = "DTS-HD MA", channels = 8),
            MediaAudioTrack(3, 2, language = "eng", title = "English AC3 5.1", codec = "AC3", channels = 6),
            MediaAudioTrack(4, 3, language = "chi", title = "中文 AC3 5.1", codec = "AC3", channels = 6),
        )

        // DTS 优先 -> 选英语 DTS-HD MA
        assertEquals(
            1,
            selectPreferredAudioTrack(
                tracks,
                AudioTrackPreferencePolicy(audioCodec = "DTS 优先", originalLanguageHint = "en"),
            )?.audioOrderIndex,
        )
        // 兼容优先 -> 选英语 AC3（同时满足兼容与原声，不切去中文配音）
        assertEquals(
            2,
            selectPreferredAudioTrack(
                tracks,
                AudioTrackPreferencePolicy(audioCodec = "兼容优先", originalLanguageHint = "en"),
            )?.audioOrderIndex,
        )
        // 5.1 优先 + 不限编码 -> 选英语 5.1
        assertEquals(
            2,
            selectPreferredAudioTrack(
                tracks,
                AudioTrackPreferencePolicy(audioChannels = "5.1 优先", originalLanguageHint = "en"),
            )?.audioOrderIndex,
        )

        // 从 Settings 预设构造策略：省流预设映射为兼容优先
        val saverSettings = AppSettingsStore.Settings(defaultVideoVersion = "省流")
        val saverPolicy = AudioTrackPreferencePolicy.fromSettings(saverSettings, originalLanguageHint = "en")
        assertEquals("兼容优先", saverPolicy.audioCodec)
        assertEquals(2, selectPreferredAudioTrack(tracks, saverPolicy)?.audioOrderIndex)
    }

    @Test
    fun matchExoAudioTrackPrioritizesTrueHdOverUnknownChannelMismatch() {
        val exoTracks = listOf(
            AudioTrackMatchCandidate(flatIndex = 0, language = "chi", channels = 6, codecLabel = "AC3"),
            AudioTrackMatchCandidate(flatIndex = 1, language = "eng", channels = -1, codecLabel = "TrueHD"),
            AudioTrackMatchCandidate(flatIndex = 2, language = "eng", channels = 8, codecLabel = "EAC3"),
        )
        assertEquals(
            1,
            matchExoAudioTrackIndex(
                exoTracks,
                PreferredAudioSpec(audioOrderIndex = 1, language = "eng", channels = 8, codec = "TrueHD"),
            ),
        )
    }

    @Test
    fun resolveAudioOriginalHintsScopesMetadataToSameWork() {
        val movie = LibraryItem(id = "m1", name = "壮志凌云2：独行侠", type = ItemType.MOVIE, originalTitle = "Top Gun: Maverick")
        val otherMovie = LibraryItem(id = "m2", name = "流浪地球2", type = ItemType.MOVIE, originalTitle = "流浪地球2")
        val md = AggregatedMetadata(title = "壮志凌云2：独行侠", originalTitle = "Top Gun: Maverick", originalLanguage = "en")

        val same = resolveAudioOriginalHints(movie, detailItem = movie, metadata = md)
        assertEquals("en", same.first)
        assertEquals("Top Gun: Maverick", same.second)

        // 播放其他影片时不泄漏详情页缓存的另一部影片原语言
        val different = resolveAudioOriginalHints(otherMovie, detailItem = movie, metadata = md)
        assertNull(different.first)
        assertEquals("流浪地球2", different.second)

        // 剧集单集复用所属剧集的原语言与原片名
        val series = LibraryItem(id = "s1", name = "怪奇物语", type = ItemType.SERIES, originalTitle = "Stranger Things")
        val ep = LibraryItem(id = "e1", name = "第 1 集", type = ItemType.EPISODE, seriesId = "s1")
        val seriesMd = AggregatedMetadata(title = "怪奇物语", originalTitle = "Stranger Things", originalLanguage = "en")
        val epHints = resolveAudioOriginalHints(ep, detailItem = series, metadata = seriesMd)
        assertEquals("en", epHints.first)
        assertEquals("Stranger Things", epHints.second)
    }

    @Test
    fun trackManagerPreservesPendingAudioPolicyUntilCleared() {
        val tm = PlayerTrackManager(playerProvider = { null }, playbackReadySeenProvider = { false }, onTracksChanged = {})
        tm.setAudioTrackPolicy(AudioTrackPreferencePolicy(audioCodec = "无损源码优先", originalLanguageHint = "en"))
        assertTrue(tm.hasPendingPolicies())
        tm.captureSelectionForDecoderRebuild(playbackReadySeen = false)
        assertTrue(tm.hasPendingPolicies())

        tm.clearPendingPolicies()
        assertFalse(tm.hasPendingPolicies())
    }
}
