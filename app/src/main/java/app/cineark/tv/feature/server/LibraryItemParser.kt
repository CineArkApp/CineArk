package app.cineark.tv.feature.server

import app.cineark.tv.core.data.net.execute
import app.cineark.tv.core.model.parseDvProfileFromText
import app.cineark.tv.feature.metadata.CastMember
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.math.roundToInt
import okhttp3.OkHttpClient
import okhttp3.Request

/** 两种协议共用条目结构，Emby 的图片和字幕使用 /emby 前缀。DeliveryUrl 始终相对服务器根地址。 */
internal class LibraryItemParser(rawBase: String, private val token: String?, private val emby: Boolean) {
    private val base = rawBase.trim().trimEnd('/').replace(Regex("^(?i)(https?)://")) {
        it.groupValues[1].lowercase() + "://"
    }
    private val apiBase = if (emby) "$base/emby" else base
    private val encodedToken = token?.takeIf { it.isNotBlank() }?.let { java.net.URLEncoder.encode(it, "UTF-8") }
    private val imageAuth = if (emby && !encodedToken.isNullOrBlank()) "api_key=$encodedToken&" else ""

    // 只有合法空数组或明确不支持的可选接口才允许被缓存为空、触发备用查询。
    suspend fun list(
        http: OkHttpClient,
        request: Request,
        width: Int? = null,
        optionalEndpoint: Boolean = false,
    ): List<LibraryItem> = http.execute(request) { resp ->
        if (optionalEndpoint && resp.code in setOf(404, 405, 501)) return@execute emptyList()
        if (!resp.isSuccessful) throw java.io.IOException("媒体列表请求失败 HTTP ${resp.code}")
        val elem = Json.parseToJsonElement(resp.body!!.string())
        val items = (elem as? JsonArray) ?: (elem as? JsonObject)?.get("Items") as? JsonArray
            ?: throw java.io.IOException("媒体列表响应缺少 Items")
        items.mapNotNull { (it as? JsonObject)?.let { o -> mapItem(o, width) } }
    }

    fun extractPrimaryImageTag(o: JsonObject): String? {
        (o["ImageTags"] as? JsonObject)?.str("Primary")?.takeIf { it.isNotBlank() }?.let { return it }
        if (!emby) o.str("ImageTags.Primary").takeIf { it.isNotBlank() }?.let { return it }
        return (o["ImageTags"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    }

    /** 海报直载 URL：优先自身 ImageTags.Primary → 回退剧集 SeriesPrimaryImageTag → 父级 Thumb；无任何有效 tag 返回 null 避免 404 空框。 */
    fun primaryImageUrl(o: JsonObject, maxWidth: Int? = null): String? {
        val id = o.str("Id").takeIf { it.isNotBlank() } ?: return null
        val ownTag = extractPrimaryImageTag(o)
        if (ownTag != null) {
            return buildImageUrl(id, "Primary", ownTag, maxWidth)
        }
        val seriesId = o.str("SeriesId").takeIf { it.isNotBlank() }
        val seriesTag = o.str("SeriesPrimaryImageTag").takeIf { it.isNotBlank() }
        if (seriesId != null && seriesTag != null) {
            return buildImageUrl(seriesId, "Primary", seriesTag, maxWidth)
        }
        val parentThumbId = o.str("ParentThumbItemId").takeIf { it.isNotBlank() }
        val parentThumbTag = o.str("ParentThumbImageTag").takeIf { it.isNotBlank() }
        if (parentThumbId != null && parentThumbTag != null) {
            return buildImageUrl(parentThumbId, "Thumb", parentThumbTag, maxWidth)
        }
        return null
    }

    private fun buildImageUrl(itemId: String, imageType: String, tag: String, maxWidth: Int?): String = buildString {
        append("$apiBase/Items/$itemId/Images/$imageType?")
        append(imageAuth)
        append("tag=").append(tag)
        if (maxWidth != null) append("&maxWidth=").append(maxWidth).append("&quality=80")
    }

    fun mapItem(o: JsonObject, imageMaxWidth: Int? = null): LibraryItem {
        val badges = parseMediaBadges(o)
        val studios = (o["Studios"] as? JsonArray)
            ?.asSequence()?.mapNotNull { (it as? JsonObject)?.str("Name")?.takeIf { n -> n.isNotBlank() } }
            ?.take(3)?.toList()
            ?: emptyList()
        val rawPeople = o["People"] as? JsonArray
        val people = rawPeople
            ?.asSequence()?.mapNotNull { (it as? JsonObject)?.str("Name")?.takeIf { n -> n.isNotBlank() } }
            ?.take(4)?.toList()
            ?: emptyList()
        val castMembers = rawPeople
            ?.asSequence()
            ?.mapNotNull { elem ->
                val p = elem as? JsonObject ?: return@mapNotNull null
                val name = p.str("Name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val pid = p.str("Id").takeIf { it.isNotBlank() }
                val role = p.str("Role").takeIf { it.isNotBlank() }
                    ?: p.str("Type").takeIf { it.isNotBlank() && !it.equals("Actor", true) }
                val imgTag = p.str("PrimaryImageTag").takeIf { it.isNotBlank() }
                val profileUrl = if (pid != null && imgTag != null) {
                    buildImageUrl(pid, "Primary", imgTag, 256)
                } else null
                CastMember(
                    name = name,
                    character = role,
                    profileUrl = profileUrl,
                    serverPersonId = pid,
                )
            }
            ?.take(20)
            ?.toList()
            ?: emptyList()
        val genres = (o["Genres"] as? JsonArray)
            ?.asSequence()?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { g -> g.isNotBlank() } }
            ?.take(3)?.toList()
            ?: emptyList()
        val providerIds = o["ProviderIds"] as? JsonObject
        val imdbId = providerIds?.str("Imdb")?.takeIf { it.isNotBlank() }
        val tmdbId = providerIds?.str("Tmdb")?.takeIf { it.isNotBlank() }
        val tvdbId = providerIds?.str("Tvdb")?.takeIf { it.isNotBlank() }
        val doubanId = providerIds?.entries
            ?.firstOrNull { (k, _) -> k.equals("Douban", true) || k.equals("DoubanId", true) }
            ?.value
            ?.let { (it as? JsonPrimitive)?.contentOrNull?.trim() }
            ?.takeIf { it.isNotEmpty() }
            ?.let { raw ->
                Regex("(\\d{5,12})").find(raw)?.groupValues?.getOrNull(1) ?: raw.takeIf { it.all(Char::isDigit) }
            }
        val remoteTrailerUrl = (o["RemoteTrailers"] as? JsonArray)
            ?.asSequence()
            ?.mapNotNull { (it as? JsonObject)?.str("Url")?.takeIf { u -> u.isNotBlank() } }
            ?.firstOrNull()
        val communityRating = (o["CommunityRating"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it > 0.0 }
        val criticRating = (o["CriticRating"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.roundToInt()?.takeIf { it in 1..100 }
        val chapters = (o["Chapters"] as? JsonArray)?.mapNotNull { elem ->
            val ch = elem as? JsonObject ?: return@mapNotNull null
            val ticks = ch.long("StartPositionTicks") ?: return@mapNotNull null
            MediaChapter(
                name = ch.str("Name"),
                startMs = (ticks / 10_000L).coerceAtLeast(0L),
                markerType = ch.str("MarkerType").takeIf { it.isNotBlank() },
                imageTag = ch.str("ImageTag").takeIf { it.isNotBlank() },
            )
        }.orEmpty()
        val trickplay = parseTrickplay(o["Trickplay"] as? JsonObject)
        val userData = o["UserData"] as? JsonObject
        val status = o.str("Status").takeIf { it.isNotBlank() }
        val endYear = o.str("EndDate").takeIf { it.length >= 4 }?.take(4)?.toIntOrNull()?.takeIf { it > 0 }
        val itemType = o.str("Type").toItemType()
        val seriesId = o.str("SeriesId").takeIf { it.isNotBlank() }
        val seasonId = o.str("SeasonId").takeIf { it.isNotBlank() }
            ?: if (itemType == ItemType.EPISODE) o.str("ParentId").takeIf { it.isNotBlank() } else null
        return LibraryItem(
            id = o.str("Id"),
            name = o.str("Name"),
            type = itemType,
            year = o.int("ProductionYear")?.takeIf { it > 0 },
            overview = o.str("Overview").takeIf { it.isNotBlank() },
            runTicks = (o.long("RunTimeTicks") ?: o.long("RunTicks"))?.takeIf { it > 0 },
            imageTag = primaryImageUrl(o, maxWidth = imageMaxWidth),
            parentIndexNumber = o.int("ParentIndexNumber")?.takeIf { it >= 0 },
            indexNumber = o.int("IndexNumber")?.takeIf { it >= 0 },
            userDataPlayed = userData?.bool("Played") ?: false,
            lastPlayedMs = userData?.str("LastPlayedDate")?.takeIf { it.isNotBlank() }?.let {
                runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
            },
            userDataFavorite = userData?.bool("IsFavorite") ?: false,
            unplayedItemCount = userData?.int("UnplayedItemCount")?.takeIf { it > 0 },
            playbackPositionTicks = userData?.long("PlaybackPositionTicks")?.takeIf { it > 0 },
            seriesName = o.str("SeriesName").takeIf { it.isNotBlank() },
            status = status,
            endYear = endYear,
            officialRating = o.str("OfficialRating").takeIf { it.isNotBlank() },
            resolution = badges.resolution,
            videoRange = badges.videoRange,
            dvProfile = badges.dvProfile,
            audioSummary = badges.audioSummary,
            studios = studios,
            people = people,
            castMembers = castMembers,
            mediaVersions = parseMediaVersions(o),
            backdropUrl = backdropImageUrl(o),
            logoUrl = logoImageUrl(o),
            genres = genres,
            communityRating = communityRating,
            imdbId = imdbId,
            tmdbId = tmdbId,
            tvdbId = tvdbId,
            remoteTrailerUrl = remoteTrailerUrl,
            seriesId = seriesId,
            seasonId = seasonId,
            criticRating = criticRating,
            chapters = chapters,
            doubanId = doubanId,
            trickplay = trickplay,
            originalTitle = o.str("OriginalTitle").takeIf { it.isNotBlank() },
            seasonName = o.str("SeasonName").takeIf { it.isNotBlank() },
        )
    }

    private fun parseTrickplay(root: JsonObject?): Map<String, TrickplayInfo> {
        if (root == null || root.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, TrickplayInfo>()
        for ((mediaSourceId, variantsElem) in root) {
            val variants = variantsElem as? JsonObject ?: continue
            val picked = variants.entries.mapNotNull { (_, infoElem) ->
                val info = infoElem as? JsonObject ?: return@mapNotNull null
                val width = info.int("Width")?.takeIf { it > 0 } ?: return@mapNotNull null
                val height = info.int("Height")?.takeIf { it > 0 } ?: return@mapNotNull null
                val tileWidth = info.int("TileWidth")?.takeIf { it > 0 } ?: return@mapNotNull null
                val tileHeight = info.int("TileHeight")?.takeIf { it > 0 } ?: return@mapNotNull null
                val count = info.int("ThumbnailCount")?.takeIf { it > 0 } ?: return@mapNotNull null
                val intervalMs = info.int("Interval")?.takeIf { it > 0 } ?: 10_000
                TrickplayInfo(width, height, tileWidth, tileHeight, count, intervalMs)
            }.minByOrNull { kotlin.math.abs(it.width - 320) }
            if (picked != null) {
                result[mediaSourceId] = picked
            }
        }
        return result
    }

    fun mapPersonInfo(o: JsonObject): PersonServerInfo? {
        val id = o.str("Id").takeIf { it.isNotBlank() } ?: return null
        val name = o.str("Name").takeIf { it.isNotBlank() } ?: return null
        val locations = (o["ProductionLocations"] as? JsonArray)
            ?.asSequence()
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
            ?.firstOrNull()
        return PersonServerInfo(
            id = id,
            name = name,
            overview = o.str("Overview").takeIf { it.isNotBlank() },
            birthDate = o.str("PremiereDate").takeIf { it.isNotBlank() }?.take(10),
            deathDate = o.str("EndDate").takeIf { it.isNotBlank() }?.take(10),
            birthPlace = locations,
            imageUrl = primaryImageUrl(o, maxWidth = 400),
        )
    }

    /** 高清横幅背景图 URL（优先 BackdropImageTags，其次父级 Backdrop，再回退 Thumb 横图，maxWidth=1920）。 */
    private fun backdropImageUrl(o: JsonObject): String? {
        val id = o.str("Id").takeIf { it.isNotBlank() } ?: return null
        val ownTag = (o["BackdropImageTags"] as? JsonArray)
            ?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }?.takeIf { it.isNotBlank() }
        if (ownTag != null) {
            return "$apiBase/Items/$id/Images/Backdrop/0?${imageAuth}tag=$ownTag&maxWidth=1920&quality=85"
        }
        val parentId = o.str("ParentBackdropItemId").takeIf { it.isNotBlank() }
        val parentTag = (o["ParentBackdropImageTags"] as? JsonArray)
            ?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }?.takeIf { it.isNotBlank() }
        if (parentId != null && parentTag != null) {
            return "$apiBase/Items/$parentId/Images/Backdrop/0?${imageAuth}tag=$parentTag&maxWidth=1920&quality=85"
        }
        val ownThumb = (o["ImageTags"] as? JsonObject)?.str("Thumb")?.takeIf { it.isNotBlank() }
        if (ownThumb != null) {
            return buildImageUrl(id, "Thumb", ownThumb, maxWidth = 640)
        }
        val parentThumbId = o.str("ParentThumbItemId").takeIf { it.isNotBlank() }
        val parentThumbTag = o.str("ParentThumbImageTag").takeIf { it.isNotBlank() }
        if (parentThumbId != null && parentThumbTag != null) {
            return buildImageUrl(parentThumbId, "Thumb", parentThumbTag, maxWidth = 640)
        }
        return null
    }

    /** 透明 ClearLogo URL（优先自身 ImageTags.Logo，其次父级 ParentLogoImageTag，maxWidth=600）。 */
    private fun logoImageUrl(o: JsonObject): String? {
        val id = o.str("Id").takeIf { it.isNotBlank() } ?: return null
        val ownLogo = (o["ImageTags"] as? JsonObject)?.str("Logo")?.takeIf { it.isNotBlank() }
        if (ownLogo != null) {
            return "$apiBase/Items/$id/Images/Logo?${imageAuth}tag=$ownLogo&maxWidth=600"
        }
        val parentId = o.str("ParentLogoItemId").takeIf { it.isNotBlank() }
        val parentLogo = o.str("ParentLogoImageTag").takeIf { it.isNotBlank() }
        if (parentId != null && parentLogo != null) {
            return "$apiBase/Items/$parentId/Images/Logo?${imageAuth}tag=$parentLogo&maxWidth=600"
        }
        return null
    }

    private fun parseMediaVersions(o: JsonObject): List<MediaVersion> {
        val itemId = o.str("Id").takeIf { it.isNotBlank() } ?: return emptyList()
        val sources = o["MediaSources"] as? JsonArray ?: return emptyList()
        return sources.mapNotNull { elem ->
            val src = elem as? JsonObject ?: return@mapNotNull null
            val srcId = src.str("Id").ifBlank { itemId }
            val streams = (src["MediaStreams"] as? JsonArray).orEmpty()
            var videoParsed = false
            var res: String? = null
            var vCodec: String? = null
            var vRange: String? = null
            var vDvProfile: String? = null
            var vFrameRate: Float? = null
            val audioCodecs = mutableListOf<String>()
            val audioTracks = mutableListOf<MediaAudioTrack>()
            var audioOrder = 0
            var maxAudioCh: Int? = null
            var bestAudioSummary: String? = null
            var bestAudioRank = -1
            val extSubs = mutableListOf<ExternalSubtitle>()
            for (se in streams) {
                val s = se as? JsonObject ?: continue
                when (s.str("Type")) {
                    "Video" -> if (!videoParsed) {
                        videoParsed = true
                        res = resolution(s)
                        vCodec = s.str("Codec").takeIf { it.isNotBlank() }?.uppercase()
                        vRange = parseVideoDynamicRange(s)
                        vDvProfile = parseVideoDvProfile(s)
                        vFrameRate = (s.float("RealFrameRate") ?: s.float("AverageFrameRate"))
                            ?.takeIf { it.isFinite() && it in 10f..240f }
                    }
                    "Audio" -> {
                        val (codecLabel, codecRank) = parseAudioCodecProfile(s)
                        if (codecLabel != null && codecLabel !in audioCodecs) {
                            audioCodecs += codecLabel
                        }
                        val (chCount, chLabel) = parseAudioChannelProfile(s)
                        if (chCount != null && (maxAudioCh == null || chCount > maxAudioCh)) {
                            maxAudioCh = chCount
                        }
                        audioTracks += MediaAudioTrack(
                            streamIndex = s.int("Index") ?: audioOrder,
                            audioOrderIndex = audioOrder,
                            language = s.str("Language").takeIf { it.isNotBlank() && !it.equals("und", true) },
                            title = s.str("Title").takeIf { it.isNotBlank() } ?: s.str("DisplayTitle").takeIf { it.isNotBlank() },
                            codec = codecLabel,
                            channelLayout = chLabel,
                            channels = chCount,
                            isDefault = s.bool("IsDefault"),
                        )
                        audioOrder += 1
                        val rank = codecRank * 100 + (chCount ?: 0)
                        if (rank > bestAudioRank) {
                            val summary = listOfNotNull(codecLabel, chLabel).joinToString(" ").takeIf { it.isNotBlank() }
                            if (summary != null) {
                                bestAudioRank = rank
                                bestAudioSummary = summary
                            }
                        }
                    }
                    "Subtitle" -> {
                        val isExternal = s.bool("IsExternal")
                        val idx = s.int("Index") ?: continue
                        if (isExternal) {
                            val codec = s.str("Codec").lowercase().ifBlank { "srt" }
                            val delivery = s.str("DeliveryUrl").takeIf { it.isNotBlank() }
                            val subUrl = when {
                                delivery != null && delivery.startsWith("http", ignoreCase = true) -> delivery
                                delivery != null -> "$base$delivery"
                                else -> buildString {
                                    append("$apiBase/Videos/$itemId/$srcId/Subtitles/$idx/Stream.$codec")
                                    token?.takeIf { it.isNotBlank() }?.let { append("?api_key=").append(it) }
                                }
                            }
                            val lang = s.str("Language").takeIf { it.isNotBlank() && it != "und" }
                            val title = s.str("DisplayTitle").ifBlank {
                                s.str("Title").ifBlank { lang ?: "外挂字幕 $idx" }
                            }
                            extSubs += ExternalSubtitle(idx, lang, title, codec, subUrl)
                        }
                    }
                }
            }
            val resolvedDvProfile = vDvProfile ?: parseDvProfileFromText(src.str("Name"))
            val resolvedRange = vRange
                ?: inferVideoRangeFromText(src.str("Name"))
                ?: if (resolvedDvProfile != null) "DV" else null
            MediaVersion(
                id = srcId,
                name = src.str("Name").ifBlank { res ?: "默认版本" },
                container = src.str("Container").takeIf { it.isNotBlank() },
                bitrate = src.long("Bitrate")?.takeIf { it > 0 },
                sizeBytes = src.long("Size")?.takeIf { it > 0 },
                resolution = res,
                videoCodec = vCodec,
                externalSubtitles = extSubs,
                videoRange = resolvedRange,
                dvProfile = resolvedDvProfile,
                audioCodecs = audioCodecs,
                maxAudioChannels = maxAudioCh,
                audioSummary = bestAudioSummary,
                audioTracks = audioTracks,
                videoFrameRate = vFrameRate,
            )
        }
    }

    private data class ParsedMediaBadges(
        val resolution: String?,
        val videoRange: String?,
        val dvProfile: String?,
        val audioSummary: String?,
    )

    private fun parseVideoDvProfile(s: JsonObject): String? {
        val compat = s.int("DvBlSignalCompatibilityId")?.takeIf { it in 1..9 }
        s.int("DvProfile")?.takeIf { it in 1..20 }?.let { profile ->
            return if (compat != null) "$profile.$compat" else "$profile"
        }
        parseDvProfileFromText(s.str("VideoDoViTitle"), assumeDolbyVisionContext = true)?.let { return it }
        val streamIsDv = hasDolbyVisionToken("${s.str("VideoRange")} ${s.str("VideoRangeType")}".uppercase())
        for (field in listOf("DisplayTitle", "Title", "CodecTag")) {
            parseDvProfileFromText(s.str(field), assumeDolbyVisionContext = streamIsDv)?.let { return it }
        }
        return null
    }

    private fun parseVideoDynamicRange(s: JsonObject): String? {
        val raw = listOf(
            s.str("VideoRange"),
            s.str("VideoRangeType"),
            s.str("VideoDoViTitle"),
            s.str("Title"),
            s.str("DisplayTitle"),
        ).joinToString(" ").uppercase()
        return inferVideoRangeFromText(raw)
    }

    private fun inferVideoRangeFromText(rawText: String): String? {
        val vr = rawText.uppercase()
        val hasDv = hasDolbyVisionToken(vr)
        val hasHdr10Plus = "HDR10+" in vr || "HDR10PLUS" in vr
        val hasHdr10 = "HDR10" in vr
        val hasHlg = "HLG" in vr
        val hasHdr = hasHdr10Plus || hasHdr10 || hasHlg || "HDR" in vr
        return when {
            hasDv && hasHdr -> "DV+HDR10"
            hasDv -> "DV"
            hasHdr10Plus -> "HDR10+"
            hasHdr10 -> "HDR10"
            hasHlg -> "HLG"
            hasHdr -> "HDR"
            "SDR" in vr -> "SDR"
            else -> null
        }
    }

    private fun parseAudioCodecProfile(s: JsonObject): Pair<String?, Int> {
        val rawCodec = s.str("Codec").lowercase()
        val meta = "${s.str("Profile")} ${s.str("Title")} ${s.str("DisplayTitle")}".lowercase()
        val hasAtmos = "atmos" in meta || "joc" in meta
        return when {
            "truehd" in rawCodec && hasAtmos -> "TrueHD Atmos" to 90
            "truehd" in rawCodec -> "TrueHD" to 85
            ("dts" in rawCodec) && ("dts:x" in meta || "dtsx" in meta) -> "DTS:X" to 84
            ("dts" in rawCodec) && ("ma" in meta || "hd" in meta) -> "DTS-HD MA" to 80
            "flac" in rawCodec -> "FLAC" to 75
            "pcm" in rawCodec || "lpcm" in rawCodec -> "PCM" to 74
            ("eac3" in rawCodec || "ddp" in rawCodec || "ec-3" in rawCodec) && hasAtmos -> "DD+ Atmos" to 68
            "dts" in rawCodec -> "DTS" to 65
            "eac3" in rawCodec || "ddp" in rawCodec || "ec-3" in rawCodec -> "DD+" to 60
            "ac3" in rawCodec || "ac-3" in rawCodec -> "DD" to 50
            "opus" in rawCodec -> "Opus" to 45
            "aac" in rawCodec || "mp4a" in rawCodec -> "AAC" to 40
            rawCodec.isNotBlank() -> rawCodec.uppercase() to 30
            else -> null to 0
        }
    }

    private fun parseAudioChannelProfile(s: JsonObject): Pair<Int?, String?> {
        val rawLayout = s.str("ChannelLayout").trim()
        val meta = "$rawLayout ${s.str("DisplayTitle")} ${s.str("Title")}"
        val ch = s.int("Channels") ?: when {
            "7.2" in meta || "7.1" in meta -> 8
            "5.1" in meta -> 6
            "2.0" in meta || "stereo" in meta.lowercase() -> 2
            "1.0" in meta || "mono" in meta.lowercase() -> 1
            else -> null
        }
        val label = when {
            "7.2" in meta -> "7.2"
            rawLayout.equals("stereo", ignoreCase = true) -> "2.0"
            rawLayout.equals("mono", ignoreCase = true) -> "1.0"
            rawLayout.isNotBlank() -> rawLayout
            ch == 8 -> "7.1"
            ch == 6 -> "5.1"
            ch == 2 -> "2.0"
            ch == 1 -> "1.0"
            ch != null && ch > 0 -> "$ch.0"
            else -> null
        }
        return ch to label
    }

    private fun parseMediaBadges(o: JsonObject): ParsedMediaBadges {
        val sources = o["MediaSources"] as? JsonArray ?: return ParsedMediaBadges(null, null, null, null)
        val first = sources.firstOrNull() as? JsonObject ?: return ParsedMediaBadges(null, null, null, null)
        val streams = first["MediaStreams"] as? JsonArray ?: return ParsedMediaBadges(null, null, null, null)
        var videoParsed = false
        var res: String? = null
        var range: String? = null
        var dvProfile: String? = null
        var audio: String? = null
        for (elem in streams) {
            val s = elem as? JsonObject ?: continue
            when (s.str("Type")) {
                "Video" -> if (!videoParsed) {
                    videoParsed = true
                    res = resolution(s)
                    range = parseVideoDynamicRange(s)
                    dvProfile = parseVideoDvProfile(s)
                }
                "Audio" -> if (audio == null) {
                    val rawCodec = s.str("Codec").lowercase()
                    val codec = when {
                        "truehd" in rawCodec -> "TrueHD"
                        "eac3" in rawCodec || "ddp" in rawCodec -> "DD+"
                        "ac3" in rawCodec -> "DD"
                        "dts" in rawCodec -> "DTS"
                        "flac" in rawCodec -> "FLAC"
                        "aac" in rawCodec -> "AAC"
                        rawCodec.isNotBlank() -> rawCodec.uppercase()
                        else -> null
                    }
                    val layout = s.str("ChannelLayout").takeIf { it.isNotBlank() }
                        ?: s.int("Channels")?.let { ch ->
                            when (ch) {
                                8 -> "7.1"
                                6 -> "5.1"
                                2 -> "2.0"
                                1 -> "1.0"
                                else -> "$ch.0"
                            }
                        }
                    audio = listOfNotNull(codec, layout).joinToString(" | ").takeIf { it.isNotBlank() }
                }
            }
        }
        val resolvedDvProfile = dvProfile ?: parseDvProfileFromText(first.str("Name"))
        val resolvedRange = range ?: if (resolvedDvProfile != null) "DV" else null
        return ParsedMediaBadges(res, resolvedRange, resolvedDvProfile, audio)
    }

    private fun resolution(stream: JsonObject): String? {
        val w = stream.int("Width") ?: 0
        return when {
            w >= 3600 -> "4K"
            w >= 1800 -> "1080p"
            w >= 1100 -> "720p"
            w > 0 -> "${stream.int("Height") ?: w}p"
            else -> null
        }
    }

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()

    private fun JsonObject.float(key: String): Float? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()

    private fun JsonObject.bool(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: false

    private fun String.toItemType() = when (this) {
        "Movie" -> ItemType.MOVIE
        "Episode" -> ItemType.EPISODE
        "Season" -> ItemType.SEASON
        "Series" -> ItemType.SERIES
        "Audio", "MusicAlbum" -> ItemType.MUSIC
        else -> ItemType.OTHER
    }
}

internal fun JsonObject.str(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull ?: ""

internal fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

internal fun ItemType.apiName() = when (this) {
    ItemType.MOVIE -> "Movie"
    ItemType.EPISODE -> "Episode"
    ItemType.SEASON -> "Season"
    ItemType.SERIES -> "Series"
    ItemType.MUSIC -> "MusicAlbum"
    ItemType.OTHER -> "Movie"
}
