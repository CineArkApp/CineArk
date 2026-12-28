package app.cineark.tv.core.data.update

import android.content.Context
import java.io.File

/** 更新下载目录 APK 安装包缓存清理工具（供存储管理、广播接收器与更新协调器共用）。 */
object UpdateApkCache {
    fun clearUpdateApks(ctx: Context) {
        // 更新成功只清理安装包，保留图片、弹幕和拖动预览缓存。
        File(ctx.cacheDir, "update").listFiles()?.forEach { file ->
            if (file.isFile && file.name.startsWith("cineark-") &&
                (file.name.endsWith(".apk") || file.name.endsWith(".apk.tmp"))
            ) file.delete()
        }
    }

    /** 清理残留的临时下载文件与已过期的历史安装包（避免 ACTION_VIEW 安装后安装包永久占用缓存）。 */
    fun pruneStaleUpdateApks(
        ctx: Context,
        maxAgeMs: Long = 24L * 60 * 60 * 1000L,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val dir = File(ctx.cacheDir, "update")
        if (!dir.isDirectory) return
        val cutoff = nowMs - maxAgeMs
        dir.listFiles()?.forEach { file ->
            if (!file.isFile || !file.name.startsWith("cineark-")) return@forEach
            val isStaleTmp = (file.name.endsWith(".apk.tmp") || file.name.endsWith(".tmp.apk")) &&
                file.lastModified() < nowMs - 10L * 60 * 1000L
            val isExpiredApk = file.name.endsWith(".apk") && file.lastModified() < cutoff
            if (isStaleTmp || isExpiredApk) {
                runCatching { file.delete() }
            }
        }
    }
}
