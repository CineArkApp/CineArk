package app.cineark.tv.feature.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.ui.PlayerView
import kotlin.math.abs

private const val TAG_REFRESH_RATE = "CineArkRefreshRate"

/** 13 档标准影视/广播帧率吸附表（与影视母版及电视 HDMI 模式精确对齐）。 */
internal val STANDARD_VIDEO_FRAME_RATES: FloatArray = floatArrayOf(
    23.976025f,
    24f,
    25f,
    29.97003f,
    30f,
    47.95205f,
    48f,
    50f,
    59.94006f,
    60f,
    100f,
    119.88012f,
    120f,
)

private const val FRAME_RATE_SNAP_TOLERANCE = 0.012f
private const val MIN_VALID_FRAME_RATE = 10f
private const val MAX_VALID_FRAME_RATE = 240f
private const val DISPLAY_RATE_CHANGE_EPSILON = 0.05f
private const val STARTUP_DISPLAY_SYNC_WINDOW_MS = 12_000L

/** 显示模式候选摘要（纯数据模型，便于 JVM 单元测试）。 */
internal data class DisplayModeCandidate(
    val modeId: Int,
    val width: Int,
    val height: Int,
    val refreshRate: Float,
)

/**
 * 帧率标准化：过滤非法值并将容差（±0.012 fps）内的容器估算帧率吸附至标准影视帧率，
 * 避免 23.975 / 23.977 等浮点漂移触发电视二次切换或失配。
 */
internal fun normalizeVideoFrameRate(rawFps: Float?): Float? {
    if (rawFps == null || !rawFps.isFinite() || rawFps < MIN_VALID_FRAME_RATE || rawFps > MAX_VALID_FRAME_RATE) {
        return null
    }
    var closest = rawFps
    var minDiff = Float.MAX_VALUE
    for (std in STANDARD_VIDEO_FRAME_RATES) {
        val diff = abs(rawFps - std)
        if (diff <= FRAME_RATE_SNAP_TOLERANCE && diff < minDiff) {
            minDiff = diff
            closest = std
        }
    }
    return closest
}

/**
 * API 24–30 兜底显示模式选择：仅在当前物理分辨率下挑选最匹配目标帧率的模式。
 * 优先级：精确 1× 匹配 > 整数倍匹配（2×~5×）> 近似 1×（如 23.976→24）> 近似整数倍（如 23.976→120）。
 * 若当前刷新率已处于最优档位（差值 ≤ 0.05 Hz）则返回 null，避免无意义的 HDMI 重握手。
 */
internal fun selectBestLegacyDisplayModeId(
    targetFps: Float,
    currentWidth: Int,
    currentHeight: Int,
    currentRefreshRate: Float,
    modes: List<DisplayModeCandidate>,
): Int? {
    val normalized = normalizeVideoFrameRate(targetFps) ?: return null
    val sameRes = modes.filter {
        it.width == currentWidth && it.height == currentHeight && it.refreshRate.isFinite() && it.refreshRate > 0f
    }
    if (sameRes.isEmpty()) return null

    fun pickBest(
        multipliers: IntRange,
        maxTolerance: Float,
    ): DisplayModeCandidate? {
        var best: DisplayModeCandidate? = null
        var bestMult = Int.MAX_VALUE
        var bestErr = Float.MAX_VALUE
        for (mode in sameRes) {
            for (mult in multipliers) {
                val expected = normalized * mult
                val err = abs(mode.refreshRate - expected)
                if (err <= maxTolerance) {
                    val better = (best == null) ||
                        (mult < bestMult) ||
                        (mult == bestMult && err < bestErr)
                    if (better) {
                        best = mode
                        bestMult = mult
                        bestErr = err
                    }
                }
            }
        }
        return best
    }

    val chosen = pickBest(1..1, 0.05f)
        ?: pickBest(2..5, 0.08f)
        ?: pickBest(1..1, 0.15f)
        ?: pickBest(2..5, 0.25f)
        ?: return null

    if (currentRefreshRate > 0f && abs(chosen.refreshRate - currentRefreshRate) <= DISPLAY_RATE_CHANGE_EPSILON) {
        return null
    }
    return chosen.modeId
}

/** 判断屏幕刷新率是否发生了实质变化（过滤极微小抖动）。 */
internal fun shouldTreatDisplayRateChangeAsSwitch(previousHz: Float, currentHz: Float): Boolean =
    previousHz > 0f && currentHz > 0f && abs(currentHz - previousHz) > DISPLAY_RATE_CHANGE_EPSILON

/** 判断本次刷新率变化是否应触发黑屏延迟起播（仅限电视/外接 HDMI 且处于起播/切集窗口）。 */
internal fun shouldTriggerDisplaySyncDelay(
    enabledOnDevice: Boolean,
    delayMs: Int,
    alreadyTriggeredForItem: Boolean,
    withinStartupWindow: Boolean,
    autoPlayActive: Boolean,
): Boolean = enabledOnDevice &&
    delayMs > 0 &&
    !alreadyTriggeredForItem &&
    withinStartupWindow &&
    autoPlayActive

/**
 * 观影会话级显示刷新率与黑屏延迟起播控制器：
 * - 生命周期绑定整个 [PlayerScreen]，跨剧集连播同帧率时不重复恢复 60Hz，避免双倍 HDMI 黑屏；
 * - API 31+ 使用 Surface.setFrameRate(FIXED_SOURCE, CHANGE_FRAME_RATE_ALWAYS)，API 24–30 回退 preferredDisplayModeId；
 * - 即使「自动匹配视频帧率」关闭，依然在电视/盒子上监听 DisplayListener，为系统固件 AFR（如极光 5X）提供黑屏延迟起播防吞片头。
 */
internal class DisplayRefreshRateController(
    context: Context,
    private val isTvDevice: Boolean,
) : PlayerDisplaySync {
    private val appContext = context.applicationContext
    private val activity: Activity? = context.findActivity()
    private val displayManager = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    private val handler = Handler(Looper.getMainLooper())

    override var currentDisplayRefreshRateHz by mutableFloatStateOf(0f)
        private set
    override var currentDisplayOutputInfo by mutableStateOf(PlayerDisplayOutputInfo())
        private set
    override var syncNoticeText by mutableStateOf<String?>(null)
        private set

    private var boundController: PlayerController? = null
    private var attachedSurfaceView: SurfaceView? = null
    private var activeAppliedFps: Float? = null
    private var appliedViaLegacyModeId: Int? = null
    private var pendingSurfaceFps: Float? = null
    private var autoMatchEnabled: Boolean = false
    private var switchDelayMs: Int = 0
    private var activeItemId: String? = null
    private var delayTriggeredForCurrentItem: Boolean = false
    private var startupWindowUntilMs: Long = 0L
    private var lastObservedDisplayHz: Float = 0f
    private var released = false

    private val syncReleaseRunnable = Runnable {
        finishSyncHold(userInitiated = false)
    }

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            val fps = pendingSurfaceFps ?: activeAppliedFps
            if (autoMatchEnabled && fps != null) {
                applyFrameRateNow(fps, allowReapplySame = true)
            }
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

        override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (released) return
            val display = resolveCurrentDisplay() ?: return
            if (display.displayId != displayId) return
            val newHz = display.refreshRate
            val prevHz = lastObservedDisplayHz
            currentDisplayOutputInfo = readDisplayOutputInfo(display, appContext)
            if (newHz.isFinite() && newHz > 0f) {
                lastObservedDisplayHz = newHz
                currentDisplayRefreshRateHz = newHz
            }
            if (!shouldTreatDisplayRateChangeAsSwitch(prevHz, newHz)) return
            val now = SystemClock.elapsedRealtime()
            val ctrl = boundController
            val withinWindow = now <= startupWindowUntilMs
            val autoPlayActive = ctrl != null &&
                !ctrl.playbackEnded &&
                ctrl.playerError == null &&
                (ctrl.playWhenReady || ctrl.isWaitingForDisplaySync)
            if (shouldTriggerDisplaySyncDelay(
                    enabledOnDevice = isRefreshRateFeatureEligible(display),
                    delayMs = switchDelayMs,
                    alreadyTriggeredForItem = delayTriggeredForCurrentItem,
                    withinStartupWindow = withinWindow,
                    autoPlayActive = autoPlayActive,
                )
            ) {
                triggerDisplaySyncHold(newHz)
            }
        }
    }

    init {
        val initialDisplay = resolveCurrentDisplay()
        val initialInfo = readDisplayOutputInfo(initialDisplay, appContext)
        val initialHz = initialInfo.refreshRateHz
        lastObservedDisplayHz = initialHz
        currentDisplayRefreshRateHz = initialHz
        currentDisplayOutputInfo = initialInfo
        runCatching {
            displayManager?.registerDisplayListener(displayListener, handler)
        }
    }

    fun updateSettings(autoMatch: Boolean, delayMs: Int) {
        val prevAutoMatch = autoMatchEnabled
        autoMatchEnabled = autoMatch
        switchDelayMs = delayMs.coerceIn(0, 5_000)
        if (prevAutoMatch && !autoMatch) {
            restoreDisplayDefaultRate()
        }
    }

    fun bindController(controller: PlayerController?) {
        if (boundController === controller) return
        if (boundController?.isWaitingForDisplaySync == true) {
            boundController?.endDisplaySyncHold(userInitiated = false)
        }
        boundController = controller
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun attachPlayerView(playerView: PlayerView) {
        val sv = playerView.videoSurfaceView as? SurfaceView
        if (attachedSurfaceView === sv) return
        attachedSurfaceView?.holder?.removeCallback(surfaceCallback)
        attachedSurfaceView = sv
        sv?.holder?.addCallback(surfaceCallback)
        val pending = pendingSurfaceFps ?: activeAppliedFps
        if (autoMatchEnabled && pending != null && sv?.holder?.surface?.isValid == true) {
            applyFrameRateNow(pending, allowReapplySame = true)
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun detachPlayerView(playerView: PlayerView) {
        val sv = playerView.videoSurfaceView as? SurfaceView ?: return
        if (attachedSurfaceView !== sv) return
        sv.holder.removeCallback(surfaceCallback)
        attachedSurfaceView = null
    }

    /** 切入新影片/新剧集或切换同条目不同版本时调用：开启起播同步窗口并按服务端元数据预切帧率。 */
    fun onSessionItemChanged(itemId: String, metadataFps: Float?, versionId: String? = null) {
        if (released) return
        val sessionKey = if (versionId.isNullOrBlank()) itemId else "$itemId:$versionId"
        val isNewItem = activeItemId != sessionKey
        activeItemId = sessionKey
        if (isNewItem) {
            delayTriggeredForCurrentItem = false
            startupWindowUntilMs = SystemClock.elapsedRealtime() + STARTUP_DISPLAY_SYNC_WINDOW_MS
        }
        if (autoMatchEnabled && metadataFps != null) {
            requestFrameRate(metadataFps)
        }
    }

    /** 解码器输出真实视频帧率时调用（必要时纠偏服务端元数据误差）。 */
    fun onDecoderFrameRateDetected(rawFps: Float) {
        if (released || !autoMatchEnabled) return
        requestFrameRate(rawFps)
    }

    /** 用户在延迟等待期间主动按播放/确定键，立即结束黑屏等待并起播。 */
    override fun cancelSyncHoldAndPlay() {
        finishSyncHold(userInitiated = true)
    }

    fun release() {
        if (released) return
        released = true
        handler.removeCallbacks(syncReleaseRunnable)
        boundController?.endDisplaySyncHold(userInitiated = false)
        boundController = null
        syncNoticeText = null
        runCatching { displayManager?.unregisterDisplayListener(displayListener) }
        restoreDisplayDefaultRate()
        attachedSurfaceView?.holder?.removeCallback(surfaceCallback)
        attachedSurfaceView = null
    }

    private fun requestFrameRate(rawFps: Float) {
        val display = resolveCurrentDisplay()
        if (!isRefreshRateFeatureEligible(display)) return
        val normalized = normalizeVideoFrameRate(rawFps) ?: return
        val prevApplied = activeAppliedFps
        if (prevApplied != null && abs(prevApplied - normalized) <= 0.015f) {
            return
        }
        applyFrameRateNow(normalized, allowReapplySame = false)
    }

    private fun applyFrameRateNow(normalizedFps: Float, allowReapplySame: Boolean) {
        val display = resolveCurrentDisplay() ?: return
        if (!isRefreshRateFeatureEligible(display)) return
        if (!allowReapplySame && activeAppliedFps != null && abs(activeAppliedFps!! - normalizedFps) <= 0.015f) {
            return
        }
        startupWindowUntilMs = maxOf(
            startupWindowUntilMs,
            SystemClock.elapsedRealtime() + STARTUP_DISPLAY_SYNC_WINDOW_MS,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val surface = attachedSurfaceView?.holder?.surface
            if (surface == null || !surface.isValid) {
                pendingSurfaceFps = normalizedFps
                return
            }
            pendingSurfaceFps = null
            runCatching {
                surface.setFrameRate(
                    normalizedFps,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    Surface.CHANGE_FRAME_RATE_ALWAYS,
                )
                activeAppliedFps = normalizedFps
                Log.i(TAG_REFRESH_RATE, "API31+ setFrameRate($normalizedFps) applied")
            }.onFailure {
                PlayerDiagnosticLogger.w(TAG_REFRESH_RATE, "API31+ setFrameRate failed for $normalizedFps", it)
            }
        } else {
            val window = activity?.window ?: return
            val curMode = display.mode ?: return
            val candidates = display.supportedModes.map { m ->
                DisplayModeCandidate(
                    modeId = m.modeId,
                    width = m.physicalWidth,
                    height = m.physicalHeight,
                    refreshRate = m.refreshRate,
                )
            }
            val targetModeId = selectBestLegacyDisplayModeId(
                targetFps = normalizedFps,
                currentWidth = curMode.physicalWidth,
                currentHeight = curMode.physicalHeight,
                currentRefreshRate = display.refreshRate,
                modes = candidates,
            )
            activeAppliedFps = normalizedFps
            if (targetModeId != null) {
                runCatching {
                    val attrs = window.attributes
                    if (attrs.preferredDisplayModeId != targetModeId) {
                        attrs.preferredDisplayModeId = targetModeId
                        window.attributes = attrs
                    }
                    appliedViaLegacyModeId = targetModeId
                    Log.i(TAG_REFRESH_RATE, "Legacy preferredDisplayModeId=$targetModeId for $normalizedFps fps")
                }.onFailure {
                    PlayerDiagnosticLogger.w(TAG_REFRESH_RATE, "Legacy mode switch failed", it)
                }
            }
        }
    }

    private fun restoreDisplayDefaultRate() {
        val hadApplied = activeAppliedFps != null || appliedViaLegacyModeId != null
        activeAppliedFps = null
        pendingSurfaceFps = null
        if (!hadApplied) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val surface = attachedSurfaceView?.holder?.surface
            if (surface != null && surface.isValid) {
                runCatching {
                    surface.setFrameRate(
                        0f,
                        Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                        Surface.CHANGE_FRAME_RATE_ALWAYS,
                    )
                    Log.i(TAG_REFRESH_RATE, "API31+ setFrameRate reset to default")
                }
            }
        } else if (appliedViaLegacyModeId != null) {
            appliedViaLegacyModeId = null
            val window = activity?.window
            if (window != null) {
                runCatching {
                    val attrs = window.attributes
                    if (attrs.preferredDisplayModeId != 0) {
                        attrs.preferredDisplayModeId = 0
                        window.attributes = attrs
                    }
                    Log.i(TAG_REFRESH_RATE, "Legacy preferredDisplayModeId reset to 0")
                }
            }
        }
    }

    private fun triggerDisplaySyncHold(newHz: Float) {
        val ctrl = boundController ?: return
        val delayMs = switchDelayMs.toLong()
        if (delayMs <= 0L) return
        delayTriggeredForCurrentItem = true
        if (!ctrl.beginDisplaySyncHold()) return
        val hzLabel = formatRefreshRateLabel(newHz)
        syncNoticeText = if (hzLabel.isNotEmpty()) {
            "已切换至 $hzLabel，同步画面中…"
        } else {
            "切换刷新率，同步画面中…"
        }
        handler.removeCallbacks(syncReleaseRunnable)
        handler.postDelayed(syncReleaseRunnable, delayMs)
        Log.i(TAG_REFRESH_RATE, "Display changed to $newHz Hz; holding playback for ${delayMs}ms")
    }

    private fun finishSyncHold(userInitiated: Boolean) {
        handler.removeCallbacks(syncReleaseRunnable)
        syncNoticeText = null
        boundController?.endDisplaySyncHold(userInitiated = userInitiated)
    }

    private fun isRefreshRateFeatureEligible(@Suppress("UNUSED_PARAMETER") display: Display?): Boolean =
        isTvDevice

    private fun resolveCurrentDisplay(): Display? {
        val fromView = attachedSurfaceView?.display
        if (fromView != null) return fromView
        val fromAct = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { activity?.display }.getOrNull()
        } else {
            @Suppress("DEPRECATION")
            runCatching { activity?.windowManager?.defaultDisplay }.getOrNull()
        }
        return fromAct ?: displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
