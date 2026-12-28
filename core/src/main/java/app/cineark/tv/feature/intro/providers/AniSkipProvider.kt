package app.cineark.tv.feature.intro.providers

import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToLong

/**
 * AniSkip 公开免登录番剧跳过数据源（https://api.aniskip.com/v2/skip-times）。
 * 若未提供 MAL ID，会自动通过公开免登录的 AniList GraphQL 换算 `idMal` 并内存缓存。
 */
class AniSkipProvider(
    private val http: OkHttpClient,
    private val aniskipBase: String = "https://api.aniskip.com",
    private val anilistEndpoint: String = "https://graphql.anilist.co",
    private val cache: MetadataCacheDao? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val malCache = ConcurrentHashMap<String, String>()

    suspend fun skipTimes(
        malId: String? = null,
        anilistId: String? = null,
        title: String? = null,
        episode: Int?,
        durationMs: Long = 0L,
    ): List<IntroSegment> {
        if (episode == null || episode <= 0) return emptyList()
        val resolvedMal = malId?.trim()?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
            ?: resolveMalId(anilistId, title)
            ?: return emptyList()
        val epLenSec = if (durationMs > 0L) (durationMs / 1000.0) else 0.0
        val url = "$aniskipBase/v2/skip-times/$resolvedMal/$episode?types[]=op&types[]=ed&types[]=recap&episodeLength=$epLenSec"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "CineArk/${clientPlatform.versionName}")
            .build()
        return http.execute(req) { resp ->
            if (!resp.isSuccessful) return@execute emptyList()
            val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
            parseSkipTimes(root)
        }
    }

    internal suspend fun resolveMalId(anilistId: String?, title: String?): String? {
        val cleanAniId = anilistId?.trim()?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
        val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() }
        val cacheKey = when {
            cleanAniId != null -> "ani:$cleanAniId"
            cleanTitle != null -> "title:${cleanTitle.lowercase()}"
            else -> return null
        }
        malCache[cacheKey]?.let { return it.ifEmpty { null } }
        val now = clockMs()
        val cacheDao = cache
        if (cacheDao != null) {
            val cachedEntry = runCatching { cacheDao.get(PROVIDER_MAL_ID, cacheKey) }.getOrNull()
            if (cachedEntry != null && now < cachedEntry.expireAt) {
                val value = if (cachedEntry.isNegative) "" else cachedEntry.payload.trim()
                malCache[cacheKey] = value
                return value.ifEmpty { null }
            }
        }

        val queryPayload = if (cleanAniId != null) {
            buildJsonObject {
                put("query", "query(\$id:Int){Media(id:\$id,type:ANIME){idMal}}")
                put("variables", buildJsonObject { put("id", cleanAniId.toInt()) })
            }
        } else {
            buildJsonObject {
                put("query", "query(\$search:String){Media(search:\$search,type:ANIME){idMal}}")
                put("variables", buildJsonObject { put("search", cleanTitle!!) })
            }
        }
        val body = queryPayload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val req = Request.Builder()
            .url(anilistEndpoint)
            .post(body)
            .header("User-Agent", "CineArk/${clientPlatform.versionName}")
            .build()
        val found = http.execute(req) { resp ->
            check(resp.isSuccessful) { "AniList HTTP ${resp.code}" }
            val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
            check("errors" !in root && "data" in root)
            val media = (root["data"] as? JsonObject)?.get("Media") as? JsonObject
            (media?.get("idMal") as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }?.toString()
        }
        malCache[cacheKey] = found.orEmpty()
        if (cacheDao != null) {
            val writeNow = clockMs()
            val entry = if (!found.isNullOrBlank()) {
                MetadataCache(
                    provider = PROVIDER_MAL_ID,
                    key = cacheKey,
                    payload = found,
                    cachedAt = writeNow,
                    ttlMs = CachePolicy.ID_MAP_SOFT_TTL_MS,
                    staleAt = writeNow + CachePolicy.ID_MAP_SOFT_TTL_MS,
                    expireAt = writeNow + CachePolicy.ID_MAP_HARD_TTL_MS,
                    isNegative = false,
                )
            } else {
                MetadataCache(
                    provider = PROVIDER_MAL_ID,
                    key = cacheKey,
                    payload = "",
                    cachedAt = writeNow,
                    ttlMs = CachePolicy.INTRO_MISS_TTL_MS,
                    staleAt = writeNow + CachePolicy.INTRO_MISS_TTL_MS,
                    expireAt = writeNow + CachePolicy.INTRO_MISS_TTL_MS,
                    isNegative = true,
                )
            }
            runCatching { cacheDao.put(entry) }
        }
        return found
    }

    companion object {
        internal const val PROVIDER_MAL_ID = "aniskip_mal_v1"
    }

    internal fun parseSkipTimes(root: JsonObject): List<IntroSegment> {
        val results = root["results"] as? JsonArray ?: run {
            val found = (root["found"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()
            if (found == false && "error" !in root) return emptyList()
            error("Invalid AniSkip response")
        }
        return results.mapNotNull { elem ->
            val o = elem as? JsonObject ?: return@mapNotNull null
            val typeStr = (o["skipType"] as? JsonPrimitive)?.contentOrNull?.lowercase().orEmpty()
            val interval = o["interval"] as? JsonObject ?: return@mapNotNull null
            val startSec = (interval["startTime"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            val endSec = (interval["endTime"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            val startMs = (startSec * 1000.0).roundToLong()
            val endMs = (endSec * 1000.0).roundToLong()
            if (endMs <= startMs) return@mapNotNull null
            val (kind, label) = when (typeStr) {
                "op", "mixed-op" -> IntroKind.OP to "OP"
                "recap" -> IntroKind.OP to "前情提要"
                "ed", "mixed-ed" -> IntroKind.ED to "ED"
                else -> return@mapNotNull null
            }
            IntroSegment(kind, startMs, endMs, label, source = "aniskip", confidence = 0.90f)
        }
    }
}
