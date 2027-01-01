package app.cineark.tv.feature.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Save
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
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.data.home.ChartCardOrientation
import app.cineark.tv.core.data.home.ChartSource
import app.cineark.tv.core.data.home.HomeChart
import app.cineark.tv.core.data.home.HomeChartLayoutPolicy
import app.cineark.tv.core.data.home.HomeChartLayoutPreset
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.VideoVersionRule

@Composable
internal fun VideoVersionPolicySubPageContent(
    subPage: SettingsSubPage,
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    firstFocus: FocusRequester,
    onInspect: (SettingInspectorInfo) -> Unit,
) {
    val isTvProfile = LocalArkUiProfile.current.isTv
    SettingsSectionCard("快捷预设", accent, onInspect, inspectorSection = subPage.title) {
        VIDEO_VERSION_PRESETS.forEachIndexed { idx, (name, desc) ->
            val displayName = if (!isTvProfile && name == "电视兼容优先") "兼容优先" else name
            CheckOption(
                label = displayName, subtitle = desc, checked = s.defaultVideoVersion == name,
                onBadge = "当前预设", offBadge = "套用", hint = "套用预设",
                modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                onToggle = { store?.applyVideoVersionPreset(name) },
            )
        }
    }
    SettingsSectionCard("按条件细调（修改后自动切换为自定义）", accent, onInspect, inspectorSection = subPage.title) {
        Stepper("分辨率偏好", VideoVersionRule.RES_OPTIONS, s.videoPrefResolution, "优先选择的清晰度或上限。") {
            store?.setVideoPrefResolution(it)
        }
        Stepper(
            label = "动态范围（DV / HDR / SDR）", options = VideoVersionRule.RANGE_OPTIONS,
            current = s.videoPrefDynamicRange, inspectorTitle = "动态范围",
            description = "设备不支持杜比视界时避开，防止偏色。",
        ) { store?.setVideoPrefDynamicRange(it) }
        Stepper("音频编码偏好", VideoVersionRule.AUDIO_CODEC_OPTIONS, s.videoPrefAudioCodec, "优先无损、杜比、DTS 或兼容音轨。") {
            store?.setVideoPrefAudioCodec(it)
        }
        Stepper("声道偏好", VideoVersionRule.AUDIO_CHANNEL_OPTIONS, s.videoPrefAudioChannels, "优先 7.1、5.1 或双声道。") {
            store?.setVideoPrefAudioChannels(it)
        }
        Stepper("码率策略", VideoVersionRule.BITRATE_OPTIONS, s.videoPrefBitrate, "优先选择同时满足分辨率和码率上限的版本。没有匹配版本时允许回退。") {
            store?.setVideoPrefBitrate(it)
        }
        Stepper("冲突时优先维度", VideoVersionRule.PRIORITY_OPTIONS, s.videoPrefPriority, "多个条件冲突时的优先项。") {
            store?.setVideoPrefPriority(it)
        }
    }
}

@Composable
internal fun DanmakuSourcesSubPageContent(
    subPage: SettingsSubPage,
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    firstFocus: FocusRequester,
    onInspect: (SettingInspectorInfo) -> Unit,
) {
    val danmakuRepo = (LocalContext.current.applicationContext as? CineArkApplication)?.graph?.danmakuRepository
    SettingsSectionCard("弹幕源（至少选一项）", accent, onInspect, inspectorSection = subPage.title) {
        val selected = AppSettingsStore.parseTokens(s.danmakuSource)
        TokenMultiSelect(
            items = DANMAKU_SOURCE_OPTIONS, rawValue = s.danmakuSource, requireAtLeastOne = true,
            selectedCheck = { name -> selected.any { it.equals(name, ignoreCase = true) } },
            firstItemFocusRequester = firstFocus,
            onCommit = { store?.setDanmakuSource(it); danmakuRepo?.clearMemoryCache() },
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
                        raw = s.danmakuSource, token = "自定义",
                        orderedPool = AppSettingsStore.ALL_DANMAKU_SOURCES, requireAtLeastOne = true,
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
            value = customUrlInput, onValueChange = { customUrlInput = it; savedMsg = null },
            label = "自定义弹幕地址", placeholder = "https://your-danmaku-api.com",
            accent = accent, onDoneCommit = saveCustomUrl,
            onFocusInspect = {
                onInspect(
                    SettingInspectorInfo(
                        section = subPage.title, title = "自定义弹幕地址",
                        description = "保存后自动启用「自定义」源。",
                        valueBadge = if (s.danmakuCustomUrl.isNotBlank()) "已填写" else "未填写",
                        hint = "确定输入",
                    ),
                )
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        )
        Action(
            label = "保存地址", subtitle = savedMsg ?: s.danmakuCustomUrl.ifBlank { "未填写" },
            icon = Icons.Rounded.Save,
            statusTag = savedMsg ?: if (s.danmakuCustomUrl.isNotBlank()) "已存" else null,
            statusHighlight = savedMsg?.startsWith("已保存") == true,
            description = "保存自建弹幕地址并刷新缓存。",
            valueBadge = if (s.danmakuCustomUrl.isNotBlank()) "已填写" else "未填写",
            hint = "保存", onClick = saveCustomUrl,
        )
    }
    SettingsSectionCard("弹弹play 密钥（官方源必填）", accent, onInspect, inspectorSection = subPage.title) {
        var appIdInput by remember(s.dandanAppId) { mutableStateOf(s.dandanAppId) }
        var appSecretInput by remember(s.dandanAppSecret) { mutableStateOf(s.dandanAppSecret) }
        var showAppSecret by remember { mutableStateOf(false) }
        var credSavedMsg by remember { mutableStateOf<String?>(null) }
        val hasCreds = s.dandanAppId.isNotBlank() && s.dandanAppSecret.isNotBlank()
        val saveCreds: () -> Unit = {
            val trimmedId = appIdInput.trim(); val trimmedSecret = appSecretInput.trim()
            store?.setDandanAppId(trimmedId); store?.setDandanAppSecret(trimmedSecret)
            danmakuRepo?.clearMemoryCache()
            credSavedMsg = if (trimmedId.isBlank() && trimmedSecret.isBlank()) "已清空" else "已保存"
        }
        SettingsDeferredTextField(
            value = appIdInput, onValueChange = { appIdInput = it; credSavedMsg = null },
            label = "AppId", placeholder = "留空则仅使用自定义源或本地 XML",
            accent = accent, onDoneCommit = saveCreds,
            onFocusInspect = {
                onInspect(
                    SettingInspectorInfo(
                        section = subPage.title, title = "弹弹play AppId",
                        description = "弹弹play 官方接口 AppId。",
                        valueBadge = if (hasCreds) "已配置" else "未配置", hint = "确定输入",
                    ),
                )
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        )
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.Bottom,
        ) {
            SettingsDeferredTextField(
                value = appSecretInput, onValueChange = { appSecretInput = it; credSavedMsg = null },
                label = "AppSecret", placeholder = "填写弹弹play AppSecret",
                accent = accent, onDoneCommit = saveCreds,
                visualTransformation = if (showAppSecret) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                onFocusInspect = {
                    onInspect(
                        SettingInspectorInfo(
                            section = subPage.title, title = "弹弹play AppSecret",
                            description = "弹弹play 官方接口 AppSecret。",
                            valueBadge = if (hasCreds) "已配置" else "未配置", hint = "确定输入",
                        ),
                    )
                },
                modifier = Modifier.weight(1f),
            )
            SettingsSecretVisibilityToggleButton(
                visible = showAppSecret,
                section = subPage.title,
                title = " AppSecret",
                onInspect = onInspect,
                onToggle = { showAppSecret = !showAppSecret },
            )
        }
        Action(
            label = "保存密钥", subtitle = credSavedMsg ?: if (hasCreds) "已配置 AppId / AppSecret" else "未配置",
            icon = Icons.Rounded.Save, statusTag = credSavedMsg ?: if (hasCreds) "已配置" else "未配置",
            statusHighlight = credSavedMsg == "已保存" || hasCreds,
            description = "保存密钥并刷新弹幕缓存。",
            valueBadge = if (hasCreds) "已配置" else "未配置", hint = "保存", onClick = saveCreds,
        )
    }
}

@Composable
internal fun HomeChartLayoutsSubPageContent(
    subPage: SettingsSubPage,
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    firstFocus: FocusRequester,
    onInspect: (SettingInspectorInfo) -> Unit,
) {
    SettingsSectionCard("快捷预设", accent, onInspect, inspectorSection = subPage.title) {
        val activePreset = HomeChartLayoutPolicy.detectPreset(s.homeChartLayouts)
        HomeChartLayoutPreset.entries.forEachIndexed { idx, preset ->
            CheckOption(
                label = preset.label, subtitle = preset.description, checked = activePreset == preset,
                onBadge = "当前预设", offBadge = "套用", hint = "套用预设",
                modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                onToggle = { store?.applyHomeChartLayoutPreset(preset) },
            )
        }
    }
    SettingsSectionCard(
        if (LocalArkUiProfile.current.isTv) "逐榜自定义（←→ 调档）" else "逐榜自定义",
        accent, onInspect, inspectorSection = subPage.title,
    ) {
        val orientations = HomeChartLayoutPolicy.parse(s.homeChartLayouts)
        HomeChart.entries.forEach { chart ->
            val current = orientations[chart] ?: ChartCardOrientation.AUTO
            val sourceNote = if (chart.source == ChartSource.TMDB) "TMDB 优先（无 Key 回退豆瓣）" else "豆瓣公开榜"
            Stepper(
                label = chart.title, subtitle = sourceNote,
                options = ChartCardOrientation.entries, current = current, valueLabel = { it.label },
                description = "自动跟随数据源；横版 16:9 缺剧照自动铺底；竖版 2:3 经典海报。",
                hint = "←→ 调档", onSelect = { store?.setHomeChartOrientation(chart, it) },
            )
        }
    }
}

@Composable
internal fun HomeRecFilterSubPageContent(
    subPage: SettingsSubPage,
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    libraryViews: List<MediaLibraryView>,
    accent: Color,
    firstFocus: FocusRequester,
    onInspect: (SettingInspectorInfo) -> Unit,
) {
    val curTokens = AppSettingsStore.parseTokens(s.homeRecFilter).filterNot { it == "未设置" }
    val hasMovies = curTokens.any { it == "仅电影" || it == "电影" }
    val hasSeries = curTokens.any { it == "仅剧集" || it == "剧集" }
    val excludeTokens = curTokens.filterNot { it == "仅电影" || it == "电影" || it == "仅剧集" || it == "剧集" }

    fun commitFilter(wantM: Boolean, wantS: Boolean, excludes: List<String>) {
        val next = buildList {
            if (wantM && !wantS) add("仅电影")
            else if (wantS && !wantM) add("仅剧集")
            addAll(excludes.distinct())
        }.joinToString(",").ifBlank { "未设置" }
        store?.setHomeRecFilter(next)
    }

    SettingsSectionCard("推荐类型（不选/全选均不限）", accent, onInspect, inspectorSection = subPage.title) {
        Action(
            label = "重置为全部推荐", subtitle = "清除类型与屏蔽项",
            icon = Icons.Rounded.CleaningServices, description = "恢复默认推荐范围。",
            valueBadge = formatHomeRecSummary(s.homeRecFilter), hint = "立即重置",
            modifier = Modifier.focusRequester(firstFocus),
            onClick = { store?.setHomeRecFilter("未设置") },
        )
        CheckOption(
            label = "电影",
            subtitle = "推荐中展示电影",
            checked = hasMovies,
            description = "仅勾电影时只推荐电影。",
            onBadge = "已勾选",
            offBadge = "未勾选",
            hint = "确定切换",
        ) {
            commitFilter(!hasMovies, hasSeries, excludeTokens)
        }
        CheckOption(
            label = "剧集",
            subtitle = "推荐中展示剧集",
            checked = hasSeries,
            description = "仅勾剧集时只推荐剧集。",
            onBadge = "已勾选",
            offBadge = "未勾选",
            hint = "确定切换",
        ) {
            commitFilter(hasMovies, !hasSeries, excludeTokens)
        }
    }
    val viewNames = remember(libraryViews) { libraryViews.map { it.name.trim() }.filter { it.isNotBlank() }.distinct() }
    if (viewNames.isNotEmpty()) {
        SettingsSectionCard("屏蔽指定媒体库", accent, onInspect, inspectorSection = subPage.title) {
            viewNames.forEach { vName ->
                val checked = excludeTokens.any { it.equals(vName, ignoreCase = true) }
                CheckOption(
                    label = "屏蔽库：$vName", subtitle = "排除「$vName」推荐", checked = checked,
                    description = "首页推荐隐藏该库，媒体库入口仍可访问。",
                    onBadge = "已屏蔽", offBadge = "正常推荐", hint = "确定切换",
                    onToggle = {
                        val nextEx = if (checked) excludeTokens.filterNot { it.equals(vName, ignoreCase = true) } else excludeTokens + vName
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
            CheckOption(
                label = "屏蔽：$tok", subtitle = "过滤含「$tok」的条目", checked = checked,
                description = "首页推荐隐藏含该标签的影片。",
                onBadge = "已屏蔽", offBadge = "正常推荐", hint = "确定切换",
                onToggle = {
                    val nextEx = if (checked) excludeTokens.filterNot { it.equals(tok, ignoreCase = true) } else excludeTokens + tok
                    commitFilter(hasMovies, hasSeries, nextEx)
                },
            )
        }
    }
}
