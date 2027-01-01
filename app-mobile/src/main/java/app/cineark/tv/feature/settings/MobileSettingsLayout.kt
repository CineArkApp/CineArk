package app.cineark.tv.feature.settings

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.ArkSettingsLayoutMode
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.SettingsBackAction
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkPalette

@Composable
internal fun DeviceSettingsLayout(
    compactDetailOpen: Boolean,
    backAction: SettingsBackAction,
    onSelectCategory: (SettingsCategory) -> Unit,
    onCloseSubPage: () -> Unit,
    onBackToCategoryList: () -> Unit,
    profile: ArkUiProfile,
    layoutMode: ArkSettingsLayoutMode,
    selected: SettingsCategory,
    subPage: SettingsSubPage?,
    railFocusEnabled: Boolean,
    railFocusRequesters: Map<SettingsCategory, FocusRequester>,
    middleScrollState: ScrollState,
    settings: AppSettingsStore.Settings,
    inspector: SettingInspectorInfo,
    activeAccountLabel: String?,
    activeServerLabel: String?,
    onSwitchServerClick: (() -> Unit)? = null,
    showRootBottomDock: Boolean = false,
    tmdbStatus: String?,
    cacheStatus: String?,
    backupStatus: String?,
    updateStatus: String?,
    localBackupExists: Boolean,
    onBack: () -> Unit,
    onRailFocus: (SettingsCategory) -> Unit,
    onRailClick: (SettingsCategory) -> Unit,
    onMiddlePaneFocusChanged: (Boolean) -> Unit,
    middlePaneBody: @Composable () -> Unit,
) {
    if (layoutMode == ArkSettingsLayoutMode.SINGLE_PANE_DRILLDOWN) {
        SettingsSinglePaneLayout(
            profile, selected, subPage, compactDetailOpen, backAction, activeAccountLabel,
            activeServerLabel, onSwitchServerClick, showRootBottomDock, middleScrollState,
            onSelectCategory, onCloseSubPage, onBackToCategoryList, onBack, middlePaneBody,
        )
        return
    }
    SettingsMultiPaneLayout(
        profile = profile,
        layoutMode = layoutMode,
        selected = selected,
        subPage = subPage,
        railFocusEnabled = railFocusEnabled,
        railFocusRequesters = railFocusRequesters,
        middleScrollState = middleScrollState,
        activeAccountLabel = activeAccountLabel,
        activeServerLabel = activeServerLabel,
        onSwitchServerClick = onSwitchServerClick,
        onBack = {
            if (backAction == SettingsBackAction.CLOSE_SUB_PAGE) onCloseSubPage() else onBack()
        },
        onRailFocus = onRailFocus,
        onRailClick = onRailClick,
        onMiddlePaneFocusChanged = onMiddlePaneFocusChanged,
        middlePaneBody = middlePaneBody,
    )
}

@Composable
internal fun SettingsSinglePaneLayout(
    profile: ArkUiProfile,
    selected: SettingsCategory,
    subPage: SettingsSubPage?,
    compactDetailOpen: Boolean,
    backAction: SettingsBackAction,
    activeAccountLabel: String?,
    activeServerLabel: String?,
    onSwitchServerClick: (() -> Unit)? = null,
    showRootBottomDock: Boolean = false,
    middleScrollState: ScrollState,
    onSelectCategory: (SettingsCategory) -> Unit,
    onCloseSubPage: () -> Unit,
    onBackToCategoryList: () -> Unit,
    onBack: () -> Unit,
    middlePaneBody: @Composable () -> Unit,
) {
    // 根目录挂载底栏时直接通过底栏切回其他页；子页或无底栏入口（如服务器选择页）始终显示左上返回键。
    val showBackBtn = !showRootBottomDock || compactDetailOpen || subPage != null
    val compactTopSafe = rememberCompactTopSafePadding(extra = 6.dp)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .horizontalDisplayCutoutPadding()
            .padding(start = 16.dp, end = 16.dp, top = compactTopSafe),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (showBackBtn) {
                ArkCompactBackButton(
                    onClick = {
                        when (backAction) {
                            SettingsBackAction.CLOSE_SUB_PAGE -> onCloseSubPage()
                            SettingsBackAction.BACK_TO_CATEGORY_LIST -> onBackToCategoryList()
                            else -> onBack()
                        }
                    },
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = subPage?.title ?: if (compactDetailOpen) selected.label else "设置",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = SettingsDeckPalette.TextPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val crumb = when {
                    subPage != null -> "设置 › ${selected.label}"
                    compactDetailOpen -> "设置"
                    else -> "CineArk v${BuildConfig.VERSION_NAME}"
                }
                Text(
                    text = crumb, style = MaterialTheme.typography.labelSmall,
                    color = SettingsDeckPalette.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!compactDetailOpen && subPage == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(bottom = if (showRootBottomDock) 104.dp else 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val srvLabel = activeServerLabel?.takeIf { it.isNotBlank() }
                val accLabel = activeAccountLabel?.takeIf { it.isNotBlank() }
                if (srvLabel != null || accLabel != null || onSwitchServerClick != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(SettingsDeckPalette.CardBg)
                            .border(1.dp, SettingsDeckPalette.CardBorder, RoundedCornerShape(18.dp))
                            .then(
                                if (onSwitchServerClick != null) Modifier.arkInteractive(onClick = onSwitchServerClick)
                                else Modifier,
                            )
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(38.dp).clip(CircleShape)
                                .background(CineArkPalette.SettingsCategories.DisplayVisual.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(SettingsDeckPalette.StatusGreen))
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = srvLabel ?: accLabel ?: "服务器与账号",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold, color = SettingsDeckPalette.TextPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            val subText = when {
                                srvLabel != null && accLabel != null && onSwitchServerClick != null ->
                                    "当前账号：$accLabel · 点击切换服务器"
                                srvLabel != null && accLabel != null -> "当前账号：$accLabel"
                                onSwitchServerClick != null -> "点击切换服务器或管理账号"
                                else -> null
                            }
                            if (subText != null) {
                                Text(
                                    text = subText, style = MaterialTheme.typography.labelSmall,
                                    color = SettingsDeckPalette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (onSwitchServerClick != null) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = "切换服务器",
                                tint = SettingsDeckPalette.TextMuted,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(SettingsDeckPalette.CardBg)
                        .border(1.dp, SettingsDeckPalette.CardBorder, RoundedCornerShape(18.dp)),
                ) {
                    SettingsCategory.entries.forEachIndexed { idx, category ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .arkInteractive(onClick = { onSelectCategory(category) })
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                                    .background(category.accent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(imageVector = category.icon, contentDescription = null, tint = category.accent, modifier = Modifier.size(20.dp))
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = category.label, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                                    fontWeight = FontWeight.SemiBold, color = SettingsDeckPalette.TextPrimary, maxLines = 1,
                                )
                                Text(
                                    text = category.subtitleFor(profile), style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                    color = SettingsDeckPalette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null,
                                tint = SettingsDeckPalette.TextMuted, modifier = Modifier.size(20.dp),
                            )
                        }
                        if (idx < SettingsCategory.entries.lastIndex) {
                            Box(Modifier.fillMaxWidth().padding(start = 66.dp, end = 14.dp).height(1.dp).background(CineArkGlassHighlight))
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .imePadding()
                    .navigationBarsPadding()
                    .verticalScroll(middleScrollState)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                middlePaneBody()
            }
        }
    }
}
