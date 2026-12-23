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
            description = "控制 CineArk 启动并加载账号后的默认首屏入口。",
            onSelect = { store?.setStartupPage(it) },
        )
        toggle(
            label = "隐藏首页推荐",
            subtitle = "关闭顶部每日推荐与猜你喜欢栏",
            checked = s.hideHomeRecommendations,
            description = "开启后首页直接聚焦媒体库与继续观看，界面更克制紧凑。",
            onBadge = "已隐藏",
            offBadge = "显示",
            onChange = { store?.setHideHomeRecommendations(it) },
        )
        drill(
            label = "首页推荐过滤",
            summary = formatHomeRecSummary(s.homeRecFilter),
            badgeText = "筛选",
            description = "按内容类型（电影/剧集）、指定媒体库或分级标签屏蔽不希望出现的推荐条目。",
            hint = "确定进入多选筛选",
            modifier = Modifier.focusRequester(recFilterFocus),
            onClick = onOpenRecFilter,
        )
    }

    SettingsSectionCard("海报与焦点质感", accent, onInspect, railFocus) {
        toggle(
            label = "横版海报",
            subtitle = "在支持的媒体行切换为 16:9 横图卡片",
            checked = s.landscapePoster,
            description = "在宽屏电视上展示更多剧照构图；关闭则采用经典 2:3 竖版海报。",
            onBadge = "16:9 横版",
            offBadge = "2:3 竖版",
            onChange = { store?.setLandscapePoster(it) },
        )
        toggle(
            label = "观看状态角标",
            subtitle = "在右上角显示已看/未看集数角标",
            checked = s.showCardWatchIndicators,
            description = "快速识别尚未看完的剧集集数与已完成标记。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setShowCardWatchIndicators(it) },
        )
        toggle(
            label = "卡片评分角标",
            subtitle = "在右下角显示媒体库/榜单自带评分",
            checked = s.showCardRatings,
            description = "浏览海报墙时在右下角显示评分：媒体库卡片取服务器自带社区评分，公共榜单与搜索结果取原站评分，不受下方「评分来源」多选影响。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setShowCardRatings(it) },
        )
        val enabledRatingCount = AppSettingsStore.parseRatingSources(s.ratingSources).size
        drill(
            label = "评分来源",
            summary = formatRatingSourcesSummary(s.ratingSources),
            badgeText = "$enabledRatingCount/${AppSettingsStore.ALL_RATING_SOURCES.size}",
            description = "默认启用 TMDB、Bangumi 与媒体库评分；豆瓣、IMDb、烂番茄为可选第三方源（未勾选不发起网络请求）。不影响卡片角标。",
            modifier = Modifier.focusRequester(ratingSourcesFocus),
            onClick = onOpenRatingSources,
        )
        toggle(
            label = "卡片环境光晕",
            subtitle = "聚焦卡片时按封面主色柔和晕染",
            checked = s.cardGlowEnabled,
            description = "自动提取海报主色并在聚焦卡片四周投射影院氛围光。",
            onChange = { store?.setCardGlowEnabled(it) },
        )
        toggle(
            label = "聚焦边框呼吸",
            subtitle = "选中白框呈柔和明暗呼吸效果",
            checked = s.cardBorderBreathingEnabled,
            description = "开启时聚焦白框微微呼吸；关闭则保持恒定高对比度描边。",
            offBadge = "恒亮",
            onChange = { store?.setCardBorderBreathingEnabled(it) },
        )
        toggle(
            label = "焦点自由移动",
            subtitle = "列表滚动时不强制将焦点锁在左侧",
            checked = s.expUnpinLeftFocus,
            description = "横向浏览首页或搜索结果时允许焦点停留在自然位置，不再强制左对齐。",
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
            description = "优先请求的 TMDb 影片标题、简介和海报语言。",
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
            description = "仅在片源存在多版本时，按分辨率 / DV·HDR·SDR / 音频 / 声道 / 码率优先规则自动选流。",
            hint = "确定配置预设与多维规则",
            modifier = Modifier.focusRequester(videoVersionFocus),
            onClick = onOpenVideoVersionPolicy,
        )
        toggle(
            label = "优先 FFmpeg 音频解码",
            subtitle = "改善 DTS / TrueHD / FLAC 等音轨兼容性",
            checked = s.ffmpegAudioDecode,
            description = "启用内置 FFmpeg 音频解码器处理电视系统硬解不支持的音频格式。",
            onBadge = "FFmpeg 优先",
            offBadge = "系统默认",
            onChange = { store?.setFfmpegAudioDecode(it) },
        )
    }

    SettingsSectionCard("播放缓冲与预读", accent, onInspect, railFocus) {
        stepper(
            label = "缓冲策略",
            options = BUFFER_MODE_OPTIONS,
            current = s.playbackBufferMode,
            description = "自动按码率与设备内存动态分配；选择「自定义」或手动调节下方参数即可精确控制缓冲时长与内存。",
            onSelect = { store?.applyPlaybackBufferPreset(it) },
        )
        stepper(
            label = "缓冲时长",
            options = BUFFER_DURATION_OPTIONS,
            current = s.customBufferDurationSec,
            valueLabel = { "${it} 秒" },
            description = "调整后自动切换为「自定义」，决定播放器前向最大缓冲目标与卡顿后恢复缓冲阈值（仅内存，绝不落盘）。",
            onSelect = { store?.setCustomBufferDurationSec(it) },
        )
        stepper(
            label = "可用缓冲内存",
            options = BUFFER_MEMORY_OPTIONS,
            current = s.customBufferMemoryMb,
            valueLabel = { "${it} MB" },
            description = "调整后自动切换为「自定义」，在 ExoPlayer 堆内存与堆外预读环形缓冲之间安全拆分，并按电视物理内存封顶防 OOM。",
            onSelect = { store?.setCustomBufferMemoryMb(it) },
        )
        toggle(
            label = "单连接堆外预读",
            subtitle = "单 TCP 连接纯内存预读，绝不落盘，兼容禁下载 Emby 服",
            checked = s.readAheadEnabled,
            description = "开启后使用唯一 HTTP 连接向堆外 DirectByteBuffer 顺序预读，填满即停不触发并发下载；若低内存设备偶发回收可关闭。",
            onBadge = "已开启",
            offBadge = "已关闭",
            onChange = { store?.setReadAheadEnabled(it) },
        )
    }

    SettingsSectionCard("字幕偏好与样式", accent, onInspect, railFocus) {
        toggle(
            label = "默认开启字幕",
            subtitle = "起播时自动挂载匹配的字幕轨道",
            checked = s.subtitleEnabled,
            description = "控制影片开始播放时是否默认显示字幕；右侧画框实时预览。",
            onChange = { store?.setSubtitleEnabled(it) },
        )
        drill(
            label = "首选字幕版本",
            summary = formatSubtitlePrefSummary(s.preferredSubtitleVersion),
            badgeText = "多选",
            description = "设置起播时自动匹配的字幕语言优先级（简中/双语/繁中/英文）。",
            modifier = Modifier.focusRequester(preferredSubtitlesFocus),
            onClick = onOpenPreferredSubtitles,
        )
        stepper(
            label = "字幕字号",
            options = SUBTITLE_SIZE_OPTIONS,
            current = s.subtitleSize,
            description = "按观影距离调整播放器字幕大小，右侧画框同步变化。",
            onSelect = { store?.setSubtitleSize(it) },
        )
        stepper(
            label = "字幕位置",
            options = SUBTITLE_POS_OPTIONS,
            current = s.subtitlePosition,
            description = "调节字幕相对屏幕底部的抬升高度。",
            onSelect = { store?.setSubtitlePosition(it) },
        )
        stepper(
            label = "字幕颜色",
            options = SUBTITLE_COLOR_OPTIONS,
            current = s.subtitleColor,
            description = "选择暗场或高亮画面下更舒适的字幕前景色。",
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
            description = "播放时按遥控器左右键单次跳转的时长。",
            onSelect = { store?.setSeekStepMs(it) },
        )
        stepper(
            label = "跳转确认延迟",
            options = SEEK_DELAY_OPTIONS,
            current = s.seekDelaySec,
            valueLabel = ::formatSeekDelayLabel,
            description = "连续点按快进/快退时的缓冲等待时间，避免频繁触发重新缓冲。",
            onSelect = { store?.setSeekDelaySec(it) },
        )
        toggle(
            label = "进度条标记片头尾",
            subtitle = "在播放器进度条上高亮 OP 与 ED 区间",
            checked = s.markIntroOnBar,
            description = "拖动进度条时显示绿色 OP 与琥珀色 ED 区间提示，见右侧预览。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setMarkIntroOnBar(it) },
        )
        toggle(
            label = "返回键二次确认退出",
            subtitle = "播放时需 2 秒内连按两次返回键才退出播放器",
            checked = s.doubleBackToExitPlayer,
            description = "开启后在纯净播放画面按返回键会先弹出确认提示，防止追剧时误触退出。",
            onChange = { store?.setDoubleBackToExitPlayer(it) },
        )
    }

    SettingsSectionCard("片头片尾自动跳过", accent, onInspect, railFocus) {
        stepper(
            label = "跳过行为",
            options = INTRO_BEHAVIOR_OPTIONS,
            current = s.introSkipBehavior,
            description = "检测到片头或片尾区间时的默认响应策略，并与片头开关自动同步。",
            onSelect = { next ->
                store?.setIntroSkipBehavior(next)
                if (next == "关闭") store?.setSkipIntro(false)
                else if (next == "自动跳过") store?.setSkipIntro(true)
            },
        )
        toggle(
            label = "自动跳过片头",
            subtitle = "进入 OP 时间段后自动跳转至正片",
            checked = s.skipIntro,
            description = "追剧时自动略过已识别的片头片段。",
            onChange = { store?.setSkipIntro(it) },
        )
        toggle(
            label = "自动跳过片尾",
            subtitle = "进入 ED 时间段后准备切换下一集",
            checked = s.skipOutro,
            description = "识别片尾演职员区间后自动跳过或进入连播。",
            onChange = { store?.setSkipOutro(it) },
        )
        val enabledIntroCount = AppSettingsStore.parseTokens(s.introDataSource).size
        drill(
            label = "片头片尾数据来源",
            summary = formatIntroSourceSummary(s.introDataSource),
            badgeText = "$enabledIntroCount/${AppSettingsStore.ALL_INTRO_SOURCES.size}",
            description = "默认启用本地手动、服务器标记、内嵌章节、TheIntroDB 与 AniSkip；TheOtherDB 与 Seekr 为可选补充源，按需勾选开启。",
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
            subtitle = "弹幕功能总开关，右侧画布实时联动",
            checked = s.danmakuEnabled,
            description = "关闭后播放器不会加载或渲染任何弹幕层。",
            onChange = { store?.setDanmakuEnabled(it) },
        )
        toggle(
            label = "自动启用弹幕",
            subtitle = "影片起播且匹配到弹幕时自动打开",
            checked = s.danmakuAutoEnable,
            description = "匹配成功时无需手动开启，适合追番和重温经典。",
            onBadge = "自动",
            offBadge = "手动",
            onChange = { store?.setDanmakuAutoEnable(it) },
        )
        toggle(
            label = "记住弹幕选择",
            subtitle = "沿用上次手动开关弹幕的偏好",
            checked = s.danmakuRememberChoice,
            description = "在播放页手动开启或关闭弹幕后，下次播放沿用相同状态。",
            onChange = { store?.setDanmakuRememberChoice(it) },
        )
        val dmCount = AppSettingsStore.parseDanmakuSources(s.danmakuSource).size
        drill(
            label = "弹幕源与自定义地址",
            summary = formatDanmakuSourceSummary(s.danmakuSource, s.danmakuCustomUrl),
            badgeText = "$dmCount/${AppSettingsStore.ALL_DANMAKU_SOURCES.size}",
            description = "多选弹弹play 开放 API、自建弹弹兼容服务或本地同目录 / 服务端外挂 XML 弹幕。",
            hint = "确定进入配置",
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
            description = "降低不透明度可减少对电影画面的遮挡，右侧画布实时展示效果。",
            onSelect = { store?.setDanmakuOpacity(it) },
        )
        stepper(
            label = "弹幕字号",
            options = DANMAKU_FONT_OPTIONS,
            current = s.danmakuFontSize,
            description = "调整电视大屏上的弹幕阅读舒适度。",
            onSelect = { store?.setDanmakuFontSize(it) },
        )
        stepper(
            label = "弹幕滚动速度",
            options = DANMAKU_SPEED_OPTIONS,
            current = s.danmakuSpeed,
            description = "调节横向滚动弹幕穿过屏幕的速度倍率。",
            onSelect = { store?.setDanmakuSpeed(it) },
        )
        stepper(
            label = "弹幕显示区域",
            options = DANMAKU_AREA_OPTIONS,
            current = s.danmakuArea,
            description = "限制弹幕仅在画面上方指定区域滚动，避免挡住底部字幕。",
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
            description = "进入媒体库分类页时默认采用的影片排列顺序。",
            onSelect = { store?.setLibraryDefaultSort(it) },
        )
        toggle(
            label = "跨服务器搜索",
            subtitle = "同时检索所有已添加的 Emby / Jellyfin 账号",
            checked = s.crossServerSearch,
            description = "开启后输入关键词会聚合多个媒体服务器的匹配结果。",
            onBadge = "多服聚合",
            offBadge = "仅当前服",
            onChange = { store?.setCrossServerSearch(it) },
        )
        drill(
            label = "搜索来源",
            summary = formatSearchSourceSummary(s.searchSource),
            badgeText = "多选",
            description = "勾选是否同时在本地媒体库与 TMDb 外部资料中检索。",
            modifier = Modifier.focusRequester(searchSourceFocus),
            onClick = onOpenSearchSource,
        )
        toggle(
            label = "首页影视榜单",
            subtitle = "默认关闭；开启后请求 TMDB / 豆瓣公开榜单接口",
            checked = s.homeRankings,
            description = "默认关闭以减少不必要的外部网络请求；手动开启后将在首页呈现来自 TMDB / 豆瓣公开接口的热门电影、剧集与高分榜单发现区。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setHomeRankings(it) },
        )
        drill(
            label = "榜单卡片版式",
            summary = formatHomeChartLayoutsSummary(s.homeChartLayouts),
            badgeText = formatHomeChartLayoutsBadge(s.homeChartLayouts, s.homeRankings),
            description = "为首页 6 个公共影视榜单配置横版 16:9 / 竖版 2:3 卡片样式，支持快捷预设与单榜微调；开启「首页影视榜单」后即时生效。",
            hint = "确定进入版式设置",
            modifier = Modifier.focusRequester(homeChartLayoutsFocus),
            onClick = onOpenHomeChartLayouts,
        )
        toggle(
            label = "媒体后台预取",
            subtitle = "提前预拉取详情与海报加速打开速度",
            checked = s.mediaPrefetch,
            description = "在闲置时预取常用影片信息，提升遥控器浏览流畅度。",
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
            placeholder = "留空则使用内置 Key 或维基兜底",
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
                        description = "填写个人 TMDb API Key 或 Bearer Token 可获得更稳定的刮削与高清图。",
                        valueBadge = if (s.tmdbApiKey.isNotBlank()) "已配置" else "未配置",
                        hint = "确定呼出输入法 · ← 返回分类",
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
                    description = "将当前输入的 Key 持久化到本机设置存储。",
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
                    description = "自动保存当前输入并立即探测 TMDb 接口连通性。",
                    valueBadge = tmdbStatus ?: "待测试",
                    hint = "确定发起测试 · ← 返回保存",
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
                label = "手机扫码下载备份",
                subtitle = "生成局域网二维码，手机扫码保存 JSON",
                icon = Icons.Rounded.QrCode2,
                description = "在同一局域网下用手机扫码下载包含服务器账号与应用设置的备份文件。",
                hint = "确定展示二维码",
                onClick = onQrDownloadBackup,
            )
            action(
                label = "手机扫码上传恢复",
                subtitle = "手机上传备份并在电视端二次确认",
                icon = Icons.Rounded.UploadFile,
                description = "校验备份文件后须经电视端确认才会覆盖现有账号与设置。",
                hint = "确定展示二维码",
                onClick = onQrRestoreBackup,
            )
        }
        action(
            label = "导出到本机文件",
            subtitle = "写入 cineark-backup.json",
            icon = Icons.Rounded.Save,
            description = "直接将账号与设置导出到应用本机存储目录（不含播放进度）。",
            hint = "确定立即导出",
            onClick = onExportBackup,
        )
        action(
            label = "从本机文件恢复",
            subtitle = "读取 cineark-backup.json 恢复数据",
            icon = Icons.Rounded.FolderOpen,
            statusTag = if (localBackupExists) "已有备份" else "无文件",
            statusHighlight = localBackupExists,
            description = "备份包含服务器 Token，请妥善保管；恢复不会影响播放缓存。",
            valueBadge = if (localBackupExists) "已找到本机文件" else "未检测到文件",
            hint = "确定发起恢复",
            onClick = onRestoreBackup,
        )
        if (!backupStatus.isNullOrBlank()) {
            SettingsStatusBanner(text = backupStatus, accent = accent)
        }
    }

    SettingsSectionCard("媒体缓存", accent, onInspect, railFocus) {
        action(
            label = "清除本地缓存",
            subtitle = "清理元数据、弹幕、海报图片与缩略图缓存，不影响账号、设置与观影记录",
            icon = Icons.Rounded.CleaningServices,
            statusTag = cacheStatus ?: "清理",
            description = "清空已缓存的外部元数据、在线弹幕、海报图片、首页快照与 BIF 缩略图，下次浏览时按需重建。",
            valueBadge = cacheStatus ?: "待清理",
            hint = "确定立即清理",
            onClick = onClearCache,
        )
    }

    SettingsSectionCard("应用更新与关于", accent, onInspect, railFocus) {
        toggle(
            label = "启动自动检查更新",
            subtitle = "冷启动后静默检查 GitHub Releases 最新正式版",
            checked = settings.autoCheckUpdate,
            description = "开启后启动时在后台静默检查 CineArkApp/CineArk GitHub Releases 是否有新版本。",
            onBadge = "已开启",
            offBadge = "已关闭",
            onChange = { store?.setAutoCheckUpdate(it) },
        )
        action(
            label = "检查应用更新",
            subtitle = updateStatus ?: "通过 GitHub Releases 检查 CineArkApp/CineArk 最新版本",
            icon = Icons.Rounded.SystemUpdate,
            statusTag = if (updateStatus.isNullOrBlank()) "检查" else null,
            description = "连接 GitHub Releases (CineArkApp/CineArk) 自动匹配当前设备 ABI 并校验 SHA-256 后下载安装。",
            valueBadge = updateStatus ?: "点击检查",
            hint = "确定立即检查",
            onClick = onCheckUpdate,
        )
        action(
            label = "开源许可与声明",
            subtitle = "GNU GPL v3.0 与第三方开源组件致谢",
            icon = Icons.Rounded.Description,
            statusTag = "GPL-3.0",
            description = "查看 CineArk 所采用的 GNU GPL v3.0 开源协议，以及 Media3、FFmpeg、libass、Compose 等第三方开源组件声明。",
            valueBadge = "GPL-3.0",
            hint = "确定查看完整声明",
            modifier = Modifier.focusRequester(licensesFocus),
            onClick = onOpenLicenses,
        )
        val crashContext = LocalContext.current
        val latestCrashFile = remember(crashContext) {
            app.cineark.tv.core.crash.CrashHandler.latestCrashFile(crashContext)
        }
        action(
            label = "最近崩溃日志",
            subtitle = if (latestCrashFile != null) "检测到上次异常退出记录，点击查看并复制完整堆栈" else "暂无本地崩溃记录",
            icon = Icons.Rounded.Description,
            statusTag = if (latestCrashFile != null) "可查看" else "正常",
            statusHighlight = latestCrashFile != null,
            description = "发生异常退出时自动保存在本机 crashes/latest.json，打开后可一键复制堆栈用于排查。",
            valueBadge = if (latestCrashFile != null) "已记录" else "无记录",
            hint = if (latestCrashFile != null) "点击查看日志" else "当前运行正常",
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
