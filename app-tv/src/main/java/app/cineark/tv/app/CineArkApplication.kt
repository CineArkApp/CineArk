package app.cineark.tv.app

import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.crash.CrashHandler
import app.cineark.tv.core.crash.CrashReportActivity
import app.cineark.tv.core.crash.StartupGuard
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.MediaImageCacheKeyInterceptor
import app.cineark.tv.core.ui.theme.EmojiAvatarFetcher
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.decode.BitmapFactoryDecoder
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.util.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import okio.Path.Companion.toOkioPath
import java.io.File

/**
 * CineArk 应用入口。
 * 负责隔离 `:crash` 崩溃上报进程、初始化启动保护与崩溃日志落盘，以及显式注册 Coil 3 图片组件。
 */
class CineArkApplication : Application(), SingletonImageLoader.Factory {

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .fetcherCoroutineContext(Dispatchers.IO.limitedParallelism(3))
            .decoderCoroutineContext(Dispatchers.Default.limitedParallelism(2))
            .components {
                add(MediaImageCacheKeyInterceptor())
                add(EmojiAvatarFetcher.Factory())
                add(OkHttpNetworkFetcherFactory(callFactory = { graph.imageHttpClient }))
                add(BitmapFactoryDecoder.Factory(Semaphore(2)))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "coil3_disk_cache").toOkioPath())
                    .maxSizeBytes(CachePolicy.COIL_DISK_CACHE_MAX_BYTES)
                    .build()
            }
            .apply {
                if (BuildConfig.DEBUG) {
                    logger(object : Logger {
                        override var minLevel: Logger.Level = Logger.Level.Warn
                        override fun log(tag: String, level: Logger.Level, message: String?, throwable: Throwable?) {
                            val text = formatSanitizedCoilLog(tag, message, throwable)
                            if (level == Logger.Level.Error) {
                                Log.e("CineArkCoil", text)
                            } else if (level == Logger.Level.Warn) {
                                Log.w("CineArkCoil", text)
                            }
                        }
                    })
                }
            }
            .build()

    val graph: AppGraph by lazy { AppGraph(this) }

    @Volatile
    var isCrashProcess: Boolean = false
        private set

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        isCrashProcess = detectCrashProcess()
        if (isCrashProcess) return
        StartupGuard.recoveryCount = StartupGuard.read(this, BuildConfig.VERSION_NAME)
        StartupGuard.recoveryMode = StartupGuard.recoveryCount >= 2
        StartupGuard.startupCompleted = false
        CrashHandler.install(this, CrashReportActivity::class.java, BuildConfig.VERSION_NAME)
    }

    override fun onCreate() {
        super.onCreate()
        if (isCrashProcess || StartupGuard.recoveryMode) return
        StartupGuard.write(this, StartupGuard.recoveryCount, BuildConfig.VERSION_NAME)
    }

    private fun detectCrashProcess(): Boolean {
        val name = runCatching {
            if (Build.VERSION.SDK_INT >= 28) {
                Application.getProcessName()
            } else {
                val bytes = File("/proc/self/cmdline").readBytes()
                val end = bytes.indexOf(0.toByte())
                String(bytes, 0, if (end >= 0) end else bytes.size, Charsets.US_ASCII)
            }
        }.getOrNull()
        return name != null && name.endsWith(":crash")
    }
}

internal fun formatSanitizedCoilLog(tag: String, message: String?, throwable: Throwable?): String {
    val safeMessage = message?.let(CrashHandler::sanitizeCrashText)
    val safeStack = throwable?.let { CrashHandler.sanitizeCrashText(it.stackTraceToString()).trimEnd() }
    return if (safeStack.isNullOrEmpty()) "$tag: $safeMessage" else "$tag: $safeMessage\n$safeStack"
}
