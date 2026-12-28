package app.cineark.tv.core.crash

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import app.cineark.tv.core.clientPlatform
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * 全局未捕获异常处理器。
 *
 * 工作流程：
 *   uncaughtException -> 落盘 filesDir/crashes/latest.json（应用版本、系统版本、设备信息、堆栈与根因）
 *   -> Intent(reportActivityClass) flags=NEW_TASK|CLEAR_TASK
 *      + putExtra("app.cineark.tv.core.crash.CRASH_FILE_PATH", path)
 *   -> startActivity -> Process.killProcess(myPid)。
 */
object CrashHandler {

    /** 崩溃文件路径 extra（供 CrashReportActivity 读取）。 */
    const val EXTRA_CRASH_FILE = "app.cineark.tv.core.crash.CRASH_FILE_PATH"

    fun latestCrashFile(ctx: Context): File? =
        File(ctx.filesDir, "crashes/latest.json").takeIf { it.isFile && it.length() > 0L }

    fun install(
        ctx: Context,
        reportActivityClass: Class<out Activity>,
        versionName: String = clientPlatform.versionName,
    ) {
        val app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { StartupGuard.onUncaughtCrash(app, versionName) }
            var path: String? = null
            runCatching { path = writeCrashReport(app, thread, e, versionName) }
            val launched = runCatching { launchReport(app, reportActivityClass, path) }.isSuccess
            if (launched) {
                runCatching { Thread.sleep(300L) }
            } else {
                runCatching { prev?.uncaughtException(thread, e) }
            }
            Process.killProcess(Process.myPid())
            kotlin.system.exitProcess(10)
        }
    }

    /** 落盘 crashes/latest.json，并尽力镜像到外部私有目录便于 ADB 排查。 */
    private fun writeCrashReport(ctx: Context, thread: Thread, e: Throwable, versionName: String): String? {
        val dir = File(ctx.filesDir, "crashes").apply { mkdirs() }
        val file = File(dir, "latest.json")
        val sw = StringWriter().also { e.printStackTrace(PrintWriter(it)) }
        var root = e
        while (true) {
            val c = root.cause ?: break
            if (c === root) break
            root = c
        }
        val device = Build.MANUFACTURER + " " + Build.MODEL
        val json = buildString {
            appendLine("{")
            appendLine("  \"version\": \"${esc(versionName)}\",")
            appendLine("  \"release\": \"" + Build.VERSION.RELEASE + "\",")
            appendLine("  \"device\": \"" + esc(device) + "\",")
            appendLine("  \"thread\": \"" + esc(thread.name) + "\",")
            appendLine("  \"rootCause\": \"" + esc(root.toString()) + "\",")
            appendLine("  \"stack\": \"" + esc(sw.toString()) + "\"")
            appendLine("}")
        }
        file.writeText(json)
        runCatching {
            val extDir = ctx.getExternalFilesDir(null)?.let { File(it, "crashes").apply { mkdirs() } }
            extDir?.let { File(it, "latest.json").writeText(json) }
        }
        return file.absolutePath
    }

    private fun esc(s: String) = s
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
        .replace("\t", "\\t")

    private fun launchReport(ctx: Context, reportActivityClass: Class<out Activity>, path: String?) {
        val i = Intent(ctx, reportActivityClass).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            if (path != null) putExtra(EXTRA_CRASH_FILE, path)
        }
        ctx.startActivity(i)
    }
}
