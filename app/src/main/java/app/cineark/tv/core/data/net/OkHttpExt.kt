package app.cineark.tv.core.data.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** 请求、读取正文、解析、关闭均在 IO 线程完成。只将解析后的结果交回调用方。 */
suspend fun <T> OkHttpClient.execute(request: Request, read: (Response) -> T): T =
    withContext(Dispatchers.IO) { newCall(request).execute().use(read) }
