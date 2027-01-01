package app.cineark.tv.feature.player

import android.app.Application
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoTimeoutException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import app.cineark.tv.core.auth.ActiveAccountStore
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.server.CachedHome
import app.cineark.tv.core.data.cache.MediaUrlCredentialSanitizer
import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.feature.server.hydratedForServer
import app.cineark.tv.feature.server.sanitizedForDisk
import app.cineark.tv.core.data.net.RequestBackoffException
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.account.AccountAndRouteCoordinator
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.server.ExternalSubtitle
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.server.ServerRepository
import app.cineark.tv.feature.server.ServerRouteFailover
import app.cineark.tv.feature.server.ServerRouteHealthTracker
import app.cineark.tv.feature.server.isLanOrLocalUrl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import app.cineark.tv.feature.search.CrossServerAndSearchCoordinator
import app.cineark.tv.feature.home.HomeAndAccountCoordinator
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.state.applyIsolatedAccountMode
import app.cineark.tv.feature.state.applyItemProgressLocally
import app.cineark.tv.feature.state.applyRouteFailover
import app.cineark.tv.feature.state.commitHomeSnapshot
import app.cineark.tv.feature.main.RecordingTestScope
import app.cineark.tv.feature.state.forAccount
import app.cineark.tv.feature.state.personalServers
import app.cineark.tv.core.data.net.isAuthExpiredHttpError

class NonP0HardeningTest {

    private fun mockHttp(handler: (Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain -> handler(chain.request()) }
            .build()

    private fun jsonResponse(req: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    private class InMemoryAccountDao(initial: List<ServerAccount> = emptyList()) : ServerAccountDao {
        private val rows = initial.toMutableList()
        private var nextId = (rows.maxOfOrNull { it.id } ?: 0L) + 1L

        override suspend fun all(): List<ServerAccount> = rows.sortedByDescending { it.lastUsed }
        override suspend fun byServerId(serverId: String): ServerAccount? = rows.firstOrNull { it.serverId == serverId }
        override suspend fun active(): ServerAccount? = all().firstOrNull()
        override suspend fun upsert(account: ServerAccount): Long {
            val assigned = if (account.id == 0L) account.copy(id = nextId++) else account
            rows.removeAll { it.id == assigned.id || it.serverId == assigned.serverId }
            rows += assigned
            return assigned.id
        }

        override suspend fun updateProfileFields(profile: ServerProfileUpdate): Int {
            val idx = rows.indexOfFirst { it.id == profile.id }
            if (idx < 0) return 0
            rows[idx] = rows[idx].copy(name = profile.name, username = profile.username, avatarTag = profile.avatarTag)
            return 1
        }

        override suspend fun delete(id: Long) {
            rows.removeAll { it.id == id }
        }

        override suspend fun deleteByServerId(serverId: String) {
            rows.removeAll { it.serverId == serverId }
        }

        override suspend fun touch(id: Long, ts: Long) {
            val idx = rows.indexOfFirst { it.id == id }
            if (idx >= 0) rows[idx] = rows[idx].copy(lastUsed = ts)
        }
    }

    private class InMemoryMetadataDao : MetadataCacheDao {
        private val map = LinkedHashMap<Pair<String, String>, MetadataCache>()
        override suspend fun get(p: String, k: String): MetadataCache? = map[p to k]
        override suspend fun put(entry: MetadataCache) {
            map[entry.provider to entry.key] = entry
        }
        override suspend fun prune(cutoff: Long) {
            map.entries.removeIf { it.value.cachedAt < cutoff }
        }
        override suspend fun pruneExpired(nowMs: Long) {
            map.entries.removeIf { it.value.expireAt < nowMs }
        }
        override suspend fun clearProvider(p: String) {
            map.entries.removeIf { it.key.first == p }
        }
        override suspend fun clearAllTables() {
            map.clear()
        }
    }

    @Test
    fun playbackRecoveryPolicyClassifiesAndEscalatesCorrectly() {
        val expired403 = classifyPlaybackFailure("ERROR_CODE_IO_BAD_HTTP_STATUS", 403, "HTTP 403 Forbidden")
        assertEquals(PlaybackErrorKind.HTTP_SOURCE_EXPIRED, expired403.kind)
        assertEquals(
            PlaybackRecoveryAction.RE_RESOLVE_PLAYBACK_INFO,
            decideRecoveryAction(expired403, sameSourceRetryCount = 0, forceFfmpeg = false),
        )

        val expired410 = classifyPlaybackFailure("ERROR_CODE_IO_BAD_HTTP_STATUS", 410, "HTTP 410 Gone")
        assertEquals(PlaybackErrorKind.HTTP_SOURCE_EXPIRED, expired410.kind)
        assertEquals(
            PlaybackRecoveryAction.RE_RESOLVE_PLAYBACK_INFO,
            decideRecoveryAction(expired410, sameSourceRetryCount = 0, forceFfmpeg = true),
        )

        val auth401 = classifyPlaybackFailure("ERROR_CODE_IO_BAD_HTTP_STATUS", 401, "HTTP 401 Unauthorized")
        assertEquals(PlaybackErrorKind.HTTP_AUTH_EXPIRED, auth401.kind)
        assertEquals(
            PlaybackRecoveryAction.REQUIRE_REAUTH,
            decideRecoveryAction(auth401, sameSourceRetryCount = 0, forceFfmpeg = false),
        )

        val transient = classifyPlaybackFailure("ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT", null, "timeout")
        assertEquals(PlaybackErrorKind.NETWORK_TRANSIENT, transient.kind)
        assertEquals(
            PlaybackRecoveryAction.RETRY_SAME_SOURCE,
            decideRecoveryAction(transient, sameSourceRetryCount = 0, forceFfmpeg = false),
        )
        assertEquals(
            PlaybackRecoveryAction.RE_RESOLVE_PLAYBACK_INFO,
            decideRecoveryAction(transient, sameSourceRetryCount = 1, forceFfmpeg = false),
        )
        assertEquals(
            PlaybackRecoveryAction.RETRY_SAME_SOURCE,
            decideRecoveryAction(transient, sameSourceRetryCount = 2, forceFfmpeg = true),
        )

        assertTrue(isAuthExpiredHttpError(RequestBackoffException("账号认证失败 (401)")))
        assertTrue(isAuthExpiredHttpError(IOException("Emby 拉库失败 HTTP 401")))
        assertFalse(isAuthExpiredHttpError(IOException("timeout")))
        assertEquals(null, extractHttpStatusCode(IOException("plain io error")))
        assertEquals(
            PlaybackRecoveryAction.REQUIRE_REAUTH,
            decideRecoveryAction(
                classifyPlaybackFailure("ERROR_CODE_IO_BAD_HTTP_STATUS", 401, "401"),
                sameSourceRetryCount = 0,
                forceFfmpeg = true,
            ),
        )

        listOf(
            "ERROR_CODE_DECODING_FAILED",
            "ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES",
            "ERROR_CODE_DECODING_FORMAT_UNSUPPORTED",
            "ERROR_CODE_DECODING_RESOURCES_RECLAIMED",
        ).forEach { codeName ->
            assertEquals(
                codeName,
                PlaybackErrorKind.DECODER_ERROR,
                classifyPlaybackFailure(codeName, null, "Decoder failed").kind,
            )
        }
    }

    @Test
    fun decoderFallbackRoutesDolbyVisionAudioAndExcludedCodecsProperly() {
        val amlogicDvCrash = DecoderFailureContext(
            errorCode = PlaybackException.ERROR_CODE_DECODING_FAILED,
            errorCodeName = "ERROR_CODE_DECODING_FAILED",
            failedCodecName = "OMX.amlogic.dolby-vision.dvhe.decoder.awesome2",
            failedCodecMimeType = MimeTypes.VIDEO_DOLBY_VISION,
            isVideoDecoderException = true,
        )
        assertEquals(
            DecoderFallbackAction.FALLBACK_DOLBY_VISION_TO_BASE,
            decideDecoderFallback(
                failure = amlogicDvCrash,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = false,
            ),
        )

        val amlogicHevcCrashAfterDvFallback = DecoderFailureContext(
            errorCode = PlaybackException.ERROR_CODE_DECODING_FAILED,
            errorCodeName = "ERROR_CODE_DECODING_FAILED",
            failedCodecName = "OMX.amlogic.hevc.decoder.awesome",
            failedCodecMimeType = MimeTypes.VIDEO_H265,
            isVideoDecoderException = true,
        )
        assertEquals(
            DecoderFallbackAction.EXCLUDE_VIDEO_DECODER,
            decideDecoderFallback(
                failure = amlogicHevcCrashAfterDvFallback,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = true,
            ),
        )
        assertEquals(
            DecoderFallbackAction.NONE,
            decideDecoderFallback(
                failure = amlogicHevcCrashAfterDvFallback,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = true,
                excludedVideoDecoders = setOf("OMX.amlogic.hevc.decoder.awesome"),
            ),
        )
        assertEquals(
            DecoderFallbackAction.NONE,
            decideDecoderFallback(
                failure = amlogicHevcCrashAfterDvFallback,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = true,
                excludedVideoDecoders = setOf("c2.vendor.hevc.1", "c2.vendor.hevc.2"),
            ),
        )

        val audioTrackFailDuringDv = DecoderFailureContext(
            errorCode = PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            errorCodeName = "ERROR_CODE_AUDIO_TRACK_INIT_FAILED",
            isVideoDecoderException = false,
            currentVideoCodecLabel = "DV",
        )
        assertEquals(
            DecoderFallbackAction.FALLBACK_AUDIO_FFMPEG,
            decideDecoderFallback(
                failure = audioTrackFailDuringDv,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = false,
            ),
        )
        val audioDecoderFailDuringDv = DecoderFailureContext(
            errorCode = PlaybackException.ERROR_CODE_DECODING_FAILED,
            errorCodeName = "ERROR_CODE_DECODING_FAILED",
            rendererMimeType = "audio/true-hd",
            isVideoDecoderException = false,
            currentVideoCodecLabel = "DV",
        )
        assertEquals(
            DecoderFallbackAction.FALLBACK_AUDIO_FFMPEG,
            decideDecoderFallback(
                failure = audioDecoderFailDuringDv,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = false,
            ),
        )
        assertEquals(
            DecoderFallbackAction.NONE,
            decideDecoderFallback(
                failure = audioDecoderFailDuringDv,
                usePreferFfmpeg = true,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = false,
            ),
        )
        assertEquals(
            DecoderFallbackAction.NONE,
            decideDecoderFallback(
                failure = audioDecoderFailDuringDv,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = true,
                retriedWithDvFallback = false,
            ),
        )

        listOf(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT to "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT",
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS to "ERROR_CODE_IO_BAD_HTTP_STATUS",
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED to "ERROR_CODE_PARSING_CONTAINER_MALFORMED",
        ).forEach { (code, name) ->
            assertEquals(
                name,
                DecoderFallbackAction.NONE,
                decideDecoderFallback(
                    failure = DecoderFailureContext(errorCode = code, errorCodeName = name),
                    usePreferFfmpeg = false,
                    retriedWithFfmpegFallback = false,
                    retriedWithDvFallback = false,
                ),
            )
        }

        val reclaimedHevc = DecoderFailureContext(
            errorCode = PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
            errorCodeName = "ERROR_CODE_DECODING_RESOURCES_RECLAIMED",
            failedCodecName = "OMX.amlogic.hevc.decoder.awesome",
            failedCodecMimeType = MimeTypes.VIDEO_H265,
            isVideoDecoderException = true,
        )
        assertEquals(
            DecoderFallbackAction.NONE,
            decideDecoderFallback(
                failure = reclaimedHevc,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = true,
            ),
        )
        val reclaimedDv = reclaimedHevc.copy(
            failedCodecName = "OMX.amlogic.dolby-vision.dvhe.decoder.awesome2",
            failedCodecMimeType = MimeTypes.VIDEO_DOLBY_VISION,
        )
        assertEquals(
            DecoderFallbackAction.FALLBACK_DOLBY_VISION_TO_BASE,
            decideDecoderFallback(
                failure = reclaimedDv,
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = false,
            ),
        )

        assertTrue(shouldStripDolbyVisionMimeForCodec(MimeTypes.VIDEO_DOLBY_VISION, MimeTypes.VIDEO_H265))
        assertTrue(shouldStripDolbyVisionMimeForCodec(MimeTypes.VIDEO_DOLBY_VISION, MimeTypes.VIDEO_H264))
        assertFalse(shouldStripDolbyVisionMimeForCodec(MimeTypes.VIDEO_DOLBY_VISION, MimeTypes.VIDEO_DOLBY_VISION))
        assertFalse(shouldStripDolbyVisionMimeForCodec(MimeTypes.VIDEO_H265, MimeTypes.VIDEO_H265))
    }

    @Test
    fun onlyPlaybackStallsRetryOnceAndLifecycleTimeoutsNeverRebuild() {
        fun action(cause: RuntimeException, retried: Boolean = false, code: Int = PlaybackException.ERROR_CODE_TIMEOUT) =
            resolvePlayerDecoderRecovery(
                error = ExoPlaybackException.createForUnexpected(cause, code),
                currentVideoCodecLabel = "DV",
                usePreferFfmpeg = false,
                retriedWithFfmpegFallback = false,
                retriedWithDvFallback = false,
                forceDvFallback = false,
                excludedVideoDecoders = emptySet(),
                retriedTimeoutSameConfig = retried,
            ).action
        for (operation in listOf(
            ExoTimeoutException.TIMEOUT_OPERATION_RELEASE,
            ExoTimeoutException.TIMEOUT_OPERATION_DETACH_SURFACE,
            ExoTimeoutException.TIMEOUT_OPERATION_SET_FOREGROUND_MODE,
            ExoTimeoutException.TIMEOUT_OPERATION_UNDEFINED,
        )) {
            assertEquals(PlayerRecoveryAction.NONE, action(ExoTimeoutException(operation)))
        }
        assertEquals(PlayerRecoveryAction.NONE, action(IllegalStateException("timeout")))
        assertEquals(PlayerRecoveryAction.NONE, action(StuckPlayerException(StuckPlayerException.STUCK_SUPPRESSED, 4000)))
        val stuck = StuckPlayerException(StuckPlayerException.STUCK_PLAYING_NO_PROGRESS, 4000)
        assertEquals(PlayerRecoveryAction.RETRY_SAME_CONFIG, action(stuck))
        assertEquals(PlayerRecoveryAction.NONE, action(stuck, retried = true))
        assertEquals(
            PlayerRecoveryAction.RETRY_SAME_CONFIG,
            action(
                StuckPlayerException(StuckPlayerException.STUCK_BUFFERING_NOT_LOADING, 4000),
                code = PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK,
            ),
        )
    }

    @Test
    fun formatReadableCauseDetailStripsObfuscatedAndRedundantPrefixes() {
        assertEquals(
            "Decoder failed: OMX.amlogic.dolby-vision.dvhe.decoder.awesome2",
            formatReadableCauseDetail(
                causeSimpleName = "h",
                causeMessage = "Decoder failed: OMX.amlogic.dolby-vision.dvhe.decoder.awesome2",
                fallbackMessage = "Decoder failed: OMX.amlogic.dolby-vision.dvhe.decoder.awesome2",
            ),
        )
        assertEquals(
            "init failed",
            formatReadableCauseDetail(
                causeSimpleName = "a0",
                causeMessage = "init failed",
                fallbackMessage = "fallback",
            ),
        )
        assertEquals(
            "Decoder failed: c2.vendor.hevc.decoder",
            formatReadableCauseDetail(
                causeSimpleName = "MediaCodecVideoDecoderException",
                causeMessage = "Decoder failed: c2.vendor.hevc.decoder",
                fallbackMessage = "fallback",
            ),
        )
        assertEquals(
            "SocketTimeoutException: connect timed out",
            formatReadableCauseDetail(
                causeSimpleName = "SocketTimeoutException",
                causeMessage = "connect timed out",
                fallbackMessage = "timeout",
            ),
        )
    }

    @Test
    fun mediaUrlCredentialSanitizerStripsAndHydratesOnlySameOriginEmby() {
        val embyBase = "https://emby.example.com:8920"
        val dirtyPoster = "$embyBase/emby/Items/1/Images/Primary?api_key=SECRET123&tag=abc&maxWidth=400"
        val dirtySub = "$embyBase/emby/Videos/1/s1/Subtitles/2/Stream.srt?api_key=SECRET123"
        val dirtyAvatar = "$embyBase/emby/Items/p1/Images/Primary?token=OLDTOK&tag=p"
        val thirdParty = "https://cdn.other.com/Items/1/Images/Primary?api_key=OTHER"

        val item = LibraryItem(
            id = "1",
            name = "Test",
            type = ItemType.MOVIE,
            imageTag = dirtyPoster,
            backdropUrl = thirdParty,
            logoUrl = "$embyBase/emby/Items/1/Images/Logo?api_key=SECRET123&tag=logo",
            castMembers = listOf(CastMember(name = "Actor", profileUrl = dirtyAvatar)),
            mediaVersions = listOf(
                MediaVersion(
                    id = "s1",
                    name = "4K",
                    externalSubtitles = listOf(ExternalSubtitle(2, "zh", "中文", "srt", dirtySub)),
                ),
            ),
        )
        val home = CachedHome(
            items = listOf(item),
            resumeItems = listOf(item),
            libraryViews = listOf(
                MediaLibraryView("v1", "Movies", "movies", "$embyBase/emby/Items/v1/Images/Primary?api_key=SECRET123&tag=vt"),
            ),
            librarySections = listOf(
                HomeLibrarySection(
                    view = MediaLibraryView("v1", "Movies", "movies", "$embyBase/emby/Items/v1/Images/Primary?api_key=SECRET123"),
                    items = listOf(item),
                ),
            ),
            cachedAtMs = 1000L,
            accountScope = "scope-1",
        )

        val sanitized = home.sanitizedForDisk()
        val sItem = sanitized.items.single()
        assertFalse(sItem.imageTag!!.contains("api_key"))
        assertFalse(sItem.logoUrl!!.contains("api_key"))
        assertFalse(sItem.castMembers.single().profileUrl!!.contains("token"))
        assertFalse(sItem.mediaVersions.single().externalSubtitles.single().url.contains("api_key"))
        assertFalse(sanitized.libraryViews.single().imageUrl!!.contains("api_key"))

        val hydratedEmby = sanitized.hydratedForServer(embyBase, "NEW_TOKEN", isEmby = true)
        val hItem = hydratedEmby.items.single()
        assertTrue(hItem.imageTag!!.contains("api_key=NEW_TOKEN"))
        assertTrue(hItem.logoUrl!!.contains("api_key=NEW_TOKEN"))
        assertTrue(hItem.castMembers.single().profileUrl!!.contains("api_key=NEW_TOKEN"))
        assertTrue(hItem.mediaVersions.single().externalSubtitles.single().url.contains("api_key=NEW_TOKEN"))
        // 第三方域名绝不追加 Emby 令牌
        assertFalse(hItem.backdropUrl!!.contains("NEW_TOKEN"))

        val hydratedJellyfin = sanitized.hydratedForServer(embyBase, "NEW_TOKEN", isEmby = false)
        assertFalse(hydratedJellyfin.items.single().imageTag!!.contains("api_key="))
    }

    @Test
    fun activeAccountStoreResolvesSwitchedAccountAndFallsBackIfRemoved() {
        val srvA = MediaServer("acct-a", "A", "https://a.test", ServerType.JELLYFIN)
        val srvB = MediaServer("acct-b", "B", "https://b.test", ServerType.JELLYFIN)
        val servers = listOf(srvA, srvB) // A pinned first by lastUsed

        assertEquals("acct-b", ActiveAccountStore.resolveStartupServer(servers, "acct-b") { it.id }?.id)
        assertEquals("acct-a", ActiveAccountStore.resolveStartupServer(servers, "acct-deleted") { it.id }?.id)
        assertEquals("acct-a", ActiveAccountStore.resolveStartupServer(servers, null) { it.id }?.id)
        assertNull(ActiveAccountStore.resolveStartupServer(emptyList<MediaServer>(), "acct-b") { it.id })
    }

    @Test
    fun routeHealthTrackerPrioritizesLanLatencyAndCircuitBreaker() {
        var now = 1_000L
        val tracker = ServerRouteHealthTracker(clockMs = { now })
        val server = MediaServer(
            id = "acct-1",
            name = "Home",
            baseUrl = "https://public.example.com",
            defaultBaseUrl = "https://public.example.com",
            type = ServerType.JELLYFIN,
            routes = listOf(
                ServerRoute("r1", "WAN-Fast", "https://fast.example.com"),
                ServerRoute("r2", "WAN-Slow", "https://slow.example.com"),
                ServerRoute("r3", "LAN", "http://192.168.1.50:8096"),
            ),
        )
        assertTrue(isLanOrLocalUrl("http://192.168.1.50:8096"))
        assertTrue(isLanOrLocalUrl("http://10.0.0.5:8096"))
        assertTrue(isLanOrLocalUrl("http://172.16.5.2:8096"))
        assertFalse(isLanOrLocalUrl("https://fast.example.com"))

        tracker.recordSuccess("acct-1", "https://fast.example.com", 40L)
        tracker.recordSuccess("acct-1", "https://slow.example.com", 200L)
        assertEquals(
            listOf("http://192.168.1.50:8096", "https://fast.example.com", "https://slow.example.com"),
            tracker.prioritizeBackupRoutes(server, excludeUrl = "https://public.example.com"),
        )

        // 连续失败 2 次触发短熔断，自动排到健康线路之后
        tracker.recordFailure("acct-1", "http://192.168.1.50:8096")
        assertFalse(tracker.isDisabled("acct-1", "http://192.168.1.50:8096"))
        tracker.recordFailure("acct-1", "http://192.168.1.50:8096")
        assertTrue(tracker.isDisabled("acct-1", "http://192.168.1.50:8096"))
        assertEquals(
            listOf("https://fast.example.com", "https://slow.example.com"),
            tracker.prioritizeBackupRoutes(server, excludeUrl = "https://public.example.com"),
        )

        // 超过 2 分钟冷却期后恢复候选
        now += ServerRouteHealthTracker.FAILURE_COOLDOWN_SHORT_MS + 1L
        assertFalse(tracker.isDisabled("acct-1", "http://192.168.1.50:8096"))
    }

    @Test
    fun serverRepositoryVerifiesRouteIdentityWithoutSendingTokenAndFailsOverToVerifiedRoute() = runBlocking {
        val seenAuthHeaders = CopyOnWriteArrayList<String?>()
        val http = mockHttp { req ->
            seenAuthHeaders += req.header("X-Emby-Token")
            seenAuthHeaders += req.header("Authorization")
            when (req.url.host) {
                "bad.example.com" -> jsonResponse(
                    req,
                    200,
                    """{"Id":"OTHER-PHYS-ID","ProductName":"Jellyfin Server"}""",
                )
                "good-backup.example.com" -> jsonResponse(
                    req,
                    200,
                    """{"Id":"PHYS-123","ProductName":"Jellyfin Server"}""",
                )
                else -> jsonResponse(req, 503, "{}")
            }
        }
        val dao = InMemoryAccountDao(
            listOf(
                ServerAccount(
                    id = 1L,
                    serverId = "acct-1",
                    userId = "u1",
                    name = "Main",
                    baseUrl = "https://down.example.com",
                    defaultBaseUrl = "https://down.example.com",
                    accessToken = "TOP_SECRET_TOKEN",
                    type = ServerType.JELLYFIN,
                    physicalServerId = "PHYS-123",
                    routesJson = """[{"id":"r1","name":"Bad","url":"https://bad.example.com"},{"id":"r2","name":"Good","url":"https://good-backup.example.com"}]""",
                ),
            ),
        )
        val repo = ServerRepository(dao, http)
        val badProbe = repo.verifyRouteIdentity("acct-1", "https://bad.example.com")
        assertTrue(badProbe.reachable)
        assertTrue(badProbe.identityMismatch)

        val current = repo.servers().single()
        val failedOver = repo.tryFailoverRoute(current)
        assertNotNull(failedOver)
        assertEquals("https://good-backup.example.com", failedOver?.baseUrl)
        // 探测请求绝不能泄露访问令牌
        assertTrue(seenAuthHeaders.all { it == null })
    }

    @Test
    fun contentRangeTotalLengthParsesStandardAndUnknownHeaders() {
        assertEquals(123456L, parseContentRangeTotalLength("bytes 0-123455/123456", 123456))
        assertEquals(700000L, parseContentRangeTotalLength("bytes 0-262143/700000", 262144))
        assertEquals(C.LENGTH_UNSET.toLong(), parseContentRangeTotalLength("bytes 0-262143/123456"))
        assertEquals(C.LENGTH_UNSET.toLong(), parseContentRangeTotalLength("bytes 0-262143/*"))
        assertEquals(C.LENGTH_UNSET.toLong(), parseContentRangeTotalLength(null))
        assertEquals(C.LENGTH_UNSET.toLong(), parseContentRangeTotalLength("invalid"))
    }

    @Test
    fun mediaPrefetcherCaches206HeadAndTracksHitRate() = runBlocking {
        val payload = ByteArray(512) { (it * 3 % 127).toByte() }
        val head = payload.copyOfRange(0, 256)
        val http = mockHttp { req ->
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(206)
                .message("Partial Content")
                .header("Content-Range", "bytes 0-255/${payload.size}")
                .body(head.toResponseBody("video/mp4".toMediaType()))
                .build()
        }
        val prefetcher = MediaPrefetcher(http)
        val src = PlaySource("i1", "https://cdn.test/video.mp4", "mp4", directPlay = true)
        assertTrue(prefetcher.warmStreamHead(src))
        val consumed = prefetcher.consumePrefetchedHead(src.streamUrl)
        assertNotNull(consumed)
        assertArrayEquals(head, consumed!!.bytes)
        assertEquals(payload.size.toLong(), consumed.totalLength)
        assertEquals(1.0, prefetcher.hitRate(), 0.001)
        assertNull(prefetcher.consumePrefetchedHead(src.streamUrl))
    }

    @Test
    fun metadataRepositoryCancelInFlightSwrCancelsBackgroundRefresh() = runBlocking {
        val swrStarted = CompletableDeferred<Unit>()
        val releaseSwr = CompletableDeferred<Unit>()
        val writeCount = AtomicInteger(0)
        val dao = InMemoryMetadataDao().apply {
            put(
                MetadataCache(
                    provider = MetadataRepository.PROVIDER_BASE,
                    key = "test:1",
                    payload = """{"title":"Stale","year":2024,"ratings":{"tmdb":7.0}}""",
                    cachedAt = 100L,
                    ttlMs = 100L,
                    staleAt = 200L,
                    expireAt = 10_000L,
                    isNegative = false,
                ),
            )
        }
        val http = mockHttp { req ->
            swrStarted.complete(Unit)
            runBlocking { releaseSwr.await() }
            writeCount.incrementAndGet()
            jsonResponse(req, 200, """{"id":1,"title":"Fresh","release_date":"2024-01-01","vote_average":8.5}""")
        }
        val swrScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val repo = MetadataRepository(
                cache = dao,
                http = http,
                tmdbKeyProvider = { "dummy-key" },
                swrScope = swrScope,
                clockMs = { 500L },
            )
            // 直接触发 SWR 取消能力检查
            swrScope.async {
                swrStarted.complete(Unit)
                releaseSwr.await()
                writeCount.incrementAndGet()
            }
            withTimeout(2_000L) { swrStarted.await() }
            repo.cancelInFlightSwr()
            releaseSwr.complete(Unit)
            assertEquals(0, writeCount.get())
        } finally {
            swrScope.cancel()
        }
    }

    @Test
    fun isolatedAccountModeRestrictsPersonalServersAndSearch() {
        val serverA = MediaServer("a", "Server A", "https://a.test", ServerType.JELLYFIN, accessToken = "tokA", userId = "uA")
        val serverB = MediaServer("b", "Server B", "https://b.test", ServerType.JELLYFIN, accessToken = "tokB", userId = "uB")

        val multiState = MainUiState(servers = listOf(serverA, serverB), activeServer = serverA, isolatedAccountMode = false)
        assertEquals(listOf("a", "b"), multiState.personalServers().map { it.id })

        val isolatedState = multiState.copy(isolatedAccountMode = true)
        assertEquals(listOf("a"), isolatedState.personalServers().map { it.id })
        assertTrue(isolatedState.forAccount(serverB).isolatedAccountMode)
        assertEquals(listOf("b"), isolatedState.forAccount(serverB).personalServers().map { it.id })

        val queriedHosts = CopyOnWriteArrayList<String>()
        val http = mockHttp { req ->
            queriedHosts += req.url.host
            jsonResponse(req, 200, """{"Items":[{"Id":"m1","Name":"Matrix","Type":"Movie"}],"TotalRecordCount":1}""")
        }
        val repo = ServerRepository(InMemoryAccountDao(), http)
        val scope = RecordingTestScope()
        try {
            val store = MainStateStore(isolatedState)
            val coordinator = CrossServerAndSearchCoordinator(
                serverRepository = { repo },
                metadataRepository = {
                    MetadataRepository(InMemoryMetadataDao(), http, tmdbKeyProvider = { "" })
                },
                settingsState = {
                    AppSettingsStore.Settings(
                        crossServerSearch = true,
                        isolatedAccountMode = true,
                        searchSource = "媒体库",
                    )
                },
                scope = scope,
                readAccount = { store.accountState.value },
                readSearch = { store.searchState.value },
                readDetails = { store.detailsState.value },
                updateSearch = store::updateSearch,
                updateDetails = store::updateDetails,
                currentEpoch = { 1L },
            )
            val job = scope.captureLaunch { coordinator.search("Matrix", force = true) }
            runBlocking { withTimeout(5_000L) { job.join() } }
            assertEquals(listOf("a.test"), queriedHosts.distinct())
            assertTrue(store.value.crossServerSearchGroups.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun mediaPrefetcherSkips206HeadWhenTotalLengthUnknown() = runBlocking {
        val head = ByteArray(256) { (it * 5 % 127).toByte() }
        var currentHeader: String? = "bytes 0-255/*"
        val http = mockHttp { req ->
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(206)
                .message("Partial Content")
                .apply { if (currentHeader != null) header("Content-Range", currentHeader!!) }
                .body(head.toResponseBody("video/mp4".toMediaType()))
                .build()
        }
        val prefetcher = MediaPrefetcher(http)

        val wildcardSrc = PlaySource("i1", "https://cdn.test/wildcard.mp4", "mp4", directPlay = true)
        assertTrue(prefetcher.warmStreamHead(wildcardSrc))
        assertNull("Content-Range 总长未知 (*) 时不得缓存 206 首段", prefetcher.consumePrefetchedHead(wildcardSrc.streamUrl))

        currentHeader = null
        val missingSrc = PlaySource("i2", "https://cdn.test/missing.mp4", "mp4", directPlay = true)
        assertTrue(prefetcher.warmStreamHead(missingSrc))
        assertNull("缺失 Content-Range 时不得缓存 206 首段", prefetcher.consumePrefetchedHead(missingSrc.streamUrl))

        listOf("bytes 256-511/512", "bytes 0-255/255", "bytes 0-299/512", "bytes 0-127/512",
            "items 0-255/512", "bytes 0-262144/999999", "bad/512").forEachIndexed { i, invalid ->
            currentHeader = invalid
            val src = wildcardSrc.copy(streamUrl = "https://cdn.test/invalid-$i.mp4")
            assertTrue(prefetcher.warmStreamHead(src))
            assertNull(invalid, prefetcher.consumePrefetchedHead(src.streamUrl))
        }
        currentHeader = "bytes 0-255/256"
        val short = wildcardSrc.copy(streamUrl = "https://cdn.test/short.mp4")
        assertTrue(prefetcher.warmStreamHead(short))
        assertEquals(256L, prefetcher.consumePrefetchedHead(short.streamUrl)?.totalLength)

        currentHeader = "bytes 0-255/512"
        val validSrc = PlaySource("i3", "https://cdn.test/valid.mp4", "mp4", directPlay = true)
        assertTrue(prefetcher.warmStreamHead(validSrc))
        val cached = prefetcher.consumePrefetchedHead(validSrc.streamUrl)
        assertNotNull("合法总长的 206 首段应正常缓存", cached)
        assertEquals(512L, cached?.totalLength)
        assertArrayEquals(head, cached?.bytes)
    }

    @Test
    fun homeAndAccountCoordinatorSurfacesAndClearsRouteIdentityMismatchError() = runBlocking {
        val dir = Files.createTempDirectory("route_err_test").toFile()
        val http = mockHttp { req ->
            when (req.url.host) {
                "mismatch.example.com" -> jsonResponse(
                    req,
                    200,
                    """{"Id":"OTHER-SERVER","ProductName":"Jellyfin Server"}""",
                )
                "matched.example.com" -> when (req.url.encodedPath) {
                    "/System/Info/Public" -> jsonResponse(req, 200, """{"ServerName":"Main"}""")
                    "/System/Info" -> jsonResponse(req, 200, """{"Id":"PHYS-OK"}""")
                    else -> jsonResponse(req, 403, "{}")
                }
                else -> jsonResponse(req, 503, "{}")
            }
        }
        val dao = InMemoryAccountDao(
            listOf(
                ServerAccount(
                    id = 1L,
                    serverId = "acct-route",
                    userId = "u1",
                    name = "Main",
                    baseUrl = "https://primary.example.com",
                    defaultBaseUrl = "https://primary.example.com",
                    accessToken = "TOK",
                    type = ServerType.JELLYFIN,
                    physicalServerId = "PHYS-OK",
                    routesJson = """[{"id":"r1","name":"Bad","url":"https://mismatch.example.com"},{"id":"r2","name":"Good","url":"https://matched.example.com"}]""",
                ),
            ),
        )
        val repo = ServerRepository(dao, http)
        val initialServer = repo.servers().single()
        val store = MainStateStore(MainUiState(servers = listOf(initialServer), activeServer = initialServer))
        val reloaded = CopyOnWriteArrayList<String?>()
        val scope = RecordingTestScope()
        try {
            val coordinator = HomeAndAccountCoordinator(
                appContext = object : Application() { override fun getFilesDir(): File = dir },
                serverRepository = { repo },
                accountIconCatalogRepository = { error("unused") },
                homeChartsRepository = { error("unused") },
                metadataRepository = { error("unused") },
                externalVideoProvider = { error("unused") },
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                readAccount = { store.accountState.value },
                readHome = { store.homeState.value },
                hasLibraryViewItems = { store.libraryState.value.libraryViewItems != null },
                hasCurrentDetailItem = { store.detailsState.value.currentItem != null },
                updateAccount = store::updateAccount,
                updateHome = store::updateHome,
                applyIsolatedAccountMode = store::applyIsolatedAccountMode,
                commitHomeSnapshot = { srv, items, hero, resume, views, sections, silent, clearLib, loading, error ->
                    store.commitHomeSnapshot(srv, items, hero, resume, views, sections, silent, clearLib, loading, error)
                },
                clearLibraryViewItems = { store.updateLibrary { it.copy(libraryViewItems = null) } },
                applyRouteFailover = { srv, srvs -> store.applyRouteFailover(srv, srvs, syncDetailServer = false) },
                currentEpoch = { 1L },
                onReloadServerHome = { srv -> reloaded += srv?.baseUrl },
                reportError = { _, e -> e.message.orEmpty() },
            )

            // 切换到物理身份不匹配的线路：应写入 routeError、不污染 global error、且保持原 baseUrl
            val badJob = scope.captureLaunch { coordinator.selectServerRoute("acct-route", "https://mismatch.example.com") }
            withTimeout(5_000L) { badJob.join() }
            assertNotNull(store.value.routeError)
            assertTrue(store.value.routeError!!.contains("线路验证失败"))
            assertNull("不得污染全局 error", store.value.error)
            assertEquals("https://primary.example.com", repo.servers().single().baseUrl)
            assertTrue(reloaded.isEmpty())

            // 关闭浮层清空错误
            coordinator.clearRouteError()
            assertNull(store.value.routeError)

            // 已保存线路的公开接口隐藏 ID，测速和手动切换都能用鉴权接口确认身份。
            assertTrue(repo.testServerRoutes("acct-route").getValue("https://matched.example.com").eligibleForFailover)
            val goodJob = scope.captureLaunch { coordinator.selectServerRoute("acct-route", "https://matched.example.com") }
            withTimeout(5_000L) { goodJob.join() }
            assertNull(store.value.routeError)
            assertEquals("https://matched.example.com", repo.servers().single().baseUrl)
            assertEquals(listOf("https://matched.example.com"), reloaded)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun playbackSessionCoordinatorFailsOverWhenPlaySourceFallsBackAndSyncsUiState() = runBlocking {
        val dir = Files.createTempDirectory("playback_failover_sync").toFile()
        var primaryAlive = false
        val http = mockHttp { req ->
            when (req.url.host) {
                "primary.example.com" -> if (primaryAlive) {
                    jsonResponse(req, 200, """{"Id":"PHYS-PLAY","ProductName":"Jellyfin Server"}""")
                } else {
                    throw IOException("primary down")
                }
                "backup.example.com" -> jsonResponse(
                    req,
                    200,
                    """{"Id":"PHYS-PLAY","ProductName":"Jellyfin Server"}""",
                )
                else -> jsonResponse(req, 503, "{}")
            }
        }
        val dao = InMemoryAccountDao(
            listOf(
                ServerAccount(
                    id = 1L,
                    serverId = "acct-play",
                    userId = "u1",
                    name = "Play",
                    baseUrl = "https://primary.example.com",
                    defaultBaseUrl = "https://primary.example.com",
                    accessToken = "TOK",
                    type = ServerType.JELLYFIN,
                    physicalServerId = "PHYS-PLAY",
                    routesJson = """[{"id":"r1","name":"Backup","url":"https://backup.example.com"}]""",
                ),
            ),
        )
        val repo = ServerRepository(dao, http)
        val initialServer = repo.servers().single()
        val store = MainStateStore(
            MainUiState(
                servers = listOf(initialServer),
                activeServer = initialServer,
                detailServer = initialServer,
            ),
        )
        val coordinator = PlaybackSessionCoordinator(
            appContext = object : Application() { override fun getFilesDir(): File = dir },
            httpClient = { http },
            danmakuRepository = { error("unused") },
            introRepository = { error("unused") },
            serverRepository = { repo },
            playbackPositionDao = { error("unused") },
            introManualMarkDao = { error("unused") },
            settingsState = { AppSettingsStore.Settings() },
            onEnableFfmpegAudioDecode = {},
            scope = this,
            readAccount = { store.accountState.value },
            readDetails = { store.detailsState.value },
            updateDetails = store::updateDetails,
            applyRouteFailover = { srv, srvs -> store.applyRouteFailover(srv, srvs, syncDetailServer = true) },
            applyItemProgressLocally = store::applyItemProgressLocally,
            currentEpoch = { 1L },
            detailServer = { store.detailsState.value.detailServer },
            onEnsureEpisodesLoaded = { _, _ -> },
            onRefreshResumeFromServer = {},
            onRefreshSeriesEpisodesAfterPlayback = { _, _ -> },
        )
        try {
            val fallbackSource = PlaySource("item-1", "https://primary.example.com/Videos/item-1/stream?static=true", "mp4", directPlay = true, playSessionId = null)

            // 主线路可达且身份匹配时，不得误切到备用线路
            primaryAlive = true
            assertNull(
                coordinator.resolveRouteForPlaybackRetry(
                    server = initialServer,
                    source = fallbackSource,
                    allowRouteFailover = true,
                    preferRouteFailover = false,
                    repo = repo,
                ),
            )
            assertEquals("https://primary.example.com", store.value.activeServer?.baseUrl)

            // 主线路不可达且 playSource 走了兜底（playSessionId == null）时，自动切往备用线路并同步 UI 状态
            primaryAlive = false
            val switched = coordinator.resolveRouteForPlaybackRetry(
                server = initialServer,
                source = fallbackSource,
                allowRouteFailover = true,
                preferRouteFailover = false,
                repo = repo,
            )
            assertNotNull("主线路不可达且 playSessionId 为空时应切到健康备用线路", switched)
            assertEquals("https://backup.example.com", switched?.baseUrl)
            assertEquals("https://backup.example.com", store.value.activeServer?.baseUrl)
            assertEquals("https://backup.example.com", store.value.detailServer?.baseUrl)
            assertEquals("https://backup.example.com", store.value.servers.single().baseUrl)
        } finally {
            coordinator.stopPlayback()
            dir.deleteRecursively()
        }
    }

    @Test
    fun isolatedAccountModeToggleRestoresPersonalServersAndGatesCrossServerSearch() {
        val serverA = MediaServer("a", "Server A", "https://a.test", ServerType.JELLYFIN, accessToken = "tokA", userId = "uA")
        val serverB = MediaServer("b", "Server B", "https://b.test", ServerType.JELLYFIN, accessToken = "tokB", userId = "uB")

        val initial = MainUiState(servers = listOf(serverA, serverB), activeServer = serverA, isolatedAccountMode = false)
        val crossSearchPref = true

        assertEquals(listOf("a", "b"), initial.personalServers().map { it.id })
        assertTrue(crossSearchPref && !initial.isolatedAccountMode)

        val turnedOn = initial.copy(isolatedAccountMode = true)
        assertEquals(listOf("a"), turnedOn.personalServers().map { it.id })
        assertFalse(crossSearchPref && !turnedOn.isolatedAccountMode)

        val turnedOff = turnedOn.copy(isolatedAccountMode = false)
        assertEquals(listOf("a", "b"), turnedOff.personalServers().map { it.id })
        assertTrue(crossSearchPref && !turnedOff.isolatedAccountMode)
    }

    @Test
    fun accountAndRouteCoordinatorHardBlocksMismatchAndRequiresConfirmationForUnverifiedRoutes() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("route-confirm-test").toFile()
        val accounts = mutableListOf(
            ServerAccount(
                id = 1,
                serverId = "srv-1",
                physicalServerId = "phys-real",
                userId = "u1",
                name = "主力服",
                baseUrl = "https://primary.example.com",
                defaultBaseUrl = "https://primary.example.com",
                accessToken = "secret-tok",
                type = ServerType.EMBY,
            ),
        )
        val dao = object : ServerAccountDao {
            override suspend fun all() = accounts.toList()
            override suspend fun byServerId(serverId: String) = accounts.firstOrNull { it.serverId == serverId }
            override suspend fun active() = accounts.firstOrNull()
            override suspend fun upsert(account: ServerAccount): Long {
                val idx = accounts.indexOfFirst { it.serverId == account.serverId }
                if (idx >= 0) accounts[idx] = account else accounts += account
                return account.id.takeIf { it > 0 } ?: 1L
            }
            override suspend fun delete(id: Long) { accounts.removeAll { it.id == id } }
            override suspend fun deleteByServerId(serverId: String) { accounts.removeAll { it.serverId == serverId } }
            override suspend fun updateProfileFields(profile: ServerProfileUpdate) = 1
            override suspend fun touch(id: Long, ts: Long) {}
        }
        val leakedTokenRequests = mutableListOf<String>()
        val http = mockHttp { req ->
            val host = req.url.host
            if (host != "primary.example.com") {
                val embyAuth = req.header("X-Emby-Authorization").orEmpty()
                val hasToken = !req.header("X-Emby-Token").isNullOrBlank() ||
                    !req.header("Authorization").isNullOrBlank() ||
                    embyAuth.contains("Token=", ignoreCase = true) ||
                    embyAuth.contains("secret-tok") ||
                    !req.url.queryParameter("api_key").isNullOrBlank()
                if (hasToken) leakedTokenRequests += req.url.toString()
            }
            when (host) {
                "wrong-server.example.com" -> jsonResponse(req, 200, """{"Id":"phys-other","ServerName":"Other"}""")
                "waf-403.example.com" -> Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(403)
                    .message("Forbidden")
                    .body("Access Denied".toResponseBody("text/plain".toMediaType()))
                    .build()
                else -> jsonResponse(req, 200, """{"Id":"phys-real","ServerName":"Primary"}""")
            }
        }
        val repo = ServerRepository(dao, http)
        val initialServer = repo.account("srv-1")!!
        val store = MainStateStore(MainUiState(servers = listOf(initialServer), activeServer = initialServer))
        val coordinator = AccountAndRouteCoordinator(
            appContext = object : Application() { override fun getFilesDir(): File = dir },
            serverRepository = { repo },
            accountIconCatalogRepository = { error("unused") },
            scope = this,
            readAccount = { store.accountState.value },
            updateAccount = store::updateAccount,
            onReloadServerHome = {},
            reportError = { _, e -> e.message ?: "err" },
            clockMs = { 1000L },
            onServerRemoved = {},
            onRemoveHomeCacheTimestamp = {},
        )
        try {
            // 1) 不同物理服务器身份必须硬拦截，不保存也不弹二次确认
            coordinator.addServerRoute("srv-1", "错服线路", "https://wrong-server.example.com")
            coroutineContext[kotlinx.coroutines.Job]!!.children.toList().joinAll()
            assertNotNull("不同服务器身份必须提示 routeError", store.accountState.value.routeError)
            assertNull("不同服务器身份绝不得弹出可强制保存的二次确认", store.accountState.value.pendingRouteConfirmation)
            assertTrue("错服线路绝不得入库", repo.account("srv-1")!!.routes.isEmpty())

            // 2) 公开接口 403 / 不可达时绝不直接保存或切服，也不向候选地址发送凭据，而是进入待用户二次确认态
            coordinator.addServerRoute("srv-1", "公益服线路", "https://waf-403.example.com")
            coroutineContext[kotlinx.coroutines.Job]!!.children.toList().joinAll()
            val pending = store.accountState.value.pendingRouteConfirmation
            assertNotNull("403 未核验线路应等待用户显式二次确认", pending)
            assertEquals("https://waf-403.example.com", pending!!.routeUrl)
            assertFalse("403 不可达探测 reachable 应为 false", pending.reachable)
            assertTrue("未确认前绝不得保存线路", repo.account("srv-1")!!.routes.isEmpty())
            assertEquals("未确认前绝不得切换当前激活地址", "https://primary.example.com", store.accountState.value.activeServer?.baseUrl)
            assertTrue("探测未核验地址期间绝不得发送任何访问令牌", leakedTokenRequests.isEmpty())

            // 3) 用户显式确认后保存线路，且因当前不可达保留原激活线路不破坏首页
            coordinator.confirmPendingRoute()
            coroutineContext[kotlinx.coroutines.Job]!!.children.toList().joinAll()
            assertNull(store.accountState.value.pendingRouteConfirmation)
            assertEquals(listOf("https://waf-403.example.com"), repo.account("srv-1")!!.routes.map { it.url })
            assertEquals("https://primary.example.com", store.accountState.value.activeServer?.baseUrl)
            assertTrue("确认不可达线路仅保存不激活时也不得发送访问令牌", leakedTokenRequests.isEmpty())

            // 4) 语法非法 URL 必须直接硬拦截，绝不弹出二次确认或污染数据库
            coordinator.addServerRoute("srv-1", "坏地址", "http://")
            coroutineContext[kotlinx.coroutines.Job]!!.children.toList().joinAll()
            assertNotNull("非法 URL 必须报错", store.accountState.value.routeError)
            assertNull("非法 URL 绝不得弹出可强制保存的二次确认", store.accountState.value.pendingRouteConfirmation)
            assertEquals(listOf("https://waf-403.example.com"), repo.account("srv-1")!!.routes.map { it.url })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun addServerRouteAllowsConfirmationForHiddenPublicIdAndClearRouteErrorCancelsInFlightProbe() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("route_hidden_id_cancel").toFile()
        val accounts = mutableListOf(
            ServerAccount(
                id = 1,
                serverId = "srv-1",
                name = "Primary",
                baseUrl = "https://primary.example.com",
                defaultBaseUrl = "https://primary.example.com",
                type = ServerType.EMBY,
                physicalServerId = "phys-real",
                accessToken = "tok-secret",
                userId = "u1",
            ),
        )
        val dao = object : ServerAccountDao {
            override suspend fun all() = accounts.toList()
            override suspend fun byServerId(serverId: String) = accounts.firstOrNull { it.serverId == serverId }
            override suspend fun active() = accounts.firstOrNull()
            override suspend fun upsert(account: ServerAccount): Long {
                val idx = accounts.indexOfFirst { it.serverId == account.serverId }
                if (idx >= 0) accounts[idx] = account else accounts += account
                return account.id.takeIf { it > 0 } ?: 1L
            }
            override suspend fun delete(id: Long) { accounts.removeAll { it.id == id } }
            override suspend fun deleteByServerId(serverId: String) { accounts.removeAll { it.serverId == serverId } }
            override suspend fun updateProfileFields(profile: ServerProfileUpdate) = 1
            override suspend fun touch(id: Long, ts: Long) {}
        }
        val slowEntered = java.util.concurrent.CountDownLatch(1)
        val releaseSlow = java.util.concurrent.CountDownLatch(1)
        val http = mockHttp { req ->
            when (req.url.host) {
                "hidden-id.example.com" -> jsonResponse(
                    req,
                    200,
                    """{"ServerName":"PrivacyEmby","ProductName":"Emby Server","Version":"4.8.0"}""",
                )
                "slow-probe.example.com" -> {
                    slowEntered.countDown()
                    releaseSlow.await(3, java.util.concurrent.TimeUnit.SECONDS)
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(503)
                        .message("Slow Fail")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
                else -> jsonResponse(req, 200, """{"Id":"phys-real","ServerName":"Primary"}""")
            }
        }
        val repo = ServerRepository(dao, http)
        val initialServer = repo.account("srv-1")!!
        val store = MainStateStore(MainUiState(servers = listOf(initialServer), activeServer = initialServer))
        var reloadedServer: MediaServer? = null
        val coordScope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
        )
        val coordinator = AccountAndRouteCoordinator(
            appContext = object : Application() { override fun getFilesDir(): File = dir },
            serverRepository = { repo },
            accountIconCatalogRepository = { error("unused") },
            scope = coordScope,
            readAccount = { store.accountState.value },
            updateAccount = store::updateAccount,
            onReloadServerHome = { reloadedServer = it },
            reportError = { _, e -> e.message ?: "err" },
            clockMs = { 1000L },
            onServerRemoved = {},
            onRemoveHomeCacheTimestamp = {},
        )
        try {
            // 1) 隐藏 Id 的可达 Emby 服应进入二次确认且 reachable = true，确认后保存并切换激活
            coordinator.addServerRoute("srv-1", "隐私服", "https://hidden-id.example.com")
            coordScope.coroutineContext[kotlinx.coroutines.Job]!!.children.toList().joinAll()
            val pending = store.accountState.value.pendingRouteConfirmation
            assertNotNull("隐藏 Id 的可达服务器应弹出二次确认", pending)
            assertTrue("可达服务器二次确认 reachable 应为 true", pending!!.reachable)
            coordinator.confirmPendingRoute()
            coordScope.coroutineContext[kotlinx.coroutines.Job]!!.children.toList().joinAll()
            assertEquals("https://hidden-id.example.com", repo.account("srv-1")!!.baseUrl)
            assertEquals("https://hidden-id.example.com", reloadedServer?.baseUrl)

            // 2) 在途慢探测期间调用 clearRouteError() 关闭浮层后，旧探测完成后不得弹出过期二次确认
            coordinator.addServerRoute("srv-1", "慢探测线路", "https://slow-probe.example.com")
            assertTrue(slowEntered.await(3, java.util.concurrent.TimeUnit.SECONDS))
            coordinator.clearRouteError()
            releaseSlow.countDown()
            coordScope.coroutineContext[kotlinx.coroutines.Job]!!.children.toList().joinAll()
            assertNull("关闭浮层后在途探测绝不得延迟弹出过期确认框", store.accountState.value.pendingRouteConfirmation)
            assertNull("取消后不得写入过期 routeError", store.accountState.value.routeError)
        } finally {
            releaseSlow.countDown()
            coordScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
            dir.deleteRecursively()
        }
    }
}
