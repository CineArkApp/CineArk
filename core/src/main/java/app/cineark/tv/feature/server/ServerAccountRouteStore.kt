package app.cineark.tv.feature.server

import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.net.MediaNetworkPolicy
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.File

internal fun syncCleartextPolicyForAccounts(rows: List<ServerAccount>) {
    val allowedUrls = mutableListOf<String>()
    rows.forEach { acc ->
        if (acc.baseUrl.isNotBlank()) allowedUrls += acc.baseUrl
        if (acc.defaultBaseUrl.isNotBlank()) allowedUrls += acc.defaultBaseUrl
        if (!acc.selectedUrl.isNullOrBlank()) allowedUrls += acc.selectedUrl
        AccountAvatarPresets.decodeRoutes(acc.routesJson).forEach { r ->
            if (r.url.isNotBlank()) allowedUrls += r.url
        }
    }
    MediaNetworkPolicy.updateAllowedCleartextOrigins(allowedUrls)
}

internal class ServerAccountRouteStore(
    private val dao: ServerAccountDao,
    private val http: OkHttpClient,
    private val filesDir: File?,
    private val deleteAccount: (suspend (String) -> Unit)?,
    private val deviceIdProvider: () -> String,
    internal val routeHealth: ServerRouteHealthTracker,
    private val onInvalidateServerCache: (String) -> Unit,
) {
    private fun syncCleartextPolicy(rows: List<ServerAccount>) {
        syncCleartextPolicyForAccounts(rows)
    }

    internal suspend fun refreshCleartextPolicy() {
        syncCleartextPolicy(dao.all())
    }

    suspend fun servers(): List<MediaServer> {
        val rows = dao.all()
        syncCleartextPolicy(rows)
        return rows.map { it.toServer() }
    }

    suspend fun activeServer(): MediaServer? {
        val rows = dao.all()
        syncCleartextPolicy(rows)
        return rows.firstOrNull()?.toServer()
    }

    suspend fun addServer(account: ServerAccount): Long {
        val norm = ServerAuthService.normalizeBaseUrl(account.baseUrl)
        return dao.upsert(
            account.copy(
                baseUrl = norm,
                defaultBaseUrl = account.defaultBaseUrl.ifBlank { norm },
            ),
        ).also {
            syncCleartextPolicy(dao.all())
        }
    }

    suspend fun remove(id: Long) {
        val serverId = dao.all().firstOrNull { it.id == id }?.serverId
        if (serverId != null) removeByServerId(serverId)
    }

    suspend fun removeByServerId(serverId: String) {
        if (deleteAccount != null) deleteAccount.invoke(serverId) else dao.deleteByServerId(serverId)
        syncCleartextPolicy(dao.all())
        onInvalidateServerCache(serverId)
    }

    /** 更新服务器显示名称、用户昵称与可选头像覆盖（谁在看长按菜单「编辑显示资料」）。 */
    suspend fun updateProfile(
        serverId: String,
        displayName: String,
        username: String,
        avatarOverride: AccountAvatar? = null,
        updateAvatar: Boolean = false,
    ): MediaServer? {
        val existing = dao.byServerId(serverId) ?: return null
        val updated = existing.copy(
            name = displayName.trim().ifBlank { existing.name },
            username = username.trim(),
            avatarOverrideJson = if (updateAvatar) {
                AccountAvatarPresets.encodeAvatarOverride(avatarOverride)
            } else {
                existing.avatarOverrideJson
            },
        )
        if (!dao.replaceExisting(existing, updated)) return null
        return updated.toServer()
    }

    /** 更新服务器线路地址（谁在看长按菜单「服务器线路」直接修改）。 */
    suspend fun updateBaseUrl(serverId: String, newBaseUrl: String): MediaServer? {
        val existing = dao.byServerId(serverId) ?: return null
        val cleaned = ServerAuthService.normalizeRouteUrl(newBaseUrl)
        if (cleaned.isBlank() || cleaned.toHttpUrlOrNull() == null) return existing.toServer()
        val updated = existing.copy(
            baseUrl = cleaned,
            selectedUrl = if (existing.selectedUrl != null) cleaned else null,
            defaultBaseUrl = if (existing.selectedUrl == null) cleaned else existing.effectiveDefaultBaseUrl(),
        )
        if (!dao.replaceExisting(existing, updated)) return null
        syncCleartextPolicy(dao.all())
        onInvalidateServerCache(serverId)
        return updated.toServer()
    }

    /** 新增自定义服务器线路并可选立即切换为当前生效线路。 */
    suspend fun addServerRoute(
        serverId: String,
        routeName: String,
        routeUrl: String,
        select: Boolean = true,
    ): MediaServer? {
        val existing = dao.byServerId(serverId) ?: return null
        val cleanedUrl = ServerAuthService.normalizeRouteUrl(routeUrl)
        if (cleanedUrl.isBlank() || cleanedUrl.toHttpUrlOrNull() == null) return existing.toServer()
        val cleanedName = routeName.trim().ifBlank { cleanedUrl }
        val defUrl = existing.effectiveDefaultBaseUrl()
        val currentRoutes = AccountAvatarPresets.decodeRoutes(existing.routesJson).toMutableList()
        val duplicateIdx = currentRoutes.indexOfFirst { it.url.equals(cleanedUrl, ignoreCase = true) }
        if (duplicateIdx >= 0) {
            currentRoutes[duplicateIdx] = currentRoutes[duplicateIdx].copy(name = cleanedName, url = cleanedUrl)
        } else {
            currentRoutes.add(
                ServerRoute(
                    id = "route-${System.currentTimeMillis()}-${currentRoutes.size}",
                    name = cleanedName,
                    url = cleanedUrl,
                ),
            )
        }
        val updated = existing.copy(
            baseUrl = if (select) cleanedUrl else existing.baseUrl,
            defaultBaseUrl = defUrl,
            routesJson = AccountAvatarPresets.encodeRoutes(currentRoutes),
            selectedUrl = if (select) cleanedUrl else existing.selectedUrl,
        )
        if (!dao.replaceExisting(existing, updated)) return null
        syncCleartextPolicy(dao.all())
        if (select) onInvalidateServerCache(serverId)
        return updated.toServer()
    }

    /** 切换生效线路：`routeUrl == null` 切回「默认线路」，否则切换到对应自定义线路。 */
    suspend fun selectServerRoute(serverId: String, routeUrl: String?): MediaServer? {
        val existing = dao.byServerId(serverId) ?: return null
        val defUrl = existing.effectiveDefaultBaseUrl()
        val target = routeUrl?.let(ServerAuthService::normalizeRouteUrl)?.takeIf { it.isNotBlank() }
        val updated = if (target == null) {
            existing.copy(
                baseUrl = defUrl,
                defaultBaseUrl = defUrl,
                selectedUrl = null,
            )
        } else {
            existing.copy(
                baseUrl = target,
                defaultBaseUrl = defUrl,
                selectedUrl = target,
            )
        }
        if (!dao.replaceExisting(existing, updated)) return null
        syncCleartextPolicy(dao.all())
        onInvalidateServerCache(serverId)
        return updated.toServer()
    }

    /** 编辑自定义服务器线路（若该线路当前正被选中，同步更新激活地址）。 */
    suspend fun updateServerRoute(
        serverId: String,
        routeId: String,
        routeName: String,
        routeUrl: String,
    ): MediaServer? {
        val existing = dao.byServerId(serverId) ?: return null
        val cleanedUrl = ServerAuthService.normalizeRouteUrl(routeUrl)
        if (cleanedUrl.isBlank() || cleanedUrl.toHttpUrlOrNull() == null) return existing.toServer()
        val cleanedName = routeName.trim().ifBlank { cleanedUrl }
        val defUrl = existing.effectiveDefaultBaseUrl()
        val currentRoutes = AccountAvatarPresets.decodeRoutes(existing.routesJson)
        val oldRoute = currentRoutes.firstOrNull { it.id == routeId } ?: return existing.toServer()
        val wasActive = existing.selectedUrl != null &&
            existing.selectedUrl.equals(oldRoute.url, ignoreCase = true)
        val nextRoutes = currentRoutes.map {
            if (it.id == routeId) it.copy(name = cleanedName, url = cleanedUrl) else it
        }
        val updated = existing.copy(
            baseUrl = if (wasActive) cleanedUrl else existing.baseUrl,
            defaultBaseUrl = defUrl,
            routesJson = AccountAvatarPresets.encodeRoutes(nextRoutes),
            selectedUrl = if (wasActive) cleanedUrl else existing.selectedUrl,
        )
        if (!dao.replaceExisting(existing, updated)) return null
        syncCleartextPolicy(dao.all())
        if (wasActive) onInvalidateServerCache(serverId)
        return updated.toServer()
    }

    /** 切换单服「允许明文 HTTP / HTTPS→HTTP 302 直链 / 代理连接」开关。 */
    suspend fun setAllowInsecureHttp(serverId: String, enabled: Boolean): MediaServer? {
        val existing = dao.byServerId(serverId) ?: return null
        val updated = existing.copy(allowInsecureHttp = enabled)
        if (!dao.replaceExisting(existing, updated)) return null
        syncCleartextPolicy(dao.all())
        return updated.toServer()
    }

    /** 验证候选线路地址的物理服务器身份（全程不携带账号令牌）。 */
    suspend fun verifyRouteIdentity(serverId: String, candidateUrl: String): RouteProbeResult {
        val existing = dao.byServerId(serverId)
            ?: return RouteProbeResult(
                url = ServerAuthService.normalizeRouteUrl(candidateUrl),
                reachable = false,
                errorMessage = "未找到账号记录",
            )
        return ServerRouteFailover.probeRouteIdentity(
            http = http,
            rawUrl = candidateUrl,
            expectedType = existing.type,
            expectedPhysicalServerId = existing.physicalServerId.ifBlank { null },
            deviceId = deviceIdProvider(),
            allowInsecureHttp = true,
        )
    }

    /** 验证账号已保存线路的可达性与延迟（支持防测绘公益服降级鉴权探测）。 */
    suspend fun probeSavedRouteHealth(server: MediaServer, routeUrl: String = server.baseUrl): RouteProbeResult {
        val expectedPid = server.physicalServerId.ifBlank {
            dao.byServerId(server.id)?.physicalServerId.orEmpty()
        }
        return ServerRouteFailover.probeSavedRouteHealth(
            http = http,
            server = server,
            rawUrl = routeUrl,
            expectedPhysicalServerId = expectedPid.ifBlank { null },
            deviceId = deviceIdProvider(),
        )
    }

    /** 一键并发测速该账号名下的默认线路与全部自定义线路。 */
    suspend fun testServerRoutes(serverId: String): Map<String, RouteProbeResult> {
        val row = dao.byServerId(serverId) ?: return emptyMap()
        val server = row.toServer()
        return ServerRouteFailover.probeAllServerRoutes(
            server = server,
            expectedPhysicalServerId = row.physicalServerId.ifBlank { null },
            http = http,
            tracker = routeHealth,
            deviceId = deviceIdProvider(),
        )
    }

    /** 自动探测并切换到已验证物理服务器身份的健康备用线路（内网优先、低延迟优先）。 */
    suspend fun tryFailoverRoute(
        server: MediaServer,
        failedUrl: String = server.baseUrl,
    ): MediaServer? {
        val expectedPid = server.physicalServerId.ifBlank {
            dao.byServerId(server.id)?.physicalServerId.orEmpty()
        }
        val healthy = ServerRouteFailover.findHealthyBackupRoute(
            server = server,
            failedUrl = failedUrl,
            expectedPhysicalServerId = expectedPid.ifBlank { null },
            http = http,
            tracker = routeHealth,
            deviceId = deviceIdProvider(),
        ) ?: return null
        val defaultNorm = ServerAuthService.normalizeRouteUrl(server.defaultBaseUrl)
        val targetRouteUrl = if (healthy.url.equals(defaultNorm, ignoreCase = true)) null else healthy.url
        return selectServerRoute(server.id, targetRouteUrl)
    }

    /** 删除自定义服务器线路（若删掉的是当前选中线路，自动回退到默认线路）。 */
    suspend fun deleteServerRoute(serverId: String, routeId: String): MediaServer? {
        val existing = dao.byServerId(serverId) ?: return null
        val defUrl = existing.effectiveDefaultBaseUrl()
        val currentRoutes = AccountAvatarPresets.decodeRoutes(existing.routesJson)
        val removed = currentRoutes.firstOrNull { it.id == routeId } ?: return existing.toServer()
        val nextRoutes = currentRoutes.filterNot { it.id == routeId }
        val wasActive = existing.selectedUrl != null &&
            existing.selectedUrl.equals(removed.url, ignoreCase = true)
        val updated = existing.copy(
            baseUrl = if (wasActive) defUrl else existing.baseUrl,
            defaultBaseUrl = defUrl,
            routesJson = AccountAvatarPresets.encodeRoutes(nextRoutes),
            selectedUrl = if (wasActive) null else existing.selectedUrl,
        )
        if (!dao.replaceExisting(existing, updated)) return null
        syncCleartextPolicy(dao.all())
        if (wasActive) onInvalidateServerCache(serverId)
        return updated.toServer()
    }

    /** 置顶账号（更新 lastUsed 使其在谁在看列表中排首位）。 */
    suspend fun promoteToTop(serverId: String) {
        val existing = dao.byServerId(serverId) ?: return
        dao.touch(existing.id, System.currentTimeMillis())
    }


    internal suspend fun toServerOrNull(id: String): MediaServer? = dao.byServerId(id)?.toServer()

    internal fun ServerAccount.effectiveDefaultBaseUrl(): String =
        ServerAuthService.normalizeBaseUrl(defaultBaseUrl).ifBlank { ServerAuthService.normalizeBaseUrl(baseUrl) }

    internal fun ServerAccount.toServer(): MediaServer {
        val cleanBase = ServerAuthService.normalizeBaseUrl(baseUrl)
        val serverDefaultAvatar = userId.takeIf { it.isNotBlank() }?.let { uid ->
            val pathPrefix = if (type == ServerType.EMBY) "$cleanBase/emby" else cleanBase
            val tagPart = avatarTag.takeIf { it.isNotBlank() }?.let { "&tag=${java.net.URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
            val tokPart = if (type == ServerType.EMBY) {
                accessToken.takeIf { it.isNotBlank() }?.let { "&api_key=${java.net.URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
            } else {
                ""
            }
            "$pathPrefix/Users/$uid/Images/Primary?maxWidth=256&quality=85$tagPart$tokPart"
        }
        val avatarOverride = AccountAvatarPresets.decodeAvatarOverride(avatarOverrideJson)
        val effectiveAvatar = AccountAvatarPresets.resolveEffectiveAvatarUrl(
            serverAvatarUrl = serverDefaultAvatar,
            avatarOverride = avatarOverride,
            filesDir = filesDir,
        )
        val routes = AccountAvatarPresets.decodeRoutes(routesJson)
        return MediaServer(
            id = serverId,
            name = name,
            baseUrl = cleanBase,
            type = type,
            accessToken = accessToken,
            userId = userId,
            username = username.takeIf { it.isNotBlank() },
            avatarUrl = effectiveAvatar,
            defaultAvatarUrl = serverDefaultAvatar,
            avatarOverride = avatarOverride,
            routes = routes,
            selectedRouteUrl = selectedUrl,
            defaultBaseUrl = effectiveDefaultBaseUrl(),
            physicalServerId = physicalServerId,
            allowInsecureHttp = allowInsecureHttp,
        )
    }
}
