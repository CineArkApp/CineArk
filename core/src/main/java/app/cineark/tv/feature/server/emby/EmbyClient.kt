package app.cineark.tv.feature.server.emby

import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.data.net.BackgroundPlaybackLookupRequest
import app.cineark.tv.core.data.net.PlaybackSetupRequest
import app.cineark.tv.core.data.net.RequestBackoffException
import app.cineark.tv.core.data.net.allowServerCleartextIf
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.server.ExternalSubtitle
import app.cineark.tv.feature.server.MediaBrowserApiClient
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.server.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Emby 客户端，对接 Emby REST API（公共请求已抽离至 [MediaBrowserApiClient]）：
 *   POST /emby/Users/AuthenticateByName  {Username,Pw}  → AccessToken（404/405 回退无 /emby 前缀）
 *   POST /emby/Items/{id}/PlaybackInfo → 仅原始直链（回退 /emby/Videos/{id}/stream）
 */
class EmbyClient(
    server: MediaServer,
    http: OkHttpClient,
    private val deviceId: String = clientPlatform.embyDeviceId,
) : MediaBrowserApiClient(server, http, emby = true) {

    data class AuthOutcome(
        val userId: String,
        val accessToken: String,
        val resolvedBaseUrl: String,
        val serverId: String,
    )

    override val browseErrorPrefix: String = "Emby 拉库失败 HTTP "

    private fun authHeader(includeToken: Boolean = true): String =
        buildMediaBrowserAuthHeader(deviceId, if (includeToken) token else null)

    override fun authedBuilder(url: String): Request.Builder =
        Request.Builder().url(url).allowServerCleartextIf(url.startsWith("http://", ignoreCase = true)).applyMediaBrowserHeaders(
            deviceId = deviceId,
            token = token,
            includeStandardAuthorization = false,
        )

    private fun buildAuthRequest(url: String, body: String): Request =
        Request.Builder()
            .url(url)
            .allowServerCleartextIf(url.startsWith("http://", ignoreCase = true))
            .header("Content-Type", "application/json")
            .applyMediaBrowserHeaders(
                deviceId = deviceId,
                token = null,
                includeStandardAuthorization = false,
            )
            .post(body.toJsonRequestBody())
            .build()

    suspend fun authenticate(username: String, password: String): Pair<String, String> =
        authenticateWithResolvedBase(username, password).let { it.userId to it.accessToken }

    suspend fun authenticateWithResolvedBase(
        username: String,
        password: String,
        allowUnprefixedFallback: Boolean = true,
    ): AuthOutcome {
        val body = buildJsonObject {
            put("Username", username)
            put("Pw", password)
        }.toString()
        val primaryUrl = "$base/emby/Users/AuthenticateByName"
        val fallbackUrl = "$base/Users/AuthenticateByName"
        val first = executeAuthPostFollowingRedirects(http, primaryUrl) { url -> buildAuthRequest(url, body) }
        val finalResp = if (allowUnprefixedFallback && (first.code == 404 || first.code == 405)) {
            executeAuthPostFollowingRedirects(http, fallbackUrl) { url -> buildAuthRequest(url, body) }
        } else {
            first
        }
        return parseAuthOutcome(finalResp)
    }

    private fun parseAuthOutcome(resp: AuthPostResult): AuthOutcome {
        if (!resp.isSuccessful) {
            throw IllegalStateException(
                formatAuthFailure(
                    prefix = "Emby 认证失败 HTTP ",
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
        return AuthOutcome(
            userId = user.str("Id"),
            accessToken = o.str("AccessToken"),
            resolvedBaseUrl = resolvedBase,
            serverId = o.str("ServerId"),
        )
    }

    override suspend fun playSource(
        id: String,
        mediaSourceId: String?,
        externalSubtitles: List<ExternalSubtitle>,
        forPlaybackSetup: Boolean,
    ): PlaySource {
        val uid = userIdOrNull()
        val pbUrl = buildStreamUrl(
            endpoint = "$base/emby/Items/$id/PlaybackInfo",
            token = token,
            extraParams = listOfNotNull(uid?.let { "UserId=$it" }),
        )
        val safeDeviceId = sanitizeDeviceId(deviceId)
        val streamAuthHeaders = buildMap {
            token?.takeIf { it.isNotBlank() }?.let { put("X-Emby-Token", it) }
            put("X-Emby-Authorization", authHeader())
            put("X-Emby-Client", "CineArk")
            put("X-Emby-Device-Name", clientPlatform.embyDeviceName)
            put("X-Emby-Device-Id", safeDeviceId)
            put("X-Emby-Client-Version", clientPlatform.versionName)
        }
        var resolved: PlaySource? = null
        val maxAttempts = if (forPlaybackSetup) 2 else 1
        for (attempt in 0 until maxAttempts) {
            var shouldRetry = false
            try {
                val req = authedBuilder(pbUrl)
                    .apply {
                        if (forPlaybackSetup) {
                            tag(PlaybackSetupRequest::class.java, PlaybackSetupRequest)
                        } else {
                            tag(BackgroundPlaybackLookupRequest::class.java, BackgroundPlaybackLookupRequest)
                        }
                    }
                    .header("Content-Type", "application/json")
                    .post(buildDirectPlayPlaybackInfoBody(mediaSourceId).toJsonRequestBody())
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
                        token = token,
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
        if (resolved != null) return resolved
        val fallbackStreamUrl = buildStreamUrl(
            endpoint = "$base/emby/Videos/$id/stream",
            token = token,
            extraParams = listOfNotNull(
                "static=true",
                mediaSourceId?.takeIf { it.isNotBlank() }?.let { "MediaSourceId=${java.net.URLEncoder.encode(it, "UTF-8")}" },
            ),
        )
        return PlaySource(
            itemId = id,
            streamUrl = fallbackStreamUrl,
            container = "mp4",
            directPlay = true,
            mediaSourceId = mediaSourceId,
            externalSubtitles = externalSubtitles,
            requestHeaders = streamAuthHeaders,
            serverOriginUrl = base,
            serverAuthHeaders = streamAuthHeaders,
            allowInsecureHttp = server.allowInsecureHttp,
        )
    }

    companion object {
        private const val PLAYBACK_INFO_RETRY_DELAY_MS = 300L
        private val AUTH_ENDPOINT_SUFFIXES = listOf("/emby/Users/AuthenticateByName", "/Users/AuthenticateByName")

        /** 拼接 Emby 相对流地址，防止 `/emby` 等子路径重复，并确保缺少 `api_key` 时自动补齐。 */
        internal fun resolveRelativeStreamUrl(baseUrl: String, relativePath: String, token: String?): String =
            MediaBrowserApiClient.resolveRelativeStreamUrl(baseUrl, relativePath, token)

        /** 构造仅 DirectPlay 的 Emby PlaybackInfo 请求体，禁止服务端触发转码。 */
        internal fun buildDirectPlayPlaybackInfoBody(mediaSourceId: String? = null): String =
            MediaBrowserApiClient.buildDirectPlayPlaybackInfoBody(mediaSourceId)
    }
}
