package app.cineark.tv.feature.server.jellyfin

import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.data.net.BackgroundPlaybackLookupRequest
import app.cineark.tv.core.data.net.PlaybackSetupRequest
import app.cineark.tv.core.data.net.RequestBackoffException
import app.cineark.tv.core.data.net.allowServerCleartextIf
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.ExternalSubtitle
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaBrowserApiClient
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.server.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Jellyfin 客户端，对接 Jellyfin REST API（公共请求已抽离至 [MediaBrowserApiClient]）：
 *   POST /Users/AuthenticateByName {Username,Pw} → AuthenticationResult.AccessToken
 *   GET  /MediaSegments/{itemId}（兼容旧版 Intro-Skipper 插件接口）
 */
class JellyfinClient(
    server: MediaServer,
    http: OkHttpClient,
    private val deviceId: String = clientPlatform.embyDeviceId,
) : MediaBrowserApiClient(
    server = server,
    http = http,
    emby = false,
) {
    override val detailExtraFields: String = ",Trickplay"
    override val browseErrorPrefix: String = "拉取媒体库失败 "

    data class AuthResult(
        val userId: String,
        val accessToken: String,
        val serverId: String,
        val resolvedBaseUrl: String = "",
    )

    override fun findPersonUrl(encodedQuery: String, uid: String?): String {
        val uidPart = uid?.let { "&userId=$it" }.orEmpty()
        return "$base/Persons?searchTerm=$encodedQuery&limit=5$uidPart"
    }

    override fun authedBuilder(url: String): Request.Builder =
        Request.Builder().url(url).allowServerCleartextIf(url.startsWith("http://", ignoreCase = true)).applyMediaBrowserHeaders(
            deviceId = deviceId,
            token = token,
            includeStandardAuthorization = true,
        )

    private fun jellyfinAuthHeader(includeToken: Boolean = true): String =
        buildMediaBrowserAuthHeader(deviceId, if (includeToken) token else null)

    suspend fun authenticate(username: String, password: String): AuthResult {
        val body = buildJsonObject {
            put("Username", username)
            put("Pw", password)
        }.toString()
        val resp = executeAuthPostFollowingRedirects(http, "$base/Users/AuthenticateByName") { url ->
            Request.Builder()
                .url(url)
                .allowServerCleartextIf(url.startsWith("http://", ignoreCase = true))
                .header("Content-Type", "application/json")
                .applyMediaBrowserHeaders(
                    deviceId = deviceId,
                    token = null,
                    includeStandardAuthorization = true,
                )
                .post(body.toJsonRequestBody())
                .build()
        }
        if (!resp.isSuccessful) {
            throw IllegalStateException(
                formatAuthFailure(
                    prefix = "认证失败 ",
                    code = resp.code,
                    rawBody = resp.body,
                    serverHeader = resp.serverHeader,
                    cfRayHeader = resp.cfRayHeader,
                ),
            )
        }
        val o = json.parseToJsonElement(resp.body).jsonObject
        val user = o["User"]?.jsonObject ?: throw IllegalStateException("响应缺少 User 字段")
        val resolvedBase = extractBaseUrlFromEndpoint(resp.finalUrl, AUTH_ENDPOINT_SUFFIXES) ?: base
        return AuthResult(
            userId = user.str("Id"),
            accessToken = o.str("AccessToken"),
            serverId = o.str("ServerId"),
            resolvedBaseUrl = resolvedBase,
        )
    }

    suspend fun item(id: String): LibraryItem {
        val req = authed(itemUrl(id))
        return http.execute(req) { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("获取条目失败 ${resp.code}")
            parser.mapItem(json.parseToJsonElement(resp.body!!.string()).jsonObject, imageMaxWidth = 400)
        }
    }

    override suspend fun playSource(
        id: String,
        mediaSourceId: String?,
        externalSubtitles: List<ExternalSubtitle>,
        forPlaybackSetup: Boolean,
    ): PlaySource = playSource(
        id = id,
        deviceProfile = "auto",
        mediaSourceId = mediaSourceId,
        externalSubtitles = externalSubtitles,
        forPlaybackSetup = forPlaybackSetup,
    )

    /** 解析播放源：auto 模式优先请求 PlaybackInfo 解析 .strm 直链与 RequiredHttpHeaders，失败回退静态直连流。 */
    suspend fun playSource(
        id: String,
        deviceProfile: String,
        mediaSourceId: String? = null,
        externalSubtitles: List<ExternalSubtitle> = emptyList(),
        forPlaybackSetup: Boolean = true,
    ): PlaySource {
        val sourceParam = mediaSourceId?.takeIf { it.isNotBlank() }?.let { "MediaSourceId=${java.net.URLEncoder.encode(it, "UTF-8")}" }
        // 本地流通过请求头鉴权，不向分段和直连 URL 追加账号凭据。
        val stream = buildStreamUrl(
            endpoint = "$base/Videos/$id/stream",
            token = null,
            extraParams = listOfNotNull("static=true", sourceParam),
        )
        val streamAuthHeaders = buildMap {
            token?.takeIf { it.isNotBlank() }?.let { put("X-Emby-Token", it) }
            put("Authorization", jellyfinAuthHeader())
            put("X-Emby-Authorization", jellyfinAuthHeader())
        }
        // 旧调用方即使指定 hls 也只能访问原始静态文件。
        if (deviceProfile != "auto") {
            return PlaySource(
                id, stream, "mp4", directPlay = true,
                mediaSourceId = mediaSourceId,
                externalSubtitles = externalSubtitles,
                requestHeaders = streamAuthHeaders,
                serverOriginUrl = base,
                serverAuthHeaders = streamAuthHeaders,
                allowInsecureHttp = server.allowInsecureHttp,
            )
        }
        val uid = userIdOrNull()
        val pbUrl = buildString {
            append("$base/Items/$id/PlaybackInfo")
            if (uid != null) append("?UserId=$uid")
        }
        var resolved: PlaySource? = null
        val maxAttempts = if (forPlaybackSetup) 2 else 1
        for (attempt in 0 until maxAttempts) {
            var shouldRetry = false
            try {
                val req = mutationBuilder(pbUrl)
                    .apply {
                        if (forPlaybackSetup) {
                            tag(PlaybackSetupRequest::class.java, PlaybackSetupRequest)
                        } else {
                            tag(BackgroundPlaybackLookupRequest::class.java, BackgroundPlaybackLookupRequest)
                        }
                    }
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "CineArk/${clientPlatform.versionName}")
                    .post(buildDirectPlayPlaybackInfoBody(mediaSourceId, userId = uid).toJsonRequestBody())
                    .build()
                val parsed = http.execute(req) { resp ->
                    if (!resp.isSuccessful) {
                        if (resp.code == 408 || resp.code in 500..599) {
                            shouldRetry = true
                        }
                        return@execute null
                    }
                    val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                    parsePlaybackInfoPlaySource(
                        root = root,
                        itemId = id,
                        baseUrl = base,
                        apiRoot = apiRoot,
                        token = null,
                        mediaSourceId = mediaSourceId,
                        externalSubtitles = externalSubtitles,
                        serverAuthHeaders = streamAuthHeaders,
                        allowInsecureHttp = server.allowInsecureHttp,
                    )
                }
                if (parsed != null) {
                    resolved = parsed
                    break
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: RequestBackoffException) {
                break
            } catch (_: IOException) {
                shouldRetry = true
            } catch (_: Throwable) {
                break
            }
            if (attempt + 1 < maxAttempts && shouldRetry) {
                delay(PLAYBACK_INFO_RETRY_DELAY_MS)
            } else {
                break
            }
        }
        return resolved ?: PlaySource(
            id,
            stream,
            "mp4",
            directPlay = true,
            mediaSourceId = mediaSourceId,
            externalSubtitles = externalSubtitles,
            requestHeaders = streamAuthHeaders,
            serverOriginUrl = base,
            serverAuthHeaders = streamAuthHeaders,
            allowInsecureHttp = server.allowInsecureHttp,
        )
    }

    /** 拉取 Jellyfin 原生 MediaSegments (10.10+) 或兼容旧版 Intro-Skipper 插件接口。 */
    suspend fun mediaSegments(itemId: String, durationMs: Long = 0L): List<IntroSegment> =
        mediaSegmentsWithProbe(itemId, durationMs).segments

    /**
     * 按已知服务端能力模式查询片头/片尾片段，避免不支持的 Jellyfin 服务端每集重复触发 3 次 404，
     * 也避免 Jellyfin 10.10+ 原生接口返回空列表（200）后继续无谓回落到旧版插件 404 接口。
     */
    internal suspend fun mediaSegmentsWithProbe(
        itemId: String,
        durationMs: Long = 0L,
        knownMode: MediaSegmentsEndpointMode = MediaSegmentsEndpointMode.UNKNOWN,
    ): MediaSegmentsProbeResult {
        if (knownMode == MediaSegmentsEndpointMode.UNSUPPORTED) {
            return MediaSegmentsProbeResult(emptyList(), MediaSegmentsEndpointMode.UNSUPPORTED, authoritative = true)
        }

        suspend fun queryPath(
            path: String,
            parserFn: (String, Long) -> List<IntroSegment>,
        ): Pair<Int?, List<IntroSegment>> {
            return runCatching {
                http.execute(authed("$base/$path")) { resp ->
                    val code = resp.code
                    val segs = if (resp.isSuccessful) parserFn(resp.body!!.string(), durationMs) else emptyList()
                    code to segs
                }
            }.getOrElse { t ->
                if (t is CancellationException) throw t
                null to emptyList()
            }
        }

        // 超时、响应格式异常或明确限流时，不再继续探测旧插件。
        fun stopProbe(code: Int?): Boolean = code == null || code == 401 || code == 403 ||
            code == 408 || code == 429 || code in 502..504

        suspend fun probeLegacy(nativeDefinitivelyUnsupported: Boolean): MediaSegmentsProbeResult {
            var allDefinitivelyUnsupported = nativeDefinitivelyUnsupported
            val legacyCandidates = listOf(
                "Episode/$itemId/IntroTimestamps" to MediaSegmentsEndpointMode.LEGACY_TIMESTAMPS,
                "Episode/$itemId/IntroSkipperSegments" to MediaSegmentsEndpointMode.LEGACY_SKIPPER,
            )
            for ((legacyPath, legacyMode) in legacyCandidates) {
                val (code, segs) = queryPath(legacyPath, ::parseLegacyIntroSkipper)
                if (code != null && code in 200..299) {
                    return MediaSegmentsProbeResult(segs, legacyMode, authoritative = true)
                }
                if (stopProbe(code)) {
                    return MediaSegmentsProbeResult(emptyList(), MediaSegmentsEndpointMode.UNKNOWN, authoritative = false)
                }
                if (code !in UNSUPPORTED_SEGMENT_STATUS_CODES) {
                    allDefinitivelyUnsupported = false
                }
            }
            return if (allDefinitivelyUnsupported) {
                MediaSegmentsProbeResult(emptyList(), MediaSegmentsEndpointMode.UNSUPPORTED, authoritative = true)
            } else {
                MediaSegmentsProbeResult(emptyList(), MediaSegmentsEndpointMode.UNKNOWN, authoritative = false)
            }
        }

        when (knownMode) {
            MediaSegmentsEndpointMode.NATIVE -> {
                val (code, segs) = queryPath("MediaSegments/$itemId", ::parseJellyfinMediaSegments)
                if (code != null && code in 200..299) {
                    return MediaSegmentsProbeResult(segs, MediaSegmentsEndpointMode.NATIVE, authoritative = true)
                }
                if (code == null || code !in UNSUPPORTED_SEGMENT_STATUS_CODES) {
                    return MediaSegmentsProbeResult(emptyList(), MediaSegmentsEndpointMode.NATIVE, authoritative = false)
                }
                return probeLegacy(nativeDefinitivelyUnsupported = true)
            }
            MediaSegmentsEndpointMode.LEGACY_TIMESTAMPS -> {
                val (code, segs) = queryPath("Episode/$itemId/IntroTimestamps", ::parseLegacyIntroSkipper)
                val ok = code != null && code in 200..299
                return MediaSegmentsProbeResult(segs, MediaSegmentsEndpointMode.LEGACY_TIMESTAMPS, authoritative = ok)
            }
            MediaSegmentsEndpointMode.LEGACY_SKIPPER -> {
                val (code, segs) = queryPath("Episode/$itemId/IntroSkipperSegments", ::parseLegacyIntroSkipper)
                val ok = code != null && code in 200..299
                return MediaSegmentsProbeResult(segs, MediaSegmentsEndpointMode.LEGACY_SKIPPER, authoritative = ok)
            }
            else -> Unit
        }

        val (nativeCode, nativeSegs) = queryPath("MediaSegments/$itemId", ::parseJellyfinMediaSegments)
        if (nativeCode != null && nativeCode in 200..299) {
            return MediaSegmentsProbeResult(nativeSegs, MediaSegmentsEndpointMode.NATIVE, authoritative = true)
        }
        if (stopProbe(nativeCode)) {
            return MediaSegmentsProbeResult(emptyList(), MediaSegmentsEndpointMode.UNKNOWN, authoritative = false)
        }
        return probeLegacy(nativeDefinitivelyUnsupported = nativeCode in UNSUPPORTED_SEGMENT_STATUS_CODES)
    }

    companion object {
        private const val PLAYBACK_INFO_RETRY_DELAY_MS = 300L
        private val UNSUPPORTED_SEGMENT_STATUS_CODES = setOf(404, 405, 501)
        private val AUTH_ENDPOINT_SUFFIXES = listOf("/emby/Users/AuthenticateByName", "/Users/AuthenticateByName")
    }
}

internal enum class MediaSegmentsEndpointMode {
    UNKNOWN,
    NATIVE,
    LEGACY_TIMESTAMPS,
    LEGACY_SKIPPER,
    UNSUPPORTED,
}

internal data class MediaSegmentsProbeResult(
    val segments: List<IntroSegment>,
    val mode: MediaSegmentsEndpointMode,
    val authoritative: Boolean,
)

/** 解析 Jellyfin 10.10+ 原生 GET /MediaSegments/{itemId} 响应。 */
internal fun parseJellyfinMediaSegments(rawJson: String, durationMs: Long = 0L): List<IntroSegment> {
    val root = Json.parseToJsonElement(rawJson).jsonObject
    val items = root["Items"] as? JsonArray ?: error("MediaSegments 响应缺少 Items")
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
    val root = Json.parseToJsonElement(rawJson).jsonObject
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
