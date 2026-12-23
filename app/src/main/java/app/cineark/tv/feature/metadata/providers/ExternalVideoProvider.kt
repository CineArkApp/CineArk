package app.cineark.tv.feature.metadata.providers

import app.cineark.tv.core.data.net.execute
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 外部视频提供器：豆瓣预告片与 IMDb 官方播放源。
 * - 豆瓣预告片：GET `https://m.douban.com/rexxar/api/v2/{movie|tv}/{id}/trailers`（必要时回退详情内 `trailer`/`trailers`）
 * - IMDb 预告片：POST `https://api.graphql.imdb.com/`（携带 `x-imdb-client-name: imdb-web-next`，支持 `tt...` 标题 ID 与 `vi...` 视频 ID）
 * 统一使用 kotlinx.serialization 解析，确保纯 JVM 单元测试与 Android 运行时一致可靠。
 */
class ExternalVideoProvider(private val http: OkHttpClient) {

    private val doubanBase = "https://m.douban.com"
    private val imdbGql = "https://api.graphql.imdb.com/"
    private val json = Json { ignoreUnknownKeys = true }

    /** 一个可播视频（预告片 / 播放源）。 */
    data class ExternalVideo(
        val title: String,
        val url: String,
        val source: String,   // "douban" | "imdb"
        val quality: String? = null,
        val thumbnailUrl: String? = null,
    )

    /** 豆瓣预告片（subject id，支持区分电影/剧集并自动互退）。 */
    suspend fun doubanTrailers(subjectId: String, isTv: Boolean = false): List<ExternalVideo> =
        doubanTrailersWithStatus(subjectId, isTv).first

    /** 返回 `(videos, hadTransientFailure)`，避免瞬时网络/5xx 错误污染 Hero 预告片负缓存，且合法 200 空列表不重复试探。 */
    internal suspend fun doubanTrailersWithStatus(
        subjectId: String,
        isTv: Boolean = false,
    ): Pair<List<ExternalVideo>, Boolean> {
        val cleanId = subjectId.trim()
        if (cleanId.isBlank()) return emptyList<ExternalVideo>() to false
        val kinds = if (isTv) listOf("tv", "movie") else listOf("movie", "tv")
        val referer = "$doubanBase/movie/subject/$cleanId/"
        var hadTransientFailure = false
        var matchedKindAuthoritatively = false

        for (kind in kinds) {
            val req = Request.Builder()
                .url("$doubanBase/rexxar/api/v2/$kind/$cleanId/trailers")
                .header("Referer", referer)
                .header("Accept", "application/json")
                .header("User-Agent", MOBILE_UA)
                .build()
            val (list, code, validJson) = try {
                http.execute(req) { resp ->
                    val status = resp.code
                    if (!resp.isSuccessful) return@execute Triple(emptyList<ExternalVideo>(), status, false)
                    val raw = resp.body?.string().orEmpty()
                    if (raw.isBlank()) return@execute Triple(emptyList<ExternalVideo>(), status, false)
                    val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                        ?: return@execute Triple(emptyList<ExternalVideo>(), status, false)
                    val parsed = parseDoubanTrailersObject(root)
                    val hasTrailersKey = root.containsKey("trailers") || root.containsKey("trailer") ||
                        ((root["value"] as? JsonObject)?.containsKey("trailers") == true)
                    Triple(parsed, status, hasTrailersKey)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                hadTransientFailure = true
                Triple(emptyList<ExternalVideo>(), null, false)
            }
            if (list.isNotEmpty()) return list to false
            if (code != null && code in 200..299 && validJson) {
                matchedKindAuthoritatively = true
                break
            }
            if (code == null || (code in 200..299 && !validJson) || (code !in setOf(404, 405, 501) && code !in 200..299)) {
                return emptyList<ExternalVideo>() to true
            }
        }

        if (matchedKindAuthoritatively) return emptyList<ExternalVideo>() to false

        // 兜底：部分条目 /trailers 返回 404 时再查详情内自带的 trailer 字段。
        for (kind in kinds) {
            val req = Request.Builder()
                .url("$doubanBase/rexxar/api/v2/$kind/$cleanId")
                .header("Referer", referer)
                .header("Accept", "application/json")
                .header("User-Agent", MOBILE_UA)
                .build()
            val (list, code, validJson) = try {
                http.execute(req) { resp ->
                    val status = resp.code
                    if (!resp.isSuccessful) return@execute Triple(emptyList<ExternalVideo>(), status, false)
                    val raw = resp.body?.string().orEmpty()
                    if (raw.isBlank()) return@execute Triple(emptyList<ExternalVideo>(), status, false)
                    val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                        ?: return@execute Triple(emptyList<ExternalVideo>(), status, false)
                    Triple(parseDoubanTrailersObject(root), status, true)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                hadTransientFailure = true
                Triple(emptyList<ExternalVideo>(), null, false)
            }
            if (list.isNotEmpty()) return list to false
            if (code != null && code in 200..299 && validJson) {
                return emptyList<ExternalVideo>() to false
            }
            if (code == null || (code in 200..299 && !validJson) || (code !in setOf(404, 405, 501) && code !in 200..299)) {
                return emptyList<ExternalVideo>() to true
            }
        }
        return emptyList<ExternalVideo>() to hadTransientFailure
    }

    internal fun parseDoubanTrailersJson(raw: String): List<ExternalVideo> {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyList()
        return parseDoubanTrailersObject(root)
    }

    private fun parseDoubanTrailersObject(root: JsonObject): List<ExternalVideo> {
        val rawItems = mutableListOf<JsonObject>()
        val arr = (root["trailers"] as? JsonArray)
            ?: ((root["value"] as? JsonObject)?.get("trailers") as? JsonArray)
        arr?.forEach { elem -> (elem as? JsonObject)?.let(rawItems::add) }
        (root["trailer"] as? JsonObject)?.let(rawItems::add)

        // 优先排正片预告片（type == "A" 或标题/类型含「预告」），再排片段/花絮。
        return rawItems.mapNotNull { o ->
            val url = o.str("video_url").ifBlank { o.str("url") }.trim()
            if (!isHttpUrl(url)) return@mapNotNull null
            val title = o.str("title").trim().ifBlank { "预告片" }
            val thumbUrl = o.str("cover_url").ifBlank { o.str("medium") }.trim().takeIf(::isHttpUrl)
            val type = o.str("type").trim().uppercase()
            val typeName = o.str("type_name").trim()
            val priority = when {
                type == "A" || "预告" in typeName -> 0
                "预告" in title -> 1
                else -> 2
            }
            priority to ExternalVideo(title = title, url = url, source = "douban", thumbnailUrl = thumbUrl)
        }
            .sortedBy { it.first }
            .map { it.second }
            .distinctBy { it.url }
    }

    private val titleTrailersQuery = """
        query TitleTrailers(${'$'}id: ID!) {
          title(id: ${'$'}id) {
            primaryVideos(first: 4) {
              edges {
                node {
                  id
                  name { value }
                  contentType { displayName { value } }
                  thumbnail { url }
                  playbackURLs { url videoMimeType videoDefinition }
                }
              }
            }
          }
        }
        """.trimIndent()

    private val videoPlaybackQuery = """
        query VideoAbstract(${'$'}id: ID!) {
          video(id: ${'$'}id) {
            id
            name { value }
            thumbnail { url }
            playbackURLs { url videoMimeType videoDefinition }
          }
        }
        """.trimIndent()

    /** IMDb 预告片播放源（支持 `tt...` 标题 ID 与 `vi...` 视频 ID，优先选 MP4 720p/1080p）。 */
    suspend fun imdbPlayback(tt: String): List<ExternalVideo> =
        imdbPlaybackWithStatus(tt).first

    internal suspend fun imdbPlaybackWithStatus(tt: String): Pair<List<ExternalVideo>, Boolean> {
        val cleanId = tt.trim()
        if (cleanId.isBlank()) return emptyList<ExternalVideo>() to false
        val isVideoId = cleanId.startsWith("vi", ignoreCase = true)
        val gqlQuery = if (isVideoId) videoPlaybackQuery else titleTrailersQuery
        val body = buildJsonObject {
            put("query", gqlQuery)
            put("variables", buildJsonObject { put("id", cleanId) })
        }.toString()
        val req = Request.Builder()
            .url(imdbGql)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("User-Agent", DESKTOP_UA)
            .header("x-imdb-client-name", "imdb-web-next")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            http.execute(req) { resp ->
                if (!resp.isSuccessful) {
                    val transient = resp.code !in setOf(404, 405, 501)
                    return@execute emptyList<ExternalVideo>() to transient
                }
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@execute emptyList<ExternalVideo>() to true
                val parsed = parseImdbPlaybackJson(raw)
                val validData = runCatching {
                    val root = json.parseToJsonElement(raw).jsonObject
                    root["data"] is JsonObject && !root.containsKey("errors")
                }.getOrDefault(false)
                parsed to !validData
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            emptyList<ExternalVideo>() to true
        }
    }

    internal fun parseImdbPlaybackJson(raw: String): List<ExternalVideo> {
        val data = runCatching { json.parseToJsonElement(raw).jsonObject["data"] as? JsonObject }.getOrNull()
            ?: return emptyList()
        val nodes = mutableListOf<JsonObject>()
        ((data["title"] as? JsonObject)?.get("primaryVideos") as? JsonObject)
            ?.let { it["edges"] as? JsonArray }
            ?.forEach { edge ->
                ((edge as? JsonObject)?.get("node") as? JsonObject)?.let(nodes::add)
            }
        (data["video"] as? JsonObject)?.let(nodes::add)
        if (nodes.isEmpty()) return emptyList()

        val scored = mutableListOf<Pair<Int, ExternalVideo>>()
        for ((nodeIdx, node) in nodes.withIndex()) {
            val title = ((node["name"] as? JsonObject)?.str("value").orEmpty()).trim().ifBlank { "IMDb 预告片" }
            val thumbUrl = (node["thumbnail"] as? JsonObject)?.str("url")?.trim()?.takeIf(::isHttpUrl)
            val contentType = (((node["contentType"] as? JsonObject)?.get("displayName") as? JsonObject)
                ?.str("value").orEmpty()).lowercase()
            val nodeRank = when {
                "trailer" in contentType || "trailer" in title.lowercase() -> 0
                "teaser" in contentType || "teaser" in title.lowercase() -> 1
                else -> 2
            }
            val urls = node["playbackURLs"] as? JsonArray ?: continue
            val bestForNode = urls.mapNotNull { elem ->
                val o = elem as? JsonObject ?: return@mapNotNull null
                val url = o.str("url").trim()
                if (!isHttpUrl(url)) return@mapNotNull null
                val mime = o.str("videoMimeType").trim().uppercase()
                val def = o.str("videoDefinition").trim()
                val qualityRank = rankImdbStream(mime, def, url)
                qualityRank to ExternalVideo(
                    title = title,
                    url = url,
                    source = "imdb",
                    quality = def.ifBlank { mime.ifBlank { null } },
                    thumbnailUrl = thumbUrl,
                )
            }.minByOrNull { it.first }
            if (bestForNode != null) {
                scored += (nodeRank * 100 + bestForNode.first * 10 + nodeIdx) to bestForNode.second
            }
        }
        return scored.sortedBy { it.first }.map { it.second }.distinctBy { it.url }
    }

    private fun rankImdbStream(mime: String, definition: String, url: String): Int {
        val isMp4 = mime == "MP4" || url.substringBefore('?').endsWith(".mp4", ignoreCase = true)
        val isHls = mime == "M3U8" || url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
        val defLower = definition.lowercase()
        return when {
            isMp4 && "720" in defLower -> 0
            isMp4 && "1080" in defLower -> 1
            isMp4 && "480" in defLower -> 2
            isMp4 && "sd" in defLower -> 3
            isMp4 -> 4
            isHls -> 5
            else -> 6
        }
    }

    private fun isHttpUrl(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull ?: ""

    companion object {
        private const val MOBILE_UA =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}
