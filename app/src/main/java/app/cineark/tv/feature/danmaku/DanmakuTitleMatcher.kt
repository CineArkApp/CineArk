package app.cineark.tv.feature.danmaku

internal object DanmakuTitleMatcher {
    internal const val MIN_ANIME_MATCH_SCORE = 25
    private val VARIANT_PENALTY_TOKENS = listOf("中配", "粤配", "英配", "预告", "花絮", "特辑", "PV", "CM", "总集篇", "reaction")
    internal val SPINOFF_PENALTY_TOKENS = listOf(
        "剧场版", "劇場版", "电影版", "電影版", "OVA", "OAD", "番外", "特别篇", "特別篇",
        "真人版", "动态漫", "動態漫", "小剧场", "小劇場", "迷你剧场",
    )

    internal fun normalizeTitleForCompare(raw: String): String = DanmakuTitleNormalizer.normalizeTitleForCompare(raw)
    internal fun extractSeasonSubtitle(baseTitle: String, seasonName: String?): String? =
        DanmakuTitleNormalizer.extractSeasonSubtitle(baseTitle, seasonName)
    internal fun parseChineseNumber(raw: String): Int? = DanmakuTitleNormalizer.parseChineseNumber(raw)
    internal fun buildSeasonQueryVariants(rawKeyword: String, seasonNumber: Int?, seasonName: String? = null): List<String> =
        DanmakuTitleNormalizer.buildSeasonQueryVariants(rawKeyword, seasonNumber, seasonName)
    internal fun buildOnlineQueryPlan(
        keyword: String,
        originalTitle: String? = null,
        seasonNumber: Int? = null,
        seasonName: String? = null,
    ): List<String> = DanmakuTitleNormalizer.buildOnlineQueryPlan(keyword, originalTitle, seasonNumber, seasonName)
    internal fun normalizeCustomApiRoot(raw: String): String = DanmakuTitleNormalizer.normalizeCustomApiRoot(raw)
    internal fun stripPlatformSourceTags(title: String): String = DanmakuTitleNormalizer.stripPlatformSourceTags(title)
    internal fun cleanSearchKeyword(raw: String): String = DanmakuTitleNormalizer.cleanSearchKeyword(raw)
    internal fun extractYear(title: String): Int? = DanmakuTitleNormalizer.extractYear(title)
    internal fun extractSeasonNumber(title: String, baseTitleHint: String? = null): Int? =
        DanmakuTitleNormalizer.extractSeasonNumber(title, baseTitleHint)
    internal fun isPromoExtraEpisode(title: String): Boolean = DanmakuTitleNormalizer.isPromoExtraEpisode(title)
    internal fun isSpecialOrExtraEpisode(title: String): Boolean = DanmakuTitleNormalizer.isSpecialOrExtraEpisode(title)
    internal fun extractExplicitEpisodeNumber(title: String): Int? = DanmakuTitleNormalizer.extractExplicitEpisodeNumber(title)
    internal fun extractEpisodeNumber(title: String): Int? = DanmakuTitleNormalizer.extractEpisodeNumber(title)
    internal fun extractSpecialEpisodeNumber(title: String): Int? = DanmakuTitleNormalizer.extractSpecialEpisodeNumber(title)

    /**
     * 严格选集：过滤 SP/OVA/预告/总集篇/小数半集，优先精确集号匹配；
     * 禁止越界或未命中时回退到 `episodes.firstOrNull()` 或盲目数组下标。
     */
    internal fun pickDandanV2Episode(
        episodes: List<DanmakuRepository.DandanV2Episode>,
        episode: Int,
        seasonNumber: Int? = null,
        isMovie: Boolean = false,
        isStandaloneSpecialAnime: Boolean = false,
    ): DanmakuRepository.DandanV2Episode? {
        if (episodes.isEmpty() || episode < 0) return null
        if (seasonNumber == 0) {
            val specials = if (isStandaloneSpecialAnime) {
                episodes.filterNot { isPromoExtraEpisode(it.episodeTitle) }
            } else {
                episodes.filter { isSpecialOrExtraEpisode(it.episodeTitle) && !isPromoExtraEpisode(it.episodeTitle) }
            }
            if (specials.isEmpty()) return null
            specials.firstOrNull { extractSpecialEpisodeNumber(it.episodeTitle) == episode }?.let { return it }
            if (episode == 1 && specials.size == 1 && extractExplicitEpisodeNumber(specials[0].episodeTitle) == null) return specials[0]
            return null
        }

        val regularEpisodes = episodes.filterNot { isSpecialOrExtraEpisode(it.episodeTitle) }
        if (regularEpisodes.isEmpty()) return null
        val annotated = regularEpisodes.map { ep -> ep to extractEpisodeNumber(ep.episodeTitle) }
        annotated.firstOrNull { (_, num) -> num == episode }?.let { (ep, _) -> return ep }

        if (episode == 1 && regularEpisodes.size == 1) {
            if (isMovie) {
                if (extractExplicitEpisodeNumber(regularEpisodes[0].episodeTitle) == null) return regularEpisodes[0]
            } else if (annotated[0].second == null) {
                return regularEpisodes[0]
            }
        }
        if (isMovie && episode == 1 && regularEpisodes.size in 2..3 &&
            regularEpisodes.all { extractExplicitEpisodeNumber(it.episodeTitle) == null }
        ) {
            val nonVariant = regularEpisodes.filter { ep -> VARIANT_PENALTY_TOKENS.none { ep.episodeTitle.contains(it, ignoreCase = true) } }
            return nonVariant.firstOrNull { "正片" in it.episodeTitle } ?: nonVariant.firstOrNull() ?: regularEpisodes.first()
        }
        if (isMovie) return null

        val numbered = annotated.mapNotNull { (ep, num) -> num?.let { ep to it } }
        if (numbered.isEmpty()) return if (episode in 1..regularEpisodes.size) regularEpisodes[episode - 1] else null

        if (seasonNumber != null && seasonNumber > 1 && numbered.size == regularEpisodes.size) {
            val sorted = numbered.sortedBy { it.second }
            val minNum = sorted.first().second
            val isContiguous = sorted.zipWithNext().all { (a, b) -> b.second == a.second + 1 }
            if (minNum >= 6 && isContiguous && episode in 1..sorted.size) return sorted[episode - 1].first
        }
        return null
    }

    internal fun pickBestV3AnimeMatch(
        matches: List<DanmakuRepository.AnimeMatch>,
        keyword: String,
        episode: Int,
        seasonNumber: Int? = null,
        releaseYear: Int? = null,
        isMovie: Boolean? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ): DanmakuRepository.AnimeMatch? {
        if (matches.isEmpty()) return null
        return matches
            .filter { it.animeName.isNotBlank() }
            .mapNotNull { m ->
                if (m.episodeCount > 0 && episode > m.episodeCount) return@mapNotNull null
                val score = scoreDanmakuTitle(
                    query = keyword, candidateTitle = m.animeName,
                    seasonNumber = seasonNumber, releaseYear = releaseYear, isMovie = isMovie,
                    candidateEpisodeCount = m.episodeCount.takeIf { it > 0 },
                    originalTitle = originalTitle, seasonName = seasonName,
                )
                if (score < MIN_ANIME_MATCH_SCORE) null else (m to score)
            }
            .maxByOrNull { (_, score) -> score }
            ?.first
    }

    internal fun scoreDanmakuTitle(query: String, candidateTitle: String): Int =
        scoreDanmakuTitle(query, candidateTitle, null, null, "", "", null, null, null, null)

    internal fun scoreDanmakuTitle(
        query: String,
        candidateTitle: String,
        seasonNumber: Int? = null,
        releaseYear: Int? = null,
        candidateType: String = "",
        candidateTypeDescription: String = "",
        isMovie: Boolean? = null,
        candidateEpisodeCount: Int? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ): Int {
        val primaryScore = scoreDanmakuTitleSingle(
            query, candidateTitle, seasonNumber, releaseYear, candidateType,
            candidateTypeDescription, isMovie, candidateEpisodeCount, seasonName,
        )
        val orig = originalTitle?.trim().orEmpty()
        if (orig.isEmpty() || normalizeTitleForCompare(orig) == normalizeTitleForCompare(query)) return primaryScore
        val origScore = scoreDanmakuTitleSingle(
            orig, candidateTitle, seasonNumber, releaseYear, candidateType,
            candidateTypeDescription, isMovie, candidateEpisodeCount, seasonName,
        )
        return maxOf(primaryScore, origScore)
    }

    private fun scoreDanmakuTitleSingle(
        query: String,
        candidateTitle: String,
        seasonNumber: Int?,
        releaseYear: Int?,
        candidateType: String,
        candidateTypeDescription: String,
        isMovie: Boolean?,
        candidateEpisodeCount: Int?,
        seasonName: String?,
    ): Int {
        val candYear = extractYear(candidateTitle)
        val cleanedCandidate = stripPlatformSourceTags(candidateTitle).ifBlank { candidateTitle }
        val noise = DanmakuTitleNormalizer.TITLE_NOISE_REGEX
        val nq = query.lowercase().replace(noise, "")
        val nt = cleanedCandidate.lowercase().replace(noise, "")
        if (nq.isEmpty() || nt.isEmpty()) return -100

        val baseQuery = cleanSearchKeyword(query)
        val candSeason = extractSeasonNumber(cleanedCandidate, baseTitleHint = baseQuery)
        val baseCandRaw = cleanSearchKeyword(cleanedCandidate).let { cleaned ->
            if (candSeason != null && baseQuery.isNotEmpty() && cleaned.length > baseQuery.length &&
                cleaned.startsWith(baseQuery, ignoreCase = true)
            ) {
                val tail = cleaned.substring(baseQuery.length)
                if (DanmakuTitleNormalizer.TRAILING_ROMAN_SEASON_REGEX.matches(tail) ||
                    DanmakuTitleNormalizer.TRAILING_ARABIC_SEASON_REGEX.matches(tail)
                ) baseQuery else cleaned
            } else cleaned
        }
        val nbq = baseQuery.lowercase().replace(noise, "")
        val nbt = baseCandRaw.lowercase().replace(noise, "")

        var score = when {
            nt == nq -> 100
            nbq.isNotEmpty() && nbt == nbq -> 85
            nt.startsWith(nq) -> 55 - minOf((nt.length - nq.length) * 3, 25)
            nbq.length >= 2 && nbt.startsWith(nbq) -> 45 - minOf((nbt.length - nbq.length) * 3, 20)
            nq.length >= 2 && nq.startsWith(nt) -> {
                val remainder = nq.removePrefix(nt)
                when {
                    remainder.all { it.isDigit() } -> -40
                    nt.length >= 2 && nt.length * 2 >= nq.length -> 20
                    else -> -20
                }
            }
            nq.length >= 2 && nt.contains(nq) -> 25 - minOf((nt.length - nq.length) * 2, 20)
            else -> -60
        }

        val seasonSub = extractSeasonSubtitle(baseQuery, seasonName)
        val normSubParts = seasonSub?.split('/', '／')?.map { it.lowercase().replace(noise, "") }?.filter { it.length >= 2 }.orEmpty()
        val candMatchesSeasonSub = normSubParts.any { part -> nt.contains(part) }

        val querySeason = seasonNumber ?: extractSeasonNumber(query)
        val queryHasFinal = DanmakuTitleNormalizer.FINAL_SEASON_REGEX.containsMatchIn(query) ||
            (!seasonName.isNullOrBlank() && DanmakuTitleNormalizer.FINAL_SEASON_REGEX.containsMatchIn(seasonName))
        val candHasFinal = DanmakuTitleNormalizer.FINAL_SEASON_REGEX.containsMatchIn(cleanedCandidate)
        when {
            querySeason != null && querySeason > 1 -> when {
                candMatchesSeasonSub -> score += 35
                candSeason == querySeason -> score += 30
                candSeason != null && candSeason != querySeason -> score -= 110
                candSeason == null && nbt == nbq && !candHasFinal -> score -= 110
                normSubParts.isNotEmpty() -> score -= 60
            }
            querySeason == 1 -> when {
                candMatchesSeasonSub -> score += 35
                candSeason == 1 -> score += 20
                candSeason != null && candSeason > 1 -> score -= 110
                candHasFinal && !queryHasFinal -> score -= 85
                candSeason == null -> score += 10
            }
            querySeason == 0 -> {
                if (candMatchesSeasonSub) score += 20
                if (candidateType.equals("ova", ignoreCase = true) ||
                    candidateType.equals("tvspecial", ignoreCase = true) ||
                    SPINOFF_PENALTY_TOKENS.any { candidateTitle.contains(it, ignoreCase = true) }
                ) score += 25
            }
            else -> {
                if (candMatchesSeasonSub) score += 35
                if (candSeason != null && candSeason > 1) score -= 110
                if (candHasFinal && !queryHasFinal) score -= 85
            }
        }

        for (tok in VARIANT_PENALTY_TOKENS) {
            if (cleanedCandidate.contains(tok, ignoreCase = true) && !query.contains(tok, ignoreCase = true)) score -= 40
        }
        if (isMovie != true && querySeason != 0) {
            for (tok in SPINOFF_PENALTY_TOKENS) {
                if (cleanedCandidate.contains(tok, ignoreCase = true) && !query.contains(tok, ignoreCase = true)) score -= 45
            }
        }

        val normType = candidateType.trim().lowercase()
        val descMovie = candidateTypeDescription.contains("电影") || candidateTypeDescription.contains("剧场版") ||
            candidateTypeDescription.contains("movie", ignoreCase = true) || candidateTypeDescription.contains("film", ignoreCase = true)
        val descSeries = candidateTypeDescription.contains("TV", ignoreCase = true) || candidateTypeDescription.contains("电视剧") ||
            candidateTypeDescription.contains("网剧") || candidateTypeDescription.contains("番剧") ||
            candidateTypeDescription.contains("动漫") || candidateTypeDescription.contains("剧集") ||
            candidateTypeDescription.contains("动画") || candidateTypeDescription.contains("series", ignoreCase = true) ||
            candidateTypeDescription.contains("drama", ignoreCase = true) || candidateTypeDescription.contains("anime", ignoreCase = true)
        val isMovieType = normType == "movie" || normType == "film" || descMovie
        val isSeriesType = normType == "tvseries" || normType == "web" || normType == "tv" ||
            normType == "series" || normType == "drama" || normType == "anime" || descSeries
        when (isMovie) {
            true -> {
                if (isMovieType || cleanedCandidate.contains("剧场版") || cleanedCandidate.contains("电影版")) score += 25
                if (isSeriesType) score -= 45
                if (candidateEpisodeCount != null) when { candidateEpisodeCount >= 4 -> score -= 105; candidateEpisodeCount == 3 -> score -= 20 }
            }
            false -> {
                if (querySeason != 0 && isMovieType) score -= 105
                else if (isSeriesType) score += 10
            }
            null -> if (querySeason != null && querySeason >= 1 &&
                (normType == "movie" || normType == "film" || normType == "ova" || normType == "musicvideo")
            ) score -= 45
        }

        if (releaseYear != null && candYear != null) {
            val diff = kotlin.math.abs(candYear - releaseYear)
            when { diff <= 1 -> score += 15; isMovie == true && diff >= 5 -> score -= 110; diff >= 3 -> score -= 35 }
        }
        return score
    }
}
