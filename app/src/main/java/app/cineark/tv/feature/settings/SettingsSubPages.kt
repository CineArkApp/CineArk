package app.cineark.tv.feature.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.feature.server.MediaLibraryView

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
        SettingsSubPage.RATING_SOURCES -> SettingsSectionCard("评分来源", accent, onInspect, inspectorSection = subPage.title) {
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
                items = all, rawValue = s.ratingSources, orderedPool = AppSettingsStore.ALL_RATING_SOURCES,
                selectedCheck = { it in selected }, offBadge = "已隐藏", hint = "确定勾选",
                firstItemFocusRequester = firstFocus, onCommit = { store?.setRatingSources(it) },
            )
        }
        SettingsSubPage.VIDEO_VERSION_POLICY -> VideoVersionPolicySubPageContent(subPage, s, store, accent, firstFocus, onInspect)
        SettingsSubPage.INTRO_SOURCES -> SettingsSectionCard("时间轴来源（默认启用前 5 项）", accent, onInspect, inspectorSection = subPage.title) {
            val selected = AppSettingsStore.parseTokens(s.introDataSource)
            tokenMultiSelect(
                items = INTRO_SOURCE_OPTIONS, rawValue = s.introDataSource,
                selectedCheck = { name -> selected.any { it.equals(name, ignoreCase = true) } },
                firstItemFocusRequester = firstFocus, onCommit = { store?.setIntroDataSource(it) },
            )
        }
        SettingsSubPage.DANMAKU_SOURCES -> DanmakuSourcesSubPageContent(subPage, s, store, accent, firstFocus, onInspect)
        SettingsSubPage.HOME_CHART_LAYOUTS -> HomeChartLayoutsSubPageContent(subPage, s, store, accent, firstFocus, onInspect)
        SettingsSubPage.SEARCH_SOURCE -> SettingsSectionCard("搜索范围（至少选一项）", accent, onInspect, inspectorSection = subPage.title) {
            val (useLib, useTmdb) = AppSettingsStore.parseSearchTargets(s.searchSource)
            val normalizedRaw = buildList { if (useLib) add("媒体库"); if (useTmdb) add("TMDB") }.joinToString(",")
            tokenMultiSelect(
                items = listOf("媒体库" to "搜索服务器内可播放影片", "TMDB" to "搜索 TMDb / 维基外部资料"),
                rawValue = normalizedRaw, orderedPool = SEARCH_SOURCE_POOL, requireAtLeastOne = true,
                selectedCheck = { if (it == "媒体库") useLib else useTmdb },
                firstItemFocusRequester = firstFocus, onCommit = { store?.setSearchSource(it) },
            )
        }
        SettingsSubPage.PREFERRED_SUBTITLES -> SettingsSectionCard("字幕语言优先级", accent, onInspect, inspectorSection = subPage.title) {
            val curTokens = AppSettingsStore.parseTokens(s.preferredSubtitleVersion)
            val isAuto = curTokens.isEmpty() || (curTokens.size == 1 && curTokens[0] == "自动")
            val isOff = curTokens.size == 1 && curTokens[0] == "关闭"
            check(
                label = "自动", subtitle = "优先简中与外挂字幕", checked = isAuto,
                description = "自动匹配简中或外挂字幕轨。", hint = "确定切换",
                modifier = Modifier.focusRequester(firstFocus),
                onToggle = { store?.setPreferredSubtitleVersion("自动") },
            )
            tokenMultiSelect(
                items = SUBTITLE_LANG_OPTIONS, rawValue = if (isAuto || isOff) "" else s.preferredSubtitleVersion,
                selectedCheck = { lang -> !isAuto && !isOff && curTokens.any { it == lang } },
                onBadge = "已勾选", offBadge = "未勾选", hint = "确定多选",
                onCommit = { store?.setPreferredSubtitleVersion(it.ifBlank { "自动" }) },
            )
            check(
                label = "关闭", subtitle = "不自动选中字幕", checked = isOff,
                description = "起播时不自动挂载字幕。", hint = "确定切换",
                onToggle = { store?.setPreferredSubtitleVersion(if (isOff) "自动" else "关闭") },
            )
        }
        SettingsSubPage.HOME_REC_FILTER -> HomeRecFilterSubPageContent(subPage, s, store, libraryViews, accent, firstFocus, onInspect)
        SettingsSubPage.OPEN_SOURCE_LICENSES -> Unit
    }

    val navProfile = LocalArkUiProfile.current
    if (navProfile.isTv || resolveShouldShowPageBackButton(navProfile)) {
        SettingsSectionCard("导航", accent, onInspect, inspectorSection = subPage.title) {
            action(
                label = "返回上级分类", subtitle = "回到「${category.label}」",
                icon = Icons.AutoMirrored.Rounded.ArrowBack, inspectorTitle = "返回上级",
                description = "修改已自动保存。", hint = "返回上级", onClick = onBackToParent,
            )
        }
    }
}
