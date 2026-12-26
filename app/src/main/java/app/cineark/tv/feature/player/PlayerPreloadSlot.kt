package app.cineark.tv.feature.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.feature.server.PlaySource

internal class PlayerPreloadSlot {
    var isNextEpisodePreloaded by mutableStateOf(false)
        private set
    var preloadedNextItemId: String? = null
        private set
    var preloadedNextSource: PlaySource? = null
        private set

    fun hasPreloadedNextEpisode(player: ExoPlayer?, itemId: String): Boolean =
        preloadedNextItemId == itemId && preloadedNextSource != null && (player?.mediaItemCount ?: 0) > 1

    fun preloadNextEpisode(
        player: ExoPlayer?,
        currentSource: PlaySource?,
        itemId: String,
        nextSource: PlaySource,
        currentAssLikely: Boolean,
        buildMediaItem: (PlaySource) -> MediaItem,
    ): Boolean {
        val p = player ?: return false
        val cur = currentSource ?: return false
        if (preloadedNextItemId == itemId && p.mediaItemCount > 1) return true
        val compatible = canReusePlayerForPreloadedNextEpisode(
            currentSource = cur,
            nextSource = nextSource,
            currentAssLikely = currentAssLikely,
            nextAssLikely = isSourceAssLikely(nextSource.externalSubtitles),
        )
        if (!compatible) return false
        if (p.mediaItemCount > 1) {
            p.removeMediaItems(1, p.mediaItemCount)
        }
        p.addMediaItem(buildMediaItem(nextSource))
        p.pauseAtEndOfMediaItems = true
        preloadedNextItemId = itemId
        preloadedNextSource = nextSource
        isNextEpisodePreloaded = true
        return true
    }

    fun cancelNextEpisodePreload(player: ExoPlayer?) {
        if (player != null && player.mediaItemCount > 1) {
            player.removeMediaItems(1, player.mediaItemCount)
        }
        player?.pauseAtEndOfMediaItems = false
        clear()
    }

    fun consumeForTransition(player: ExoPlayer?, itemId: String): PlaySource? {
        val p = player ?: return null
        val src = preloadedNextSource?.takeIf { preloadedNextItemId == itemId && p.mediaItemCount > 1 } ?: return null
        clear()
        return src
    }

    fun clear() {
        preloadedNextItemId = null
        preloadedNextSource = null
        isNextEpisodePreloaded = false
    }
}
