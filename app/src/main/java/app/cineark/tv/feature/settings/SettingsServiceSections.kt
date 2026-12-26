package app.cineark.tv.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowQrLogin
import app.cineark.tv.feature.account.MobileBackupActions
import app.cineark.tv.feature.account.MobileBackupRows

@Composable
internal fun LibraryServicesContent(
    s: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    railFocus: FocusRequester,
    searchSourceFocus: FocusRequester,
    homeChartLayoutsFocus: FocusRequester,
    tmdbStatus: String?,
    onTestTmdb: () -> Unit,
    onInspect: (SettingInspectorInfo) -> Unit,
    onOpenSearchSource: () -> Unit,
    onOpenHomeChartLayouts: () -> Unit,
) {
    SettingsSectionCard("媒体库与搜索", accent, onInspect, railFocus) {
        stepper(
            label = "默认排序方式",
            options = LIBRARY_SORT_OPTIONS,
            current = s.libraryDefaultSort,
            description = "媒体库列表默认排列顺序。",
            onSelect = { store?.setLibraryDefaultSort(it) },
        )
        toggle(
            label = "跨服务器搜索",
            subtitle = "同时搜索全部已添加账号",
            checked = s.crossServerSearch,
            description = "聚合所有已添加服务器的搜索结果。",
            onBadge = "多服聚合",
            offBadge = "仅当前服",
            onChange = { store?.setCrossServerSearch(it) },
        )
        toggle(
            label = "独立账户模式",
            subtitle = "仅显示当前账号的历史、收藏、媒体库与搜索",
            checked = s.isolatedAccountMode,
            description = "适合家庭成员共用设备，隔离不同账号的观看记录与搜索范围。",
            onBadge = "家庭独立",
            offBadge = "个人多服",
            onChange = { store?.setIsolatedAccountMode(it) },
        )
        drill(
            label = "搜索来源",
            summary = formatSearchSourceSummary(s.searchSource),
            badgeText = "多选",
            description = "选择检索本地媒体库与 TMDb。",
            modifier = Modifier.focusRequester(searchSourceFocus),
            onClick = onOpenSearchSource,
        )
        toggle(
            label = "首页影视榜单",
            subtitle = "开启后拉取 TMDB / 豆瓣榜单",
            checked = s.homeRankings,
            description = "默认关闭以减少外网请求，开启后在首页展示热门与高分榜单。",
            onBadge = "显示",
            offBadge = "隐藏",
            onChange = { store?.setHomeRankings(it) },
        )
        drill(
            label = "榜单卡片版式",
            summary = formatHomeChartLayoutsSummary(s.homeChartLayouts),
            badgeText = formatHomeChartLayoutsBadge(s.homeChartLayouts, s.homeRankings),
            description = "配置各榜单的横版 16:9 / 竖版 2:3 样式。",
            hint = "进入配置",
            modifier = Modifier.focusRequester(homeChartLayoutsFocus),
            onClick = onOpenHomeChartLayouts,
        )
        toggle(
            label = "媒体后台预取",
            subtitle = "闲时预拉取详情与海报",
            checked = s.mediaPrefetch,
            description = "提前预取影片资料，提升浏览流畅度。",
            onChange = { store?.setMediaPrefetch(it) },
        )
    }

    SettingsSectionCard(title = "TMDb 元数据服务", accent = accent) {
        var keyInput by remember(s.tmdbApiKey) { mutableStateOf(s.tmdbApiKey) }
        var savedHint by remember { mutableStateOf<String?>(null) }

        SettingsDeferredTextField(
            value = keyInput,
            onValueChange = {
                keyInput = it
                savedHint = null
            },
            label = "TMDb API Key / Bearer Token",
            placeholder = "留空使用内置 Key 或维基兜底",
            accent = accent,
            leftFocusTarget = railFocus,
            onDoneCommit = {
                store?.setTmdbApiKey(keyInput)
                savedHint = if (keyInput.trim().isBlank()) "已清空" else "已保存"
            },
            onFocusInspect = {
                onInspect(
                    SettingInspectorInfo(
                        section = "TMDb 元数据服务",
                        title = "TMDb API 密钥",
                        description = "填写个人 Key 或 Token 提升刮削稳定性。",
                        valueBadge = if (s.tmdbApiKey.isNotBlank()) "已配置" else "未配置",
                        hint = "确定输入",
                    ),
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingCompactActionButton(
                label = "保存 API Key",
                badge = savedHint ?: if (s.tmdbApiKey.isNotBlank()) "已存" else null,
                icon = Icons.Rounded.Save,
                accent = accent,
                primary = true,
                leftFocusTarget = railFocus,
                modifier = Modifier.weight(1f),
                inspector = SettingInspectorInfo(
                    section = "TMDb 元数据服务",
                    title = "保存 API Key",
                    description = "保存到本机设置。",
                    valueBadge = savedHint ?: if (s.tmdbApiKey.isNotBlank()) "已配置" else "未配置",
                ),
                onInspect = onInspect,
                onClick = {
                    store?.setTmdbApiKey(keyInput)
                    savedHint = if (keyInput.trim().isBlank()) "已清空" else "已保存"
                },
            )
            SettingCompactActionButton(
                label = "测试连接",
                icon = Icons.Rounded.WifiFind,
                accent = accent,
                primary = false,
                modifier = Modifier.weight(1f),
                inspector = SettingInspectorInfo(
                    section = "TMDb 元数据服务",
                    title = "测试连接",
                    description = "保存并检测 TMDb 连通性。",
                    valueBadge = tmdbStatus ?: "待测试",
                    hint = "发起测试",
                ),
                onInspect = onInspect,
                onClick = {
                    store?.setTmdbApiKey(keyInput)
                    onTestTmdb()
                },
            )
        }
        if (!tmdbStatus.isNullOrBlank()) {
            SettingsStatusBanner(text = tmdbStatus, accent = accent)
        }
        SettingInfoStrip(
            items = listOf(
                "API 地址" to "api.themoviedb.org/3",
                "图片节点" to "image.tmdb.org",
            ),
        )
    }
}

@Composable
internal fun DataAboutContent(
    mobileBackup: MobileBackupActions? = null,
    settings: AppSettingsStore.Settings,
    store: AppSettingsStore?,
    accent: Color,
    railFocus: FocusRequester,
    backupStatus: String?,
    localBackupExists: Boolean,
    cacheStatus: String?,
    updateStatus: String?,
    licensesFocus: FocusRequester,
    onOpenLicenses: () -> Unit,
    onQrDownloadBackup: () -> Unit,
    onQrRestoreBackup: () -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onClearCache: () -> Unit,
    onCheckUpdate: () -> Unit,
    onInspect: (SettingInspectorInfo) -> Unit,
) {
    val showQrBackup = resolveShouldShowQrLogin(LocalArkUiProfile.current)
    SettingsSectionCard("备份与恢复", accent, onInspect, railFocus) {
        if (mobileBackup != null) {
            MobileBackupRows(mobileBackup, localBackupExists, accent)
            return@SettingsSectionCard
        }
        if (showQrBackup) {
            action(
                label = "扫码导出备份",
                subtitle = "局域网扫码保存到手机",
                icon = Icons.Rounded.QrCode2,
                description = "同一局域网下扫码导出账号与设置。",
                hint = "展开二维码",
                onClick = onQrDownloadBackup,
            )
            action(
                label = "扫码恢复备份",
                subtitle = "扫码上传，电视确认后恢复",
                icon = Icons.Rounded.UploadFile,
                description = "校验后需在电视端确认覆盖。",
                hint = "展开二维码",
                onClick = onQrRestoreBackup,
            )
        }
        action(
            label = "导出到本机",
            subtitle = "写入 cineark-backup.json",
            icon = Icons.Rounded.Save,
            description = "保存账号与设置到本机目录。",
            hint = "立即导出",
            onClick = onExportBackup,
        )
        action(
            label = "从本机恢复",
            subtitle = "读取 cineark-backup.json",
            icon = Icons.Rounded.FolderOpen,
            statusTag = if (localBackupExists) "已有备份" else "无文件",
            statusHighlight = localBackupExists,
            description = "含登录凭证，请妥善保管。",
            valueBadge = if (localBackupExists) "已有本机文件" else "无本机文件",
            hint = "立即恢复",
            onClick = onRestoreBackup,
        )
        if (!backupStatus.isNullOrBlank()) {
            SettingsStatusBanner(text = backupStatus, accent = accent)
        }
    }

    SettingsSectionCard("媒体缓存", accent, onInspect, railFocus) {
        action(
            label = "清除本地缓存",
            subtitle = "清理元数据、弹幕、海报与缩略图缓存",
            icon = Icons.Rounded.CleaningServices,
            statusTag = cacheStatus ?: "清理",
            description = "仅清缓存，不影响账号、设置与观影记录。",
            valueBadge = cacheStatus ?: "待清理",
            hint = "立即清理",
            onClick = onClearCache,
        )
    }

    SettingsSectionCard("应用更新与关于", accent, onInspect, railFocus) {
        toggle(
            label = "启动自动检查更新",
            subtitle = "启动时静默检查 GitHub Releases",
            checked = settings.autoCheckUpdate,
            description = "冷启动后静默检查新版本。",
            onBadge = "已开启",
            offBadge = "已关闭",
            onChange = { store?.setAutoCheckUpdate(it) },
        )
        action(
            label = "检查应用更新",
            subtitle = updateStatus ?: "检查 GitHub Releases 新版本",
            icon = Icons.Rounded.SystemUpdate,
            statusTag = if (updateStatus.isNullOrBlank()) "检查" else null,
            description = "自动匹配设备 ABI 并校验 SHA-256 后安装。",
            valueBadge = updateStatus ?: "点击检查",
            hint = "立即检查",
            onClick = onCheckUpdate,
        )
        action(
            label = "开源许可与声明",
            subtitle = "GPL-3.0 与第三方组件致谢",
            icon = Icons.Rounded.Description,
            statusTag = "GPL-3.0",
            description = "查看 GPL-3.0 协议与第三方开源组件声明。",
            valueBadge = "GPL-3.0",
            hint = "查看声明",
            modifier = Modifier.focusRequester(licensesFocus),
            onClick = onOpenLicenses,
        )
        val crashContext = LocalContext.current
        val latestCrashFile = remember(crashContext) {
            app.cineark.tv.core.crash.CrashHandler.latestCrashFile(crashContext)
        }
        action(
            label = "最近崩溃日志",
            subtitle = if (latestCrashFile != null) "有异常退出记录，点击查看" else "暂无崩溃记录",
            icon = Icons.Rounded.Description,
            statusTag = if (latestCrashFile != null) "可查看" else "正常",
            statusHighlight = latestCrashFile != null,
            description = "异常退出时保存在 crashes/latest.json，可一键复制。",
            valueBadge = if (latestCrashFile != null) "已记录" else "无记录",
            hint = if (latestCrashFile != null) "查看日志" else "运行正常",
            onClick = {
                if (latestCrashFile != null) {
                    runCatching {
                        crashContext.startActivity(
                            android.content.Intent(
                                crashContext,
                                app.cineark.tv.core.crash.CrashReportActivity::class.java,
                            ).putExtra(
                                app.cineark.tv.core.crash.CrashHandler.EXTRA_CRASH_FILE,
                                latestCrashFile.absolutePath,
                            ),
                        )
                    }
                }
            },
        )
        SettingInfoStrip(
            items = listOf(
                "当前版本" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                "项目标识" to BuildConfig.APPLICATION_ID,
                "开源协议" to "GPL-3.0",
            ),
        )
    }
}
