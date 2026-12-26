package app.cineark.tv.feature.details

import app.cineark.tv.core.ui.theme.optimizeCardImageUrl

import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.CineArkScrimHeavy
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.server.LibraryItem
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import app.cineark.tv.feature.main.PersonDetailsState
import app.cineark.tv.feature.library.placeholderColor

private val PersonBioShape = RoundedCornerShape(8.dp)

/**
 * 演职员详情页：
 * 顶部左大名/出生与简介 + 右 136dp 圆形头像；中部 16:9 影视作品横栏；下方「单集」横栏。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PersonDetailsScreen(
    personState: PersonDetailsState?,
    onItemClick: (LibraryItem) -> Unit,
    onChartWorkClick: (ChartWork) -> Unit,
    onBack: () -> Unit,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var showBioOverlay by remember { mutableStateOf(false) }
    ArkBackHandler(enabled = showBioOverlay) { showBioOverlay = false }
    ArkBackHandler(enabled = !showBioOverlay) { onBack() }

    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactMobile = profile.isMobileLayout
    val sideMargin = dimens.pageMarginHorizontal
    val member = personState?.member
    val firstWorkFocus = remember { FocusRequester() }
    val hasServerWorks = !personState?.works.isNullOrEmpty()
    val hasTmdbCredits = !personState?.tmdbCredits.isNullOrEmpty()
    val hasEpisodes = !personState?.episodes.isNullOrEmpty()
    var focusedWorkImage by remember(member?.name) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var ambientColor by remember { mutableStateOf(CineArkPalette.Ambient.PersonDefault) }
    LaunchedEffect(focusedWorkImage) {
        val url = focusedWorkImage
        if (!url.isNullOrBlank()) {
            ImagePaletteExtractor.extractGlowColor(context, url)?.let { ambientColor = it }
        }
    }
    val animatedAmbientState = animateColorAsState(
        targetValue = ambientColor,
        animationSpec = tween(durationMillis = 480),
        label = "personAmbient",
    )

    LaunchedEffect(personState?.loading, hasServerWorks, hasTmdbCredits, hasEpisodes, profile.isTv) {
        if (profile.isTv && personState != null && !personState.loading && (hasServerWorks || hasTmdbCredits || hasEpisodes)) {
            runCatching { firstWorkFocus.requestFocus() }
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .background(ArkBgDeep),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(animatedAmbientState.value.copy(alpha = 0.20f), Color.Transparent),
                            radius = 1100f,
                        ),
                    )
                },
        )
        if (personState == null || member == null) {
            Text(
                text = "未找到演职员信息",
                style = MaterialTheme.typography.titleMedium,
                color = ArkTextSecondary,
                modifier = Modifier.align(Alignment.Center),
            )
            return@Box
        }

        val avatarModel = remember(member.profileUrl) {
            optimizeCardImageUrl(member.profileUrl, 256)
        }
        val subtitleMeta = remember(personState.birthDate, personState.deathDate, personState.birthPlace) {
            buildList {
                val bDate = personState.birthDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                if (bDate != null) {
                    add("${bDate.year} 年 ${bDate.monthValue} 月 ${bDate.dayOfMonth} 日")
                    val end = personState.deathDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                        ?: LocalDate.now()
                    val age = ChronoUnit.YEARS.between(bDate, end).toInt()
                    if (age in 0..150) {
                        add(if (personState.deathDate != null) "享年 $age 岁" else "$age 岁")
                    }
                }
                personState.birthPlace?.takeIf { it.isNotBlank() }?.let { add(it) }
            }.joinToString("  ·  ")
        }

        Column(
            Modifier
                .fillMaxSize()
                .then(if (!profile.isTv) Modifier.horizontalDisplayCutoutPadding().navigationBarsPadding() else Modifier)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 48.dp),
        ) {
            // 顶部信息区：手机竖屏纵向紧凑布局，TV/宽屏左信息右 136dp 圆形头像
            if (isCompactMobile) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = sideMargin, end = sideMargin, top = rememberCompactTopSafePadding(extra = 12.dp), bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(76.dp)
                                .clip(CircleShape)
                                .background(CineArkGlassHighlight),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!avatarModel.isNullOrBlank()) {
                                AsyncImage(
                                    model = avatarModel,
                                    contentDescription = member.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Text(
                                    text = member.name.take(1),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = CineArkTextDim,
                                )
                            }
                        }
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = member.name,
                                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = ArkTextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (subtitleMeta.isNotBlank()) {
                                Text(
                                    text = subtitleMeta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ArkTextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    personState.biography?.takeIf { it.isNotBlank() }?.let { bio ->
                        Text(
                            text = bio,
                            style = MaterialTheme.typography.bodyMedium,
                            color = CineArkTextBody,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(PersonBioShape)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { showBioOverlay = true }
                                .padding(vertical = 4.dp),
                        )
                    }
                }
            } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = sideMargin, end = sideMargin, top = 46.dp, bottom = 26.dp),
                horizontalArrangement = Arrangement.spacedBy(40.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = member.name,
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 36.sp),
                        fontWeight = FontWeight.Medium,
                        color = ArkTextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitleMeta.isNotBlank()) {
                        Text(
                            text = subtitleMeta,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ArkTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    personState.biography?.takeIf { it.isNotBlank() }?.let { bio ->
                        var bioFocused by remember { mutableStateOf(false) }
                        Text(
                            text = bio,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (bioFocused) ArkTextPrimary else CineArkTextBody,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth(0.86f)
                                .clip(PersonBioShape)
                                .background(if (bioFocused) CineArkGlassHighlightStrong else Color.Transparent)
                                .onFocusChanged { bioFocused = it.isFocused || it.hasFocus }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { showBioOverlay = true }
                                .focusable()
                                .padding(horizontal = if (bioFocused) 8.dp else 0.dp, vertical = 4.dp),
                        )
                    }
                }

                Box(
                    Modifier
                        .size(136.dp)
                        .clip(CircleShape)
                        .background(CineArkGlassHighlight),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!avatarModel.isNullOrBlank()) {
                        AsyncImage(
                            model = avatarModel,
                            contentDescription = member.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = member.name.take(1),
                            style = MaterialTheme.typography.displayMedium,
                            fontWeight = FontWeight.Bold,
                            color = CineArkTextDim,
                        )
                    }
                }
            }
            }

            if (personState.loading && !hasServerWorks && !hasEpisodes && !hasTmdbCredits) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = Color.White)
                }
            } else if (!hasServerWorks && !hasEpisodes && !hasTmdbCredits) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "暂无相关影视作品",
                        style = MaterialTheme.typography.titleMedium,
                        color = ArkTextSecondary,
                    )
                }
            } else {
                val personPivotSpec = rememberArkPivotBringIntoViewSpec(
                    pivotOffsetDp = sideMargin,
                    keepWithinBounds = unpinLeftFocus,
                    boundsPaddingDp = sideMargin,
                )
                // 电影与剧集主作品横栏
                if (hasServerWorks) {
                    var worksRowFocused by remember { mutableStateOf(false) }
                    val worksRowContent: @Composable () -> Unit = {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(dimens.landscapeSpacing),
                            contentPadding = PaddingValues(
                                start = sideMargin,
                                end = sideMargin,
                                top = dimens.rowTopPadding,
                                bottom = dimens.rowBottomPadding,
                            ),
                            modifier = Modifier
                                .arkHorizontalKeyThrottle()
                                .onFocusChanged { worksRowFocused = it.hasFocus },
                        ) {
                            itemsIndexed(personState.works, key = { _, it -> it.id }) { idx, work ->
                                PersonWorkCard(
                                    title = work.cardTitleText(),
                                    subtitle = work.cardSubtitleText(),
                                    imageUrl = work.backdropUrl ?: work.imageTag,
                                    played = work.userDataPlayed,
                                    unplayedCount = work.unplayedItemCount,
                                    rating = work.communityRating,
                                    rowFocused = worksRowFocused,
                                    showCardWatchIndicators = showCardWatchIndicators,
                                    showCardRatings = showCardRatings,
                                    cardGlowEnabled = cardGlowEnabled,
                                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                                    focusModifier = if (idx == 0) Modifier.focusRequester(firstWorkFocus) else Modifier,
                                    onFocused = { focusedWorkImage = work.backdropUrl ?: work.imageTag },
                                    onClick = { onItemClick(work) },
                                )
                            }
                        }
                    }
                    if (profile.usePivotScroll) {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides personPivotSpec) { worksRowContent() }
                    } else {
                        worksRowContent()
                    }
                } else if (hasTmdbCredits) {
                    var tmdbRowFocused by remember { mutableStateOf(false) }
                    val tmdbRowContent: @Composable () -> Unit = {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(dimens.landscapeSpacing),
                            contentPadding = PaddingValues(
                                start = sideMargin,
                                end = sideMargin,
                                top = dimens.rowTopPadding,
                                bottom = dimens.rowBottomPadding,
                            ),
                            modifier = Modifier
                                .arkHorizontalKeyThrottle()
                                .onFocusChanged { tmdbRowFocused = it.hasFocus },
                        ) {
                            itemsIndexed(personState.tmdbCredits, key = { _, it -> it.id }) { idx, credit ->
                                PersonWorkCard(
                                    title = credit.title,
                                    subtitle = credit.year?.toString(),
                                    imageUrl = credit.backdropUrl ?: credit.posterUrl,
                                    rating = credit.rating,
                                    rowFocused = tmdbRowFocused,
                                    showCardWatchIndicators = showCardWatchIndicators,
                                    showCardRatings = showCardRatings,
                                    cardGlowEnabled = cardGlowEnabled,
                                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                                    focusModifier = if (idx == 0) Modifier.focusRequester(firstWorkFocus) else Modifier,
                                    onFocused = { focusedWorkImage = credit.backdropUrl ?: credit.posterUrl },
                                    onClick = { onChartWorkClick(credit) },
                                )
                            }
                        }
                    }
                    if (profile.usePivotScroll) {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides personPivotSpec) { tmdbRowContent() }
                    } else {
                        tmdbRowContent()
                    }
                }

                // 「单集」横栏
                if (hasEpisodes) {
                    var epRowFocused by remember { mutableStateOf(false) }
                    Spacer(Modifier.height(if (isCompactMobile) 18.dp else 28.dp))
                    Text(
                        text = "单集",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                        fontWeight = FontWeight.Medium,
                        color = if (epRowFocused || !profile.useFocusZoom) ArkTextPrimary else ArkTextSecondary,
                        modifier = Modifier.padding(start = sideMargin, bottom = 4.dp),
                    )
                    val epRowContent: @Composable () -> Unit = {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(dimens.landscapeSpacing),
                            contentPadding = PaddingValues(
                                start = sideMargin,
                                end = sideMargin,
                                top = dimens.rowTopPadding,
                                bottom = dimens.rowBottomPadding,
                            ),
                            modifier = Modifier
                                .arkHorizontalKeyThrottle()
                                .onFocusChanged { epRowFocused = it.hasFocus },
                        ) {
                            itemsIndexed(personState.episodes, key = { _, it -> it.id }) { idx, ep ->
                                val epLabel = buildString {
                                    ep.seriesName?.takeIf { it.isNotBlank() }?.let { append(it) }
                                    val se = buildString {
                                        ep.parentIndexNumber?.let { append("S$it") }
                                        ep.indexNumber?.let { append("${if (isNotEmpty()) ":" else ""}E$it") }
                                    }
                                    if (se.isNotEmpty()) {
                                        if (isNotEmpty()) append(" · ")
                                        append(se)
                                    }
                                }.ifBlank { ep.name }
                                PersonWorkCard(
                                    title = ep.name,
                                    subtitle = epLabel,
                                    imageUrl = ep.backdropUrl ?: ep.imageTag,
                                    played = ep.userDataPlayed,
                                    unplayedCount = ep.unplayedItemCount,
                                    rating = ep.communityRating,
                                    rowFocused = epRowFocused,
                                    showCardWatchIndicators = showCardWatchIndicators,
                                    showCardRatings = showCardRatings,
                                    cardGlowEnabled = cardGlowEnabled,
                                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                                    focusModifier = if (!hasServerWorks && !hasTmdbCredits && idx == 0) {
                                        Modifier.focusRequester(firstWorkFocus)
                                    } else Modifier,
                                    onFocused = { focusedWorkImage = ep.backdropUrl ?: ep.imageTag },
                                    onClick = { onItemClick(ep) },
                                )
                            }
                        }
                    }
                    if (profile.usePivotScroll) {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides personPivotSpec) { epRowContent() }
                    } else {
                        epRowContent()
                    }
                }
            }
        }

        if (resolveShouldShowPageBackButton(profile) && !showBioOverlay) {
            ArkCompactBackButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = sideMargin, top = 12.dp),
            )
        }

        val bio = personState.biography
        if (showBioOverlay && !bio.isNullOrBlank()) {
            if (isCompactMobile) {
                val compactTopSafe = rememberCompactTopSafePadding(extra = 8.dp)
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(CineArkScrimHeavy)
                        .horizontalDisplayCutoutPadding()
                        .navigationBarsPadding()
                        .padding(start = 20.dp, end = 20.dp, top = compactTopSafe, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (resolveShouldShowPageBackButton(profile)) {
                            ArkCompactBackButton(onClick = { showBioOverlay = false })
                        }
                        Text(
                            text = member.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = ArkTextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = bio,
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                        color = CineArkTextBody,
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                    )
                }
            } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(CineArkScrimHeavy)
                    .padding(horizontal = if (profile.isTv) 120.dp else 56.dp, vertical = if (profile.isTv) 84.dp else 48.dp),
            ) {
                Row(
                    Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(56.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        Text(
                            text = member.name,
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            color = ArkTextPrimary,
                        )
                        Text(
                            text = bio,
                            style = MaterialTheme.typography.titleMedium.copy(lineHeight = 30.sp),
                            color = CineArkTextBody,
                        )
                    }
                    if (!avatarModel.isNullOrBlank()) {
                        AsyncImage(
                            model = avatarModel,
                            contentDescription = member.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(160.dp)
                                .clip(CircleShape),
                        )
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun PersonWorkCard(
    title: String,
    subtitle: String?,
    imageUrl: String?,
    played: Boolean = false,
    unplayedCount: Int? = null,
    rating: Double? = null,
    rowFocused: Boolean = false,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    focusModifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    ArkMediaCard(
        title = title,
        subtitle = subtitle,
        imageUrl = imageUrl,
        aspectRatio = 16f / 9f,
        cardWidth = LocalArkDimens.current.landscapeCardWidth,
        placeholderColor = CardIdleBg,
        optimizeMaxWidth = 640,
        played = played,
        unplayedCount = unplayedCount,
        rating = rating,
        showWatchIndicators = showCardWatchIndicators,
        showRatings = showCardRatings,
        rowFocused = rowFocused,
        alwaysShowCaption = true,
        cardGlowEnabled = cardGlowEnabled,
        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
        focusModifier = focusModifier,
        onFocused = { onFocused() },
        onClick = onClick,
    )
}
