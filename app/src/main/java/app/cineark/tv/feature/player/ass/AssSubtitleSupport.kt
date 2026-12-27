package app.cineark.tv.feature.player.ass

import android.view.View
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.Subtitle
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.ui.PlayerView
import app.cineark.tv.feature.player.PlayerDiagnosticLogger
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.extractor.AssMatroskaExtractor
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory
import io.github.peerless2012.ass.media.type.AssRenderType
import io.github.peerless2012.ass.media.widget.AssSubtitleView
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** 4K 电视推荐渲染上限：2560×1440（3,686,400 px），兼顾清晰度与电视芯片性能。 */
const val ASS_MAX_RENDER_PIXELS: Int = 3_686_400

private val EXTRA_FONT_MIMES = setOf(
    "font/collection",
    "application/font-ttf",
    "application/x-font-opentype",
    "application/x-font-otf",
    "application/x-font-ttc",
    "application/font-woff2",
)

private val FONT_EXTENSIONS = setOf("ttf", "otf", "ttc", "woff", "woff2")
private const val MAX_LOCAL_FONT_BYTES = 24L * 1024L * 1024L

/** 创建面向 CineArk 的官方 ass-media AssHandler（OpenGL 叠加渲染 + 1440p 清晰度上限）。 */
@OptIn(UnstableApi::class)
fun createCineArkAssHandler(): AssHandler = AssHandler(
    renderType = AssRenderType.OVERLAY_OPEN_GL,
    config = AssHandlerConfig(
        glyphSize = 10_000,
        cacheSize = 128,
        maxRenderPixels = ASS_MAX_RENDER_PIXELS,
    ),
)

/**
 * 扩展官方 AssMatroskaExtractor：补齐非标准 font MIME 与文件扩展名兜底识别，
 * 避免部分压制组将 TTF/OTF/TTC 附件标记为 application/octet-stream 时字体丢失。
 */
@OptIn(UnstableApi::class)
class CineArkAssMatroskaExtractor(
    subtitleParserFactory: SubtitleParser.Factory,
    private val assHandler: AssHandler,
    flags: Int = 0,
) : AssMatroskaExtractor(subtitleParserFactory, assHandler, flags) {

    private var localAttachmentName: String? = null
    private var localAttachmentMime: String? = null

    override fun startMasterElement(id: Int, contentPosition: Long, contentSize: Long) {
        if (id == ID_ATTACHED_FILE) {
            localAttachmentName = null
            localAttachmentMime = null
        }
        super.startMasterElement(id, contentPosition, contentSize)
    }

    override fun endMasterElement(id: Int) {
        if (id == ID_ATTACHED_FILE) {
            localAttachmentName = null
            localAttachmentMime = null
        }
        super.endMasterElement(id)
    }

    override fun stringElement(id: Int, value: String) {
        when (id) {
            ID_FILE_NAME -> localAttachmentName = value
            ID_FILE_MIME_TYPE -> localAttachmentMime = value
        }
        super.stringElement(id, value)
    }

    override fun binaryElement(id: Int, contentSize: Int, input: ExtractorInput) {
        if (id == ID_FILE_DATA && contentSize > 0) {
            val name = localAttachmentName
            val mime = localAttachmentMime
            val alreadyHandledByUpstream = mime != null && mime in fontMimeTypes
            if (!alreadyHandledByUpstream && isExtraFontAttachment(name, mime)) {
                val safeName = name?.takeIf { it.isNotBlank() } ?: "embedded_font.ttf"
                val data = ByteArray(contentSize)
                input.readFully(data, 0, contentSize)
                runCatching { assHandler.addFont(safeName, data) }
                    .onFailure { PlayerDiagnosticLogger.w("CineArkAss", "Failed to add extra MKV font", it) }
                return
            }
        }
        super.binaryElement(id, contentSize, input)
    }
}

/**
 * 扩展官方 AssSubtitleParserFactory：对外部 ASS/SSA 字幕执行编码归一化（UTF-8 BOM / UTF-16 / GB18030），
 * 并顺带解析 OP/ED 歌词样式时间段作为零成本片头片尾提示。
 */
@OptIn(UnstableApi::class)
class CineArkAssSubtitleParserFactory(
    assHandler: AssHandler,
    private val onAssIntroHints: ((List<IntroSegment>) -> Unit)? = null,
) : SubtitleParser.Factory {

    private val delegate = AssSubtitleParserFactory(assHandler)

    override fun supportsFormat(format: Format): Boolean = delegate.supportsFormat(format)

    override fun getCueReplacementBehavior(format: Format): Int =
        delegate.getCueReplacementBehavior(format)

    override fun create(format: Format): SubtitleParser {
        val parser = delegate.create(format)
        val isExternalSsa = format.sampleMimeType == MimeTypes.TEXT_SSA &&
            !MimeTypes.VIDEO_MATROSKA.contentEquals(format.containerMimeType)
        if (!isExternalSsa) return parser
        return object : SubtitleParser {
            override fun parse(
                data: ByteArray,
                offset: Int,
                length: Int,
                outputOptions: SubtitleParser.OutputOptions,
                output: androidx.media3.common.util.Consumer<CuesWithTiming>,
            ) {
                val normalized = normalizeAssBytesToUtf8(data, offset, length)
                onAssIntroHints?.let { cb ->
                    runCatching {
                        val hints = extractAssIntroSegments(String(normalized, StandardCharsets.UTF_8))
                        if (hints.isNotEmpty()) cb(hints)
                    }
                }
                parser.parse(normalized, 0, normalized.size, outputOptions, output)
            }

            override fun parseToLegacySubtitle(data: ByteArray, offset: Int, length: Int): Subtitle {
                val normalized = normalizeAssBytesToUtf8(data, offset, length)
                return parser.parseToLegacySubtitle(normalized, 0, normalized.size)
            }

            override fun getCueReplacementBehavior(): Int = parser.cueReplacementBehavior

            override fun reset() = parser.reset()
        }
    }
}

/**
 * 将官方 AssSubtitleView 挂载到 PlayerView.exo_content_frame（而非 SubtitleView 内部），
 * 避免 ASS 激活隐藏 SubtitleView 时连带把特效字幕层一起隐藏。
 */
@OptIn(UnstableApi::class)
class CineArkAssOverlayHost(private val playerView: PlayerView) {

    private var boundHandler: AssHandler? = null
    private var overlayView: AssSubtitleView? = null

    fun bind(assHandler: AssHandler?, assActive: Boolean) {
        runCatching {
            val contentFrame = playerView.findViewById<ViewGroup>(androidx.media3.ui.R.id.exo_content_frame)
                ?: return
            if (assHandler == null) {
                removeView(contentFrame)
                boundHandler = null
                return
            }
            if (!assActive) {
                if (boundHandler !== assHandler) {
                    removeView(contentFrame)
                    boundHandler = null
                } else {
                    overlayView?.visibility = View.GONE
                }
                return
            }
            if (boundHandler !== assHandler || overlayView == null) {
                removeView(contentFrame)
                boundHandler = assHandler
                val created = AssSubtitleView(playerView.context, assHandler).apply {
                    tag = VIEW_TAG
                    visibility = View.VISIBLE
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
                contentFrame.addView(created)
                overlayView = created
            } else if (overlayView?.visibility != View.VISIBLE) {
                overlayView?.visibility = View.VISIBLE
            }
        }.onFailure {
            PlayerDiagnosticLogger.e("CineArkAss", "Failed to bind ASS overlay", it)
        }
    }

    fun release() {
        runCatching {
            val contentFrame = playerView.findViewById<ViewGroup>(androidx.media3.ui.R.id.exo_content_frame)
            if (contentFrame != null) removeView(contentFrame)
            boundHandler = null
        }
    }

    private fun removeView(contentFrame: ViewGroup) {
        val existing = overlayView ?: contentFrame.findViewWithTag<View>(VIEW_TAG)
        if (existing != null) {
            contentFrame.removeView(existing)
        }
        overlayView = null
    }

    companion object {
        private const val VIEW_TAG = "cineark_ass_subtitle_overlay"
    }
}

/** 判断附件是否为官方白名单之外的常见字体附件。 */
internal fun isExtraFontAttachment(name: String?, mime: String?): Boolean {
    val cleanMime = mime?.trim()?.lowercase()
    if (!cleanMime.isNullOrBlank() && cleanMime in EXTRA_FONT_MIMES) return true
    val ext = name?.substringAfterLast('.', missingDelimiterValue = "")?.trim()?.lowercase().orEmpty()
    return ext in FONT_EXTENSIONS
}

/** 扫描用户外置字体目录（Android/data/<pkg>/files/fonts/）并注入 libass。 */
@OptIn(UnstableApi::class)
internal fun loadLocalFontsIntoAss(assHandler: AssHandler, fontsDir: File) {
    if (!fontsDir.exists() || !fontsDir.isDirectory) return
    val files = fontsDir.listFiles() ?: return
    for (file in files) {
        if (!file.isFile) continue
        val ext = file.extension.lowercase()
        if (ext !in FONT_EXTENSIONS) continue
        if (file.length() <= 0L || file.length() > MAX_LOCAL_FONT_BYTES) continue
        runCatching {
            val bytes = file.readBytes()
            assHandler.addFont(file.name, bytes)
        }.onFailure {
            PlayerDiagnosticLogger.w("CineArkAss", "Failed to load local font", it)
        }
    }
}

/** 外挂 ASS/SSA 编码归一化：去 UTF-8 BOM、UTF-16LE/BE 转 UTF-8、非法 UTF-8 回退 GB18030。 */
internal fun normalizeAssBytesToUtf8(data: ByteArray, offset: Int, length: Int): ByteArray {
    if (length <= 0) return ByteArray(0)
    val safeOffset = offset.coerceIn(0, data.size)
    val safeLen = length.coerceIn(0, data.size - safeOffset)
    if (safeLen <= 0) return ByteArray(0)

    // UTF-8 BOM (EF BB BF)
    if (safeLen >= 3 &&
        data[safeOffset] == 0xEF.toByte() &&
        data[safeOffset + 1] == 0xBB.toByte() &&
        data[safeOffset + 2] == 0xBF.toByte()
    ) {
        return data.copyOfRange(safeOffset + 3, safeOffset + safeLen)
    }
    // UTF-16LE BOM (FF FE)
    if (safeLen >= 2 &&
        data[safeOffset] == 0xFF.toByte() &&
        data[safeOffset + 1] == 0xFE.toByte()
    ) {
        val text = String(data, safeOffset + 2, safeLen - 2, Charsets.UTF_16LE)
        return text.toByteArray(StandardCharsets.UTF_8)
    }
    // UTF-16BE BOM (FE FF)
    if (safeLen >= 2 &&
        data[safeOffset] == 0xFE.toByte() &&
        data[safeOffset + 1] == 0xFF.toByte()
    ) {
        val text = String(data, safeOffset + 2, safeLen - 2, Charsets.UTF_16BE)
        return text.toByteArray(StandardCharsets.UTF_8)
    }

    val isValidUtf8 = try {
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(data, safeOffset, safeLen))
        true
    } catch (_: CharacterCodingException) {
        false
    }
    if (isValidUtf8) {
        return if (safeOffset == 0 && safeLen == data.size) data
        else data.copyOfRange(safeOffset, safeOffset + safeLen)
    }
    val gbText = runCatching {
        String(data, safeOffset, safeLen, Charset.forName("GB18030"))
    }.getOrElse {
        String(data, safeOffset, safeLen, StandardCharsets.UTF_8)
    }
    return gbText.toByteArray(StandardCharsets.UTF_8)
}

private val OP_STYLE_REGEX = Regex("^(op\\d*|op[-_ ]?(jp|cn|zh|en|romaji|kanji|lyric|lyrics)|opening\\d*|片头(曲|歌词)?)$", RegexOption.IGNORE_CASE)
private val ED_STYLE_REGEX = Regex("^(ed\\d*|ed[-_ ]?(jp|cn|zh|en|romaji|kanji|lyric|lyrics)|ending\\d*|片尾(曲|歌词)?)$", RegexOption.IGNORE_CASE)
private const val ASS_HINT_MIN_MS = 30_000L
private const val ASS_HINT_MAX_MS = 210_000L

/** 从 ASS 文本 [Events] 段中识别 OP/ED 歌词样式的起止区间，作为零成本片头片尾提示。 */
internal fun extractAssIntroSegments(assText: String): List<IntroSegment> {
    if (assText.isBlank()) return emptyList()
    var inEvents = false
    var startIdx = -1
    var endIdx = -1
    var styleIdx = -1
    var columnCount = 0

    var opMin = Long.MAX_VALUE
    var opMax = Long.MIN_VALUE
    var edMin = Long.MAX_VALUE
    var edMax = Long.MIN_VALUE

    for (rawLine in assText.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue
        if (line.startsWith("[") && line.endsWith("]")) {
            inEvents = line.equals("[Events]", ignoreCase = true)
            continue
        }
        if (!inEvents) continue
        if (line.startsWith("Format:", ignoreCase = true)) {
            val cols = line.substringAfter(':').split(',').map { it.trim().lowercase() }
            columnCount = cols.size
            startIdx = cols.indexOf("start")
            endIdx = cols.indexOf("end")
            styleIdx = cols.indexOf("style")
            continue
        }
        if (!line.startsWith("Dialogue:", ignoreCase = true)) continue
        if (startIdx < 0 || endIdx < 0 || styleIdx < 0 || columnCount <= 0) continue
        val body = line.substringAfter(':').trimStart()
        val parts = body.split(',', limit = columnCount)
        if (parts.size <= maxOf(startIdx, endIdx, styleIdx)) continue
        val style = parts[styleIdx].trim()
        val isOp = OP_STYLE_REGEX.matches(style)
        val isEd = !isOp && ED_STYLE_REGEX.matches(style)
        if (!isOp && !isEd) continue
        val startMs = parseAssTimestampMs(parts[startIdx].trim()) ?: continue
        val endMs = parseAssTimestampMs(parts[endIdx].trim()) ?: continue
        if (endMs <= startMs) continue
        if (isOp) {
            if (startMs < opMin) opMin = startMs
            if (endMs > opMax) opMax = endMs
        } else {
            if (startMs < edMin) edMin = startMs
            if (endMs > edMax) edMax = endMs
        }
    }

    return buildList {
        if (opMin != Long.MAX_VALUE && (opMax - opMin) in ASS_HINT_MIN_MS..ASS_HINT_MAX_MS) {
            add(IntroSegment(IntroKind.OP, opMin, opMax, "OP 歌词", source = "ass_style", confidence = 0.78f))
        }
        if (edMin != Long.MAX_VALUE && (edMax - edMin) in ASS_HINT_MIN_MS..ASS_HINT_MAX_MS) {
            add(IntroSegment(IntroKind.ED, edMin, edMax, "ED 歌词", source = "ass_style", confidence = 0.78f))
        }
    }
}

private fun parseAssTimestampMs(raw: String): Long? {
    // 格式: H:MM:SS.cc（厘秒）
    val m = Regex("^(\\d+):(\\d{1,2}):(\\d{1,2})[.:](\\d{1,3})$").matchEntire(raw) ?: return null
    val h = m.groupValues[1].toLongOrNull() ?: return null
    val min = m.groupValues[2].toLongOrNull() ?: return null
    val sec = m.groupValues[3].toLongOrNull() ?: return null
    val fracStr = m.groupValues[4]
    val ms = when (fracStr.length) {
        1 -> fracStr.toLong() * 100L
        2 -> fracStr.toLong() * 10L
        else -> fracStr.take(3).toLong()
    }
    return ((h * 3600L) + (min * 60L) + sec) * 1000L + ms
}
