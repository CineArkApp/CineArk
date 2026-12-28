package app.cineark.tv.feature.update

import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.update.GithubReleaseUpdater.CheckResult
import app.cineark.tv.feature.update.GithubReleaseUpdater.FailureReason
import app.cineark.tv.feature.update.GithubReleaseUpdater.Release
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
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

    fun parse(raw: String, channel: String, supported: List<String>, expectedTag: String? = null): CheckResult {
        val doc = runCatching { Json.parseToJsonElement(raw) }.getOrNull() as? JsonObject ?: return invalid()
        val packageName = when (channel) {
            "tv" -> "app.cineark.tv"
            "mobile" -> "app.cineark.app"
            else -> return invalid()
        }
        if (doc.number("schemaVersion") != 1L || doc.string("channel") != channel ||
            doc.string("packageName") != packageName) return invalid()
        val version = doc.string("versionName")?.takeIf(stable::matches) ?: return invalid()
        val code = doc.number("versionCode")?.takeIf { it in 1L..Int.MAX_VALUE.toLong() } ?: return invalid()
        val tag = "$channel-v$version"
        if (doc.string("tag") != tag || expectedTag != null && tag != expectedTag) return invalid()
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

    private suspend fun get(http: OkHttpClient, url: String): String {
        val request = Request.Builder().url(url).header("User-Agent", "CineArk/${clientPlatform.versionName}").build()
        return http.execute(request) { response ->
            if (response.code == 429 || response.code == 403) throw FeedException(FailureReason.RATE_LIMITED)
            if (!response.isSuccessful) throw FeedException(FailureReason.HTTP_ERROR)
            response.body?.string() ?: throw FeedException(FailureReason.INVALID_RESPONSE)
        }
    }

    suspend fun check(http: OkHttpClient, channel: String, supported: List<String>): CheckResult {
        if (channel !in listOf("tv", "mobile")) return invalid()
        val primary = "https://raw.githubusercontent.com/$PROJECT/updates-$channel/updates/$channel.json"
        val primaryError = try {
            return parse(get(http, primary), channel, supported)
        } catch (e: IOException) {
            (e as? FeedException)?.reason ?: FailureReason.NETWORK_ERROR
        }
        // Read only the per-device release manifest. Never use the repository-wide latest tag.
        return try {
            var page = 1
            while (page <= 20) {
                val api = GithubReleaseUpdater.UPDATE_FEED_URL_PLACEHOLDER + "&page=$page"
                val entries = Json.parseToJsonElement(get(http, api)) as? JsonArray ?: return invalid()
                val tag = entries.filterIsInstance<JsonObject>().mapNotNull { item ->
                    val name = item.string("tag_name") ?: return@mapNotNull null
                    name.takeIf {
                        it.startsWith("$channel-v") && stable.matches(it.removePrefix("$channel-v")) &&
                            (item["draft"] as? JsonPrimitive)?.booleanOrNull == false &&
                            (item["prerelease"] as? JsonPrimitive)?.booleanOrNull == false
                    }
                }.maxWithOrNull { a, b -> ReleaseAssetMatcher.compareSemVer(a, b) }
                if (tag != null) {
                    return parse(get(http, "$DOWNLOAD/$tag/$channel.json"), channel, supported, tag)
                }
                if (entries.size < 100) break
                page++
            }
            CheckResult.Failure(primaryError)
        } catch (e: IOException) {
            CheckResult.Failure((e as? FeedException)?.reason ?: primaryError)
        } catch (_: IllegalArgumentException) {
            invalid()
        }
    }
}
