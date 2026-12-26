package app.cineark.tv.feature.danmaku

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater

internal object DanmakuXmlParser {
    private val json = Json { ignoreUnknownKeys = true }
    private const val BASE64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val XML_D_REGEX = Regex(
        pattern = """<d\s+[^>]*p="([^"]+)"[^>]*>(.*?)</d>""",
        options = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )

    internal fun isJsonErrorEnvelope(root: JsonObject, expectedKey: String): Boolean {
        if (root[expectedKey] is JsonArray) return false
        val successFalse = (root["success"] as? JsonPrimitive)?.contentOrNull?.equals("false", ignoreCase = true) == true
        val errorCode = (root["errorCode"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
        return successFalse || (errorCode != null && errorCode != 0) || root.containsKey("error")
    }

    internal fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull ?: ""

    internal fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

    internal fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()

    internal fun parseDandanV2Search(rawJson: String): List<DanmakuRepository.DandanV2Anime> {
        val root = json.parseToJsonElement(rawJson).jsonObject
        if (isJsonErrorEnvelope(root, expectedKey = "animes")) {
            error("Danmaku v2 search error payload")
        }
        val arr = root["animes"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val o = elem as? JsonObject ?: return@mapNotNull null
            val animeId = o.str("animeId").trim()
            val animeTitle = o.str("animeTitle").trim()
            val type = o.str("type").trim()
            val typeDescription = o.str("typeDescription").trim()
            val eps = (o["episodes"] as? JsonArray)?.mapNotNull { epElem ->
                val epObj = epElem as? JsonObject ?: return@mapNotNull null
                val epId = epObj.str("episodeId").trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
                DanmakuRepository.DandanV2Episode(epId, epObj.str("episodeTitle").trim())
            }.orEmpty()
            if (animeTitle.isEmpty() || eps.isEmpty()) null else DanmakuRepository.DandanV2Anime(animeId, animeTitle, eps, type, typeDescription)
        }
    }

    internal fun mapDanmaku(o: JsonObject): Danmaku? {
        val text = o.str("text").ifBlank { o.str("custom") }
        if (text.isBlank()) return null
        val id = o.str("mid").ifBlank { o.str("id") }
        val color = o.int("color")?.toLong() ?: 0xFFFFFFFFL
        return Danmaku(
            id = id,
            text = text,
            timeMs = o.long("time") ?: 0L,
            durationMs = o.long("duration") ?: 5000L,
            mode = DanmakuMode.of(o.int("mode") ?: 0),
            color = color.toInt(),
            author = o.str("author").takeIf { it.isNotBlank() },
        )
    }

    /** 纯 Kotlin RFC 4648 Base64 编码（兼容 minSdk=24 与纯 JVM 单测）。 */
    internal fun encodeBase64(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val out = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val hasB1 = i + 1 < bytes.size
            val hasB2 = i + 2 < bytes.size
            val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0
            val n = (b0 shl 16) or (b1 shl 8) or b2
            out.append(BASE64_ALPHABET[(n ushr 18) and 0x3F])
            out.append(BASE64_ALPHABET[(n ushr 12) and 0x3F])
            out.append(if (hasB1) BASE64_ALPHABET[(n ushr 6) and 0x3F] else '=')
            out.append(if (hasB2) BASE64_ALPHABET[n and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }

    /** 计算弹弹play API v2 标准签名头：`Base64(SHA256(AppId + Timestamp + Path + AppSecret))`。 */
    internal fun buildDandanV2Headers(
        appId: String,
        appSecret: String,
        apiPath: String,
        timestampSec: Long,
    ): Map<String, String> {
        val tsStr = timestampSec.toString()
        val raw = "$appId$tsStr$apiPath$appSecret"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return linkedMapOf(
            "X-AppId" to appId,
            "X-Timestamp" to tsStr,
            "X-Signature" to encodeBase64(digest),
        )
    }

    /** 解析弹弹play v2 `/api/v2/comment/{episodeId}` JSON 响应。 */
    internal fun parseDandanV2Comments(rawJson: String): List<Danmaku> {
        val root = json.parseToJsonElement(rawJson).jsonObject
        if (isJsonErrorEnvelope(root, expectedKey = "comments")) {
            error("Danmaku v2 comments error payload")
        }
        val arr = root["comments"] as? JsonArray ?: return emptyList()
        val result = ArrayList<Danmaku>(arr.size)
        for ((idx, elem) in arr.withIndex()) {
            val o = elem as? JsonObject ?: continue
            val text = (o["m"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (text.isEmpty()) continue
            val p = (o["p"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val parts = p.split(',')
            val sec = parts.getOrNull(0)?.trim()?.toDoubleOrNull() ?: continue
            val timeMs = (sec * 1000.0).toLong().coerceAtLeast(0L)
            val mode = when (parts.getOrNull(1)?.trim()?.toIntOrNull()) {
                4 -> DanmakuMode.BOTTOM
                5 -> DanmakuMode.TOP
                6 -> DanmakuMode.REVERSE
                7 -> DanmakuMode.ADVANCED
                else -> DanmakuMode.ROLLING
            }
            val rgb = parts.getOrNull(2)?.trim()?.toLongOrNull() ?: 0xFFFFFFL
            val color = (0xFF000000L or (rgb and 0xFFFFFFL)).toInt()
            val author = parts.getOrNull(3)?.trim()?.takeIf { it.isNotEmpty() }
            val id = (o["cid"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: "dd_$idx"
            result += Danmaku(
                id = id,
                text = text,
                timeMs = timeMs,
                durationMs = 5000L,
                mode = mode,
                color = color,
                author = author,
            )
        }
        return result.sortedBy { it.timeMs }
    }

    /** 自动解压本地或服务端外挂弹幕 XML 的 gzip / deflate / zlib 响应字节。 */
    internal fun decodeXmlResponseBytes(bytes: ByteArray, contentEncoding: String?): String {
        if (bytes.isEmpty()) return ""
        val enc = contentEncoding?.lowercase().orEmpty()
        val looksGzip = "gzip" in enc ||
            (bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte())
        if (looksGzip) {
            gunzipBytes(bytes)?.let { return it }
        }
        val looksPlainText = bytes[0] == '<'.code.toByte() ||
            bytes[0] == '{'.code.toByte() ||
            (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte())
        if ("deflate" in enc || !looksPlainText) {
            inflateBytes(bytes, nowrap = true)?.let { return it }
            inflateBytes(bytes, nowrap = false)?.let { return it }
        }
        return bytes.toString(Charsets.UTF_8)
    }

    private fun gunzipBytes(bytes: ByteArray): String? = runCatching {
        GZIPInputStream(ByteArrayInputStream(bytes)).use { gis ->
            gis.readBytes().toString(Charsets.UTF_8)
        }
    }.getOrNull()

    private fun inflateBytes(bytes: ByteArray, nowrap: Boolean): String? = runCatching {
        val inflater = Inflater(nowrap)
        try {
            inflater.setInput(bytes)
            val out = ByteArrayOutputStream(bytes.size * 3)
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    out.write(buf, 0, count)
                }
            }
            if (out.size() == 0) null else out.toByteArray().toString(Charsets.UTF_8)
        } finally {
            inflater.end()
        }
    }.getOrNull()

    /** 解析标准 XML 弹幕文件（`<d p="秒,模式,字号,颜色,...">文本</d>`）。 */
    internal fun parseDanmakuXml(xml: String): List<Danmaku> {
        if (xml.isBlank()) return emptyList()
        val result = mutableListOf<Danmaku>()
        var idx = 0
        for (match in XML_D_REGEX.findAll(xml)) {
            val attr = match.groupValues[1]
            val rawText = unescapeXmlEntities(match.groupValues[2]).trim()
            if (rawText.isEmpty()) continue
            val parts = attr.split(',')
            val sec = parts.getOrNull(0)?.trim()?.toDoubleOrNull() ?: continue
            val timeMs = (sec * 1000.0).toLong().coerceAtLeast(0L)
            val mode = when (parts.getOrNull(1)?.trim()?.toIntOrNull()) {
                4 -> DanmakuMode.BOTTOM
                5 -> DanmakuMode.TOP
                6 -> DanmakuMode.REVERSE
                7 -> DanmakuMode.ADVANCED
                else -> DanmakuMode.ROLLING
            }
            val rgb = parts.getOrNull(3)?.trim()?.toLongOrNull() ?: 0xFFFFFFL
            val color = (0xFF000000L or (rgb and 0xFFFFFFL)).toInt()
            val author = parts.getOrNull(6)?.trim()?.takeIf { it.isNotEmpty() }
            val id = parts.getOrNull(7)?.trim()?.takeIf { it.isNotEmpty() } ?: "xml_${idx++}"
            result += Danmaku(
                id = id,
                text = rawText,
                timeMs = timeMs,
                durationMs = 5000L,
                mode = mode,
                color = color,
                author = author,
            )
        }
        return result.sortedBy { it.timeMs }
    }

    private fun unescapeXmlEntities(raw: String): String = raw
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&amp;", "&")
}
