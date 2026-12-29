package app.cineark.tv.feature.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.core.content.pm.PackageInfoCompat
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.data.update.UpdateApkCache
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

    private val SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")

    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(false)
            .build()
    }

    suspend fun downloadAndInstall(
        ctx: Context,
        release: GithubReleaseUpdater.Release,
        http: OkHttpClient? = null,
        onProgress: ((Int) -> Unit)? = null,
    ): UpdateInstallOutcome {
        val expectedSha = release.sha256?.trim()?.takeIf { it.matches(SHA256_REGEX) }
            ?: error("缺少有效校验信息")
        require(release.size > 0L) { "安装包大小无效" }
        require(release.apkUrl.startsWith("https://")) { "安装包地址不安全" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ctx.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${ctx.packageName}".toUri(),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(permIntent)
            return UpdateInstallOutcome.PERMISSION_REQUIRED
        }
        val client = (http ?: downloadClient).newBuilder()
            .followRedirects(true)
            .followSslRedirects(false)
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
        val tmp = File.createTempFile("cineark-$safeTag-", ".tmp.apk", dir)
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
                                check(copied + read <= release.size) { "安装包超过清单大小" }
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
            check(tmp.length() == release.size) { "安装包长度不符" }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            check(actualSha.equals(expectedSha, ignoreCase = true)) { "安装包校验失败" }
            verifyArchive(ctx, tmp, release)
            context.ensureActive()
            if (target.exists()) target.delete()
            check(tmp.renameTo(target)) { "保存安装包失败" }
            return target
        } catch (t: Throwable) {
            cancelled.set(true)
            runCatching { tmp.delete() }
            throw t
        }
    }

    internal fun <T> verifyIdentity(
        release: GithubReleaseUpdater.Release,
        installedPackage: String, installedCode: Long, installedSigners: Set<T>,
        archivePackage: String, archiveCode: Long, archiveVersion: String?, archiveSigners: Set<T>,
        channel: String,
    ) {
        require(archivePackage == installedPackage) { "安装包与当前应用不匹配" }
        require(archiveCode == release.versionCode && archiveCode > installedCode &&
            !archiveVersion.isNullOrBlank() && release.tag == "$channel-v$archiveVersion") { "安装包版本不匹配" }
        require(installedSigners.isNotEmpty() && installedSigners == archiveSigners) { "安装包签名不匹配" }
    }

    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("InlinedApi")
    internal fun packageSignersQueryFlags(sdkInt: Int = Build.VERSION.SDK_INT): Int =
        if (sdkInt >= 28) {
            // Android 9 (API 28) PackageManager.getPackageArchiveInfo 存在 AOSP 缺陷：
            // 仅传 GET_SIGNING_CERTIFICATES 时未触发 collectCertificates 导致 signingInfo 为空，
            // 需同时附带 GET_SIGNATURES 并做双路提取兜底。
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        } else {
            PackageManager.GET_SIGNATURES
        }

    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("NewApi")
    internal fun extractPackageSigners(
        info: PackageInfo,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Set<android.content.pm.Signature> {
        if (sdkInt >= 28) {
            val modern = info.signingInfo?.apkContentsSigners?.takeIf { it.isNotEmpty() }
            if (modern != null) return modern.toSet()
        }
        return info.signatures?.takeIf { it.isNotEmpty() }?.toSet().orEmpty()
    }

    private fun verifyArchive(ctx: Context, file: File, release: GithubReleaseUpdater.Release) {
        val pm = ctx.packageManager
        val flags = packageSignersQueryFlags()
        val installed = pm.getPackageInfo(ctx.packageName, flags)
        val apk = requireNotNull(pm.getPackageArchiveInfo(file.absolutePath, flags)) { "无法读取安装包" }
        verifyIdentity(
            release, ctx.packageName, PackageInfoCompat.getLongVersionCode(installed), extractPackageSigners(installed),
            apk.packageName, PackageInfoCompat.getLongVersionCode(apk), apk.versionName, extractPackageSigners(apk),
            clientPlatform.flavorTag,
        )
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
        UpdateApkCache.clearUpdateApks(ctx)
    }

    /** 清理残留的临时下载文件与已过期的历史安装包（避免 ACTION_VIEW 安装后安装包永久占用缓存）。 */
    fun pruneStaleApks(
        ctx: Context,
        maxAgeMs: Long = 24L * 60 * 60 * 1000L,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        UpdateApkCache.pruneStaleUpdateApks(ctx, maxAgeMs = maxAgeMs, nowMs = nowMs)
    }
}
