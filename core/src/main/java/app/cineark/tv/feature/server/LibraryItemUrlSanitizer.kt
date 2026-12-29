package app.cineark.tv.feature.server

import app.cineark.tv.core.data.cache.MediaUrlCredentialSanitizer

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
    nextUpItems = nextUpItems.map { it.sanitizedForDisk() },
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
        nextUpItems = nextUpItems.map { it.hydratedForServer(baseUrl, accessToken, true) },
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
