package app.cineark.tv.feature.intro.providers

import app.cineark.tv.BuildConfig

import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.intro.IntroKind
import app.cineark.tv.feature.intro.IntroSegment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Seekr 跳过服务（重写）。端点：api.seekr.tv。
 *  crowdsourced OP/ED/ recap 跳过点，按 hash/时长匹配。
 */
class SeekrProvider(private val http: OkHttpClient) {

    private val base = "https://api.seekr.tv"
    private val json = Json { ignoreUnknownKeys = true }

    /** @param fileHash 媒体文件哈希；@param durationMs 总时长。 */
    suspend fun skipPoints(fileHash: String, durationMs: Long): List<IntroSegment> {
        val url = "$base/v1/skip?hash=$fileHash&duration=$durationMs"
        val req = Request.Builder().url(url).header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}").build()
        return runCatching {
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                val arr = root["points"] as? JsonArray ?: return@execute emptyList()
                arr.mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    val typeStr = (o["type"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val kind = if (typeStr == "ed") IntroKind.ED else IntroKind.OP
                    val start = (o["start"] as? JsonPrimitive)?.longOrNull ?: 0L
                    val end = (o["end"] as? JsonPrimitive)?.longOrNull ?: 0L
                    val votes = ((o["votes"] as? JsonPrimitive)?.doubleOrNull ?: 1.0).toFloat().coerceIn(0f, 1f)
                    IntroSegment(kind, start, end, typeStr.takeIf { it.isNotBlank() }, "seekr", votes)
                }
            }
        }.getOrNull() ?: emptyList()
    }
}