package app.cineark.tv.feature.server.emby

import app.cineark.tv.BuildConfig
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.server.ExternalSubtitle
import app.cineark.tv.feature.server.MediaBrowserApiClient
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.server.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Emby 客户端，对接 Emby REST API（公共请求已抽离至 [MediaBrowserApiClient]）：
 *   POST /emby/Users/AuthenticateByName  {Username,Pw}  → AccessToken（404 回退无 /emby 前缀）
 *   POST /emby/Items/{id}/PlaybackInfo → DirectStreamUrl / TranscodingUrl（回退 /emby/Videos/{id}/stream）
 */
class EmbyClient(server: MediaServer, http: OkHttpClient) : MediaBrowserApiClient(server, http, emby = true) {

    override val browseErrorPrefix: String = "Emby 拉库失败 HTTP "

    private fun authHeader(): String {
        val baseAuth = """MediaBrowser Client="CineArk", Device="CineArk", DeviceId="cineark-tv", Version="${BuildConfig.VERSION_NAME}""""
        return if (!token.isNullOrBlank()) """$baseAuth, Token="$token"""" else baseAuth
    }

    override fun authedBuilder(url: String): Request.Builder =
        Request.Builder().url(url)
            .header("X-Emby-Token", token ?: "")
            .header("X-Emby-Authorization", authHeader())
            .header("Authorization", authHeader())
            .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}")

    private fun buildAuthRequest(url: String, body: String): Request =
        Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("X-Emby-Authorization", authHeader())
            .header("Authorization", authHeader())
            .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}")
            .post(body.toJsonRequestBody())
            .build()

    suspend fun authenticate(username: String, password: String): Pair<String, String> {
        val body = buildJsonObject {
            put("Username", username)
            put("Pw", password)
        }.toString()
        val primaryUrl = "$base/emby/Users/AuthenticateByName"
        val fallbackUrl = "$base/Users/AuthenticateByName"
        val result = http.execute(buildAuthRequest(primaryUrl, body)) { first ->
            if (first.code == 404) null else parseAuthResponse(first)
        }
        return result ?: http.execute(buildAuthRequest(fallbackUrl, body), ::parseAuthResponse)
    }

    private fun parseAuthResponse(resp: Response): Pair<String, String> {
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
            throw IllegalStateException("Emby 认证失败 HTTP ${resp.code}${raw.take(80).takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""}")
        }
        val o = json.parseToJsonElement(raw).jsonObject
        val user = o["User"]?.jsonObject ?: throw IllegalStateException("响应缺少 User 字段")
        return user.str("Id") to o.str("AccessToken")
    }

    override suspend fun playSource(
        id: String,
        mediaSourceId: String?,
        externalSubtitles: List<ExternalSubtitle>,
    ): PlaySource {
        val uid = userIdOrNull()
        val pbUrl = buildString {
            append("$base/emby/Items/$id/PlaybackInfo?api_key=${token ?: ""}")
            if (uid != null) append("&UserId=$uid")
        }
        val resolved = runCatching {
            val req = Request.Builder()
                .url(pbUrl)
                .header("Content-Type", "application/json")
                .header("X-Emby-Token", token ?: "")
                .header("X-Emby-Authorization", authHeader())
                .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}")
                .post("{}".toJsonRequestBody())
                .build()
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute null
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                val playSessionId = root.str("PlaySessionId").takeIf { it.isNotBlank() }
                val sources = root["MediaSources"] as? JsonArray ?: return@execute null
                val src = sources.asSequence()
                    .mapNotNull { it as? JsonObject }
                    .firstOrNull { mediaSourceId.isNullOrBlank() || it.str("Id") == mediaSourceId }
                    ?: return@execute null
                val chosenId = src.str("Id").ifBlank { mediaSourceId }
                val container = src.str("Container").ifBlank { "mp4" }
                val protocol = src.str("Protocol")
                val path = src.str("Path")
                val directUrl = src.str("DirectStreamUrl")
                val transcodeUrl = src.str("TranscodingUrl")
                val streamUrl = when {
                    protocol.equals("Http", ignoreCase = true) && path.startsWith("http", ignoreCase = true) -> path
                    directUrl.startsWith("http", ignoreCase = true) -> directUrl
                    directUrl.isNotBlank() -> "$base${if (directUrl.startsWith("/")) "" else "/"}$directUrl"
                    transcodeUrl.startsWith("http", ignoreCase = true) -> transcodeUrl
                    transcodeUrl.isNotBlank() -> "$base${if (transcodeUrl.startsWith("/")) "" else "/"}$transcodeUrl"
                    else -> null
                }?.let(MediaBrowserApiClient::normalizeScheme)
                if (streamUrl.isNullOrBlank()) return@execute null
                PlaySource(
                    itemId = id,
                    streamUrl = streamUrl,
                    container = container,
                    directPlay = directUrl.isNotBlank() || protocol.equals("Http", ignoreCase = true),
                    mediaSourceId = chosenId,
                    externalSubtitles = externalSubtitles,
                    playSessionId = playSessionId,
                )
            }
        }.getOrNull()
        if (resolved != null) return resolved
        val srcPart = mediaSourceId?.takeIf { it.isNotBlank() }?.let { "&MediaSourceId=$it" }.orEmpty()
        return PlaySource(
            itemId = id,
            streamUrl = "$base/emby/Videos/$id/stream?api_key=$token&static=true$srcPart",
            container = "mp4",
            directPlay = true,
            mediaSourceId = mediaSourceId,
            externalSubtitles = externalSubtitles,
        )
    }
}
