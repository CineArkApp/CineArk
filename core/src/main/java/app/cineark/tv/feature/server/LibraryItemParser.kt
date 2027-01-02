package app.cineark.tv.feature.server

import app.cineark.tv.core.data.net.execute
import app.cineark.tv.core.model.formatVideoResolutionBadge
import app.cineark.tv.core.model.normalizeDvProfile
import app.cineark.tv.core.model.parseDvProfileFromText
import app.cineark.tv.core.model.parseEmbyDvSubType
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
                chapterIndex = ch.int("ChapterIndex")?.takeIf { it >= 0 },
            )
        }.orEmpty()
        val trickplay = parseTrickplay(o["Trickplay"] as? JsonObject)
        val userData = o["UserData"] as? JsonObject
        val status = o.str("Status").takeIf { it.isNotBlank() }
        val endYear = o.str("EndDate").takeIf { it.length >= 4 }?.take(4)?.toIntOrNull()?.takeIf { it > 0 }
        val rawServerType = o.str("Type").takeIf { it.isNotBlank() }
        val itemType = rawServerType.orEmpty().toItemType()
        val isFolder = o.bool("IsFolder")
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
            dateCreatedMs = o.str("DateCreated").takeIf { it.isNotBlank() }?.let {
                runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
            },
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
            isFolder = isFolder,
            serverItemType = rawServerType,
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

    private fun extractTitleHints(o: JsonObject): List<String> =
        listOf(o.str("Name"), o.str("OriginalTitle"), o.str("SeriesName"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun parseMediaVersions(o: JsonObject): List<MediaVersion> {
        val itemId = o.str("Id").takeIf { it.isNotBlank() } ?: return emptyList()
        val sources = o["MediaSources"] as? JsonArray ?: return emptyList()
        val titleHints = extractTitleHints(o)
        val itemYear = o.int("ProductionYear")?.takeIf { it > 0 }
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
            var vWidth: Int? = null
            var vHeight: Int? = null
            var vProfile: String? = null
            var vLevel: String? = null
            var vBitDepth: Int? = null
            var vBitrate: Long? = null
            var vColorSpace: String? = null
            val audioCodecs = mutableListOf<String>()
            val audioTracks = mutableListOf<MediaAudioTrack>()
            var audioOrder = 0
            var maxAudioCh: Int? = null
            var bestAudioSummary: String? = null
            var bestAudioRank = -1
            val extSubs = mutableListOf<ExternalSubtitle>()
            val subtitleTracks = mutableListOf<MediaSubtitleTrack>()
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
                        vWidth = s.int("Width")?.takeIf { it > 0 }
                        vHeight = s.int("Height")?.takeIf { it > 0 }
                        vProfile = s.str("Profile").trim().takeIf { it.isNotEmpty() }
                        vLevel = formatVideoCodecLevel(vCodec, s.str("Level").trim())
                        vBitDepth = s.int("BitDepth")?.takeIf { it > 0 }
                        vBitrate = (s.long("BitRate") ?: s.long("Bitrate"))?.takeIf { it > 0 }
                        vColorSpace = parseVideoColorSpaceLabel(s)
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
                            isForced = s.bool("IsForced"),
                            sampleRate = s.int("SampleRate")?.takeIf { it > 0 },
                            bitrate = (s.long("BitRate") ?: s.long("Bitrate"))?.takeIf { it > 0 },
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
                        val isExt = s.bool("IsExternal")
                        val subLang = s.str("Language").takeIf { it.isNotBlank() && !it.equals("und", true) }
                        val subCodec = s.str("Codec").trim().takeIf { it.isNotEmpty() }?.uppercase()
                        val subTitle = s.str("Title").trim().takeIf { it.isNotEmpty() }
                            ?: s.str("DisplayTitle").trim().takeIf { it.isNotEmpty() }
                        subtitleTracks += MediaSubtitleTrack(
                            streamIndex = s.int("Index") ?: subtitleTracks.size,
                            language = subLang,
                            title = subTitle,
                            codec = subCodec,
                            isExternal = isExt,
                            isDefault = s.bool("IsDefault"),
                            isForced = s.bool("IsForced"),
                        )
                        parseExternalSubtitleStream(
                            stream = s,
                            itemId = itemId,
                            srcId = srcId,
                            baseUrl = base,
                            apiRoot = apiBase,
                            encodedToken = encodedToken,
                        )?.let { extSubs += it }
                    }
                }
            }
            val rawName = src.str("Name")
            val rawPath = src.str("Path").trim().takeIf { it.isNotEmpty() }
            val fileNameFromPath = extractFileNameFromPath(src.str("Path"))
            val nameHint = extractVersionMetadataHint(rawName, titleHints, itemYear)
            val pathHint = extractVersionMetadataHint(fileNameFromPath, titleHints, itemYear)
            val resolvedRes = res
                ?: parseResolutionFromText(nameHint)
                ?: parseResolutionFromText(pathHint)
            val resolvedVideoCodec = vCodec
                ?: parseVideoCodecFromText(nameHint)
                ?: parseVideoCodecFromText(pathHint)
            val fallbackAudio = if (bestAudioSummary == null && audioTracks.isEmpty()) {
                pickBestParsedAudio(parseAudioFromText(nameHint), parseAudioFromText(pathHint))
            } else null
            if (fallbackAudio != null) {
                if (audioCodecs.isEmpty()) audioCodecs += fallbackAudio.codec
                if (maxAudioCh == null) maxAudioCh = fallbackAudio.channels
                bestAudioSummary = fallbackAudio.summary
            }
            val resolvedDvProfile = vDvProfile
                ?: parseDvProfileFromText(nameHint)
                ?: parseDvProfileFromText(pathHint)
            val resolvedRange = resolveSourceRange(vRange, nameHint.orEmpty(), pathHint, resolvedDvProfile)
            MediaVersion(
                id = srcId,
                name = rawName.ifBlank { resolvedRes ?: "默认片源" },
                container = src.str("Container").takeIf { it.isNotBlank() },
                bitrate = (src.long("Bitrate") ?: src.long("BitRate"))?.takeIf { it > 0 },
                sizeBytes = src.long("Size")?.takeIf { it > 0 },
                resolution = resolvedRes,
                videoCodec = resolvedVideoCodec,
                externalSubtitles = extSubs,
                videoRange = resolvedRange,
                dvProfile = resolvedDvProfile,
                audioCodecs = audioCodecs,
                maxAudioChannels = maxAudioCh,
                audioSummary = bestAudioSummary,
                audioTracks = audioTracks,
                videoFrameRate = vFrameRate,
                fileName = fileNameFromPath ?: rawName.trim().takeIf { it.isNotEmpty() },
                filePath = rawPath,
                videoWidth = vWidth,
                videoHeight = vHeight,
                videoProfile = vProfile,
                videoLevel = vLevel,
                videoBitDepth = vBitDepth,
                videoBitrate = vBitrate,
                videoColorSpace = vColorSpace,
                subtitleTracks = subtitleTracks,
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
        val compat = (s.int("DvBlSignalCompatibilityId") ?: s.int("DolbyVisionBlSignalCompatibilityId"))
            ?.takeIf { it in 1..9 }
        val profile = normalizeDvProfile(s.str("DvProfile").ifBlank { s.str("DolbyVisionProfile") })
        if (profile != null && compat != null) return "${profile.substringBefore('.')}.$compat"
        if (profile != null && '.' in profile) return profile
        val extendedType = s.str("ExtendedVideoType")
        val extendedSubType = s.str("ExtendedVideoSubType").ifBlank { s.str("ExtendedVideoSubtype") }
        val subType = parseEmbyDvSubType(extendedSubType)
        // 只允许同一主 Profile 的更精确字段补全，避免冲突的标签把 P5 改成 HDR10 兼容流。
        val major = profile ?: subType?.substringBefore('.')
        if (subType != null && '.' in subType && subType.substringBefore('.') == major) return subType
        val streamIsDv = major != null || hasDolbyVisionToken(
            "${s.str("VideoRange")} ${s.str("VideoRangeType")} $extendedType $extendedSubType".uppercase(),
        )
        val extendedSubTypeDesc = s.str("ExtendedVideoSubTypeDescription")
            .ifBlank { s.str("ExtendedVideoSubtypeDescription") }
        var best = major
        val dvTitle = s.str("VideoDoViTitle")
        for (text in listOf(dvTitle, extendedSubTypeDesc, s.str("DisplayTitle"), s.str("Title"), s.str("CodecTag"))) {
            val candidate = parseDvProfileFromText(text, assumeDolbyVisionContext = streamIsDv || text == dvTitle) ?: continue
            if (best != null && candidate.substringBefore('.') != best) continue
            if ('.' in candidate) return candidate
            best = candidate
        }
        return best
    }

    private fun parseVideoColorSpaceLabel(s: JsonObject): String? {
        val primaries = s.str("ColorPrimaries").trim().lowercase()
        val space = s.str("ColorSpace").trim().lowercase()
        val transfer = s.str("ColorTransfer").trim().lowercase()
        val gamut = when {
            primaries.startsWith("bt2020") || space.startsWith("bt2020") -> "BT.2020"
            primaries.startsWith("bt709") || space.startsWith("bt709") -> "BT.709"
            primaries.contains("p3") || space.contains("p3") -> "Display P3"
            primaries.isNotEmpty() -> primaries.uppercase()
            else -> null
        }
        val eotf = when (transfer) {
            "smpte2084" -> "PQ"
            "arib-std-b67" -> "HLG"
            "bt709" -> null
            else -> null
        }
        return listOfNotNull(gamut, eotf).joinToString(" · ").takeIf { it.isNotBlank() }
    }

    private fun formatVideoCodecLevel(codec: String?, rawLevel: String): String? {
        if (rawLevel.isEmpty() || rawLevel == "0" || rawLevel.startsWith("-")) return null
        val num = rawLevel.toDoubleOrNull() ?: return "L$rawLevel"
        if (num <= 0.0) return null
        val isHevc = codec?.contains("HEVC", ignoreCase = true) == true || codec?.contains("H265", ignoreCase = true) == true
        return when {
            '.' in rawLevel -> "L$rawLevel"
            isHevc && num >= 30.0 -> {
                val major = (num.toInt() / 30)
                val minor = ((num.toInt() % 30) / 3)
                "L$major.$minor"
            }
            num >= 10.0 && num < 100.0 -> {
                val major = num.toInt() / 10
                val minor = num.toInt() % 10
                "L$major.$minor"
            }
            else -> "L${num.toInt()}"
        }
    }

    private fun parseVideoDynamicRange(s: JsonObject): String? {
        val raw = listOf(
            s.str("VideoRange"),
            s.str("VideoRangeType"),
            s.str("VideoDoViTitle"),
            s.str("ExtendedVideoType"),
            s.str("ExtendedVideoSubType").ifBlank { s.str("ExtendedVideoSubtype") },
            s.str("ExtendedVideoSubTypeDescription").ifBlank { s.str("ExtendedVideoSubtypeDescription") },
            s.str("Title"),
            s.str("DisplayTitle"),
        ).joinToString(" ").uppercase()
        val inferred = inferVideoRangeFromText(raw)
        if (inferred != "DV") return inferred
        // 服务端未下发具体 DV Profile 时，依据物理传输特性区分 HDR10 / HLG 基础层（不臆测 P7/P8 版本号）。
        val transfer = s.str("ColorTransfer").trim().lowercase()
        val primaries = s.str("ColorPrimaries").trim().lowercase()
        val bt2020Compatible = primaries.isEmpty() || primaries.startsWith("bt2020")
        return when {
            transfer == "arib-std-b67" && bt2020Compatible -> "DV+HLG"
            transfer == "smpte2084" && bt2020Compatible -> "DV+HDR10"
            else -> inferred
        }
    }

    private fun extractFileNameFromPath(rawPath: String): String? {
        val trimmed = rawPath.trim()
        if (trimmed.isEmpty()) return null
        val isHttpUrl = trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        val cleaned = if (isHttpUrl) trimmed.substringBefore('?').substringBefore('#') else trimmed
        if (cleaned.endsWith('/') || cleaned.endsWith('\\')) return null
        val leaf = cleaned.substringAfterLast('/').substringAfterLast('\\')
        val decoded = if (isHttpUrl) decodePercentEscapes(leaf) else leaf
        return decoded.takeIf { it.isNotBlank() }
    }

    private fun resolveSourceRange(streamRange: String?, name: String, fileName: String?, profile: String?): String? {
        val range = streamRange ?: inferVideoRangeFromText(name) ?: fileName?.let { inferVideoRangeFromText(it) }
        return if (profile == null) range else inferVideoRangeFromText(range.orEmpty(), profile)
    }

    private fun resolveDtsProfile(rawCodec: String, s: JsonObject): Pair<String, Int> {
        val profile = s.str("Profile").lowercase()
        val meta = "$rawCodec $profile ${s.str("Title")} ${s.str("DisplayTitle")}".lowercase()
        return when {
            DTS_X_REGEX.containsMatchIn(meta) -> "DTS:X" to 84
            DTS_HD_MA_REGEX.containsMatchIn(meta) || profile == "ma" -> "DTS-HD MA" to 80
            DTS_HD_HRA_REGEX.containsMatchIn(meta) || profile == "hra" -> "DTS-HD HRA" to 78
            DTS_HD_REGEX.containsMatchIn(meta) -> "DTS-HD" to 78
            DTS_EXPRESS_REGEX.containsMatchIn(meta) -> "DTS Express" to 60
            else -> "DTS" to 65
        }
    }

    private fun parseAudioCodecProfile(s: JsonObject): Pair<String?, Int> {
        val rawCodec = s.str("Codec").lowercase()
        val meta = "${s.str("Profile")} ${s.str("Title")} ${s.str("DisplayTitle")}".lowercase()
        val hasAtmos = "atmos" in meta || "joc" in meta
        return when {
            "truehd" in rawCodec && hasAtmos -> "TrueHD Atmos" to 90
            "truehd" in rawCodec -> "TrueHD" to 85
            "dts" in rawCodec -> resolveDtsProfile(rawCodec, s)
            "flac" in rawCodec -> "FLAC" to 75
            "pcm" in rawCodec || "lpcm" in rawCodec -> "PCM" to 74
            ("eac3" in rawCodec || "ddp" in rawCodec || "ec-3" in rawCodec) && hasAtmos -> "DD+ Atmos" to 68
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
        val cleanedLayout = rawLayout
            .replace(Regex("""\s*\((side|back|rear|default)\)""", RegexOption.IGNORE_CASE), "")
            .trim()
        val meta = "$cleanedLayout ${s.str("DisplayTitle")} ${s.str("Title")}"
        val ch = s.int("Channels") ?: when {
            "7.2" in meta || "7.1" in meta -> 8
            "5.1" in meta -> 6
            "2.0" in meta || "stereo" in meta.lowercase() -> 2
            "1.0" in meta || "mono" in meta.lowercase() -> 1
            else -> null
        }
        val label = when {
            "7.2" in meta -> "7.2"
            cleanedLayout.equals("stereo", ignoreCase = true) -> "2.0"
            cleanedLayout.equals("mono", ignoreCase = true) -> "1.0"
            cleanedLayout.isNotBlank() -> cleanedLayout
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
        val streams = (first["MediaStreams"] as? JsonArray).orEmpty()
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
                        "dts" in rawCodec -> when (val dts = resolveDtsProfile(rawCodec, s).first) {
                            "DTS:X" -> "DTS:X"
                            "DTS-HD MA", "DTS-HD HRA", "DTS-HD" -> "DTS-HD"
                            else -> dts
                        }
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
        val titleHints = extractTitleHints(o)
        val itemYear = o.int("ProductionYear")?.takeIf { it > 0 }
        val firstFileName = extractFileNameFromPath(first.str("Path"))
        val nameHint = extractVersionMetadataHint(first.str("Name"), titleHints, itemYear)
        val pathHint = extractVersionMetadataHint(firstFileName, titleHints, itemYear)
        val resolvedRes = res
            ?: parseResolutionFromText(nameHint)
            ?: parseResolutionFromText(pathHint)
        val resolvedAudio = audio
            ?: pickBestParsedAudio(parseAudioFromText(nameHint), parseAudioFromText(pathHint))?.badgeSummary
        val resolvedDvProfile = dvProfile
            ?: parseDvProfileFromText(nameHint)
            ?: parseDvProfileFromText(pathHint)
        val resolvedRange = resolveSourceRange(range, nameHint.orEmpty(), pathHint, resolvedDvProfile)
        return ParsedMediaBadges(resolvedRes, resolvedRange, resolvedDvProfile, resolvedAudio)
    }

    private fun resolution(stream: JsonObject): String? =
        formatVideoResolutionBadge(
            width = stream.int("Width") ?: 0,
            height = stream.int("Height") ?: 0,
            fallbackToRawHeight = true,
        )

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

    private companion object {
        val DTS_X_REGEX = Regex("""\bdts[:\-_\s]?x\b|\bdtsx\b|\bdts[.\-_]?uhd\b""")
        val DTS_HD_MA_REGEX = Regex("""\bdts[.\-_\s]?hd[.\-_\s]?ma\b|\bdts[.\-_\s]?ma\b|\bmaster\s+audio\b""")
        val DTS_HD_HRA_REGEX = Regex("""\bdts[.\-_\s]?hd[.\-_\s]?hra\b|\bdts[.\-_\s]?hra\b""")
        val DTS_HD_REGEX = Regex("""\bdts[.\-_\s]?hd\b|\bdtshd\b""")
        val DTS_EXPRESS_REGEX = Regex("""\bdts[.\-_\s]?express\b|\bdts[.\-_\s]?lbr\b|\bdtse\b""")
    }
}

internal fun parseExternalSubtitleStream(
    stream: JsonObject,
    itemId: String,
    srcId: String,
    baseUrl: String,
    apiRoot: String,
    encodedToken: String?,
): ExternalSubtitle? {
    if (!stream.str("Type").equals("Subtitle", ignoreCase = true)) return null
    val isExternal = (stream["IsExternal"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() == true
    if (!isExternal) return null
    val idx = stream.int("Index") ?: return null
    val codec = stream.str("Codec").lowercase().ifBlank { "srt" }
    val delivery = stream.str("DeliveryUrl").takeIf { it.isNotBlank() }
    val subUrl = when {
        delivery != null && MediaBrowserAuthPolicy.isHttpUrl(delivery) ->
            MediaBrowserAuthPolicy.normalizeStreamUrl(delivery)
        delivery != null ->
            MediaBrowserAuthPolicy.resolveRelativeStreamUrl(baseUrl, delivery, token = null)
        else -> buildString {
            append("$apiRoot/Videos/$itemId/$srcId/Subtitles/$idx/Stream.$codec")
            if (!encodedToken.isNullOrBlank()) append("?api_key=").append(encodedToken)
        }
    }
    val lang = stream.str("Language").takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
    val title = stream.str("DisplayTitle").ifBlank {
        stream.str("Title").ifBlank { lang ?: "外挂字幕 $idx" }
    }
    return ExternalSubtitle(idx, lang, title, codec, subUrl)
}

internal fun parseExternalSubtitlesFromMediaSource(
    source: JsonObject,
    itemId: String,
    srcId: String,
    baseUrl: String,
    apiRoot: String,
    token: String?,
): List<ExternalSubtitle> {
    val streams = source["MediaStreams"] as? JsonArray ?: return emptyList()
    val encodedTok = token?.takeIf { it.isNotBlank() }?.let { java.net.URLEncoder.encode(it, "UTF-8") }
    return streams.mapNotNull { elem ->
        (elem as? JsonObject)?.let { s ->
            parseExternalSubtitleStream(
                stream = s,
                itemId = itemId,
                srcId = srcId,
                baseUrl = baseUrl,
                apiRoot = apiRoot,
                encodedToken = encodedTok,
            )
        }
    }
}

fun JsonObject.str(key: String): String =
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
