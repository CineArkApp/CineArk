package app.cineark.tv.feature.intro

import app.cineark.tv.feature.server.MediaChapter
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment

/**
 * 解析 Emby / Jellyfin 返回的 Chapters 列表：
 * 1) `parseServerMarkerChapters` 提取 Emby MarkerType（IntroStart/IntroEnd/CreditsStart）；
 * 2) `parseKeywordChapters` 按常见中英文 OP/ED 章节名正则匹配。
 */
object ChapterIntroParser {

    private val OP_KEYWORD_REGEX = Regex(
        """(^|[\s_\-\[\(])(op\d*|opening\d*|intro|title\s*sequence|theme(\s*song)?|片头曲?|主题曲)($|[\s_\-\]\)])""",
        RegexOption.IGNORE_CASE,
    )
    private val ED_KEYWORD_REGEX = Regex(
        """(^|[\s_\-\[\(])(ed\d*|ending\d*|outro|credits|end\s*credits|片尾曲?|演职员表?)($|[\s_\-\]\)])""",
        RegexOption.IGNORE_CASE,
    )

    private const val MIN_SEG_MS = 15_000L
    private const val MAX_OP_MS = 240_000L
    private const val MAX_ED_MS = 480_000L

    /** 提取服务端音频指纹写入的 MarkerType（Emby IntroStart / IntroEnd / CreditsStart）。 */
    fun parseServerMarkerChapters(chapters: List<MediaChapter>, durationMs: Long): List<IntroSegment> {
        if (chapters.isEmpty()) return emptyList()
        val sorted = chapters.sortedBy { it.startMs }
        val result = mutableListOf<IntroSegment>()

        var introStart: Long? = null
        var creditsStart: Long? = null
        for (ch in sorted) {
            val mt = ch.markerType?.trim()?.lowercase().orEmpty()
            when (mt) {
                "introstart" -> introStart = ch.startMs
                "introend" -> {
                    val start = introStart
                    if (start != null && ch.startMs > start) {
                        result += IntroSegment(IntroKind.OP, start, ch.startMs, "片头", source = "server", confidence = 0.98f)
                    }
                    introStart = null
                }
                "creditsstart" -> if (creditsStart == null) creditsStart = ch.startMs
            }
        }
        if (introStart != null) {
            val nextStart = sorted.firstOrNull { it.startMs > introStart && !it.markerType.equals("IntroStart", true) }?.startMs
            if (nextStart != null && nextStart - introStart in MIN_SEG_MS..MAX_OP_MS) {
                result += IntroSegment(IntroKind.OP, introStart, nextStart, "片头", source = "server", confidence = 0.94f)
            }
        }
        if (creditsStart != null && durationMs > creditsStart) {
            val endMs = durationMs
            if (endMs - creditsStart >= MIN_SEG_MS) {
                result += IntroSegment(IntroKind.ED, creditsStart, endMs, "片尾", source = "server", confidence = 0.98f)
            }
        }
        return result
    }

    /** 基于 MKV/MP4 内嵌章节名称匹配 OP/ED（跳过已被 MarkerType 消费的章节）。 */
    fun parseKeywordChapters(chapters: List<MediaChapter>, durationMs: Long): List<IntroSegment> {
        if (chapters.isEmpty()) return emptyList()
        val sorted = chapters.sortedBy { it.startMs }
        val result = mutableListOf<IntroSegment>()
        for (i in sorted.indices) {
            val ch = sorted[i]
            val mt = ch.markerType?.trim()?.lowercase().orEmpty()
            if (mt == "introstart" || mt == "introend" || mt == "creditsstart") continue
            val name = ch.name.trim()
            if (name.isEmpty()) continue
            val nextStart = sorted.getOrNull(i + 1)?.startMs ?: durationMs.takeIf { it > ch.startMs } ?: continue
            val segDur = nextStart - ch.startMs
            when {
                OP_KEYWORD_REGEX.containsMatchIn(name) && segDur in MIN_SEG_MS..MAX_OP_MS -> {
                    result += IntroSegment(IntroKind.OP, ch.startMs, nextStart, name, source = "chapter", confidence = 0.90f)
                }
                ED_KEYWORD_REGEX.containsMatchIn(name) && segDur in MIN_SEG_MS..MAX_ED_MS -> {
                    result += IntroSegment(IntroKind.ED, ch.startMs, nextStart, name, source = "chapter", confidence = 0.90f)
                }
            }
        }
        return result
    }
}
