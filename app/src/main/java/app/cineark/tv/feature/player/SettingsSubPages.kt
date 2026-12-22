package app.cineark.tv.feature.player

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.data.home.ChartCardOrientation
import app.cineark.tv.core.data.home.ChartSource
import app.cineark.tv.core.data.home.HomeChart
import app.cineark.tv.core.data.home.HomeChartLayoutPolicy
import app.cineark.tv.core.data.home.HomeChartLayoutPreset
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.feature.server.MediaLibraryView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// —— 升级版多选下钻子页（Material 矢量勾选 + 返回焦点还原）——

@Composable
internal fun SettingsMultiSelectSubPage(
    subPage: SettingsSubPage,
    category: SettingsCategory,
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    libraryViews: List<MediaLibraryView>,
    onInspect: (SettingInspectorInfo) -> Unit,
    onBackToParent: () -> Unit,
) {
    val accent = category.accent
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(subPage) { runCatching { firstFocus.requestFocus() } }

    when (subPage) {
        SettingsSubPage.RATING_SOURCES -> {
            SettingsSectionCard(
                title = "评分来源（默认启用 TMDB / Bangumi / 媒体库，其余按需开启）",
                accent = accent,
                onInspect = onInspect,
                inspectorSection = subPage.title,
            ) {
                val all = remember(s.tmdbApiKey) {
                    listOf(
                        "豆瓣" to "可选第三方源 · 公开免登录，覆盖华语剧集/电影/动画（默认关闭）",
                        "IMDb" to "可选第三方源 · 公开免登录，覆盖全球影视与剧集（默认关闭）",
                        "TMDB" to if (s.tmdbApiKey.isNotBlank()) "默认启用 · 已配置 API Key，可拉取 TMDb 评分" else "默认启用 · 需在「媒体库与服务」配置 TMDB Key",
                        "烂番茄" to "可选第三方源 · 公开免登录，影评新鲜度百分比（默认关闭）",
                        "Bangumi" to "默认启用 · 公开免登录，仅对动画/番剧匹配",
                        "媒体库" to "默认启用 · Emby / Jellyfin 服务端自带社区评分与影评率",
                    )
                }
                val selected = AppSettingsStore.parseRatingSources(s.ratingSources)
                tokenMultiSelect(
                    items = all,
                    rawValue = s.ratingSources,
                    orderedPool = AppSettingsStore.ALL_RATING_SOURCES,
                    selectedCheck = { it in selected },
                    offBadge = "已隐藏",
                    hint = "确定勾选 · 返回立即生效",
                    firstItemFocusRequester = firstFocus,
                    onCommit = { store?.setRatingSources(it) },
                )
            }
        }
        SettingsSubPage.VIDEO_VERSION_POLICY -> {
            val isTvProfile = LocalArkUiProfile.current.isTv
            SettingsSectionCard("快捷预设（仅作用于多版本片源）", accent, onInspect, inspectorSection = subPage.title) {
                VIDEO_VERSION_PRESETS.forEachIndexed { idx, (name, desc) ->
                    val displayName = if (!isTvProfile && name == "电视兼容优先") "兼容优先" else name
                    check(
                        label = displayName,
                        subtitle = desc,
                        checked = s.defaultVideoVersion == name,
                        onBadge = "当前预设",
                        offBadge = "点击套用",
                        hint = "确定套用预设 · 下方亦可精细微调",
                        modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        onToggle = { store?.applyVideoVersionPreset(name) },
                    )
                }
            }
            SettingsSectionCard("多维度规则（任一调整自动切换为自定义）", accent, onInspect, inspectorSection = subPage.title) {
                stepper("分辨率偏好", VideoVersionRule.RES_OPTIONS, s.videoPrefResolution, "多版本片源时优先选择的清晰度上限或目标。") {
                    store?.setVideoPrefResolution(it)
                }
                stepper(
                    label = "动态范围（DV / HDR / SDR）",
                    options = VideoVersionRule.RANGE_OPTIONS,
                    current = s.videoPrefDynamicRange,
                    inspectorTitle = "动态范围",
                    description = "选「避开 DV」可防止不支持杜比视界的电视偏色。",
                ) { store?.setVideoPrefDynamicRange(it) }
                stepper("音频编码偏好", VideoVersionRule.AUDIO_CODEC_OPTIONS, s.videoPrefAudioCodec, "优先无损源码（TrueHD / DTS-HD）、杜比、DTS 或兼容音轨。") {
                    store?.setVideoPrefAudioCodec(it)
                }
                stepper("声道偏好", VideoVersionRule.AUDIO_CHANNEL_OPTIONS, s.videoPrefAudioChannels, "7.1/多声道优先（含 7.2/Atmos）、5.1 或 2.0 立体声。") {
                    store?.setVideoPrefAudioChannels(it)
                }
                stepper("码率策略", VideoVersionRule.BITRATE_OPTIONS, s.videoPrefBitrate, "上限档位会优先选择不超限的最高码率；全超限时选最低者。") {
                    store?.setVideoPrefBitrate(it)
                }
                stepper("冲突时优先维度", VideoVersionRule.PRIORITY_OPTIONS, s.videoPrefPriority, "当两个版本各有优劣时，决定哪个维度权重最高。") {
                    store?.setVideoPrefPriority(it)
                }
            }
        }
        SettingsSubPage.INTRO_SOURCES -> {
            SettingsSectionCard("片头片尾时间轴源（默认启用前 5 项，其余按需开启）", accent, onInspect, inspectorSection = subPage.title) {
                val selected = AppSettingsStore.parseTokens(s.introDataSource)
                tokenMultiSelect(
                    items = INTRO_SOURCE_OPTIONS,
                    rawValue = s.introDataSource,
                    selectedCheck = { name -> selected.any { it.equals(name, ignoreCase = true) } },
                    firstItemFocusRequester = firstFocus,
                    onCommit = { store?.setIntroDataSource(it) },
                )
            }
        }
        SettingsSubPage.DANMAKU_SOURCES -> {
            SettingsSectionCard("弹幕源（至少保留一项）", accent, onInspect, inspectorSection = subPage.title) {
                val selected = AppSettingsStore.parseTokens(s.danmakuSource)
                tokenMultiSelect(
                    items = DANMAKU_SOURCE_OPTIONS,
                    rawValue = s.danmakuSource,
                    requireAtLeastOne = true,
                    selectedCheck = { name -> selected.any { it.equals(name, ignoreCase = true) } },
                    firstItemFocusRequester = firstFocus,
                    onCommit = { store?.setDanmakuSource(it) },
                )
            }
            SettingsSectionCard("自定义弹幕服务地址", accent, onInspect, inspectorSection = subPage.title) {
                var customUrlInput by remember(s.danmakuCustomUrl) { mutableStateOf(s.danmakuCustomUrl) }
                var savedMsg by remember { mutableStateOf<String?>(null) }
                SettingsDeferredTextField(
                    value = customUrlInput,
                    onValueChange = {
                        customUrlInput = it
                        savedMsg = null
                    },
                    label = "自定义弹幕源地址（开启「自定义」时生效）",
                    placeholder = "https://your-danmaku-api.com",
                    accent = accent,
                    onDoneCommit = {
                        store?.setDanmakuCustomUrl(customUrlInput)
                        savedMsg = if (customUrlInput.trim().isBlank()) "已清空" else "已保存"
                    },
                    onFocusInspect = {
                        onInspect(
                            SettingInspectorInfo(
                                section = subPage.title,
                                title = "自定义弹幕源地址",
                                description = "填写自建弹幕服务根地址，勾选上方「自定义」弹幕源后生效。",
                                valueBadge = if (s.danmakuCustomUrl.isNotBlank()) "已填写" else "未填写",
                                hint = "确定呼出输入法 · 返回回到上级",
                            ),
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
                action(
                    label = "保存自定义弹幕地址",
                    subtitle = savedMsg ?: if (s.danmakuCustomUrl.isNotBlank()) s.danmakuCustomUrl else "未填写",
                    icon = Icons.Rounded.Save,
                    statusTag = savedMsg ?: if (s.danmakuCustomUrl.isNotBlank()) "已存" else null,
                    statusHighlight = savedMsg == "已保存",
                    description = "仅在上方勾选「自定义」弹幕源时参与并发拉取。",
                    valueBadge = if (s.danmakuCustomUrl.isNotBlank()) "已填写" else "未填写",
                    hint = "确定保存 · 返回回到上级",
                    onClick = {
                        store?.setDanmakuCustomUrl(customUrlInput)
                        savedMsg = if (customUrlInput.trim().isBlank()) "已清空" else "已保存"
                    },
                )
            }
        }
        SettingsSubPage.HOME_CHART_LAYOUTS -> {
            SettingsSectionCard("快捷预设", accent, onInspect, inspectorSection = subPage.title) {
                val activePreset = HomeChartLayoutPolicy.detectPreset(s.homeChartLayouts)
                HomeChartLayoutPreset.entries.forEachIndexed { idx, preset ->
                    check(
                        label = preset.label,
                        subtitle = preset.description,
                        checked = activePreset == preset,
                        onBadge = "当前预设",
                        offBadge = "点击套用",
                        hint = "确定套用预设 · 下方亦可逐个微调",
                        modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        onToggle = { store?.applyHomeChartLayoutPreset(preset) },
                    )
                }
            }
            SettingsSectionCard(
                if (LocalArkUiProfile.current.isTv) "逐个榜单自定义（←→ 调档 · 确定循环）" else "逐个榜单自定义",
                accent,
                onInspect,
                inspectorSection = subPage.title,
            ) {
                val orientations = HomeChartLayoutPolicy.parse(s.homeChartLayouts)
                HomeChart.entries.forEach { chart ->
                    val current = orientations[chart] ?: ChartCardOrientation.AUTO
                    val sourceNote = if (chart.source == ChartSource.TMDB) {
                        "TMDB 优先（无 Key 时回退豆瓣）"
                    } else {
                        "豆瓣公开榜（横版缺剧照时自动模糊铺底）"
                    }
                    stepper(
                        label = chart.title,
                        subtitle = sourceNote,
                        options = ChartCardOrientation.entries,
                        current = current,
                        valueLabel = { it.label },
                        description = "自动：跟随数据源（TMDB 横版 / 豆瓣竖版）；横版 16:9：缺剧照时模糊海报铺底；竖版 2:3：经典海报。",
                        hint = "←→ 调档 · 确定循环 · 返回保存",
                        onSelect = { store?.setHomeChartOrientation(chart, it) },
                    )
                }
            }
        }
        SettingsSubPage.SEARCH_SOURCE -> {
            SettingsSectionCard("搜索范围（至少保留一项）", accent, onInspect, inspectorSection = subPage.title) {
                val (useLib, useTmdb) = AppSettingsStore.parseSearchTargets(s.searchSource)
                val normalizedRaw = buildList {
                    if (useLib) add("媒体库")
                    if (useTmdb) add("TMDB")
                }.joinToString(",")
                tokenMultiSelect(
                    items = listOf(
                        "媒体库" to "搜索当前或跨服务器内的可播放影片",
                        "TMDB" to "搜索 TMDb / 维基百科外部影视资料",
                    ),
                    rawValue = normalizedRaw,
                    orderedPool = SEARCH_SOURCE_POOL,
                    requireAtLeastOne = true,
                    selectedCheck = { if (it == "媒体库") useLib else useTmdb },
                    firstItemFocusRequester = firstFocus,
                    onCommit = { store?.setSearchSource(it) },
                )
            }
        }
        SettingsSubPage.PREFERRED_SUBTITLES -> {
            SettingsSectionCard("字幕语言优先级", accent, onInspect, inspectorSection = subPage.title) {
                val curTokens = AppSettingsStore.parseTokens(s.preferredSubtitleVersion)
                val isAuto = curTokens.isEmpty() || (curTokens.size == 1 && curTokens[0] == "自动")
                val isOff = curTokens.size == 1 && curTokens[0] == "关闭"
                check(
                    label = "自动",
                    subtitle = "默认优先简体中文与外挂字幕（与手动语言互斥）",
                    checked = isAuto,
                    description = "按默认策略自动选择最合适的简体中文或外挂字幕轨。",
                    hint = "确定切换 · 返回保存",
                    modifier = Modifier.focusRequester(firstFocus),
                    onToggle = { store?.setPreferredSubtitleVersion("自动") },
                )
                tokenMultiSelect(
                    items = SUBTITLE_LANG_OPTIONS,
                    rawValue = if (isAuto || isOff) "" else s.preferredSubtitleVersion,
                    selectedCheck = { lang -> !isAuto && !isOff && curTokens.any { it == lang } },
                    onBadge = "已勾选",
                    offBadge = "未勾选",
                    hint = "确定多选 · 返回保存",
                    onCommit = { store?.setPreferredSubtitleVersion(it.ifBlank { "自动" }) },
                )
                check(
                    label = "关闭",
                    subtitle = "不自动选中任何字幕轨",
                    checked = isOff,
                    description = "起播时不自动选择任何字幕轨，需播放时手动开启。",
                    hint = "确定切换 · 返回保存",
                    onToggle = { store?.setPreferredSubtitleVersion(if (isOff) "自动" else "关闭") },
                )
            }
        }
        SettingsSubPage.HOME_REC_FILTER -> {
            val curTokens = AppSettingsStore.parseTokens(s.homeRecFilter).filterNot { it == "未设置" }
            val hasMovies = curTokens.any { it == "仅电影" || it == "电影" }
            val hasSeries = curTokens.any { it == "仅剧集" || it == "剧集" }
            val excludeTokens = curTokens.filterNot {
                it == "仅电影" || it == "电影" || it == "仅剧集" || it == "剧集"
            }

            fun commitFilter(wantM: Boolean, wantS: Boolean, excludes: List<String>) {
                val next = buildList {
                    if (wantM && !wantS) add("仅电影")
                    else if (wantS && !wantM) add("仅剧集")
                    addAll(excludes.distinct())
                }.joinToString(",").ifBlank { "未设置" }
                store?.setHomeRecFilter(next)
            }

            SettingsSectionCard("推荐内容类型（不选或全选均为不限）", accent, onInspect, inspectorSection = subPage.title) {
                action(
                    label = "重置为全部推荐",
                    subtitle = "清除所有类型限制与屏蔽标签",
                    icon = Icons.Rounded.CleaningServices,
                    description = "一键恢复默认首页推荐范围，不限制类型、媒体库或分级。",
                    valueBadge = formatHomeRecSummary(s.homeRecFilter),
                    hint = "确定立即重置",
                    modifier = Modifier.focusRequester(firstFocus),
                    onClick = { store?.setHomeRecFilter("未设置") },
                )
                check("电影", "在每日推荐中展示电影条目", hasMovies, "仅勾电影时首页推荐只展示电影。", "已勾选", "未勾选", "确定切换 · ← 返回分类") {
                    commitFilter(!hasMovies, hasSeries, excludeTokens)
                }
                check("剧集", "在每日推荐中展示剧集条目", hasSeries, "仅勾剧集时首页推荐只展示剧集。", "已勾选", "未勾选", "确定切换 · ← 返回分类") {
                    commitFilter(hasMovies, !hasSeries, excludeTokens)
                }
            }

            val viewNames = remember(libraryViews) {
                libraryViews.map { it.name.trim() }.filter { it.isNotBlank() }.distinct()
            }
            if (viewNames.isNotEmpty()) {
                SettingsSectionCard("屏蔽指定媒体库", accent, onInspect, inspectorSection = subPage.title) {
                    viewNames.forEach { vName ->
                        val checked = excludeTokens.any { it.equals(vName, ignoreCase = true) }
                        check(
                            label = "屏蔽库：$vName",
                            subtitle = "每日推荐中排除来自「$vName」的影片",
                            checked = checked,
                            description = "勾选中后该媒体库不会出现在首页推荐中，仍可从媒体库入口访问。",
                            onBadge = "已屏蔽",
                            offBadge = "正常推荐",
                            hint = "确定切换 · ← 返回分类",
                            onToggle = {
                                val nextEx = if (checked) {
                                    excludeTokens.filterNot { it.equals(vName, ignoreCase = true) }
                                } else {
                                    excludeTokens + vName
                                }
                                commitFilter(hasMovies, hasSeries, nextEx)
                            },
                        )
                    }
                }
            }

            SettingsSectionCard("屏蔽类型 / 分级标签", accent, onInspect, inspectorSection = subPage.title) {
                val commonExcludes = remember(viewNames) {
                    HOME_REC_COMMON_EXCLUDES.filterNot { tok -> viewNames.any { it.equals(tok, ignoreCase = true) } }
                }
                commonExcludes.forEach { tok ->
                    val checked = excludeTokens.any { it.equals(tok, ignoreCase = true) }
                    check(
                        label = "屏蔽：$tok",
                        subtitle = "首页推荐中过滤包含「$tok」的条目",
                        checked = checked,
                        description = "自动隐藏含有该类型或分级标签的推荐影片。",
                        onBadge = "已屏蔽",
                        offBadge = "正常推荐",
                        hint = "确定切换 · ← 返回分类",
                        onToggle = {
                            val nextEx = if (checked) {
                                excludeTokens.filterNot { it.equals(tok, ignoreCase = true) }
                            } else {
                                excludeTokens + tok
                            }
                            commitFilter(hasMovies, hasSeries, nextEx)
                        },
                    )
                }
            }
        }
        SettingsSubPage.OPEN_SOURCE_LICENSES -> Unit
    }

    val navProfile = LocalArkUiProfile.current
    if (navProfile.isTv || resolveShouldShowPageBackButton(navProfile)) {
        SettingsSectionCard("导航", accent, onInspect, inspectorSection = subPage.title) {
            action(
                label = "返回上级分类",
                subtitle = if (navProfile.isTv) {
                    "按遥控器返回键亦可直接回到「${category.label}」"
                } else {
                    "点击或按 Esc 返回「${category.label}」"
                },
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                inspectorTitle = "返回上级",
                description = "修改已实时保存。",
                hint = if (navProfile.isTv) "确定返回 · 或按遥控器返回键" else "点击返回",
                onClick = onBackToParent,
            )
        }
    }
}

@Composable
internal fun OpenSourceLicensesSubPage(
    category: SettingsCategory,
    scrollState: ScrollState,
    onInspect: (SettingInspectorInfo) -> Unit,
    onBackToParent: () -> Unit,
) {
    val accent = category.accent
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val readerFocus = remember { FocusRequester() }
    var readerFocused by remember { mutableStateOf(false) }

    val noticeText by produceState(initialValue = "正在读取开源许可声明…", context) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("licenses/THIRD_PARTY_NOTICES.txt")
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
                    .trim()
            }.getOrElse {
                """
                CineArk · 影舟
                开源协议：GNU General Public License v3.0 (GPL-3.0)

                核心第三方组件：
                - AndroidX Media3 / ExoPlayer (Apache License 2.0)
                - org.jellyfin.media3:media3-ffmpeg-decoder (GPL-3.0)
                - libass / ass-media / ass-kt (MIT / ISC / LGPL-2.1+ / FTL)
                - Jetpack Compose / Kotlin / Room / OkHttp / Coil / ZXing (Apache License 2.0)
                - com.android.tools:desugar_jdk_libs (GPL-2.0 with Classpath Exception)

                无法读取本地 THIRD_PARTY_NOTICES.txt，请参阅代码仓库根目录 LICENSE 与 THIRD_PARTY_LICENSES.md。
                """.trimIndent()
            }
        }
    }

    val licenseProfile = LocalArkUiProfile.current
    LaunchedEffect(licenseProfile.isTv) {
        if (licenseProfile.isTv) runCatching { readerFocus.requestFocus() }
    }

    val atBottom = scrollState.maxValue == 0 || scrollState.value >= scrollState.maxValue

    SettingsSectionCard(title = "开源协议与版本信息", accent = accent) {
        SettingInfoStrip(
            items = listOf(
                "应用名称" to "CineArk · 影舟",
                "当前版本" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                "项目标识" to BuildConfig.APPLICATION_ID,
                "开源协议" to "GNU GPL v3.0",
            ),
        )
    }

    SettingsSectionCard(title = "完整许可与第三方组件声明", accent = accent) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(LicenseReaderShape)
                .background(CineArkBg)
                .border(
                    width = if (readerFocused) 1.5.dp else 1.dp,
                    color = if (readerFocused) accent.copy(alpha = 0.85f) else SettingsDeckPalette.CardBorder,
                    shape = LicenseReaderShape,
                )
                .focusRequester(readerFocus)
                .onFocusChanged {
                    readerFocused = it.isFocused
                    if (it.isFocused) {
                        onInspect(
                            SettingInspectorInfo(
                                section = SettingsSubPage.OPEN_SOURCE_LICENSES.title,
                                title = "第三方开源组件声明",
                                description = "使用遥控器 ↑ / ↓ 滚动阅读完整 GPL-3.0 与第三方开源组件致谢，滚至底部后按 ↓ 可切换至返回按钮。",
                                valueBadge = "GPL-3.0",
                                hint = "↑↓ 滚动阅读 · 返回回到上级",
                            ),
                        )
                    }
                }
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionDown -> {
                            if (scrollState.value < scrollState.maxValue) {
                                scope.launch {
                                    scrollState.animateScrollTo((scrollState.value + 180).coerceAtMost(scrollState.maxValue))
                                }
                                true
                            } else {
                                false
                            }
                        }
                        Key.DirectionUp -> {
                            if (scrollState.value > 0) {
                                scope.launch {
                                    scrollState.animateScrollTo((scrollState.value - 180).coerceAtLeast(0))
                                }
                            }
                            true
                        }
                        Key.PageDown -> {
                            scope.launch {
                                scrollState.animateScrollTo((scrollState.value + 360).coerceAtMost(scrollState.maxValue))
                            }
                            true
                        }
                        Key.PageUp -> {
                            scope.launch {
                                scrollState.animateScrollTo((scrollState.value - 360).coerceAtLeast(0))
                            }
                            true
                        }
                        else -> false
                    }
                }
                .focusable()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (licenseProfile.isTv) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (atBottom) "已滚动至底部 · 按 ↓ 返回上级" else "↑↓ 滚动正文 · 到底后按 ↓ 切换至返回按钮",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (readerFocused) accent else SettingsDeckPalette.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(CineArkGlassHighlight),
                )
            }
            Text(
                text = noticeText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                ),
                color = SettingsDeckPalette.TextSecondary,
            )
        }
    }

    if (licenseProfile.isTv || resolveShouldShowPageBackButton(licenseProfile)) {
        SettingsSectionCard(title = "导航", accent = accent) {
            SettingActionRow(
                label = "返回上级分类",
                subtitle = if (licenseProfile.isTv) {
                    "按遥控器返回键亦可直接回到「${category.label}」"
                } else {
                    "点击或按 Esc 返回「${category.label}」"
                },
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                accent = accent,
                inspector = SettingInspectorInfo(
                    section = SettingsSubPage.OPEN_SOURCE_LICENSES.title,
                    title = "返回上级",
                    description = "返回「${category.label}」。",
                    hint = if (licenseProfile.isTv) "确定返回 · 或按遥控器返回键" else "点击返回",
                ),
                onInspect = onInspect,
                onClick = onBackToParent,
            )
        }
    }
}
