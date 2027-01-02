package app.cineark.tv.feature.details

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import kotlinx.coroutines.launch
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.arkHorizontalRowEntryContainer
import app.cineark.tv.core.ui.theme.arkHorizontalRowEntryItem
import app.cineark.tv.core.ui.theme.rememberArkHorizontalRowEntryFocus
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.core.ui.theme.trackedFocusRequester
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.state.PersonDetailsState
import coil3.compose.AsyncImage

private val PersonBioShape = RoundedCornerShape(8.dp)

@Composable
internal fun PersonHeaderSection(
    member: CastMember,
    avatarModel: String?,
    subtitleMeta: String,
    biography: String?,
    isCompactMobile: Boolean,
    sideMargin: Dp,
    bioFocusRequester: TrackedFocusRequester? = null,
    onMoveDownToWorks: (() -> Boolean)? = null,
    onOpenBio: () -> Unit,
) {
    if (isCompactMobile) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = sideMargin, end = sideMargin, top = rememberCompactTopSafePadding(extra = 12.dp), bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                PersonAvatarCircle(member.name, avatarModel, sizeDp = 76)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = member.name,
                        style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                        fontWeight = FontWeight.SemiBold, color = ArkTextPrimary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitleMeta.isNotBlank()) {
                        Text(
                            text = subtitleMeta, style = MaterialTheme.typography.bodySmall,
                            color = ArkTextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            biography?.takeIf { it.isNotBlank() }?.let { bio ->
                Text(
                    text = bio, style = MaterialTheme.typography.bodyMedium, color = CineArkTextBody,
                    maxLines = 4, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().clip(PersonBioShape)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onOpenBio)
                        .padding(vertical = 4.dp),
                )
            }
        }
        return
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = sideMargin, end = sideMargin, top = 22.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = member.name,
                style = MaterialTheme.typography.displaySmall.copy(fontSize = 36.sp),
                fontWeight = FontWeight.Medium, color = ArkTextPrimary,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (subtitleMeta.isNotBlank()) {
                Text(
                    text = subtitleMeta, style = MaterialTheme.typography.bodyMedium,
                    color = ArkTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            biography?.takeIf { it.isNotBlank() }?.let { bio ->
                var bioFocused by remember { mutableStateOf(false) }
                Text(
                    text = bio, style = MaterialTheme.typography.bodyMedium,
                    color = if (bioFocused) ArkTextPrimary else CineArkTextBody,
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(0.86f).clip(PersonBioShape)
                        .background(if (bioFocused) CineArkGlassHighlightStrong else Color.Transparent)
                        .trackedFocusRequester(bioFocusRequester)
                        .onFocusChanged { bioFocused = it.isFocused || it.hasFocus }
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && onMoveDownToWorks != null) {
                                onMoveDownToWorks()
                            } else false
                        }
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onOpenBio)
                        .padding(horizontal = if (bioFocused) 8.dp else 0.dp, vertical = 4.dp),
                )
            }
        }
        PersonAvatarCircle(member.name, avatarModel, sizeDp = 128)
    }
}

@Composable
private fun PersonAvatarCircle(name: String, avatarModel: String?, sizeDp: Int) {
    Box(
        Modifier.size(sizeDp.dp).clip(CircleShape).background(CineArkGlassHighlight),
        contentAlignment = Alignment.Center,
    ) {
        if (!avatarModel.isNullOrBlank()) {
            AsyncImage(
                model = avatarModel, contentDescription = name,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = name.take(1),
                style = if (sizeDp >= 120) MaterialTheme.typography.displayMedium else MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold, color = CineArkTextDim,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PersonFilmographySection(
    profile: ArkUiProfile,
    personState: PersonDetailsState,
    isCompactMobile: Boolean,
    sideMargin: Dp,
    firstWorkFocus: FocusRequester,
    worksListState: LazyListState = rememberLazyListState(),
    tmdbListState: LazyListState = rememberLazyListState(),
    episodesListState: LazyListState = rememberLazyListState(),
    workReturnIdx: Int? = null,
    tmdbReturnIdx: Int? = null,
    episodeReturnIdx: Int? = null,
    returnWorkFocus: FocusRequester? = null,
    showCardWatchIndicators: Boolean,
    showCardRatings: Boolean,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    unpinLeftFocus: Boolean,
    onFocusedImage: (String?) -> Unit,
    onFocusedWork: (PersonReturnSection, String) -> Unit = { _, _ -> },
    onFocusedWorkChange: (PersonReturnSection, String, Boolean) -> Unit = { _, _, _ -> },
    onWorkClick: (Int, LibraryItem) -> Unit,
    onChartWorkClick: (Int, ChartWork) -> Unit,
    onEpisodeClick: (Int, LibraryItem) -> Unit,
) {
    val dimens = LocalArkDimens.current
    val hasServerWorks = personState.works.isNotEmpty()
    val hasTmdbCredits = personState.tmdbCredits.isNotEmpty()
    val hasEpisodes = personState.episodes.isNotEmpty()

    if (personState.loading && !hasServerWorks && !hasEpisodes && !hasTmdbCredits) {
        Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White)
        }
        return
    }
    if (!hasServerWorks && !hasEpisodes && !hasTmdbCredits) {
        Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
            Text("暂无相关影视作品", style = MaterialTheme.typography.titleMedium, color = ArkTextSecondary)
        }
        return
    }

    val personPivotSpec = rememberArkPivotBringIntoViewSpec(
        pivotOffsetDp = sideMargin, keepWithinBounds = unpinLeftFocus, boundsPaddingDp = sideMargin,
    )
    if (hasServerWorks) {
        var worksRowFocused by remember { mutableStateOf(false) }
        val worksEntryFocus = rememberArkHorizontalRowEntryFocus(
            listState = worksListState,
            itemCount = personState.works.size,
        )
        Text(
            text = "相关作品", style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
            fontWeight = FontWeight.Medium,
            color = if (worksRowFocused || !profile.useFocusZoom) ArkTextPrimary else ArkTextSecondary,
            modifier = Modifier.padding(start = sideMargin, top = 4.dp, bottom = 0.dp),
        )
        val row: @Composable () -> Unit = {
            LazyRow(
                state = worksListState,
                horizontalArrangement = Arrangement.spacedBy(dimens.landscapeSpacing),
                contentPadding = PaddingValues(start = sideMargin, end = sideMargin, top = dimens.rowTopPadding, bottom = dimens.rowBottomPadding),
                modifier = Modifier
                    .arkHorizontalRowEntryContainer(
                        entryFocus = worksEntryFocus,
                        enabled = profile.isTv,
                        onRowFocusChanged = { worksRowFocused = it },
                    )
                    .arkHorizontalKeyThrottle(),
            ) {
                itemsIndexed(personState.works, key = { _, it -> it.id }) { idx, work ->
                    PersonWorkCard(
                        title = work.cardTitleText(), subtitle = work.cardSubtitleText(),
                        imageUrl = work.backdropUrl ?: work.imageTag, played = work.userDataPlayed,
                        unplayedCount = work.unplayedItemCount, rating = work.communityRating,
                        rowFocused = worksRowFocused, showCardWatchIndicators = showCardWatchIndicators,
                        showCardRatings = showCardRatings, cardGlowEnabled = cardGlowEnabled,
                        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                        modifier = Modifier
                            .arkHorizontalRowEntryItem(worksEntryFocus, idx, attachRequester = true)
                            .then(if (idx == 0) Modifier.focusRequester(firstWorkFocus) else Modifier)
                            .then(if (returnWorkFocus != null && idx == workReturnIdx) Modifier.focusRequester(returnWorkFocus) else Modifier)
                            .onFocusChanged {
                                val nowFocused = it.isFocused || it.hasFocus
                                if (nowFocused) onFocusedWork(PersonReturnSection.WORK, work.id)
                                onFocusedWorkChange(PersonReturnSection.WORK, work.id, nowFocused)
                            },
                        onFocused = { onFocusedImage(work.backdropUrl ?: work.imageTag) },
                        onClick = { onWorkClick(idx, work) },
                    )
                }
            }
        }
        if (profile.usePivotScroll) CompositionLocalProvider(LocalBringIntoViewSpec provides personPivotSpec) { row() } else row()
    } else if (hasTmdbCredits) {
        var tmdbRowFocused by remember { mutableStateOf(false) }
        val tmdbEntryFocus = rememberArkHorizontalRowEntryFocus(
            listState = tmdbListState,
            itemCount = personState.tmdbCredits.size,
        )
        Text(
            text = "相关作品", style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
            fontWeight = FontWeight.Medium,
            color = if (tmdbRowFocused || !profile.useFocusZoom) ArkTextPrimary else ArkTextSecondary,
            modifier = Modifier.padding(start = sideMargin, top = 4.dp, bottom = 0.dp),
        )
        val row: @Composable () -> Unit = {
            LazyRow(
                state = tmdbListState,
                horizontalArrangement = Arrangement.spacedBy(dimens.landscapeSpacing),
                contentPadding = PaddingValues(start = sideMargin, end = sideMargin, top = dimens.rowTopPadding, bottom = dimens.rowBottomPadding),
                modifier = Modifier
                    .arkHorizontalRowEntryContainer(
                        entryFocus = tmdbEntryFocus,
                        enabled = profile.isTv,
                        onRowFocusChanged = { tmdbRowFocused = it },
                    )
                    .arkHorizontalKeyThrottle(),
            ) {
                itemsIndexed(personState.tmdbCredits, key = { _, it -> it.id }) { idx, credit ->
                    PersonWorkCard(
                        title = credit.title, subtitle = credit.year?.toString(),
                        imageUrl = credit.backdropUrl ?: credit.posterUrl, rating = credit.rating,
                        rowFocused = tmdbRowFocused, showCardWatchIndicators = showCardWatchIndicators,
                        showCardRatings = showCardRatings, cardGlowEnabled = cardGlowEnabled,
                        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                        modifier = Modifier
                            .arkHorizontalRowEntryItem(tmdbEntryFocus, idx, attachRequester = true)
                            .then(if (idx == 0) Modifier.focusRequester(firstWorkFocus) else Modifier)
                            .then(if (returnWorkFocus != null && idx == tmdbReturnIdx) Modifier.focusRequester(returnWorkFocus) else Modifier)
                            .onFocusChanged {
                                val nowFocused = it.isFocused || it.hasFocus
                                if (nowFocused) onFocusedWork(PersonReturnSection.TMDB_CREDIT, credit.id)
                                onFocusedWorkChange(PersonReturnSection.TMDB_CREDIT, credit.id, nowFocused)
                            },
                        onFocused = { onFocusedImage(credit.backdropUrl ?: credit.posterUrl) },
                        onClick = { onChartWorkClick(idx, credit) },
                    )
                }
            }
        }
        if (profile.usePivotScroll) CompositionLocalProvider(LocalBringIntoViewSpec provides personPivotSpec) { row() } else row()
    }
    if (hasEpisodes) {
        var epRowFocused by remember { mutableStateOf(false) }
        val epEntryFocus = rememberArkHorizontalRowEntryFocus(
            listState = episodesListState,
            itemCount = personState.episodes.size,
        )
        Spacer(Modifier.height(if (isCompactMobile) 14.dp else 4.dp))
        Text(
            text = "单集", style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
            fontWeight = FontWeight.Medium,
            color = if (epRowFocused || !profile.useFocusZoom) ArkTextPrimary else ArkTextSecondary,
            modifier = Modifier.padding(start = sideMargin, bottom = 0.dp),
        )
        val row: @Composable () -> Unit = {
            LazyRow(
                state = episodesListState,
                horizontalArrangement = Arrangement.spacedBy(dimens.landscapeSpacing),
                contentPadding = PaddingValues(start = sideMargin, end = sideMargin, top = dimens.rowTopPadding, bottom = dimens.rowBottomPadding),
                modifier = Modifier
                    .arkHorizontalRowEntryContainer(
                        entryFocus = epEntryFocus,
                        enabled = profile.isTv,
                        onRowFocusChanged = { epRowFocused = it },
                    )
                    .arkHorizontalKeyThrottle(),
            ) {
                itemsIndexed(personState.episodes, key = { _, it -> it.id }) { idx, ep ->
                    val epLabel = buildString {
                        ep.seriesName?.takeIf { it.isNotBlank() }?.let { append(it) }
                        val se = buildString {
                            ep.parentIndexNumber?.let { append("S$it") }
                            ep.indexNumber?.let { append("${if (isNotEmpty()) ":" else ""}E$it") }
                        }
                        if (se.isNotEmpty()) { if (isNotEmpty()) append(" · "); append(se) }
                    }.ifBlank { ep.name }
                    PersonWorkCard(
                        title = ep.name, subtitle = epLabel, imageUrl = ep.backdropUrl ?: ep.imageTag,
                        played = ep.userDataPlayed, unplayedCount = ep.unplayedItemCount, rating = ep.communityRating,
                        rowFocused = epRowFocused, showCardWatchIndicators = showCardWatchIndicators,
                        showCardRatings = showCardRatings, cardGlowEnabled = cardGlowEnabled,
                        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                        modifier = Modifier
                            .arkHorizontalRowEntryItem(epEntryFocus, idx, attachRequester = true)
                            .then(if (!hasServerWorks && !hasTmdbCredits && idx == 0) Modifier.focusRequester(firstWorkFocus) else Modifier)
                            .then(if (returnWorkFocus != null && idx == episodeReturnIdx) Modifier.focusRequester(returnWorkFocus) else Modifier)
                            .onFocusChanged {
                                val nowFocused = it.isFocused || it.hasFocus
                                if (nowFocused) onFocusedWork(PersonReturnSection.EPISODE, ep.id)
                                onFocusedWorkChange(PersonReturnSection.EPISODE, ep.id, nowFocused)
                            },
                        onFocused = { onFocusedImage(ep.backdropUrl ?: ep.imageTag) },
                        onClick = { onEpisodeClick(idx, ep) },
                    )
                }
            }
        }
        if (profile.usePivotScroll) CompositionLocalProvider(LocalBringIntoViewSpec provides personPivotSpec) { row() } else row()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun PersonBioOverlay(
    profile: ArkUiProfile,
    isCompactMobile: Boolean,
    name: String,
    bio: String,
    avatarModel: String?,
    onDismiss: () -> Unit,
) {
    if (isCompactMobile) {
        val compactTopSafe = rememberCompactTopSafePadding(extra = 8.dp)
        Column(
            Modifier
                .fillMaxSize()
                .background(CineArkScrimSolid.copy(alpha = 0.98f))
                .horizontalDisplayCutoutPadding()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = compactTopSafe, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (resolveShouldShowPageBackButton(profile)) ArkCompactBackButton(onClick = onDismiss)
                Text(
                    text = name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = bio, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                color = CineArkTextBody, modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            )
        }
        return
    }
    val bioScrollState = rememberScrollState()
    val stepPx = with(LocalDensity.current) { 120.dp.roundToPx() }
    val scope = rememberCoroutineScope()
    val overlayFocus = remember { FocusRequester() }
    LaunchedEffect(name, bio) {
        for (attempt in 0 until 8) {
            withFrameNanos { }
            if (runCatching { overlayFocus.requestFocus() }.isSuccess) break
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(CineArkScrimSolid.copy(alpha = 0.98f))
            .focusRequester(overlayFocus)
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionDown -> {
                        scope.launch { bioScrollState.animateScrollTo((bioScrollState.value + stepPx).coerceAtMost(bioScrollState.maxValue)) }
                        true
                    }
                    Key.DirectionUp -> {
                        scope.launch { bioScrollState.animateScrollTo((bioScrollState.value - stepPx).coerceAtLeast(0)) }
                        true
                    }
                    else -> false
                }
            }
            .padding(horizontal = if (profile.isTv) 120.dp else 56.dp, vertical = if (profile.isTv) 84.dp else 48.dp),
    ) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(56.dp), verticalAlignment = Alignment.Top) {
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(bioScrollState),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Text(text = name, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = ArkTextPrimary)
                Text(text = bio, style = MaterialTheme.typography.titleMedium.copy(lineHeight = 30.sp), color = CineArkTextBody)
            }
            if (!avatarModel.isNullOrBlank()) {
                AsyncImage(
                    model = avatarModel, contentDescription = name,
                    contentScale = ContentScale.Crop, modifier = Modifier.size(160.dp).clip(CircleShape),
                )
            }
        }
    }
}

@Composable
internal fun PersonWorkCard(
    title: String,
    subtitle: String?,
    imageUrl: String?,
    modifier: Modifier = Modifier,
    played: Boolean = false,
    unplayedCount: Int? = null,
    rating: Double? = null,
    rowFocused: Boolean = false,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    ArkMediaCard(
        title = title, subtitle = subtitle, imageUrl = imageUrl, aspectRatio = 16f / 9f,
        cardWidth = LocalArkDimens.current.landscapeCardWidth, placeholderColor = CardIdleBg,
        optimizeMaxWidth = 640, played = played, unplayedCount = unplayedCount, rating = rating,
        showWatchIndicators = showCardWatchIndicators, showRatings = showCardRatings,
        rowFocused = rowFocused, alwaysShowCaption = true,
        cardGlowEnabled = cardGlowEnabled, cardBorderBreathingEnabled = cardBorderBreathingEnabled,
        focusModifier = modifier, onFocused = { onFocused() }, onClick = onClick,
    )
}
