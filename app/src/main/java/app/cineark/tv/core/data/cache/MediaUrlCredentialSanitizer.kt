package app.cineark.tv.core.data.cache

import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.LibraryItem
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 磁盘缓存 URL 凭据清洗与按需回填工具：
 * - 落盘前剥离 `api_key`、`token`、`x-emby-token` 等敏感查询参数，避免令牌明文写入磁盘快照。
 * - 读取时仅针对 Emby 同源的 `/Images/`、`/Subtitles/`、`/Videos/` 路径动态回填当前令牌。
 */
object MediaUrlCredentialSanitizer {
    private val SENSITIVE_QUERY_KEYS = setOf("api_key", "token", "x-emby-token")

    fun stripSensitiveQueryParams(url: String?): String? {
        if (url.isNullOrBlank()) return url
        val parsed = url.trim().toHttpUrlOrNull() ?: return url
        val hasSensitive = (0 until parsed.querySize).any { i ->
            parsed.queryParameterName(i).lowercase() in SENSITIVE_QUERY_KEYS
        }
        if (!hasSensitive) return url.trim().replace(Regex("^(?i)(https?)://")) {
            it.groupValues[1].lowercase() + "://"
        }
        val builder = parsed.newBuilder()
        val namesToRemove = LinkedHashSet<String>()
        for (i in 0 until parsed.querySize) {
            val name = parsed.queryParameterName(i)
            if (name.lowercase() in SENSITIVE_QUERY_KEYS) {
                namesToRemove += name
            }
        }
        namesToRemove.forEach { builder.removeAllQueryParameters(it) }
        return builder.build().toString()
    }

    fun attachEmbyApiKey(
        url: String?,
        baseUrl: String?,
        accessToken: String?,
        isEmby: Boolean,
    ): String? {
        if (!isEmby || url.isNullOrBlank() || baseUrl.isNullOrBlank() || accessToken.isNullOrBlank()) {
            return url
        }
        val u = url.trim().toHttpUrlOrNull() ?: return url
        val b = baseUrl.trim().toHttpUrlOrNull() ?: return url
        val sameOrigin = u.scheme == b.scheme && u.host == b.host && u.port == b.port
        if (!sameOrigin) return url
        val lowerPath = u.encodedPath.lowercase()
        val isMediaAssetPath = "/images/" in lowerPath || "/subtitles/" in lowerPath || "/videos/" in lowerPath
        if (!isMediaAssetPath) return url
        if (!u.queryParameter("api_key").isNullOrBlank()) return url
        return u.newBuilder().addQueryParameter("api_key", accessToken).build().toString()
    }
}

internal fun LibraryItem.sanitizedForDisk(): LibraryItem = copy(
    imageTag = MediaUrlCredentialSanitizer.stripSensitiveQueryParams(imageTag),
    backdropUrl = MediaUrlCredentialSanitizer.stripSensitiveQueryParams(backdropUrl),
    logoUrl = MediaUrlCredentialSanitizer.stripSensitiveQueryParams(logoUrl),
    castMembers = if (castMembers.isEmpty()) castMembers else castMembers.map { member ->
        member.copy(profileUrl = MediaUrlCredentialSanitizer.stripSensitiveQueryParams(member.profileUrl))
    },
    mediaVersions = if (mediaVersions.isEmpty()) mediaVersions else mediaVersions.map { ver ->
        if (ver.externalSubtitles.isEmpty()) ver else ver.copy(
            externalSubtitles = ver.externalSubtitles.map { sub ->
                sub.copy(url = MediaUrlCredentialSanitizer.stripSensitiveQueryParams(sub.url) ?: sub.url)
            },
        )
    },
)

internal fun LibraryItem.hydratedForServer(
    baseUrl: String?,
    accessToken: String?,
    isEmby: Boolean,
): LibraryItem {
    if (!isEmby || baseUrl.isNullOrBlank() || accessToken.isNullOrBlank()) return this
    return copy(
        imageTag = MediaUrlCredentialSanitizer.attachEmbyApiKey(imageTag, baseUrl, accessToken, true),
        backdropUrl = MediaUrlCredentialSanitizer.attachEmbyApiKey(backdropUrl, baseUrl, accessToken, true),
        logoUrl = MediaUrlCredentialSanitizer.attachEmbyApiKey(logoUrl, baseUrl, accessToken, true),
        castMembers = if (castMembers.isEmpty()) castMembers else castMembers.map { member ->
            member.copy(
                profileUrl = MediaUrlCredentialSanitizer.attachEmbyApiKey(member.profileUrl, baseUrl, accessToken, true),
            )
        },
        mediaVersions = if (mediaVersions.isEmpty()) mediaVersions else mediaVersions.map { ver ->
            if (ver.externalSubtitles.isEmpty()) ver else ver.copy(
                externalSubtitles = ver.externalSubtitles.map { sub ->
                    sub.copy(
                        url = MediaUrlCredentialSanitizer.attachEmbyApiKey(sub.url, baseUrl, accessToken, true) ?: sub.url,
                    )
                },
            )
        },
    )
}

internal fun CachedHome.sanitizedForDisk(): CachedHome = copy(
    items = items.map { it.sanitizedForDisk() },
    resumeItems = resumeItems.map { it.sanitizedForDisk() },
    libraryViews = libraryViews.map { view ->
        view.copy(imageUrl = MediaUrlCredentialSanitizer.stripSensitiveQueryParams(view.imageUrl))
    },
    librarySections = librarySections.map { sec ->
        HomeLibrarySection(
            view = sec.view.copy(imageUrl = MediaUrlCredentialSanitizer.stripSensitiveQueryParams(sec.view.imageUrl)),
            items = sec.items.map { it.sanitizedForDisk() },
        )
    },
)

internal fun CachedHome.hydratedForServer(
    baseUrl: String?,
    accessToken: String?,
    isEmby: Boolean,
): CachedHome {
    if (!isEmby || baseUrl.isNullOrBlank() || accessToken.isNullOrBlank()) return this
    return copy(
        items = items.map { it.hydratedForServer(baseUrl, accessToken, true) },
        resumeItems = resumeItems.map { it.hydratedForServer(baseUrl, accessToken, true) },
        libraryViews = libraryViews.map { view ->
            view.copy(imageUrl = MediaUrlCredentialSanitizer.attachEmbyApiKey(view.imageUrl, baseUrl, accessToken, true))
        },
        librarySections = librarySections.map { sec ->
            HomeLibrarySection(
                view = sec.view.copy(
                    imageUrl = MediaUrlCredentialSanitizer.attachEmbyApiKey(sec.view.imageUrl, baseUrl, accessToken, true),
                ),
                items = sec.items.map { it.hydratedForServer(baseUrl, accessToken, true) },
            )
        },
    )
}
