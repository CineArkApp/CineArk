package app.cineark.tv.feature.update

import android.content.Context
import android.os.Build
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.data.net.RequestBackoffException
import app.cineark.tv.core.data.net.execute
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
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

    /** GitHub Releases 网页最新正式版入口（302 跳转至 /releases/tag/<tag>，不计入 api.github.com 匿名限流）。 */
    const val WEB_LATEST_RELEASE_URL: String =
        "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

    /** 自有崩溃上报地址占位符（留空表示未配置上报通道）。 */
    const val CRASH_REPORT_URL_PLACEHOLDER: String = ""

    private const val MAX_WEB_REDIRECTS = 3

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

    enum class FailureReason {
        NOT_CONFIGURED,
        RATE_LIMITED,
        NETWORK_ERROR,
        HTTP_ERROR,
        INVALID_RESPONSE,
        NO_COMPATIBLE_ASSET,
        MISSING_CHECKSUM,
    }

    sealed interface CheckResult {
        data class Success(val release: Release) : CheckResult
        data class Failure(val reason: FailureReason, val detail: String? = null) : CheckResult
    }

    fun formatFailureMessage(failure: CheckResult.Failure): String = when (failure.reason) {
        FailureReason.NOT_CONFIGURED -> "未配置更新"
        FailureReason.RATE_LIMITED -> "GitHub 限流，请稍后重试或切换网络"
        FailureReason.NETWORK_ERROR -> "无法连接 GitHub，请检查网络"
        FailureReason.HTTP_ERROR -> failure.detail?.takeIf { it.isNotBlank() }
            ?.let { "更新服务异常 ($it)" }
            ?: "更新服务异常，请稍后重试"
        FailureReason.NO_COMPATIBLE_ASSET -> "暂无适配当前设备的安装包"
        FailureReason.MISSING_CHECKSUM -> "校验文件缺失，请稍后重试"
        FailureReason.INVALID_RESPONSE -> "未获取到有效版本信息"
    }

    fun isConfigured(): Boolean =
        UPDATE_FEED_URL_PLACEHOLDER.isNotBlank() || WEB_LATEST_RELEASE_URL.isNotBlank()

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

    /** 识别发布包文件名中的端变体标记（tv / mobile / null=旧版通用包）。 */
    internal fun detectAssetFlavorTag(assetName: String): String? {
        val lower = assetName.trim().lowercase()
        return when {
            lower.contains("-tv-") || lower.contains("-tv.") ||
                lower.contains("_tv_") || lower.contains("_tv.") -> "tv"
            lower.contains("-mobile-") || lower.contains("-mobile.") ||
                lower.contains("_mobile_") || lower.contains("_mobile.") ||
                lower.contains("-app-") || lower.contains("-app.") ||
                lower.contains("_app_") || lower.contains("_app.") -> "mobile"
            else -> null
        }
    }

    // 发布时移动包使用短别名，避免旧版 TV 按完整 ABI 子串误选。仍兼容早期的全称。
    private val apkAbiNames = mapOf(
        "arm64-v8a" to listOf("arm64-v8a", "aarch64"),
        "armeabi-v7a" to listOf("armeabi-v7a", "armv7"),
        "x86_64" to listOf("x86_64"),
        "x86" to listOf("x86"),
    )

    private fun assetAbi(fileName: String): String? {
        val stem = fileName.lowercase().removeSuffix(".apk")
        return apkAbiNames.entries.firstOrNull { (_, names) ->
            names.any { stem.endsWith("-$it") || stem.endsWith("_$it") }
        }?.key
    }

    /** 按变体标记与设备支持 ABI 优先级挑选最佳 APK；若 Release 已区分端变体，严禁跨端安装。 */
    internal fun selectApkAsset(
        assets: List<ReleaseAsset>,
        supportedAbis: List<String>,
        flavorTag: String = BuildConfig.FLAVOR_TAG,
    ): ReleaseAsset? {
        val apks = assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) && it.downloadUrl.isNotBlank()
        }
        if (apks.isEmpty()) return null
        val target = flavorTag.trim().lowercase().let { if (it == "app") "mobile" else it }
        if (target !in setOf("mobile", "tv")) return null
        val tagged = apks.any { detectAssetFlavorTag(it.name) != null }
        // 无变体标记的历史版本只发布过 TV，移动端不能将它作为自身升级包。
        val candidates = apks.filter { if (tagged) detectAssetFlavorTag(it.name) == target else target == "tv" }
        for (abi in supportedAbis) {
            val normalized = abi.trim().lowercase()
            if (normalized !in apkAbiNames) continue
            candidates.firstOrNull { assetAbi(it.name) == normalized }?.let { return it }
        }
        return candidates.firstOrNull {
            val name = it.name.lowercase().removeSuffix(".apk")
            name.endsWith("-universal") || name.endsWith("-all") ||
                name.endsWith("-$target") || (!tagged && name.matches(Regex("cineark-v?[0-9]+(?:[.][0-9]+)*")))
        }
    }

    /** 解析 GitHub Release 附件 SHA256SUMS.txt 中的所有有效文件名与校验摘要（保留原有顺序）。 */
    internal fun parseSha256Entries(content: String): Map<String, String> {
        if (content.isBlank()) return emptyMap()
        val entries = LinkedHashMap<String, String>()
        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val parts = line.split(Regex("\\s+"), limit = 2)
            if (parts.size < 2) continue
            val hash = parts[0].trim().lowercase()
            val fileName = parts[1].trim().removePrefix("*").substringAfterLast('/')
            if (fileName.isBlank() || fileName == "." || fileName == "..") continue
            if (hash.length == 64 && hash.all { it in '0'..'9' || it in 'a'..'f' }) {
                entries[fileName] = hash
            }
        }
        return entries
    }

    /** 解析 GitHub Release 附件 SHA256SUMS.txt 中指定文件名的校验摘要。 */
    internal fun parseSha256Sums(content: String, assetName: String): String? {
        if (content.isBlank() || assetName.isBlank()) return null
        val target = assetName.trim()
        return parseSha256Entries(content).entries
            .firstOrNull { (fileName, _) -> fileName.equals(target, ignoreCase = true) }
            ?.value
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

    internal fun parseReleaseResult(
        rawJson: String,
        supportedAbis: List<String>,
        sha256Text: String? = null,
        flavorTag: String = BuildConfig.FLAVOR_TAG,
    ): CheckResult {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return CheckResult.Failure(FailureReason.INVALID_RESPONSE)
        val isDraft = (root["draft"] as? JsonPrimitive)?.booleanOrNull ?: false
        if (isDraft) return CheckResult.Failure(FailureReason.INVALID_RESPONSE)
        val tag = root.str("tag_name").takeIf { it.isNotBlank() }
            ?: return CheckResult.Failure(FailureReason.INVALID_RESPONSE)
        val assets = parseAssetsFromJson(rawJson)
        val picked = selectApkAsset(assets, supportedAbis, flavorTag)
            ?: return CheckResult.Failure(FailureReason.NO_COMPATIBLE_ASSET, tag)
        val notes = root.str("body")
        val sha256 = sha256Text?.let { parseSha256Sums(it, picked.name) }
        return CheckResult.Success(
            Release(
                tag = tag,
                apkUrl = picked.downloadUrl,
                notes = notes,
                size = picked.size,
                assetName = picked.name,
                sha256 = sha256,
            ),
        )
    }

    internal fun parseReleaseJson(
        rawJson: String,
        supportedAbis: List<String>,
        sha256Text: String? = null,
        flavorTag: String = BuildConfig.FLAVOR_TAG,
    ): Release? = (parseReleaseResult(rawJson, supportedAbis, sha256Text, flavorTag) as? CheckResult.Success)?.release

    internal fun defaultWebFallbackUrl(apiUrl: String): String =
        if (apiUrl == UPDATE_FEED_URL_PLACEHOLDER) WEB_LATEST_RELEASE_URL else ""

    private fun githubRequest(url: String): Request =
        Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}")
            .build()

    private fun webRequest(url: HttpUrl, accept: String): Request =
        Request.Builder()
            .url(url)
            .header("Accept", accept)
            .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}")
            .build()

    private fun isRateLimitedResponse(
        code: Int,
        rateLimitRemaining: String?,
        retryAfter: String?,
        body: String? = null,
    ): Boolean {
        if (code == 429) return true
        if (code != 403) return false
        if (rateLimitRemaining?.trim() == "0") return true
        if (!retryAfter.isNullOrBlank()) return true
        return body?.contains("rate limit", ignoreCase = true) == true
    }

    private fun isRedirectStatus(code: Int): Boolean =
        code == 301 || code == 302 || code == 303 || code == 307 || code == 308

    private fun extractReleaseLocation(url: HttpUrl): Pair<HttpUrl, String>? {
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        for (i in 2 until segments.size - 2) {
            if (segments[i] == "releases" && segments[i + 1] == "tag") {
                val repoBaseBuilder = url.newBuilder()
                    .query(null)
                    .fragment(null)
                    .encodedPath("/")
                for (j in 0 until i) {
                    repoBaseBuilder.addPathSegment(segments[j])
                }
                val tag = segments.subList(i + 2, segments.size).joinToString("/")
                if (tag.isNotBlank()) return repoBaseBuilder.build() to tag
            }
        }
        return null
    }

    private fun isReleasesIndexUrl(url: HttpUrl): Boolean {
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        return segments.size >= 3 && segments.last() == "releases"
    }

    private fun buildDownloadUrl(repoBase: HttpUrl, tag: String, fileName: String): String {
        val builder = repoBase.newBuilder()
            .query(null)
            .fragment(null)
            .addPathSegment("releases")
            .addPathSegment("download")
        tag.split('/').filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
        builder.addPathSegment(fileName)
        return builder.build().toString()
    }

    private fun mapIoFailure(e: IOException): CheckResult.Failure =
        if (e is RequestBackoffException && e.message?.contains("429") == true) {
            CheckResult.Failure(FailureReason.RATE_LIMITED, e.message)
        } else {
            CheckResult.Failure(FailureReason.NETWORK_ERROR, e.message)
        }

    private suspend fun fetchFromApi(
        http: OkHttpClient,
        supportedAbis: List<String>,
        apiUrl: String,
        flavorTag: String,
    ): CheckResult {
        val apiResponse = try {
            http.execute(githubRequest(apiUrl)) { resp ->
                if (resp.isSuccessful) {
                    CheckResult.Failure(FailureReason.INVALID_RESPONSE) to resp.body?.string()
                } else {
                    val code = resp.code
                    val remaining = resp.header("X-RateLimit-Remaining")
                    val retryAfter = resp.header("Retry-After")
                    val headerRateLimited = isRateLimitedResponse(code, remaining, retryAfter)
                    val errBody = if (code == 403 && !headerRateLimited) resp.body?.string() else null
                    val failure = if (headerRateLimited || isRateLimitedResponse(code, remaining, retryAfter, errBody)) {
                        CheckResult.Failure(FailureReason.RATE_LIMITED, "HTTP $code")
                    } else {
                        CheckResult.Failure(FailureReason.HTTP_ERROR, "HTTP $code")
                    }
                    failure to null
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            return mapIoFailure(e)
        }
        val (statusFailure, rawBody) = apiResponse
        if (rawBody == null) return statusFailure
        val parsed = parseReleaseResult(rawBody, supportedAbis, sha256Text = null, flavorTag = flavorTag)
        if (parsed !is CheckResult.Success) return parsed
        val assets = parseAssetsFromJson(rawBody)
        val shaAsset = assets.firstOrNull { it.name.equals("SHA256SUMS.txt", ignoreCase = true) }
        val shaText = if (shaAsset != null) {
            try {
                http.execute(githubRequest(shaAsset.downloadUrl)) { resp ->
                    if (!resp.isSuccessful) null else resp.body?.string()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
        val sha256 = shaText?.let { parseSha256Sums(it, parsed.release.assetName) }
        return CheckResult.Success(parsed.release.copy(sha256 = sha256))
    }

    private suspend fun fetchFromWeb(
        http: OkHttpClient,
        supportedAbis: List<String>,
        webLatestUrl: String,
        flavorTag: String,
    ): CheckResult {
        val initialUrl = webLatestUrl.toHttpUrlOrNull()
            ?: return CheckResult.Failure(FailureReason.INVALID_RESPONSE, webLatestUrl)
        var currentUrl = initialUrl
        val noRedirectHttp = http.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        var target: Pair<HttpUrl, String>? = null
        for (hop in 0..MAX_WEB_REDIRECTS) {
            val step = try {
                noRedirectHttp.execute(
                    webRequest(currentUrl, "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8"),
                ) { resp ->
                    val code = resp.code
                    when {
                        isRedirectStatus(code) -> {
                            val location = resp.header("Location")?.trim()
                            if (location.isNullOrEmpty()) {
                                WebRedirectStep.Failed(CheckResult.Failure(FailureReason.INVALID_RESPONSE, "HTTP $code"))
                            } else {
                                val resolved = resp.request.url.resolve(location)
                                val allowedRedirect = resolved != null &&
                                    resolved.host.equals(initialUrl.host, ignoreCase = true) &&
                                    resolved.port == initialUrl.port &&
                                    (!initialUrl.isHttps || resolved.isHttps)
                                if (resolved == null || !allowedRedirect) {
                                    WebRedirectStep.Failed(CheckResult.Failure(FailureReason.INVALID_RESPONSE, location))
                                } else {
                                    extractReleaseLocation(resolved)?.let { (repoBase, tag) ->
                                        WebRedirectStep.Resolved(repoBase, tag)
                                    } ?: if (isReleasesIndexUrl(resolved)) {
                                        WebRedirectStep.Failed(
                                            CheckResult.Failure(FailureReason.INVALID_RESPONSE, "未找到正式发布版本"),
                                        )
                                    } else if (hop == MAX_WEB_REDIRECTS) {
                                        WebRedirectStep.Failed(
                                            CheckResult.Failure(FailureReason.INVALID_RESPONSE, "跳转次数过多"),
                                        )
                                    } else {
                                        WebRedirectStep.Follow(resolved)
                                    }
                                }
                            }
                        }
                        resp.isSuccessful -> {
                            extractReleaseLocation(resp.request.url)?.let { (repoBase, tag) ->
                                WebRedirectStep.Resolved(repoBase, tag)
                            } ?: WebRedirectStep.Failed(
                                CheckResult.Failure(FailureReason.INVALID_RESPONSE, "HTTP $code"),
                            )
                        }
                        else -> {
                            val remaining = resp.header("X-RateLimit-Remaining")
                            val retryAfter = resp.header("Retry-After")
                            val headerRateLimited = isRateLimitedResponse(code, remaining, retryAfter)
                            val errBody = if (code == 403 && !headerRateLimited) resp.body?.string() else null
                            val failure = if (headerRateLimited || isRateLimitedResponse(code, remaining, retryAfter, errBody)) {
                                CheckResult.Failure(FailureReason.RATE_LIMITED, "HTTP $code")
                            } else {
                                CheckResult.Failure(FailureReason.HTTP_ERROR, "HTTP $code")
                            }
                            WebRedirectStep.Failed(failure)
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: IOException) {
                return mapIoFailure(e)
            }
            when (step) {
                is WebRedirectStep.Resolved -> {
                    target = step.repoBase to step.tag
                    break
                }
                is WebRedirectStep.Follow -> currentUrl = step.nextUrl
                is WebRedirectStep.Failed -> return step.failure
            }
        }
        val (repoBase, tag) = target
            ?: return CheckResult.Failure(FailureReason.INVALID_RESPONSE, "未找到正式发布版本")
        val sumsUrl = buildDownloadUrl(repoBase, tag, "SHA256SUMS.txt").toHttpUrlOrNull()
            ?: return CheckResult.Failure(FailureReason.INVALID_RESPONSE, tag)
        val followHttp = http.newBuilder()
            .followRedirects(true)
            .followSslRedirects(!sumsUrl.isHttps)
            .build()
        val sumsOutcome = try {
            followHttp.execute(webRequest(sumsUrl, "text/plain, */*")) { resp ->
                val code = resp.code
                when {
                    resp.isSuccessful -> CheckResult.Failure(FailureReason.MISSING_CHECKSUM, tag) to resp.body?.string().orEmpty()
                    code == 404 -> CheckResult.Failure(FailureReason.MISSING_CHECKSUM, tag) to null
                    else -> {
                        val remaining = resp.header("X-RateLimit-Remaining")
                        val retryAfter = resp.header("Retry-After")
                        val headerRateLimited = isRateLimitedResponse(code, remaining, retryAfter)
                        val errBody = if (code == 403 && !headerRateLimited) resp.body?.string() else null
                        val failure = if (headerRateLimited || isRateLimitedResponse(code, remaining, retryAfter, errBody)) {
                            CheckResult.Failure(FailureReason.RATE_LIMITED, "HTTP $code")
                        } else {
                            CheckResult.Failure(FailureReason.HTTP_ERROR, "HTTP $code")
                        }
                        failure to null
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            return mapIoFailure(e)
        }
        val (sumsFailure, sumsText) = sumsOutcome
        if (sumsText == null) return sumsFailure
        val entries = parseSha256Entries(sumsText)
        if (entries.isEmpty()) return CheckResult.Failure(FailureReason.MISSING_CHECKSUM, tag)
        val assets = entries.keys.map { fileName ->
            ReleaseAsset(
                name = fileName,
                downloadUrl = buildDownloadUrl(repoBase, tag, fileName),
                size = 0L,
            )
        }
        val picked = selectApkAsset(assets, supportedAbis, flavorTag)
            ?: return CheckResult.Failure(FailureReason.NO_COMPATIBLE_ASSET, tag)
        return CheckResult.Success(
            Release(
                tag = tag,
                apkUrl = picked.downloadUrl,
                notes = "",
                size = 0L,
                assetName = picked.name,
                sha256 = entries[picked.name],
            ),
        )
    }

    private sealed interface WebRedirectStep {
        data class Resolved(val repoBase: HttpUrl, val tag: String) : WebRedirectStep
        data class Follow(val nextUrl: HttpUrl) : WebRedirectStep
        data class Failed(val failure: CheckResult.Failure) : WebRedirectStep
    }

    private fun pickMostActionableFailure(
        apiFailure: CheckResult.Failure,
        webFailure: CheckResult.Failure,
    ): CheckResult.Failure = when {
        webFailure.reason == FailureReason.NO_COMPATIBLE_ASSET ||
            webFailure.reason == FailureReason.MISSING_CHECKSUM -> webFailure
        apiFailure.reason == FailureReason.RATE_LIMITED -> apiFailure
        webFailure.reason == FailureReason.RATE_LIMITED -> webFailure
        webFailure.reason == FailureReason.INVALID_RESPONSE && apiFailure.detail == "HTTP 404" -> webFailure
        webFailure.reason == FailureReason.HTTP_ERROR -> webFailure
        apiFailure.reason == FailureReason.HTTP_ERROR -> apiFailure
        webFailure.reason == FailureReason.INVALID_RESPONSE -> webFailure
        apiFailure.reason == FailureReason.INVALID_RESPONSE -> apiFailure
        else -> webFailure
    }

    /** 拉取最新正式 Release，主通道 api.github.com 限流或异常时自动降级到 GitHub Releases 网页跳转与 SHA256SUMS.txt。 */
    suspend fun checkLatestRelease(
        http: OkHttpClient = defaultHttpClient,
        supportedAbis: List<String> = Build.SUPPORTED_ABIS?.toList().orEmpty(),
        apiUrl: String = UPDATE_FEED_URL_PLACEHOLDER,
        flavorTag: String = BuildConfig.FLAVOR_TAG,
        webLatestUrl: String = defaultWebFallbackUrl(apiUrl),
    ): CheckResult {
        if (apiUrl.isBlank() && webLatestUrl.isBlank()) {
            return CheckResult.Failure(FailureReason.NOT_CONFIGURED)
        }
        if (apiUrl.isBlank()) {
            return fetchFromWeb(http, supportedAbis, webLatestUrl, flavorTag)
        }
        val apiResult = fetchFromApi(http, supportedAbis, apiUrl, flavorTag)
        if (apiResult is CheckResult.Success) return apiResult
        val apiFailure = apiResult as CheckResult.Failure
        val shouldFallback = webLatestUrl.isNotBlank() &&
            apiFailure.reason in setOf(
                FailureReason.RATE_LIMITED,
                FailureReason.NETWORK_ERROR,
                FailureReason.HTTP_ERROR,
            )
        if (!shouldFallback) return apiFailure
        return when (val webResult = fetchFromWeb(http, supportedAbis, webLatestUrl, flavorTag)) {
            is CheckResult.Success -> webResult
            is CheckResult.Failure -> pickMostActionableFailure(apiFailure, webResult)
        }
    }

    /** 拉取 GitHub 最新正式 Release 并自动匹配当前端变体、设备 ABI 与 SHA256SUMS.txt 校验和。 */
    suspend fun latestRelease(
        http: OkHttpClient = defaultHttpClient,
        supportedAbis: List<String> = Build.SUPPORTED_ABIS?.toList().orEmpty(),
        apiUrl: String = UPDATE_FEED_URL_PLACEHOLDER,
        flavorTag: String = BuildConfig.FLAVOR_TAG,
        webLatestUrl: String = defaultWebFallbackUrl(apiUrl),
    ): Release? = (checkLatestRelease(http, supportedAbis, apiUrl, flavorTag, webLatestUrl) as? CheckResult.Success)?.release

    /** 占位：未配置自有上报地址前不外发任何崩溃日志。 */
    fun reportCrash(ctx: Context, message: String) {
        // 占位：暂未配置崩溃上报通道
    }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull ?: ""
}
