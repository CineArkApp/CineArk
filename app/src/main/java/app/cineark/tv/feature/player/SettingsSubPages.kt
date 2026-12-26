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
                title = "评分来源",
                accent = accent,
                onInspect = onInspect,
                inspectorSection = subPage.title,
            ) {
                val all = remember(s.tmdbApiKey) {
                    listOf(
                        "豆瓣" to "可选 · 公开免登录，覆盖华语影视",
                        "IMDb" to "可选 · 公开免登录，覆盖全球影视",
                        "TMDB" to if (s.tmdbApiKey.isNotBlank()) "默认 · 已配置 API Key" else "默认 · 需配置 TMDB Key",
                        "烂番茄" to "可选 · 公开免登录，影评新鲜度",
                        "Bangumi" to "默认 · 公开免登录，匹配番剧动画",
                        "媒体库" to "默认 · 服务器自带社区评分",
                    )
                }
                val selected = AppSettingsStore.parseRatingSources(s.ratingSources)
                tokenMultiSelect(
                    items = all,
                    rawValue = s.ratingSources,
                    orderedPool = AppSettingsStore.ALL_RATING_SOURCES,
                    selectedCheck = { it in selected },
                    offBadge = "已隐藏",
                    hint = "确定勾选",
                    firstItemFocusRequester = firstFocus,
                    onCommit = { store?.setRatingSources(it) },
                )
            }
        }
        SettingsSubPage.VIDEO_VERSION_POLICY -> {
            val isTvProfile = LocalArkUiProfile.current.isTv
            SettingsSectionCard("快捷预设", accent, onInspect, inspectorSection = subPage.title) {
                VIDEO_VERSION_PRESETS.forEachIndexed { idx, (name, desc) ->
                    val displayName = if (!isTvProfile && name == "电视兼容优先") "兼容优先" else name
                    check(
                        label = displayName,
                        subtitle = desc,
                        checked = s.defaultVideoVersion == name,
                        onBadge = "当前预设",
                        offBadge = "套用",
                        hint = "套用预设",
                        modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        onToggle = { store?.applyVideoVersionPreset(name) },
                    )
                }
            }
            SettingsSectionCard("多维规则（修改后自动切换为自定义）", accent, onInspect, inspectorSection = subPage.title) {
                stepper("分辨率偏好", VideoVersionRule.RES_OPTIONS, s.videoPrefResolution, "优先清晰度目标或上限。") {
                    store?.setVideoPrefResolution(it)
                }
                stepper(
                    label = "动态范围（DV / HDR / SDR）",
                    options = VideoVersionRule.RANGE_OPTIONS,
                    current = s.videoPrefDynamicRange,
                    inspectorTitle = "动态范围",
                    description = "避开 DV 可防不支持电视偏色。",
                ) { store?.setVideoPrefDynamicRange(it) }
                stepper("音频编码偏好", VideoVersionRule.AUDIO_CODEC_OPTIONS, s.videoPrefAudioCodec, "优先无损、杜比、DTS 或兼容音轨。") {
                    store?.setVideoPrefAudioCodec(it)
                }
                stepper("声道偏好", VideoVersionRule.AUDIO_CHANNEL_OPTIONS, s.videoPrefAudioChannels, "优先 7.1、5.1 或 2.0 声道。") {
                    store?.setVideoPrefAudioChannels(it)
                }
                stepper("码率策略", VideoVersionRule.BITRATE_OPTIONS, s.videoPrefBitrate, "上限档优先选不超限的最高码率。") {
                    store?.setVideoPrefBitrate(it)
                }
                stepper("冲突时优先维度", VideoVersionRule.PRIORITY_OPTIONS, s.videoPrefPriority, "多版本冲突时的最高权重维度。") {
                    store?.setVideoPrefPriority(it)
                }
            }
        }
        SettingsSubPage.INTRO_SOURCES -> {
            SettingsSectionCard("时间轴来源（默认启用前 5 项）", accent, onInspect, inspectorSection = subPage.title) {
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
            val danmakuRepo = (LocalContext.current.applicationContext as? app.cineark.tv.app.CineArkApplication)
                ?.graph?.danmakuRepository
            SettingsSectionCard("弹幕源（至少选一项）", accent, onInspect, inspectorSection = subPage.title) {
                val selected = AppSettingsStore.parseTokens(s.danmakuSource)
                tokenMultiSelect(
                    items = DANMAKU_SOURCE_OPTIONS,
                    rawValue = s.danmakuSource,
                    requireAtLeastOne = true,
                    selectedCheck = { name -> selected.any { it.equals(name, ignoreCase = true) } },
                    firstItemFocusRequester = firstFocus,
                    onCommit = {
                        store?.setDanmakuSource(it)
                        danmakuRepo?.clearMemoryCache()
                    },
                )
            }
            SettingsSectionCard("自定义服务地址", accent, onInspect, inspectorSection = subPage.title) {
                var customUrlInput by remember(s.danmakuCustomUrl) { mutableStateOf(s.danmakuCustomUrl) }
                var savedMsg by remember { mutableStateOf<String?>(null) }
                val saveCustomUrl: () -> Unit = {
                    val trimmed = customUrlInput.trim()
                    store?.setDanmakuCustomUrl(trimmed)
                    val autoEnabled = trimmed.startsWith("http", ignoreCase = true) &&
                        AppSettingsStore.parseDanmakuSources(s.danmakuSource).none { it == "自定义" }
                    if (autoEnabled) {
                        store?.setDanmakuSource(
                            AppSettingsStore.toggleToken(
                                raw = s.danmakuSource,
                                token = "自定义",
                                orderedPool = AppSettingsStore.ALL_DANMAKU_SOURCES,
                                requireAtLeastOne = true,
                            ),
                        )
                    }
                    danmakuRepo?.clearMemoryCache()
                    savedMsg = when {
                        trimmed.isBlank() -> "已清空"
                        autoEnabled -> "已保存并启用自定义"
                        else -> "已保存"
                    }
                }
                SettingsDeferredTextField(
                    value = customUrlInput,
                    onValueChange = {
                        customUrlInput = it
                        savedMsg = null
                    },
                    label = "自定义弹幕地址",
                    placeholder = "https://your-danmaku-api.com",
                    accent = accent,
                    onDoneCommit = saveCustomUrl,
                    onFocusInspect = {
                        onInspect(
                            SettingInspectorInfo(
                                section = subPage.title,
                                title = "自定义弹幕地址",
                                description = "保存后自动启用「自定义」源。",
                                valueBadge = if (s.danmakuCustomUrl.isNotBlank()) "已填写" else "未填写",
                                hint = "确定输入",
                            ),
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
                action(
                    label = "保存地址",
                    subtitle = savedMsg ?: if (s.danmakuCustomUrl.isNotBlank()) s.danmakuCustomUrl else "未填写",
                    icon = Icons.Rounded.Save,
                    statusTag = savedMsg ?: if (s.danmakuCustomUrl.isNotBlank()) "已存" else null,
                    statusHighlight = savedMsg?.startsWith("已保存") == true,
                    description = "保存自建弹幕服务地址并清空弹幕负缓存。",
                    valueBadge = if (s.danmakuCustomUrl.isNotBlank()) "已填写" else "未填写",
                    hint = "保存",
                    onClick = saveCustomUrl,
                )
            }
            SettingsSectionCard("弹弹play 开放平台凭据（官方源必填）", accent, onInspect, inspectorSection = subPage.title) {
                var appIdInput by remember(s.dandanAppId) { mutableStateOf(s.dandanAppId) }
                var appSecretInput by remember(s.dandanAppSecret) { mutableStateOf(s.dandanAppSecret) }
                var credSavedMsg by remember { mutableStateOf<String?>(null) }
                val hasCreds = s.dandanAppId.isNotBlank() && s.dandanAppSecret.isNotBlank()
                val saveCreds: () -> Unit = {
                    val trimmedId = appIdInput.trim()
                    val trimmedSecret = appSecretInput.trim()
                    store?.setDandanAppId(trimmedId)
                    store?.setDandanAppSecret(trimmedSecret)
                    danmakuRepo?.clearMemoryCache()
                    credSavedMsg = if (trimmedId.isBlank() && trimmedSecret.isBlank()) "已清空" else "已保存"
                }
                SettingsDeferredTextField(
                    value = appIdInput,
                    onValueChange = {
                        appIdInput = it
                        credSavedMsg = null
                    },
                    label = "AppId",
                    placeholder = "留空则仅使用自定义源或本地 XML",
                    accent = accent,
                    onDoneCommit = saveCreds,
                    onFocusInspect = {
                        onInspect(
                            SettingInspectorInfo(
                                section = subPage.title,
                                title = "弹弹play AppId",
                                description = "官方开放平台 v2 API 签名凭据。",
                                valueBadge = if (hasCreds) "已配置" else "未配置",
                                hint = "确定输入",
                            ),
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
                SettingsDeferredTextField(
                    value = appSecretInput,
                    onValueChange = {
                        appSecretInput = it
                        credSavedMsg = null
                    },
                    label = "AppSecret",
                    placeholder = "填写弹弹play 开放平台 AppSecret",
                    accent = accent,
                    onDoneCommit = saveCreds,
                    onFocusInspect = {
                        onInspect(
                            SettingInspectorInfo(
                                section = subPage.title,
                                title = "弹弹play AppSecret",
                                description = "官方开放平台 v2 API 签名密钥。",
                                valueBadge = if (hasCreds) "已配置" else "未配置",
                                hint = "确定输入",
                            ),
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
                action(
                    label = "保存凭据",
                    subtitle = credSavedMsg ?: if (hasCreds) "已配置 AppId / AppSecret" else "未配置",
                    icon = Icons.Rounded.Save,
                    statusTag = credSavedMsg ?: if (hasCreds) "已配置" else "未配置",
                    statusHighlight = credSavedMsg == "已保存" || hasCreds,
                    description = "保存弹弹play 开放平台凭据并清空弹幕负缓存。",
                    valueBadge = if (hasCreds) "已配置" else "未配置",
                    hint = "保存",
                    onClick = saveCreds,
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
                        offBadge = "套用",
                        hint = "套用预设",
                        modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        onToggle = { store?.applyHomeChartLayoutPreset(preset) },
                    )
                }
            }
            SettingsSectionCard(
                if (LocalArkUiProfile.current.isTv) "逐榜自定义（←→ 调档）" else "逐榜自定义",
                accent,
                onInspect,
                inspectorSection = subPage.title,
            ) {
                val orientations = HomeChartLayoutPolicy.parse(s.homeChartLayouts)
                HomeChart.entries.forEach { chart ->
                    val current = orientations[chart] ?: ChartCardOrientation.AUTO
                    val sourceNote = if (chart.source == ChartSource.TMDB) {
                        "TMDB 优先（无 Key 回退豆瓣）"
                    } else {
                        "豆瓣公开榜"
                    }
                    stepper(
                        label = chart.title,
                        subtitle = sourceNote,
                        options = ChartCardOrientation.entries,
                        current = current,
                        valueLabel = { it.label },
                        description = "自动跟随数据源；横版 16:9 缺剧照自动铺底；竖版 2:3 经典海报。",
                        hint = "←→ 调档",
                        onSelect = { store?.setHomeChartOrientation(chart, it) },
                    )
                }
            }
        }
        SettingsSubPage.SEARCH_SOURCE -> {
            SettingsSectionCard("搜索范围（至少选一项）", accent, onInspect, inspectorSection = subPage.title) {
                val (useLib, useTmdb) = AppSettingsStore.parseSearchTargets(s.searchSource)
                val normalizedRaw = buildList {
                    if (useLib) add("媒体库")
                    if (useTmdb) add("TMDB")
                }.joinToString(",")
                tokenMultiSelect(
                    items = listOf(
                        "媒体库" to "搜索服务器内可播放影片",
                        "TMDB" to "搜索 TMDb / 维基外部资料",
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
                    subtitle = "优先简中与外挂字幕",
                    checked = isAuto,
                    description = "自动匹配简中或外挂字幕轨。",
                    hint = "确定切换",
                    modifier = Modifier.focusRequester(firstFocus),
                    onToggle = { store?.setPreferredSubtitleVersion("自动") },
                )
                tokenMultiSelect(
                    items = SUBTITLE_LANG_OPTIONS,
                    rawValue = if (isAuto || isOff) "" else s.preferredSubtitleVersion,
                    selectedCheck = { lang -> !isAuto && !isOff && curTokens.any { it == lang } },
                    onBadge = "已勾选",
                    offBadge = "未勾选",
                    hint = "确定多选",
                    onCommit = { store?.setPreferredSubtitleVersion(it.ifBlank { "自动" }) },
                )
                check(
                    label = "关闭",
                    subtitle = "不自动选中字幕",
                    checked = isOff,
                    description = "起播时不自动挂载字幕。",
                    hint = "确定切换",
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

            SettingsSectionCard("推荐类型（不选/全选均不限）", accent, onInspect, inspectorSection = subPage.title) {
                action(
                    label = "重置为全部推荐",
                    subtitle = "清除类型与屏蔽项",
                    icon = Icons.Rounded.CleaningServices,
                    description = "恢复默认推荐范围。",
                    valueBadge = formatHomeRecSummary(s.homeRecFilter),
                    hint = "立即重置",
                    modifier = Modifier.focusRequester(firstFocus),
                    onClick = { store?.setHomeRecFilter("未设置") },
                )
                check("电影", "推荐中展示电影", hasMovies, "仅勾电影时只推荐电影。", "已勾选", "未勾选", "确定切换") {
                    commitFilter(!hasMovies, hasSeries, excludeTokens)
                }
                check("剧集", "推荐中展示剧集", hasSeries, "仅勾剧集时只推荐剧集。", "已勾选", "未勾选", "确定切换") {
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
                            subtitle = "排除「$vName」推荐",
                            checked = checked,
                            description = "首页推荐隐藏该库，媒体库入口仍可访问。",
                            onBadge = "已屏蔽",
                            offBadge = "正常推荐",
                            hint = "确定切换",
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
                        subtitle = "过滤含「$tok」的条目",
                        checked = checked,
                        description = "首页推荐隐藏含该标签的影片。",
                        onBadge = "已屏蔽",
                        offBadge = "正常推荐",
                        hint = "确定切换",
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
                subtitle = "回到「${category.label}」",
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                inspectorTitle = "返回上级",
                description = "修改已自动保存。",
                hint = "返回上级",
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

    val noticeText by produceState(initialValue = "读取许可声明…", context) {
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
                                description = "按 ↑↓ 滚动阅读 GPL-3.0 与第三方开源组件致谢。",
                                valueBadge = "GPL-3.0",
                                hint = "↑↓ 滚动 · 返回",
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
                        text = if (atBottom) "已到底部 · 按 ↓ 返回" else "↑↓ 滚动正文",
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
                subtitle = "回到「${category.label}」",
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                accent = accent,
                inspector = SettingInspectorInfo(
                    section = SettingsSubPage.OPEN_SOURCE_LICENSES.title,
                    title = "返回上级",
                    description = "返回「${category.label}」。",
                    hint = "返回上级",
                ),
                onInspect = onInspect,
                onClick = onBackToParent,
            )
        }
    }
}
