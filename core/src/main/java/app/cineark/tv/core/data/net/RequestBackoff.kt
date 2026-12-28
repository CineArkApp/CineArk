package app.cineark.tv.core.data.net

import app.cineark.tv.core.data.cache.BoundedLruMap
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okio.ByteString.Companion.encodeUtf8
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** 避免缓存键保留原始凭据，或因 String.hashCode 相同而串用不同登录会话。 */
fun String.credentialFingerprint(): String = encodeUtf8().sha256().hex()

/** Shared by the API and image dispatchers. Reject queued calls without sleeping on an OkHttp thread. */
class RequestBackoff(
    private val clockMs: () -> Long = System::currentTimeMillis,
) : Interceptor {
    private val deadlines = BoundedLruMap<String, Long>(128)

    private fun defer(key: String, until: Long) = synchronized(deadlines) {
        deadlines[key] = maxOf(deadlines[key] ?: 0L, until)
    }

    private fun retryAt(header: String?, now: Long): Long {
        val value = header?.trim()
        val seconds = value?.toLongOrNull()
        val target = if (seconds != null && seconds >= 0) {
            now + seconds.coerceAtMost(MAX_RETRY_AFTER_MS / 1000L) * 1000L
        } else {
            value?.let {
                runCatching { ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
                    .getOrNull()
            } ?: (now + 60_000L)
        }
        return target.coerceAtMost(now + MAX_RETRY_AFTER_MS)
    }

    private fun extractCredential(request: okhttp3.Request): String? {
        request.header("X-Emby-Token")?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        request.url.queryParameter("api_key")?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        for (name in AUTH_HEADERS) {
            val raw = request.header(name)?.trim().orEmpty()
            if (raw.isEmpty()) continue
            MEDIA_BROWSER_TOKEN_REGEX.find(raw)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotEmpty() }?.let { return it }
            if (raw.startsWith("Bearer ", ignoreCase = true)) {
                raw.substring(7).trim().takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        return null
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        val origin = "${url.scheme}://${url.host}:${url.port}"
        val isImage = request.tag(ImageRequest::class.java) != null
        val isBackgroundLookup = request.tag(BackgroundPlaybackLookupRequest::class.java) != null
        val isPlaybackSetup = !isBackgroundLookup && !isImage && (
            request.tag(PlaybackSetupRequest::class.java) != null ||
                (request.method == "POST" && url.encodedPath.endsWith("/PlaybackInfo", ignoreCase = true))
            )
        val readKey = when {
            request.tag(PreviewRequest::class.java) != null -> "preview:$origin"
            isImage -> "image:$origin"
            else -> "read:$origin"
        }
        val read = request.method == "GET" || request.method == "HEAD"
        // 失效凭据只影响当前账号。403 可能仅表示没有某个资源的权限。
        val credential = extractCredential(request)?.credentialFingerprint()
        val account = credential?.let { "auth:$origin:$it" }
        val endpoint = "denied:$origin:$credential:${request.method}:${url.encodedPath}"
        val playbackLimitKey = "playback429:$origin"
        val imageLimitKey = "image429:$origin"
        val now = clockMs()
        if (isPlaybackSetup) {
            // 关键起播请求（PlaybackInfo / 起播前季集与详情查询）不应被海报/首页/预取触发的外围 429 或 read 退避阻断，仅遵循自身 429 冷却。
            if (now < (deadlines[playbackLimitKey] ?: 0L)) throw RequestBackoffException("服务器限流中，请稍后再试 (429)")
        } else {
            if (now < (deadlines[origin] ?: 0L)) throw RequestBackoffException("服务器限流中，请稍后再试 (429)")
            if (isImage && now < (deadlines[imageLimitKey] ?: 0L)) throw RequestBackoffException("图片服务限流中，请稍后再试 (429)")
        }
        if (account != null && now < (deadlines[account] ?: 0L)) throw RequestBackoffException("账号认证失败 (401)")
        if (now < (deadlines[endpoint] ?: 0L)) throw RequestBackoffException("请求无权限，请稍后再试")
        if (read && !isPlaybackSetup && now < (deadlines[readKey] ?: 0L)) throw RequestBackoffException("服务器暂时不可用，请稍后重试")
        val response = try {
            chain.proceed(request)
        } catch (e: IOException) {
            if (read && !isPlaybackSetup && !chain.call().isCanceled()) defer(readKey, clockMs() + 3_000L)
            throw e
        }
        val received = clockMs()
        when (response.code) {
            401 -> if (account != null) {
                defer(account, received + 10_000L)
            } else if (read) {
                defer(endpoint, received + 10_000L)
            }
            403 -> if (read) defer(endpoint, received + 10_000L)
            429 -> {
                val until = retryAt(response.header("Retry-After"), received)
                when {
                    isPlaybackSetup -> defer(playbackLimitKey, until)
                    isImage -> defer(imageLimitKey, until)
                    else -> defer(origin, until)
                }
            }
            502, 503, 504 -> if (read && !isPlaybackSetup) {
                val retry = response.header("Retry-After")
                defer(readKey, if (retry.isNullOrBlank()) received + 3_000L else retryAt(retry, received))
            }
        }
        return response
    }

    companion object {
        private const val MAX_RETRY_AFTER_MS = 15L * 60_000L
        private val AUTH_HEADERS = arrayOf("Authorization", "X-Emby-Authorization")
        private val MEDIA_BROWSER_TOKEN_REGEX = Regex("""(?i)\bToken\s*=\s*"([^"]+)"""")
    }
}

/** 由本地 [RequestBackoff] 熔断冷却直接拒绝的异常，区别于真实网络 I/O 故障，调用方无需执行瞬态重试等待。 */
internal class RequestBackoffException(message: String) : IOException(message)

internal object PreviewRequest

/** 标记 Coil / 头像等图片请求，将其瞬态失败与 429 退避隔离在独立槽位，避免单张海报异常误伤前景 API 详情/列表请求。 */
object ImageRequest

/** 标记关键起播元数据请求（如 PlaybackInfo 与起播前季集/详情查询），使其免受外围海报/首页/预取退避误伤。 */
internal object PlaybackSetupRequest

/** 标记后台非关键播放源探测（如首页 Hero 预告片或闲时预取），确保遵循普通外围退避且不污染真实起播冷却槽。 */
internal object BackgroundPlaybackLookupRequest

internal fun OkHttpClient.withRequestBackoff(clockMs: () -> Long): OkHttpClient {
    if (interceptors.any { it is RequestBackoff }) return this
    return newBuilder().apply { interceptors().add(0, RequestBackoff(clockMs)) }.build()
}
