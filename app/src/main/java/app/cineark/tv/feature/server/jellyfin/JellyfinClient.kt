package app.cineark.tv.feature.server.jellyfin

import app.cineark.tv.BuildConfig
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.intro.IntroKind
import app.cineark.tv.feature.intro.IntroSegment
import app.cineark.tv.feature.server.ExternalSubtitle
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaBrowserApiClient
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.server.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Jellyfin 客户端，对接 Jellyfin REST API（公共请求已抽离至 [MediaBrowserApiClient]）：
 *   POST /Users/AuthenticateByName {Username,Pw} → AuthenticationResult.AccessToken
 *   GET  /MediaSegments/{itemId}（兼容旧版 Intro-Skipper 插件接口）
 */
class JellyfinClient(server: MediaServer, http: OkHttpClient) : MediaBrowserApiClient(
    server = server,
    http = http.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
    emby = false,
) {
    override val detailExtraFields: String = ",Trickplay"
    override val browseErrorPrefix: String = "拉取媒体库失败 "

    data class AuthResult(val userId: String, val accessToken: String, val serverId: String)

    override fun findPersonUrl(encodedQuery: String, uid: String?): String {
        val uidPart = uid?.let { "&userId=$it" }.orEmpty()
        return "$base/Persons?searchTerm=$encodedQuery&limit=5$uidPart"
    }

    override fun authedBuilder(url: String): Request.Builder =
        Request.Builder().url(url)
            .header("X-Emby-Token", token ?: "")
            .header("X-Emby-Client", "CineArk")
            .header("X-Emby-Device-Name", "CineArk")

    override fun mutationBuilder(url: String): Request.Builder =
        authedBuilder(url).header("Authorization", jellyfinAuthHeader())

    private fun jellyfinAuthHeader(): String =
        "MediaBrowser Client=\"CineArk\", Device=\"${BuildConfig.EMBY_DEVICE_NAME}\", DeviceId=\"${BuildConfig.EMBY_DEVICE_ID}\", Version=\"${BuildConfig.VERSION_NAME}\", Token=\"${token.orEmpty()}\""

    suspend fun authenticate(username: String, password: String): AuthResult {
        val body = buildJsonObject {
            put("Username", username)
            put("Pw", password)
        }.toString()
        val req = Request.Builder()
            .url("$base/Users/AuthenticateByName")
            .header("Content-Type", "application/json")
            .post(body.toJsonRequestBody())
            .build()
        return http.execute(req) { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("认证失败 ${resp.code}")
            val o = json.parseToJsonElement(resp.body!!.string()).jsonObject
            val user = o["User"]?.jsonObject ?: throw IllegalStateException("响应缺少 User 字段")
            AuthResult(
                userId = user.str("Id"),
                accessToken = o.str("AccessToken"),
                serverId = o.str("ServerId").ifBlank { server.id },
            )
        }
    }

    suspend fun item(id: String): LibraryItem {
        val req = authed(itemUrl(id))
        return http.execute(req) { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("获取条目失败 ${resp.code}")
            parser.mapItem(json.parseToJsonElement(resp.body!!.string()).jsonObject)
        }
    }

    override suspend fun playSource(
        id: String,
        mediaSourceId: String?,
        externalSubtitles: List<ExternalSubtitle>,
    ): PlaySource = playSource(
        id = id,
        deviceProfile = "auto",
        mediaSourceId = mediaSourceId,
        externalSubtitles = externalSubtitles,
    )

    /** 解析播放源：auto 模式优先请求 PlaybackInfo 解析 .strm 直链与 RequiredHttpHeaders，失败回退静态直连流。 */
    suspend fun playSource(
        id: String,
        deviceProfile: String,
        mediaSourceId: String? = null,
        externalSubtitles: List<ExternalSubtitle> = emptyList(),
    ): PlaySource {
        val srcPart = mediaSourceId?.takeIf { it.isNotBlank() }?.let { "&MediaSourceId=$it" }.orEmpty()
        val stream = "$base/Videos/$id/stream?api_key=$token&static=true$srcPart"
        val hls = "$base/videos/$id/master.m3u8?api_key=$token$srcPart"
        val streamAuthHeaders = buildMap {
            token?.takeIf { it.isNotBlank() }?.let { put("X-Emby-Token", it) }
            put("Authorization", jellyfinAuthHeader())
        }
        if (deviceProfile != "auto") {
            return PlaySource(
                id,
                hls,
                "ts",
                directPlay = false,
                mediaSourceId = mediaSourceId,
                externalSubtitles = externalSubtitles,
                requestHeaders = streamAuthHeaders,
            )
        }
        val uid = userIdOrNull()
        val pbUrl = buildString {
            append("$base/Items/$id/PlaybackInfo")
            if (uid != null) append("?UserId=$uid")
        }
        val resolved = runCatching {
            val req = mutationBuilder(pbUrl)
                .header("Content-Type", "application/json")
                .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}")
                .post(buildDirectPlayPlaybackInfoBody(mediaSourceId, userId = uid).toJsonRequestBody())
                .build()
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute null
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                parsePlaybackInfoPlaySource(
                    root = root,
                    itemId = id,
                    baseUrl = base,
                    apiRoot = apiRoot,
                    token = token,
                    mediaSourceId = mediaSourceId,
                    externalSubtitles = externalSubtitles,
                    serverAuthHeaders = streamAuthHeaders,
                )
            }
        }.getOrNull()
        return resolved ?: PlaySource(
            id,
            stream,
            "mp4",
            directPlay = true,
            listOf("deviceProfile=$deviceProfile"),
            mediaSourceId,
            externalSubtitles,
            requestHeaders = streamAuthHeaders,
        )
    }

    /** 拉取 Jellyfin 原生 MediaSegments (10.10+) 或兼容旧版 Intro-Skipper 插件接口。 */
    suspend fun mediaSegments(itemId: String, durationMs: Long = 0L): List<IntroSegment> {
        val native = runCatching {
            http.execute(authed("$base/MediaSegments/$itemId")) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                parseJellyfinMediaSegments(resp.body!!.string(), durationMs)
            }
        }.getOrNull().orEmpty()
        if (native.isNotEmpty()) return native

        for (legacyPath in listOf("Episode/$itemId/IntroTimestamps", "Episode/$itemId/IntroSkipperSegments")) {
            val legacy = runCatching {
                http.execute(authed("$base/$legacyPath")) { resp ->
                    if (!resp.isSuccessful) return@execute emptyList()
                    parseLegacyIntroSkipper(resp.body!!.string(), durationMs)
                }
            }.getOrNull().orEmpty()
            if (legacy.isNotEmpty()) return legacy
        }
        return emptyList()
    }
}

/** 解析 Jellyfin 10.10+ 原生 GET /MediaSegments/{itemId} 响应。 */
internal fun parseJellyfinMediaSegments(rawJson: String, durationMs: Long = 0L): List<IntroSegment> {
    val root = runCatching { Json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull() ?: return emptyList()
    val items = root["Items"] as? JsonArray ?: return emptyList()
    return items.mapNotNull { elem ->
        val o = elem as? JsonObject ?: return@mapNotNull null
        val type = o.str("Type").lowercase()
        val (kind, label, conf) = when (type) {
            "intro" -> Triple(IntroKind.OP, "片头", 0.98f)
            "recap" -> Triple(IntroKind.OP, "前情提要", 0.90f)
            "outro", "credits" -> Triple(IntroKind.ED, "片尾", 0.98f)
            "preview" -> Triple(IntroKind.ED, "下集预告", 0.90f)
            else -> return@mapNotNull null
        }
        val startTicks = (o["StartTicks"] as? JsonPrimitive)?.content?.toLongOrNull() ?: return@mapNotNull null
        val endTicks = (o["EndTicks"] as? JsonPrimitive)?.content?.toLongOrNull()
        val startMs = (startTicks / 10_000L).coerceAtLeast(0L)
        val endMs = if (endTicks != null && endTicks > startTicks) {
            endTicks / 10_000L
        } else if (kind == IntroKind.ED && durationMs > startMs) {
            durationMs
        } else return@mapNotNull null
        IntroSegment(kind, startMs, endMs, label, source = "server", confidence = conf)
    }
}

/** 解析 Jellyfin 10.9 及更早版本 Intro-Skipper 插件响应（秒级浮点时间戳）。 */
internal fun parseLegacyIntroSkipper(rawJson: String, durationMs: Long = 0L): List<IntroSegment> {
    val root = runCatching { Json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull() ?: return emptyList()
    val out = mutableListOf<IntroSegment>()
    fun parseObj(obj: JsonObject?, kind: IntroKind, label: String) {
        if (obj == null) return
        val sSec = ((obj["IntroStart"] ?: obj["Start"] ?: obj["start"]) as? JsonPrimitive)
            ?.content?.toDoubleOrNull() ?: return
        val eSec = ((obj["IntroEnd"] ?: obj["End"] ?: obj["end"]) as? JsonPrimitive)
            ?.content?.toDoubleOrNull()
        val startMs = (sSec * 1000.0).toLong().coerceAtLeast(0L)
        val endMs = if (eSec != null && eSec > sSec) {
            (eSec * 1000.0).toLong()
        } else if (kind == IntroKind.ED && durationMs > startMs) {
            durationMs
        } else return
        out += IntroSegment(kind, startMs, endMs, label, source = "server", confidence = 0.96f)
    }
    if (root.containsKey("Introduction") || root.containsKey("Credits")) {
        parseObj(root["Introduction"] as? JsonObject, IntroKind.OP, "片头")
        parseObj(root["Credits"] as? JsonObject, IntroKind.ED, "片尾")
    } else if (root.containsKey("IntroStart") || root.containsKey("Start")) {
        parseObj(root, IntroKind.OP, "片头")
    }
    return out
}
