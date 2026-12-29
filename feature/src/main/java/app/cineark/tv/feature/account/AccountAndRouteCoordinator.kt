package app.cineark.tv.feature.account

import android.app.Application
import app.cineark.tv.core.auth.AccountIconCatalogRepository
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.feature.server.LibraryCache
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.server.cacheScope

internal class AccountAndRouteCoordinator(
    private val appContext: Application,
    private val serverRepository: () -> ServerRepository,
    private val accountIconCatalogRepository: () -> AccountIconCatalogRepository,
    private val scope: CoroutineScope,
    private val readAccount: () -> AccountUiState,
    private val updateAccount: ((AccountUiState) -> AccountUiState) -> Unit,
    private val onReloadServerHome: (MediaServer?) -> Unit,
    private val reportError: (String, Throwable) -> String,
    private val clockMs: () -> Long,
    private val onServerRemoved: (MediaServer) -> Unit,
    private val onRemoveHomeCacheTimestamp: (String) -> Unit,
    private val readLocalLastPlayedByServer: suspend () -> Map<String, Long> = { emptyMap() },
) {
    private var loginJob: Job? = null
    private val loginSeq = java.util.concurrent.atomic.AtomicLong(0L)
    private var profileSyncJob: Job? = null
    private var routeTestJob: Job? = null
    private val profileSyncedAtMs = ConcurrentHashMap<String, Long>()
    private val watchedSyncedScopes = ConcurrentHashMap.newKeySet<String>()

    fun clearMemoryCaches() {
        profileSyncedAtMs.clear()
        watchedSyncedScopes.clear()
    }

    /** 清理添加账号/登录页自身的加载态与报错，并取消未完成的登录请求。 */
    fun clearLoginState() {
        loginSeq.incrementAndGet()
        loginJob?.cancel()
        loginJob = null
        updateAccount {
            if (!it.loginLoading && it.loginError == null) it
            else it.copy(loginLoading = false, loginError = null)
        }
    }


    /** 静默从服务器同步用户名（User.Name）、服务器名（ServerName）与头像 tag（按服 10 分钟冷却，防频繁反复请求）。 */
    suspend fun syncAllAccountProfiles(servers: List<MediaServer>, forceRefresh: Boolean = false) {
        val repo = serverRepository()
        val now = clockMs()
        val localWatched = runCatching { readLocalLastPlayedByServer() }.getOrDefault(emptyMap())
        if (localWatched.isNotEmpty()) {
            updateAccount { cur ->
                val merged = cur.serverLastWatchedMs.toMutableMap()
                localWatched.forEach { (sid, ts) ->
                    val prev = merged[sid] ?: 0L
                    if (ts > prev) merged[sid] = ts
                }
                if (merged == cur.serverLastWatchedMs) cur else cur.copy(serverLastWatchedMs = merged)
            }
        }
        val changes = mutableMapOf<MediaServer, MediaServer>()
        val remoteWatchedUpdates = mutableMapOf<String, Long>()
        for (srv in servers) {
            currentCoroutineContext().ensureActive()
            if (srv.accessToken.isNullOrBlank() || srv.userId.isNullOrBlank()) continue
            val syncKey = srv.cacheScope()
            val lastSync = profileSyncedAtMs[syncKey]
                ?: LibraryCache.profileSyncedAt(appContext, srv.id, syncKey)?.also { profileSyncedAtMs[syncKey] = it }
            val diskWatched = LibraryCache.profileLastWatchedAt(appContext, srv.id, syncKey)
            if (diskWatched != null) {
                watchedSyncedScopes.add(syncKey)
                if (diskWatched > 0L) {
                    remoteWatchedUpdates[srv.id] = maxOf(
                        remoteWatchedUpdates[srv.id] ?: 0L,
                        diskWatched,
                        localWatched[srv.id] ?: 0L,
                    )
                }
            }
            val missingName = srv.username.isNullOrBlank()
            val missingWatched = syncKey !in watchedSyncedScopes &&
                readAccount().serverLastWatchedMs[srv.id] == null &&
                (localWatched[srv.id] ?: 0L) <= 0L
            val inCooldown = !forceRefresh && !missingName && lastSync != null &&
                (now - lastSync) in 0L until CachePolicy.SERVER_ACCOUNT_SYNC_COOLDOWN_MS
            if (inCooldown && !missingWatched) {
                continue
            }
            val synced = if (inCooldown) {
                null
            } else {
                try {
                    repo.syncAccountProfile(srv)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    null
                }
            }
            var watchedQueriedOk = false
            val remoteWatched = try {
                repo.latestRemoteWatchedAtMs(synced ?: srv).also { watchedQueriedOk = true }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            val persistedWatchedValue = when {
                remoteWatched != null && remoteWatched > 0L -> maxOf(remoteWatched, localWatched[srv.id] ?: 0L)
                watchedQueriedOk -> (localWatched[srv.id]?.takeIf { it > 0L } ?: -1L)
                else -> diskWatched
            }
            if (watchedQueriedOk) {
                watchedSyncedScopes.add(syncKey)
                synced?.let { watchedSyncedScopes.add(it.cacheScope()) }
                if (inCooldown && lastSync != null) {
                    LibraryCache.recordProfileSync(appContext, srv.id, syncKey, lastSync, persistedWatchedValue)
                }
            }
            if (remoteWatched != null && remoteWatched > 0L) {
                remoteWatchedUpdates[srv.id] = maxOf(remoteWatched, localWatched[srv.id] ?: 0L)
            }
            currentCoroutineContext().ensureActive()
            if (synced != null) {
                recordProfileSync(synced, persistedWatchedValue)
                if (synced != srv) changes[srv] = synced
            }
        }
        currentCoroutineContext().ensureActive()
        if (changes.isNotEmpty() || remoteWatchedUpdates.isNotEmpty()) {
            // 网络等待期间可能已切换线路、恢复账号或手动编辑资料。只替换仍匹配原快照的条目。
            updateAccount { cur ->
                val mergedWatched = cur.serverLastWatchedMs.toMutableMap().apply {
                    remoteWatchedUpdates.forEach { (sid, ts) ->
                        val prev = this[sid] ?: 0L
                        if (ts > prev) this[sid] = ts
                    }
                }
                cur.copy(
                    servers = if (changes.isNotEmpty()) cur.servers.map { changes[it] ?: it } else cur.servers,
                    activeServer = if (changes.isNotEmpty()) cur.activeServer?.let { changes[it] ?: it } else cur.activeServer,
                    serverLastWatchedMs = mergedWatched,
                )
            }
        }
    }


    private suspend fun recordProfileSync(server: MediaServer, lastWatchedMs: Long? = null) {
        val key = server.cacheScope()
        val now = clockMs()
        profileSyncedAtMs[key] = now
        LibraryCache.recordProfileSync(appContext, server.id, key, now, lastWatchedMs)
    }


    /** 进入「谁在看」时按需刷新账号资料与头像（带并发去重与按服冷却）。 */
    fun refreshAccountProfiles(forceRefresh: Boolean = false) {
        val currentServers = readAccount().servers
        if (currentServers.isEmpty()) return
        val hasMissingWatched = currentServers.any { srv ->
            srv.cacheScope() !in watchedSyncedScopes && readAccount().serverLastWatchedMs[srv.id] == null
        }
        if (!forceRefresh && !hasMissingWatched && profileSyncJob?.isActive == true) return
        profileSyncJob?.cancel()
        profileSyncJob = scope.launch {
            syncAllAccountProfiles(readAccount().servers, forceRefresh = forceRefresh)
        }
    }


    /** 移除服务器账号（长按菜单「移除账号」）。 */
    fun removeServer(server: MediaServer) {
        scope.launch {
            val repo = serverRepository()
            val scopeKey = server.cacheScope()
            onRemoveHomeCacheTimestamp(scopeKey)
            profileSyncedAtMs.remove(scopeKey)
            watchedSyncedScopes.remove(scopeKey)
            runCatching { repo.removeByServerId(server.id) }
            val next = repo.servers()
            updateAccount { it.copy(servers = next) }
            val removed = next.none { it.id == server.id }
            if (removed) {
                onServerRemoved(server)
                if (readAccount().activeServer?.id == server.id) onReloadServerHome(next.firstOrNull())
            }
        }
    }


    /** 加载已配置的在线头像图标库（编辑显示资料 → 图标库）。 */
    fun loadAccountIconCatalog(forceRefresh: Boolean = false) {
        if (readAccount().avatarCatalogLoading) return
        scope.launch {
            updateAccount { it.copy(avatarCatalogLoading = true, avatarCatalogError = null) }
            runCatching { accountIconCatalogRepository().loadCatalog(forceRefresh = forceRefresh) }
                .onSuccess { icons ->
                    updateAccount {
                        it.copy(
                            avatarCatalog = icons,
                            avatarCatalogLoading = false,
                            avatarCatalogError = null,
                        )
                    }
                }
                .onFailure { e ->
                    updateAccount {
                        it.copy(
                            avatarCatalogLoading = false,
                            avatarCatalogError = e.message ?: "图标库加载失败",
                        )
                    }
                }
        }
    }


    /** 更新账号显示资料（服务器显示名 + 用户昵称 + 头像覆盖）。 */
    fun updateAccountProfile(
        serverId: String,
        displayName: String,
        username: String,
        avatarOverride: AccountAvatar? = null,
        updateAvatar: Boolean = false,
    ) {
        scope.launch {
            val finalAvatar = if (updateAvatar && avatarOverride is AccountAvatar.Library) {
                accountIconCatalogRepository().cacheLibraryAvatar(avatarOverride)
            } else {
                avatarOverride
            }
            val repo = serverRepository()
            val updated = runCatching {
                repo.updateProfile(
                    serverId = serverId,
                    displayName = displayName,
                    username = username,
                    avatarOverride = finalAvatar,
                    updateAvatar = updateAvatar,
                )
            }.getOrNull()
            val list = repo.servers()
            updateAccount { cur ->
                val active = if (cur.activeServer?.id == serverId && updated != null) updated else cur.activeServer
                cur.copy(servers = list, activeServer = active)
            }
        }
    }


    /** 清空线路管理浮层的验证错误提示与测速状态。 */
    fun clearRouteError() {
        routeTestJob?.cancel()
        routeTestJob = null
        updateAccount { it.copy(routeError = null, routeTesting = false, routeProbeResults = emptyMap()) }
    }

    /** 一键并发测速指定服务器账号的全部线路。 */
    fun testServerRoutes(serverId: String) {
        routeTestJob?.cancel()
        routeTestJob = scope.launch {
            updateAccount { it.copy(routeTesting = true, routeError = null) }
            try {
                val results = serverRepository().testServerRoutes(serverId)
                ensureActive()
                updateAccount { it.copy(routeTesting = false, routeProbeResults = results) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                updateAccount {
                    it.copy(
                        routeTesting = false,
                        routeError = e.message?.takeIf { m -> m.isNotBlank() } ?: "线路测速失败",
                    )
                }
            }
        }
    }

    /** 切换指定服务器账号的「允许明文 HTTP / HTTPS→HTTP 302 直链 / 代理连接」开关。 */
    fun setServerAllowInsecureHttp(serverId: String, enabled: Boolean) {
        scope.launch {
            updateAccount { it.copy(routeError = null) }
            val updated = runCatching { serverRepository().setAllowInsecureHttp(serverId, enabled) }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = false)
        }
    }


    /** 在修改或切换线路前核验物理服务器身份，防止将登录凭据发送给错误服务器。 */
    private suspend fun ensureRouteIdentitySafe(serverId: String, routeUrl: String?): Boolean {
        val current = readAccount().servers.firstOrNull { it.id == serverId }
            ?: readAccount().activeServer?.takeIf { it.id == serverId }
            ?: return true
        val targetUrl = routeUrl?.takeIf { it.isNotBlank() } ?: current.defaultBaseUrl.ifBlank { current.baseUrl }
        val probe = runCatching { serverRepository().verifyRouteIdentity(serverId, targetUrl) }.getOrNull()
            ?: return true
        if (probe.identityMismatch) {
            updateAccount {
                it.copy(routeError = "线路验证失败：${probe.errorMessage ?: "目标服务器与当前账号不匹配"}，已拒绝切换以保护登录凭据")
            }
            return false
        }
        return true
    }


    /** 更新服务器连接线路（直接修改 baseUrl）。 */
    fun updateAccountRoute(serverId: String, newBaseUrl: String) {
        scope.launch {
            updateAccount { it.copy(routeError = null) }
            if (!ensureRouteIdentitySafe(serverId, newBaseUrl)) return@launch
            val updated = runCatching { serverRepository().updateBaseUrl(serverId, newBaseUrl) }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }


    /** 新增自定义服务器线路并切换为当前生效线路。 */
    fun addServerRoute(serverId: String, routeName: String, routeUrl: String) {
        scope.launch {
            updateAccount { it.copy(routeError = null) }
            if (!ensureRouteIdentitySafe(serverId, routeUrl)) return@launch
            val updated = runCatching {
                serverRepository().addServerRoute(serverId, routeName, routeUrl, select = true)
            }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }


    /** 切换服务器线路（`routeUrl == null` 切回默认线路）。 */
    fun selectServerRoute(serverId: String, routeUrl: String?) {
        scope.launch {
            updateAccount { it.copy(routeError = null) }
            if (!ensureRouteIdentitySafe(serverId, routeUrl)) return@launch
            val updated = runCatching { serverRepository().selectServerRoute(serverId, routeUrl) }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }


    /** 编辑自定义服务器线路。 */
    fun updateServerRoute(serverId: String, routeId: String, routeName: String, routeUrl: String) {
        scope.launch {
            updateAccount { it.copy(routeError = null) }
            if (!ensureRouteIdentitySafe(serverId, routeUrl)) return@launch
            val updated = runCatching {
                serverRepository().updateServerRoute(serverId, routeId, routeName, routeUrl)
            }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }


    /** 删除自定义服务器线路。 */
    fun deleteServerRoute(serverId: String, routeId: String) {
        scope.launch {
            updateAccount { it.copy(routeError = null) }
            val updated = runCatching { serverRepository().deleteServerRoute(serverId, routeId) }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }


    private suspend fun applyServerListUpdate(
        serverId: String,
        updated: MediaServer?,
        reloadIfActive: Boolean,
    ) {
        val list = serverRepository().servers()
        val wasActive = readAccount().activeServer?.id == serverId
        if (reloadIfActive && wasActive && updated != null) {
            updateAccount { it.copy(servers = list) }
            onReloadServerHome(updated)
        } else {
            updateAccount { cur ->
                val active = if (cur.activeServer?.id == serverId && updated != null) updated else cur.activeServer
                cur.copy(servers = list, activeServer = active)
            }
        }
    }


    /** 将账号置顶到「谁在看」列表首位。 */
    fun promoteAccount(serverId: String) {
        scope.launch {
            val repo = serverRepository()
            runCatching { repo.promoteToTop(serverId) }
            val fresh = repo.servers()
            updateAccount { it.copy(servers = fresh) }
        }
    }


    /** 添加服务器账号（先存未登录占位，登录在 loginServer 完成）。 */
    fun addServer(name: String, baseUrl: String, type: ServerType, onDone: () -> Unit = {}) {
        scope.launch {
            updateAccount { it.copy(loginError = null) }
            runCatching {
                val repo = serverRepository()
                val serverId = app.cineark.tv.core.auth.store.db.newAccountId()
                repo.addServer(
                    ServerAccount(
                        serverId = serverId,
                        userId = "",
                        name = name.ifBlank { baseUrl },
                        baseUrl = baseUrl.trimEnd('/'),
                        accessToken = "",
                        type = type,
                    ),
                )
                val fresh = repo.servers()
                updateAccount { it.copy(servers = fresh, loginError = null) }
            }.onSuccess { onDone() }
                .onFailure { e -> updateAccount { it.copy(loginError = reportError("addServer", e)) } }
        }
    }


    /** 登录服务器：支持自动探测 Emby vs Jellyfin 或按用户显式指定类型登录，成功则同步资料并设为活动。 */
    fun loginServer(
        server: MediaServer,
        username: String,
        password: String,
        autoDetectType: Boolean = true,
        onDone: (MediaServer) -> Unit = {},
    ) {
        val seq = loginSeq.incrementAndGet()
        loginJob?.cancel()
        loginJob = scope.launch {
            val repo = serverRepository()
            updateAccount { it.copy(loginLoading = true, loginError = null) }
            try {
                val probe = try {
                    repo.resolveServerEndpoint(
                        server.baseUrl,
                        server.type,
                        allowInsecureHttp = server.allowInsecureHttp,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    ServerRepository.ServerEndpointProbe(
                        type = server.type,
                        resolvedBaseUrl = ServerRepository.normalizeRouteUrl(server.baseUrl),
                        definitive = false,
                    )
                }
                ensureActive()
                val effectiveType = if (autoDetectType) probe.type else server.type
                val nextName = if (server.name.isBlank() || server.name.equals(server.baseUrl, ignoreCase = true)) {
                    probe.resolvedBaseUrl
                } else {
                    server.name
                }
                val target = server.copy(
                    type = effectiveType,
                    baseUrl = probe.resolvedBaseUrl,
                    name = nextName,
                )
                val logged = repo.login(
                    server = target,
                    username = username,
                    password = password,
                    allowTypeFallback = autoDetectType && !probe.definitive,
                )
                ensureActive()
                val synced = try {
                    repo.syncAccountProfile(logged) ?: logged
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    logged
                }
                var loginWatchedQueried = false
                val remoteWatched = try {
                    repo.latestRemoteWatchedAtMs(synced).also {
                        loginWatchedQueried = true
                        watchedSyncedScopes.add(synced.cacheScope())
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
                recordProfileSync(
                    synced,
                    when {
                        remoteWatched != null && remoteWatched > 0L -> remoteWatched
                        loginWatchedQueried -> -1L
                        else -> null
                    },
                )
                ensureActive()
                val accounts = repo.servers()
                ensureActive()
                if (loginSeq.get() != seq) return@launch
                updateAccount { cur ->
                    val nextWatched = if (remoteWatched != null && remoteWatched > (cur.serverLastWatchedMs[synced.id] ?: 0L)) {
                        cur.serverLastWatchedMs + (synced.id to remoteWatched)
                    } else cur.serverLastWatchedMs
                    cur.copy(loginLoading = false, loginError = null, servers = accounts, serverLastWatchedMs = nextWatched)
                }
                onDone(synced)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (loginSeq.get() == seq) {
                    updateAccount { it.copy(loginLoading = false, loginError = reportError("loginServer", e)) }
                }
            } finally {
                if (loginSeq.get() == seq && readAccount().loginLoading) {
                    updateAccount { it.copy(loginLoading = false) }
                }
            }
        }
    }


}
