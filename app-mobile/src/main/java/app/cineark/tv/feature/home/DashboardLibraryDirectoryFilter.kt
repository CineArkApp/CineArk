package app.cineark.tv.feature.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkCardHighlight
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.feature.server.MediaLibraryView
import coil3.compose.AsyncImage
import app.cineark.tv.core.ui.theme.CineArkGoldBrush
import app.cineark.tv.core.ui.theme.CineArkBeamBrush
import app.cineark.tv.core.ui.theme.DashboardLibraryTileBrush
import app.cineark.tv.core.ui.theme.ResumePillShape

/** 全屏媒体库目录网格的分类筛选标签（仅在目录数 > 8 且存在多类目时展示）。 */
internal enum class LibraryDirectoryFilter(val label: String) {
    ALL("全部"),
    MOVIES("电影"),
    SERIES("剧集"),
    MUSIC_OTHER("音乐/其它"),
}

internal fun classifyLibraryDirectory(collectionType: String?): LibraryDirectoryFilter =
    when (collectionType?.trim()?.lowercase()) {
        "movies" -> LibraryDirectoryFilter.MOVIES
        "tvshows" -> LibraryDirectoryFilter.SERIES
        else -> LibraryDirectoryFilter.MUSIC_OTHER
    }

internal fun resolveLibraryDirectoryFilters(views: List<MediaLibraryView>): List<LibraryDirectoryFilter> {
    if (views.size <= LIBRARY_FILTER_THRESHOLD) return emptyList()
    val present = views.map { classifyLibraryDirectory(it.collectionType) }.toSet()
    val ordered = listOf(
        LibraryDirectoryFilter.MOVIES,
        LibraryDirectoryFilter.SERIES,
        LibraryDirectoryFilter.MUSIC_OTHER,
    ).filter { it in present }
    return if (ordered.size > 1) listOf(LibraryDirectoryFilter.ALL) + ordered else emptyList()
}

internal fun filterLibraryDirectories(
    views: List<MediaLibraryView>,
    filter: LibraryDirectoryFilter,
): List<MediaLibraryView> =
    if (filter == LibraryDirectoryFilter.ALL) views
    else views.filter { classifyLibraryDirectory(it.collectionType) == filter }


@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun LibraryGridBackButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester,
    downFocusRequester: FocusRequester,
    canFocus: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.07f else 1f,
        animationSpec = LibraryGridButtonScaleSpec,
        label = "libraryGridBackScale",
    )
    Box(
        modifier = Modifier
            .size(40.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .focusRequester(focusRequester)
            .focusProperties {
                this.canFocus = canFocus
                up = FocusRequester.Cancel
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                down = downFocusRequester
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(CircleShape)
            .then(
                if (focused) {
                    Modifier
                        .background(CineArkGoldBrush, CircleShape)
                        .border(1.dp, CineArkGoldLight, CircleShape)
                } else {
                    Modifier
                        .background(CineArkGlassFillStrong, CircleShape)
                        .border(1.dp, CineArkGlassBorder, CircleShape)
                },
            )
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "返回",
            tint = if (focused) ArkFocusText else ArkTextPrimary,
            modifier = Modifier.size(20.dp),
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun LibraryDirectoryFilterPill(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester,
    downFocusRequester: FocusRequester,
    blockLeft: Boolean,
    blockRight: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = LibraryGridButtonScaleSpec,
        label = "libraryGridFilterScale",
    )
    Box(
        modifier = Modifier
            .height(34.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                up = upFocusRequester
                down = downFocusRequester
                if (blockLeft) left = FocusRequester.Cancel
                if (blockRight) right = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(LibraryGridFilterPillShape)
            .then(
                when {
                    focused -> Modifier
                        .background(CineArkGoldBrush, LibraryGridFilterPillShape)
                        .border(1.dp, CineArkGoldLight, LibraryGridFilterPillShape)
                    selected -> Modifier
                        .background(CineArkGlassFillWarm, LibraryGridFilterPillShape)
                        .border(1.dp, CineArkPrimary.copy(alpha = 0.55f), LibraryGridFilterPillShape)
                    else -> Modifier
                        .background(CineArkGlassFill, LibraryGridFilterPillShape)
                        .border(1.dp, CineArkGlassBorder, LibraryGridFilterPillShape)
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
            color = when {
                focused -> ArkFocusText
                selected -> CineArkGoldLight
                else -> ArkTextSecondary
            },
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun LibraryGridRetryButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .height(40.dp)
            .focusRequester(focusRequester)
            .focusProperties {
                up = upFocusRequester
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                down = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(LibraryGridRetryPillShape)
            .then(
                if (focused) {
                    Modifier
                        .background(CineArkGoldBrush, LibraryGridRetryPillShape)
                        .border(1.dp, CineArkGoldLight, LibraryGridRetryPillShape)
                } else {
                    Modifier
                        .background(CineArkGlassHighlight, LibraryGridRetryPillShape)
                        .border(1.dp, CineArkGlassBorder, LibraryGridRetryPillShape)
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Refresh,
            contentDescription = "重试",
            tint = if (focused) ArkFocusText else CineArkGoldLight,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = "重新加载",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (focused) ArkFocusText else ArkTextPrimary,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun FullScreenLibraryCoverCard(
    view: MediaLibraryView,
    gridFocused: Boolean,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    focusScale: Float,
    focusRequester: FocusRequester?,
    onMoveUp: (() -> Unit)?,
    blockDown: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val optimizedUrl = remember(view.imageUrl) {
        optimizeCardImageUrl(view.imageUrl, ArkCardMetrics.LandscapeImageMaxWidth)
    }
    var loadFailed by remember(optimizedUrl) { mutableStateOf(false) }
    val highlighted = focused || (profile.useHoverEffects && hovered)

    Box(
        modifier = modifier
            .zIndex(if (highlighted) 1f else 0f)
            .aspectRatio(2f / 1f)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                if (blockDown) down = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .then(
                if (onMoveUp != null) {
                    Modifier.onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                            onMoveUp()
                            true
                        } else {
                            false
                        }
                    }
                } else {
                    Modifier
                },
            )
            .arkInteractive(
                onClick = onClick,
                interactionSource = interactionSource,
            )
            .arkCardHighlight(
                focused = focused,
                hovered = hovered,
                pressed = pressed,
                scale = focusScale,
                shape = ArkCardShape,
                imageUrl = optimizedUrl,
                enableGlow = cardGlowEnabled,
                enableBreathing = cardBorderBreathingEnabled,
                dimmed = gridFocused && !focused,
            )
            .background(DashboardLibraryTileBrush, ArkCardShape)
            .clip(ArkCardShape),
    ) {
        if (!optimizedUrl.isNullOrBlank() && !loadFailed) {
            AsyncImage(
                model = optimizedUrl,
                contentDescription = view.name,
                contentScale = ContentScale.Crop,
                onSuccess = { success ->
                    ImagePaletteExtractor.cacheFromCoilImageAsync(optimizedUrl, success.result.image)
                },
                onError = { loadFailed = true },
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LibraryGridCardScrimBrush),
            )
        } else {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 14.dp, top = 14.dp)
                    .width(24.dp)
                    .height(2.5.dp)
                    .clip(ResumePillShape)
                    .background(CineArkBeamBrush),
            )
        }

        Text(
            text = view.name,
            style = if (profile.isMobileLayout) {
                MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp)
            } else {
                MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp)
            },
            fontWeight = FontWeight.SemiBold,
            color = if (highlighted) CineArkGoldLight else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
        )

        if (highlighted) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(CineArkPrimary.copy(alpha = 0.85f)),
            )
        }
    }
}
