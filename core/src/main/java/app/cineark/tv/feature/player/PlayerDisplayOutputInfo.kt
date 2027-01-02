package app.cineark.tv.feature.player

import android.content.Context
import android.os.Build
import android.view.Display
import android.view.Surface
import androidx.compose.runtime.Immutable
import androidx.core.view.DisplayCompat
import java.util.Locale
import kotlin.math.abs

/** 屏幕当前物理输出与 HDR 能力快照（TV 端与移动端共用）。 */
@Immutable
data class PlayerDisplayOutputInfo(
    val physicalWidth: Int = 0,
    val physicalHeight: Int = 0,
    val refreshRateHz: Float = 0f,
    val supportedHdrLabels: List<String> = emptyList(),
)

/** 格式化刷新率展示（如 60 Hz / 23.98 Hz / 59.94 Hz / 120 Hz）。 */
fun formatRefreshRateLabel(hz: Float): String {
    if (!hz.isFinite() || hz <= 0f) return ""
    val rounded = kotlin.math.round(hz)
    return if (abs(hz - rounded) < 0.02f) {
        "${rounded.toInt()} Hz"
    } else {
        String.format(Locale.ROOT, "%.2f Hz", hz)
    }
}

/** 将 Android Display.HdrCapabilities HDR 类型码映射为稳定排序的可读标签（DV / HDR10+ / HDR10 / HLG）。 */
internal fun mapSupportedHdrTypeLabels(rawHdrTypes: IntArray?): List<String> {
    if (rawHdrTypes == null || rawHdrTypes.isEmpty()) return emptyList()
    val present = rawHdrTypes.toSet()
    return buildList {
        if (Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in present) add("DV")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS in present
        ) {
            add("HDR10+")
        }
        if (Display.HdrCapabilities.HDR_TYPE_HDR10 in present) add("HDR10")
        if (Display.HdrCapabilities.HDR_TYPE_HLG in present) add("HLG")
    }
}

/**
 * 决策 HUD「显示」行使用的真实物理分辨率：
 * - 若设备在 `supportedModes` 中暴露多组不同分辨率（如 Android 12+ HDMI 盒子），`Display.mode` 反映当前真实信号，直接采用 `mode`；
 * - 若所有 `supportedModes` 锁定单一分辨率（常见于 Android TV 9–11 UI 平面固定 1080p 的 4K 电视），
 *   且 `DisplayCompat` 通过 `vendor.display-size` / `sys.display-size` 读到真实硬件物理分辨率，则采用硬件实报值；
 * - 同时保留 90°/270° 旋转下的宽高交换（适配移动端横屏）。
 */
internal fun resolveEffectiveDisplayPhysicalSize(
    modeWidth: Int,
    modeHeight: Int,
    hasMultipleDistinctModeResolutions: Boolean,
    compatWidth: Int,
    compatHeight: Int,
    rotation: Int,
): Pair<Int, Int> {
    val useCompatSize = !hasMultipleDistinctModeResolutions &&
        compatWidth > 0 &&
        compatHeight > 0 &&
        (
            modeWidth <= 0 ||
                modeHeight <= 0 ||
                (compatWidth >= modeWidth && compatHeight >= modeHeight)
            )
    val rawWidth = if (useCompatSize) compatWidth else modeWidth.coerceAtLeast(0)
    val rawHeight = if (useCompatSize) compatHeight else modeHeight.coerceAtLeast(0)
    val isRotated90 = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
    return if (isRotated90 && rawWidth > 0 && rawHeight > 0) {
        rawHeight to rawWidth
    } else {
        rawWidth to rawHeight
    }
}

/** 从 Android Display 读取当前物理分辨率、刷新率与支持的 HDR 类型（TV 端自动结合 DisplayCompat 实报硬件 4K 面板分辨率）。 */
fun readDisplayOutputInfo(display: Display?, context: Context? = null): PlayerDisplayOutputInfo {
    if (display == null) return PlayerDisplayOutputInfo()
    val mode = runCatching { display.mode }.getOrNull()
    val modeWidth = mode?.physicalWidth?.takeIf { it > 0 } ?: 0
    val modeHeight = mode?.physicalHeight?.takeIf { it > 0 } ?: 0
    val hasMultipleDistinctModeResolutions = runCatching {
        display.supportedModes
            .mapNotNull { m ->
                val w = m.physicalWidth
                val h = m.physicalHeight
                if (w > 0 && h > 0) w to h else null
            }
            .distinct()
            .size > 1
    }.getOrDefault(false)
    val compatMode = if (context != null && !hasMultipleDistinctModeResolutions) {
        runCatching { DisplayCompat.getMode(context, display) }.getOrNull()
    } else null
    val rotation = runCatching { display.rotation }.getOrDefault(Surface.ROTATION_0)
    val (width, height) = resolveEffectiveDisplayPhysicalSize(
        modeWidth = modeWidth,
        modeHeight = modeHeight,
        hasMultipleDistinctModeResolutions = hasMultipleDistinctModeResolutions,
        compatWidth = compatMode?.physicalWidth ?: 0,
        compatHeight = compatMode?.physicalHeight ?: 0,
        rotation = rotation,
    )
    val hz = runCatching { display.refreshRate }.getOrNull()
        ?.takeIf { it.isFinite() && it > 0f }
        ?: mode?.refreshRate?.takeIf { it.isFinite() && it > 0f }
        ?: 0f
    val rawHdrTypes: IntArray? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && mode != null) {
            mode.supportedHdrTypes.takeIf { it.isNotEmpty() }
                ?: @Suppress("DEPRECATION") display.hdrCapabilities?.supportedHdrTypes
        } else {
            @Suppress("DEPRECATION") display.hdrCapabilities?.supportedHdrTypes
        }
    }.getOrNull()
    return PlayerDisplayOutputInfo(
        physicalWidth = width,
        physicalHeight = height,
        refreshRateHz = hz,
        supportedHdrLabels = mapSupportedHdrTypeLabels(rawHdrTypes),
    )
}
