package app.cineark.tv.core.crash

import android.content.Context
import android.os.Process
import app.cineark.tv.core.clientPlatform
import java.io.File

/**
 * 启动守卫与连续崩溃恢复状态管理。
 *
 * 机制：
 *   filesDir/startup_guard/pid 三行： pid / version / count
 *   启动时读取：
 *     status=="recovery" 且 version==currentVersion -> count=2（强制恢复模式）
 *     status=="retry"    且 version==currentVersion -> count=1
 *     version!=currentVersion                       -> 0
 *     否则 -> 文件内 count + 1
 *   recoveryCount >= 2 时进入恢复模式，MainActivity 跳转 RecoveryActivity。
 */
object StartupGuard {

    val VERSION: String get() = clientPlatform.versionName

    /** 是否处于崩溃恢复模式。 */
    @Volatile
    var recoveryMode: Boolean = false

    /** 连续异常启动计数。 */
    @Volatile
    var recoveryCount: Int = 0

    /** 本次进程是否已完成首帧启动确认。 */
    @Volatile
    var startupCompleted: Boolean = false

    /** 启动状态守卫文件名。 */
    fun pidFile(ctx: Context): File = File(File(ctx.filesDir, "startup_guard"), "pid")

    /** 写入启动状态守卫文件。 */
    fun write(ctx: Context, count: Int, currentVersion: String = VERSION) {
        runCatching {
            val f = pidFile(ctx)
            f.parentFile?.mkdirs()
            f.writeText(Process.myPid().toString() + "\n" + currentVersion + "\n" + count)
        }
    }

    /** 标记本次启动成功（删旧文件后写 "ok"）。 */
    fun markOk(ctx: Context) {
        startupCompleted = true
        recoveryCount = 0
        recoveryMode = false
        runCatching {
            val f = pidFile(ctx)
            if (f.exists()) f.delete()
            if (!f.exists()) f.writeText("ok")
        }
    }

    /** 标记需要恢复（写 recovery / version / count 三行）。 */
    fun markRecovery(ctx: Context, count: Int, currentVersion: String = VERSION) {
        runCatching {
            val f = pidFile(ctx)
            f.parentFile?.mkdirs()
            f.writeText("recovery\n" + currentVersion + "\n" + count)
        }
    }

    /** 未捕获异常回调：仅在首帧启动确认前累加崩溃计数，启动成功后的运行期崩溃不触发清缓存恢复。 */
    fun onUncaughtCrash(ctx: Context, currentVersion: String = VERSION) {
        if (startupCompleted) return
        val nextCount = onUncaughtCrashFile(pidFile(ctx), recoveryCount, currentVersion)
        recoveryCount = nextCount
        recoveryMode = nextCount >= 2
    }

    internal fun onUncaughtCrashFile(f: File, previousCount: Int, currentVersion: String = VERSION): Int {
        val nextCount = (previousCount.coerceAtLeast(0)) + 1
        runCatching {
            f.parentFile?.mkdirs()
            val status = if (nextCount >= 2) "recovery" else "retry"
            f.writeText("$status\n$currentVersion\n$nextCount")
        }
        return nextCount
    }

    /** 读 pid 守卫文件，计算恢复计数。 */
    fun read(ctx: Context, currentVersion: String = VERSION): Int {
        startupCompleted = false
        return readFile(pidFile(ctx), currentVersion)
    }

    internal fun readFile(f: File, currentVersion: String = VERSION): Int {
        if (!f.exists()) return 0
        return runCatching {
            val lines = f.readLines()
            val status = lines.getOrNull(0)?.trim()
            val version = lines.getOrNull(1)?.trim()
            val fileCount = lines.getOrNull(2)?.trim()?.toIntOrNull() ?: 0
            when {
                status == "recovery" && version == currentVersion -> 2
                status == "retry" && version == currentVersion -> 1
                // 首行是 write() 写的进程 pid（数字）且 version 匹配：上次进程在
                // markOk 之前被外部杀掉（非崩溃）——残留视为一次启动尝试，重置为 1，
                // 不得继续累加（否则杀进程几次后误进恢复页）。
                status != null && status.toIntOrNull() != null && version == currentVersion -> 1
                version != currentVersion -> 0
                else -> fileCount + 1
            }
        }.getOrDefault(0)
    }
}
