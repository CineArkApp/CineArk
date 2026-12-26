package app.cineark.tv.feature.main

import android.app.Application
import android.content.Context
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.data.backup.BackupManager
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.CacheStorageManager
import app.cineark.tv.core.data.cache.DiskLruFileCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.feature.home.HomeChartsRepository
import app.cineark.tv.core.settings.resolveTmdbKey
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.metadata.providers.TmdbSearchException
import app.cineark.tv.feature.server.ServerRepository
import app.cineark.tv.feature.update.GithubReleaseUpdater
import app.cineark.tv.feature.update.UpdateCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import app.cineark.tv.feature.state.MaintenanceUiState

/**
 * 应用维护协调器：缓存统计与清理、启动定时清理、备份导出/恢复、TMDB 连通性测试及应用更新检查。
 * 独占维护 `updateJob` 与 `cacheMetaPrefs`（更新检查节流时间戳）。
 */
internal class AppMaintenanceCoordinator(
    private val appContext: Application,
    private val httpClient: () -> OkHttpClient,
    private val serverRepository: () -> ServerRepository,
    private val serverAccountDao: () -> ServerAccountDao,
    private val metadataCacheDao: () -> MetadataCacheDao,
    private val homeChartsRepository: () -> HomeChartsRepository,
    private val metadataRepository: () -> MetadataRepository,
    private val danmakuDiskCache: () -> DiskLruFileCache,
    private val bifDiskCache: () -> DiskLruFileCache,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val scope: CoroutineScope,
    private val readMaintenance: () -> MaintenanceUiState,
    private val updateMaintenance: ((MaintenanceUiState) -> MaintenanceUiState) -> Unit,
) {
    private var updateJob: Job? = null
    private val cacheMetaPrefs by lazy {
        appContext.getSharedPreferences("cineark_cache_meta", Context.MODE_PRIVATE)
    }

    /** 启动后延迟执行后台缓存清理（15s）与静默更新检查（4s，12 小时节流）。 */
    fun scheduleStartupMaintenance(autoCheckUpdate: Boolean) {
        // 启动后延迟 15s 清理过期缓存与已删除账号遗留的孤儿文件（不抢占首屏 IO 与带宽）。
        scope.launch(Dispatchers.IO) {
            delay(15_000)
            // 在清理时重新读账号，保留查询开始后刚写入的快照。
            val snapshotTime = System.currentTimeMillis()
            val liveServers = runCatching { serverRepository().servers() }.getOrNull() ?: return@launch
            CacheStorageManager.pruneAll(
                ctx = appContext,
                metadataDao = metadataCacheDao(),
                danmakuCache = danmakuDiskCache(),
                bifCache = bifDiskCache(),
                validServerIds = liveServers.map { it.id }.toSet(),
                nowMs = snapshotTime,
            )
        }
        // 启动后延迟静默检查 GitHub Releases 最新正式版（12 小时节流，避免每次冷启动重复请求）。
        if (autoCheckUpdate && GithubReleaseUpdater.isConfigured()) {
            scope.launch {
                delay(4_000)
                val nowMs = System.currentTimeMillis()
                val lastCheckMs = cacheMetaPrefs.getLong(KEY_LAST_AUTO_UPDATE_CHECK_MS, 0L)
                if (nowMs - lastCheckMs < CachePolicy.AUTO_UPDATE_CHECK_INTERVAL_MS) {
                    return@launch
                }
                cacheMetaPrefs.edit().putLong(KEY_LAST_AUTO_UPDATE_CHECK_MS, nowMs).apply()
                val rel = runCatching {
                    GithubReleaseUpdater.latestRelease(http = httpClient())
                }.getOrNull()
                if (rel != null &&
                    GithubReleaseUpdater.isNewerVersion(
                        rel.tag,
                        BuildConfig.VERSION_NAME,
                    ) &&
                    readMaintenance().updateStatus == null
                ) {
                    updateMaintenance {
                        it.copy(
                            updateStatus = "发现新版本 ${rel.tag}",
                            availableUpdateTag = rel.tag,
                        )
                    }
                }
            }
        }
    }

    /** 统计当前本地缓存占用并刷新设置页展示。 */
    fun refreshCacheStatus() {
        scope.launch {
            val summary = runCatching {
                CacheStorageManager.measure(appContext, danmakuDiskCache(), bifDiskCache()).formatSummary()
            }.getOrNull()
            if (summary != null) {
                updateMaintenance { it.copy(cacheStatus = summary) }
            }
        }
    }

    /** 清除磁盘缓存并上报释放体积与失败项（内存缓存与在途写入取消由门面在调用前完成）。 */
    fun clearDiskCache() {
        scope.launch {
            runCatching {
                val before = CacheStorageManager.measure(appContext, danmakuDiskCache(), bifDiskCache())
                val result = CacheStorageManager.clearAllDetailed(
                    ctx = appContext,
                    metadataDao = metadataCacheDao(),
                    clearHomeCharts = { homeChartsRepository().clearCache() },
                    danmakuCache = danmakuDiskCache(),
                    bifCache = bifDiskCache(),
                )
                val after = CacheStorageManager.measure(appContext, danmakuDiskCache(), bifDiskCache())
                val freed = (before.totalBytes - after.totalBytes).coerceAtLeast(0L)
                freed to result
            }
                .onSuccess { (freed, result) ->
                    val label = if (result.isFullSuccess) {
                        "已释放 ${CacheStorageManager.formatBytes(freed)}"
                    } else {
                        "已释放 ${CacheStorageManager.formatBytes(freed)}（${result.failed.size} 项清理失败）"
                    }
                    updateMaintenance { it.copy(cacheStatus = label) }
                }
                .onFailure { e -> updateMaintenance { it.copy(cacheStatus = "清除失败：${e.message}") } }
        }
    }

    /** 导出账号与设置到本地备份文件。 */
    fun exportBackup() {
        scope.launch {
            updateMaintenance { it.copy(backupStatus = "导出中…") }
            runCatching { BackupManager.exportToDisk(appContext, serverAccountDao()) }
                .onSuccess { res ->
                    updateMaintenance {
                        it.copy(
                            backupStatus = "已导出 ${res.accountCount} 账号 · ${res.settingCount} 设置",
                        )
                    }
                }
                .onFailure { e ->
                    updateMaintenance { it.copy(backupStatus = "导出失败：${e.message}") }
                }
        }
    }

    /** 生成实时备份快照 JSON（供手机扫码下载即时生成）。 */
    suspend fun exportBackupSnapshotJson(): String {
        val (payload, res) = BackupManager.exportSnapshotJson(
            appContext,
            serverAccountDao(),
        )
        updateMaintenance {
            it.copy(
                backupStatus = "已生成快照（${res.accountCount} 账号 · ${res.settingCount} 设置）",
            )
        }
        return payload
    }

    /** 确认恢复导入的备份数据（写入数据库与设置后由门面按原顺序刷新账号与首页）。 */
    suspend fun applyRestoredBackup(
        data: BackupManager.RestoreData,
        onRestored: suspend (BackupManager.BackupResult) -> Unit,
        sourceLabel: String = "手机扫码上传",
        onSuccess: () -> Unit = {},
    ): Result<BackupManager.BackupResult> {
        return scope.async {
            try {
                val res = BackupManager.applyRestoreData(
                    ctx = appContext,
                    dao = serverAccountDao(),
                    data = data,
                    sourceLabel = sourceLabel,
                )
                withContext(NonCancellable) {
                    onRestored(res)
                }
                onSuccess()
                Result.success(res)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                updateMaintenance {
                    it.copy(backupStatus = "恢复失败：${e.message}")
                }
                Result.failure(e)
            }
        }.await()
    }

    /** 从本地备份文件恢复账号与设置（数据恢复后由门面刷新内存态与首页）。 */
    fun restoreBackup(
        onRestored: suspend (BackupManager.BackupResult) -> Unit,
        onSuccess: () -> Unit = {},
    ) {
        scope.launch {
            updateMaintenance { it.copy(backupStatus = "恢复中…") }
            runCatching { BackupManager.restoreFromDisk(appContext, serverAccountDao()) }
                .onSuccess { res ->
                    onRestored(res)
                    onSuccess()
                }
                .onFailure { e ->
                    updateMaintenance {
                        it.copy(backupStatus = "恢复失败：${e.message}")
                    }
                }
        }
    }

    /** 测试 TMDB 连接（发一次轻量查询）。 */
    fun testTmdbConnection() {
        scope.launch {
            updateMaintenance { it.copy(tmdbTestStatus = "测试中…") }
            val key = resolveTmdbKey(
                settingsState().tmdbApiKey,
                BuildConfig.TMDB_API_KEY,
            )
            if (key.isBlank()) {
                updateMaintenance { it.copy(tmdbTestStatus = "未配置 Key（使用维基）") }
                return@launch
            }
            try {
                val hits = metadataRepository().search("Inception")
                updateMaintenance {
                    it.copy(
                        tmdbTestStatus = if (hits.isNotEmpty()) {
                            "连接成功（${hits.size} 条）"
                        } else {
                            "已连接（无匹配结果）"
                        },
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: TmdbSearchException) {
                updateMaintenance { it.copy(tmdbTestStatus = "连接失败：${e.message}") }
            } catch (_: Exception) {
                updateMaintenance { it.copy(tmdbTestStatus = "连接失败：TMDB 请求异常，请稍后重试") }
            }
        }
    }

    /** 检查 GitHub Releases 更新并自动下载安装匹配 ABI 的安装包（含 SHA-256 校验与进度提示）。 */
    fun checkUpdate() {
        if (updateJob?.isActive == true) return
        val ctx = appContext.applicationContext
        updateJob = scope.launch {
            if (!GithubReleaseUpdater.isConfigured()) {
                updateMaintenance { it.copy(updateStatus = "未配置更新") }
                return@launch
            }
            updateMaintenance { it.copy(updateStatus = "检查更新中…") }
            cacheMetaPrefs.edit().putLong(KEY_LAST_AUTO_UPDATE_CHECK_MS, System.currentTimeMillis()).apply()
            val curVersion = BuildConfig.VERSION_NAME
            when (val result = GithubReleaseUpdater.checkLatestRelease(http = httpClient())) {
                is GithubReleaseUpdater.CheckResult.Failure -> {
                    updateMaintenance {
                        it.copy(updateStatus = GithubReleaseUpdater.formatFailureMessage(result))
                    }
                }
                is GithubReleaseUpdater.CheckResult.Success -> {
                    val rel = result.release
                    if (GithubReleaseUpdater.isNewerVersion(rel.tag, curVersion)) {
                        updateMaintenance {
                            it.copy(
                                updateStatus = "发现 ${rel.tag}，准备下载…",
                                availableUpdateTag = rel.tag,
                            )
                        }
                        runCatching {
                            UpdateCoordinator.downloadAndInstall(
                                ctx = ctx,
                                release = rel,
                                http = httpClient(),
                                onProgress = { pct ->
                                    updateMaintenance {
                                        it.copy(
                                            updateStatus = "下载 ${rel.tag}… $pct%",
                                        )
                                    }
                                },
                            )
                        }.onSuccess { outcome ->
                            val msg = when (outcome) {
                                UpdateCoordinator.UpdateInstallOutcome.PERMISSION_REQUIRED ->
                                    "请允许安装未知应用后重试"
                                UpdateCoordinator.UpdateInstallOutcome.LAUNCHED_INSTALLER ->
                                    "已拉起安装程序"
                            }
                            updateMaintenance { it.copy(updateStatus = msg) }
                        }.onFailure { e ->
                            updateMaintenance { it.copy(updateStatus = "更新失败：${e.message}") }
                        }
                    } else {
                        updateMaintenance {
                            it.copy(
                                updateStatus = "已是最新 (v$curVersion)",
                                availableUpdateTag = null,
                            )
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val KEY_LAST_AUTO_UPDATE_CHECK_MS = "last_auto_update_check_at"
    }
}
