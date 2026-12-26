package app.cineark.tv.feature.details

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.state.PersonDetailsState
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 演职员详情页：
 * 顶部左大名/出生与简介 + 右 136dp 圆形头像；中部 16:9 影视作品横栏；下方「单集」横栏。
 */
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
    val hasAnyWork = !personState?.works.isNullOrEmpty() ||
        !personState?.tmdbCredits.isNullOrEmpty() ||
        !personState?.episodes.isNullOrEmpty()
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

    LaunchedEffect(personState?.loading, hasAnyWork, profile.isTv) {
        if (profile.isTv && personState != null && !personState.loading && hasAnyWork) {
            runCatching { firstWorkFocus.requestFocus() }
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

        Column(
            Modifier
                .fillMaxSize()
                .then(if (!profile.isTv) Modifier.horizontalDisplayCutoutPadding().navigationBarsPadding() else Modifier)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 48.dp),
        ) {
            PersonHeaderSection(
                member = member, avatarModel = avatarModel, subtitleMeta = subtitleMeta,
                biography = personState.biography, isCompactMobile = isCompactMobile,
                sideMargin = sideMargin, onOpenBio = { showBioOverlay = true },
            )
            PersonFilmographySection(
                profile = profile, personState = personState, isCompactMobile = isCompactMobile,
                sideMargin = sideMargin, firstWorkFocus = firstWorkFocus,
                showCardWatchIndicators = showCardWatchIndicators, showCardRatings = showCardRatings,
                cardGlowEnabled = cardGlowEnabled, cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                unpinLeftFocus = unpinLeftFocus,
                onFocusedImage = { focusedWorkImage = it },
                onItemClick = onItemClick, onChartWorkClick = onChartWorkClick,
            )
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
