package app.cineark.tv.feature.player

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

internal const val PIP_MIN_ASPECT_RATIO = 0.42
internal const val PIP_MAX_ASPECT_RATIO = 2.38
internal const val ACTION_PIP_SEEK_BACK = "app.cineark.app.action.PIP_SEEK_BACK"
internal const val ACTION_PIP_TOGGLE_PLAY_PAUSE = "app.cineark.app.action.PIP_TOGGLE_PLAY_PAUSE"
internal const val ACTION_PIP_SEEK_FORWARD = "app.cineark.app.action.PIP_SEEK_FORWARD"
internal const val ACTION_PIP_NEXT_EPISODE = "app.cineark.app.action.PIP_NEXT_EPISODE"

@Immutable
internal data class MobilePlayerBridge(
    val isPipSupported: Boolean = false,
    val isInPipMode: Boolean = false,
    val enterPip: () -> Boolean = { false },
    val dismissPipIfActive: () -> Unit = {},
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
 * - 处于 PiP 小窗、或当前已开启「自动画中画」（手势上滑回桌面时系统会先派发失焦再进入 PiP）时不提前误暂停；
 * - 若实际切出到非 PiP 后台，随后触发的 onStop 会按 [shouldKeepPlaybackAliveInBackground] 立即暂停。
 */
internal fun shouldKeepPlaybackOnWindowFocusLoss(
    isInPipMode: Boolean,
    isFinishing: Boolean,
    isOnPlayerRoute: Boolean,
    hasActiveSession: Boolean,
    isPipSupported: Boolean,
    autoEnterPipEnabled: Boolean,
): Boolean {
    if (isFinishing) return false
    if (isInPipMode) return true
    if (!isOnPlayerRoute || !hasActiveSession) return false
    return isPipSupported && autoEnterPipEnabled
}

/**
 * 判定 Activity 进入 `onStop()`（窗口完全不可见，包含切后台、锁屏或关闭小窗 (X)）时是否保持 ExoPlayer 继续播放：
 * - 正常可见的 PiP 小窗停留在 `STARTED`/`onPause()` 状态，不会触发 `onStop()`；
 * - 既然已移除后台听剧，只要进入 `onStop()`（包括在 PiP 小窗播放期间锁屏灭屏），均应立即暂停并落盘进度。
 */
internal fun shouldKeepPlaybackAliveInBackground(
    @Suppress("UNUSED_PARAMETER") isInPipMode: Boolean,
    @Suppress("UNUSED_PARAMETER") isFinishing: Boolean,
    @Suppress("UNUSED_PARAMETER") dismissedFromPip: Boolean = false,
): Boolean = false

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
    hasNextEpisode: Boolean = false,
): PictureInPictureParams {
    val (num, den) = computeClampedPipAspectRatio(videoWidth, videoHeight)
    val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    val rewindIntent = Intent(ACTION_PIP_SEEK_BACK).setPackage(context.packageName)
    val pendingRewind = PendingIntent.getBroadcast(context, 1000, rewindIntent, pendingFlags)
    val rewindAction = RemoteAction(
        Icon.createWithResource(context, android.R.drawable.ic_media_rew),
        "快退 10 秒",
        "快退 10 秒",
        pendingRewind,
    )

    val toggleIntent = Intent(ACTION_PIP_TOGGLE_PLAY_PAUSE).setPackage(context.packageName)
    val pendingToggle = PendingIntent.getBroadcast(context, 1001, toggleIntent, pendingFlags)
    val iconRes = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
    val title = if (isPlaying) "暂停" else "播放"
    val toggleAction = RemoteAction(Icon.createWithResource(context, iconRes), title, title, pendingToggle)

    val trailingAction = if (hasNextEpisode) {
        val nextIntent = Intent(ACTION_PIP_NEXT_EPISODE).setPackage(context.packageName)
        val pendingNext = PendingIntent.getBroadcast(context, 1003, nextIntent, pendingFlags)
        RemoteAction(
            Icon.createWithResource(context, android.R.drawable.ic_media_next),
            "下一集",
            "下一集",
            pendingNext,
        )
    } else {
        val forwardIntent = Intent(ACTION_PIP_SEEK_FORWARD).setPackage(context.packageName)
        val pendingForward = PendingIntent.getBroadcast(context, 1002, forwardIntent, pendingFlags)
        RemoteAction(
            Icon.createWithResource(context, android.R.drawable.ic_media_ff),
            "快进 10 秒",
            "快进 10 秒",
            pendingForward,
        )
    }

    val builder = PictureInPictureParams.Builder()
        .setAspectRatio(Rational(num, den))
        .setActions(listOf(rewindAction, toggleAction, trailingAction))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        builder.setAutoEnterEnabled(autoEnterEnabled)
        builder.setSeamlessResizeEnabled(true)
    }
    return builder.build()
}
