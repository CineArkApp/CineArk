package app.cineark.tv.feature.danmaku

import app.cineark.tv.BuildConfig

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit
import app.cineark.tv.core.data.net.execute

/**
 * 弹幕仓库（重写）。源：dandanplay（api.dandanplay.net）。
 *   搜索  GET /api/v3/search/animetitle?keyword=
 *   剧集  GET /api/v3/episodeInfo?aniname=&episodenums=
 *   弹幕  GET /api/v3/danmuInfo?aniname=&episodenums=&duration=&commentEventId=
 */
class DanmakuRepository(private val http: OkHttpClient = defaultHttp()) {

    private val base = "https://api.dandanplay.net/api/v3"
    private val json = Json { ignoreUnknownKeys = true }

    data class AnimeMatch(val animeId: String, val animeName: String, val episodeCount: Int)

    suspend fun searchAnime(keyword: String): List<AnimeMatch> {
        val url = "$base/search/animetitle?keyword=${java.net.URLEncoder.encode(keyword, "UTF-8")}"
        return runCatching {
            http.execute(get(url)) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                val arr = root["animas"] as? JsonArray ?: return@execute emptyList()
                arr.mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    AnimeMatch(o.str("anid"), o.str("animeName"), o.int("episodeCount") ?: 0)
                }
            }
        }.getOrNull() ?: emptyList()
    }

    /** 拉取某集弹幕。[durationMs] 用于服务端裁剪。 */
    suspend fun fetchEpisode(animeName: String, episode: Int, durationMs: Long): DanmakuEpisode {
        val url = "$base/danmuInfo?aniname=${java.net.URLEncoder.encode(animeName, "UTF-8")}" +
            "&episodenums=$episode&duration=$durationMs"
        return runCatching {
            http.execute(get(url)) { resp ->
                if (!resp.isSuccessful) return@execute DanmakuEpisode("", episode, emptyList())
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                val arr = root["danmakuInfo"] as? JsonArray ?: JsonArray(emptyList())
                val items = arr.mapNotNull { mapDanmaku(it as? JsonObject ?: return@mapNotNull null) }
                DanmakuEpisode("", episode, items)
            }
        }.getOrNull() ?: DanmakuEpisode("", episode, emptyList())
    }

    /**
     * 高层入口：按关键词匹配番剧 → 取最佳命中名 → 拉该集弹幕。
     * 支持同时启用「弹弹play」、「自定义」与「仅本地（同目录 / danmaku 目录 / 服务端外挂 XML）」多源并发聚合。
     */
    suspend fun fetchForTitle(
        keyword: String,
        episode: Int,
        durationMs: Long,
        sourceSetting: String = "弹弹play",
        customBaseUrl: String = "",
        localDanmakuUrls: List<String> = emptyList(),
        streamUrl: String? = null,
        localDanmakuDir: File? = null,
        itemId: String? = null,
    ): DanmakuEpisode {
        val tokens = sourceSetting.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
        val useLocal = tokens.any { it == "仅本地" }
        val useDandan = tokens.isEmpty() || tokens.any { it == "弹弹play" }
        val useCustom = tokens.any { it == "自定义" } && customBaseUrl.trim().startsWith("http", ignoreCase = true)
        if (!useLocal && !useDandan && !useCustom) return DanmakuEpisode("", episode, emptyList())

        val (localItems, dandanItems, customItems) = coroutineScope {
            val localDef = if (useLocal) {
                async {
                    val fileItems = findLocalXmlFiles(streamUrl, localDanmakuDir, itemId, keyword, episode)
                        .flatMap { file ->
                            runCatching { parseBilibiliXml(file.readText(Charsets.UTF_8)) }.getOrDefault(emptyList())
                        }
                    val remoteLocalItems = localDanmakuUrls
                        .map { it.trim() }
                        .filter { it.startsWith("http", ignoreCase = true) }
                        .distinct()
                        .flatMap { url -> fetchLocalUrl(url) }
                    fileItems + remoteLocalItems
                }
            } else null
            val dandanDef = if (useDandan) {
                async {
                    val match = searchAnime(keyword).firstOrNull()
                    val name = match?.animeName?.ifBlank { null } ?: keyword
                    fetchEpisode(name, episode, durationMs).items
                }
            } else null
            val customDef = if (useCustom) {
                async {
                    val cleanBase = customBaseUrl.trim().trimEnd('/').let { u ->
                        if (u.endsWith("/api/v3")) u else "$u/api/v3"
                    }
                    fetchEpisodeFromBase(cleanBase, keyword, episode, durationMs).items
                }
            } else null
            Triple(
                localDef?.await().orEmpty(),
                dandanDef?.await().orEmpty(),
                customDef?.await().orEmpty(),
            )
        }
        val combined = localItems + dandanItems + customItems
        return DanmakuEpisode("", episode, combined.distinctBy { "${it.timeMs}:${it.text}" }.sortedBy { it.timeMs })
    }

    private suspend fun fetchLocalUrl(url: String): List<Danmaku> = runCatching {
        http.execute(get(url)) { resp ->
            if (!resp.isSuccessful) return@execute emptyList()
            val body = resp.body?.string().orEmpty().trim()
            if (body.isEmpty()) return@execute emptyList()
            if (body.startsWith("{")) {
                val root = json.parseToJsonElement(body).jsonObject
                val arr = root["danmakuInfo"] as? JsonArray ?: JsonArray(emptyList())
                arr.mapNotNull { mapDanmaku(it as? JsonObject ?: return@mapNotNull null) }
            } else {
                parseBilibiliXml(body)
            }
        }
    }.getOrDefault(emptyList())

    private suspend fun fetchEpisodeFromBase(
        apiBase: String,
        keyword: String,
        episode: Int,
        durationMs: Long,
    ): DanmakuEpisode {
        val searchUrl = "$apiBase/search/animetitle?keyword=${java.net.URLEncoder.encode(keyword, "UTF-8")}"
        val matched = runCatching {
            http.execute(get(searchUrl)) { resp ->
                if (!resp.isSuccessful) return@execute null
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                val arr = root["animas"] as? JsonArray ?: return@execute null
                (arr.firstOrNull() as? JsonObject)?.str("animeName")?.takeIf { it.isNotBlank() }
            }
        }.getOrNull() ?: keyword
        val epUrl = "$apiBase/danmuInfo?aniname=${java.net.URLEncoder.encode(matched, "UTF-8")}" +
            "&episodenums=$episode&duration=$durationMs"
        return runCatching {
            http.execute(get(epUrl)) { resp ->
                if (!resp.isSuccessful) return@execute DanmakuEpisode("", episode, emptyList())
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                val arr = root["danmakuInfo"] as? JsonArray ?: JsonArray(emptyList())
                val items = arr.mapNotNull { mapDanmaku(it as? JsonObject ?: return@mapNotNull null) }
                DanmakuEpisode("", episode, items)
            }
        }.getOrNull() ?: DanmakuEpisode("", episode, emptyList())
    }

    private fun mapDanmaku(o: JsonObject): Danmaku? {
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

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull ?: ""

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()

    private fun get(url: String) = Request.Builder().url(url)
        .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}").build()

    companion object {
        private val XML_D_REGEX = Regex(
            pattern = """<d\s+[^>]*p="([^"]+)"[^>]*>(.*?)</d>""",
            options = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        private val INVALID_FILE_CHARS = Regex("""[\\/:*?"<>|]""")

        /** 解析标准 B站 / 弹弹play XML 弹幕文件（`<d p="秒,模式,字号,颜色,...">文本</d>`）。 */
        internal fun parseBilibiliXml(xml: String): List<Danmaku> {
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

        /** 在视频同目录及应用 `danmaku/` 目录中定位本地 XML 弹幕文件。 */
        internal fun findLocalXmlFiles(
            streamUrl: String?,
            localDanmakuDir: File?,
            itemId: String?,
            keyword: String,
            episode: Int,
        ): List<File> {
            val found = linkedSetOf<File>()
            if (!streamUrl.isNullOrBlank()) {
                val mediaFile = when {
                    streamUrl.startsWith("file:", ignoreCase = true) ->
                        runCatching { File(URI(streamUrl)) }.getOrNull()
                            ?: runCatching { URI(streamUrl).path?.let(::File) }.getOrNull()
                    streamUrl.startsWith("/") -> File(streamUrl)
                    else -> null
                }
                if (mediaFile != null) {
                    val parent = mediaFile.parentFile
                    val stem = mediaFile.nameWithoutExtension
                    if (parent != null && stem.isNotBlank()) {
                        listOf(
                            File(parent, "$stem.xml"),
                            File(parent, "$stem.danmaku.xml"),
                        ).filter { it.isFile && it.canRead() }.forEach { found += it }
                    }
                }
            }
            if (localDanmakuDir != null && localDanmakuDir.isDirectory) {
                val safeKeyword = keyword.trim().replace(INVALID_FILE_CHARS, "_")
                val exactCandidates = buildList {
                    itemId?.trim()?.takeIf { it.isNotEmpty() }?.let { add("$it.xml") }
                    if (safeKeyword.isNotEmpty()) {
                        add("${safeKeyword}_$episode.xml")
                        add("$safeKeyword - $episode.xml")
                        add("$safeKeyword.xml")
                    }
                }
                exactCandidates.map { File(localDanmakuDir, it) }
                    .filter { it.isFile && it.canRead() }
                    .forEach { found += it }

                val normKw = safeKeyword.lowercase()
                if (normKw.isNotEmpty()) {
                    val epRegex = Regex("""(?<!\d)0*$episode(?!\d)""")
                    val anyDigitRegex = Regex("""\d+""")
                    localDanmakuDir.listFiles { f -> f.isFile && f.canRead() && f.extension.equals("xml", true) }
                        ?.filter { f ->
                            val stem = f.nameWithoutExtension.lowercase()
                            stem.contains(normKw) && (!anyDigitRegex.containsMatchIn(stem.removePrefix(normKw)) || epRegex.containsMatchIn(stem))
                        }
                        ?.forEach { found += it }
                }
            }
            return found.toList()
        }

        fun defaultHttp() = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    }
}
