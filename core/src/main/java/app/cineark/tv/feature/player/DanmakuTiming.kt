package app.cineark.tv.feature.player

const val DANMAKU_OFFSET_MIN_MS = -300_000L
const val DANMAKU_OFFSET_MAX_MS = 300_000L
const val DANMAKU_OFFSET_FINE_STEP_MS = 500L
const val DANMAKU_OFFSET_COARSE_STEP_MS = 5_000L

fun clampDanmakuOffsetMs(offsetMs: Long): Long =
    offsetMs.coerceIn(DANMAKU_OFFSET_MIN_MS, DANMAKU_OFFSET_MAX_MS)

/** 根据弹幕时间偏移计算弹幕时间轴的有效查询时刻：+offset 表示弹幕延后，-offset 表示弹幕提前。 */
fun computeDanmakuEffectivePositionMs(videoPositionMs: Long, offsetMs: Long): Long =
    (videoPositionMs - offsetMs).coerceAtLeast(0L)
