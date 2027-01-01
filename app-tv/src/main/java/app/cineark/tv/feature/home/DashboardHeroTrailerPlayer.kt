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
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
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
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.ResumePillShape
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import app.cineark.tv.feature.details.RatingBadgeModel
import app.cineark.tv.feature.player.SessionCallRegistry
import app.cineark.tv.feature.player.buildSessionTrackedHttpDataSourceFactory
import app.cineark.tv.feature.player.createStreamingHttpClient


@Stable
internal data class HeroTrailerPlaybackState(
    val player: ExoPlayer?,
    val ready: Boolean,
    val currentIndex: Int = 0,
    val totalCount: Int = 0,
)

internal const val TRAILER_IMMERSIVE_IDLE_DELAY_MS = 9_000L

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun rememberHeroTrailerPlayer(
    heroId: String?,
    collectedTrailers: List<String>,
    allowAutoTrailer: Boolean,
    effectiveHeroVisible: Boolean,
    lifecycleStarted: Boolean,
    heroTrailerAuthUrl: String?,
    heroTrailerAuthHeaders: Map<String, String>,
    onTrailerError: (String) -> Unit,
    trailerAudioEnabled: Boolean = false,
    initialDelayMs: Long = 350L,
): HeroTrailerPlaybackState {
    val context = LocalContext.current
    val normalizedTrailers = remember(collectedTrailers) {
        collectedTrailers.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
    val hasTrailers = normalizedTrailers.isNotEmpty()
    val latestTrailers by rememberUpdatedState(normalizedTrailers)
    val latestOnTrailerError by rememberUpdatedState(onTrailerError)
    val latestTrailerAudioEnabled by rememberUpdatedState(trailerAudioEnabled)
    var trailerActive by remember(heroId, hasTrailers, allowAutoTrailer) { mutableStateOf(false) }
    var trailerReady by remember(heroId, hasTrailers, trailerActive) { mutableStateOf(false) }
    var currentIndex by remember(heroId, hasTrailers, trailerActive) { mutableIntStateOf(0) }
    var totalCount by remember(heroId, hasTrailers, trailerActive) { mutableIntStateOf(normalizedTrailers.size) }
    LaunchedEffect(effectiveHeroVisible, lifecycleStarted, heroId, hasTrailers, allowAutoTrailer, initialDelayMs) {
        if (!lifecycleStarted || !hasTrailers) {
            trailerActive = false
        } else if (allowAutoTrailer && effectiveHeroVisible) {
            delay(initialDelayMs)
            trailerActive = true
        } else {
            delay(360)
            trailerActive = false
        }
    }
    val latestEffectiveHeroVisible by rememberUpdatedState(effectiveHeroVisible)
    val fallbackHttpClientLazy = remember { lazy(LazyThreadSafetyMode.NONE) { okhttp3.OkHttpClient() } }
    var activeTrailerSession by remember {
        mutableStateOf<Triple<ExoPlayer, SessionCallRegistry, androidx.media3.exoplayer.trackselection.DefaultTrackSelector?>?>(null)
    }
    DisposableEffect(heroId, hasTrailers, trailerActive, heroTrailerAuthUrl, heroTrailerAuthHeaders) {
        if (!hasTrailers || !trailerActive) {
            activeTrailerSession = null
            trailerReady = false
            return@DisposableEffect onDispose {}
        }
        val initialUrls = latestTrailers
        val callRegistry = SessionCallRegistry()
        val player = runCatching {
            val baseHttp = (context.applicationContext as? app.cineark.tv.app.CineArkApplication)?.graph?.httpClient
                ?: fallbackHttpClientLazy.value
            val trailerHttp = createStreamingHttpClient(
                baseClient = baseHttp,
                primaryUrl = heroTrailerAuthUrl,
                primaryHostHeaders = heroTrailerAuthHeaders,
                serverOriginUrl = heroTrailerAuthUrl,
                serverAuthHeaders = heroTrailerAuthHeaders,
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
            val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    /* minBufferMs = */ 2_500,
                    /* maxBufferMs = */ 15_000,
                    /* bufferForPlaybackMs = */ 1_200,
                    /* bufferForPlaybackAfterRebufferMs = */ 2_000,
                )
                .setPrioritizeTimeOverSizeThresholds(false)
                .build()
            val trackSelector = androidx.media3.exoplayer.trackselection.DefaultTrackSelector(context).apply {
                parameters = buildUponParameters()
                    .setMaxVideoSize(1920, 1080)
                    .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, !latestTrailerAudioEnabled)
                    .build()
            }
            val renderersFactory = androidx.media3.exoplayer.DefaultRenderersFactory(context)
                .setEnableDecoderFallback(true)
            ExoPlayer.Builder(context, renderersFactory)
                .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(httpFactory))
                .setTrackSelector(trackSelector)
                .setLoadControl(loadControl)
                .setAudioAttributes(audioAttrs, latestTrailerAudioEnabled)
                .build()
                .apply {
                    volume = if (latestTrailerAudioEnabled) 1f else 0f
                    repeatMode = Player.REPEAT_MODE_ALL
                    addListener(object : Player.Listener {
                        override fun onRenderedFirstFrame() {
                            trailerReady = true
                        }
                        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                            currentIndex = currentMediaItemIndex.coerceAtLeast(0)
                            totalCount = mediaItemCount.coerceAtLeast(0)
                        }
                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                            app.cineark.tv.feature.player.PlayerDiagnosticLogger.w(
                                app.cineark.tv.feature.player.PlayerDiagnosticLogger.TAG_PLAYER,
                                "hero_trailer_error code=${error.errorCodeName} (${error.errorCode})",
                                error,
                            )
                            val failedUrl = currentMediaItem?.mediaId?.takeIf { it.isNotBlank() }
                                ?: currentMediaItem?.localConfiguration?.uri?.toString()
                                ?: latestTrailers.firstOrNull()
                            trailerReady = false
                            if (!failedUrl.isNullOrBlank()) {
                                latestOnTrailerError(failedUrl)
                            }
                        }
                    })
                    setMediaItems(initialUrls.map { url -> MediaItem.Builder().setMediaId(url).setUri(url).build() })
                    currentIndex = 0
                    totalCount = initialUrls.size
                    prepare()
                    playWhenReady = latestEffectiveHeroVisible
                }
        }.getOrNull()
        val createdSession = if (player != null) {
            Triple(player, callRegistry, player.trackSelector as? androidx.media3.exoplayer.trackselection.DefaultTrackSelector)
        } else {
            callRegistry.cancelAll()
            null
        }
        activeTrailerSession = createdSession
        onDispose {
            activeTrailerSession = null
            trailerReady = false
            callRegistry.cancelAll()
            runCatching { player?.release() }
        }
    }
    val activeTrailerPlayer = activeTrailerSession?.first
    val activeTrackSelector = activeTrailerSession?.third
    // 动态同步后续异步到达的预告片或剔除失败项：尾部追加时不重建 Player，也不打断当前播放。
    LaunchedEffect(activeTrailerPlayer, normalizedTrailers) {
        val p = activeTrailerPlayer ?: return@LaunchedEffect
        if (normalizedTrailers.isEmpty()) {
            trailerReady = false
            return@LaunchedEffect
        }
        val existingIds = (0 until p.mediaItemCount).mapNotNull { idx ->
            p.getMediaItemAt(idx).mediaId.takeIf { it.isNotBlank() }
                ?: p.getMediaItemAt(idx).localConfiguration?.uri?.toString()
        }
        if (existingIds == normalizedTrailers) {
            totalCount = p.mediaItemCount
            return@LaunchedEffect
        }
        val currentId = p.currentMediaItem?.mediaId?.takeIf { it.isNotBlank() }
            ?: p.currentMediaItem?.localConfiguration?.uri?.toString()
        val currentKept = currentId != null && currentId in normalizedTrailers
        if (currentKept && p.playerError == null) {
            // 先移除队列中已失效的项（倒序移除不影响前序索引）
            for (idx in p.mediaItemCount - 1 downTo 0) {
                val id = p.getMediaItemAt(idx).mediaId.takeIf { it.isNotBlank() }
                    ?: p.getMediaItemAt(idx).localConfiguration?.uri?.toString()
                if (id != null && id !in normalizedTrailers) {
                    p.removeMediaItem(idx)
                }
            }
            val presentIds = (0 until p.mediaItemCount).mapNotNull { idx ->
                p.getMediaItemAt(idx).mediaId.takeIf { it.isNotBlank() }
                    ?: p.getMediaItemAt(idx).localConfiguration?.uri?.toString()
            }.toSet()
            for (url in normalizedTrailers) {
                if (url !in presentIds) {
                    p.addMediaItem(MediaItem.Builder().setMediaId(url).setUri(url).build())
                }
            }
            currentIndex = p.currentMediaItemIndex.coerceAtLeast(0)
            totalCount = p.mediaItemCount
        } else {
            // 当前播放项已失败被剔除，或列表完全切换：从原出错槽位顺延到下一条可用预告片，而非回跳第 1 条
            val resumeIdx = p.currentMediaItemIndex.coerceAtLeast(0).coerceIn(0, normalizedTrailers.lastIndex)
            runCatching {
                p.setMediaItems(
                    normalizedTrailers.map { url -> MediaItem.Builder().setMediaId(url).setUri(url).build() },
                    resumeIdx,
                    0L,
                )
                currentIndex = resumeIdx
                totalCount = normalizedTrailers.size
                p.prepare()
                p.playWhenReady = effectiveHeroVisible
            }
        }
    }
    LaunchedEffect(activeTrailerPlayer, effectiveHeroVisible) {
        activeTrailerPlayer?.let { p ->
            runCatching { p.playWhenReady = effectiveHeroVisible }
        }
    }
    LaunchedEffect(activeTrailerPlayer, activeTrackSelector, trailerAudioEnabled) {
        activeTrailerPlayer?.let { p ->
            runCatching {
                activeTrackSelector?.let { ts ->
                    ts.parameters = ts.buildUponParameters()
                        .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, !trailerAudioEnabled)
                        .build()
                }
                val audioAttrs = androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                    .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build()
                p.setAudioAttributes(audioAttrs, trailerAudioEnabled)
                p.volume = if (trailerAudioEnabled) 1f else 0f
            }
        }
    }
    return HeroTrailerPlaybackState(
        player = activeTrailerPlayer,
        ready = trailerReady,
        currentIndex = currentIndex,
        totalCount = totalCount.coerceAtLeast(normalizedTrailers.size),
    )
}

private val TrailerImmersiveBottomScrim = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.Transparent,
        0.55f to ArkBgDeep.copy(alpha = 0.28f),
        1f to ArkBgDeep.copy(alpha = 0.62f),
    ),
)

/** 预告片沉浸观赏态左下角极简信息角标（仅保留片名、静音/音效状态与多条进度，按任意键即刻唤醒前景）。 */
@Composable
internal fun TrailerImmersiveBadge(
    title: String,
    trailerAudioEnabled: Boolean,
    currentIndex: Int,
    totalCount: Int,
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    if (alpha <= 0.01f || title.isBlank()) return
    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { this.alpha = alpha }
            .background(TrailerImmersiveBottomScrim)
            .padding(start = 58.dp, end = 58.dp, top = 28.dp, bottom = 30.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(0.62f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 24.sp,
                    shadow = Shadow(
                        color = Color.Black.copy(alpha = 0.72f),
                        offset = Offset(0f, 2f),
                        blurRadius = 8f,
                    ),
                ),
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary.copy(alpha = 0.94f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(ResumePillShape)
                        .background(ArkBgDeep.copy(alpha = 0.72f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.20f), ResumePillShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = if (trailerAudioEnabled) {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        },
                        contentDescription = if (trailerAudioEnabled) "预告片有声" else "预告片已静音",
                        tint = if (trailerAudioEnabled) CineArkGoldLight else ArkTextPrimary.copy(alpha = 0.84f),
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (trailerAudioEnabled) "预告片音效" else "已静音",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                        fontWeight = FontWeight.Medium,
                        color = ArkTextPrimary.copy(alpha = 0.90f),
                        maxLines = 1,
                    )
                    if (totalCount > 1) {
                        Text(
                            text = "· ${(currentIndex + 1).coerceIn(1, totalCount)}/$totalCount",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                            color = ArkTextSecondary.copy(alpha = 0.88f),
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = "按任意键显示界面",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.7f),
                            offset = Offset(0f, 1f),
                            blurRadius = 4f,
                        ),
                    ),
                    color = ArkTextSecondary.copy(alpha = 0.82f),
                    maxLines = 1,
                )
            }
        }
    }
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
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = 14.sp),
            color = CineArkTextBody.copy(alpha = 0.84f),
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
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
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
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .clip(HeroRatingPillShape)
                .background(bg)
                .padding(horizontal = 5.dp, vertical = 2.dp),
        ) {
            Text(
                text = label,
                maxLines = 1,
                softWrap = false,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, lineHeight = 13.sp),
                fontWeight = FontWeight.ExtraBold,
                color = fg,
            )
        }
        Text(
            text = score,
            maxLines = 1,
            softWrap = false,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = ArkTextPrimary,
        )
    }
}
