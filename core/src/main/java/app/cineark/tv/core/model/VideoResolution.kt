package app.cineark.tv.core.model

/**
 * 将视频像素宽高映射为标准分辨率徽章文案（`8K` / `4K` / `1440p` / `1080p` / `720p`）。
 * 同时考量长边与短边，避免 2.39:1 切黑边宽银幕（如 3832×1600、1920×800）、4:3（如 2880×2160、1440×1080）
 * 或竖屏片源（如 2160×3840）仅凭单一维度被误判降档。
 *
 * @param fallbackToRawHeight 当尺寸低于 720p（如 576p / 480p）时是否回退输出 `{shortEdge}p`；
 *   媒体库流解析开启以保留标清标签，播放器 OSD 关闭以便优先回退服务端版本标签。
 */
fun formatVideoResolutionBadge(
    width: Int,
    height: Int,
    fallbackToRawHeight: Boolean = false,
): String? {
    val w = width.coerceAtLeast(0)
    val h = height.coerceAtLeast(0)
    if (w == 0 && h == 0) return null
    val longEdge = maxOf(w, h)
    val verticalRef = if (w > 0 && h > 0) minOf(w, h) else h
    return when {
        longEdge >= 7200 || verticalRef >= 4000 -> "8K"
        longEdge >= 3600 || verticalRef >= 2000 -> "4K"
        verticalRef >= 1400 -> "1440p"
        longEdge >= 1800 || verticalRef >= 1000 -> "1080p"
        longEdge >= 1100 || verticalRef >= 700 -> "720p"
        fallbackToRawHeight -> "${if (verticalRef > 0) verticalRef else longEdge}p"
        else -> null
    }
}
