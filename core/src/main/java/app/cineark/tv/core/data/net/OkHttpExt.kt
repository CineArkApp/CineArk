package app.cineark.tv.core.data.net

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 异步执行 HTTP 请求并绑定协程取消：
 * - 协程取消时立即调用 [Call.cancel]，避免已废弃请求继续占用服务端与连接池。
 * - 读取、解析与关闭响应体均在 OkHttp 后台调度线程完成，只将结果交回调用方。
 */
suspend fun <T> OkHttpClient.execute(request: Request, read: (Response) -> T): T =
    suspendCancellableCoroutine { cont ->
        if (!cont.isActive) return@suspendCancellableCoroutine
        val call = newCall(request)
        cont.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (!cont.isActive) {
                    response.close()
                    return
                }
                try {
                    val result = response.use(read)
                    if (cont.isActive) cont.resume(result)
                } catch (t: Throwable) {
                    if (cont.isActive) {
                        cont.resumeWithException(t)
                    } else if (t is Error) {
                        throw t
                    }
                }
            }
        })
    }
