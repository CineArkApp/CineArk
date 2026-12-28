package app.cineark.tv.feature.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.server.PlaySource

internal interface PreloadPlaylistHost {
    val mediaItemCount: Int
    var pauseAtEndOfMediaItems: Boolean
    fun addMediaItem(mediaItem: MediaItem)
    fun removeMediaItems(fromIndex: Int, toIndex: Int)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun ExoPlayer.asPreloadPlaylistHost(): PreloadPlaylistHost = object : PreloadPlaylistHost {
    override val mediaItemCount: Int get() = this@asPreloadPlaylistHost.mediaItemCount
    override var pauseAtEndOfMediaItems: Boolean
        get() = this@asPreloadPlaylistHost.pauseAtEndOfMediaItems
        set(value) {
            this@asPreloadPlaylistHost.pauseAtEndOfMediaItems = value
        }
    override fun addMediaItem(mediaItem: MediaItem) = this@asPreloadPlaylistHost.addMediaItem(mediaItem)
    override fun removeMediaItems(fromIndex: Int, toIndex: Int) =
        this@asPreloadPlaylistHost.removeMediaItems(fromIndex, toIndex)
}

internal data class ConsumedPreloadEpisode(
    val source: PlaySource,
    val mediaItemGen: Long,
)

internal class PlayerPreloadSlot {
    var isNextEpisodePreloaded by mutableStateOf(false)
        private set
    var preloadedNextItemId: String? = null
        private set
    var preloadedNextSource: PlaySource? = null
        private set
    var preloadedMediaItemGen: Long? = null
        private set
    var preloadedPipelineGen: Int? = null
        private set

    fun hasPreloadedNextEpisode(
        player: ExoPlayer?,
        itemId: String,
        currentPipelineGen: Int? = null,
    ): Boolean = hasPreloadedNextEpisode(player?.asPreloadPlaylistHost(), itemId, currentPipelineGen)

    fun hasPreloadedNextEpisode(
        host: PreloadPlaylistHost?,
        itemId: String,
        currentPipelineGen: Int? = null,
    ): Boolean = preloadedNextItemId == itemId &&
        preloadedNextSource != null &&
        preloadedMediaItemGen != null &&
        (currentPipelineGen == null || preloadedPipelineGen == currentPipelineGen) &&
        (host?.mediaItemCount ?: 0) > 1

    fun peekPreloadedSource(
        player: ExoPlayer?,
        itemId: String,
        currentPipelineGen: Int? = null,
    ): PlaySource? = peekPreloadedSource(player?.asPreloadPlaylistHost(), itemId, currentPipelineGen)

    fun peekPreloadedSource(
        host: PreloadPlaylistHost?,
        itemId: String,
        currentPipelineGen: Int? = null,
    ): PlaySource? = preloadedNextSource?.takeIf {
        hasPreloadedNextEpisode(host, itemId, currentPipelineGen)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun preloadNextEpisode(
        player: ExoPlayer?,
        currentSource: PlaySource?,
        itemId: String,
        nextSource: PlaySource,
        currentAssLikely: Boolean,
        pipelineConfig: PlayerPipelineConfig?,
        currentPipelineGen: Int,
        targetAudioOutputMode: AudioOutputMode,
        targetDvCompatMode: DolbyVisionCompatMode,
        currentForcePcmAudioForSpeed: Boolean = false,
        currentPlaybackSpeed: Float = 1f,
        nextSourceDvProfile: String? = pipelineConfig?.sourceDvProfile,
        allocateMediaItemGen: () -> Long,
        buildMediaItem: (PlaySource, Long) -> MediaItem,
    ): Boolean = preloadNextEpisode(
        host = player?.asPreloadPlaylistHost(),
        currentSource = currentSource,
        itemId = itemId,
        nextSource = nextSource,
        currentAssLikely = currentAssLikely,
        pipelineConfig = pipelineConfig,
        currentPipelineGen = currentPipelineGen,
        targetAudioOutputMode = targetAudioOutputMode,
        targetDvCompatMode = targetDvCompatMode,
        currentForcePcmAudioForSpeed = currentForcePcmAudioForSpeed,
        currentPlaybackSpeed = currentPlaybackSpeed,
        nextSourceDvProfile = nextSourceDvProfile,
        allocateMediaItemGen = allocateMediaItemGen,
        buildMediaItem = buildMediaItem,
    )

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun preloadNextEpisode(
        host: PreloadPlaylistHost?,
        currentSource: PlaySource?,
        itemId: String,
        nextSource: PlaySource,
        currentAssLikely: Boolean,
        pipelineConfig: PlayerPipelineConfig?,
        currentPipelineGen: Int,
        targetAudioOutputMode: AudioOutputMode,
        targetDvCompatMode: DolbyVisionCompatMode,
        currentForcePcmAudioForSpeed: Boolean = false,
        currentPlaybackSpeed: Float = 1f,
        nextSourceDvProfile: String? = pipelineConfig?.sourceDvProfile,
        allocateMediaItemGen: () -> Long,
        buildMediaItem: (PlaySource, Long) -> MediaItem,
    ): Boolean {
        val p = host ?: return false
        val cur = currentSource ?: return false
        val activeConfig = pipelineConfig ?: run {
            cancelNextEpisodePreload(p)
            return false
        }
        val compatible = canReusePlayerForPreloadedNextEpisode(
            currentSource = cur,
            nextSource = nextSource,
            currentAssLikely = currentAssLikely,
            nextAssLikely = isSourceAssLikely(nextSource.externalSubtitles),
            pipelineConfig = activeConfig,
            targetAudioOutputMode = targetAudioOutputMode,
            targetDvCompatMode = targetDvCompatMode,
            currentForcePcmAudioForSpeed = currentForcePcmAudioForSpeed,
            currentPlaybackSpeed = currentPlaybackSpeed,
            nextSourceDvProfile = nextSourceDvProfile,
        )
        if (!compatible) {
            cancelNextEpisodePreload(p)
            return false
        }
        if (hasPreloadedNextEpisode(p, itemId, currentPipelineGen)) return true
        if (p.mediaItemCount > 1) {
            p.removeMediaItems(1, p.mediaItemCount)
        }
        val nextMediaItemGen = allocateMediaItemGen()
        p.addMediaItem(buildMediaItem(nextSource, nextMediaItemGen))
        p.pauseAtEndOfMediaItems = true
        preloadedNextItemId = itemId
        preloadedNextSource = nextSource
        preloadedMediaItemGen = nextMediaItemGen
        preloadedPipelineGen = currentPipelineGen
        isNextEpisodePreloaded = true
        return true
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun cancelNextEpisodePreload(player: ExoPlayer?) =
        cancelNextEpisodePreload(player?.asPreloadPlaylistHost())

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun cancelNextEpisodePreload(host: PreloadPlaylistHost?) {
        if (host != null && host.mediaItemCount > 1) {
            host.removeMediaItems(1, host.mediaItemCount)
        }
        host?.pauseAtEndOfMediaItems = false
        clear()
    }

    fun consumeForTransition(
        player: ExoPlayer?,
        itemId: String,
        currentPipelineGen: Int? = null,
    ): ConsumedPreloadEpisode? = consumeForTransition(player?.asPreloadPlaylistHost(), itemId, currentPipelineGen)

    fun consumeForTransition(
        host: PreloadPlaylistHost?,
        itemId: String,
        currentPipelineGen: Int? = null,
    ): ConsumedPreloadEpisode? {
        val p = host ?: return null
        if (!hasPreloadedNextEpisode(p, itemId, currentPipelineGen)) return null
        val src = preloadedNextSource ?: return null
        val mediaItemGen = preloadedMediaItemGen ?: return null
        clear()
        return ConsumedPreloadEpisode(src, mediaItemGen)
    }

    fun clear() {
        preloadedNextItemId = null
        preloadedNextSource = null
        preloadedMediaItemGen = null
        preloadedPipelineGen = null
        isNextEpisodePreloaded = false
    }
}
