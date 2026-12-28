package app.cineark.tv.feature.intro
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment

internal val INTRO_SOURCE_TIERS = mapOf(
    "manual" to 0,
    "server" to 1,
    "chapter" to 2,
    "ass_style" to 3,
    "introdb" to 4,
    "aniskip" to 5,
    "theotherdb" to 6,
    "seekr" to 7,
)

/** 将设置项中文名或旧英文键归一化为内部来源键。 */
internal fun normalizeIntroSourceKey(raw: String): String? = when (raw.trim().lowercase()) {
    "本地手动", "manual" -> "manual"
    "服务器标记", "server", "mediasegments", "emby", "jellyfin" -> "server"
    "内嵌章节", "chapter", "chapters", "ass_style", "ass" -> "chapter"
    "theintrodb", "introdb" -> "introdb"
    "aniskip" -> "aniskip"
    "theotherdb" -> "theotherdb"
    "seekr" -> "seekr"
    "" -> null
    else -> raw.trim().lowercase()
}

/** 合并并按优先级去重片头片尾区间（手动标记绝对优先于自动源，同类型重叠保留高优先）。 */
internal fun mergeIntroSegmentsOrdered(
    raw: List<IntroSegment>,
    preferredOrder: List<String> = emptyList(),
): List<IntroSegment> {
    val valid = raw.filter { it.endMs > it.startMs && it.startMs >= 0L }
    if (valid.isEmpty()) return emptyList()

    val manualOp = valid.any { it.source.equals("manual", true) && it.kind == IntroKind.OP }
    val manualEd = valid.any { it.source.equals("manual", true) && it.kind == IntroKind.ED }
    val filtered = valid.filter { seg ->
        when {
            seg.kind == IntroKind.OP && manualOp -> seg.source.equals("manual", true)
            seg.kind == IntroKind.ED && manualEd -> seg.source.equals("manual", true)
            else -> true
        }
    }

    fun rank(seg: IntroSegment): Long {
        val src = seg.source.lowercase()
        val baseKey = if (src == "ass_style") "chapter" else src
        val prefIdx = preferredOrder.indexOf(baseKey)
        val tier = INTRO_SOURCE_TIERS[src] ?: 99
        // 同等级来源若用户显式排序，则按用户顺序优先；否则按权威层级 + 置信度。
        val userBias = if (prefIdx >= 0 && tier >= 4) prefIdx else 50
        return (if (tier <= 3) tier * 100L else (tier + userBias * 0.01).toLong() * 100L + userBias) -
            (seg.confidence * 10).toLong()
    }

    val sortedByPriority = filtered.sortedWith(
        compareBy<IntroSegment> {
            val src = it.source.lowercase()
            val tier = INTRO_SOURCE_TIERS[src] ?: 99
            if (tier <= 3) tier else 10
        }.thenBy {
            val src = it.source.lowercase()
            val baseKey = if (src == "ass_style") "chapter" else src
            val idx = preferredOrder.indexOf(baseKey)
            if (idx >= 0) idx else Int.MAX_VALUE
        }.thenBy { INTRO_SOURCE_TIERS[it.source.lowercase()] ?: 99 }
            .thenByDescending { it.confidence }
            .thenBy { it.startMs },
    )

    val kept = mutableListOf<IntroSegment>()
    for (cand in sortedByPriority) {
        val overlaps = kept.any { existing ->
            existing.kind == cand.kind &&
                maxOf(existing.startMs, cand.startMs) < minOf(existing.endMs, cand.endMs)
        }
        if (!overlaps) kept += cand
    }
    return kept.sortedBy { it.startMs }
}
