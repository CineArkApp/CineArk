package app.cineark.tv.feature.home

import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.details.DetailsMetadataLoader
import app.cineark.tv.feature.details.DetailsSnapshotStack
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.ExternalIds
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DetailsUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class HeroTrailerCoordinatorTest {

    private class EmptyDao : ServerAccountDao {
        override suspend fun all(): List<ServerAccount> = emptyList()
        override suspend fun byServerId(serverId: String): ServerAccount? = null
        override suspend fun active(): ServerAccount? = null
        override suspend fun upsert(account: ServerAccount): Long = 1L
        override suspend fun delete(id: Long) = Unit
        override suspend fun deleteByServerId(serverId: String) = Unit
        override suspend fun updateProfileFields(profile: ServerProfileUpdate) = 0
        override suspend fun touch(id: Long, ts: Long) = Unit
    }

    private fun mockHttp(handler: (Request) -> Pair<Int, String>): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val (code, body) = handler(req)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "ERR")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

    @Test
    fun capsLocalTrailerPlaySourceRpcsAndExcludesFailedUrlFromCacheWriteback() = runBlocking {
        val playbackInfoCalls = AtomicInteger()
        val releaseSecondTrailer = CountDownLatch(1)
        val firstTrailerPublished = CountDownLatch(1)
        val server = MediaServer("s1", "公益服", "https://emby.test", ServerType.EMBY, "tok", "u1")
        val http = mockHttp { req ->
            val path = req.url.encodedPath
            when {
                path.endsWith("/LocalTrailers") -> 200 to """[
                    {"Id":"lt1","Name":"T1","Type":"Trailer"},
                    {"Id":"lt2","Name":"T2","Type":"Trailer"},
                    {"Id":"lt3","Name":"T3","Type":"Trailer"},
                    {"Id":"lt4","Name":"T4","Type":"Trailer"},
                    {"Id":"lt5","Name":"T5","Type":"Trailer"}
                ]"""
                path.contains("/PlaybackInfo") -> {
                    val callNum = playbackInfoCalls.incrementAndGet()
                    if (callNum == 2) {
                        firstTrailerPublished.await(3, TimeUnit.SECONDS)
                        releaseSecondTrailer.await(3, TimeUnit.SECONDS)
                    }
                    200 to """{"PlaySessionId":"ps-$callNum","MediaSources":[{"Id":"ms-$callNum","Container":"mp4","Path":"https://cdn.test/local-$callNum.mp4","IsRemote":true,"SupportsDirectPlay":true}]}"""
                }
                else -> 200 to "{}"
            }
        }
        val repo = ServerRepository(EmptyDao(), http)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val item = LibraryItem("m1", "测试电影", ItemType.MOVIE)
            val coordinator = HeroTrailerCoordinator(
                serverRepository = { repo },
                metadataRepository = { error("skip meta") },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                readHeroItems = { listOf(item) },
                readActiveServer = { server },
                currentEpoch = { 1L },
                clockMs = { 1_000_000L },
            )

            coordinator.onHeroItemFocused(item)
            // 等待第 1 条本地预告片流发布后立即报告其播放失败，再放行后续预告片解析
            repeat(80) {
                if (coordinator.heroTrailerUrl.value != null) return@repeat
                delay(25)
            }
            val firstUrl = coordinator.heroTrailerUrl.value
            assertTrue("首条预告片应就绪", firstUrl != null)
            firstTrailerPublished.countDown()
            coordinator.onHeroTrailerPlaybackError(firstUrl!!)
            releaseSecondTrailer.countDown()

            repeat(80) {
                if (coordinator.heroTrailerUrls.value.size >= 2) return@repeat
                delay(25)
            }
            // 等协程完成缓存写入
            delay(150)

            assertEquals("无远程直链时最多只查 3 条本地预告片 playSource", 3, playbackInfoCalls.get())
            assertFalse("已失败的预告片 URL 不得留在活跃队列", firstUrl in coordinator.heroTrailerUrls.value)

            // 切走再切回同一条目，命中缓存时绝不能复活之前已失败的 URL
            coordinator.onHeroItemFocused(LibraryItem("m2", "其它", ItemType.MOVIE))
            coordinator.onHeroItemFocused(item)
            assertFalse("回写缓存不得复活已失败的预告片 URL", firstUrl in coordinator.heroTrailerUrls.value)
            assertTrue("其余可用预告片应从缓存恢复", coordinator.heroTrailerUrls.value.isNotEmpty())
        } finally {
            firstTrailerPublished.countDown()
            releaseSecondTrailer.countDown()
            scope.cancel()
        }
    }

    @Test
    fun loadExternalVideosCommitsEvenWhenMetadataInstanceReplacesMidFlight() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val http = mockHttp {
            entered.countDown()
            release.await(3, TimeUnit.SECONDS)
            200 to """
                {
                  "data": {
                    "title": {
                      "primaryVideos": {
                        "edges": [
                          {
                            "node": {
                              "id": "vi1",
                              "name": { "value": "Official Trailer" },
                              "contentType": { "displayName": { "value": "Trailer" } },
                              "playbackURLs": [
                                { "url": "https://imdb-video.media-imdb.com/hd720.mp4", "videoMimeType": "MP4", "videoDefinition": "DEF_720p" }
                              ]
                            }
                          }
                        ]
                      }
                    }
                  }
                }
            """.trimIndent()
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val item = LibraryItem("m-race", "竞态电影", ItemType.MOVIE, imdbId = "tt1234567")
            var details = DetailsUiState(
                currentItem = item,
                metadata = AggregatedMetadata(title = "竞态电影", externalIds = ExternalIds(imdb = "tt1234567")),
            )
            val loader = DetailsMetadataLoader(
                serverRepository = { ServerRepository(EmptyDao(), http) },
                metadataRepository = { error("unused") },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                readAccount = { AccountUiState() },
                readDetails = { details },
                updateDetails = { fn -> details = fn(details) },
                currentEpoch = { 1L },
                playbackReturn = DetailsSnapshotStack(),
                onSchedulePrefetch = { _, _ -> },
                onSetDetailJob = {},
            )

            loader.loadExternalVideos()
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            // 请求飞行中模拟评分聚合刷入新的 metadata 实例（同一 currentItem.id）
            details = details.copy(
                metadata = AggregatedMetadata(title = "竞态电影（已刷新评分）", externalIds = ExternalIds(imdb = "tt1234567")),
            )
            release.countDown()

            repeat(80) {
                if (details.externalVideos.isNotEmpty()) return@repeat
                delay(20)
            }
            assertEquals(1, details.externalVideos.size)
            assertEquals("https://imdb-video.media-imdb.com/hd720.mp4", details.externalVideos.single().url)
        } finally {
            release.countDown()
            scope.cancel()
        }
    }

    @Test
    fun onHeroItemFocusedWithFetchTrailersFalseRefreshesMetadataWithoutFetchingTrailers() = runBlocking {
        var trailerHits = 0
        val http = mockHttp { req ->
            val path = req.url.encodedPath
            when {
                path.contains("/Trailers") || path.contains("douban") || path.contains("imdb") -> {
                    trailerHits++
                    200 to "{}"
                }
                path.contains("/3/movie/101") -> 200 to """{"id":101,"title":"影片 A","genres":[{"id":1,"name":"科幻"}],"vote_average":8.2}"""
                path.contains("/3/movie/202") -> 200 to """{"id":202,"title":"影片 B","genres":[{"id":2,"name":"悬疑"}],"vote_average":8.9}"""
                else -> 200 to "{}"
            }
        }
        val emptyMetaDao = object : app.cineark.tv.core.data.cache.db.MetadataCacheDao {
            override suspend fun get(p: String, k: String): app.cineark.tv.core.data.cache.db.MetadataCache? = null
            override suspend fun put(entry: app.cineark.tv.core.data.cache.db.MetadataCache) {}
            override suspend fun prune(cutoff: Long) {}
            override suspend fun pruneExpired(nowMs: Long) {}
            override suspend fun clearProvider(p: String) {}
            override suspend fun clearAllTables() {}
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val heroA = LibraryItem("h-a", "影片 A", ItemType.MOVIE, year = 2024, tmdbId = "101")
            val heroB = LibraryItem("h-b", "影片 B", ItemType.MOVIE, year = 2025, tmdbId = "202")
            val metaRepo = MetadataRepository(cache = emptyMetaDao, http = http, tmdbKey = "test-tmdb-key")
            val server = MediaServer("s1", "Srv", "https://emby.test", ServerType.EMBY, "tok", "u1")
            val coordinator = HeroTrailerCoordinator(
                serverRepository = { ServerRepository(EmptyDao(), http) },
                metadataRepository = { metaRepo },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                readHeroItems = { listOf(heroA, heroB) },
                readActiveServer = { server },
                currentEpoch = { 1L },
                clockMs = { 1_000L },
                autoPlayHeroTrailerProvider = { false },
            )
            coordinator.onHeroItemFocused(heroA)
            repeat(80) {
                if (coordinator.heroMetadataItemId.value == heroA.id) return@repeat
                delay(25)
            }
            assertEquals(listOf("科幻"), coordinator.heroMetadata.value?.genres)
            assertEquals(heroA.id, coordinator.heroMetadataItemId.value)
            assertNull(coordinator.heroTrailerUrl.value)

            coordinator.onHeroItemFocused(heroB)
            // 切换瞬间先清空旧条目元数据，避免短暂展示上一条评分/类型
            assertNull(coordinator.heroMetadataItemId.value)
            repeat(80) {
                if (coordinator.heroMetadataItemId.value == heroB.id) return@repeat
                delay(25)
            }
            assertEquals(listOf("悬疑"), coordinator.heroMetadata.value?.genres)
            assertEquals(heroB.id, coordinator.heroMetadataItemId.value)
            assertNull(coordinator.heroTrailerUrl.value)
            assertEquals("关闭自动预告片时不得发起预告片网络请求", 0, trailerHits)
        } finally {
            scope.cancel()
        }
    }
}
