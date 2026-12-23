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
internal fun String.credentialFingerprint(): String = encodeUtf8().sha256().hex()

/** Shared by the API and image dispatchers. Reject queued calls without sleeping on an OkHttp thread. */
internal class RequestBackoff(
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
        val readKey = if (request.tag(PreviewRequest::class.java) != null) "preview:$origin" else "read:$origin"
        val read = request.method == "GET" || request.method == "HEAD"
        // 失效凭据只影响当前账号。403 可能仅表示没有某个资源的权限。
        val credential = extractCredential(request)?.credentialFingerprint()
        val account = credential?.let { "auth:$origin:$it" }
        val endpoint = "denied:$origin:$credential:${request.method}:${url.encodedPath}"
        val now = clockMs()
        if (now < (deadlines[origin] ?: 0L)) throw IOException("服务器限流中，请稍后再试 (429)")
        if (account != null && now < (deadlines[account] ?: 0L)) throw IOException("账号认证失败 (401)")
        if (now < (deadlines[endpoint] ?: 0L)) throw IOException("请求无权限，请稍后再试")
        if (read && now < (deadlines[readKey] ?: 0L)) throw IOException("服务器暂时不可用，请稍后重试")
        val response = try {
            chain.proceed(request)
        } catch (e: IOException) {
            if (read && !chain.call().isCanceled()) defer(readKey, clockMs() + 3_000L)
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
            429 -> defer(origin, retryAt(response.header("Retry-After"), received))
            502, 503, 504 -> if (read) {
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

internal object PreviewRequest

internal fun OkHttpClient.withRequestBackoff(clockMs: () -> Long): OkHttpClient {
    if (interceptors.any { it is RequestBackoff }) return this
    return newBuilder().apply { interceptors().add(0, RequestBackoff(clockMs)) }.build()
}
