package app.cineark.tv.core.data.update

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import app.cineark.tv.feature.update.UpdateCoordinator

/**
 * PackageInstaller 装包会话结果广播接收器。
 *
 * 双重身份：
 *   1. 清单注册 PACKAGE_REPLACED / MY_PACKAGE_REPLACED（scheme=package）——应用被替换时回调。
 *   2. 作为 PackageInstaller.Session 的状态回执接收器：安装器把结果广播到本 receiver，
 *      携带 update_install_session_id + android.content.pm.extra.STATUS(+_MESSAGE) + android.intent.extra.INTENT。
 *
 * 处理 PackageInstaller 会话回调 extras：
 *   STATUS==-1   -> PENDING：取 INTENT 开系统安装器；成功 -> 会话回 InstallerLaunched；
 *                   ActivityNotFound/Security -> abandonSession + "此设备无法打开系统安装页面"
 *                   （abandon 也失败 -> fatal 回执）。
 *   STATUS==0    -> SUCCESS：remove(sessionId).onResult(Success)（并触发更新后刷新）。
 *   STATUS==其它 -> FAILURE：STATUS_MESSAGE 或 "系统安装器返回失败"。
 */
class UpdateInstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val sessionId = intent.getIntExtra(EXTRA_SESSION_ID, -1)
        val raw = intent.getIntExtra(EXTRA_STATUS, 1)
        val status = when {
            raw == -1 -> InstallStatus.PENDING
            raw == 0 -> InstallStatus.SUCCESS
            else -> InstallStatus.FAILURE
        }
        when (status) {
            InstallStatus.PENDING -> handlePending(context, sessionId, intent)
            InstallStatus.SUCCESS -> {
                InstallSessionRegistry.remove(sessionId)?.onResult(InstallResult.Success)
                // 安装成功后清理下载的安装包。
                if (sessionId >= 0) UpdateCoordinator.onUpdated(context)
            }
            InstallStatus.FAILURE -> {
                val msg = intent.getStringExtra(EXTRA_STATUS_MESSAGE) ?: DEFAULT_FAILURE
                InstallSessionRegistry.fail(sessionId, msg)
            }
        }
    }

    /** PENDING：拉起系统应用安装器进行确认安装。 */
    private fun handlePending(context: Context, sessionId: Int, intent: Intent) {
        @Suppress("DEPRECATION")
        val installIntent: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_INSTALL_INTENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_INSTALL_INTENT)
        }

        val launched = try {
            if (installIntent == null) {
                InstallerLaunchResult.BLOCKED
            } else {
                installIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(installIntent)
                InstallerLaunchResult.LAUNCHED
            }
        } catch (e: ActivityNotFoundException) {
            InstallerLaunchResult.BLOCKED
        } catch (e: SecurityException) {
            InstallerLaunchResult.BLOCKED
        }

        when (launched) {
            InstallerLaunchResult.LAUNCHED ->
                InstallSessionRegistry.get(sessionId)?.onResult(InstallResult.InstallerLaunched)
            InstallerLaunchResult.BLOCKED -> {
                val abandonError = runCatching {
                    context.packageManager.packageInstaller.abandonSession(sessionId)
                }.exceptionOrNull()
                if (abandonError == null) {
                    InstallSessionRegistry.fail(sessionId, CANNOT_OPEN_INSTALLER)
                } else {
                    val detail = abandonError.message ?: abandonError.javaClass.simpleName
                    InstallSessionRegistry.failFatal(
                        sessionId,
                        "$CANNOT_OPEN_INSTALLER：$detail",
                    )
                }
            }
        }
    }

    companion object {
        val a = 0
        private const val EXTRA_SESSION_ID = "update_install_session_id"
        private const val EXTRA_STATUS = "android.content.pm.extra.STATUS"
        private const val EXTRA_STATUS_MESSAGE = "android.content.pm.extra.STATUS_MESSAGE"
        private const val EXTRA_INSTALL_INTENT = "android.intent.extra.INTENT"
        private const val DEFAULT_FAILURE = "安装失败"
        private const val CANNOT_OPEN_INSTALLER = "无法打开系统安装器"
    }
}

