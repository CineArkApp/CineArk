package app.cineark.tv.feature.update

import android.content.Context
import android.os.Build
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.data.net.execute
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * GitHub Releases 自动更新检查通道（CineArkApp/CineArk）。
 * 崩溃上报仍保留占位常量，默认不外发任何崩溃日志。
 */
object GithubReleaseUpdater {

    const val GITHUB_OWNER: String = "CineArkApp"
    const val GITHUB_REPO: String = "CineArk"

    /** GitHub Releases 最新正式版查询地址。 */
    const val UPDATE_FEED_URL_PLACEHOLDER: String =
        "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

    /** 自有崩溃上报地址占位符（留空表示未配置上报通道）。 */
    const val CRASH_REPORT_URL_PLACEHOLDER: String = ""

    private val defaultHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val json = Json { ignoreUnknownKeys = true }

    data class Release(
        val tag: String,
        val apkUrl: String,
        val notes: String,
        val size: Long,
        val assetName: String = "",
        val sha256: String? = null,
    )

    internal data class ReleaseAsset(
        val name: String,
        val downloadUrl: String,
        val size: Long,
    )

    fun isConfigured(): Boolean = UPDATE_FEED_URL_PLACEHOLDER.isNotBlank()

    /** 语义化版本比较：remote > current 返回正数，相等返回 0，小于返回负数。 */
    internal fun compareSemVer(remoteTag: String, currentVersion: String): Int {
        val remote = parseSemVer(remoteTag)
        val current = parseSemVer(currentVersion)
        val maxLen = maxOf(remote.core.size, current.core.size)
        for (i in 0 until maxLen) {
            val r = remote.core.getOrElse(i) { 0 }
            val c = current.core.getOrElse(i) { 0 }
            if (r != c) return r.compareTo(c)
        }
        return when {
            remote.preRelease == null && current.preRelease == null -> 0
            remote.preRelease == null -> 1
            current.preRelease == null -> -1
            else -> comparePreRelease(remote.preRelease, current.preRelease)
        }
    }

    fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean =
        compareSemVer(remoteTag, currentVersion) > 0

    private data class ParsedSemVer(val core: List<Int>, val preRelease: String?)

    private fun parseSemVer(raw: String): ParsedSemVer {
        val trimmed = raw.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val dashIdx = trimmed.indexOf('-')
        val corePart = if (dashIdx >= 0) trimmed.substring(0, dashIdx) else trimmed
        val prePart = if (dashIdx >= 0) trimmed.substring(dashIdx + 1).takeIf { it.isNotBlank() } else null
        val nums = corePart.split('.').map { seg ->
            seg.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }.ifEmpty { listOf(0) }
        return ParsedSemVer(nums, prePart)
    }

    private fun comparePreRelease(a: String, b: String): Int {
        val aParts = a.split('.')
        val bParts = b.split('.')
        val len = maxOf(aParts.size, bParts.size)
        for (i in 0 until len) {
            val ap = aParts.getOrNull(i) ?: return -1
            val bp = bParts.getOrNull(i) ?: return 1
            if (ap == bp) continue
            val an = ap.toIntOrNull()
            val bn = bp.toIntOrNull()
            return when {
                an != null && bn != null -> an.compareTo(bn)
                an != null -> -1
                bn != null -> 1
                else -> ap.compareTo(bp, ignoreCase = true)
            }
        }
        return 0
    }

    /** 按设备支持 ABI 优先级挑选最佳 APK（支持 arm64-v8a / armeabi-v7a 分包及通用包兜底）。 */
    internal fun selectApkAsset(assets: List<ReleaseAsset>, supportedAbis: List<String>): ReleaseAsset? {
        val apks = assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) && it.downloadUrl.isNotBlank()
        }
        if (apks.isEmpty()) return null
        for (abi in supportedAbis) {
            val normalized = abi.trim().lowercase()
            if (normalized.isEmpty()) continue
            apks.firstOrNull { it.name.lowercase().contains(normalized) }?.let { return it }
        }
        // 未命中设备 ABI 列表时优先通用包（不含特定 ABI 后缀）
        val knownAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        apks.firstOrNull { asset ->
            val lower = asset.name.lowercase()
            knownAbis.none { it in lower }
        }?.let { return it }
        return apks.firstOrNull()
    }

    /** 解析 GitHub Release 附件 SHA256SUMS.txt 中指定文件名的校验摘要。 */
    internal fun parseSha256Sums(content: String, assetName: String): String? {
        if (content.isBlank() || assetName.isBlank()) return null
        val target = assetName.trim()
        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val parts = line.split(Regex("\\s+"), limit = 2)
            if (parts.size < 2) continue
            val hash = parts[0].trim().lowercase()
            val fileName = parts[1].trim().removePrefix("*").substringAfterLast('/')
            if (hash.length == 64 && hash.all { it in '0'..'9' || it in 'a'..'f' } &&
                fileName.equals(target, ignoreCase = true)
            ) {
                return hash
            }
        }
        return null
    }

    internal fun parseAssetsFromJson(rawJson: String): List<ReleaseAsset> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
        val arr = root["assets"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val o = elem as? JsonObject ?: return@mapNotNull null
            val name = o.str("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val url = o.str("browser_download_url").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val size = (o["size"] as? JsonPrimitive)?.longOrNull ?: 0L
            ReleaseAsset(name = name, downloadUrl = url, size = size)
        }
    }

    internal fun parseReleaseJson(
        rawJson: String,
        supportedAbis: List<String>,
        sha256Text: String? = null,
    ): Release? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val isDraft = (root["draft"] as? JsonPrimitive)?.booleanOrNull ?: false
        if (isDraft) return null
        val tag = root.str("tag_name").takeIf { it.isNotBlank() } ?: return null
        val assets = parseAssetsFromJson(rawJson)
        val picked = selectApkAsset(assets, supportedAbis) ?: return null
        val notes = root.str("body")
        val sha256 = sha256Text?.let { parseSha256Sums(it, picked.name) }
        return Release(
            tag = tag,
            apkUrl = picked.downloadUrl,
            notes = notes,
            size = picked.size,
            assetName = picked.name,
            sha256 = sha256,
        )
    }

    private fun githubRequest(url: String): Request =
        Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}")
            .build()

    /** 拉取 GitHub 最新正式 Release 并自动匹配当前设备 ABI 与 SHA256SUMS.txt 校验和。 */
    suspend fun latestRelease(
        http: OkHttpClient = defaultHttpClient,
        supportedAbis: List<String> = Build.SUPPORTED_ABIS?.toList().orEmpty(),
        apiUrl: String = UPDATE_FEED_URL_PLACEHOLDER,
    ): Release? {
        if (apiUrl.isBlank()) return null
        val rawBody = runCatching {
            http.execute(githubRequest(apiUrl)) { resp ->
                if (!resp.isSuccessful) return@execute null
                resp.body?.string()
            }
        }.getOrNull() ?: return null
        val assets = parseAssetsFromJson(rawBody)
        val shaAsset = assets.firstOrNull { it.name.equals("SHA256SUMS.txt", ignoreCase = true) }
        val shaText = if (shaAsset != null) {
            runCatching {
                http.execute(githubRequest(shaAsset.downloadUrl)) { resp ->
                    if (!resp.isSuccessful) null else resp.body?.string()
                }
            }.getOrNull()
        } else null
        return parseReleaseJson(rawBody, supportedAbis, shaText)
    }

    /** 占位：未配置自有上报地址前不外发任何崩溃日志。 */
    fun reportCrash(ctx: Context, message: String) {
        // 占位：暂未配置崩溃上报通道
    }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull ?: ""
}
