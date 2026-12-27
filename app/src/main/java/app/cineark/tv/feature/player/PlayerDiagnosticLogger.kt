package app.cineark.tv.feature.player

import android.content.Context
import android.os.Build
import android.util.Log
import app.cineark.tv.BuildConfig
import app.cineark.tv.feature.player.audio.AudioRouteDeviceInfo
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 播放器与音频输出诊断日志器：
 * - 同步输出到 Logcat（`CineArkPlayer` / `CineArkAudio`，配合原生 `CineArkSpdif`）；
 * - 异步写入滚动本地文件 `Android/data/<pkg>/files/logs/player.log`（512KB 滚动一份 `.1`），
 *   方便电视盒子无 ADB 环境下导出排查；
 * - 严禁记录播放 URL、query 参数、Token、Cookie 等敏感信息。
 */
internal object PlayerDiagnosticLogger {
    const val TAG_PLAYER = "CineArkPlayer"
    const val TAG_AUDIO = "CineArkAudio"
    const val MAX_LOG_FILE_BYTES = 512L * 1024L

    private const val LOG_DIR_NAME = "logs"
    private const val LOG_FILE_NAME = "player.log"
    private const val BACKUP_LOG_FILE_NAME = "player.log.1"
    private const val MAX_STACK_CHARS = 2_400
    private const val MAX_CAUSES = 5
    private const val FRAMES_PER_CAUSE = 4

    // 整个字段丢弃，避免只遮住首个参数、Cookie 或带空格的授权值。
    private val sensitiveText = Regex(
        """[\r\n]|//|https?:|\?\S|%3[fa]|%2f|""" +
            """api[-_ ]?key|token|authorization|cookie|bearer\s|basic\s|password|passwd|secret|""" +
            """\b(?:url|uri|signature|credential|sessionid)["']?\s*[:=]""",
        RegexOption.IGNORE_CASE,
    )

    private fun safeField(text: String): String =
        if (sensitiveText.containsMatchIn(text)) "[redacted]" else text

    private val initialized = AtomicBoolean(false)
    private val fileLock = Any()

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var backupLogFile: File? = null

    private val writerExecutor = ThreadPoolExecutor(
        /* corePoolSize = */ 1,
        /* maximumPoolSize = */ 1,
        /* keepAliveTime = */ 0L,
        TimeUnit.MILLISECONDS,
        LinkedBlockingQueue(512),
        { runnable ->
            Thread(runnable, "CineArk:PlayerLogWriter").apply { isDaemon = true }
        },
        ThreadPoolExecutor.DiscardOldestPolicy(),
    )

    fun init(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        val dir = File(appCtx.getExternalFilesDir(null) ?: appCtx.filesDir, LOG_DIR_NAME)
        val mainFile = File(dir, LOG_FILE_NAME)
        val rotatedFile = File(dir, BACKUP_LOG_FILE_NAME)
        logFile = mainFile
        backupLogFile = rotatedFile

        val abis = runCatching { Build.SUPPORTED_ABIS?.joinToString(",") }.getOrNull().orEmpty()
        val header = buildString {
            append("session_start ")
            append("version=").append(BuildConfig.VERSION_NAME)
            append('(').append(BuildConfig.VERSION_CODE).append(')')
            append(" flavor=").append(BuildConfig.FLAVOR_TAG)
            append(" sdk=").append(Build.VERSION.SDK_INT)
            append(" release=").append(Build.VERSION.RELEASE.orEmpty())
            append(" device=").append(Build.MANUFACTURER.orEmpty()).append(' ').append(Build.MODEL.orEmpty())
            append(" abis=").append(abis)
            append(" logPath=").append(mainFile.absolutePath)
        }
        i(TAG_PLAYER, header)
    }

    fun logFilePath(context: Context): String {
        logFile?.let { return it.absolutePath }
        val appCtx = context.applicationContext
        return File(File(appCtx.getExternalFilesDir(null) ?: appCtx.filesDir, LOG_DIR_NAME), LOG_FILE_NAME).absolutePath
    }

    fun i(tag: String, message: String) = log(Log.INFO, 'I', tag, message, null)

    fun w(tag: String, message: String, throwable: Throwable? = null) =
        log(Log.WARN, 'W', tag, message, throwable)

    fun e(tag: String, message: String, throwable: Throwable? = null) =
        log(Log.ERROR, 'E', tag, message, throwable)

    private fun log(priority: Int, level: Char, tag: String, message: String, throwable: Throwable?) {
        val entry = Entry(tag, message, throwable)
        runCatching { Log.println(priority, entry.tag, entry.body) }
        val target = logFile ?: return
        val backup = backupLogFile ?: return
        val line = entry.formatLogLine(System.currentTimeMillis(), level, Thread.currentThread().name)
        runCatching {
            writerExecutor.execute {
                synchronized(fileLock) {
                    runCatching {
                        appendWithRotation(target, backup, line, MAX_LOG_FILE_BYTES)
                    }
                }
            }
        }
    }

    internal fun formatAudioEncodingName(encoding: Int): String = when (encoding) {
        2 -> "PCM16"
        4 -> "PCM_FLOAT"
        5 -> "AC3"
        6 -> "EAC3"
        7 -> "DTS"
        8 -> "DTS_HD"
        13 -> "IEC61937"
        14 -> "TRUEHD"
        18 -> "EAC3_JOC"
        20 -> "OPUS"
        21 -> "PCM24"
        22 -> "PCM32"
        30 -> "DTS_UHD_P2"
        else -> "ENC($encoding)"
    }

    internal fun formatAudioDeviceTypeName(type: Int): String = when (type) {
        2 -> "SPEAKER"
        3 -> "WIRED_HEADSET"
        4 -> "WIRED_HEADPHONES"
        6 -> "SPDIF"
        7 -> "BT_SCO"
        8 -> "BT_A2DP"
        9 -> "HDMI"
        10 -> "HDMI_ARC"
        22 -> "USB_HEADSET"
        26 -> "BLE_HEADSET"
        27 -> "BLE_SPEAKER"
        29 -> "HDMI_EARC"
        else -> "TYPE($type)"
    }

    internal fun formatAudioDeviceInventory(
        activeDevices: List<AudioRouteDeviceInfo>,
        allDevices: List<AudioRouteDeviceInfo>,
    ): String {
        fun formatOne(d: AudioRouteDeviceInfo): String {
            val typeName = formatAudioDeviceTypeName(d.type)
            val name = d.productName.trim().takeIf { it.isNotEmpty() }?.let { "($it)" }.orEmpty()
            val encs = if (d.encodings.isEmpty()) "[]" else {
                d.encodings.sorted().joinToString(",", "[", "]") { formatAudioEncodingName(it) }
            }
            val chs = if (d.channelCounts.isEmpty()) "[]" else d.channelCounts.sorted().joinToString(",", "[", "]")
            val rates = if (d.sampleRates.isEmpty()) "[]" else {
                d.sampleRates.sorted().joinToString(",", "[", "]") { "${it / 1000}k" }
            }
            return "$typeName$name{enc=$encs,ch=$chs,sr=$rates}"
        }
        val activeText = if (activeDevices.isEmpty()) "none" else activeDevices.joinToString("; ") { formatOne(it) }
        val allText = if (allDevices.isEmpty()) "none" else allDevices.joinToString("; ") { formatOne(it) }
        return "active=[$activeText] all=[$allText]"
    }

    /** Logcat 与文件共用同一份脱敏结果，不保留或转发原始异常。 */
    internal class Entry(tag: String, message: String, throwable: Throwable? = null) {
        val tag = safeField(tag)
        val body = buildString {
            append(safeField(message))
            if (throwable != null) append(runCatching { safeStack(throwable) }.getOrDefault("\n[stack unavailable]"))
        }

        fun formatLogLine(timestampMs: Long, level: Char, threadName: String): String {
            val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(timestampMs))
            return "$ts $level/$tag [${safeField(threadName)}]: $body\n"
        }
    }

    // 异常消息和 suppressed 可能包含任意请求内容。仅记录类型与定位帧，限制循环异常链。
    private fun safeStack(error: Throwable): String = buildString {
        var cause: Throwable? = error
        repeat(MAX_CAUSES) { depth ->
            val current = cause ?: return@buildString
            append(if (depth == 0) "\n" else "\nCaused by: ")
            append(safeField(current.javaClass.name))
            for (frame in current.stackTrace.take(FRAMES_PER_CAUSE)) {
                append("\n\tat ").append(safeField(frame.toString()))
                if (length >= MAX_STACK_CHARS) {
                    setLength(MAX_STACK_CHARS)
                    append("\n... [truncated]")
                    return@buildString
                }
            }
            cause = current.cause
        }
        if (cause != null) append("\n... [truncated]")
    }

    internal fun appendWithRotation(
        logFile: File,
        backupFile: File,
        text: String,
        maxBytes: Long = MAX_LOG_FILE_BYTES,
    ) {
        logFile.parentFile?.mkdirs()
        if (maxBytes > 0L && logFile.exists() && logFile.length() >= maxBytes) {
            if (backupFile.exists()) {
                backupFile.delete()
            }
            if (!logFile.renameTo(backupFile)) {
                logFile.copyTo(backupFile, overwrite = true)
                logFile.writeText("", Charsets.UTF_8)
            }
        }
        logFile.appendText(text, Charsets.UTF_8)
    }
}
