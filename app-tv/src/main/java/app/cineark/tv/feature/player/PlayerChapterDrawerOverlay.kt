package app.cineark.tv.feature.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.ArkTextOnGold
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.feature.state.PlayerSession
import kotlinx.coroutines.delay

private val ChapterBadgeShape = RoundedCornerShape(6.dp)
private val ChapterProgressShape = RoundedCornerShape(2.dp)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun BoxScope.PlayerChapterDrawerOverlay(
    session: PlayerSession,
    controller: PlayerController,
    returnToOsdOnOverlayClose: Boolean,
    sharedThumbnailSession: SeekThumbnailSession? = null,
    onSeekChapter: (DisplayChapter) -> Unit,
    onCloseChapterDrawer: () -> Unit,
) {
    val player = controller.player
    val liveProgress by produceState(
        initialValue = (player?.currentPosition?.coerceAtLeast(0L) ?: 0L) to (player?.duration?.coerceAtLeast(0L) ?: 0L),
        player,
    ) {
        if (player == null) return@produceState
        while (true) {
            value = player.currentPosition.coerceAtLeast(0L) to player.duration.coerceAtLeast(0L)
            delay(400)
        }
    }
    val (livePosMs, liveDurMs) = liveProgress
    val effectiveDurMs = if (liveDurMs > 0L) liveDurMs else ((session.item.runTicks ?: 0L) / 10_000L)
    val chapters = remember(session.item.chapters, effectiveDurMs) {
        buildDisplayChapters(session.item.chapters, effectiveDurMs)
    }
    if (chapters.isEmpty()) return

    val activeIdx = resolveActiveChapterIndex(chapters, livePosMs)
    val initialFocusIdx = remember(session.item.id, chapters.size) {
        activeIdx.coerceIn(0, chapters.lastIndex)
    }
    var focusedChapterIdx by remember(session.item.id, chapters.size) { mutableIntStateOf(initialFocusIdx) }
    val listState = rememberLazyListState()
    val itemFocusRequesters = remember(session.item.id, chapters.size) { List(chapters.size) { FocusRequester() } }

    val context = LocalContext.current
    val appGraph = remember(context) { (context.applicationContext as? CineArkApplication)?.graph }
    val ownedThumbSession = remember(sharedThumbnailSession, session.server, session.item.id, session.playSource?.mediaSourceId, appGraph) {
        if (sharedThumbnailSession != null) return@remember null
        val srv = session.server
        val http = appGraph?.previewHttpClient
        if (srv != null && http != null) {
            SeekThumbnailSession(
                server = srv,
                item = session.item,
                mediaSourceId = session.playSource?.mediaSourceId,
                http = http,
                bifCache = appGraph.bifDiskCache,
            )
        } else null
    }
    DisposableEffect(ownedThumbSession) {
        onDispose { ownedThumbSession?.release() }
    }
    val thumbSession = sharedThumbnailSession ?: ownedThumbSession
    val hasDeclaredThumbSource = remember(chapters, session.item.trickplay) {
        chapters.any { !it.imageTag.isNullOrBlank() } || session.item.trickplay.isNotEmpty()
    }
    var anyThumbnailLoaded by remember(session.item.id, thumbSession) { mutableStateOf(false) }
    val showThumbnailFrame = hasDeclaredThumbSource || anyThumbnailLoaded

    LaunchedEffect(session.item.id, chapters.size) {
        listState.scrollToItem((initialFocusIdx - 1).coerceAtLeast(0))
        val targetReq = itemFocusRequesters.getOrNull(initialFocusIdx) ?: return@LaunchedEffect
        for (attempt in 0 until 10) {
            withFrameNanos { }
            if (runCatching { targetReq.requestFocus() }.isSuccess) break
            if (attempt >= 3) delay(16)
        }
    }
    // 当缩略图首次异步到达触发 showThumbnailFrame 切换时，确保焦点仍稳留在当前浏览章节上
    LaunchedEffect(showThumbnailFrame) {
        if (showThumbnailFrame) {
            val targetIdx = focusedChapterIdx.coerceIn(0, chapters.lastIndex)
            withFrameNanos { }
            runCatching { itemFocusRequesters.getOrNull(targetIdx)?.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .background(PlayerDrawerScrimBrush)
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .padding(top = 48.dp, bottom = 22.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "章节 · 共 ${chapters.size} 章",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = ArkTextPrimary,
                )
                Text(
                    text = if (returnToOsdOnOverlayClose) "↑ 返回控制栏" else "↑ 关闭",
                    style = MaterialTheme.typography.bodySmall,
                    color = ArkTextSecondary,
                )
            }

            LazyRow(
                state = listState,
                contentPadding = PaddingValues(horizontal = 48.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                            onCloseChapterDrawer()
                            true
                        } else false
                    },
            ) {
                itemsIndexed(chapters, key = { idx, ch -> "ch_${idx}_${ch.startMs}" }) { idx, ch ->
                    val isCurrent = idx == activeIdx
                    var focused by remember { mutableStateOf(false) }
                    val scale by animateFloatAsState(
                        targetValue = if (focused) 1.05f else 1f,
                        animationSpec = PlayerFocusScaleSpec,
                        label = "tvChapterCardScale",
                    )
                    var bitmap by remember(thumbSession, ch.serverIndex, ch.startMs) { mutableStateOf<ImageBitmap?>(null) }
                    LaunchedEffect(thumbSession, ch.serverIndex, ch.imageTag, ch.startMs) {
                        if (thumbSession != null && bitmap == null) {
                            val loaded = thumbSession.chapterThumbnailAt(ch.serverIndex, ch.imageTag, ch.startMs)?.asImageBitmap()
                            if (loaded != null) {
                                bitmap = loaded
                                anyThumbnailLoaded = true
                            }
                        }
                    }
                    val chProgress = remember(isCurrent, livePosMs, ch.startMs, ch.endMs) {
                        val end = ch.endMs
                        if (isCurrent && end != null && end > ch.startMs) {
                            ((livePosMs - ch.startMs).toFloat() / (end - ch.startMs).toFloat()).coerceIn(0.02f, 1f)
                        } else 0f
                    }
                    val spanText = remember(ch.index, ch.startMs, ch.endMs) {
                        buildString {
                            append(formatChapterTimestamp(ch.startMs))
                            ch.endMs?.let { append(" – ${formatChapterTimestamp(it)}") }
                        }
                    }

                    val itemRequester = itemFocusRequesters[idx]
                    // 焦点与点击挂载在稳定外层容器上，避免 showThumbnailFrame 异步翻转时重建焦点节点导致丢焦
                    Box(
                        modifier = Modifier
                            .zIndex(if (focused) 1f else 0f)
                            .focusRequester(itemRequester)
                            .semantics { contentDescription = "${ch.index + 1}. ${ch.title}" }
                            .onFocusChanged {
                                val f = it.isFocused || it.hasFocus
                                focused = f
                                if (f) focusedChapterIdx = idx
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    controller.player?.seekTo(ch.startMs)
                                    onSeekChapter(ch)
                                },
                            ),
                    ) {
                    if (!showThumbnailFrame) {
                        // 无服务端缩略图（如网盘 STRM）时展示紧凑电影时间轴章节卡，避免空洞 16:9 大黑框
                        Column(
                            modifier = Modifier
                                .width(216.dp)
                                .height(106.dp)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .clip(ArkCardShape)
                                .background(if (focused || isCurrent) CineArkGlassFillStrong else CardIdleBg, ArkCardShape)
                                .border(
                                    width = when {
                                        focused -> 2.dp
                                        isCurrent -> 1.5.dp
                                        else -> 1.dp
                                    },
                                    color = when {
                                        focused -> Color.White
                                        isCurrent -> ArkAccentGold.copy(alpha = 0.85f)
                                        else -> CineArkGlassBorder
                                    },
                                    shape = ArkCardShape,
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "%02d".format(ch.index + 1),
                                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = if (isCurrent || focused) CineArkGoldLight else ArkTextSecondary,
                                    )
                                    if (isCurrent) {
                                        Box(
                                            Modifier
                                                .clip(ChapterBadgeShape)
                                                .background(CineArkPrimary.copy(alpha = 0.92f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        ) {
                                            Text(
                                                text = "当前章节",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                                fontWeight = FontWeight.SemiBold,
                                                color = ArkTextOnGold,
                                            )
                                        }
                                    } else if (!ch.markerBadge.isNullOrBlank()) {
                                        Box(
                                            Modifier
                                                .clip(ChapterBadgeShape)
                                                .background(CineArkScrimSolid.copy(alpha = 0.65f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        ) {
                                            Text(
                                                text = ch.markerBadge!!,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                                fontWeight = FontWeight.Medium,
                                                color = CineArkGoldLight,
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = formatChapterTimestamp(ch.startMs),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (focused) Color.White else ArkTextSecondary,
                                )
                            }
                            Text(
                                text = ch.title,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 18.sp),
                                fontWeight = if (focused || isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (focused) Color.White else ArkTextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = spanText,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontFeatureSettings = "tnum"),
                                    color = if (isCurrent) ArkAccentGold else ArkTextSecondary.copy(alpha = 0.84f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (chProgress > 0f) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(3.dp)
                                            .clip(ChapterProgressShape)
                                            .background(CineArkOnDark.copy(alpha = 0.28f)),
                                    ) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth(chProgress)
                                                .fillMaxHeight()
                                                .background(ArkAccentGold),
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.width(214.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                    }
                                    .clip(ArkCardShape)
                                    .background(CardIdleBg, ArkCardShape)
                                    .border(
                                        width = when {
                                            focused -> 2.dp
                                            isCurrent -> 1.5.dp
                                            else -> 1.dp
                                        },
                                        color = when {
                                            focused -> Color.White
                                            isCurrent -> ArkAccentGold.copy(alpha = 0.80f)
                                            else -> CineArkGlassBorder
                                        },
                                        shape = ArkCardShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                val bmp = bitmap
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = ch.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Bookmarks,
                                            contentDescription = null,
                                            tint = CineArkTextDim,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = "%02d".format(ch.index + 1),
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = CineArkTextDim,
                                        )
                                    }
                                }

                                if (isCurrent) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopStart)
                                            .padding(8.dp)
                                            .clip(ChapterBadgeShape)
                                            .background(CineArkPrimary.copy(alpha = 0.92f))
                                            .padding(horizontal = 7.dp, vertical = 2.5.dp),
                                    ) {
                                        Text(
                                            text = "当前章节",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = ArkTextOnGold,
                                        )
                                    }
                                } else if (!ch.markerBadge.isNullOrBlank()) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopStart)
                                            .padding(8.dp)
                                            .clip(ChapterBadgeShape)
                                            .background(CineArkGlassFillStrong)
                                            .padding(horizontal = 7.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = ch.markerBadge!!,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = CineArkGoldLight,
                                        )
                                    }
                                }

                                Box(
                                    Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(start = 8.dp, end = 8.dp, bottom = if (chProgress > 0f) 12.dp else 8.dp)
                                        .clip(ChapterBadgeShape)
                                        .background(CineArkScrimSolid.copy(alpha = 0.78f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = formatChapterTimestamp(ch.startMs),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                    )
                                }

                                if (chProgress > 0f) {
                                    Box(
                                        Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                            .height(3.dp)
                                            .clip(ChapterProgressShape)
                                            .background(CineArkOnDark.copy(alpha = 0.32f)),
                                    ) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth(chProgress)
                                                .fillMaxHeight()
                                                .background(ArkAccentGold),
                                        )
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "第 ${ch.index + 1} 章 · $spanText",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                    color = if (isCurrent) ArkAccentGold else ArkTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = ch.title,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    fontWeight = if (focused || isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (focused) Color.White else ArkTextPrimary.copy(alpha = 0.90f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    }
                }
            }
        }
    }
}
