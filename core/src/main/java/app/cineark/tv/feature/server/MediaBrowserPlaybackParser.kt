package app.cineark.tv.feature.server

import app.cineark.tv.core.clientPlatform

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLEncoder

internal object MediaBrowserPlaybackParser {
        private val DIRECT_SUBTITLE_FORMATS = listOf(
            "srt", "ass", "ssa", "vtt", "subrip", "pgssub", "dvdsub", "tx3g", "ttml",
        )

        /** 构造仅 DirectPlay 的 PlaybackInfo 请求体，禁止服务端触发转码。 */
        internal fun buildDirectPlayPlaybackInfoBody(
            mediaSourceId: String? = null,
            userId: String? = null,
        ): String = buildJsonObject {
            mediaSourceId?.takeIf { it.isNotBlank() }?.let { put("MediaSourceId", it) }
            userId?.takeIf { it.isNotBlank() }?.let { put("UserId", it) }
            put("EnableDirectPlay", true)
            put("EnableDirectStream", false)
            put("EnableTranscoding", false)
            put("AllowVideoStreamCopy", true)
            put("AllowAudioStreamCopy", true)
            put("AutoOpenLiveStream", false)
            put("MaxStreamingBitrate", 200_000_000)
            put(
                "DeviceProfile",
                buildJsonObject {
                    put("Name", if (clientPlatform.isTv) "CineArk TV" else "CineArk")
                    put("TranscodingProfiles", buildJsonArray {})
                    put("MaxStreamingBitrate", 200_000_000)
                    put("MaxStaticBitrate", 200_000_000)
                    put(
                        "DirectPlayProfiles",
                        buildJsonArray {
                            add(buildJsonObject { put("Type", "Video") })
                            add(buildJsonObject { put("Type", "Audio") })
                        },
                    )
                    put(
                        "SubtitleProfiles",
                        buildJsonArray {
                            for (fmt in DIRECT_SUBTITLE_FORMATS) {
                                add(
                                    buildJsonObject {
                                        put("Format", fmt)
                                        put("Method", "External")
                                    },
                                )
                                add(
                                    buildJsonObject {
                                        put("Format", fmt)
                                        put("Method", "Embed")
                                    },
                                )
                            }
                        },
                    )
                },
            )
        }.toString()

        /** 统一解析 Emby / Jellyfin PlaybackInfo 响应中的直链、RequiredHttpHeaders 与同源鉴权头。 */
        internal fun parsePlaybackInfoPlaySource(
            root: JsonObject,
            itemId: String,
            baseUrl: String,
            apiRoot: String,
            token: String?,
            mediaSourceId: String?,
            externalSubtitles: List<ExternalSubtitle>,
            serverAuthHeaders: Map<String, String>,
            allowInsecureHttp: Boolean = false,
        ): PlaySource? {
            val playSessionId = root.str("PlaySessionId").takeIf { it.isNotBlank() }
            val sources = root["MediaSources"] as? JsonArray ?: return null
            val sourceObjects = sources.mapNotNull { it as? JsonObject }
            val src = sourceObjects.firstOrNull { mediaSourceId.isNullOrBlank() || it.str("Id") == mediaSourceId }
                ?: sourceObjects.firstOrNull()
                ?: return null
            val chosenId = src.str("Id").ifBlank { mediaSourceId }
            val container = src.str("Container").ifBlank { "mp4" }
            val protocol = src.str("Protocol")
            val isRemote = src["IsRemote"]?.jsonPrimitive?.booleanOrNull == true
            val path = src.str("Path")
            val directUrl = src.str("DirectStreamUrl")
            val forbiddenUrl = src.str("TranscodingUrl").takeIf { it.isNotBlank() }
            val requiredHttpHeaders = MediaBrowserAuthPolicy.parseRequiredHttpHeaders(src)
            val staticDirectUrl = MediaBrowserAuthPolicy.buildStreamUrl(
                endpoint = "$apiRoot/Videos/$itemId/stream",
                token = token,
                extraParams = listOfNotNull(
                    "static=true",
                    chosenId?.takeIf { it.isNotBlank() }?.let { "MediaSourceId=${URLEncoder.encode(it, "UTF-8")}" },
                ),
            )
            // 即使服务器忽略禁用转码标志，也只允许原始直链或静态文件。
            val candidate = when {
                (protocol.equals("Http", ignoreCase = true) || isRemote) && MediaBrowserAuthPolicy.isHttpUrl(path) -> path
                MediaBrowserAuthPolicy.isHttpUrl(directUrl) -> directUrl
                directUrl.isNotBlank() -> MediaBrowserAuthPolicy.resolveRelativeStreamUrl(baseUrl, directUrl, token)
                else -> null
            }
            val normalizedUrl = candidate?.takeIf {
                it != forbiddenUrl && directUrl != forbiddenUrl &&
                    it.toHttpUrlOrNull()?.let(MediaBrowserAuthPolicy::allowsOriginalMediaRequest) == true
            }?.let(MediaBrowserAuthPolicy::normalizeStreamUrl) ?: staticDirectUrl
            val effectiveAuthHeaders = if (MediaBrowserAuthPolicy.sameUrlHost(baseUrl, normalizedUrl)) serverAuthHeaders else emptyMap()
            val playbackInfoSubs = parseExternalSubtitlesFromMediaSource(
                source = src,
                itemId = itemId,
                srcId = chosenId.orEmpty().ifBlank { itemId },
                baseUrl = baseUrl,
                apiRoot = apiRoot,
                token = token,
            )
            val resolvedExternalSubs = mergePlaybackExternalSubtitles(externalSubtitles, playbackInfoSubs)
            return PlaySource(
                itemId = itemId,
                streamUrl = normalizedUrl,
                container = container,
                directPlay = true,
                mediaSourceId = chosenId,
                externalSubtitles = resolvedExternalSubs,
                playSessionId = playSessionId,
                requestHeaders = effectiveAuthHeaders,
                requiredHttpHeaders = requiredHttpHeaders,
                serverOriginUrl = baseUrl,
                serverAuthHeaders = serverAuthHeaders,
                allowInsecureHttp = allowInsecureHttp,
            )
        }

        private fun mergePlaybackExternalSubtitles(
            fallback: List<ExternalSubtitle>,
            fromPlaybackInfo: List<ExternalSubtitle>,
        ): List<ExternalSubtitle> {
            if (fromPlaybackInfo.isEmpty()) return fallback
            if (fallback.isEmpty()) return fromPlaybackInfo
            val byIndex = LinkedHashMap<Int, ExternalSubtitle>(fallback.size + fromPlaybackInfo.size)
            fallback.forEach { byIndex[it.index] = it }
            fromPlaybackInfo.forEach { fresh ->
                val prev = byIndex[fresh.index]
                byIndex[fresh.index] = if (prev != null) {
                    fresh.copy(
                        language = fresh.language ?: prev.language,
                        title = fresh.title.ifBlank { prev.title },
                    )
                } else {
                    fresh
                }
            }
            return byIndex.values.toList()
        }
}
