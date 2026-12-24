package app.cineark.tv.feature.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import app.cineark.tv.core.data.net.execute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 更新协调器：权限检查 → 流式下载（带进度与 SHA-256 校验）→ 原子落盘 → FileProvider 触发安装。
 * 回执由 core.data.update.UpdateInstallResultReceiver 接收。
 */
object UpdateCoordinator {

    enum class UpdateInstallOutcome { LAUNCHED_INSTALLER, PERMISSION_REQUIRED }

    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun downloadAndInstall(
        ctx: Context,
        release: GithubReleaseUpdater.Release,
        http: OkHttpClient? = null,
        onProgress: ((Int) -> Unit)? = null,
    ): UpdateInstallOutcome {
        val expectedSha = release.sha256?.trim()?.takeIf { it.isNotEmpty() }
            ?: error("缺少校验信息")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ctx.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${ctx.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(permIntent)
            return UpdateInstallOutcome.PERMISSION_REQUIRED
        }
        val client = (http ?: downloadClient).newBuilder()
            .followRedirects(true)
            .followSslRedirects(true)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
        val apk = withContext(Dispatchers.IO) { download(ctx, release, expectedSha, client, onProgress) }
        install(ctx, apk)
        return UpdateInstallOutcome.LAUNCHED_INSTALLER
    }

    private suspend fun download(
        ctx: Context,
        release: GithubReleaseUpdater.Release,
        expectedSha: String,
        client: OkHttpClient,
        onProgress: ((Int) -> Unit)?,
    ): File {
        val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
        val safeTag = release.tag.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, "cineark-$safeTag.apk")
        val req = Request.Builder()
            .url(release.apkUrl)
            .header("Accept", "application/octet-stream")
            .build()
        val digest = MessageDigest.getInstance("SHA-256")
        val context = currentCoroutineContext()
        val cancelled = AtomicBoolean(false)
        val tmp = File.createTempFile("cineark-$safeTag-", ".apk.tmp", dir)
        try {
            client.execute(req) { resp ->
                if (cancelled.get()) return@execute
                check(resp.isSuccessful) { "下载失败 HTTP ${resp.code}" }
                val body = resp.body ?: error("安装包响应为空")
                val totalBytes = if (body.contentLength() > 0L) body.contentLength() else release.size
                var copied = 0L
                var lastPct = -2
                body.byteStream().use { input ->
                    if (cancelled.get()) return@execute
                    context.ensureActive()
                    tmp.outputStream().use { output ->
                        try {
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                if (cancelled.get()) return@execute
                                context.ensureActive()
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                digest.update(buf, 0, read)
                                copied += read
                                if (totalBytes > 0L && onProgress != null) {
                                    val pct = ((copied * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                    if (pct >= lastPct + 2 || pct == 100) {
                                        lastPct = pct
                                        onProgress(pct)
                                    }
                                }
                            }
                            output.flush()
                        } finally {
                            if (cancelled.get()) runCatching { tmp.delete() }
                        }
                    }
                }
            }
            context.ensureActive()
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            check(actualSha.equals(expectedSha, ignoreCase = true)) { "安装包校验失败" }
            if (target.exists()) target.delete()
            check(tmp.renameTo(target)) { "保存安装包失败" }
            @Suppress("DEPRECATION")
            val archive = ctx.packageManager.getPackageArchiveInfo(target.absolutePath, 0)
            if (archive?.packageName != ctx.packageName) {
                target.delete()
                error("安装包不匹配")
            }
            return target
        } catch (t: Throwable) {
            cancelled.set(true)
            runCatching { tmp.delete() }
            throw t
        }
    }

    private fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.provider", apk)
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(i)
    }

    fun onUpdated(ctx: Context) {
        // 更新成功只清理安装包，保留图片、弹幕和拖动预览缓存。
        File(ctx.cacheDir, "update").listFiles()?.forEach { file ->
            if (file.isFile && file.name.startsWith("cineark-") &&
                (file.name.endsWith(".apk") || file.name.endsWith(".apk.tmp"))
            ) file.delete()
        }
    }

    /** 清理残留的临时下载文件与已过期的历史安装包（避免 ACTION_VIEW 安装后安装包永久占用缓存）。 */
    fun pruneStaleApks(
        ctx: Context,
        maxAgeMs: Long = 24L * 60 * 60 * 1000L,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val dir = File(ctx.cacheDir, "update")
        if (!dir.isDirectory) return
        val cutoff = nowMs - maxAgeMs
        dir.listFiles()?.forEach { file ->
            if (!file.isFile || !file.name.startsWith("cineark-")) return@forEach
            val isStaleTmp = file.name.endsWith(".apk.tmp") && file.lastModified() < nowMs - 10L * 60 * 1000L
            val isExpiredApk = file.name.endsWith(".apk") && file.lastModified() < cutoff
            if (isStaleTmp || isExpiredApk) {
                runCatching { file.delete() }
            }
        }
    }
}
