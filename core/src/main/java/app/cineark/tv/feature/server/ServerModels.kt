package app.cineark.tv.feature.server

import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.metadata.CastMember
import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/** 一个已配置/已发现的媒体服务器。 */
@Immutable
data class MediaServer(
    val id: String,
    val name: String,
    val baseUrl: String,
    val type: ServerType,
    val accessToken: String? = null,
    val userId: String? = null,
    val username: String? = null,
    val avatarUrl: String? = null,
    val defaultAvatarUrl: String? = null,
    val avatarOverride: AccountAvatar? = null,
    val routes: List<ServerRoute> = emptyList(),
    val selectedRouteUrl: String? = null,
    val defaultBaseUrl: String = baseUrl,
    val physicalServerId: String = "",
    val allowInsecureHttp: Boolean = false,
)

/** 从服务器同步的账号资料（User.Name / ServerName / PrimaryImageTag）。 */
@Immutable
data class RemoteAccountProfile(
    val username: String? = null,
    val serverName: String? = null,
    val avatarTag: String? = null,
)

/** 媒体库视图入口（Emby/Jellyfin /Users/{uid}/Views）。 */
@Immutable
@Serializable
data class MediaLibraryView(
    val id: String,
    val name: String,
    val collectionType: String? = null,
    val imageUrl: String? = null,
)

/** 首页按媒体库分类拉取的横向栏目（如 动画电影 / 华语电影 / 国产剧 / 日番...）。 */
@Immutable
@Serializable
data class HomeLibrarySection(
    val view: MediaLibraryView,
    val items: List<LibraryItem>,
)

/** 服务端外挂字幕轨道（来自 MediaSources[].MediaStreams[Type=Subtitle, IsExternal=true]）。 */
@Immutable
@Serializable
data class ExternalSubtitle(
    val index: Int,
    val language: String? = null,
    val title: String,
    val codec: String = "srt",
    val url: String,
)

/** 同一片源的音轨摘要（来自 MediaSources[].MediaStreams[Type=Audio]）。 */
@Immutable
@Serializable
data class MediaAudioTrack(
    val streamIndex: Int,
    val audioOrderIndex: Int,
    val language: String? = null,
    val title: String? = null,
    val codec: String? = null,
    val channelLayout: String? = null,
    val channels: Int? = null,
    val isDefault: Boolean = false,
    val isForced: Boolean = false,
    val sampleRate: Int? = null,
    val bitrate: Long? = null,
)

/** 同一片源的字幕轨道摘要（内封 + 外挂，供详情页片源与轨道信息展示）。 */
@Immutable
@Serializable
data class MediaSubtitleTrack(
    val streamIndex: Int,
    val language: String? = null,
    val title: String? = null,
    val codec: String? = null,
    val isExternal: Boolean = false,
    val isDefault: Boolean = false,
    val isForced: Boolean = false,
)

/** 同一影视条目的多片源/码率源（对齐 Emby/Jellyfin MediaSourceInfo，供「选择片源」面板与详情展示）。 */
@Immutable
@Serializable
data class MediaVersion(
    val id: String,
    val name: String,
    val container: String? = null,
    val bitrate: Long? = null,
    val sizeBytes: Long? = null,
    val resolution: String? = null,
    val videoCodec: String? = null,
    val externalSubtitles: List<ExternalSubtitle> = emptyList(),
    val videoRange: String? = null,
    val dvProfile: String? = null,
    val audioCodecs: List<String> = emptyList(),
    val maxAudioChannels: Int? = null,
    val audioSummary: String? = null,
    val audioTracks: List<MediaAudioTrack> = emptyList(),
    val videoFrameRate: Float? = null,
    val fileName: String? = null,
    val filePath: String? = null,
    val videoWidth: Int? = null,
    val videoHeight: Int? = null,
    val videoProfile: String? = null,
    val videoLevel: String? = null,
    val videoBitDepth: Int? = null,
    val videoBitrate: Long? = null,
    val videoColorSpace: String? = null,
    val subtitleTracks: List<MediaSubtitleTrack> = emptyList(),
)

/** 媒体章节 / 服务端标记（Emby MarkerType 或 MKV/MP4 内嵌章节）。 */
@Immutable
@Serializable
data class MediaChapter(
    val name: String = "",
    val startMs: Long = 0L,
    val markerType: String? = null,
    val imageTag: String? = null,
    val chapterIndex: Int? = null,
)

/** Jellyfin 10.9+ Trickplay 雪碧图预览规格。 */
@Immutable
@Serializable
data class TrickplayInfo(
    val width: Int,
    val height: Int,
    val tileWidth: Int,
    val tileHeight: Int,
    val thumbnailCount: Int,
    val intervalMs: Int,
)

/** 库条目（电影/剧集/混合），对齐 Jellyfin BaseItemDto 子集。 */
@Immutable
@Serializable
data class LibraryItem(
    val id: String,
    val name: String,
    val type: ItemType,
    val year: Int? = null,
    val overview: String? = null,
    val runTicks: Long? = null,          // Jellyfin 100ns ticks
    val imageTag: String? = null,
    val parentIndexNumber: Int? = null,  // 剧集季
    val indexNumber: Int? = null,        // 剧集集
    val userDataPlayed: Boolean = false, // Jellyfin/Emby UserData.Played
    val userDataFavorite: Boolean = false, // Jellyfin/Emby UserData.IsFavorite
    val unplayedItemCount: Int? = null,  // 剧集/合集未看集数（UserData.UnplayedItemCount）
    val playbackPositionTicks: Long? = null, // 续播位置（100ns ticks）
    val seriesName: String? = null,      // 剧集所属系列名（继续观看 S1:E1 展示）
    val status: String? = null,          // 剧集状态（Continuing / Ended）
    val endYear: Int? = null,            // 剧集完结年份（EndDate 年份）
    val officialRating: String? = null,  // 分级（如 PG / TV-MA / R）
    val resolution: String? = null,      // 分辨率徽章（4K / 1080p / 720p）
    val videoRange: String? = null,      // 动态范围徽章（DV / HDR / SDR）
    val dvProfile: String? = null,       // 杜比视界 Profile（如 7.6 / 8.1 / 5）
    val audioSummary: String? = null,    // 音频胶囊（如 TrueHD | 7.1 / DD+ | 5.1）
    val studios: List<String> = emptyList(),
    val people: List<String> = emptyList(),
    val castMembers: List<CastMember> = emptyList(),
    val mediaVersions: List<MediaVersion> = emptyList(),
    val backdropUrl: String? = null,     // 高清横幅背景图（Hero / 详情页 Backdrop，maxWidth=1920）
    val logoUrl: String? = null,         // 透明片名 ClearLogo
    val genres: List<String> = emptyList(), // 类型标签（如 剧情 / 动作冒险）
    val communityRating: Double? = null, // 服务器评分（如 TMDB 7.6）
    val imdbId: String? = null,          // ProviderIds.Imdb（如 tt123456）
    val tmdbId: String? = null,          // ProviderIds.Tmdb
    val tvdbId: String? = null,          // ProviderIds.Tvdb
    val remoteTrailerUrl: String? = null, // RemoteTrailers[0].Url
    val seriesId: String? = null,        // 剧集所属 SeriesId（单集/季反查同季选集）
    val seasonId: String? = null,        // 单集所属 SeasonId（直接拉取同季选集）
    val criticRating: Int? = null,       // 影评人评分百分比（Emby/Jellyfin CriticRating，1..100）
    val chapters: List<MediaChapter> = emptyList(), // 章节与服务端 MarkerType 标记
    val doubanId: String? = null,        // ProviderIds.Douban / DoubanId
    val trickplay: Map<String, TrickplayInfo> = emptyMap(), // Jellyfin Trickplay 缩略图规格（按 mediaSourceId）
    val originalTitle: String? = null,   // 服务端 OriginalTitle（电影/剧集原片名）
    val seasonName: String? = null,      // 服务端 SeasonName（单集所属季名，如「游郭篇」「第二季」）
    val lastPlayedMs: Long? = null,      // UserData.LastPlayedDate，跨服排序使用 UTC 时间
    val isFolder: Boolean = false,       // 服务端 IsFolder 标记（合集/播放列表/文件夹下钻用）
    val serverItemType: String? = null,  // 服务端原始 Type（如 BoxSet / Playlist / Folder）
    val dateCreatedMs: Long? = null,    // 播放列表在本地按添加日期排序
) {
    /** 是否属于可点击下钻浏览子条目的容器（合集 / 播放列表 / 文件夹），不包含剧集与单季。 */
    fun isBrowsableContainer(): Boolean {
        if (type == ItemType.MOVIE || type == ItemType.EPISODE || type == ItemType.SERIES || type == ItemType.SEASON) {
            return false
        }
        val raw = serverItemType?.trim()?.lowercase().orEmpty()
        if (raw in BROWSABLE_CONTAINER_SERVER_TYPES) return true
        return isFolder && type == ItemType.OTHER
    }

    /** 卡片下方主标题：单集优先展示所属剧集名。 */
    fun cardTitleText(): String =
        if (type == ItemType.EPISODE && !seriesName.isNullOrBlank()) seriesName else name

    /** 卡片下方副标题：剧集显示年份区间（如 2024 - 现在），单集显示 S1:E1 - 集名（自动剥离原始文件名与压制噪点），电影显示年份。 */
    fun cardSubtitleText(): String? {
        if (type == ItemType.EPISODE) {
            val se = buildString {
                parentIndexNumber?.let { append("S$it:") }
                indexNumber?.let { append("E$it") }
            }
            val cleanTitle = distinctEpisodeTitle()
            val cnEpisodeOnly = name.trim().takeIf { CN_EPISODE_ONLY_REGEX.matches(it) }
            val displayTitle = cleanTitle ?: cnEpisodeOnly
            return when {
                se.isNotBlank() && !displayTitle.isNullOrBlank() -> "$se - $displayTitle"
                se.isNotBlank() -> se
                !displayTitle.isNullOrBlank() -> displayTitle
                else -> year?.toString()
            }
        }
        if (type == ItemType.SEASON) return name
        if (isBrowsableContainer()) {
            return when (serverItemType?.trim()?.lowercase()) {
                "boxset" -> year?.let { "$it · 合集" } ?: "合集"
                "playlist", "playlistsfolder", "manualplaylistsfolder" -> "播放列表"
                "folder", "collectionfolder", "userview" -> "文件夹"
                else -> year?.toString() ?: "合集"
            }
        }
        val y = year ?: return null
        if (type == ItemType.SERIES) {
            if (status.equals("Continuing", ignoreCase = true)) return "$y - 现在"
            if (endYear != null && endYear > y) return "$y - $endYear"
        }
        return y.toString()
    }

    /**
     * 提取不与集号/剧名重复的有效分集副标题：
     * - 当公益服单集 Name 仅为「第 34 集」「第34话」「Episode 34」「EP34」「S01E34」「34」或「剧名 S01E34」等纯集号占位时返回 null，
     *   避免与「第 N 集」前缀重复拼出「第 1 季 · 第 34 集 · 第 34 集」。
     * - 若 Name 为「剧名 S01E34 气球」或「第 34 集 气球」等带真实分集名的格式，剥离前导剧名与集号后保留「气球」。
     */
    fun distinctEpisodeTitle(): String? {
        var candidate = stripEpisodeReleaseNoise(name.trim())
        if (candidate.isEmpty()) return null
        val epNum = indexNumber ?: return candidate
        val series = seriesName?.trim().orEmpty()
        if (series.isNotEmpty() && candidate.startsWith(series, ignoreCase = true) && candidate.length > series.length) {
            val rest = candidate.substring(series.length).trimStart(' ', '\t', '·', '-', '—', '_', ':', '：', '.')
            if (rest.isNotEmpty()) candidate = rest
        }
        if (isGenericEpisodeNumberLabel(candidate, epNum, parentIndexNumber)) return null
        val stripped = stripLeadingEpisodeCode(candidate, epNum, parentIndexNumber)
        if (stripped != candidate) {
            val cleaned = stripEpisodeReleaseNoise(stripped)
            return cleaned.takeIf { it.isNotEmpty() && !isGenericEpisodeNumberLabel(it, epNum, parentIndexNumber) }
        }
        val cleaned = stripEpisodeReleaseNoise(candidate)
        return cleaned.takeIf { it.isNotEmpty() && !isGenericEpisodeNumberLabel(it, epNum, parentIndexNumber) }
    }

    /** 详情页单集顶部眉标（如「第 1 季 · 第 34 集」或「第 1 季 · 第 58 集 · 西都」），自动跳过重复的纯集号标题。 */
    fun formatEpisodeEyebrowText(): String? = buildList {
        parentIndexNumber?.let { add("第 $it 季") }
        indexNumber?.let { add("第 $it 集") }
        distinctEpisodeTitle()?.let(::add)
    }.joinToString(" · ").takeIf { it.isNotBlank() }

    companion object {
        private val BROWSABLE_CONTAINER_SERVER_TYPES = setOf(
            "boxset",
            "playlist",
            "folder",
            "collectionfolder",
            "userview",
            "playlistsfolder",
            "manualplaylistsfolder",
        )
        private val CN_EPISODE_ONLY_REGEX = Regex("""^第\s*0*(\d+)\s*[集话話期回幕章]$""")
        private val EN_EPISODE_ONLY_REGEX = Regex("""^(?:ep?|episode)\s*[.#-]?\s*0*(\d+)$""", RegexOption.IGNORE_CASE)
        private val SE_CODE_ONLY_REGEX = Regex("""^s0*(\d+)\s*[:._-]?\s*e0*(\d+)$""", RegexOption.IGNORE_CASE)
        private val PURE_NUM_ONLY_REGEX = Regex("""^#?\s*0*(\d+)$""")
        private val CN_EPISODE_PREFIX_REGEX = Regex("""^第\s*0*(\d+)\s*[集话話期回幕章][\s·:：._—-]+(.+)$""")
        private val SE_CODE_PREFIX_REGEX = Regex("""^s0*(\d+)\s*[:._-]?\s*e0*(\d+)[\s·:：._—-]+(.+)$""", RegexOption.IGNORE_CASE)
        private val EN_EPISODE_PREFIX_REGEX = Regex("""^(?:ep?|episode)\s*[.#-]?\s*0*(\d+)[\s·:：._—-]+(.+)$""", RegexOption.IGNORE_CASE)
        private val VIDEO_FILE_EXT_REGEX = Regex("""\.(?:mkv|mp4|ts|avi|mov|m2ts|rmvb|webm|strm|iso)$""", RegexOption.IGNORE_CASE)
        private val RELEASE_NOISE_TAG_REGEX = Regex(
            """(?i)(?:^|[\s._\-\[\(（【])(?:2160p|1080[pi]|720p|480p|4k|uhd|hdr10\+?|hdr|dovi|dolby[.\s]?vision|web[.\-\s]?dl|webrip|blu[.\-\s]?ray|bdrip|remux|hdtv|hevc|[hx]\.?26[45]|av1|aac\d*(?:\.\d)?|eac3|ac3|ddp\d*(?:\.\d)?|dts(?:-?hd)?|truehd|atmos|flac|10bit|8bit|60fps)(?:$|[\s._\-\]\)）】])""",
        )

        private fun stripEpisodeReleaseNoise(raw: String): String {
            var text = VIDEO_FILE_EXT_REGEX.replace(raw.trim(), "").trim()
            val noiseMatch = RELEASE_NOISE_TAG_REGEX.find(text)
            if (noiseMatch != null) {
                text = text.substring(0, noiseMatch.range.first)
            }
            return text.trim(' ', '\t', '·', '-', '—', '_', ':', '：', '.', '[', ']', '(', ')', '（', '）', '【', '】')
        }

        private fun isGenericEpisodeNumberLabel(text: String, epNum: Int, seasonNum: Int?): Boolean {
            CN_EPISODE_ONLY_REGEX.matchEntire(text)?.let {
                return it.groupValues[1].toIntOrNull() == epNum
            }
            EN_EPISODE_ONLY_REGEX.matchEntire(text)?.let {
                return it.groupValues[1].toIntOrNull() == epNum
            }
            SE_CODE_ONLY_REGEX.matchEntire(text)?.let {
                val s = it.groupValues[1].toIntOrNull()
                val e = it.groupValues[2].toIntOrNull()
                return (seasonNum == null || s == seasonNum) && e == epNum
            }
            PURE_NUM_ONLY_REGEX.matchEntire(text)?.let {
                return it.groupValues[1].toIntOrNull() == epNum
            }
            return false
        }

        private fun stripLeadingEpisodeCode(text: String, epNum: Int, seasonNum: Int?): String {
            CN_EPISODE_PREFIX_REGEX.matchEntire(text)?.let {
                if (it.groupValues[1].toIntOrNull() == epNum) return it.groupValues[2].trim()
            }
            SE_CODE_PREFIX_REGEX.matchEntire(text)?.let {
                val s = it.groupValues[1].toIntOrNull()
                val e = it.groupValues[2].toIntOrNull()
                if ((seasonNum == null || s == seasonNum) && e == epNum) return it.groupValues[3].trim()
            }
            EN_EPISODE_PREFIX_REGEX.matchEntire(text)?.let {
                if (it.groupValues[1].toIntOrNull() == epNum) return it.groupValues[2].trim()
            }
            return text
        }
    }
}

/** 服务端人物详情（GET /Users/{uid}/Items/{personId}）。 */
@Immutable
data class PersonServerInfo(
    val id: String,
    val name: String,
    val overview: String? = null,
    val birthDate: String? = null,
    val deathDate: String? = null,
    val birthPlace: String? = null,
    val imageUrl: String? = null,
)

@Serializable
enum class ItemType { MOVIE, EPISODE, SEASON, SERIES, MUSIC, OTHER }

/** 分页媒体库响应（含服务端真实总数 TotalRecordCount，用于滚动分页加载全部媒体）。 */
@Immutable
data class LibraryPage(
    val items: List<LibraryItem>,
    val totalCount: Int,
)

/** 播放源（解析后的流地址，含可选版本 ID 与外挂字幕列表）。 */
@Immutable
data class PlaySource(
    val itemId: String,
    val streamUrl: String,
    val container: String,
    val directPlay: Boolean,
    val transcodeReasons: List<String> = emptyList(),
    val mediaSourceId: String? = null,
    val externalSubtitles: List<ExternalSubtitle> = emptyList(),
    val playSessionId: String? = null,
    val requestHeaders: Map<String, String> = emptyMap(),
    val requiredHttpHeaders: Map<String, String> = emptyMap(),
    val serverOriginUrl: String? = null,
    val serverAuthHeaders: Map<String, String> = emptyMap(),
    val allowInsecureHttp: Boolean = false,
)

fun MediaServer.cacheScope(): String {
    val identity = listOf(id, type.name, userId, baseUrl, accessToken).joinToString("|") { "${it?.length}:$it" }
    return java.util.UUID.nameUUIDFromBytes(identity.toByteArray()).toString()
}
