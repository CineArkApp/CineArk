package app.cineark.tv.core.data.update

/**
 * APK 安装会话结果模型，映射 PackageInstaller 回调状态：
 *   STATUS == -1 -> PENDING（待拉起系统安装器）
 *   STATUS == 0  -> SUCCESS（安装成功）
 *   其他值       -> FAILURE（安装失败）
 */
enum class InstallStatus { PENDING, SUCCESS, FAILURE }

/** 安装会话回调接口。 */
interface SessionCallback {
    fun onResult(result: InstallResult)
}

/** 安装会话结果。 */
sealed class InstallResult {
    /** 安装成功。 */
    object Success : InstallResult()

    /** 系统安装器已拉起，等待用户确认。 */
    object InstallerLaunched : InstallResult()

    /** 安装失败；fatal=true 表示会话无法清理或系统安装器不可用。 */
    data class Failure(val message: String, val fatal: Boolean = false) : InstallResult()
}

/** 拉起系统安装器的结果。 */
enum class InstallerLaunchResult { LAUNCHED, BLOCKED }

