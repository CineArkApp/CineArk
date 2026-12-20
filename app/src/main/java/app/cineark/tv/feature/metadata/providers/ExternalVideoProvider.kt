package app.cineark.tv.feature.metadata.providers

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import app.cineark.tv.core.data.net.execute

/**
 * 外部视频（重写）：豆瓣预告片 + IMDb 播放源。对齐 core.data.externalvideo DTO：
 *   豆瓣预告片  GET  m.douban.com/movie/subject/{id}/trailers   → trailers[].video_url
 *   IMDb 播放   POST caching.graphql.imdb.com/graphql  {video.playbackURLs}
 * 只解析出可播 URL + 标题，不下载（播放器直接吃 URL）。
 */
class ExternalVideoProvider(private val http: OkHttpClient) {

    private val douban = "https://m.douban.com"
    private val imdbGql = "https://caching.graphql.imdb.com/graphql"

    /** 一个可播视频（预告片 / 播放源）。 */
    data class ExternalVideo(
        val title: String,
        val url: String,
        val source: String,   // "douban" | "imdb"
        val quality: String? = null,
    )

    /** 豆瓣预告片（subject id）。 */
    suspend fun doubanTrailers(subjectId: String): List<ExternalVideo> {
        if (subjectId.isBlank()) return emptyList()
        val req = Request.Builder()
            .url("$douban/movie/subject/$subjectId/trailers")
            .header("Referer", "$douban/movie/subject/$subjectId/")
            .build()
        return runCatching {
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                val root = JSONObject(resp.body!!.string())
                val arr = root.optJSONArray("trailers")
                    ?: root.optJSONObject("value")?.optJSONArray("trailers")
                    ?: return@execute emptyList()
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val url = o.optString("video_url").ifBlank { o.optString("url") }
                    if (url.isBlank()) return@mapNotNull null
                    ExternalVideo(o.optString("title").ifBlank { "预告片" }, url, "douban")
                }
            }
        }.getOrDefault(emptyList())
    }

    private val playbackQuery = """
        query VideoAbstract(${'$'}id: ID!) {
          video(id: ${'$'}id) {
            playbackURLs { url videoMimeType videoDefinition }
          }
        }
        """.trimIndent()

    /** IMDb 播放源（tt 标题 id）。 */
    suspend fun imdbPlayback(tt: String): List<ExternalVideo> {
        if (tt.isBlank()) return emptyList()
        val body = JSONObject()
            .put("query", playbackQuery)
            .put("variables", JSONObject().put("id", tt))
            .toString()
        val req = Request.Builder().url(imdbGql)
            .header("Content-Type", "application/json")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return runCatching {
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                val v = JSONObject(resp.body!!.string()).getJSONObject("data").getJSONObject("video") ?: return@execute emptyList()
                val arr = v.optJSONArray("playbackURLs") ?: return@execute emptyList()
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val url = o.optString("url").ifBlank { return@mapNotNull null }
                    ExternalVideo("IMDb", url, "imdb", o.optString("videoDefinition").ifBlank { null })
                }
            }
        }.getOrDefault(emptyList())
    }
}
