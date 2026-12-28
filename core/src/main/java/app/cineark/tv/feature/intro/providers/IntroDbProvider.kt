package app.cineark.tv.feature.intro.providers

import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * TheIntroDB / IntroDB 片头片尾数据（免登录无 API Key）。
 * 优先调用 v4 标准端点：`https://api.theintrodb.org/v4/media?tvdb_id=...&season=...&episode=...`
 * 同时支持 `tmdb_id` 与 `imdb_id` 查询（movie 可不传 season/episode）。
 */
class IntroDbProvider(
    private val http: OkHttpClient,
    private val v4Base: String = "https://api.theintrodb.org/v4",
) {

    private val legacyHosts = listOf("https://api.theintrodb.org/v4", "https://api.introdb.app")
    private val json = Json { ignoreUnknownKeys = true }

    /** v4 公开查询：按 tvdb_id > tmdb_id > imdb_id + season/episode 拉取 intro/recap/credits/preview。 */
    suspend fun mediaSegments(
        tvdbId: String? = null,
        tmdbId: String? = null,
        imdbId: String? = null,
        season: Int? = null,
        episode: Int? = null,
        durationMs: Long = 0L,
    ): List<IntroSegment> {
        val cleanTvdb = tvdbId?.trim()?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
        val cleanTmdb = tmdbId?.trim()?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
        val cleanImdb = imdbId?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) }
        val idParam = when {
            cleanTvdb != null -> "tvdb_id=$cleanTvdb"
            cleanTmdb != null -> "tmdb_id=$cleanTmdb"
            cleanImdb != null -> "imdb_id=$cleanImdb"
            else -> return emptyList()
        }
        val seParams = if (season != null && season > 0 && episode != null && episode > 0) {
            "&season=$season&episode=$episode"
        } else ""
        val url = "$v4Base/media?$idParam$seParams"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "CineArk/${clientPlatform.versionName}")
            .build()
        return http.execute(req) { resp ->
            if (!resp.isSuccessful) return@execute emptyList()
            parseV4Media(json.parseToJsonElement(resp.body!!.string()).jsonObject, durationMs)
        }
    }

    internal fun parseV4Media(root: JsonObject, durationMs: Long = 0L): List<IntroSegment> {
        // 兼容 v4 可能的直接对象或包裹在 data 中的结构；显式错误 JSON 不得被当成合法空片头写入负缓存。
        val target = (root["data"] as? JsonObject) ?: root
        if (root.isNotEmpty() && hasErrorEnvelope(root)) {
            error("Invalid IntroDB response")
        }
        val out = mutableListOf<IntroSegment>()
        fun collect(field: String, kind: IntroKind, label: String, confidence: Float) {
            val arr = target[field]?.let { it as? JsonArray ?: error("Invalid IntroDB $field") } ?: return
            for (elem in arr) {
                val o = elem as? JsonObject ?: continue
                val startMs = (o["start_ms"] as? JsonPrimitive)?.longOrNull
                    ?: (o["startMs"] as? JsonPrimitive)?.longOrNull
                    ?: continue
                val rawEnd = (o["end_ms"] as? JsonPrimitive)?.longOrNull
                    ?: (o["endMs"] as? JsonPrimitive)?.longOrNull
                val endMs = rawEnd ?: if (kind == IntroKind.ED && durationMs > startMs) durationMs else continue
                if (endMs <= startMs) continue
                out += IntroSegment(kind, startMs, endMs, label, source = "introdb", confidence = confidence)
            }
        }
        collect("intro", IntroKind.OP, "片头", 0.92f)
        collect("recap", IntroKind.OP, "前情提要", 0.85f)
        collect("credits", IntroKind.ED, "片尾", 0.92f)
        collect("preview", IntroKind.ED, "下集预告", 0.85f)
        return out
    }

    /** 兼容旧版按 AniList ID 查询端点。@param type 0=OP 1=ED。 */
    suspend fun intros(anilistId: String, type: Int = 0): List<IntroSegment> {
        for (host in legacyHosts) {
            val url = "$host/intros?anilist_id=$anilistId&type=$type"
            val req = Request.Builder().url(url)
                .header("User-Agent", "CineArk/${clientPlatform.versionName}").build()
            val list = http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                parseLegacy(json.parseToJsonElement(resp.body!!.string()).jsonObject)
            }
            if (list.isNotEmpty()) return list
        }
        return emptyList()
    }

    private fun parseLegacy(root: JsonObject): List<IntroSegment> {
        if (root.isEmpty()) return emptyList()
        val arr = (root["data"] as? JsonArray) ?: (root["intros"] as? JsonArray)
            ?: error("Invalid IntroDB legacy response")
        return arr.mapNotNull { elem ->
            val o = elem as? JsonObject ?: return@mapNotNull null
            val kind = if (((o["type"] as? JsonPrimitive)?.intOrNull ?: 0) == 1) IntroKind.ED else IntroKind.OP
            val start = (o["start"] as? JsonPrimitive)?.longOrNull
                ?: (o["startMs"] as? JsonPrimitive)?.longOrNull
                ?: 0L
            val end = (o["end"] as? JsonPrimitive)?.longOrNull
                ?: (o["endMs"] as? JsonPrimitive)?.longOrNull
                ?: 0L
            val display = (o["display"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            val confidence = ((o["confidence"] as? JsonPrimitive)?.doubleOrNull ?: 1.0).toFloat()
            IntroSegment(kind, start, end, display, "introdb", confidence)
        }
    }

    private fun hasErrorEnvelope(root: JsonObject): Boolean {
        val knownMediaKeys = setOf("intro", "recap", "credits", "preview", "data", "tvdb_id", "tmdb_id", "imdb_id")
        if (knownMediaKeys.any { it in root }) return false
        return "error" in root || "message" in root || "statusCode" in root
    }
}
