package app.cineark.tv.feature.update

import android.content.Context

/**
 * 更新与崩溃上报通道（占位实现）。
 * 未配置自有更新源前不发起外部请求；后续如需接入，填入下方占位常量即可。
 */
object GithubReleaseUpdater {

    /** 自有更新源地址占位符（留空表示未配置更新通道）。 */
    const val UPDATE_FEED_URL_PLACEHOLDER: String = ""

    /** 自有崩溃上报地址占位符（留空表示未配置上报通道）。 */
    const val CRASH_REPORT_URL_PLACEHOLDER: String = ""

    data class Release(val tag: String, val apkUrl: String, val notes: String, val size: Long)

    fun isConfigured(): Boolean = UPDATE_FEED_URL_PLACEHOLDER.isNotBlank()

    /** 占位：未配置自有更新源前不发起任何外部请求。 */
    suspend fun latestRelease(): Release? = null

    /** 占位：未配置自有上报地址前不外发任何崩溃日志。 */
    fun reportCrash(ctx: Context, message: String) {
        // 占位：暂未配置崩溃上报通道
    }
}
