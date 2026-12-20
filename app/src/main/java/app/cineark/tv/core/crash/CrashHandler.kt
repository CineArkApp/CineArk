package app.cineark.tv.core.crash

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import app.cineark.tv.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * 全局未捕获异常处理器。
 *
 * 真实流程：
 *   uncaughtException -> b(th) 落盘 filesDir/crashes/latest.json（kotlinx a31 序列化：
 *   应用版本、系统版本、设备信息、堆栈与内存快照）
 *   -> Intent(CrashReportActivity) flags=268468224(NEW_TASK|CLEAR_TASK)
 *      + putExtra("app.cineark.tv.core.crash.CRASH_FILE_PATH", path)
 *   -> startActivity -> Process.killProcess(myPid)。
 *
 * CrashReportActivity 在 :crash 进程（manifest process=":crash"）。
 */
object CrashHandler {

    /** 崩溃文件路径 extra（供 CrashReportActivity 读取）。 */
    const val EXTRA_CRASH_FILE = "app.cineark.tv.core.crash.CRASH_FILE_PATH"

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            var path: String? = null
            runCatching { path = writeCrashReport(app, thread, e) }
            runCatching { launchReport(app, path) }
            runCatching { prev?.uncaughtException(thread, e) }
            Process.killProcess(Process.myPid())
        }
    }

    /** 落盘 crashes/latest.json，返回绝对路径（原 b(Throwable)）。 */
    private fun writeCrashReport(ctx: Context, thread: Thread, e: Throwable): String? {
        val dir = File(ctx.filesDir, "crashes").apply { mkdirs() }
        val file = File(dir, "latest.json")
        val sw = StringWriter().also { e.printStackTrace(PrintWriter(it)) }
        // 根因：沿 cause 链下钻到非 OOM 末端（原 b() 的 while 循环）。
        var root = e
        while (true) {
            val c = root.cause ?: break
            if (c === root) break
            root = c
        }
        val device = Build.MANUFACTURER + " " + Build.MODEL
        val json = buildString {
            appendLine("{")
            appendLine("  \"version\": \"${esc(BuildConfig.VERSION_NAME)}\",")
            appendLine("  \"release\": \"" + Build.VERSION.RELEASE + "\",")
            appendLine("  \"device\": \"" + esc(device) + "\",")
            appendLine("  \"thread\": \"" + esc(thread.name) + "\",")
            appendLine("  \"rootCause\": \"" + esc(root.toString()) + "\",")
            appendLine("  \"stack\": \"" + esc(sw.toString()) + "\"")
            appendLine("}")
        }
        file.writeText(json)
        return file.absolutePath
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")

    private fun launchReport(ctx: Context, path: String?) {
        val i = Intent(ctx, CrashReportActivity::class.java).apply {
            // 268468224 = FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            if (path != null) putExtra(EXTRA_CRASH_FILE, path)
        }
        ctx.startActivity(i)
    }
}
