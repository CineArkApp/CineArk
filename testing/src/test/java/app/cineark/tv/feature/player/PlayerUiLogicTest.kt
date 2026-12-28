package app.cineark.tv.feature.player

import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import app.cineark.tv.feature.details.EpisodeHeaderFocusTarget
import app.cineark.tv.feature.state.PlaybackEndedAction
import app.cineark.tv.feature.server.mergeLibraryItemPreservingExisting
import app.cineark.tv.feature.server.resolveDanmakuMeta
import app.cineark.tv.feature.details.resolveEpisodeHeaderUpTarget
import app.cineark.tv.feature.state.resolvePlaybackEndedAction
import app.cineark.tv.feature.server.resolveResumePositionMs
import app.cineark.tv.feature.metadata.isWikipediaDisambiguation
import app.cineark.tv.feature.server.formatTrackLanguageName
import app.cineark.tv.feature.server.formatVersionCapsuleLabel
import app.cineark.tv.feature.server.formatAudioTrackCapsuleLabel
import app.cineark.tv.feature.details.buildEpisodeRangeBuckets
import app.cineark.tv.feature.details.findEpisodeBucketIndex

class PlayerUiLogicTest {

    @Test
    fun formatPlayerDisplayTitleCoversEpisodeAndMovieCases() {
        val fullEp = LibraryItem(
            id = "ep58",
            name = "西都",
            type = ItemType.EPISODE,
            seriesName = "药屋少女的呢喃",
            parentIndexNumber = 1,
            indexNumber = 58,
        )
        assertEquals("药屋少女的呢喃 · S1:E58 西都", formatPlayerDisplayTitle(fullEp))

        val epNoSeries = LibraryItem(
            id = "ep3",
            name = "夜雨",
            type = ItemType.EPISODE,
            indexNumber = 3,
        )
        assertEquals("E3 夜雨", formatPlayerDisplayTitle(epNoSeries))

        val movie = LibraryItem(id = "m1", name = "千与千寻", type = ItemType.MOVIE)
        assertEquals("千与千寻", formatPlayerDisplayTitle(movie))

        val blankMovie = LibraryItem(id = "m2", name = "", type = ItemType.MOVIE)
        assertEquals("正在播放", formatPlayerDisplayTitle(blankMovie))
    }

    @Test
    fun trackLanguageCodecChannelsAndDisambiguation() {
        assertEquals("简体中文", formatTrackLanguageName("zh-CN"))
        assertEquals("繁体中文", formatTrackLanguageName("zh_TW"))
        assertEquals("中文", formatTrackLanguageName("zh"))
        assertEquals("英语", formatTrackLanguageName("en"))
        assertEquals("日语", formatTrackLanguageName("jpn"))
        assertEquals("西班牙语", formatTrackLanguageName("es"))
        assertNull(formatTrackLanguageName("und"))
        assertNull(formatTrackLanguageName(""))

        assertEquals("AAC", formatAudioCodecLabel("audio/mp4a-latm", null))
        assertEquals("EAC3", formatAudioCodecLabel("audio/eac3", null))
        assertEquals("TrueHD", formatAudioCodecLabel("audio/true-hd", null))
        assertEquals("DTS", formatAudioCodecLabel("audio/vnd.dts", null))
        assertEquals("DTS", formatAudioCodecLabel("audio/vnd.dts", "dtsc"))
        assertEquals("DTS-HD", formatAudioCodecLabel("audio/vnd.dts.hd", null))
        assertEquals("DTS-HD", formatAudioCodecLabel("audio/vnd.dts.hd", "dtsl"))
        assertEquals("DTS Express", formatAudioCodecLabel("audio/vnd.dts.hd;profile=lbr", null))
        assertEquals("DTS:X", formatAudioCodecLabel("audio/vnd.dts.uhd;profile=p2", null))
        assertEquals("DTS:X", formatAudioCodecLabel("audio/vnd.dts.hd", "dtsx"))

        assertEquals("单声道", formatChannelLayout(1))
        assertEquals("2.0", formatChannelLayout(2))
        assertEquals("5.1", formatChannelLayout(6))
        assertEquals("7.1", formatChannelLayout(8))
        assertNull(formatChannelLayout(0))

        assertEquals(
            listOf("简体中文", "西班牙语 #1", "英语", "西班牙语 #2"),
            disambiguateTrackLabels(listOf("简体中文", "西班牙语", "英语", "西班牙语")),
        )
    }

    @Test
    fun aspectModeCyclesThroughAllModes() {
        assertEquals(PlayerAspectMode.ZOOM, PlayerAspectMode.FIT.next())
        assertEquals(PlayerAspectMode.FILL, PlayerAspectMode.ZOOM.next())
        assertEquals(PlayerAspectMode.FIT, PlayerAspectMode.FILL.next())
    }

    @Test
    fun resolvePlayerBackActionFollowsStrictLayerPriority() {
        assertEquals(
            PlayerBackAction.POP_PANEL_SUB,
            resolvePlayerBackAction(
                hasPanelSub = true,
                hasPanel = true,
                episodeDrawerVisible = true,
                infoHudVisible = true,
                seekPreviewActive = true,
                osdVisible = true,
            ),
        )
        assertEquals(
            PlayerBackAction.CLOSE_PANEL,
            resolvePlayerBackAction(
                hasPanelSub = true,
                hasPanel = true,
                episodeDrawerVisible = false,
                infoHudVisible = false,
                seekPreviewActive = false,
                osdVisible = false,
                panelOpenedDirectlyToSub = true,
            ),
        )
        assertEquals(
            PlayerBackAction.CLOSE_PANEL,
            resolvePlayerBackAction(
                hasPanelSub = false,
                hasPanel = true,
                episodeDrawerVisible = true,
                infoHudVisible = true,
                seekPreviewActive = true,
                osdVisible = true,
            ),
        )
        assertEquals(
            PlayerBackAction.CLOSE_EPISODES,
            resolvePlayerBackAction(
                hasPanelSub = false,
                hasPanel = false,
                episodeDrawerVisible = true,
                infoHudVisible = true,
                seekPreviewActive = true,
                osdVisible = true,
            ),
        )
        assertEquals(
            PlayerBackAction.CLOSE_INFO_HUD,
            resolvePlayerBackAction(
                hasPanelSub = false,
                hasPanel = false,
                episodeDrawerVisible = false,
                infoHudVisible = true,
                seekPreviewActive = true,
                osdVisible = true,
            ),
        )
        assertEquals(
            PlayerBackAction.CANCEL_SEEK_PREVIEW,
            resolvePlayerBackAction(
                hasPanelSub = false,
                hasPanel = false,
                episodeDrawerVisible = false,
                infoHudVisible = false,
                seekPreviewActive = true,
                osdVisible = true,
            ),
        )
        assertEquals(
            PlayerBackAction.HIDE_OSD,
            resolvePlayerBackAction(
                hasPanelSub = false,
                hasPanel = false,
                episodeDrawerVisible = false,
                infoHudVisible = false,
                seekPreviewActive = false,
                osdVisible = true,
                skipPromptVisible = true,
            ),
        )
        assertEquals(
            PlayerBackAction.DISMISS_SKIP_PROMPT,
            resolvePlayerBackAction(
                hasPanelSub = false,
                hasPanel = false,
                episodeDrawerVisible = false,
                infoHudVisible = false,
                seekPreviewActive = false,
                osdVisible = false,
                skipPromptVisible = true,
            ),
        )
        assertEquals(
            PlayerBackAction.EXIT_PLAYER,
            resolvePlayerBackAction(
                hasPanelSub = false,
                hasPanel = false,
                episodeDrawerVisible = false,
                infoHudVisible = false,
                seekPreviewActive = false,
                osdVisible = false,
                skipPromptVisible = false,
            ),
        )
    }

    @Test
    fun audioCodecLikelyPassthroughDetectsSurroundFormats() {
        assertTrue(audioCodecLikelyPassthrough("AC3"))
        assertTrue(audioCodecLikelyPassthrough("EAC3"))
        assertTrue(audioCodecLikelyPassthrough("E-AC3"))
        assertTrue(audioCodecLikelyPassthrough("DD+"))
        assertTrue(audioCodecLikelyPassthrough("DTS"))
        assertTrue(audioCodecLikelyPassthrough("TrueHD"))
        assertTrue(audioCodecLikelyPassthrough("MLP"))
        assertTrue(audioCodecLikelyPassthrough("Dolby Atmos"))

        assertFalse(audioCodecLikelyPassthrough("AAC"))
        assertFalse(audioCodecLikelyPassthrough("Opus"))
        assertFalse(audioCodecLikelyPassthrough("FLAC"))
        assertFalse(audioCodecLikelyPassthrough("PCM"))
        assertFalse(audioCodecLikelyPassthrough(null))
        assertFalse(audioCodecLikelyPassthrough(""))
    }

    @Test
    fun resolveEpisodeHeaderUpTargetPrioritizesBucketSeasonToggleThenExit() {
        assertEquals(EpisodeHeaderFocusTarget.BUCKET, resolveEpisodeHeaderUpTarget(bucketCount = 3, seasonCount = 2, episodeCount = 60))
        assertEquals(EpisodeHeaderFocusTarget.SEASON, resolveEpisodeHeaderUpTarget(bucketCount = 1, seasonCount = 2, episodeCount = 24))
        assertEquals(EpisodeHeaderFocusTarget.VIEW_MODE, resolveEpisodeHeaderUpTarget(bucketCount = 1, seasonCount = 1, episodeCount = 16))
        assertEquals(EpisodeHeaderFocusTarget.MOVE_UP_OUT, resolveEpisodeHeaderUpTarget(bucketCount = 1, seasonCount = 1, episodeCount = 12))
    }

    @Test
    fun windowFocusTrackerRespectsUserPause() {
        val tracker = WindowFocusPlaybackTracker()

        // 播放中失焦 → 自动暂停，重新获焦 → 自动恢复。
        assertTrue(tracker.onFocusLost(wasPlayWhenReady = true))
        assertTrue(tracker.onFocusGained())
        // 再次获焦不会重复触发恢复。
        assertFalse(tracker.onFocusGained())

        // 用户已手动暂停后失焦 → 不应标记，重新获焦 → 绝不强行恢复播放。
        assertFalse(tracker.onFocusLost(wasPlayWhenReady = false))
        assertFalse(tracker.onFocusGained())

        // reset 后清除遗留状态。
        assertTrue(tracker.onFocusLost(wasPlayWhenReady = true))
        tracker.reset()
        assertFalse(tracker.onFocusGained())
    }

    @Test
    fun buildEpisodeRangeBucketsHandlesShortMediumAndLongSeries() {
        assertTrue(buildEpisodeRangeBuckets(emptyList()).isEmpty())

        val ep12 = (1..12).map { LibraryItem(id = "e$it", name = "第${it}集", type = ItemType.EPISODE, indexNumber = it) }
        val b12 = buildEpisodeRangeBuckets(ep12)
        assertEquals(1, b12.size)
        assertEquals("1-12", b12[0].label)

        val ep60 = (1..60).map { LibraryItem(id = "e$it", name = "第${it}集", type = ItemType.EPISODE, indexNumber = it) }
        val b60 = buildEpisodeRangeBuckets(ep60)
        assertEquals(listOf("1-20", "21-40", "41-60"), b60.map { it.label })
        assertEquals(2, findEpisodeBucketIndex(b60, ep60, "e58"))
        assertEquals(0, findEpisodeBucketIndex(b60, ep60, "missing"))

        val ep220 = (1..220).map { LibraryItem(id = "e$it", name = "第${it}集", type = ItemType.EPISODE, indexNumber = it) }
        val b220 = buildEpisodeRangeBuckets(ep220)
        assertEquals(listOf("1-50", "51-100", "101-150", "151-200", "201-220"), b220.map { it.label })
    }

    @Test
    fun computeAcceleratedSeekStepMsRampsSmoothlyAndCaps() {
        assertEquals(15_000L, computeAcceleratedSeekStepMs(15_000L, 0))
        assertEquals(15_000L, computeAcceleratedSeekStepMs(15_000L, 2))
        assertEquals(30_000L, computeAcceleratedSeekStepMs(15_000L, 3))
        assertEquals(60_000L, computeAcceleratedSeekStepMs(15_000L, 7))
        assertEquals(120_000L, computeAcceleratedSeekStepMs(60_000L, 10))
    }

    @Test
    fun doubleBackExitGuardRespectsWindowAndToggle() {
        val guard = DoubleBackExitGuard(windowMs = 2_000L)
        assertTrue(guard.onBackPressed(nowMs = 1_000L, enabled = false))

        assertFalse(guard.onBackPressed(nowMs = 1_000L, enabled = true))
        assertTrue(guard.onBackPressed(nowMs = 2_200L, enabled = true))

        // 超过 2 秒后需要重新双击。
        assertFalse(guard.onBackPressed(nowMs = 5_000L, enabled = true))
        assertFalse(guard.onBackPressed(nowMs = 7_500L, enabled = true))
        assertTrue(guard.onBackPressed(nowMs = 8_500L, enabled = true))
    }

    @Test
    fun formatVersionCapsuleLabelHandlesFullSparseAndKbps() {
        val full = MediaVersion(
            id = "v1",
            name = "Remux",
            resolution = "4K",
            videoRange = "DV",
            bitrate = 28_600_000L,
        )
        assertEquals("4K · DV · 28.6 Mbps", formatVersionCapsuleLabel(full))

        val sparse = MediaVersion(id = "v2", name = "WEB-DL", resolution = "1080p", bitrate = 850_000L)
        assertEquals("1080p · 850 kbps", formatVersionCapsuleLabel(sparse))

        val fallback = MediaVersion(id = "v3", name = "默认片源")
        assertEquals("默认片源", formatVersionCapsuleLabel(fallback))
    }

    @Test
    fun formatAudioTrackCapsuleLabelNormalizesChineseAndAvoidsDuplicates() {
        val mandarin = MediaAudioTrack(
            streamIndex = 1,
            audioOrderIndex = 0,
            language = "chi",
            title = "国语配音",
            codec = "TrueHD",
            channelLayout = "7.1",
            channels = 8,
        )
        assertEquals("国语 · TrueHD 7.1", formatAudioTrackCapsuleLabel(mandarin))

        val cantonese = MediaAudioTrack(
            streamIndex = 2,
            audioOrderIndex = 1,
            language = "yue",
            title = "Cantonese",
            codec = "DD+",
            channelLayout = "5.1",
            channels = 6,
        )
        assertEquals("粤语 · DD+ 5.1", formatAudioTrackCapsuleLabel(cantonese))

        val english = MediaAudioTrack(
            streamIndex = 3,
            audioOrderIndex = 2,
            language = "eng",
            title = "English TrueHD 7.1",
            codec = "TrueHD 7.1",
            channelLayout = "7.1",
            channels = 8,
        )
        assertEquals("英语 · TrueHD 7.1", formatAudioTrackCapsuleLabel(english))
    }

    @Test
    fun matchExoAudioTrackIndexScoresLanguageChannelsCodec() {
        val tracks = listOf(
            AudioTrackMatchCandidate(flatIndex = 0, language = "eng", channels = 6, codecLabel = "EAC3"),
            AudioTrackMatchCandidate(flatIndex = 1, language = "chi", channels = 8, codecLabel = "TrueHD"),
            AudioTrackMatchCandidate(flatIndex = 2, language = "jpn", channels = 2, codecLabel = "AAC"),
        )
        assertEquals(
            1,
            matchExoAudioTrackIndex(tracks, PreferredAudioSpec(audioOrderIndex = 1, language = "zh", channels = 8, codec = "TrueHD")),
        )
        // 序号不一致时仍能按语言/声道/编码精准匹配。
        assertEquals(
            1,
            matchExoAudioTrackIndex(tracks, PreferredAudioSpec(audioOrderIndex = 0, language = "zh-CN", channels = 8, codec = "TrueHD")),
        )
        assertEquals(
            0,
            matchExoAudioTrackIndex(tracks, PreferredAudioSpec(audioOrderIndex = 2, language = "en", channels = 6, codec = "DD+")),
        )

        val dtsTracks = listOf(
            AudioTrackMatchCandidate(flatIndex = 0, language = "eng", channels = 6, codecLabel = "DTS"),
            AudioTrackMatchCandidate(flatIndex = 1, language = "eng", channels = 6, codecLabel = "DTS-HD"),
        )
        assertEquals(
            1,
            matchExoAudioTrackIndex(dtsTracks, PreferredAudioSpec(audioOrderIndex = 5, language = "en", channels = 6, codec = "DTS-HD MA")),
        )
        assertEquals(
            0,
            matchExoAudioTrackIndex(dtsTracks, PreferredAudioSpec(audioOrderIndex = 5, language = "en", channels = 6, codec = "DTS")),
        )
        assertEquals(
            1,
            matchExoAudioTrackIndex(dtsTracks, PreferredAudioSpec(audioOrderIndex = 5, language = "en", channels = 6, codec = "DTS:X")),
        )
    }

    @Test
    fun reorderedDtsTracksHonorProfileBeforeOrderAndKeepLanguageAndTieBreaks() {
        val tracks = listOf(
            AudioTrackMatchCandidate(0, "eng", 6, "DTS"),
            AudioTrackMatchCandidate(1, "eng", 6, "DTS-HD"),
            AudioTrackMatchCandidate(2, "eng", 6, "DTS-HD"),
            AudioTrackMatchCandidate(3, "jpn", 6, "DTS:X"),
        )
        fun match(order: Int, codec: String?, language: String? = "en") =
            matchExoAudioTrackIndex(tracks, PreferredAudioSpec(order, language, 6, codec))
        assertEquals(1, match(0, "DTS-HD MA"))
        assertEquals(1, match(0, "DTS-HD HRA", null))
        assertEquals(1, match(0, "DTS:X"))
        assertEquals(0, match(1, "DTS"))
        assertEquals(3, match(0, "DTS:X", "ja"))
        assertEquals(2, match(2, "DTS-HD MA"))
        assertEquals(2, match(2, null, null))
        val reordered = tracks.take(2).map { it.copy(language = null) }
        assertEquals(1, matchExoAudioTrackIndex(reordered, PreferredAudioSpec(0, "en", 6, "DTS:X")))
    }

    @Test
    fun wikipediaDisambiguationFilterCatchesJunkPages() {
        assertTrue(isWikipediaDisambiguation("disambiguation", "任意内容"))
        assertTrue(isWikipediaDisambiguation("standard", "西都可以指：中国西宁市…"))
        assertTrue(isWikipediaDisambiguation("standard", "Saito may refer to: ..."))
        assertFalse(isWikipediaDisambiguation("standard", "药屋少女的呢喃是一部日本轻小说作品。"))
    }

    @Test
    fun resolvePlaybackEndedActionHandlesNextLastSuppressedAndMovie() {
        val ep1 = LibraryItem(id = "e1", name = "第1集", type = ItemType.EPISODE, indexNumber = 1)
        val ep2 = LibraryItem(id = "e2", name = "第2集", type = ItemType.EPISODE, indexNumber = 2)
        val eps = listOf(ep1, ep2)

        assertEquals(
            PlaybackEndedAction.AUTO_PLAY_NEXT to ep2,
            resolvePlaybackEndedAction("e1", eps, suppressedItemId = null),
        )
        assertEquals(
            PlaybackEndedAction.EXIT_TO_DETAILS to null,
            resolvePlaybackEndedAction("e2", eps, suppressedItemId = null),
        )
        assertEquals(
            PlaybackEndedAction.EXIT_TO_DETAILS to null,
            resolvePlaybackEndedAction("e1", eps, suppressedItemId = "e1"),
        )
        assertEquals(
            PlaybackEndedAction.EXIT_TO_DETAILS to null,
            resolvePlaybackEndedAction("m1", emptyList(), suppressedItemId = null),
        )
    }

    @Test
    fun resolveSeekAutoCommitDelayMsMatchesExactSeconds() {
        assertEquals(0L, resolveSeekAutoCommitDelayMs(0))
        assertEquals(0L, resolveSeekAutoCommitDelayMs(-1))
        assertEquals(1_000L, resolveSeekAutoCommitDelayMs(1))
        assertEquals(3_000L, resolveSeekAutoCommitDelayMs(3))
        assertEquals(5_000L, resolveSeekAutoCommitDelayMs(5))
    }

    @Test
    fun computePlayerTickIntervalMsAdaptsToPlaybackAndDanmakuState() {
        assertEquals(40L, computePlayerTickIntervalMs(isPlaying = true, hasActiveDanmaku = true, hasIntroSegments = true, hasPendingPolicy = false))
        assertEquals(150L, computePlayerTickIntervalMs(isPlaying = true, hasActiveDanmaku = false, hasIntroSegments = true, hasPendingPolicy = true))
        assertEquals(500L, computePlayerTickIntervalMs(isPlaying = true, hasActiveDanmaku = false, hasIntroSegments = true, hasPendingPolicy = false))
        assertEquals(1_000L, computePlayerTickIntervalMs(isPlaying = true, hasActiveDanmaku = false, hasIntroSegments = false, hasPendingPolicy = false))
        assertEquals(1_000L, computePlayerTickIntervalMs(isPlaying = false, hasActiveDanmaku = true, hasIntroSegments = true, hasPendingPolicy = false))
        assertEquals(250L, computePlayerTickIntervalMs(isPlaying = false, hasActiveDanmaku = false, hasIntroSegments = false, hasPendingPolicy = true))
    }

    @Test
    fun skipIntroAndOutroLabelsAndAutoFocusRulesWork() {
        val op = app.cineark.tv.feature.server.IntroSegment(
            kind = app.cineark.tv.feature.server.IntroKind.OP,
            startMs = 0L,
            endMs = 90_000L,
            source = "server",
        )
        val ed = app.cineark.tv.feature.server.IntroSegment(
            kind = app.cineark.tv.feature.server.IntroKind.ED,
            startMs = 1_200_000L,
            endMs = 1_320_000L,
            source = "server",
        )
        assertEquals("跳过片头", resolveSkipSegmentLabel(op.kind))
        assertEquals("跳过片尾", resolveSkipSegmentLabel(ed.kind))

        assertTrue(
            shouldShowSkipIntroPill(
                promptSeg = op,
                introSkipBehavior = "仅提示",
                skipIntro = true,
                skipOutro = false,
                isPaused = false,
                isBuffering = false,
                seekPreviewActive = false,
                osdVisible = false,
                hasModalOverlay = false,
                showAutoNextCard = false,
                dismissedKey = null,
            ),
        )
        assertFalse(
            shouldShowSkipIntroPill(
                promptSeg = op,
                introSkipBehavior = "仅提示",
                skipIntro = true,
                skipOutro = false,
                isPaused = false,
                isBuffering = true,
                seekPreviewActive = false,
                osdVisible = false,
                hasModalOverlay = false,
                showAutoNextCard = false,
                dismissedKey = null,
            ),
        )
        assertFalse(
            shouldShowSkipIntroPill(
                promptSeg = ed,
                introSkipBehavior = "仅提示",
                skipIntro = true,
                skipOutro = false,
                isPaused = false,
                isBuffering = false,
                seekPreviewActive = false,
                osdVisible = false,
                hasModalOverlay = false,
                showAutoNextCard = false,
                dismissedKey = null,
            ),
        )
        assertFalse(
            shouldShowSkipIntroPill(
                promptSeg = op,
                introSkipBehavior = "仅提示",
                skipIntro = true,
                skipOutro = false,
                isPaused = false,
                isBuffering = false,
                seekPreviewActive = false,
                osdVisible = false,
                hasModalOverlay = false,
                showAutoNextCard = false,
                dismissedKey = "OP:0:90000",
            ),
        )

        assertEquals(
            OsdPillTarget.SKIP_INTRO,
            resolveOsdInitialPillTarget(
                initialFocusTarget = null,
                hasActiveIntroPrompt = true,
                hasEpisodes = true,
                hasMultipleVersions = true,
            ),
        )
        assertEquals(
            OsdPillTarget.EPISODES,
            resolveOsdInitialPillTarget(
                initialFocusTarget = OsdPillTarget.SKIP_INTRO,
                hasActiveIntroPrompt = false,
                hasEpisodes = true,
                hasMultipleVersions = false,
            ),
        )
        // 自动隐藏不可用胶囊时，焦点不得落在被隐藏按钮上
        assertEquals(
            OsdPillTarget.SPEED,
            resolveOsdInitialPillTarget(
                initialFocusTarget = OsdPillTarget.SUBTITLE,
                hasActiveIntroPrompt = false,
                hasEpisodes = false,
                hasMultipleVersions = false,
                hasSubtitles = false,
                hasMultipleAudio = false,
                showDanmaku = false,
            ),
        )
        assertEquals(
            OsdPillTarget.DANMAKU,
            resolveOsdInitialPillTarget(
                initialFocusTarget = null,
                hasActiveIntroPrompt = false,
                hasEpisodes = false,
                hasMultipleVersions = false,
                hasSubtitles = false,
                hasMultipleAudio = false,
                showDanmaku = true,
            ),
        )
    }

    @Test
    fun resolvePlayerOsdCapabilitiesFollowsRuleAAndHidesUnusedControls() {
        val fullAnime = resolvePlayerOsdCapabilities(
            hasEpisodes = true,
            subtitleTrackCount = 2,
            audioTrackCount = 2,
            danmakuSourceSetting = "弹弹play,仅本地",
            danmakuLoadedCount = 1200,
            mediaVersionCount = 2,
        )
        assertEquals(
            PlayerOsdCapabilities(
                showEpisodes = true,
                showSubtitle = true,
                showAudio = true,
                showDanmaku = true,
                showVersion = true,
            ),
            fullAnime,
        )

        // 方案 A：在线弹幕源开启但未命中（0 条）仍保留弹幕入口以便手动搜片
        val singleAudioMovie = resolvePlayerOsdCapabilities(
            hasEpisodes = false,
            subtitleTrackCount = 1,
            audioTrackCount = 1,
            danmakuSourceSetting = "弹弹play,仅本地",
            danmakuLoadedCount = 0,
            mediaVersionCount = 1,
        )
        assertEquals(
            PlayerOsdCapabilities(
                showEpisodes = false,
                showSubtitle = true,
                showAudio = false,
                showDanmaku = true,
                showVersion = false,
            ),
            singleAudioMovie,
        )

        // 仅本地且 0 条弹幕 -> 自动隐藏弹幕胶囊
        val localNoDanmaku = resolvePlayerOsdCapabilities(
            hasEpisodes = false,
            subtitleTrackCount = 0,
            audioTrackCount = 1,
            danmakuSourceSetting = "仅本地",
            danmakuLoadedCount = 0,
            mediaVersionCount = 1,
        )
        assertEquals(
            PlayerOsdCapabilities(
                showEpisodes = false,
                showSubtitle = false,
                showAudio = false,
                showDanmaku = false,
                showVersion = false,
            ),
            localNoDanmaku,
        )

        // 仅本地但已命中本地弹幕 -> 保留弹幕胶囊
        val localWithDanmaku = resolvePlayerOsdCapabilities(
            hasEpisodes = false,
            subtitleTrackCount = 0,
            audioTrackCount = 1,
            danmakuSourceSetting = "仅本地",
            danmakuLoadedCount = 42,
            mediaVersionCount = 1,
        )
        assertTrue(localWithDanmaku.showDanmaku)
    }

    @Test
    fun resolveResumePositionAndMergePreserveAuthoritativeServerUserData() {
        val dur = 2_400_000L
        val localInProgress = app.cineark.tv.core.player.db.PlaybackPosition(
            itemId = "ep1",
            serverId = "s1",
            positionMs = 600_000L,
            durationMs = dur,
            watched = false,
        )
        // 显式指定优先
        assertEquals(
            123_000L,
            resolveResumePositionMs(123_000L, true, 900_000L, localInProgress, dur),
        )
        // 服务器有有效未完播进度时优先使用服务器进度
        assertEquals(
            900_000L,
            resolveResumePositionMs(null, false, 900_000L, localInProgress, dur),
        )
        // 服务器已标记已看且无续播时，绝不复活本地旧进度
        assertEquals(
            0L,
            resolveResumePositionMs(null, true, 0L, localInProgress, dur),
        )
        // 服务器无进度且未看时，回退本地未完播进度
        assertEquals(
            600_000L,
            resolveResumePositionMs(null, false, 0L, localInProgress, dur),
        )
        // >= 90% 的进度视为已完播，不再续播
        assertEquals(
            0L,
            resolveResumePositionMs(null, false, 2_200_000L, null, dur),
        )
        assertEquals(
            0L,
            resolveResumePositionMs(
                null,
                false,
                0L,
                localInProgress.copy(positionMs = 2_200_000L),
                dur,
            ),
        )

        // 合并完整详情时，fresh.playbackPositionTicks == null 不得被 base 旧续播位置覆盖复活
        val staleBase = LibraryItem(
            id = "ep1",
            name = "第1集",
            type = ItemType.EPISODE,
            userDataPlayed = false,
            playbackPositionTicks = 5_000_000_000L,
            overview = "旧简介",
        )
        val freshWatched = LibraryItem(
            id = "ep1",
            name = "第1集",
            type = ItemType.EPISODE,
            userDataPlayed = true,
            playbackPositionTicks = null,
            overview = null,
        )
        val merged = mergeLibraryItemPreservingExisting(staleBase, freshWatched)
        assertTrue(merged.userDataPlayed)
        assertNull(merged.playbackPositionTicks)
        assertEquals("旧简介", merged.overview)
    }

    @Test
    fun resolveDanmakuMetaAndMergePreservesOriginalTitleAndSeasonName() {
        // 1. 电影直接使用自身 OriginalTitle，不带季名
        val movie = LibraryItem(
            id = "m1",
            name = "千与千寻",
            type = ItemType.MOVIE,
            originalTitle = "千と千尋の神隠し",
            seasonName = "不应使用的字段",
        )
        assertEquals("千と千尋の神隠し" to null, resolveDanmakuMeta(movie, currentItem = null, seasons = emptyList()))

        // 2. 单集绝不误用单集自身 OriginalTitle，应取所属 Series 的 OriginalTitle 并从 seasons 兜底 SeasonName
        val series = LibraryItem(
            id = "s1",
            name = "鬼灭之刃",
            type = ItemType.SERIES,
            originalTitle = "鬼滅の刃",
        )
        val season2 = LibraryItem(
            id = "sea2",
            name = "游郭篇",
            type = ItemType.SEASON,
            indexNumber = 2,
        )
        val epWithoutSeasonName = LibraryItem(
            id = "ep1",
            name = "第1话",
            type = ItemType.EPISODE,
            seriesId = "s1",
            seriesName = "鬼灭之刃",
            seasonId = "sea2",
            parentIndexNumber = 2,
            indexNumber = 1,
            originalTitle = "Sound Hashira Tengen Uzui",
        )
        assertEquals(
            "鬼滅の刃" to "游郭篇",
            resolveDanmakuMeta(epWithoutSeasonName, currentItem = series, seasons = listOf(season2)),
        )
        // 无 Series 上下文时，单集原片名必须为 null（不得拿单集标题去搜剧名）
        assertEquals(
            null to "游郭篇",
            resolveDanmakuMeta(epWithoutSeasonName, currentItem = null, seasons = listOf(season2)),
        )

        // 3. mergeLibraryItemPreservingExisting 保留 OriginalTitle 与 SeasonName
        val base = epWithoutSeasonName.copy(seasonName = "游郭篇")
        val fresh = epWithoutSeasonName.copy(originalTitle = null, seasonName = null)
        val merged = mergeLibraryItemPreservingExisting(base, fresh)
        assertEquals("Sound Hashira Tengen Uzui", merged.originalTitle)
        assertEquals("游郭篇", merged.seasonName)
    }

    @Test
    fun danmakuOffsetCalculationClampingAndFormatting() {
        // +2s 表示弹幕延后 2s（视频到 12s 时才显示原 10s 的弹幕）
        assertEquals(10_000L, computeDanmakuEffectivePositionMs(videoPositionMs = 12_000L, offsetMs = +2_000L))
        // -2s 表示弹幕提前 2s（视频到 8s 时即显示原 10s 的弹幕）
        assertEquals(10_000L, computeDanmakuEffectivePositionMs(videoPositionMs = 8_000L, offsetMs = -2_000L))
        // 不会产生负数时间轴位置
        assertEquals(0L, computeDanmakuEffectivePositionMs(videoPositionMs = 1_000L, offsetMs = +5_000L))

        // 限幅在 [-300s, +300s]
        assertEquals(DANMAKU_OFFSET_MAX_MS, clampDanmakuOffsetMs(999_999L))
        assertEquals(DANMAKU_OFFSET_MIN_MS, clampDanmakuOffsetMs(-999_999L))

        // 格式化展示
        assertEquals("0.0s", formatDanmakuOffsetShort(0L))
        assertEquals("+1.5s", formatDanmakuOffsetShort(1_500L))
        assertEquals("-2.0s", formatDanmakuOffsetShort(-2_000L))
        assertEquals("0.0s（同步）", formatDanmakuOffsetLabel(0L))
        assertEquals("+1.5s（延后）", formatDanmakuOffsetLabel(1_500L))
        assertEquals("-2.0s（提前）", formatDanmakuOffsetLabel(-2_000L))
    }

    @Test
    fun resolvePlayerResolutionBadgeHandlesCroppedWidescreenAndFallbacks() {
        // 回归用例：2.39:1 切黑边 4K 片源（3832×1600）不得因 height=1600 被误判为 1080p
        assertEquals(
            "4K",
            resolvePlayerResolutionBadge(
                videoWidth = 3832,
                videoHeight = 1600,
                activeVersionResolution = "4K",
                itemResolution = "4K",
                hasVersions = true,
            ),
        )
        // 无服务端分辨率元数据（如未探测 .strm）时同样基于宽高识别 4K / 1080p / 720p
        assertEquals(
            "4K",
            resolvePlayerResolutionBadge(
                videoWidth = 3832,
                videoHeight = 1600,
                activeVersionResolution = null,
                itemResolution = null,
                hasVersions = false,
            ),
        )
        assertEquals(
            "1080p",
            resolvePlayerResolutionBadge(
                videoWidth = 1920,
                videoHeight = 800,
                activeVersionResolution = null,
                itemResolution = null,
                hasVersions = false,
            ),
        )
        assertEquals(
            "1080p",
            resolvePlayerResolutionBadge(
                videoWidth = 1440,
                videoHeight = 1080,
                activeVersionResolution = null,
                itemResolution = null,
                hasVersions = false,
            ),
        )

        // 首帧尺寸未就绪（0×0）时回退当前版本分辨率；多版本且当前版本缺省时不得串用条目级分辨率
        assertEquals(
            "4K",
            resolvePlayerResolutionBadge(
                videoWidth = 0,
                videoHeight = 0,
                activeVersionResolution = " 4K ",
                itemResolution = "1080p",
                hasVersions = true,
            ),
        )
        assertNull(
            resolvePlayerResolutionBadge(
                videoWidth = 0,
                videoHeight = 0,
                activeVersionResolution = "  ",
                itemResolution = "4K",
                hasVersions = true,
            ),
        )
        assertEquals(
            "4K",
            resolvePlayerResolutionBadge(
                videoWidth = 0,
                videoHeight = 0,
                activeVersionResolution = null,
                itemResolution = "4K",
                hasVersions = false,
            ),
        )

        // 标清（< 720p）优先沿用服务端版本标签，缺省时返回 null
        assertEquals(
            "480p",
            resolvePlayerResolutionBadge(
                videoWidth = 854,
                videoHeight = 480,
                activeVersionResolution = "480p",
                itemResolution = null,
                hasVersions = true,
            ),
        )
        assertNull(
            resolvePlayerResolutionBadge(
                videoWidth = 854,
                videoHeight = 480,
                activeVersionResolution = null,
                itemResolution = null,
                hasVersions = false,
            ),
        )
    }
}
