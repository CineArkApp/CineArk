package app.cineark.tv.feature.details

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.core.ui.theme.rememberOverlayReturnFocusGate
import app.cineark.tv.core.ui.theme.rememberTrackedFocusRequester
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.state.PersonDetailsState
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 演职员详情页：
 * 顶部左大名/出生与简介 + 右 136dp 圆形头像；中部 16:9 影视作品横栏；下方「单集」横栏。
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
fun PersonDetailsScreen(
    personState: PersonDetailsState?,
    onItemClick: (LibraryItem) -> Unit,
    onChartWorkClick: (ChartWork) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    returnFocus: PersonReturnFocus? = null,
    onSaveReturnFocus: ((PersonReturnFocus) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
) {
    var showBioOverlay by remember { mutableStateOf(false) }
    var hadBioOverlay by remember { mutableStateOf(false) }
    ArkBackHandler(enabled = showBioOverlay) { showBioOverlay = false }
    ArkBackHandler(enabled = !showBioOverlay) { onBack() }

    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactMobile = false
    val sideMargin = dimens.pageMarginHorizontal
    val member = personState?.member
    val scrollState = rememberScrollState()
    val restoreTolerancePx = with(LocalDensity.current) { 12.dp.roundToPx() }
    val worksListState = rememberLazyListState()
    val tmdbListState = rememberLazyListState()
    val episodesListState = rememberLazyListState()
    val bioButtonFocus = rememberTrackedFocusRequester()
    val firstWorkFocus = remember { FocusRequester() }
    val returnWorkFocus = remember { FocusRequester() }
    val bioReturnGate = rememberOverlayReturnFocusGate(isOverlayOpen = showBioOverlay) { bioButtonFocus }
    var activeReturnFocus by remember(member?.name) { mutableStateOf(returnFocus) }
    LaunchedEffect(returnFocus) {
        if (returnFocus != null) activeReturnFocus = returnFocus
    }
    var focusedWorkTarget by remember(member?.name) { mutableStateOf<Pair<PersonReturnSection, String>?>(null) }
    val latestFocusedWorkTarget by rememberUpdatedState(focusedWorkTarget)
    var screenHasFocus by remember { mutableStateOf(false) }
    val latestScreenHasFocus by rememberUpdatedState(screenHasFocus)
    var restoringReturnFocus by remember(member?.name, returnFocus) { mutableStateOf(returnFocus != null) }
    val hasPrimaryWorksRow = !personState?.works.isNullOrEmpty() || !personState?.tmdbCredits.isNullOrEmpty()
    val isTopRowOrHeaderFocused = focusedWorkTarget?.first.let { sec ->
        sec == null || sec != PersonReturnSection.EPISODE || !hasPrimaryWorksRow
    }
    val verticalKeepInBoundsSpec = rememberArkPivotBringIntoViewSpec(
        pivotOffsetDp = 48.dp,
        keepWithinBounds = true,
        boundsPaddingDp = 24.dp,
        endBoundsPaddingDp = 120.dp,
        enabled = { !showBioOverlay && !restoringReturnFocus },
    )
    LaunchedEffect(isTopRowOrHeaderFocused, showBioOverlay, restoringReturnFocus) {
        if (isTopRowOrHeaderFocused && !showBioOverlay && !restoringReturnFocus && scrollState.value > 0) {
            delay(40)
            if (isTopRowOrHeaderFocused && !showBioOverlay && !restoringReturnFocus && scrollState.value > 0) {
                scrollState.animateScrollTo(0)
            }
        }
    }
    val hasAnyWork = !personState?.works.isNullOrEmpty() ||
        !personState?.tmdbCredits.isNullOrEmpty() ||
        !personState?.episodes.isNullOrEmpty()
    val workReturnIdx = remember(activeReturnFocus, personState?.works) {
        val rf = activeReturnFocus?.takeIf { it.section == PersonReturnSection.WORK } ?: return@remember null
        val list = personState?.works.orEmpty()
        if (list.isEmpty()) return@remember null
        list.indexOfFirst { it.id == rf.itemKey }.takeIf { it >= 0 } ?: rf.fallbackIndex.coerceIn(0, list.lastIndex)
    }
    val tmdbReturnIdx = remember(activeReturnFocus, personState?.tmdbCredits) {
        val rf = activeReturnFocus?.takeIf { it.section == PersonReturnSection.TMDB_CREDIT } ?: return@remember null
        val list = personState?.tmdbCredits.orEmpty()
        if (list.isEmpty()) return@remember null
        list.indexOfFirst { it.id == rf.itemKey }.takeIf { it >= 0 } ?: rf.fallbackIndex.coerceIn(0, list.lastIndex)
    }
    val episodeReturnIdx = remember(activeReturnFocus, personState?.episodes) {
        val rf = activeReturnFocus?.takeIf { it.section == PersonReturnSection.EPISODE } ?: return@remember null
        val list = personState?.episodes.orEmpty()
        if (list.isEmpty()) return@remember null
        list.indexOfFirst { it.id == rf.itemKey }.takeIf { it >= 0 } ?: rf.fallbackIndex.coerceIn(0, list.lastIndex)
    }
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

    LaunchedEffect(showBioOverlay, profile.isTv) {
        if (showBioOverlay) {
            hadBioOverlay = true
        } else if (hadBioOverlay && profile.isTv) {
            val returnEpoch = bioReturnGate.currentEpoch()
            hadBioOverlay = false
            try {
                withFrameNanos { }
                if (runCatching { bioButtonFocus.requester.requestFocus() }.isFailure) {
                    bioReturnGate.disarmReturn(returnEpoch)
                    runCatching { firstWorkFocus.requestFocus() }
                }
            } finally {
                bioReturnGate.disarmReturn(returnEpoch)
            }
        }
    }

    var initialWorkFocusHandled by remember(member?.name) { mutableStateOf(false) }
    val hasBiography = !personState?.biography.isNullOrBlank()
    LaunchedEffect(member?.name, personState?.loading, hasAnyWork, hasBiography, profile.isTv, returnFocus == null) {
        if (personState == null || personState.loading || returnFocus != null || initialWorkFocusHandled) return@LaunchedEffect
        restoringReturnFocus = false
        scrollState.scrollTo(0)
        if (!profile.isTv) {
            initialWorkFocusHandled = true
            return@LaunchedEffect
        }
        val targetReq = when {
            hasAnyWork -> firstWorkFocus
            hasBiography -> bioButtonFocus.requester
            else -> null
        }
        if (targetReq == null) {
            initialWorkFocusHandled = true
            return@LaunchedEffect
        }
        var landed = false
        for (attempt in 0 until 12) {
            withFrameNanos { }
            if (latestScreenHasFocus) {
                landed = true
                break
            }
            val ok = runCatching { targetReq.requestFocus() }.isSuccess
            withFrameNanos { }
            if (ok && latestScreenHasFocus) {
                landed = true
                break
            }
            if (attempt >= 4) delay(16)
        }
        if (landed) {
            initialWorkFocusHandled = true
            withFrameNanos { }
            if (scrollState.value > 0) scrollState.scrollTo(0)
        }
    }

    LaunchedEffect(
        member?.name,
        personState?.loading,
        hasAnyWork,
        profile.isTv,
        returnFocus,
        personState?.works?.size,
        personState?.tmdbCredits?.size,
        personState?.episodes?.size,
    ) {
        if (personState == null || personState.loading) return@LaunchedEffect
        val pending = returnFocus ?: return@LaunchedEffect
        restoringReturnFocus = true
        try {
            if (!profile.isTv) {
                if (pending.scrollY > 0) {
                    withFrameNanos { }
                    scrollState.scrollTo(pending.scrollY.coerceIn(0, scrollState.maxValue))
                }
                initialWorkFocusHandled = true
                onReturnFocusConsumed?.invoke()
                return@LaunchedEffect
            }
            withFrameNanos { }
            if (pending.scrollY > 0) {
                for (waitFrame in 0 until 12) {
                    if (scrollState.maxValue >= (pending.scrollY - restoreTolerancePx).coerceAtLeast(0)) break
                    withFrameNanos { }
                }
                scrollState.scrollTo(pending.scrollY.coerceIn(0, scrollState.maxValue))
                withFrameNanos { }
            }
            val (targetListState, targetIdx, desiredKey) = when (pending.section) {
                PersonReturnSection.WORK -> {
                    val idx = workReturnIdx
                    Triple(worksListState, idx, idx?.let { personState.works.getOrNull(it)?.id })
                }
                PersonReturnSection.TMDB_CREDIT -> {
                    val idx = tmdbReturnIdx
                    Triple(tmdbListState, idx, idx?.let { personState.tmdbCredits.getOrNull(it)?.id })
                }
                PersonReturnSection.EPISODE -> {
                    val idx = episodeReturnIdx
                    Triple(episodesListState, idx, idx?.let { personState.episodes.getOrNull(it)?.id })
                }
            }
            var landed = false
            if (targetIdx != null && desiredKey != null) {
                for (attempt in 0 until 32) {
                    if (pending.scrollY > 0) {
                        val targetY = pending.scrollY.coerceIn(0, scrollState.maxValue)
                        if (scrollState.value != targetY) {
                            scrollState.scrollTo(targetY)
                            withFrameNanos { }
                        }
                    }
                    if (targetListState.layoutInfo.visibleItemsInfo.none { it.index == targetIdx }) {
                        targetListState.scrollToItem(targetIdx)
                        withFrameNanos { }
                        continue
                    }
                    if (attempt == 3 || attempt == 10) {
                        targetListState.scrollToItem(targetIdx)
                        withFrameNanos { }
                    }
                    val ok = runCatching { returnWorkFocus.requestFocus() }.isSuccess
                    withFrameNanos { }
                    if (ok && latestFocusedWorkTarget == (pending.section to desiredKey)) {
                        withFrameNanos { }
                        if (latestFocusedWorkTarget == (pending.section to desiredKey)) {
                            landed = true
                            break
                        }
                    }
                    if (attempt >= 12) delay(16)
                }
            }
            if (landed && pending.scrollY > 0) {
                withFrameNanos { }
                scrollState.scrollTo(pending.scrollY.coerceIn(0, scrollState.maxValue))
            }
            if (!landed) {
                when {
                    hasAnyWork -> runCatching { firstWorkFocus.requestFocus() }
                    hasBiography -> runCatching { bioButtonFocus.requester.requestFocus() }
                }
            }
            initialWorkFocusHandled = true
            onReturnFocusConsumed?.invoke()
        } finally {
            restoringReturnFocus = false
        }
    }

    Box(modifier.fillMaxSize().background(ArkBgDeep)) {
        Box(
            Modifier.fillMaxSize().drawBehind {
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

        val avatarModel = remember(member.profileUrl) { optimizeCardImageUrl(member.profileUrl, 256) }
        val subtitleMeta = remember(personState.birthDate, personState.deathDate, personState.birthPlace) {
            buildList {
                val bDate = personState.birthDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                if (bDate != null) {
                    add("${bDate.year} 年 ${bDate.monthValue} 月 ${bDate.dayOfMonth} 日")
                    val end = personState.deathDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
                    val age = ChronoUnit.YEARS.between(bDate, end).toInt()
                    if (age in 0..150) add(if (personState.deathDate != null) "享年 $age 岁" else "$age 岁")
                }
                personState.birthPlace?.takeIf { it.isNotBlank() }?.let { add(it) }
            }.joinToString("  ·  ")
        }

        CompositionLocalProvider(LocalBringIntoViewSpec provides verticalKeepInBoundsSpec) {
            Column(
                Modifier
                    .fillMaxSize()
                    .onFocusChanged { screenHasFocus = it.hasFocus }
                    .focusProperties {
                        enter = { bioReturnGate.resolveEnter(showBioOverlay) }
                    }
                    .focusGroup()
                    .then(if (!profile.isTv) Modifier.horizontalDisplayCutoutPadding().navigationBarsPadding() else Modifier)
                    .verticalScroll(scrollState)
                    .padding(bottom = 120.dp),
            ) {
                PersonHeaderSection(
                    member = member, avatarModel = avatarModel, subtitleMeta = subtitleMeta,
                    biography = personState.biography, isCompactMobile = isCompactMobile,
                    sideMargin = sideMargin, bioFocusRequester = bioButtonFocus,
                    onMoveDownToWorks = if (hasAnyWork) {
                        { runCatching { firstWorkFocus.requestFocus() }.isSuccess }
                    } else null,
                    onOpenBio = { showBioOverlay = true },
                )
                PersonFilmographySection(
                    profile = profile, personState = personState, isCompactMobile = isCompactMobile,
                    sideMargin = sideMargin, firstWorkFocus = firstWorkFocus,
                    worksListState = worksListState, tmdbListState = tmdbListState, episodesListState = episodesListState,
                    workReturnIdx = workReturnIdx, tmdbReturnIdx = tmdbReturnIdx, episodeReturnIdx = episodeReturnIdx,
                    returnWorkFocus = returnWorkFocus,
                    showCardWatchIndicators = showCardWatchIndicators, showCardRatings = showCardRatings,
                    cardGlowEnabled = cardGlowEnabled, cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    unpinLeftFocus = unpinLeftFocus,
                    onFocusedImage = { focusedWorkImage = it },
                    onFocusedWorkChange = { sec, key, nowFocused ->
                        val pair = sec to key
                        if (nowFocused) focusedWorkTarget = pair
                        else if (focusedWorkTarget == pair) focusedWorkTarget = null
                    },
                    onWorkClick = { idx, work ->
                        onSaveReturnFocus?.invoke(PersonReturnFocus(PersonReturnSection.WORK, work.id, idx, scrollState.value))
                        onItemClick(work)
                    },
                    onChartWorkClick = { idx, credit ->
                        onSaveReturnFocus?.invoke(PersonReturnFocus(PersonReturnSection.TMDB_CREDIT, credit.id, idx, scrollState.value))
                        onChartWorkClick(credit)
                    },
                    onEpisodeClick = { idx, ep ->
                        onSaveReturnFocus?.invoke(PersonReturnFocus(PersonReturnSection.EPISODE, ep.id, idx, scrollState.value))
                        onItemClick(ep)
                    },
                )
            }
        }

        if (resolveShouldShowPageBackButton(profile) && !showBioOverlay) {
            ArkCompactBackButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.TopStart).padding(start = sideMargin, top = 12.dp),
            )
        }

        val bio = personState.biography
        if (showBioOverlay && !bio.isNullOrBlank()) {
            PersonBioOverlay(
                profile = profile, isCompactMobile = isCompactMobile, name = member.name,
                bio = bio, avatarModel = avatarModel, onDismiss = { showBioOverlay = false },
            )
        }
    }
}
