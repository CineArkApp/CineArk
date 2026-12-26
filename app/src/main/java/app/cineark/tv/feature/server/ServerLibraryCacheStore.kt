package app.cineark.tv.feature.server

import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.CoalescingTtlCache
import app.cineark.tv.core.data.cache.TimedValue
import app.cineark.tv.core.data.net.credentialFingerprint
import app.cineark.tv.feature.server.jellyfin.MediaSegmentsEndpointMode
import app.cineark.tv.feature.server.jellyfin.MediaSegmentsProbeResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal class ServerLibraryCacheStore(
    private val clockMs: () -> Long,
) {
    internal data class NullableItem(val item: LibraryItem?)

    internal val pageLoads = CoalescingTtlCache.inFlightOnly<LibraryPage>()
    internal val listLoads = CoalescingTtlCache.inFlightOnly<List<LibraryItem>>()

    internal val itemDetailCache = CoalescingTtlCache<NullableItem>(
        maxEntries = 128,
        ttlMs = CachePolicy.SERVER_ITEM_DETAIL_TTL_MS,
        clockMs = clockMs,
    )
    internal val seasonsCache = CoalescingTtlCache<List<LibraryItem>>(
        maxEntries = 64,
        ttlMs = CachePolicy.SERVER_SEASONS_TTL_MS,
        clockMs = clockMs,
    )
    internal val episodesCache = CoalescingTtlCache<List<LibraryItem>>(
        maxEntries = 64,
        ttlMs = CachePolicy.SERVER_EPISODES_TTL_MS,
        clockMs = clockMs,
    )
    internal val userViewsCache = CoalescingTtlCache<List<MediaLibraryView>>(
        maxEntries = 32,
        ttlMs = CachePolicy.SERVER_VIEWS_TTL_MS,
        clockMs = clockMs,
    )
    internal val favoritesCache = CoalescingTtlCache<List<LibraryItem>>(
        maxEntries = 16,
        ttlMs = CachePolicy.SERVER_FAVORITES_TTL_MS,
        clockMs = clockMs,
    )
    internal val similarCache = CoalescingTtlCache<List<LibraryItem>>(
        maxEntries = 64,
        ttlMs = CachePolicy.SERVER_SIMILAR_TTL_MS,
        clockMs = clockMs,
    )
    internal val localTrailersCache = CoalescingTtlCache<List<LibraryItem>>(
        maxEntries = 64,
        ttlMs = CachePolicy.SERVER_LOCAL_TRAILERS_TTL_MS,
        clockMs = clockMs,
    )
    internal val mediaSegmentsCache = CoalescingTtlCache<MediaSegmentsProbeResult>(
        maxEntries = 128,
        ttlMs = CachePolicy.SERVER_MEDIA_SEGMENTS_TTL_MS,
        clockMs = clockMs,
    )
    internal val jellyfinSegmentsModeCache = BoundedLruMap<String, TimedValue<MediaSegmentsEndpointMode>>(32)

    private val revisions = MutableStateFlow<Map<String, Long>>(emptyMap())
    internal val libraryRevisions = revisions.asStateFlow()

    internal fun bumpLibraryRevision(serverId: String) {
        revisions.update { it + (serverId to ((it[serverId] ?: 0L) + 1L)) }
    }

    internal fun serverScopeKey(server: MediaServer): String =
        "${server.id}|${server.type}|${server.userId.orEmpty()}|${ServerAuthService.normalizeBaseUrl(server.baseUrl)}|${server.accessToken.orEmpty().credentialFingerprint()}"

    internal fun invalidateServerCache(serverId: String) {
        val prefix = "$serverId|"
        pageLoads.invalidateIf { it.startsWith(prefix) }
        listLoads.invalidateIf { it.startsWith(prefix) }
        itemDetailCache.invalidateIf { it.startsWith(prefix) }
        seasonsCache.invalidateIf { it.startsWith(prefix) }
        episodesCache.invalidateIf { it.startsWith(prefix) }
        userViewsCache.invalidateIf { it.startsWith(prefix) }
        favoritesCache.invalidateIf { it.startsWith(prefix) }
        similarCache.invalidateIf { it.startsWith(prefix) }
        localTrailersCache.invalidateIf { it.startsWith(prefix) }
        mediaSegmentsCache.invalidateIf { it.startsWith(prefix) }
        jellyfinSegmentsModeCache.removeIf { it.startsWith(prefix) }
        bumpLibraryRevision(serverId)
    }

    internal fun clearMemoryCache() {
        pageLoads.clear()
        listLoads.clear()
        itemDetailCache.clear()
        seasonsCache.clear()
        episodesCache.clear()
        userViewsCache.clear()
        favoritesCache.clear()
        similarCache.clear()
        localTrailersCache.clear()
        mediaSegmentsCache.clear()
        jellyfinSegmentsModeCache.clear()
    }

    internal fun invalidatePlaybackAndItemState(server: MediaServer, itemId: String) {
        val scope = serverScopeKey(server)
        pageLoads.invalidateIf { it.startsWith("$scope|") }
        listLoads.invalidateIf { it.startsWith("$scope|") }
        itemDetailCache.invalidate("$scope|$itemId")
        episodesCache.invalidateIf { it.startsWith("$scope|") }
        favoritesCache.invalidateIf { it.startsWith("$scope|") }
        seasonsCache.invalidateIf { it.startsWith("$scope|") }
        bumpLibraryRevision(server.id)
    }

    internal fun currentJellyfinSegmentsMode(scope: String): MediaSegmentsEndpointMode {
        val hit = jellyfinSegmentsModeCache[scope] ?: return MediaSegmentsEndpointMode.UNKNOWN
        val age = clockMs() - hit.storedAtMs
        return if (age in 0L until CachePolicy.SERVER_CAPABILITY_NEGATIVE_TTL_MS) {
            hit.value
        } else {
            jellyfinSegmentsModeCache.remove(scope)
            MediaSegmentsEndpointMode.UNKNOWN
        }
    }
}
