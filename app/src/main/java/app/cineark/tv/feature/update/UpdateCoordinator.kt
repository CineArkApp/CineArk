package app.cineark.tv.feature.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 更新协调器（重写）：下载 APK → FileProvider URI 授予 → 触发安装 → 等回执。
 * 回执由 core.data.update.UpdateInstallResultReceiver 接收。
 */
object UpdateCoordinator {

    suspend fun downloadAndInstall(ctx: Context, release: GithubReleaseUpdater.Release) {
        val apk = withContext(Dispatchers.IO) { download(ctx, release) }
        install(ctx, apk)
    }

    private fun download(ctx: Context, release: GithubReleaseUpdater.Release): File {
        val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
        val f = File(dir, "cineark-${release.tag}.apk")
        val req = okhttp3.Request.Builder().url(release.apkUrl).build()
        okhttp3.OkHttpClient().newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "下载失败 HTTP ${resp.code}" }
            resp.body!!.byteStream().use { input -> f.outputStream().use { input.copyTo(it) } }
        }
        return f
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
        // 更新完成：清缓存、提示重启（真实：通知 MainActivity 刷新）。
        ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
    }
}
