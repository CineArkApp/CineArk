package app.cineark.tv.feature.settings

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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
                - FFmpeg libavformat/libavcodec/libavutil spdif muxer (LGPL-2.1+)
                - libass / ass-media / ass-kt (MIT / ISC / LGPL-2.1+ / FTL)
                - ExoPlayer HDR Utils / libdovi (MIT)
                - Jetpack Compose / Kotlin / Room / OkHttp / Coil / ZXing (Apache License 2.0)
                - com.android.tools:desugar_jdk_libs (GPL-2.0 with Classpath Exception)

                无法读取本地 THIRD_PARTY_NOTICES.txt，请参阅代码仓库根目录 LICENSE 与 THIRD_PARTY_LICENSES.md。
                """.trimIndent()
            }
        }
    }

    val licenseProfile = LocalArkUiProfile.current
    val stepPx = with(LocalDensity.current) { 90.dp.roundToPx() }
    val pagePx = with(LocalDensity.current) { 180.dp.roundToPx() }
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
                                    scrollState.animateScrollTo((scrollState.value + stepPx).coerceAtMost(scrollState.maxValue))
                                }
                                true
                            } else {
                                false
                            }
                        }
                        Key.DirectionUp -> {
                            if (scrollState.value > 0) {
                                scope.launch {
                                    scrollState.animateScrollTo((scrollState.value - stepPx).coerceAtLeast(0))
                                }
                            }
                            true
                        }
                        Key.PageDown -> {
                            scope.launch {
                                scrollState.animateScrollTo((scrollState.value + pagePx).coerceAtMost(scrollState.maxValue))
                            }
                            true
                        }
                        Key.PageUp -> {
                            scope.launch {
                                scrollState.animateScrollTo((scrollState.value - pagePx).coerceAtLeast(0))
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
