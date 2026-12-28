package app.cineark.tv.core.data.update

import java.util.concurrent.ConcurrentHashMap

/**
 * APK 安装会话注册表，维护待决 PackageInstaller 会话到回调的映射。
 */
object InstallSessionRegistry {

    private val sessions = ConcurrentHashMap<Int, SessionCallback>()

    /** 注册一个待决会话（提交安装前登记）。 */
    fun put(sessionId: Int, callback: SessionCallback) {
        sessions[sessionId] = callback
    }

    /** 获取会话回调。 */
    fun get(sessionId: Int): SessionCallback? = sessions[sessionId]

    /** 移除并返回会话回调。 */
    fun remove(sessionId: Int): SessionCallback? = sessions.remove(sessionId)

    /** 投递可恢复的失败回执。 */
    fun fail(sessionId: Int, message: String) {
        sessions.remove(sessionId)?.onResult(InstallResult.Failure(message))
    }

    /** 投递不可恢复的失败回执。 */
    fun failFatal(sessionId: Int, message: String) {
        sessions.remove(sessionId)?.onResult(InstallResult.Failure(message, fatal = true))
    }
}
