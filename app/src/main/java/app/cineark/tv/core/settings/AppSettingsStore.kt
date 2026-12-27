package app.cineark.tv.core.settings

import android.content.Context
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.data.home.ChartCardOrientation
import app.cineark.tv.core.data.home.HomeChart
import app.cineark.tv.core.data.home.HomeChartLayoutPolicy
import app.cineark.tv.core.data.home.HomeChartLayoutPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 应用设置存储：基于 SharedPreferences 的轻量单例。
 * 供设置页读写播放、弹幕、界面与元数据源偏好项。
 */
class AppSettingsStore private constructor(private val appCtx: Context) {

    @androidx.compose.runtime.Immutable
    data class Settings(
        val danmakuEnabled: Boolean = true,
        val danmakuOpacity: Float = 1.0f,
        val skipIntro: Boolean = true,
        val skipOutro: Boolean = false,
        val subtitleEnabled: Boolean = true,
        val preferredMetadataLang: String = "zh",
        val tmdbApiKey: String = "",
        // —— 播放交互 ——
        val seekStepMs: Long = 30_000L,
        val markIntroOnBar: Boolean = true,
        val introSkipBehavior: String = "自动跳过",
        val introDataSource: String = DEFAULT_INTRO_SOURCES,
        val doubleBackToExitPlayer: Boolean = true,
        // —— 弹幕 ——
        val danmakuSource: String = DEFAULT_DANMAKU_SOURCES,
        val danmakuCustomUrl: String = "",
        val dandanAppId: String = "",
        val dandanAppSecret: String = "",
        val danmakuAutoEnable: Boolean = true,
        val danmakuRememberChoice: Boolean = true,
        val danmakuFontSize: String = "标准",
        val danmakuSpeed: String = "1×",
        val danmakuArea: String = "全屏",
        // —— 界面 ——
        val startupPage: String = "首页推荐",
        val homeRecFilter: String = "未设置",
        val libraryDefaultSort: String = "添加日期",
        val searchSource: String = "全部",
        val seekDelaySec: Int = 1,
        val hideHomeRecommendations: Boolean = false,
        val landscapePoster: Boolean = false,
        val showCardWatchIndicators: Boolean = true,
        val showCardRatings: Boolean = true,
        val ratingSources: String = DEFAULT_RATING_SOURCES,
        val cardGlowEnabled: Boolean = true,
        val cardBorderBreathingEnabled: Boolean = true,
        val crossServerSearch: Boolean = false,
        val isolatedAccountMode: Boolean = false,
        val strDirectPlay: Boolean = false,
        val mediaPrefetch: Boolean = false,
        val homeRankings: Boolean = false,
        val homeChartLayouts: String = "",
        // —— 播放 ——
        val audioOutputMode: String = DEFAULT_AUDIO_OUTPUT_MODE,
        val dvCompatMode: String = DEFAULT_DV_COMPAT_MODE,
        val autoMatchFrameRate: Boolean = false,
        val refreshRateSwitchDelayMs: Int = 2_000,
        val playbackBufferMode: String = "自动",
        val customBufferDurationSec: Int = 50,
        val customBufferMemoryMb: Int = 96,
        val readAheadEnabled: Boolean = true,
        val nextEpisodePreload: Boolean = false,
        val nextEpisodePreloadTriggerPercent: Int = 90,
        val defaultVideoVersion: String = "自动",
        val videoPrefResolution: String = "不限",
        val videoPrefDynamicRange: String = "不限",
        val videoPrefAudioCodec: String = "不限",
        val videoPrefAudioChannels: String = "不限",
        val videoPrefBitrate: String = "最高码率",
        val videoPrefPriority: String = "画质优先",
        val preferredSubtitleVersion: String = "自动",
        val subtitleSize: String = "标准",
        val subtitlePosition: String = "标准",
        val subtitleColor: String = "白色",
        // —— 实验性 ——
        val expTmdbThumbFallback: Boolean = false,
        val expUnpinLeftFocus: Boolean = false,
        val expTextPrefetch: Boolean = false,
        val expComposeLinkSlot: Boolean = false,
        val expAsyncNetworkReadAhead: Boolean = false,
        // —— 更新 ——
        val autoCheckUpdate: Boolean = true,
    ) {
        val audioOutputModeEnum: AudioOutputMode
            get() = AudioOutputMode.effectiveForPlatform(
                AudioOutputMode.fromPrefValue(audioOutputMode, BuildConfig.IS_TV_FLAVOR),
                isTv = BuildConfig.IS_TV_FLAVOR,
            )

        val dvCompatModeEnum: DolbyVisionCompatMode
            get() = DolbyVisionCompatMode.fromPrefValue(dvCompatMode)
    }

    private val prefs = appCtx.getSharedPreferences("cineark_settings", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(read())
    val state: StateFlow<Settings> = _state.asStateFlow()

    private fun read() = decodeSettings(prefs.all)

    /** 备份和正常启动共用同一份类型定义。启动时仅为损坏的字段回退默认值。 */
    private class SettingsReader(private val values: Map<String, *>, private val strict: Boolean) {
        private inline fun <reified T : Any> value(key: String, default: T): T {
            if (key !in values) return default
            val raw = values[key]
            if (raw is T && (raw !is Float || raw.isFinite())) return raw
            require(!strict) { "备份设置类型或数值错误：$key" }
            return default
        }

        fun read() = Settings(
            danmakuEnabled = value(K_DANMAKU, true),
            danmakuOpacity = value(K_DANMAKU_OPACITY, 1.0f),
            skipIntro = value(K_SKIP_INTRO, true),
            skipOutro = value(K_SKIP_OUTRO, false),
            subtitleEnabled = value(K_SUBTITLE, true),
            preferredMetadataLang = value(K_LANG, "zh"),
            tmdbApiKey = value(K_TMDB_API_KEY, ""),
            seekStepMs = value(K_SEEK_STEP, 30_000L),
            markIntroOnBar = value(K_MARK_INTRO_BAR, true),
            introSkipBehavior = value(K_INTRO_BEHAVIOR, "自动跳过"),
            introDataSource = run {
                val saved = value(K_INTRO_SOURCE, DEFAULT_INTRO_SOURCES)
                // 平滑迁移旧版默认三源到当前默认 5 源（本地/服务端/章节 + TheIntroDB/AniSkip）；空串代表用户主动全关，必须保留。
                if (saved == "TheOtherDB,IntroDB,Seekr") DEFAULT_INTRO_SOURCES else saved
            },
            doubleBackToExitPlayer = value(K_DOUBLE_BACK_EXIT_PLAYER, true),
            danmakuSource = sanitizeDanmakuSources(value(K_DANMAKU_SOURCE, DEFAULT_DANMAKU_SOURCES)),
            danmakuCustomUrl = value(K_DANMAKU_CUSTOM_URL, ""),
            dandanAppId = value(K_DANDAN_APP_ID, ""),
            dandanAppSecret = value(K_DANDAN_APP_SECRET, ""),
            danmakuAutoEnable = value(K_DANMAKU_AUTO, true),
            danmakuRememberChoice = value(K_DANMAKU_REMEMBER, true),
            danmakuFontSize = value(K_DANMAKU_FONTSIZE, "标准"),
            danmakuSpeed = value(K_DANMAKU_SPEED, "1×"),
            danmakuArea = value(K_DANMAKU_AREA, "全屏"),
            startupPage = value(K_STARTUP_PAGE, "首页推荐"),
            homeRecFilter = value(K_HOME_REC_FILTER, "未设置"),
            libraryDefaultSort = value(K_LIB_DEFAULT_SORT, "添加日期"),
            searchSource = value(K_SEARCH_SOURCE, "全部"),
            seekDelaySec = value(K_SEEK_DELAY_SEC, 1),
            hideHomeRecommendations = value(K_HIDE_HOME_REC, false),
            landscapePoster = value(K_LANDSCAPE_POSTER, false),
            showCardWatchIndicators = value(K_CARD_WATCH_INDICATORS, true),
            showCardRatings = value(K_CARD_RATINGS, true),
            ratingSources = value(K_RATING_SOURCES, DEFAULT_RATING_SOURCES),
            cardGlowEnabled = value(K_CARD_GLOW, true),
            cardBorderBreathingEnabled = value(K_CARD_BORDER_BREATHING, true),
            crossServerSearch = value(K_CROSS_SEARCH, false),
            isolatedAccountMode = value(K_ISOLATED_ACCOUNT_MODE, false),
            strDirectPlay = value(K_STR_DIRECT, false),
            mediaPrefetch = value(K_MEDIA_PREFETCH, false),
            homeRankings = value(K_HOME_RANKINGS, false),
            homeChartLayouts = value(K_HOME_CHART_LAYOUTS, ""),
            audioOutputMode = run {
                val defaultMode = DEFAULT_AUDIO_OUTPUT_MODE
                if (K_AUDIO_OUTPUT_MODE !in values) return@run defaultMode
                val raw = values[K_AUDIO_OUTPUT_MODE]
                val parsed = (raw as? String)?.let(AudioOutputMode::fromPrefValueOrNull)
                if (parsed != null) return@run parsed.prefValue
                require(!strict) { "备份设置类型或数值错误：$K_AUDIO_OUTPUT_MODE" }
                defaultMode
            },
            dvCompatMode = run {
                val defaultMode = DEFAULT_DV_COMPAT_MODE
                if (K_DV_COMPAT_MODE !in values) return@run defaultMode
                val raw = values[K_DV_COMPAT_MODE]
                val parsed = (raw as? String)?.let(DolbyVisionCompatMode::fromPrefValueOrNull)
                if (parsed != null) return@run parsed.prefValue
                require(!strict) { "备份设置类型或数值错误：$K_DV_COMPAT_MODE" }
                defaultMode
            },
            autoMatchFrameRate = value(K_AUTO_MATCH_FRAME_RATE, false),
            refreshRateSwitchDelayMs = value(K_REFRESH_RATE_SWITCH_DELAY_MS, 2_000).coerceIn(0, 5_000),
            playbackBufferMode = value(K_PLAYBACK_BUFFER_MODE, "自动"),
            customBufferDurationSec = value(K_CUSTOM_BUFFER_DURATION_SEC, 50).coerceIn(15, 180),
            customBufferMemoryMb = value(K_CUSTOM_BUFFER_MEMORY_MB, 96).coerceIn(32, 256),
            readAheadEnabled = value(K_READ_AHEAD_ENABLED, true),
            nextEpisodePreload = value(K_NEXT_EPISODE_PRELOAD, false),
            nextEpisodePreloadTriggerPercent = value(K_NEXT_EPISODE_PRELOAD_TRIGGER_PERCENT, 90).coerceIn(75, 95),
            defaultVideoVersion = value(K_DEFAULT_VIDEO_VER, "自动"),
            videoPrefResolution = value(K_VIDEO_PREF_RES, "不限"),
            videoPrefDynamicRange = value(K_VIDEO_PREF_RANGE, "不限"),
            videoPrefAudioCodec = value(K_VIDEO_PREF_AUDIO_CODEC, "不限"),
            videoPrefAudioChannels = value(K_VIDEO_PREF_AUDIO_CH, "不限"),
            videoPrefBitrate = value(K_VIDEO_PREF_BITRATE, "最高码率"),
            videoPrefPriority = value(K_VIDEO_PREF_PRIORITY, "画质优先"),
            preferredSubtitleVersion = value(K_PREF_SUB_VER, "自动"),
            subtitleSize = value(K_SUB_SIZE, "标准"),
            subtitlePosition = value(K_SUB_POS, "标准"),
            subtitleColor = value(K_SUB_COLOR, "白色"),
            expTmdbThumbFallback = value(K_EXP_TMDB_THUMB, false),
            expUnpinLeftFocus = value(K_EXP_UNPIN_FOCUS, false),
            expTextPrefetch = value(K_EXP_TEXT_PREFETCH, false),
            expComposeLinkSlot = value(K_EXP_LINKSLOT, false),
            expAsyncNetworkReadAhead = value(K_EXP_ASYNC_READAHEAD, false),
            autoCheckUpdate = value(K_AUTO_CHECK_UPDATE, true),
        )
    }

    fun setDanmakuEnabled(v: Boolean) { prefs.edit().putBoolean(K_DANMAKU, v).apply(); _state.value = read() }
    fun setDanmakuOpacity(v: Float) { prefs.edit().putFloat(K_DANMAKU_OPACITY, v).apply(); _state.value = read() }
    fun setSkipIntro(v: Boolean) { prefs.edit().putBoolean(K_SKIP_INTRO, v).apply(); _state.value = read() }
    fun setSkipOutro(v: Boolean) { prefs.edit().putBoolean(K_SKIP_OUTRO, v).apply(); _state.value = read() }
    fun setSubtitleEnabled(v: Boolean) { prefs.edit().putBoolean(K_SUBTITLE, v).apply(); _state.value = read() }
    fun setPreferredMetadataLang(v: String) { prefs.edit().putString(K_LANG, v).apply(); _state.value = read() }
    fun setTmdbApiKey(v: String) { prefs.edit().putString(K_TMDB_API_KEY, v.trim()).apply(); _state.value = read() }

    fun setSeekStepMs(v: Long) { prefs.edit().putLong(K_SEEK_STEP, v).apply(); _state.value = read() }
    fun setMarkIntroOnBar(v: Boolean) { prefs.edit().putBoolean(K_MARK_INTRO_BAR, v).apply(); _state.value = read() }
    fun setIntroSkipBehavior(v: String) { prefs.edit().putString(K_INTRO_BEHAVIOR, v).apply(); _state.value = read() }
    fun setIntroDataSource(v: String) { prefs.edit().putString(K_INTRO_SOURCE, v).apply(); _state.value = read() }
    fun setDoubleBackToExitPlayer(v: Boolean) { prefs.edit().putBoolean(K_DOUBLE_BACK_EXIT_PLAYER, v).apply(); _state.value = read() }
    fun setDanmakuSource(v: String) { prefs.edit().putString(K_DANMAKU_SOURCE, sanitizeDanmakuSources(v)).apply(); _state.value = read() }
    fun setDanmakuCustomUrl(v: String) { prefs.edit().putString(K_DANMAKU_CUSTOM_URL, v.trim()).apply(); _state.value = read() }
    fun setDandanAppId(v: String) { prefs.edit().putString(K_DANDAN_APP_ID, v.trim()).apply(); _state.value = read() }
    fun setDandanAppSecret(v: String) { prefs.edit().putString(K_DANDAN_APP_SECRET, v.trim()).apply(); _state.value = read() }
    fun setDanmakuAutoEnable(v: Boolean) { prefs.edit().putBoolean(K_DANMAKU_AUTO, v).apply(); _state.value = read() }
    fun setDanmakuRememberChoice(v: Boolean) { prefs.edit().putBoolean(K_DANMAKU_REMEMBER, v).apply(); _state.value = read() }
    fun setDanmakuFontSize(v: String) { prefs.edit().putString(K_DANMAKU_FONTSIZE, v).apply(); _state.value = read() }
    fun setDanmakuSpeed(v: String) { prefs.edit().putString(K_DANMAKU_SPEED, v).apply(); _state.value = read() }
    fun setDanmakuArea(v: String) { prefs.edit().putString(K_DANMAKU_AREA, v).apply(); _state.value = read() }
    fun setStartupPage(v: String) { prefs.edit().putString(K_STARTUP_PAGE, v).apply(); _state.value = read() }
    fun setHomeRecFilter(v: String) { prefs.edit().putString(K_HOME_REC_FILTER, v).apply(); _state.value = read() }
    fun setLibraryDefaultSort(v: String) { prefs.edit().putString(K_LIB_DEFAULT_SORT, v).apply(); _state.value = read() }
    fun setSearchSource(v: String) { prefs.edit().putString(K_SEARCH_SOURCE, v).apply(); _state.value = read() }
    fun setSeekDelaySec(v: Int) { prefs.edit().putInt(K_SEEK_DELAY_SEC, v).apply(); _state.value = read() }
    fun setHideHomeRecommendations(v: Boolean) { prefs.edit().putBoolean(K_HIDE_HOME_REC, v).apply(); _state.value = read() }
    fun setLandscapePoster(v: Boolean) { prefs.edit().putBoolean(K_LANDSCAPE_POSTER, v).apply(); _state.value = read() }
    fun setShowCardWatchIndicators(v: Boolean) { prefs.edit().putBoolean(K_CARD_WATCH_INDICATORS, v).apply(); _state.value = read() }
    fun setShowCardRatings(v: Boolean) { prefs.edit().putBoolean(K_CARD_RATINGS, v).apply(); _state.value = read() }
    fun setRatingSources(v: String) { prefs.edit().putString(K_RATING_SOURCES, v).apply(); _state.value = read() }
    fun setCardGlowEnabled(v: Boolean) { prefs.edit().putBoolean(K_CARD_GLOW, v).apply(); _state.value = read() }
    fun setCardBorderBreathingEnabled(v: Boolean) { prefs.edit().putBoolean(K_CARD_BORDER_BREATHING, v).apply(); _state.value = read() }
    fun setCrossServerSearch(v: Boolean) { prefs.edit().putBoolean(K_CROSS_SEARCH, v).apply(); _state.value = read() }
    fun setIsolatedAccountMode(v: Boolean) { prefs.edit().putBoolean(K_ISOLATED_ACCOUNT_MODE, v).apply(); _state.value = read() }
    fun setStrDirectPlay(v: Boolean) { prefs.edit().putBoolean(K_STR_DIRECT, v).apply(); _state.value = read() }
    fun setMediaPrefetch(v: Boolean) { prefs.edit().putBoolean(K_MEDIA_PREFETCH, v).apply(); _state.value = read() }
    fun setHomeRankings(v: Boolean) { prefs.edit().putBoolean(K_HOME_RANKINGS, v).apply(); _state.value = read() }
    fun setHomeChartLayouts(v: String) { prefs.edit().putString(K_HOME_CHART_LAYOUTS, v).apply(); _state.value = read() }
    fun applyHomeChartLayoutPreset(preset: HomeChartLayoutPreset) {
        setHomeChartLayouts(HomeChartLayoutPolicy.presetConfig(preset))
    }
    fun setHomeChartOrientation(chart: HomeChart, orientation: ChartCardOrientation) {
        val next = HomeChartLayoutPolicy.withChartOrientation(_state.value.homeChartLayouts, chart, orientation)
        setHomeChartLayouts(next)
    }
    fun setAudioOutputMode(mode: AudioOutputMode) {
        val effective = AudioOutputMode.effectiveForPlatform(mode, BuildConfig.IS_TV_FLAVOR)
        prefs.edit().putString(K_AUDIO_OUTPUT_MODE, effective.prefValue).apply()
        _state.value = read()
    }
    fun setAudioOutputMode(prefValue: String) {
        setAudioOutputMode(AudioOutputMode.fromPrefValue(prefValue, BuildConfig.IS_TV_FLAVOR))
    }
    fun setDvCompatMode(mode: DolbyVisionCompatMode) {
        prefs.edit().putString(K_DV_COMPAT_MODE, mode.prefValue).apply()
        _state.value = read()
    }
    fun setDvCompatMode(prefValue: String) {
        setDvCompatMode(DolbyVisionCompatMode.fromPrefValue(prefValue))
    }
    fun setAutoMatchFrameRate(v: Boolean) { prefs.edit().putBoolean(K_AUTO_MATCH_FRAME_RATE, v).apply(); _state.value = read() }
    fun setRefreshRateSwitchDelayMs(ms: Int) {
        prefs.edit().putInt(K_REFRESH_RATE_SWITCH_DELAY_MS, ms.coerceIn(0, 5_000)).apply()
        _state.value = read()
    }
    /** 套用播放缓冲策略预设；切到「自定义」时保留用户已调整的时长与内存值。 */
    fun applyPlaybackBufferPreset(mode: String) {
        val editor = prefs.edit().putString(K_PLAYBACK_BUFFER_MODE, mode)
        when (mode) {
            "标准" -> editor
                .putInt(K_CUSTOM_BUFFER_DURATION_SEC, 50)
                .putInt(K_CUSTOM_BUFFER_MEMORY_MB, 64)
                .putBoolean(K_READ_AHEAD_ENABLED, false)
            "高码率大缓冲" -> editor
                .putInt(K_CUSTOM_BUFFER_DURATION_SEC, 90)
                .putInt(K_CUSTOM_BUFFER_MEMORY_MB, 160)
                .putBoolean(K_READ_AHEAD_ENABLED, true)
            "自动" -> editor
                .putInt(K_CUSTOM_BUFFER_DURATION_SEC, 50)
                .putInt(K_CUSTOM_BUFFER_MEMORY_MB, 96)
                .putBoolean(K_READ_AHEAD_ENABLED, true)
            else -> Unit
        }
        editor.apply()
        _state.value = read()
    }
    fun setCustomBufferDurationSec(sec: Int) {
        prefs.edit()
            .putInt(K_CUSTOM_BUFFER_DURATION_SEC, sec.coerceIn(15, 180))
            .putString(K_PLAYBACK_BUFFER_MODE, "自定义")
            .apply()
        _state.value = read()
    }
    fun setCustomBufferMemoryMb(mb: Int) {
        prefs.edit()
            .putInt(K_CUSTOM_BUFFER_MEMORY_MB, mb.coerceIn(32, 256))
            .putString(K_PLAYBACK_BUFFER_MODE, "自定义")
            .apply()
        _state.value = read()
    }
    fun setReadAheadEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(K_READ_AHEAD_ENABLED, enabled).apply()
        _state.value = read()
    }
    fun setNextEpisodePreload(enabled: Boolean) {
        prefs.edit().putBoolean(K_NEXT_EPISODE_PRELOAD, enabled).apply()
        _state.value = read()
    }
    fun setNextEpisodePreloadTriggerPercent(percent: Int) {
        prefs.edit().putInt(K_NEXT_EPISODE_PRELOAD_TRIGGER_PERCENT, percent.coerceIn(75, 95)).apply()
        _state.value = read()
    }
    fun setDefaultVideoVersion(v: String) { prefs.edit().putString(K_DEFAULT_VIDEO_VER, v).apply(); _state.value = read() }
    fun setVideoPrefResolution(v: String) {
        prefs.edit().putString(K_VIDEO_PREF_RES, v).putString(K_DEFAULT_VIDEO_VER, "自定义").apply()
        _state.value = read()
    }
    fun setVideoPrefDynamicRange(v: String) {
        prefs.edit().putString(K_VIDEO_PREF_RANGE, v).putString(K_DEFAULT_VIDEO_VER, "自定义").apply()
        _state.value = read()
    }
    fun setVideoPrefAudioCodec(v: String) {
        prefs.edit().putString(K_VIDEO_PREF_AUDIO_CODEC, v).putString(K_DEFAULT_VIDEO_VER, "自定义").apply()
        _state.value = read()
    }
    fun setVideoPrefAudioChannels(v: String) {
        prefs.edit().putString(K_VIDEO_PREF_AUDIO_CH, v).putString(K_DEFAULT_VIDEO_VER, "自定义").apply()
        _state.value = read()
    }
    fun setVideoPrefBitrate(v: String) {
        prefs.edit().putString(K_VIDEO_PREF_BITRATE, v).putString(K_DEFAULT_VIDEO_VER, "自定义").apply()
        _state.value = read()
    }
    fun setVideoPrefPriority(v: String) {
        prefs.edit().putString(K_VIDEO_PREF_PRIORITY, v).putString(K_DEFAULT_VIDEO_VER, "自定义").apply()
        _state.value = read()
    }
    /** 一键套用默认视频版本预设策略（影响多版本片源时的自动优选）。 */
    fun applyVideoVersionPreset(preset: String) {
        val editor = prefs.edit().putString(K_DEFAULT_VIDEO_VER, preset)
        when (preset) {
            "影院发烧" -> editor
                .putString(K_VIDEO_PREF_RES, "优先 4K")
                .putString(K_VIDEO_PREF_RANGE, "DV 优先")
                .putString(K_VIDEO_PREF_AUDIO_CODEC, "无损源码优先")
                .putString(K_VIDEO_PREF_AUDIO_CH, "7.1/多声道优先")
                .putString(K_VIDEO_PREF_BITRATE, "最高码率")
                .putString(K_VIDEO_PREF_PRIORITY, "画质优先")
            "均衡高画质" -> editor
                .putString(K_VIDEO_PREF_RES, "优先 4K")
                .putString(K_VIDEO_PREF_RANGE, "不限")
                .putString(K_VIDEO_PREF_AUDIO_CODEC, "杜比优先")
                .putString(K_VIDEO_PREF_AUDIO_CH, "5.1 优先")
                .putString(K_VIDEO_PREF_BITRATE, "均衡 ≤30M")
                .putString(K_VIDEO_PREF_PRIORITY, "画质优先")
            "电视兼容优先" -> editor
                .putString(K_VIDEO_PREF_RES, "不限")
                .putString(K_VIDEO_PREF_RANGE, "避开 DV")
                .putString(K_VIDEO_PREF_AUDIO_CODEC, "兼容优先")
                .putString(K_VIDEO_PREF_AUDIO_CH, "5.1 优先")
                .putString(K_VIDEO_PREF_BITRATE, "均衡 ≤30M")
                .putString(K_VIDEO_PREF_PRIORITY, "动态范围优先")
            "流畅省流" -> editor
                .putString(K_VIDEO_PREF_RES, "封顶 1080p")
                .putString(K_VIDEO_PREF_RANGE, "SDR 优先")
                .putString(K_VIDEO_PREF_AUDIO_CODEC, "兼容优先")
                .putString(K_VIDEO_PREF_AUDIO_CH, "不限")
                .putString(K_VIDEO_PREF_BITRATE, "省流 ≤8M")
                .putString(K_VIDEO_PREF_PRIORITY, "带宽优先")
            else -> editor
                .putString(K_VIDEO_PREF_RES, "不限")
                .putString(K_VIDEO_PREF_RANGE, "不限")
                .putString(K_VIDEO_PREF_AUDIO_CODEC, "不限")
                .putString(K_VIDEO_PREF_AUDIO_CH, "不限")
                .putString(K_VIDEO_PREF_BITRATE, "最高码率")
                .putString(K_VIDEO_PREF_PRIORITY, "画质优先")
        }
        editor.apply()
        _state.value = read()
    }
    fun setPreferredSubtitleVersion(v: String) { prefs.edit().putString(K_PREF_SUB_VER, v).apply(); _state.value = read() }
    fun setSubtitleSize(v: String) { prefs.edit().putString(K_SUB_SIZE, v).apply(); _state.value = read() }
    fun setSubtitlePosition(v: String) { prefs.edit().putString(K_SUB_POS, v).apply(); _state.value = read() }
    fun setSubtitleColor(v: String) { prefs.edit().putString(K_SUB_COLOR, v).apply(); _state.value = read() }
    fun setExpTmdbThumbFallback(v: Boolean) { prefs.edit().putBoolean(K_EXP_TMDB_THUMB, v).apply(); _state.value = read() }
    fun setExpUnpinLeftFocus(v: Boolean) { prefs.edit().putBoolean(K_EXP_UNPIN_FOCUS, v).apply(); _state.value = read() }
    fun setExpTextPrefetch(v: Boolean) { prefs.edit().putBoolean(K_EXP_TEXT_PREFETCH, v).apply(); _state.value = read() }
    fun setExpComposeLinkSlot(v: Boolean) { prefs.edit().putBoolean(K_EXP_LINKSLOT, v).apply(); _state.value = read() }
    fun setExpAsyncNetworkReadAhead(v: Boolean) { prefs.edit().putBoolean(K_EXP_ASYNC_READAHEAD, v).apply(); _state.value = read() }
    fun setAutoCheckUpdate(v: Boolean) { prefs.edit().putBoolean(K_AUTO_CHECK_UPDATE, v).apply(); _state.value = read() }

    /** 恢复备份后从 SharedPreferences 重新同步内存态。 */
    fun reload() {
        _state.value = read()
    }

    companion object {
        internal fun decodeSettings(values: Map<String, *>, strict: Boolean = false): Settings =
            SettingsReader(values, strict).read()

        private const val K_DANMAKU = "danmaku_enabled"
        private const val K_DANMAKU_OPACITY = "danmaku_opacity"
        private const val K_SKIP_INTRO = "skip_intro"
        private const val K_SKIP_OUTRO = "skip_outro"
        private const val K_SUBTITLE = "subtitle_enabled"
        private const val K_LANG = "metadata_lang"
        private const val K_TMDB_API_KEY = "tmdb_api_key"
        private const val K_SEEK_STEP = "seek_step_ms"
        private const val K_MARK_INTRO_BAR = "mark_intro_bar"
        private const val K_INTRO_BEHAVIOR = "intro_skip_behavior"
        private const val K_INTRO_SOURCE = "intro_data_source"
        private const val K_DOUBLE_BACK_EXIT_PLAYER = "double_back_exit_player"
        private const val K_DANMAKU_SOURCE = "danmaku_source"
        private const val K_DANMAKU_CUSTOM_URL = "danmaku_custom_url"
        private const val K_DANDAN_APP_ID = "dandan_app_id"
        private const val K_DANDAN_APP_SECRET = "dandan_app_secret"
        private const val K_DANMAKU_AUTO = "danmaku_auto_enable"
        private const val K_DANMAKU_REMEMBER = "danmaku_remember"
        private const val K_DANMAKU_FONTSIZE = "danmaku_font_size"
        private const val K_DANMAKU_SPEED = "danmaku_speed"
        private const val K_DANMAKU_AREA = "danmaku_area"
        private const val K_STARTUP_PAGE = "startup_page"
        private const val K_HOME_REC_FILTER = "home_rec_filter"
        private const val K_LIB_DEFAULT_SORT = "lib_default_sort"
        private const val K_SEARCH_SOURCE = "search_source"
        private const val K_SEEK_DELAY_SEC = "seek_delay_sec"
        private const val K_HIDE_HOME_REC = "hide_home_rec"
        private const val K_LANDSCAPE_POSTER = "landscape_poster"
        private const val K_CARD_WATCH_INDICATORS = "card_watch_indicators"
        private const val K_CARD_RATINGS = "card_ratings"
        private const val K_RATING_SOURCES = "rating_sources"
        private const val K_CARD_GLOW = "card_glow_enabled"
        private const val K_CARD_BORDER_BREATHING = "card_border_breathing"
        private const val K_CROSS_SEARCH = "cross_server_search"
        private const val K_ISOLATED_ACCOUNT_MODE = "isolated_account_mode"
        private const val K_STR_DIRECT = "str_direct_play"
        private const val K_MEDIA_PREFETCH = "media_prefetch"
        private const val K_HOME_RANKINGS = "home_rankings"
        private const val K_HOME_CHART_LAYOUTS = "home_chart_layouts"
        private const val K_AUDIO_OUTPUT_MODE = "audio_output_mode"
        val DEFAULT_AUDIO_OUTPUT_MODE: String = AudioOutputMode.defaultForPlatform(BuildConfig.IS_TV_FLAVOR).prefValue
        private const val K_DV_COMPAT_MODE = "dv_compat_mode"
        val DEFAULT_DV_COMPAT_MODE: String = DolbyVisionCompatMode.DEFAULT.prefValue
        private const val K_AUTO_MATCH_FRAME_RATE = "auto_match_frame_rate"
        private const val K_REFRESH_RATE_SWITCH_DELAY_MS = "refresh_rate_switch_delay_ms"
        private const val K_PLAYBACK_BUFFER_MODE = "playback_buffer_mode"
        private const val K_CUSTOM_BUFFER_DURATION_SEC = "custom_buffer_duration_sec"
        private const val K_CUSTOM_BUFFER_MEMORY_MB = "custom_buffer_memory_mb"
        private const val K_READ_AHEAD_ENABLED = "read_ahead_enabled"
        private const val K_NEXT_EPISODE_PRELOAD = "next_episode_preload"
        private const val K_NEXT_EPISODE_PRELOAD_TRIGGER_PERCENT = "next_episode_preload_trigger_percent"
        private const val K_DEFAULT_VIDEO_VER = "default_video_version"
        private const val K_VIDEO_PREF_RES = "video_pref_resolution"
        private const val K_VIDEO_PREF_RANGE = "video_pref_dynamic_range"
        private const val K_VIDEO_PREF_AUDIO_CODEC = "video_pref_audio_codec"
        private const val K_VIDEO_PREF_AUDIO_CH = "video_pref_audio_channels"
        private const val K_VIDEO_PREF_BITRATE = "video_pref_bitrate"
        private const val K_VIDEO_PREF_PRIORITY = "video_pref_priority"
        private const val K_PREF_SUB_VER = "preferred_subtitle_version"
        private const val K_SUB_SIZE = "subtitle_size"
        private const val K_SUB_POS = "subtitle_position"
        private const val K_SUB_COLOR = "subtitle_color"
        private const val K_EXP_TMDB_THUMB = "exp_tmdb_thumb"
        private const val K_EXP_UNPIN_FOCUS = "exp_unpin_focus"
        private const val K_EXP_TEXT_PREFETCH = "exp_text_prefetch"
        private const val K_EXP_LINKSLOT = "exp_linkslot"
        private const val K_EXP_ASYNC_READAHEAD = "exp_async_readahead"
        private const val K_AUTO_CHECK_UPDATE = "auto_check_update"

        val ALL_RATING_SOURCES: List<String> = listOf("豆瓣", "IMDb", "TMDB", "烂番茄", "Bangumi", "媒体库")
        const val DEFAULT_RATING_SOURCES: String = "TMDB,Bangumi,媒体库"

        val ALL_INTRO_SOURCES: List<String> = listOf(
            "本地手动",
            "服务器标记",
            "内嵌章节",
            "TheIntroDB",
            "AniSkip",
            "TheOtherDB",
            "Seekr",
        )
        const val DEFAULT_INTRO_SOURCES: String = "本地手动,服务器标记,内嵌章节,TheIntroDB,AniSkip"
        val ALL_DANMAKU_SOURCES: List<String> = listOf("弹弹play", "自定义", "仅本地")
        const val DEFAULT_DANMAKU_SOURCES: String = "弹弹play,仅本地"

        /** 解析用户勾选的有效弹幕源（自动过滤历史已移除的第三方抓取源）。 */
        fun parseDanmakuSources(raw: String): List<String> =
            parseTokens(raw).mapNotNull { token ->
                ALL_DANMAKU_SOURCES.firstOrNull { it.equals(token, ignoreCase = true) }
            }.distinct()

        /** 清洗并迁移历史弹幕源配置：移除已下线源；若清洗后为空则回落默认值。 */
        fun sanitizeDanmakuSources(raw: String): String {
            val valid = parseDanmakuSources(raw)
            return if (valid.isEmpty()) DEFAULT_DANMAKU_SOURCES else valid.joinToString(",")
        }

        /** 解析用户勾选的评分来源集合（允许为空集，表示全部隐藏）。 */
        fun parseRatingSources(raw: String): Set<String> =
            parseTokens(raw).filter { token -> ALL_RATING_SOURCES.any { it.equals(token, ignoreCase = true) } }
                .mapNotNull { token -> ALL_RATING_SOURCES.firstOrNull { it.equals(token, ignoreCase = true) } }
                .toSet()

        /** 解析逗号分隔的多选设置项，保留原有顺序并去重。 */
        fun parseTokens(raw: String): List<String> =
            raw.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        /** 切换某多选选项；当 [requireAtLeastOne] 为 true 且为最后一个选中项时不允许取消。 */
        fun toggleToken(
            raw: String,
            token: String,
            orderedPool: List<String>? = null,
            requireAtLeastOne: Boolean = false,
        ): String {
            val cur = parseTokens(raw).toMutableList()
            if (cur.any { it.equals(token, ignoreCase = true) }) {
                if (requireAtLeastOne && cur.size <= 1) return cur.joinToString(",")
                cur.removeAll { it.equals(token, ignoreCase = true) }
            } else {
                cur.add(token)
            }
            val ordered = if (orderedPool != null) {
                orderedPool.filter { opt -> cur.any { it.equals(opt, ignoreCase = true) } } +
                    cur.filter { c -> orderedPool.none { it.equals(c, ignoreCase = true) } }
            } else cur
            return ordered.distinct().joinToString(",")
        }

        /** 解析「搜索来源」多选配置（兼容历史单选值 "全部"/"媒体库"/"TMDB" 与多选 "媒体库,TMDB"）。 */
        fun parseSearchTargets(raw: String): Pair<Boolean, Boolean> {
            val tokens = parseTokens(raw)
            if (tokens.isEmpty() || tokens.any { it == "全部" }) return true to true
            val hasLib = tokens.any { it == "媒体库" }
            val hasTmdb = tokens.any { it == "TMDB" }
            return if (!hasLib && !hasTmdb) (true to true) else (hasLib to hasTmdb)
        }

        @Volatile private var instance: AppSettingsStore? = null
        fun get(ctx: Context): AppSettingsStore =
            instance ?: synchronized(this) {
                instance ?: AppSettingsStore(ctx.applicationContext).also { instance = it }
            }
    }
}
