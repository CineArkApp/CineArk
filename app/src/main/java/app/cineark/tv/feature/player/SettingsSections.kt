package app.cineark.tv.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowDisplayRefreshRate
import app.cineark.tv.core.ui.adaptive.resolveShouldShowQrLogin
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
    onInspect: (SettingInspectorInfo) -> Unit,
    onOpenRecFilter: () -> Unit,
    onOpenRatingSources: () -> Unit,
) {
    SettingsSectionCard("启动与首页", accent, onInspect, railFocus) {
        stepper(
            label = "启动页面",
            options = STARTUP_PAGE_OPTIONS,
            current = s.startupPage,
            description = "启动后的默认首屏。",
            onSelect = { store?.setStartupPage(it) },
        )
        toggle(
            label = "隐藏首页推荐",
            subtitle = "关闭每日推荐与猜你喜欢",
            checked = s.hideHomeRecommendations,
            description = "首页仅保留继续观看与媒体库。",
            onBadge = "已隐藏",
            offBadge = "显示",
            onChange = { store?.setHideHomeRecommendations(it) },
        )
        drill(
            label = "首页推荐过滤",
            summary = formatHomeRecSummary(s.homeRecFilter),
            badgeText = "筛选",
            description = "按类型、媒体库或分级屏蔽推荐内容。",
            hint = "进入筛选",
            modifier = Modifier.focusRequester(recFilterFocus),
            onClick = onOpenRecFilter,
        )
    }

    SettingsSectionCard("海报与焦点质感", accent, onInspect, railFocus) {
        toggle(
            label = "横版海报",
            subtitle = "媒体行使用 16:9 横图",
            checked = s.landscapePoster,
            description = "关闭则显示 2:3 竖版海报。",
            onBadge = "16:9 横版",
            offBadge = "2:3 竖版",
            onChange = { store?.setLandscapePoster(it) },
        )
        toggle(
            label = "观看状态角标",
            subtitle = "右上角显示已看/未看集数",
            checked = s.showCardWatchIndicators,
            description = "在海报右上角显示观看进度角标。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setShowCardWatchIndicators(it) },
        )
        toggle(
            label = "卡片评分角标",
            subtitle = "右下角显示自带评分",
            checked = s.showCardRatings,
            description = "显示媒体库或榜单原站评分，不受下方评分来源影响。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setShowCardRatings(it) },
        )
        val enabledRatingCount = AppSettingsStore.parseRatingSources(s.ratingSources).size
        drill(
            label = "评分来源",
            summary = formatRatingSourcesSummary(s.ratingSources),
            badgeText = "$enabledRatingCount/${AppSettingsStore.ALL_RATING_SOURCES.size}",
            description = "默认启用 TMDB、Bangumi、媒体库，其余按需开启。",
            modifier = Modifier.focusRequester(ratingSourcesFocus),
            onClick = onOpenRatingSources,
        )
        toggle(
            label = "卡片环境光晕",
            subtitle = "聚焦时透出海报主色光晕",
            checked = s.cardGlowEnabled,
            description = "提取封面主色在聚焦卡片周围投射光晕。",
            onChange = { store?.setCardGlowEnabled(it) },
        )
        toggle(
            label = "聚焦边框呼吸",
            subtitle = "聚焦白框柔和呼吸动画",
            checked = s.cardBorderBreathingEnabled,
            description = "关闭则保持恒定描边。",
            offBadge = "恒亮",
            onChange = { store?.setCardBorderBreathingEnabled(it) },
        )
        toggle(
            label = "焦点自由移动",
            subtitle = "横向滚动不强制左对齐",
            checked = s.expUnpinLeftFocus,
            description = "允许焦点停留在列表自然位置。",
            onBadge = "自由",
            offBadge = "锁定左侧",
            onChange = { store?.setExpUnpinLeftFocus(it) },
        )
    }

    SettingsSectionCard("语言与元数据", accent, onInspect, railFocus) {
        stepper(
            label = "元数据语言",
            options = METADATA_LANG_OPTIONS,
            current = s.preferredMetadataLang,
            valueLabel = ::formatMetadataLangLabel,
            description = "优先请求的 TMDb 标题、简介与海报语言。",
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
    SettingsSectionCard("画质与音频解码", accent, onInspect, railFocus) {
        drill(
            label = "默认视频版本",
            summary = formatVideoVersionRuleSummary(s),
            badgeText = "多维策略",
            description = "多版本片源按清晰度、HDR、音频与码率自动优选。",
            hint = "进入配置",
            modifier = Modifier.focusRequester(videoVersionFocus),
            onClick = onOpenVideoVersionPolicy,
        )
        toggle(
            label = "优先 FFmpeg 音频解码",
            subtitle = "改善 DTS / TrueHD / FLAC 兼容",
            checked = s.ffmpegAudioDecode,
            description = "使用内置 FFmpeg 软解电视不支持的音轨。",
            onBadge = "FFmpeg 优先",
            offBadge = "系统默认",
            onChange = { store?.setFfmpegAudioDecode(it) },
        )
    }

    if (resolveShouldShowDisplayRefreshRate(LocalArkUiProfile.current)) {
        SettingsSectionCard("显示与刷新率", accent, onInspect, railFocus) {
            toggle(
                label = "自动匹配视频帧率",
                subtitle = "电视 / 盒子按片源帧率切换输出",
                checked = s.autoMatchFrameRate,
                description = "自动匹配 23.976 / 24 / 25 / 50 / 60Hz 等刷新率；已有系统级帧率自适应的盒子可保持关闭。",
                onBadge = "已开启",
                offBadge = "系统默认",
                onChange = { store?.setAutoMatchFrameRate(it) },
            )
            stepper(
                label = "切换黑屏延迟起播",
                options = REFRESH_RATE_DELAY_OPTIONS,
                current = s.refreshRateSwitchDelayMs,
                valueLabel = ::formatRefreshRateDelayLabel,
                description = "仅在电视/盒子检测到 HDMI 刷新率变化时暂缓出画，防黑屏吞片头；未切帧率时零延迟。",
                onSelect = { store?.setRefreshRateSwitchDelayMs(it) },
            )
        }
    }

    SettingsSectionCard("播放缓冲与预读", accent, onInspect, railFocus) {
        stepper(
            label = "缓冲策略",
            options = BUFFER_MODE_OPTIONS,
            current = s.playbackBufferMode,
            description = "自动按码率与内存分配，或选自定义微调。",
            onSelect = { store?.applyPlaybackBufferPreset(it) },
        )
        stepper(
            label = "缓冲时长",
            options = BUFFER_DURATION_OPTIONS,
            current = s.customBufferDurationSec,
            valueLabel = { "${it} 秒" },
            description = "调节前向最大缓冲目标（纯内存，不落盘）。",
            onSelect = { store?.setCustomBufferDurationSec(it) },
        )
        stepper(
            label = "可用缓冲内存",
            options = BUFFER_MEMORY_OPTIONS,
            current = s.customBufferMemoryMb,
            valueLabel = { "${it} MB" },
            description = "分配播放器与预读缓冲内存，并带 64MB 剩余堆实时熔断保护。",
            onSelect = { store?.setCustomBufferMemoryMb(it) },
        )
        toggle(
            label = "单连接堆外预读",
            subtitle = "单连接纯内存预读，不落盘",
            checked = s.readAheadEnabled,
            description = "单连接顺序预读，兼容禁下载 Emby 服；低内存可关闭。",
            onBadge = "已开启",
            offBadge = "已关闭",
            onChange = { store?.setReadAheadEnabled(it) },
        )
        toggle(
            label = "下一集无缝预加载",
            subtitle = "临近集尾预缓冲下一集，切集秒开",
            checked = s.nextEpisodePreload,
            description = "复用播放器共享内存预算预加载下一集；ASS 特效字幕保守回退重载，严格单连接网盘可关闭。",
            onBadge = "已开启",
            offBadge = "已关闭",
            onChange = { store?.setNextEpisodePreload(it) },
        )
        stepper(
            label = "预加载触发进度",
            options = NEXT_EPISODE_PRELOAD_TRIGGER_OPTIONS,
            current = s.nextEpisodePreloadTriggerPercent,
            valueLabel = { "${it}%" },
            description = "单集播至此进度（或当前集缓冲至末尾）时触发下一集预加载。",
            onSelect = { store?.setNextEpisodePreloadTriggerPercent(it) },
        )
    }

    SettingsSectionCard("字幕偏好与样式", accent, onInspect, railFocus) {
        toggle(
            label = "默认开启字幕",
            subtitle = "起播自动挂载匹配字幕",
            checked = s.subtitleEnabled,
            description = "控制影片起播时是否默认显示字幕。",
            onChange = { store?.setSubtitleEnabled(it) },
        )
        drill(
            label = "首选字幕版本",
            summary = formatSubtitlePrefSummary(s.preferredSubtitleVersion),
            badgeText = "多选",
            description = "设置起播自动匹配的字幕语言顺序。",
            modifier = Modifier.focusRequester(preferredSubtitlesFocus),
            onClick = onOpenPreferredSubtitles,
        )
        stepper(
            label = "字幕字号",
            options = SUBTITLE_SIZE_OPTIONS,
            current = s.subtitleSize,
            description = "调整播放字幕大小。",
            onSelect = { store?.setSubtitleSize(it) },
        )
        stepper(
            label = "字幕位置",
            options = SUBTITLE_POS_OPTIONS,
            current = s.subtitlePosition,
            description = "调整字幕距屏幕底部高度。",
            onSelect = { store?.setSubtitlePosition(it) },
        )
        stepper(
            label = "字幕颜色",
            options = SUBTITLE_COLOR_OPTIONS,
            current = s.subtitleColor,
            description = "选择字幕前景色。",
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
    SettingsSectionCard("进度跳转与标记", accent, onInspect, railFocus) {
        stepper(
            label = "快进 / 快退步长",
            options = SEEK_STEP_OPTIONS,
            current = s.seekStepMs,
            valueLabel = { "${it / 1000L} 秒" },
            description = "单次快进或快退的跳转时长。",
            onSelect = { store?.setSeekStepMs(it) },
        )
        stepper(
            label = "跳转确认延迟",
            options = SEEK_DELAY_OPTIONS,
            current = s.seekDelaySec,
            valueLabel = ::formatSeekDelayLabel,
            description = "连按快进时的防抖等待时间。",
            onSelect = { store?.setSeekDelaySec(it) },
        )
        toggle(
            label = "进度条标记片头尾",
            subtitle = "进度条高亮 OP / ED 区间",
            checked = s.markIntroOnBar,
            description = "在进度条标注片头（绿）与片尾（琥珀）区间。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setMarkIntroOnBar(it) },
        )
        toggle(
            label = "返回键二次确认退出",
            subtitle = "2 秒内连按两次返回退出播放",
            checked = s.doubleBackToExitPlayer,
            description = "防止追剧时误按返回键退出播放。",
            onChange = { store?.setDoubleBackToExitPlayer(it) },
        )
    }

    SettingsSectionCard("片头片尾自动跳过", accent, onInspect, railFocus) {
        stepper(
            label = "跳过行为",
            options = INTRO_BEHAVIOR_OPTIONS,
            current = s.introSkipBehavior,
            description = "检测到片头片尾时的默认动作。",
            onSelect = { next ->
                store?.setIntroSkipBehavior(next)
                if (next == "关闭") store?.setSkipIntro(false)
                else if (next == "自动跳过") store?.setSkipIntro(true)
            },
        )
        toggle(
            label = "自动跳过片头",
            subtitle = "进入 OP 自动跳至正片",
            checked = s.skipIntro,
            description = "自动跳过已识别的片头片段。",
            onChange = { store?.setSkipIntro(it) },
        )
        toggle(
            label = "自动跳过片尾",
            subtitle = "进入 ED 准备切下一集",
            checked = s.skipOutro,
            description = "识别片尾后自动跳过或连播。",
            onChange = { store?.setSkipOutro(it) },
        )
        val enabledIntroCount = AppSettingsStore.parseTokens(s.introDataSource).size
        drill(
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
    SettingsSectionCard("弹幕控制与数据源", accent, onInspect, railFocus) {
        toggle(
            label = "启用弹幕",
            subtitle = "弹幕总开关",
            checked = s.danmakuEnabled,
            description = "关闭后不加载或渲染任何弹幕。",
            onChange = { store?.setDanmakuEnabled(it) },
        )
        toggle(
            label = "自动启用弹幕",
            subtitle = "匹配到弹幕时自动开启",
            checked = s.danmakuAutoEnable,
            description = "起播匹配成功自动显示弹幕。",
            onBadge = "自动",
            offBadge = "手动",
            onChange = { store?.setDanmakuAutoEnable(it) },
        )
        toggle(
            label = "记住弹幕选择",
            subtitle = "沿用上次手动开关状态",
            checked = s.danmakuRememberChoice,
            description = "下次播放沿用上次的弹幕开关。",
            onChange = { store?.setDanmakuRememberChoice(it) },
        )
        val dmCount = AppSettingsStore.parseDanmakuSources(s.danmakuSource).size
        drill(
            label = "弹幕源与自定义地址",
            summary = formatDanmakuSourceSummary(s.danmakuSource, s.danmakuCustomUrl),
            badgeText = "$dmCount/${AppSettingsStore.ALL_DANMAKU_SOURCES.size}",
            description = "多选弹弹play、自建服务或本地 XML 弹幕。",
            hint = "进入配置",
            modifier = Modifier.focusRequester(danmakuSourcesFocus),
            onClick = onOpenDanmakuSources,
        )
    }

    SettingsSectionCard("弹幕画面样式", accent, onInspect, railFocus) {
        val closestOpacity = DANMAKU_OPACITY_OPTIONS.minByOrNull { abs(it - s.danmakuOpacity) } ?: 1.0f
        stepper(
            label = "弹幕不透明度",
            options = DANMAKU_OPACITY_OPTIONS,
            current = closestOpacity,
            valueLabel = { "${(it * 100).toInt()}%" },
            description = "降低不透明度可减少画面遮挡。",
            onSelect = { store?.setDanmakuOpacity(it) },
        )
        stepper(
            label = "弹幕字号",
            options = DANMAKU_FONT_OPTIONS,
            current = s.danmakuFontSize,
            description = "调整弹幕文字大小。",
            onSelect = { store?.setDanmakuFontSize(it) },
        )
        stepper(
            label = "弹幕滚动速度",
            options = DANMAKU_SPEED_OPTIONS,
            current = s.danmakuSpeed,
            description = "调整弹幕横向滚动倍率。",
            onSelect = { store?.setDanmakuSpeed(it) },
        )
        stepper(
            label = "弹幕显示区域",
            options = DANMAKU_AREA_OPTIONS,
            current = s.danmakuArea,
            description = "限制弹幕显示范围，避免遮挡字幕。",
            onSelect = { store?.setDanmakuArea(it) },
        )
    }
}

@Composable
internal fun LibraryServicesContent(
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    railFocus: FocusRequester,
    searchSourceFocus: FocusRequester,
    homeChartLayoutsFocus: FocusRequester,
    tmdbStatus: String?,
    onTestTmdb: () -> Unit,
    onInspect: (SettingInspectorInfo) -> Unit,
    onOpenSearchSource: () -> Unit,
    onOpenHomeChartLayouts: () -> Unit,
) {
    SettingsSectionCard("媒体库与搜索", accent, onInspect, railFocus) {
        stepper(
            label = "默认排序方式",
            options = LIBRARY_SORT_OPTIONS,
            current = s.libraryDefaultSort,
            description = "媒体库列表默认排列顺序。",
            onSelect = { store?.setLibraryDefaultSort(it) },
        )
        toggle(
            label = "跨服务器搜索",
            subtitle = "同时搜索全部已添加账号",
            checked = s.crossServerSearch,
            description = "聚合所有已添加服务器的搜索结果。",
            onBadge = "多服聚合",
            offBadge = "仅当前服",
            onChange = { store?.setCrossServerSearch(it) },
        )
        toggle(
            label = "独立账户模式",
            subtitle = "仅显示当前账号的历史、收藏、媒体库与搜索",
            checked = s.isolatedAccountMode,
            description = "适合家庭成员共用设备，隔离不同账号的观看记录与搜索范围。",
            onBadge = "家庭独立",
            offBadge = "个人多服",
            onChange = { store?.setIsolatedAccountMode(it) },
        )
        drill(
            label = "搜索来源",
            summary = formatSearchSourceSummary(s.searchSource),
            badgeText = "多选",
            description = "选择检索本地媒体库与 TMDb。",
            modifier = Modifier.focusRequester(searchSourceFocus),
            onClick = onOpenSearchSource,
        )
        toggle(
            label = "首页影视榜单",
            subtitle = "开启后拉取 TMDB / 豆瓣榜单",
            checked = s.homeRankings,
            description = "默认关闭以减少外网请求，开启后在首页展示热门与高分榜单。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setHomeRankings(it) },
        )
        drill(
            label = "榜单卡片版式",
            summary = formatHomeChartLayoutsSummary(s.homeChartLayouts),
            badgeText = formatHomeChartLayoutsBadge(s.homeChartLayouts, s.homeRankings),
            description = "配置各榜单的横版 16:9 / 竖版 2:3 样式。",
            hint = "进入配置",
            modifier = Modifier.focusRequester(homeChartLayoutsFocus),
            onClick = onOpenHomeChartLayouts,
        )
        toggle(
            label = "媒体后台预取",
            subtitle = "闲时预拉取详情与海报",
            checked = s.mediaPrefetch,
            description = "提前预取影片资料，提升浏览流畅度。",
            onChange = { store?.setMediaPrefetch(it) },
        )
    }

    SettingsSectionCard(title = "TMDb 元数据服务", accent = accent) {
        var keyInput by remember(s.tmdbApiKey) { mutableStateOf(s.tmdbApiKey) }
        var savedHint by remember { mutableStateOf<String?>(null) }

        SettingsDeferredTextField(
            value = keyInput,
            onValueChange = {
                keyInput = it
                savedHint = null
            },
            label = "TMDb API Key / Bearer Token",
            placeholder = "留空使用内置 Key 或维基兜底",
            accent = accent,
            leftFocusTarget = railFocus,
            onDoneCommit = {
                store?.setTmdbApiKey(keyInput)
                savedHint = if (keyInput.trim().isBlank()) "已清空" else "已保存"
            },
            onFocusInspect = {
                onInspect(
                    SettingInspectorInfo(
                        section = "TMDb 元数据服务",
                        title = "TMDb API 密钥",
                        description = "填写个人 Key 或 Token 提升刮削稳定性。",
                        valueBadge = if (s.tmdbApiKey.isNotBlank()) "已配置" else "未配置",
                        hint = "确定输入",
                    ),
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingCompactActionButton(
                label = "保存 API Key",
                badge = savedHint ?: if (s.tmdbApiKey.isNotBlank()) "已存" else null,
                icon = Icons.Rounded.Save,
                accent = accent,
                primary = true,
                leftFocusTarget = railFocus,
                modifier = Modifier.weight(1f),
                inspector = SettingInspectorInfo(
                    section = "TMDb 元数据服务",
                    title = "保存 API Key",
                    description = "保存到本机设置。",
                    valueBadge = savedHint ?: if (s.tmdbApiKey.isNotBlank()) "已配置" else "未配置",
                ),
                onInspect = onInspect,
                onClick = {
                    store?.setTmdbApiKey(keyInput)
                    savedHint = if (keyInput.trim().isBlank()) "已清空" else "已保存"
                },
            )
            SettingCompactActionButton(
                label = "测试连接",
                icon = Icons.Rounded.WifiFind,
                accent = accent,
                primary = false,
                modifier = Modifier.weight(1f),
                inspector = SettingInspectorInfo(
                    section = "TMDb 元数据服务",
                    title = "测试连接",
                    description = "保存并检测 TMDb 连通性。",
                    valueBadge = tmdbStatus ?: "待测试",
                    hint = "发起测试",
                ),
                onInspect = onInspect,
                onClick = {
                    store?.setTmdbApiKey(keyInput)
                    onTestTmdb()
                },
            )
        }
        if (!tmdbStatus.isNullOrBlank()) {
            SettingsStatusBanner(text = tmdbStatus, accent = accent)
        }
        SettingInfoStrip(
            items = listOf(
                "API 地址" to "api.themoviedb.org/3",
                "图片节点" to "image.tmdb.org",
            ),
        )
    }
}

@Composable
internal fun DataAboutContent(
    mobileBackup: MobileBackupActions? = null,
    settings: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    railFocus: FocusRequester,
    backupStatus: String?,
    localBackupExists: Boolean,
    cacheStatus: String?,
    updateStatus: String?,
    licensesFocus: FocusRequester,
    onOpenLicenses: () -> Unit,
    onQrDownloadBackup: () -> Unit,
    onQrRestoreBackup: () -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onClearCache: () -> Unit,
    onCheckUpdate: () -> Unit,
    onInspect: (SettingInspectorInfo) -> Unit,
) {
    val showQrBackup = resolveShouldShowQrLogin(LocalArkUiProfile.current)
    SettingsSectionCard("备份与恢复", accent, onInspect, railFocus) {
        if (mobileBackup != null) {
            MobileBackupRows(mobileBackup, localBackupExists, accent)
            return@SettingsSectionCard
        }
        if (showQrBackup) {
            action(
                label = "扫码导出备份",
                subtitle = "局域网扫码保存到手机",
                icon = Icons.Rounded.QrCode2,
                description = "同一局域网下扫码导出账号与设置。",
                hint = "展开二维码",
                onClick = onQrDownloadBackup,
            )
            action(
                label = "扫码恢复备份",
                subtitle = "扫码上传，电视确认后恢复",
                icon = Icons.Rounded.UploadFile,
                description = "校验后需在电视端确认覆盖。",
                hint = "展开二维码",
                onClick = onQrRestoreBackup,
            )
        }
        action(
            label = "导出到本机",
            subtitle = "写入 cineark-backup.json",
            icon = Icons.Rounded.Save,
            description = "保存账号与设置到本机目录。",
            hint = "立即导出",
            onClick = onExportBackup,
        )
        action(
            label = "从本机恢复",
            subtitle = "读取 cineark-backup.json",
            icon = Icons.Rounded.FolderOpen,
            statusTag = if (localBackupExists) "已有备份" else "无文件",
            statusHighlight = localBackupExists,
            description = "含登录凭证，请妥善保管。",
            valueBadge = if (localBackupExists) "已有本机文件" else "无本机文件",
            hint = "立即恢复",
            onClick = onRestoreBackup,
        )
        if (!backupStatus.isNullOrBlank()) {
            SettingsStatusBanner(text = backupStatus, accent = accent)
        }
    }

    SettingsSectionCard("媒体缓存", accent, onInspect, railFocus) {
        action(
            label = "清除本地缓存",
            subtitle = "清理元数据、弹幕、海报与缩略图缓存",
            icon = Icons.Rounded.CleaningServices,
            statusTag = cacheStatus ?: "清理",
            description = "仅清缓存，不影响账号、设置与观影记录。",
            valueBadge = cacheStatus ?: "待清理",
            hint = "立即清理",
            onClick = onClearCache,
        )
    }

    SettingsSectionCard("应用更新与关于", accent, onInspect, railFocus) {
        toggle(
            label = "启动自动检查更新",
            subtitle = "启动时静默检查 GitHub Releases",
            checked = settings.autoCheckUpdate,
            description = "冷启动后静默检查新版本。",
            onBadge = "已开启",
            offBadge = "已关闭",
            onChange = { store?.setAutoCheckUpdate(it) },
        )
        action(
            label = "检查应用更新",
            subtitle = updateStatus ?: "检查 GitHub Releases 新版本",
            icon = Icons.Rounded.SystemUpdate,
            statusTag = if (updateStatus.isNullOrBlank()) "检查" else null,
            description = "自动匹配设备 ABI 并校验 SHA-256 后安装。",
            valueBadge = updateStatus ?: "点击检查",
            hint = "立即检查",
            onClick = onCheckUpdate,
        )
        action(
            label = "开源许可与声明",
            subtitle = "GPL-3.0 与第三方组件致谢",
            icon = Icons.Rounded.Description,
            statusTag = "GPL-3.0",
            description = "查看 GPL-3.0 协议与第三方开源组件声明。",
            valueBadge = "GPL-3.0",
            hint = "查看声明",
            modifier = Modifier.focusRequester(licensesFocus),
            onClick = onOpenLicenses,
        )
        val crashContext = LocalContext.current
        val latestCrashFile = remember(crashContext) {
            app.cineark.tv.core.crash.CrashHandler.latestCrashFile(crashContext)
        }
        action(
            label = "最近崩溃日志",
            subtitle = if (latestCrashFile != null) "有异常退出记录，点击查看" else "暂无崩溃记录",
            icon = Icons.Rounded.Description,
            statusTag = if (latestCrashFile != null) "可查看" else "正常",
            statusHighlight = latestCrashFile != null,
            description = "异常退出时保存在 crashes/latest.json，可一键复制。",
            valueBadge = if (latestCrashFile != null) "已记录" else "无记录",
            hint = if (latestCrashFile != null) "查看日志" else "运行正常",
            onClick = {
                if (latestCrashFile != null) {
                    runCatching {
                        crashContext.startActivity(
                            android.content.Intent(
                                crashContext,
                                app.cineark.tv.core.crash.CrashReportActivity::class.java,
                            ).putExtra(
                                app.cineark.tv.core.crash.CrashHandler.EXTRA_CRASH_FILE,
                                latestCrashFile.absolutePath,
                            ),
                        )
                    }
                }
            },
        )
        SettingInfoStrip(
            items = listOf(
                "当前版本" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                "项目标识" to BuildConfig.APPLICATION_ID,
                "开源协议" to "GPL-3.0",
            ),
        )
    }
}
