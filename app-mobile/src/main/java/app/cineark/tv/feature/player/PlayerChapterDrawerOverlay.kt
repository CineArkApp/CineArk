package app.cineark.tv.feature.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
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

private val MobileChapterBadgeShape = RoundedCornerShape(6.dp)
private val MobileChapterProgressShape = RoundedCornerShape(2.dp)

@Composable
internal fun BoxScope.PlayerChapterDrawerOverlay(
    session: PlayerSession,
    controller: PlayerController,
    sharedThumbnailSession: SeekThumbnailSession? = null,
    onSeekChapter: (DisplayChapter) -> Unit,
    onCloseChapterDrawer: () -> Unit,
) {
    val profile = LocalArkUiProfile.current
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
    val listState = rememberLazyListState()
    LaunchedEffect(session.item.id, chapters.size) {
        if (activeIdx > 0) {
            listState.scrollToItem((activeIdx - 1).coerceAtLeast(0))
        }
    }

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

    val cardWidth = if (profile.isLandscape) 198.dp else 178.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.56f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onCloseChapterDrawer,
            ),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(MobileSheetBottomShape)
                .background(MobileSheetGlassBrush)
                .border(0.75.dp, Color.White.copy(alpha = 0.10f), MobileSheetBottomShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .navigationBarsPadding()
                .padding(top = 10.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(MobileTrackShape)
                    .background(Color.White.copy(alpha = 0.24f)),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "章节 · 共 ${chapters.size} 章",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = ArkTextPrimary,
                )
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                        .arkInteractive(onClick = onCloseChapterDrawer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭章节",
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(17.dp),
                    )
                }
            }

            LazyRow(
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                itemsIndexed(chapters, key = { idx, ch -> "mch_${idx}_${ch.startMs}" }) { idx, ch ->
                    val isCurrent = idx == activeIdx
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

                    if (!showThumbnailFrame) {
                        Column(
                            modifier = Modifier
                                .width(cardWidth)
                                .height(92.dp)
                                .clip(ArkCardShape)
                                .background(if (isCurrent) CineArkGlassFillStrong else CardIdleBg, ArkCardShape)
                                .border(
                                    width = if (isCurrent) 1.5.dp else 1.dp,
                                    color = if (isCurrent) ArkAccentGold.copy(alpha = 0.85f) else CineArkGlassBorder,
                                    shape = ArkCardShape,
                                )
                                .arkInteractive(
                                    onClick = {
                                        controller.player?.seekTo(ch.startMs)
                                        onSeekChapter(ch)
                                    },
                                )
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        text = "%02d".format(ch.index + 1),
                                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = if (isCurrent) CineArkGoldLight else ArkTextSecondary,
                                    )
                                    if (isCurrent) {
                                        Box(
                                            Modifier
                                                .clip(MobileChapterBadgeShape)
                                                .background(CineArkPrimary.copy(alpha = 0.92f))
                                                .padding(horizontal = 6.dp, vertical = 1.5.dp),
                                        ) {
                                            Text(
                                                text = "当前章节",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                fontWeight = FontWeight.SemiBold,
                                                color = ArkTextOnGold,
                                            )
                                        }
                                    } else if (!ch.markerBadge.isNullOrBlank()) {
                                        Box(
                                            Modifier
                                                .clip(MobileChapterBadgeShape)
                                                .background(CineArkScrimSolid.copy(alpha = 0.65f))
                                                .padding(horizontal = 6.dp, vertical = 1.5.dp),
                                        ) {
                                            Text(
                                                text = ch.markerBadge!!,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                fontWeight = FontWeight.Medium,
                                                color = CineArkGoldLight,
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = formatChapterTimestamp(ch.startMs),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                    color = ArkTextSecondary,
                                )
                            }
                            Text(
                                text = ch.title,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 16.sp),
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                color = ArkTextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = spanText,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontFeatureSettings = "tnum"),
                                    color = if (isCurrent) ArkAccentGold else ArkTextSecondary.copy(alpha = 0.80f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (chProgress > 0f) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(3.dp)
                                            .clip(MobileChapterProgressShape)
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
                            modifier = Modifier
                                .width(cardWidth)
                                .arkInteractive(
                                    onClick = {
                                        controller.player?.seekTo(ch.startMs)
                                        onSeekChapter(ch)
                                    },
                                ),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(ArkCardShape)
                                    .background(CardIdleBg, ArkCardShape)
                                    .border(
                                        width = if (isCurrent) 1.5.dp else 1.dp,
                                        color = if (isCurrent) ArkAccentGold.copy(alpha = 0.85f) else CineArkGlassBorder,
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
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Bookmarks,
                                            contentDescription = null,
                                            tint = CineArkTextDim,
                                            modifier = Modifier.size(17.dp),
                                        )
                                        Text(
                                            text = "%02d".format(ch.index + 1),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = CineArkTextDim,
                                        )
                                    }
                                }

                                if (isCurrent) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopStart)
                                            .padding(7.dp)
                                            .clip(MobileChapterBadgeShape)
                                            .background(CineArkPrimary.copy(alpha = 0.92f))
                                            .padding(horizontal = 7.dp, vertical = 2.dp),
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
                                            .padding(7.dp)
                                            .clip(MobileChapterBadgeShape)
                                            .background(CineArkGlassFillStrong)
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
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
                                        .padding(start = 7.dp, end = 7.dp, bottom = if (chProgress > 0f) 11.dp else 7.dp)
                                        .clip(MobileChapterBadgeShape)
                                        .background(CineArkScrimSolid.copy(alpha = 0.78f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = formatChapterTimestamp(ch.startMs),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                    )
                                }

                                if (chProgress > 0f) {
                                    Box(
                                        Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                            .padding(horizontal = 7.dp, vertical = 5.dp)
                                            .height(3.dp)
                                            .clip(MobileChapterProgressShape)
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
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                    color = if (isCurrent) ArkAccentGold else ArkTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = ch.title,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                    color = ArkTextPrimary.copy(alpha = 0.92f),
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
