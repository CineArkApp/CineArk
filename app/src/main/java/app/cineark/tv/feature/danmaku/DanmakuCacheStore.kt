package app.cineark.tv.feature.danmaku

import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.CoalescingTtlCache
import app.cineark.tv.core.data.cache.DiskLruFileCache
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

@Serializable
internal data class CachedDanmakuPayload(
    val items: List<Danmaku>,
    val animeId: String = "",
    val matchedTitle: String? = null,
    val matchedEpisodeTitle: String? = null,
    val sourceLabel: String? = null,
)

internal data class OnlineFetchResult(
    val items: List<Danmaku>,
    val hadTransientFailure: Boolean = false,
    val hadAuthFailure: Boolean = false,
    val statusMessage: String? = null,
    val animeId: String = "",
    val matchedTitle: String? = null,
    val matchedEpisodeTitle: String? = null,
    val sourceLabel: String? = null,
)

internal class DanmakuCacheStore(
    private val diskCache: DiskLruFileCache? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val onlineNegativeCache = BoundedLruMap<String, Long>(ONLINE_NEGATIVE_CACHE_MAX_ENTRIES)
    private val onlineInFlight = CoalescingTtlCache.inFlightOnly<OnlineFetchResult>()
    private val cacheLock = Any()

    fun clearMemoryCache() {
        synchronized(cacheLock) {
            onlineInFlight.clear()
            onlineNegativeCache.clear()
        }
    }

    suspend fun getOrLoad(
        onlineKey: String,
        forceRefresh: Boolean,
        releaseYear: Int?,
        loader: suspend () -> Pair<OnlineFetchResult, Boolean>,
    ): OnlineFetchResult = onlineInFlight.getOrLoad(onlineKey, forceRefresh = forceRefresh) { isStale ->
        if (forceRefresh) {
            onlineNegativeCache.remove(onlineKey)
        } else {
            if (isNegativeCached(onlineKey)) return@getOrLoad OnlineFetchResult(emptyList())
            readOnlineCache(onlineKey)?.let { return@getOrLoad it }
        }
        val (result, anyTransientFailure) = loader()
        if (result.items.isNotEmpty()) {
            if (!isStale()) {
                val ttlMs = if (CachePolicy.isRecentOrOngoing(releaseYear, nowMs = clockMs())) {
                    CachePolicy.DANMAKU_RECENT_TTL_MS
                } else {
                    CachePolicy.DANMAKU_OLD_TTL_MS
                }
                val gzBytes = if (!anyTransientFailure && diskCache != null) encodeOnlineCacheBytes(result) else null
                synchronized(cacheLock) {
                    if (!isStale()) {
                        onlineNegativeCache.remove(onlineKey)
                        if (gzBytes != null) {
                            runCatching { diskCache?.put(onlineKey, gzBytes, ttlMs) }
                        }
                    }
                }
            }
        } else if (!anyTransientFailure && !isStale()) {
            synchronized(cacheLock) {
                if (!isStale()) {
                    diskCache?.remove(onlineKey)
                    onlineNegativeCache[onlineKey] = clockMs()
                }
            }
        }
        result
    }

    private fun isNegativeCached(key: String): Boolean {
        val storedAt = onlineNegativeCache[key] ?: return false
        val age = clockMs() - storedAt
        return if (age in 0L until ONLINE_NEGATIVE_CACHE_TTL_MS) {
            true
        } else {
            onlineNegativeCache.remove(key)
            false
        }
    }

    private fun readOnlineCache(key: String): OnlineFetchResult? {
        val gzBytes = diskCache?.get(key) ?: return null
        return runCatching {
            val raw = GZIPInputStream(ByteArrayInputStream(gzBytes)).use { it.readBytes().toString(Charsets.UTF_8) }
            val payload = json.decodeFromString(CachedDanmakuPayload.serializer(), raw)
            payload.items.takeIf { it.isNotEmpty() }?.let { items ->
                OnlineFetchResult(
                    items = items,
                    animeId = payload.animeId,
                    matchedTitle = payload.matchedTitle,
                    matchedEpisodeTitle = payload.matchedEpisodeTitle,
                    sourceLabel = payload.sourceLabel,
                )
            }
        }.getOrNull()
    }

    private fun encodeOnlineCacheBytes(result: OnlineFetchResult): ByteArray? = runCatching {
        val payload = CachedDanmakuPayload(
            items = result.items,
            animeId = result.animeId,
            matchedTitle = result.matchedTitle,
            matchedEpisodeTitle = result.matchedEpisodeTitle,
            sourceLabel = result.sourceLabel,
        )
        val raw = json.encodeToString(CachedDanmakuPayload.serializer(), payload)
            .toByteArray(Charsets.UTF_8)
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(raw) }
        bos.toByteArray()
    }.getOrNull()

    companion object {
        private val INVALID_FILE_CHARS = Regex("""[\\/:*?"<>|]""")
        private val LOCAL_LEADING_GROUP_REGEX = Regex("""^(?:(?:\[[^\]]*\]|【[^】]*】|\([^)]*\))[\s._-]*)+""")
        private val LOCAL_LEADING_YEAR_REGEX = Regex("""^(?:[(\[（【](?:19|20)\d{2}[)\]）】]|(?:19|20)\d{2})[\s._\-:：·]*""")
        private val LOCAL_LEADING_SEASON_REGEX = Regex(
            """^(?:第\s*[一二三四五六七八九十百零两\d]+\s*[季部]|season\s*0*\d+(?!\d)|\d+(?:st|nd|rd|th)\s+season|s0*\d+(?!\d|\s*e\d+))[\s._\-:：·]*""",
            RegexOption.IGNORE_CASE,
        )
        private val LOCAL_DIRECT_MARKER_REGEX = Regex(
            """^(?:第\s*[一二三四五六七八九十百零两\d]+\s*[季部集话話期回幕]|season\s*0*\d+|\d+(?:st|nd|rd|th)\s+season|s0*\d+(?:\s*e0*\d+)?|(?:ep|episode)[\s._-]*0*\d+|e0*\d+(?![\da-z])|#0*\d+|(?:sp|ova|oad|special)\s*#?\d*|特别篇|特別篇|番外|特典)""",
            RegexOption.IGNORE_CASE,
        )
        private val LOCAL_VALID_EP_START_REGEX = Regex(
            """^(?:s\d{1,2}\s*e0*\d+|第\s*(?:0*\d+|[一二三四五六七八九十百零两]+)\s*[集话話期回幕]|(?:ep|episode)[\s._-]*0*\d+|e0*\d+(?![\da-z])|#0*\d+|\d{1,4}(?:$|[\s.\-\[\(【（])|(?:sp|ova|oad|special)\s*#?\d*|特别篇|特別篇|番外|特典)""",
            RegexOption.IGNORE_CASE,
        )
        private val LOCAL_TAIL_EP_REGEX = Regex("""^[\s._-]+0*(\d{1,4})$""")

        /** 在视频同目录及应用 `danmaku/` 目录中定位本地 XML 弹幕文件。 */
        internal fun findLocalXmlFiles(
            streamUrl: String?,
            localDanmakuDir: File?,
            itemId: String?,
            keyword: String,
            episode: Int,
            seasonNumber: Int? = null,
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
                val sPad = seasonNumber?.toString()?.padStart(2, '0')
                val ePad = episode.toString().padStart(2, '0')
                val exactCandidates = buildList {
                    itemId?.trim()?.takeIf { it.isNotEmpty() }?.let { add("$it.xml") }
                    if (safeKeyword.isNotEmpty()) {
                        when {
                            seasonNumber != null && seasonNumber > 1 -> {
                                add("${safeKeyword}_S${sPad}E${ePad}.xml")
                                add("${safeKeyword}_S${seasonNumber}E${episode}.xml")
                                add("${safeKeyword}_第${seasonNumber}季_$episode.xml")
                            }
                            seasonNumber == 0 -> {
                                add("${safeKeyword}_S00E${ePad}.xml")
                                add("${safeKeyword}_SP$episode.xml")
                            }
                            else -> {
                                add("${safeKeyword}_$episode.xml")
                                add("$safeKeyword - $episode.xml")
                                if (episode == 1) add("$safeKeyword.xml")
                            }
                        }
                    }
                }
                exactCandidates.map { File(localDanmakuDir, it) }
                    .filter { it.isFile && it.canRead() }
                    .forEach { found += it }
    
                val normKw = safeKeyword.lowercase()
                if (normKw.isNotEmpty()) {
                    localDanmakuDir.listFiles { f -> f.isFile && f.canRead() && f.extension.equals("xml", true) }
                        ?.filter { f ->
                            val lowerStem = f.nameWithoutExtension.lowercase()
                            val strippedLower = LOCAL_LEADING_GROUP_REGEX.replace(lowerStem, "")
                            if (!strippedLower.startsWith(normKw)) return@filter false
                            val tail = strippedLower.substring(normKw.length)
                            if (tail.isNotEmpty()) {
                                val firstChar = tail[0]
                                val isDelim = firstChar in " _-.([（【·:："
                                val kwEndsCjk = normKw.last().code >= 0x2E80
                                val directMarker = kwEndsCjk && LOCAL_DIRECT_MARKER_REGEX.containsMatchIn(tail)
                                if (!isDelim && !directMarker) return@filter false
                            }
                            // 剥离分隔符、可选年份与显式季标识后，剩余部分必须是合法集号/特别篇或空串，禁止续集/外传串片。
                            var epPart = tail.trimStart(' ', '_', '-', '.', '·', ':', '：', '　')
                            epPart = LOCAL_LEADING_YEAR_REGEX.replace(epPart, "")
                            epPart = LOCAL_LEADING_SEASON_REGEX.replace(epPart, "")
                            if (epPart.isNotEmpty() && !LOCAL_VALID_EP_START_REGEX.containsMatchIn(epPart)) {
                                return@filter false
                            }
                            if (epPart.firstOrNull()?.isDigit() == true &&
                                (DanmakuTitleMatcher.extractExplicitEpisodeNumber(epPart) != null || DanmakuTitleMatcher.extractSeasonNumber(epPart) != null)
                            ) {
                                return@filter false
                            }
                            // 文件名末尾单独数字通常是集号而非季号，此处仅识别显式季标识（第X季/Season/S02）
                            val fileSeason = DanmakuTitleMatcher.extractSeasonNumber(strippedLower, baseTitleHint = null)
                            when {
                                seasonNumber != null && seasonNumber > 1 -> {
                                    if (fileSeason != seasonNumber) return@filter false
                                }
                                seasonNumber == 1 -> {
                                    if (fileSeason != null && fileSeason != 1) return@filter false
                                }
                                seasonNumber == 0 -> {
                                    if (fileSeason != 0 && !DanmakuTitleMatcher.isSpecialOrExtraEpisode(tail)) return@filter false
                                }
                                else -> {
                                    if (fileSeason != null && fileSeason > 1) return@filter false
                                }
                            }
                            if (seasonNumber == 0) {
                                val spEp = DanmakuTitleMatcher.extractSpecialEpisodeNumber(epPart) ?: DanmakuTitleMatcher.extractEpisodeNumber(epPart)
                                spEp == episode
                            } else {
                                if (DanmakuTitleMatcher.isSpecialOrExtraEpisode(tail)) return@filter false
                                val extractedEp = DanmakuTitleMatcher.extractEpisodeNumber(epPart)
                                    ?: LOCAL_TAIL_EP_REGEX.find(tail)?.groupValues?.getOrNull(1)?.toIntOrNull()
                                        ?.takeIf { it !in 1900..2099 }
                                if (extractedEp != null) {
                                    extractedEp == episode
                                } else {
                                    epPart.isEmpty() && episode == 1 && (seasonNumber == null || seasonNumber == 1)
                                }
                            }
                        }
                        ?.forEach { found += it }
                }
            }
            return found.toList()
        }

        private const val ONLINE_NEGATIVE_CACHE_MAX_ENTRIES = 64
        private const val ONLINE_NEGATIVE_CACHE_TTL_MS = 15L * CachePolicy.MINUTE_MS
    }
}
