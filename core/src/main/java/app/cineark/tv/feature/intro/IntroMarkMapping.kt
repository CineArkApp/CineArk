package app.cineark.tv.feature.intro

import app.cineark.tv.core.player.db.IntroManualMark
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem

/** 将本地手动标记转换为当前集数可执行的跳过区间。 */
fun IntroManualMark.toIntroSegments(durationMs: Long): List<IntroSegment> = buildList {
    val opEnd = introEndMs
    if (opEnd != null && opEnd > 0L) {
        val opStart = (introStartMs ?: 0L).coerceAtLeast(0L)
        if (opEnd > opStart && (durationMs <= 0L || opEnd < durationMs)) {
            add(IntroSegment(IntroKind.OP, opStart, opEnd, "手动片头", source = "manual", confidence = 1.0f))
        }
    }
    val edStart = when {
        outroOffsetFromEndMs != null && outroOffsetFromEndMs > 0L && durationMs > outroOffsetFromEndMs ->
            durationMs - outroOffsetFromEndMs
        outroStartMs != null && outroStartMs > 0L -> outroStartMs
        else -> null
    }
    if (edStart != null && durationMs > edStart) {
        add(IntroSegment(IntroKind.ED, edStart, durationMs, "手动片尾", source = "manual", confidence = 1.0f))
    }
}

/** 计算手动标记的作用域键：单集优先按「服务器+剧集+季」共享，电影/独立视频按条目隔离。 */
fun buildIntroMarkScopeKey(serverId: String?, item: LibraryItem): String {
    val srv = serverId.orEmpty().trim()
    return if (item.type == ItemType.EPISODE && !item.seriesId.isNullOrBlank()) {
        "series:$srv:${item.seriesId}:s${item.parentIndexNumber ?: 0}"
    } else {
        "item:$srv:${item.id}"
    }
}
