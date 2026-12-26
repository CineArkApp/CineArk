package app.cineark.tv.feature.player

import android.graphics.Typeface
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment

internal enum class SubtitleBottomMode { NORMAL, SEEK_BAR, OSD, EPISODE_DRAWER }

internal fun subtitleFractionalTextSize(sizeLabel: String): Float = when (sizeLabel) {
    "小" -> 0.046f
    "大" -> 0.066f
    "特大" -> 0.080f
    else -> 0.055f // 4K / 1080p 电视默认舒适字号（约 59px@1080p / 119px@4K）
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun applySubtitleViewStyle(
    view: PlayerView,
    settings: AppSettingsStore.Settings,
    bottomMode: SubtitleBottomMode,
    assActive: Boolean = false,
) {
    val sv = view.subtitleView ?: return
    // libass 接管 ASS/SSA 特效字幕时隐藏系统 SubtitleView，避免双层叠字。
    sv.visibility = if (assActive) android.view.View.GONE else android.view.View.VISIBLE
    sv.setApplyEmbeddedStyles(true)
    sv.setApplyEmbeddedFontSizes(false)
    sv.setFractionalTextSize(subtitleFractionalTextSize(settings.subtitleSize))
    val fg = when (settings.subtitleColor) {
        "黄色" -> android.graphics.Color.YELLOW
        "浅灰" -> android.graphics.Color.LTGRAY
        else -> android.graphics.Color.WHITE
    }
    sv.setStyle(
        CaptionStyleCompat(
            fg,
            android.graphics.Color.TRANSPARENT,
            android.graphics.Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
            android.graphics.Color.BLACK,
            Typeface.DEFAULT_BOLD,
        ),
    )
    val baseFraction = when (settings.subtitlePosition) {
        "底部" -> 0.04f
        "偏高" -> 0.14f
        else -> 0.08f
    }
    val minRaise = when (bottomMode) {
        SubtitleBottomMode.EPISODE_DRAWER -> 0.44f
        SubtitleBottomMode.OSD -> 0.36f
        SubtitleBottomMode.SEEK_BAR -> 0.18f
        SubtitleBottomMode.NORMAL -> 0f
    }
    sv.setBottomPaddingFraction(maxOf(baseFraction, minRaise))
}

internal enum class OsdPanel(val tabLabel: String) {
    SUBTITLE("字幕"),
    AUDIO("音轨"),
    DANMAKU("弹幕"),
    PLAYBACK("设置"),
}

internal enum class PlaybackSubPanel { SPEED, VERSION, INTRO_MARKS, DANMAKU_PICKER }

internal const val DANMAKU_OFFSET_MIN_MS = -300_000L
internal const val DANMAKU_OFFSET_MAX_MS = 300_000L
internal const val DANMAKU_OFFSET_FINE_STEP_MS = 500L
internal const val DANMAKU_OFFSET_COARSE_STEP_MS = 5_000L

internal fun clampDanmakuOffsetMs(offsetMs: Long): Long =
    offsetMs.coerceIn(DANMAKU_OFFSET_MIN_MS, DANMAKU_OFFSET_MAX_MS)

/** 根据弹幕时间偏移计算弹幕时间轴的有效查询时刻：+offset 表示弹幕延后，-offset 表示弹幕提前。 */
internal fun computeDanmakuEffectivePositionMs(videoPositionMs: Long, offsetMs: Long): Long =
    (videoPositionMs - offsetMs).coerceAtLeast(0L)

internal fun formatDanmakuOffsetShort(offsetMs: Long): String {
    if (offsetMs == 0L) return "0.0s"
    val sec = offsetMs / 1000.0
    return if (offsetMs > 0L) "+%.1fs".format(sec) else "%.1fs".format(sec)
}

internal fun formatDanmakuOffsetLabel(offsetMs: Long): String = when {
    offsetMs == 0L -> "0.0s（同步）"
    offsetMs > 0L -> "${formatDanmakuOffsetShort(offsetMs)}（延后）"
    else -> "${formatDanmakuOffsetShort(offsetMs)}（提前）"
}

internal enum class OsdPillTarget { SKIP_INTRO, EPISODES, SUBTITLE, AUDIO, DANMAKU, VERSION, SPEED, SETTINGS }

internal fun resolveSkipSegmentLabel(kind: IntroKind): String =
    if (kind == IntroKind.OP) "跳过片头" else "跳过片尾"

internal fun shouldShowSkipIntroPill(
    promptSeg: IntroSegment?,
    introSkipBehavior: String,
    skipIntro: Boolean,
    skipOutro: Boolean,
    isPaused: Boolean,
    isBuffering: Boolean,
    seekPreviewActive: Boolean,
    osdVisible: Boolean,
    hasModalOverlay: Boolean,
    showAutoNextCard: Boolean,
    dismissedKey: String?,
): Boolean {
    if (promptSeg == null || introSkipBehavior != "仅提示") return false
    if (isPaused || isBuffering || seekPreviewActive || osdVisible || hasModalOverlay || showAutoNextCard) return false
    val allowed = (promptSeg.kind == IntroKind.OP && skipIntro) || (promptSeg.kind == IntroKind.ED && skipOutro)
    if (!allowed) return false
    val segKey = "${promptSeg.kind}:${promptSeg.startMs}:${promptSeg.endMs}"
    return segKey != dismissedKey
}

internal data class PlayerOsdCapabilities(
    val showEpisodes: Boolean,
    val showSubtitle: Boolean,
    val showAudio: Boolean,
    val showDanmaku: Boolean,
    val showVersion: Boolean,
)

/**
 * 计算播放控制栏按需显隐矩阵（方案 A 弹幕规则）：
 * - 选集：多集剧集才显示
 * - 字幕：存在字幕轨才显示
 * - 音轨：多音轨（>1）才显示
 * - 弹幕：启用了在线弹幕源（弹弹play/自定义）或已加载到本地弹幕即显示（未命中时保留入口方便手动搜片）；仅「仅本地」且 0 条时自动隐藏
 * - 版本：多版本（>1）才显示
 */
internal fun resolvePlayerOsdCapabilities(
    hasEpisodes: Boolean,
    subtitleTrackCount: Int,
    audioTrackCount: Int,
    danmakuSourceSetting: String,
    danmakuLoadedCount: Int,
    mediaVersionCount: Int,
): PlayerOsdCapabilities {
    val hasOnlineDanmakuSource = AppSettingsStore.parseDanmakuSources(danmakuSourceSetting)
        .any { it == "弹弹play" || it == "自定义" }
    return PlayerOsdCapabilities(
        showEpisodes = hasEpisodes,
        showSubtitle = subtitleTrackCount > 0,
        showAudio = audioTrackCount > 1,
        showDanmaku = hasOnlineDanmakuSource || danmakuLoadedCount > 0,
        showVersion = mediaVersionCount > 1,
    )
}

internal enum class MobilePortraitFeatureLayout { SINGLE_ROW, CAPPED_ROW, GRID }

/** 竖屏功能区防拉伸自适应：1 项并入主控单行，2–3 项限宽横排，4–5 项等宽网格。 */
internal fun resolveMobilePortraitFeatureLayout(featureCount: Int): MobilePortraitFeatureLayout = when {
    featureCount <= 1 -> MobilePortraitFeatureLayout.SINGLE_ROW
    featureCount <= 3 -> MobilePortraitFeatureLayout.CAPPED_ROW
    else -> MobilePortraitFeatureLayout.GRID
}

internal fun resolveOsdInitialPillTarget(
    initialFocusTarget: OsdPillTarget?,
    hasActiveIntroPrompt: Boolean,
    hasEpisodes: Boolean,
    hasMultipleVersions: Boolean,
    hasSubtitles: Boolean = true,
    hasMultipleAudio: Boolean = true,
    showDanmaku: Boolean = true,
): OsdPillTarget {
    fun isVisible(target: OsdPillTarget): Boolean = when (target) {
        OsdPillTarget.SKIP_INTRO -> hasActiveIntroPrompt
        OsdPillTarget.EPISODES -> hasEpisodes
        OsdPillTarget.SUBTITLE -> hasSubtitles
        OsdPillTarget.AUDIO -> hasMultipleAudio
        OsdPillTarget.DANMAKU -> showDanmaku
        OsdPillTarget.VERSION -> hasMultipleVersions
        OsdPillTarget.SPEED, OsdPillTarget.SETTINGS -> true
    }
    if (initialFocusTarget != null && isVisible(initialFocusTarget)) {
        return initialFocusTarget
    }
    return listOf(
        OsdPillTarget.SKIP_INTRO,
        OsdPillTarget.EPISODES,
        OsdPillTarget.SUBTITLE,
        OsdPillTarget.AUDIO,
        OsdPillTarget.DANMAKU,
        OsdPillTarget.VERSION,
        OsdPillTarget.SPEED,
        OsdPillTarget.SETTINGS,
    ).first(::isVisible)
}

internal fun resolveSeekAutoCommitDelayMs(seekDelaySec: Int): Long =
    if (seekDelaySec <= 0) 0L else seekDelaySec * 1000L

internal val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

internal fun formatSpeedLabel(speed: Float): String = when {
    kotlin.math.abs(speed - 1f) < 0.01f -> "1x"
    kotlin.math.abs(speed - 2f) < 0.01f -> "2x"
    else -> "${speed}x"
}

internal fun fmtMs(ms: Long): String {
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

internal fun introSourceDisplayName(source: String): String = when (source.lowercase()) {
    "manual" -> "本地手动"
    "server" -> "服务器标记"
    "chapter" -> "内嵌章节"
    "ass_style" -> "ASS 歌词"
    "introdb" -> "TheIntroDB"
    "aniskip" -> "AniSkip"
    "theotherdb" -> "TheOtherDB"
    "seekr" -> "Seekr"
    else -> source
}

internal fun formatIntroStatusBrief(segments: List<IntroSegment>): String {
    if (segments.isEmpty()) return "未标记"
    val hasOp = segments.any { it.kind == IntroKind.OP }
    val hasEd = segments.any { it.kind == IntroKind.ED }
    val manual = segments.any { it.source.equals("manual", true) }
    val tag = when {
        hasOp && hasEd -> "头/尾"
        hasOp -> "片头"
        else -> "片尾"
    }
    return if (manual) "手动 $tag" else tag
}

internal fun formatIntroHudText(segments: List<IntroSegment>): String {
    if (segments.isEmpty()) return "未识别"
    return segments.take(2).joinToString(" / ") { seg ->
        val lbl = if (seg.kind == IntroKind.OP) "OP" else "ED"
        "$lbl ${fmtMs(seg.startMs)}–${fmtMs(seg.endMs)} (${introSourceDisplayName(seg.source)})"
    }
}
