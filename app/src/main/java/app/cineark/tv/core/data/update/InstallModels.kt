package app.cineark.tv.core.data.update

/**
 * 装包会话结果模型（重建混淆 fs8 / cz2 / cs8 / as8 / bs8 / wr8）。
 *
 * 对照 UpdateInstallResultReceiver.onReceive 实测：
 *   STATUS == -1            -> PENDING（待决：去开系统安装器）  原 fs8.p
 *   STATUS == 0             -> SUCCESS（成功）                 原 fs8.q
 *   STATUS == 其它(默认 1)  -> FAILURE（失败）                 原 fs8.r
 */
enum class InstallStatus { PENDING, SUCCESS, FAILURE }

/** 会话回调（重建 cz2，b(InstallResult)）。 */
interface SessionCallback {
    fun onResult(result: InstallResult)
}

/** 会话结果（重建 cs8.a=成功 / as8.a=安装器已拉起 / bs8=失败）。 */
sealed class InstallResult {
    /** 安装成功（原 cs8.a）。 */
    object Success : InstallResult()

    /** 系统安装器已拉起、待用户确认（原 as8.a）。 */
    object InstallerLaunched : InstallResult()

    /** 失败（原 bs8(message, fatal)）。fatal=连 abandonSession 都失败。 */
    data class Failure(val message: String, val fatal: Boolean = false) : InstallResult()
}

/** 安装器启动结果（重建 wr8：LAUNCHED=成功 p / BLOCKED=ActivityNotFound|Security q）。 */
enum class InstallerLaunchResult { LAUNCHED, BLOCKED }

