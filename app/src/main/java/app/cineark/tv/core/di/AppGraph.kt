package app.cineark.tv.core.di

import android.content.Context
import androidx.room.withTransaction
import app.cineark.tv.core.auth.store.db.RemovedAccount
import app.cineark.tv.core.data.cache.LibraryCache
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.auth.AccountIconCatalogRepository
import app.cineark.tv.core.auth.DeviceIdentityStore
import app.cineark.tv.core.auth.store.db.AuthDatabase
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.DiskLruFileCache
import app.cineark.tv.core.data.cache.db.ContentCacheDatabase
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.core.data.home.HomeChartsRepository
import app.cineark.tv.core.player.db.IntroManualMarkDao
import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.core.player.db.PlaybackStateDatabase
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.danmaku.DanmakuRepository
import app.cineark.tv.feature.intro.IntroRepository
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 轻量级手写依赖注入容器，统一装配数据库、网络客户端与仓库实例。
 */
class AppGraph(private val ctx: Context) {

    private val sharedConnectionPool: okhttp3.ConnectionPool by lazy {
        okhttp3.ConnectionPool(10, 5, TimeUnit.MINUTES)
    }

    /** 两个调度器共享连接池和限流冷却时间，每台主机最多 3 路 API 和 2 路图片。 */
    val httpClient: OkHttpClient by lazy {
        val dispatcher = okhttp3.Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 3
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .addInterceptor(app.cineark.tv.core.data.net.RequestBackoff())
            .connectionPool(sharedConnectionPool)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host.lowercase()
                val needUa = req.header("User-Agent") == null
                val needDoubanRef = req.header("Referer") == null &&
                    (host == "douban.com" || host.endsWith(".douban.com") || host.endsWith(".doubanio.com"))
                val next = if (needUa || needDoubanRef) {
                    req.newBuilder().apply {
                        if (needUa) header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}")
                        if (needDoubanRef) header("Referer", "https://m.douban.com/")
                    }.build()
                } else {
                    req
                }
                chain.proceed(next)
            }
            .build()
    }

    /** 图片队列与 API 隔离，滚屏不占用 API 槽位。 */
    val imageHttpClient: OkHttpClient by lazy {
        val imageDispatcher = okhttp3.Dispatcher().apply {
            maxRequests = 24
            maxRequestsPerHost = 2
        }
        httpClient.newBuilder()
            .dispatcher(imageDispatcher)
            .build()
    }

    /** 拖动预览单独排队，复用连接池与服务端限流状态。 */
    val previewHttpClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .dispatcher(okhttp3.Dispatcher().apply {
                maxRequests = 3
                maxRequestsPerHost = 1
            })
            .callTimeout(8, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    /** 流媒体专用调度器（与 API maxRequestsPerHost=3 隔离，同时跨播放器/预取/预告片复用）。 */
    val streamingDispatcher: okhttp3.Dispatcher get() = sharedStreamingDispatcher

    /** 流媒体专用连接池（供预取预热的 TCP/TLS 连接被播放器直接复用，避免逐次建池泄漏）。 */
    val streamingConnectionPool: okhttp3.ConnectionPool get() = sharedStreamingConnectionPool

    private val cacheSwrScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val authDb: AuthDatabase by lazy { AuthDatabase.get(ctx) }
    val cacheDb: ContentCacheDatabase by lazy { ContentCacheDatabase.get(ctx) }
    val playbackDb: PlaybackStateDatabase by lazy { PlaybackStateDatabase.get(ctx) }
    val settingsStore: AppSettingsStore by lazy { AppSettingsStore.get(ctx) }

    val serverAccountDao: ServerAccountDao by lazy { authDb.serverAccountDao() }
    val metadataCacheDao: MetadataCacheDao by lazy { cacheDb.metadataCacheDao() }
    val playbackPositionDao: PlaybackPositionDao by lazy { playbackDb.playbackPositionDao() }
    val introManualMarkDao: IntroManualMarkDao by lazy { playbackDb.introManualMarkDao() }

    val danmakuDiskCache: DiskLruFileCache by lazy {
        DiskLruFileCache(
            dir = File(ctx.cacheDir, "danmaku_cache"),
            maxBytes = CachePolicy.DANMAKU_DISK_CACHE_MAX_BYTES,
            fileExt = "dm.gz",
        )
    }
    val bifDiskCache: DiskLruFileCache by lazy {
        DiskLruFileCache(
            dir = File(ctx.cacheDir, "bif_cache"),
            maxBytes = CachePolicy.BIF_DISK_CACHE_MAX_BYTES,
            fileExt = "bif",
        )
    }
    val danmakuRepository: DanmakuRepository by lazy {
        DanmakuRepository(
            http = httpClient,
            diskCache = danmakuDiskCache,
            dandanAppIdProvider = {
                settingsStore.state.value.dandanAppId.trim().ifBlank { BuildConfig.DANDAN_APP_ID.trim() }
            },
            dandanAppSecretProvider = {
                settingsStore.state.value.dandanAppSecret.trim().ifBlank { BuildConfig.DANDAN_APP_SECRET.trim() }
            },
        )
    }
    val introRepository: IntroRepository by lazy {
        IntroRepository(
            http = httpClient,
            cache = metadataCacheDao,
        )
    }

    val serverRepository: ServerRepository by lazy {
        ServerRepository(
            dao = serverAccountDao,
            deleteAccount = ::removeAccount,
            syncStore = { playbackDb.playbackPositionDao() },
            http = httpClient,
            filesDir = ctx.filesDir,
            deviceIdProvider = { DeviceIdentityStore.getDeviceId(ctx) },
        )
    }
    private suspend fun removeAccount(id: String) {
        authDb.withTransaction {
            if (serverAccountDao.byServerId(id) == null) return@withTransaction
            authDb.removedAccountDao().enqueue(RemovedAccount(id))
            serverAccountDao.deleteByServerId(id)
        }
        finishAccountCleanup()
    }

    internal suspend fun finishAccountCleanup() {
        val queue = authDb.removedAccountDao()
        for (id in queue.pending()) {
            try {
                serverRepository.progressSync.clearAccount(id)
                val remaining = serverAccountDao.all().map { it.serverId }.toSet()
                LibraryCache.removeAccount(ctx, id, remaining)
                ctx.getSharedPreferences("cineark_recent_library_views", Context.MODE_PRIVATE).edit().remove(id).apply()
                queue.finish(id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("CineArk", "账号清理稍后重试", e)
            }
        }
    }

    val accountIconCatalogRepository: AccountIconCatalogRepository by lazy {
        AccountIconCatalogRepository(http = httpClient, filesDir = ctx.filesDir, avatarHttp = imageHttpClient)
    }
    val metadataRepository: MetadataRepository by lazy {
        MetadataRepository(
            cache = metadataCacheDao,
            http = httpClient,
            tmdbKeyProvider = {
                resolveTmdbKey(settingsStore.state.value.tmdbApiKey, BuildConfig.TMDB_API_KEY)
            },
            languageProvider = {
                resolveTmdbLanguage(settingsStore.state.value.preferredMetadataLang)
            },
            swrScope = cacheSwrScope,
        )
    }
    val homeChartsRepository: HomeChartsRepository by lazy {
        HomeChartsRepository.fromContext(
            ctx = ctx,
            http = httpClient,
            tmdbKeyProvider = {
                resolveTmdbKey(settingsStore.state.value.tmdbApiKey, BuildConfig.TMDB_API_KEY)
            },
            languageProvider = {
                resolveTmdbLanguage(settingsStore.state.value.preferredMetadataLang)
            },
        )
    }

    companion object {
        /** 全应用共享的流媒体专用调度器（与 API/图片队列完全隔离，零逐次建池/线程泄漏）。 */
        internal val sharedStreamingDispatcher: okhttp3.Dispatcher by lazy {
            okhttp3.Dispatcher().apply {
                maxRequests = 16
                maxRequestsPerHost = 6
            }
        }

        /** 全应用共享的流媒体专用连接池（保证 MediaPrefetcher 预热的连接被 PlayerController 直接复用）。 */
        internal val sharedStreamingConnectionPool: okhttp3.ConnectionPool by lazy {
            okhttp3.ConnectionPool(6, 5, TimeUnit.MINUTES)
        }

        /** 解析 TMDB API Key：优先用户设置项，回退到构建期注入的 BuildConfig.TMDB_API_KEY。 */
        internal fun resolveTmdbKey(userKey: String, buildKey: String): String =
            userKey.trim().ifBlank { buildKey.trim() }

        /** 将应用语言设置映射为 TMDB API 语言代码。 */
        internal fun resolveTmdbLanguage(prefLang: String): String = when (prefLang.lowercase()) {
            "en" -> "en-US"
            "ja" -> "ja-JP"
            else -> "zh-CN"
        }
    }
}
