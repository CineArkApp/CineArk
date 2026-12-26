package app.cineark.tv.core.data.net

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource

/** 判定异常是否表示服务端凭据已失效（HTTP 401）。 */
@OptIn(UnstableApi::class)
internal fun isAuthExpiredHttpError(t: Throwable?): Boolean {
    var cur: Throwable? = t
    var depth = 0
    while (cur != null && depth++ < 8) {
        if (cur is HttpDataSource.InvalidResponseCodeException && cur.responseCode == 401) {
            return true
        }
        val msg = cur.message.orEmpty()
        if (cur is RequestBackoffException && msg.contains("401")) {
            return true
        }
        if (msg.contains("HTTP 401", ignoreCase = true) ||
            msg.contains("失败 401") ||
            msg.contains("(401)")
        ) {
            return true
        }
        cur = cur.cause
    }
    return false
}
