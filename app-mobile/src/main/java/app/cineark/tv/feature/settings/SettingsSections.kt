package app.cineark.tv.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldAutoPlayHeroTrailer
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.home.formatServerLibraryLayoutSummary
import kotlin.math.abs

// —— 6 大分类内容区（全部仅展示真实已接线的设置项）——

@Composable
internal fun DisplayVisualContent(
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    railFocus: FocusRequester,
    recFilterFocus: FocusRequester,
    ratingSourcesFocus: FocusRequester,
    activeServerId: String? = null,
    libraryViewsCount: Int = 0,
    onInspect: (SettingInspectorInfo) -> Unit,
    onOpenRecFilter: () -> Unit,
    onOpenRatingSources: () -> Unit,
    onOpenServerLibraryLayout: () -> Unit = {},
) {
    val profile = LocalArkUiProfile.current
    val mobileSettings = rememberMobileSettings(store)
    SettingsSectionCard("启动与首页", accent, onInspect, railFocus) {
        Stepper(
            label = "启动页面",
            options = STARTUP_PAGE_OPTIONS,
            current = s.startupPage,
            description = "应用启动后进入的默认页面。",
            onSelect = { store?.setStartupPage(it) },
        )
        Toggle(
            label = "隐藏首页推荐",
            subtitle = "隐藏每日推荐与猜你喜欢",
            checked = s.hideHomeRecommendations,
            description = "仅保留继续观看与媒体库入口。",
            onBadge = "已隐藏",
            offBadge = "显示",
            onChange = { store?.setHideHomeRecommendations(it) },
        )
        if (resolveShouldAutoPlayHeroTrailer(profile)) {
            Toggle(
                label = "预告片播放声音",
                subtitle = "首页与详情页自动播预告片时开启声音",
                checked = s.trailerAudioEnabled,
                description = "默认静音自动播放背景预告片；开启后将输出原声音频。",
                onBadge = "有声",
                offBadge = "静音",
                onChange = { store?.setTrailerAudioEnabled(it) },
            )
        }
        Drill(
            label = "首页推荐过滤",
            summary = formatHomeRecSummary(s.homeRecFilter),
            badgeText = "筛选",
            description = "按类型、媒体库或分级过滤推荐。",
            hint = "进入筛选",
            modifier = Modifier.focusRequester(recFilterFocus),
            onClick = onOpenRecFilter,
        )
        if (!activeServerId.isNullOrBlank()) {
            Drill(
                label = "媒体库隐藏与栏目排序",
                summary = formatServerLibraryLayoutSummary(
                    raw = mobileSettings.serverLibraryLayouts,
                    serverId = activeServerId,
                    totalViewsCount = libraryViewsCount,
                ),
                badgeText = "按服务器",
                description = "按服务器单独隐藏指定媒体库，并自定义首页栏目与媒体库目录排列顺序。",
                hint = "管理栏目",
                onClick = onOpenServerLibraryLayout,
            )
        }
    }

    SettingsSectionCard("海报与角标", accent, onInspect, railFocus) {
        Toggle(
            label = "横版海报",
            subtitle = "使用 16:9 横版海报",
            checked = s.landscapePoster,
            description = "关闭后显示 2:3 竖版海报。",
            onBadge = "16:9 横版",
            offBadge = "2:3 竖版",
            onChange = { store?.setLandscapePoster(it) },
        )
        Toggle(
            label = "观看状态角标",
            subtitle = "右上角显示观看进度与未看集数",
            checked = s.showCardWatchIndicators,
            description = "在海报右上角显示观看状态。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setShowCardWatchIndicators(it) },
        )
        Toggle(
            label = "卡片评分角标",
            subtitle = "右下角显示评分",
            checked = s.showCardRatings,
            description = "显示媒体库或榜单自带评分。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setShowCardRatings(it) },
        )
        val enabledRatingCount = AppSettingsStore.parseRatingSources(s.ratingSources).size
        Drill(
            label = "评分来源",
            summary = formatRatingSourcesSummary(s.ratingSources),
            badgeText = "$enabledRatingCount/${AppSettingsStore.ALL_RATING_SOURCES.size}",
            description = "默认启用 TMDB、Bangumi 与媒体库，其余按需开启。",
            modifier = Modifier.focusRequester(ratingSourcesFocus),
            onClick = onOpenRatingSources,
        )
    }

    SettingsSectionCard("语言与元数据", accent, onInspect, railFocus) {
        Stepper(
            label = "元数据语言",
            options = METADATA_LANG_OPTIONS,
            current = s.preferredMetadataLang,
            valueLabel = ::formatMetadataLangLabel,
            description = "优先请求的 TMDB 标题、简介与海报语言。",
            onSelect = { store?.setPreferredMetadataLang(it) },
        )
    }
}

@Composable
internal fun PlaybackDecodeContent(
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    railFocus: FocusRequester,
    videoVersionFocus: FocusRequester,
    preferredSubtitlesFocus: FocusRequester,
    onInspect: (SettingInspectorInfo) -> Unit,
    onOpenVideoVersionPolicy: () -> Unit,
    onOpenPreferredSubtitles: () -> Unit,
) {
    SettingsSectionCard("画质与音频", accent, onInspect, railFocus) {
        Drill(
            label = "默认视频版本",
            summary = formatVideoVersionRuleSummary(s),
            badgeText = "选流规则",
            description = "多版本片源按分辨率、HDR、音轨与码率自动选择。",
            hint = "进入配置",
            modifier = Modifier.focusRequester(videoVersionFocus),
            onClick = onOpenVideoVersionPolicy,
        )
        val audioOptions = AudioOutputMode.entriesForPlatform(isTv = false)
        val currentAudioMode = AudioOutputMode.effectiveForPlatform(s.audioOutputModeEnum, isTv = false)
        Stepper(
            label = "音频输出模式",
            subtitle = currentAudioMode.subtitleFor(isTv = false),
            options = audioOptions,
            current = currentAudioMode,
            valueLabel = { it.labelFor(isTv = false) },
            description = currentAudioMode.descriptionFor(isTv = false),
            onSelect = { store?.setAudioOutputMode(it) },
        )
        val currentDvMode = s.dvCompatModeEnum
        Stepper(
            label = "杜比视界 P7 兼容",
            subtitle = currentDvMode.subtitleFor(isTv = false),
            options = DolbyVisionCompatMode.entries,
            current = currentDvMode,
            valueLabel = { it.label },
            description = currentDvMode.descriptionFor(isTv = false),
            onSelect = { store?.setDvCompatMode(it) },
        )
    }

    SettingsSectionCard("缓冲与预加载", accent, onInspect, railFocus) {
        Stepper(
            label = "缓冲策略",
            options = BUFFER_MODE_OPTIONS,
            current = s.playbackBufferMode,
            description = "默认自动分配，也可切换预设或自定义。",
            onSelect = { store?.applyPlaybackBufferPreset(it) },
        )
        Stepper(
            label = "缓冲时长",
            options = BUFFER_DURATION_OPTIONS,
            current = s.customBufferDurationSec,
            valueLabel = { "${it} 秒" },
            description = "前向最大内存缓冲时长，不占本地存储。",
            onSelect = { store?.setCustomBufferDurationSec(it) },
        )
        Stepper(
            label = "可用缓冲内存",
            options = BUFFER_MEMORY_OPTIONS,
            current = s.customBufferMemoryMb,
            valueLabel = { "${it} MB" },
            description = "播放器与预读的内存上限，内存紧张时自动收缩。",
            onSelect = { store?.setCustomBufferMemoryMb(it) },
        )
        Toggle(
            label = "内存预读",
            subtitle = "单连接顺序预读，不落盘",
            checked = s.readAheadEnabled,
            description = "减少高码率卡顿并兼容限流网盘；低内存设备可关闭。",
            onBadge = "已开启",
            offBadge = "已关闭",
            onChange = { store?.setReadAheadEnabled(it) },
        )
        Toggle(
            label = "下一集预加载",
            subtitle = "临近集尾提前缓冲下一集",
            checked = s.nextEpisodePreload,
            description = "加快连播切集速度；严格限单连接的网盘建议关闭。",
            onBadge = "已开启",
            offBadge = "已关闭",
            onChange = { store?.setNextEpisodePreload(it) },
        )
        Stepper(
            label = "预加载触发进度",
            options = NEXT_EPISODE_PRELOAD_TRIGGER_OPTIONS,
            current = s.nextEpisodePreloadTriggerPercent,
            valueLabel = { "${it}%" },
            description = "播放到该进度时开始预加载下一集。",
            onSelect = { store?.setNextEpisodePreloadTriggerPercent(it) },
        )
    }

    SettingsSectionCard("字幕", accent, onInspect, railFocus) {
        Toggle(
            label = "默认开启字幕",
            subtitle = "开播时自动加载匹配字幕",
            checked = s.subtitleEnabled,
            description = "控制播放时是否默认显示字幕。",
            onChange = { store?.setSubtitleEnabled(it) },
        )
        Drill(
            label = "首选字幕版本",
            summary = formatSubtitlePrefSummary(s.preferredSubtitleVersion),
            badgeText = "多选",
            description = "开播自动选择字幕时的语言优先级。",
            modifier = Modifier.focusRequester(preferredSubtitlesFocus),
            onClick = onOpenPreferredSubtitles,
        )
        Stepper(
            label = "字幕字号",
            options = SUBTITLE_SIZE_OPTIONS,
            current = s.subtitleSize,
            description = "调整字幕大小。",
            onSelect = { store?.setSubtitleSize(it) },
        )
        Stepper(
            label = "字幕位置",
            options = SUBTITLE_POS_OPTIONS,
            current = s.subtitlePosition,
            description = "调整字幕距屏幕底部的高度。",
            onSelect = { store?.setSubtitlePosition(it) },
        )
        Stepper(
            label = "字幕颜色",
            options = SUBTITLE_COLOR_OPTIONS,
            current = s.subtitleColor,
            description = "选择字幕颜色。",
            onSelect = { store?.setSubtitleColor(it) },
        )
    }
}

@Composable
internal fun ControlsSkipContent(
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    railFocus: FocusRequester,
    introSourcesFocus: FocusRequester,
    onInspect: (SettingInspectorInfo) -> Unit,
    onOpenIntroSources: () -> Unit,
) {
    val mobileSettings = rememberMobileSettings(store)
    SettingsSectionCard("画中画与后台播放", accent, onInspect, railFocus) {
        Toggle(
            label = "切后台自动画中画",
            subtitle = "播放视频时返回桌面自动切换小窗播放",
            checked = mobileSettings.autoEnterPip,
            description = "播放中按 Home 键或上滑回桌面时自动进入系统画中画（PiP）悬浮窗。",
            onBadge = "自动小窗",
            offBadge = "仅手动",
            onChange = { store?.setAutoEnterPip(it) },
        )
        Toggle(
            label = "后台听剧（息屏继续播放）",
             subtitle = "锁屏或切至后台未开小窗时保留音频播放",
            checked = mobileSettings.backgroundAudioPlayback,
            description = "开启后息屏或切出应用不会自动暂停播放器，适合当广播听剧；若需切桌面纯后台听剧可关闭自动画中画。",
            onBadge = "已开启",
            offBadge = "切出暂停",
            onChange = { store?.setBackgroundAudioPlayback(it) },
        )
    }

    SettingsSectionCard("进度与退出", accent, onInspect, railFocus) {
        Toggle(
            label = "进度条标记片头尾",
            subtitle = "在进度条上高亮片头与片尾区间",
            checked = s.markIntroOnBar,
            description = "进度条用绿色标出片头、琥珀色标出片尾。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setMarkIntroOnBar(it) },
        )
        Toggle(
            label = "返回键二次确认退出",
            subtitle = "2 秒内连按两次返回退出播放",
            checked = s.doubleBackToExitPlayer,
            description = "防止播放中误按返回键退出。",
            onChange = { store?.setDoubleBackToExitPlayer(it) },
        )
    }

    SettingsSectionCard("片头片尾跳过", accent, onInspect, railFocus) {
        Stepper(
            label = "跳过行为",
            options = INTRO_BEHAVIOR_OPTIONS,
            current = s.introSkipBehavior,
            description = "进入片头或片尾时的默认动作。",
            onSelect = { next ->
                store?.setIntroSkipBehavior(next)
                if (next == "关闭") store?.setSkipIntro(false)
                else if (next == "自动跳过") store?.setSkipIntro(true)
            },
        )
        Toggle(
            label = "自动跳过片头",
            subtitle = "进入片头时自动跳至正片",
            checked = s.skipIntro,
            description = "自动跳过已识别的片头。",
            onChange = { store?.setSkipIntro(it) },
        )
        Toggle(
            label = "自动跳过片尾",
            subtitle = "进入片尾时自动跳过或切集",
            checked = s.skipOutro,
            description = "自动跳过已识别的片尾。",
            onChange = { store?.setSkipOutro(it) },
        )
        val enabledIntroCount = AppSettingsStore.parseTokens(s.introDataSource).size
        Drill(
            label = "片头片尾数据来源",
            summary = formatIntroSourceSummary(s.introDataSource),
            badgeText = "$enabledIntroCount/${AppSettingsStore.ALL_INTRO_SOURCES.size}",
            description = "默认启用前 5 项，其余按需开启。",
            modifier = Modifier.focusRequester(introSourcesFocus),
            onClick = onOpenIntroSources,
        )
    }
}

@Composable
internal fun DanmakuContent(
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    railFocus: FocusRequester,
    danmakuSourcesFocus: FocusRequester,
    onInspect: (SettingInspectorInfo) -> Unit,
    onOpenDanmakuSources: () -> Unit,
) {
    SettingsSectionCard("弹幕与数据源", accent, onInspect, railFocus) {
        Toggle(
            label = "启用弹幕",
            subtitle = "弹幕总开关",
            checked = s.danmakuEnabled,
            description = "关闭后不加载也不显示弹幕。",
            onChange = { store?.setDanmakuEnabled(it) },
        )
        Toggle(
            label = "自动启用弹幕",
            subtitle = "匹配到弹幕时自动显示",
            checked = s.danmakuAutoEnable,
            description = "开播匹配到弹幕后自动开启。",
            onBadge = "自动",
            offBadge = "手动",
            onChange = { store?.setDanmakuAutoEnable(it) },
        )
        Toggle(
            label = "记住弹幕选择",
            subtitle = "记住上次的弹幕开关状态",
            checked = s.danmakuRememberChoice,
            description = "下次播放延续上次的弹幕开关。",
            onChange = { store?.setDanmakuRememberChoice(it) },
        )
        val dmCount = AppSettingsStore.parseDanmakuSources(s.danmakuSource).size
        Drill(
            label = "弹幕源与自定义地址",
            summary = formatDanmakuSourceSummary(s.danmakuSource, s.danmakuCustomUrl),
            badgeText = "$dmCount/${AppSettingsStore.ALL_DANMAKU_SOURCES.size}",
            description = "支持弹弹play、自建服务与本地 XML 弹幕。",
            hint = "进入配置",
            modifier = Modifier.focusRequester(danmakuSourcesFocus),
            onClick = onOpenDanmakuSources,
        )
    }

    SettingsSectionCard("弹幕样式", accent, onInspect, railFocus) {
        val closestOpacity = DANMAKU_OPACITY_OPTIONS.minByOrNull { abs(it - s.danmakuOpacity) } ?: 1.0f
        Stepper(
            label = "弹幕不透明度",
            options = DANMAKU_OPACITY_OPTIONS,
            current = closestOpacity,
            valueLabel = { "${(it * 100).toInt()}%" },
            description = "降低不透明度可减少画面遮挡。",
            onSelect = { store?.setDanmakuOpacity(it) },
        )
        Stepper(
            label = "弹幕字号",
            options = DANMAKU_FONT_OPTIONS,
            current = s.danmakuFontSize,
            description = "调整弹幕字号。",
            onSelect = { store?.setDanmakuFontSize(it) },
        )
        Stepper(
            label = "弹幕滚动速度",
            options = DANMAKU_SPEED_OPTIONS,
            current = s.danmakuSpeed,
            description = "调整弹幕滚动速度。",
            onSelect = { store?.setDanmakuSpeed(it) },
        )
        Stepper(
            label = "弹幕显示区域",
            options = DANMAKU_AREA_OPTIONS,
            current = s.danmakuArea,
            description = "限制弹幕显示范围，避免遮挡字幕。",
            onSelect = { store?.setDanmakuArea(it) },
        )
    }
}
