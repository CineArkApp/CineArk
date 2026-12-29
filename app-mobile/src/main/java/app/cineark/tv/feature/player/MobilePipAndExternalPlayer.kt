package app.cineark.tv.feature.player

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.util.Rational
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import app.cineark.tv.feature.server.PlaySource
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLEncoder
import java.util.Locale

internal const val PIP_MIN_ASPECT_RATIO = 0.42
internal const val PIP_MAX_ASPECT_RATIO = 2.38
internal const val ACTION_PIP_TOGGLE_PLAY_PAUSE = "app.cineark.app.action.PIP_TOGGLE_PLAY_PAUSE"

@Immutable
internal data class MobilePlayerBridge(
    val isPipSupported: Boolean = false,
    val isInPipMode: Boolean = false,
    val enterPip: () -> Boolean = { false },
    val dismissPipIfActive: () -> Unit = {},
    val launchExternalSpec: (ExternalPlayerLaunchSpec) -> Boolean = { false },
)

internal val LocalMobilePlayerBridge = staticCompositionLocalOf { MobilePlayerBridge() }

/**
 * 将视频宽高安全夹紧至 Android PiP 允许的宽高比区间（0.418410..2.390000），
 * 防止 2.40:1 超宽银幕蓝光原盘触发 IllegalArgumentException。
 */
internal fun computeClampedPipAspectRatio(
    videoWidth: Int,
    videoHeight: Int,
): Pair<Int, Int> {
    if (videoWidth <= 0 || videoHeight <= 0) return 16 to 9
    val ratio = videoWidth.toDouble() / videoHeight.toDouble()
    return when {
        !ratio.isFinite() || ratio <= 0.0 -> 16 to 9
        ratio < PIP_MIN_ASPECT_RATIO -> 21 to 50 // 0.42
        ratio > PIP_MAX_ASPECT_RATIO -> 119 to 50 // 2.38
        else -> {
            val g = gcd(videoWidth, videoHeight).coerceAtLeast(1)
            val num = videoWidth / g
            val den = videoHeight / g
            if (num > 10_000 || den > 10_000) {
                val scaledNum = (ratio * 1000.0).toInt().coerceIn(420, 2380)
                val sg = gcd(scaledNum, 1000).coerceAtLeast(1)
                (scaledNum / sg) to (1000 / sg)
            } else {
                num to den
            }
        }
    }
}

private tailrec fun gcd(a: Int, b: Int): Int =
    if (b == 0) kotlin.math.abs(a) else gcd(b, a % b)

/** 判定用户按 Home / 手势返回桌面时是否应自动切入画中画小窗。 */
internal fun shouldAutoEnterPipOnLeave(
    isOnPlayerRoute: Boolean,
    hasActiveSession: Boolean,
    playWhenReady: Boolean,
    hasError: Boolean,
    autoEnterPipEnabled: Boolean,
): Boolean = isOnPlayerRoute && hasActiveSession && playWhenReady && !hasError && autoEnterPipEnabled

/**
 * 判定窗口失焦（onWindowFocusChanged(false)）时是否保持播放不暂停：
 * - 处于 PiP 小窗、开启后台听剧、或当前已开启「自动画中画」（手势上滑回桌面时系统会先派发失焦再进入 PiP）均不暂停；
 * - 若实际切出到非 PiP 后台，随后触发的 onStop 会按 [shouldKeepPlaybackAliveInBackground] 精确决定暂停或继续后台听剧。
 */
internal fun shouldKeepPlaybackOnWindowFocusLoss(
    isInPipMode: Boolean,
    isFinishing: Boolean,
    isOnPlayerRoute: Boolean,
    hasActiveSession: Boolean,
    backgroundAudioEnabled: Boolean,
    isPipSupported: Boolean,
    autoEnterPipEnabled: Boolean,
): Boolean {
    if (isFinishing) return false
    if (isInPipMode) return true
    if (!isOnPlayerRoute || !hasActiveSession) return false
    return backgroundAudioEnabled || (isPipSupported && autoEnterPipEnabled)
}

/**
 * 判定 Activity 进入后台（onStop）时是否保持 ExoPlayer 继续播放：
 * - 若刚刚由用户点击 PiP 小窗关闭按钮（[dismissedFromPip] == true），即使开启了后台听剧也立即暂停；
 * - 否则在 PiP 小窗中，或直接锁屏/切后台且开启「后台听剧」时继续播放。
 */
internal fun shouldKeepPlaybackAliveInBackground(
    isInPipMode: Boolean,
    isFinishing: Boolean,
    isOnPlayerRoute: Boolean,
    hasActiveSession: Boolean,
    backgroundAudioEnabled: Boolean,
    dismissedFromPip: Boolean = false,
): Boolean {
    if (isFinishing) return false
    if (isInPipMode) return true
    if (dismissedFromPip) return false
    return isOnPlayerRoute && hasActiveSession && backgroundAudioEnabled
}

internal fun isDevicePipSupported(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

@RequiresApi(Build.VERSION_CODES.O)
internal fun buildMobilePipParams(
    context: Context,
    videoWidth: Int,
    videoHeight: Int,
    isPlaying: Boolean,
    autoEnterEnabled: Boolean,
): PictureInPictureParams {
    val (num, den) = computeClampedPipAspectRatio(videoWidth, videoHeight)
    val toggleIntent = Intent(ACTION_PIP_TOGGLE_PLAY_PAUSE).setPackage(context.packageName)
    val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    val pendingToggle = PendingIntent.getBroadcast(context, 1001, toggleIntent, pendingFlags)
    val iconRes = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
    val title = if (isPlaying) "暂停" else "播放"
    val action = RemoteAction(Icon.createWithResource(context, iconRes), title, title, pendingToggle)
    val builder = PictureInPictureParams.Builder()
        .setAspectRatio(Rational(num, den))
        .setActions(listOf(action))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        builder.setAutoEnterEnabled(autoEnterEnabled)
        builder.setSeamlessResizeEnabled(true)
    }
    return builder.build()
}

/** 外部播放器（MPV / MX Player / VLC / Next Player）调用规格（纯 JVM 可测模型）。 */
internal class ExternalPlayerLaunchSpec(
    val streamUrl: String,
    val mimeType: String,
    val title: String,
    val positionMs: Long,
    val flatHeaders: Array<String>,
)

internal fun resolveExternalPlayerMimeType(
    streamUrl: String,
    container: String?,
): String {
    val ext = container?.trim()?.lowercase(Locale.US)?.removePrefix(".")
        ?.takeIf { it.isNotEmpty() }
        ?: streamUrl.substringBefore('?').substringBefore('#')
            .substringAfterLast('.', "")
            .trim()
            .lowercase(Locale.US)
    return when (ext) {
        "mkv", "weba" -> "video/x-matroska"
        "mp4", "m4v", "mov" -> "video/mp4"
        "webm" -> "video/webm"
        "avi" -> "video/x-msvideo"
        "ts", "m2ts" -> "video/mp2t"
        "m3u8" -> "application/x-mpegURL"
        "flv" -> "video/x-flv"
        else -> "video/*"
    }
}

/** 将请求头键值映射展平为 MX Player / MPV / VLC 通用的 [k1, v1, k2, v2] 字符串数组。 */
internal fun flattenExternalPlayerHeaders(headers: Map<String, String>): Array<String> {
    if (headers.isEmpty()) return emptyArray()
    val out = ArrayList<String>(headers.size * 2)
    headers.forEach { (k, v) ->
        val key = k.trim()
        if (key.isNotEmpty()) {
            out.add(key)
            out.add(v)
        }
    }
    return out.toTypedArray()
}

private fun sanitizeExternalHeaderMap(headers: Map<String, String>): Map<String, String> {
    if (headers.isEmpty()) return emptyMap()
    val out = LinkedHashMap<String, String>(headers.size)
    headers.forEach { (rawKey, rawVal) ->
        val k = rawKey.trim()
        val v = rawVal.trim()
        val validKey = k.isNotEmpty() && k.all { ch -> ch.code in 0x21..0x7E && ch != ':' }
        val validVal = v.none { ch -> ch == '\r' || ch == '\n' || ch == '\u0000' }
        if (validKey && validVal) {
            out[k] = v
        }
    }
    return out
}

internal fun mergeExternalPlayerHeaders(
    requestHeaders: Map<String, String>,
    requiredHttpHeaders: Map<String, String>,
): Map<String, String> {
    val sanitizedReq = sanitizeExternalHeaderMap(requestHeaders)
    val sanitizedRequired = sanitizeExternalHeaderMap(requiredHttpHeaders)
    if (sanitizedReq.isEmpty() && sanitizedRequired.isEmpty()) return emptyMap()
    val merged = LinkedHashMap<String, String>(sanitizedReq.size + sanitizedRequired.size)
    fun putDedup(key: String, value: String) {
        val staleKeys = merged.keys.filter { it.equals(key, ignoreCase = true) && it != key }
        staleKeys.forEach(merged::remove)
        merged[key] = value
    }
    sanitizedReq.forEach(::putDedup)
    sanitizedRequired.forEach(::putDedup)
    return merged
}

private fun appendSameOriginApiKeyForExternalPlayer(source: PlaySource, rawUrl: String): String {
    val parsedStream = rawUrl.toHttpUrlOrNull() ?: return rawUrl
    if (parsedStream.queryParameterNames.any { it.equals("api_key", ignoreCase = true) }) {
        return rawUrl
    }
    val origin = source.serverOriginUrl?.trim()?.toHttpUrlOrNull()
    val sameOrigin = origin != null &&
        origin.scheme.equals(parsedStream.scheme, ignoreCase = true) &&
        origin.host.equals(parsedStream.host, ignoreCase = true) &&
        origin.port == parsedStream.port
    if (!sameOrigin) return rawUrl
    val token = (source.requestHeaders.entries.firstOrNull { it.key.equals("X-Emby-Token", ignoreCase = true) }?.value
        ?: source.serverAuthHeaders.entries.firstOrNull { it.key.equals("X-Emby-Token", ignoreCase = true) }?.value)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: return rawUrl
    val encoded = URLEncoder.encode(token, "UTF-8")
    val hashIdx = rawUrl.indexOf('#')
    val beforeHash = if (hashIdx >= 0) rawUrl.substring(0, hashIdx) else rawUrl
    val hashSuffix = if (hashIdx >= 0) rawUrl.substring(hashIdx) else ""
    val sep = if ('?' in beforeHash) "&" else "?"
    return "$beforeHash${sep}api_key=$encoded$hashSuffix"
}

internal fun buildExternalPlayerLaunchSpec(
    source: PlaySource?,
    title: String,
    positionMs: Long = 0L,
): ExternalPlayerLaunchSpec? {
    val rawUrl = source?.streamUrl?.trim().orEmpty()
    if (rawUrl.isEmpty() || source == null) return null
    val url = appendSameOriginApiKeyForExternalPlayer(source, rawUrl)
    val mergedHeaders = mergeExternalPlayerHeaders(
        requestHeaders = source.requestHeaders,
        requiredHttpHeaders = source.requiredHttpHeaders,
    )
    return ExternalPlayerLaunchSpec(
        streamUrl = url,
        mimeType = resolveExternalPlayerMimeType(url, source.container),
        title = title.trim().ifBlank { "正在播放" },
        positionMs = positionMs.coerceAtLeast(0L),
        flatHeaders = flattenExternalPlayerHeaders(mergedHeaders),
    )
}

internal fun buildExternalPlayerIntent(
    spec: ExternalPlayerLaunchSpec,
    addNewTaskFlag: Boolean = false,
): Intent =
    Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse(spec.streamUrl), spec.mimeType)
        if (addNewTaskFlag) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        putExtra("title", spec.title)
        putExtra(Intent.EXTRA_TITLE, spec.title)
        if (spec.positionMs > 0L) {
            putExtra("position", spec.positionMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            putExtra("video_position", spec.positionMs)
        }
        if (spec.flatHeaders.isNotEmpty()) {
            putExtra("headers", spec.flatHeaders)
        }
    }

internal fun launchExternalVideoPlayer(
    context: Context,
    spec: ExternalPlayerLaunchSpec,
    starter: (Intent) -> Unit = context::startActivity,
): Boolean = runCatching {
    val needsNewTask = context !is android.app.Activity
    val chooser = Intent.createChooser(
        buildExternalPlayerIntent(spec, addNewTaskFlag = needsNewTask),
        "选择外部播放器 · ${spec.title}",
    ).apply {
        if (needsNewTask) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    starter(chooser)
}.isSuccess
