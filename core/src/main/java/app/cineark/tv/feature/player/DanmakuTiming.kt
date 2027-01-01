package app.cineark.tv.feature.player

import java.util.Locale

const val DANMAKU_OFFSET_MIN_MS = -300_000L
const val DANMAKU_OFFSET_MAX_MS = 300_000L
const val DANMAKU_OFFSET_FINE_STEP_MS = 500L
const val DANMAKU_OFFSET_COARSE_STEP_MS = 5_000L

const val SUBTITLE_OFFSET_MIN_MS = -60_000L
const val SUBTITLE_OFFSET_MAX_MS = 60_000L
const val SUBTITLE_OFFSET_MICRO_STEP_MS = 100L
const val SUBTITLE_OFFSET_COARSE_STEP_MS = 500L
internal const val MEDIA3_RENDERER_TIMESTAMP_OFFSET_US = 1_000_000_000_000L

fun clampDanmakuOffsetMs(offsetMs: Long): Long =
    offsetMs.coerceIn(DANMAKU_OFFSET_MIN_MS, DANMAKU_OFFSET_MAX_MS)

/** 根据弹幕时间偏移计算弹幕时间轴的有效查询时刻：+offset 表示弹幕延后，-offset 表示弹幕提前。 */
fun computeDanmakuEffectivePositionMs(videoPositionMs: Long, offsetMs: Long): Long =
    (videoPositionMs - offsetMs).coerceAtLeast(0L)

fun clampSubtitleOffsetMs(offsetMs: Long): Long =
    offsetMs.coerceIn(SUBTITLE_OFFSET_MIN_MS, SUBTITLE_OFFSET_MAX_MS)

/** 根据字幕时间偏移计算字幕时间轴有效查询时刻（ms）：+offset 表示字幕延后出现，-offset 表示字幕提前出现。 */
fun computeSubtitleEffectivePositionMs(videoPositionMs: Long, offsetMs: Long): Long =
    (videoPositionMs - clampSubtitleOffsetMs(offsetMs)).coerceAtLeast(0L)

/** 计算传给 Media3 TextRenderer / AssRenderer.render() 的偏移后微秒渲染时间戳。 */
fun computeSubtitleEffectiveRendererPositionUs(rendererPositionUs: Long, offsetMs: Long): Long {
    val clampedMs = clampSubtitleOffsetMs(offsetMs)
    if (clampedMs == 0L) return rendererPositionUs
    val offsetUs = clampedMs * 1_000L
    val minFloorUs = if (rendererPositionUs >= MEDIA3_RENDERER_TIMESTAMP_OFFSET_US) {
        MEDIA3_RENDERER_TIMESTAMP_OFFSET_US
    } else {
        0L
    }
    return (rendererPositionUs - offsetUs).coerceAtLeast(minFloorUs)
}

/** 计算非 ASS 字幕 SampleStream 媒体时间戳偏移后的微秒值：+offset 延后显示，-offset 提前显示。 */
internal fun computeShiftedSubtitleSampleTimeUs(rawTimeUs: Long, offsetMs: Long): Long {
    val clampedMs = clampSubtitleOffsetMs(offsetMs)
    if (clampedMs == 0L || rawTimeUs == Long.MIN_VALUE || rawTimeUs == Long.MIN_VALUE + 1L) return rawTimeUs
    val offsetUs = clampedMs * 1_000L
    val minUs = -SUBTITLE_OFFSET_MAX_MS * 1_000L
    return (rawTimeUs + offsetUs).coerceAtLeast(minUs)
}

/** 计算外挂非 ASS 字幕子周期或 skipData 对应的原始媒体查询时间戳（us）：+offset 向前多查，-offset 向后跳查。 */
internal fun computeSubtitleSeekPositionUs(positionUs: Long, offsetMs: Long): Long {
    val clampedMs = clampSubtitleOffsetMs(offsetMs)
    if (clampedMs == 0L || positionUs == Long.MIN_VALUE || positionUs == Long.MIN_VALUE + 1L) return positionUs
    val offsetUs = clampedMs * 1_000L
    return (positionUs - offsetUs).coerceAtLeast(0L)
}

fun formatSubtitleOffsetShort(offsetMs: Long): String {
    val clamped = clampSubtitleOffsetMs(offsetMs)
    if (clamped == 0L) return "0.0s"
    val sec = clamped / 1000.0
    return if (clamped > 0L) String.format(Locale.US, "+%.1fs", sec)
    else String.format(Locale.US, "%.1fs", sec)
}

fun formatSubtitleOffsetLabel(offsetMs: Long): String {
    val clamped = clampSubtitleOffsetMs(offsetMs)
    return when {
        clamped == 0L -> "0.0s（同步）"
        clamped > 0L -> "${formatSubtitleOffsetShort(clamped)}（延后）"
        else -> "${formatSubtitleOffsetShort(clamped)}（提前）"
    }
}
