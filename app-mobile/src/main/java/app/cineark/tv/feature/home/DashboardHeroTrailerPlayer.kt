package app.cineark.tv.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkTextBody
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import app.cineark.tv.feature.details.RatingBadgeModel
import app.cineark.tv.feature.player.SessionCallRegistry
import app.cineark.tv.feature.player.buildSessionTrackedHttpDataSourceFactory
import app.cineark.tv.feature.player.createStreamingHttpClient


@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun rememberHeroTrailerPlayer(
    heroId: String?,
    collectedTrailer: String?,
    allowAutoTrailer: Boolean,
    effectiveHeroVisible: Boolean,
    lifecycleStarted: Boolean,
    heroTrailerAuthUrl: String?,
    heroTrailerAuthHeaders: Map<String, String>,
    onTrailerError: (String) -> Unit,
    trailerAudioEnabled: Boolean = false,
    initialDelayMs: Long = 350L,
): Pair<ExoPlayer?, Boolean> {
    val context = LocalContext.current
    val latestOnTrailerError by rememberUpdatedState(onTrailerError)
    val latestTrailerAudioEnabled by rememberUpdatedState(trailerAudioEnabled)
    val latestEffectiveHeroVisible by rememberUpdatedState(effectiveHeroVisible)
    var trailerActive by remember(heroId, collectedTrailer, allowAutoTrailer) { mutableStateOf(false) }
    var activeTrailerPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var trailerReady by remember(heroId, collectedTrailer, trailerActive, activeTrailerPlayer) { mutableStateOf(false) }
    LaunchedEffect(effectiveHeroVisible, lifecycleStarted, heroId, collectedTrailer, allowAutoTrailer, initialDelayMs) {
        if (!lifecycleStarted) {
            trailerActive = false
        } else if (allowAutoTrailer && effectiveHeroVisible && !collectedTrailer.isNullOrBlank()) {
            delay(initialDelayMs)
            trailerActive = true
        } else {
            delay(360)
            trailerActive = false
        }
    }
    val fallbackHttpClientLazy = remember { lazy(LazyThreadSafetyMode.NONE) { okhttp3.OkHttpClient() } }
    DisposableEffect(heroId, collectedTrailer, trailerActive, heroTrailerAuthUrl, heroTrailerAuthHeaders) {
        if (collectedTrailer.isNullOrBlank() || !trailerActive) {
            activeTrailerPlayer = null
            trailerReady = false
            return@DisposableEffect onDispose {}
        }
        val callRegistry = SessionCallRegistry()
        val player = runCatching {
            val baseHttp = (context.applicationContext as? app.cineark.tv.app.CineArkApplication)?.graph?.httpClient
                ?: fallbackHttpClientLazy.value
            val trailerHttp = createStreamingHttpClient(
                baseClient = baseHttp,
                primaryUrl = heroTrailerAuthUrl,
                primaryHostHeaders = heroTrailerAuthHeaders,
            )
            val httpFactory = buildSessionTrackedHttpDataSourceFactory(
                streamingClient = trailerHttp,
                userAgent = "CineArk/${BuildConfig.VERSION_NAME}",
                sessionCallRegistry = callRegistry,
            )
            val audioAttrs = androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                .build()
            ExoPlayer.Builder(context)
                .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(httpFactory))
                .setAudioAttributes(audioAttrs, false)
                .build()
                .apply {
                    volume = if (latestTrailerAudioEnabled) 1f else 0f
                    repeatMode = Player.REPEAT_MODE_ONE
                    addListener(object : Player.Listener {
                        override fun onRenderedFirstFrame() {
                            trailerReady = true
                        }
                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                            app.cineark.tv.feature.player.PlayerDiagnosticLogger.w(
                                app.cineark.tv.feature.player.PlayerDiagnosticLogger.TAG_PLAYER,
                                "hero_trailer_error code=${error.errorCodeName} (${error.errorCode})",
                                error,
                            )
                            trailerReady = false
                            latestOnTrailerError(collectedTrailer)
                        }
                    })
                    setMediaItem(MediaItem.fromUri(collectedTrailer))
                    prepare()
                    playWhenReady = latestEffectiveHeroVisible
                }
        }.getOrNull()
        if (player != null) {
            activeTrailerPlayer = player
        } else {
            callRegistry.cancelAll()
            activeTrailerPlayer = null
        }
        onDispose {
            activeTrailerPlayer = null
            trailerReady = false
            callRegistry.cancelAll()
            runCatching { player?.release() }
        }
    }
    LaunchedEffect(activeTrailerPlayer, effectiveHeroVisible) {
        activeTrailerPlayer?.let { p ->
            runCatching { p.playWhenReady = effectiveHeroVisible }
        }
    }
    LaunchedEffect(activeTrailerPlayer, trailerAudioEnabled) {
        activeTrailerPlayer?.let { p ->
            runCatching { p.volume = if (trailerAudioEnabled) 1f else 0f }
        }
    }
    return activeTrailerPlayer to trailerReady
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun DashboardHeroTrailerView(
    player: ExoPlayer,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        factory = { ctx ->
            runCatching {
                android.view.LayoutInflater.from(ctx)
                    .inflate(
                        app.cineark.tv.R.layout.hero_trailer_player_view,
                        android.widget.FrameLayout(ctx),
                        false,
                    ) as PlayerView
            }.getOrElse {
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                }
            }.apply {
                layoutParams = android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
        },
        update = { view ->
            if (view.player !== player) view.player = player
        },
        onRelease = { view ->
            view.player = null
        },
        modifier = modifier,
    )
}

/** 每日推荐首屏底部轻量引导动画：轻缓浮动向下箭头 + 低调文案。 */
@Composable
internal fun HeroScrollDownCue(
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!visible) return
    val offsetY = remember { Animatable(0f) }
    val pulseAlpha = remember { Animatable(0.45f) }
    LaunchedEffect(visible) {
        launch {
            offsetY.animateTo(
                targetValue = 4f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            )
        }
        launch {
            pulseAlpha.animateTo(
                targetValue = 0.92f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            )
        }
    }
    Column(
        modifier = modifier.graphicsLayer {
            translationY = offsetY.value * density
            alpha = pulseAlpha.value
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        Text(
            text = "向下浏览媒体库",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp),
            color = CineArkTextBody.copy(alpha = 0.82f),
            maxLines = 1,
        )
        Icon(
            imageVector = Icons.Filled.KeyboardArrowDown,
            contentDescription = "向下浏览媒体库",
            tint = CineArkGoldLight.copy(alpha = 0.90f),
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 窄屏给评分独立的横向空间，切片时由外层 key 重置滚动位置。 */
@Composable
internal fun HeroFacts(summary: String, badges: List<RatingBadgeModel>, compact: Boolean) {
    val summaryText: @Composable (Modifier) -> Unit = { modifier ->
        Text(
            text = summary,
            modifier = modifier,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
            color = CineArkTextBody,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    val ratings: @Composable () -> Unit = {
        badges.forEach { badge ->
            HeroRatingPill(badge.source, badge.scoreText, badge.accentColor, badge.contentColor)
        }
    }
    if (compact) {
        summaryText(Modifier.fillMaxWidth())
        if (badges.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) { ratings() }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            summaryText(Modifier.weight(1f, fill = false))
            ratings()
        }
    }
}

@Composable
internal fun HeroRatingPill(label: String, score: String, bg: Color, fg: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .clip(HeroRatingPillShape)
                .background(bg)
                .padding(horizontal = 5.dp, vertical = 1.5.dp),
        ) {
            Text(
                text = label,
                maxLines = 1,
                softWrap = false,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 12.sp),
                fontWeight = FontWeight.Bold,
                color = fg,
            )
        }
        Text(
            text = score,
            maxLines = 1,
            softWrap = false,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
            fontWeight = FontWeight.SemiBold,
            color = ArkTextPrimary,
        )
    }
}
