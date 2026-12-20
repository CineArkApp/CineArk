package app.cineark.tv.feature.intro.providers

import app.cineark.tv.BuildConfig

import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.intro.IntroKind
import app.cineark.tv.feature.intro.IntroSegment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * TheOtherDB 播放数据（重写）。端点：playback.theotherdb.org/api。
 * 提供 OP/ED 时间戳与播放进度元数据（与 IntroDB 互补）。
 */
class TheOtherDbProvider(private val http: OkHttpClient) {

    private val base = "https://playback.theotherdb.org/api"
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun introMap(itemId: String, kind: IntroKind): List<IntroSegment> {
        val t = if (kind == IntroKind.OP) "op" else "ed"
        val url = "$base/intro/$itemId?type=$t"
        val req = Request.Builder().url(url).header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}").build()
        return runCatching {
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                val arr = root["segments"] as? JsonArray ?: return@execute emptyList()
                arr.mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    val start = (o["start"] as? JsonPrimitive)?.longOrNull ?: 0L
                    val end = (o["end"] as? JsonPrimitive)?.longOrNull ?: 0L
                    val label = (o["label"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                    IntroSegment(kind, start, end, label, "theotherdb")
                }
            }
        }.getOrNull() ?: emptyList()
    }
}