package app.cineark.tv.feature.update

import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.update.GithubReleaseUpdater.CheckResult
import app.cineark.tv.feature.update.GithubReleaseUpdater.FailureReason
import app.cineark.tv.feature.update.GithubReleaseUpdater.Release
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** A published manifest is authoritative. Only transport failures may switch to the mirror. */
internal object DeviceUpdateFeed {
    private const val PROJECT = "CineArkApp/CineArk"
    private const val DOWNLOAD = "https://github.com/$PROJECT/releases/download"
    private val stable = Regex("""[0-9]+\.[0-9]+\.[0-9]+""")
    private val digest = Regex("[0-9a-fA-F]{64}")
    private val abis = listOf("arm64-v8a", "armeabi-v7a")

    private fun JsonObject.string(key: String) =
        (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.number(key: String) =
        (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull

    private fun invalid() = CheckResult.Failure(FailureReason.INVALID_RESPONSE)

    fun parse(raw: String, channel: String, supported: List<String>): CheckResult {
        val doc = runCatching { Json.parseToJsonElement(raw) }.getOrNull() as? JsonObject ?: return invalid()
        val packageName = when (channel) {
            "tv" -> "app.cineark.tv"
            "mobile" -> "app.cineark.app"
            else -> return invalid()
        }
        if ("paused" in doc || doc.number("schemaVersion") != 1L || doc.string("channel") != channel ||
            doc.string("packageName") != packageName) return invalid()
        val version = doc.string("versionName")?.takeIf(stable::matches) ?: return invalid()
        val code = doc.number("versionCode")?.takeIf { it in 1L..Int.MAX_VALUE.toLong() } ?: return invalid()
        val tag = "$channel-v$version"
        if (doc.string("tag") != tag) return invalid()
        val assets = doc["assets"] as? JsonObject ?: return invalid()
        if (assets.keys != abis.toSet()) return invalid()
        val releases = abis.associateWith { abi ->
            val item = assets[abi] as? JsonObject ?: return invalid()
            val suffix = when {
                channel == "tv" -> abi
                abi == "arm64-v8a" -> "aarch64"
                else -> "armv7"
            }
            val file = "CineArk-v$version-$channel-$suffix.apk"
            val url = "$DOWNLOAD/$tag/$file"
            if (item.string("file") != file || item.string("url") != url) return invalid()
            val hash = item.string("sha256")?.takeIf(digest::matches)
                ?: return CheckResult.Failure(FailureReason.MISSING_CHECKSUM)
            val size = item.number("size")?.takeIf { it > 0 } ?: return invalid()
            Release(tag, url, doc.string("notes").orEmpty(), size, file, hash, code)
        }
        val picked = supported.firstNotNullOfOrNull { releases[it] }
            ?: return CheckResult.Failure(FailureReason.NO_COMPATIBLE_ASSET)
        return CheckResult.Success(picked)
    }

    private class FeedException(val reason: FailureReason) : IOException()

    private suspend fun get(http: OkHttpClient, url: String, accept: String = "*/*"): String {
        val request = Request.Builder().url(url)
            .header("Accept", accept)
            .header("Cache-Control", "no-cache")
            .header("User-Agent", "CineArk/${clientPlatform.versionName}").build()
        return http.execute(request) { response ->
            if (!response.request.isHttps) throw FeedException(FailureReason.INVALID_RESPONSE)
            if (response.code == 429 || response.code == 403) throw FeedException(FailureReason.RATE_LIMITED)
            if (!response.isSuccessful) throw FeedException(FailureReason.HTTP_ERROR)
            response.body?.string() ?: throw FeedException(FailureReason.INVALID_RESPONSE)
        }
    }

    suspend fun check(http: OkHttpClient, channel: String, supported: List<String>): CheckResult {
        if (channel !in listOf("tv", "mobile")) return invalid()
        // The caller can supply the general media client. Never inherit cross-scheme redirects.
        val secureHttp = http.newBuilder().followSslRedirects(false).build()
        val primary = "https://raw.githubusercontent.com/$PROJECT/updates-$channel/updates/$channel.json"
        // Only the atomic channel commit enables an update. Release assets can exist before
        // verification, or after withdrawal. Never infer availability from a tag or list order.
        val raw = try {
            get(secureHttp, primary)
        } catch (_: IOException) {
            val mirror = "https://api.github.com/repos/$PROJECT/contents/updates/$channel.json?ref=updates-$channel"
            try {
                get(secureHttp, mirror, "application/vnd.github.raw+json")
            } catch (e: IOException) {
                return CheckResult.Failure((e as? FeedException)?.reason ?: FailureReason.NETWORK_ERROR)
            }
        }
        return parse(raw, channel, supported)
    }
}
