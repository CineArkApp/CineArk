package app.cineark.tv.feature.player

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.cineark.tv.core.data.backup.BackupManager
import app.cineark.tv.core.data.backup.BackupPreview
import app.cineark.tv.core.data.backup.MobileBackupFiles
import app.cineark.tv.core.data.backup.RecentBackup
import app.cineark.tv.core.data.backup.mobileBackupName
import app.cineark.tv.core.ui.adaptive.ArkFormFactor
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.zip.ZipException

internal fun shouldUseMobileDocumentBackup(profile: ArkUiProfile): Boolean =
    profile.formFactor == ArkFormFactor.PHONE || profile.formFactor == ArkFormFactor.TABLET

internal fun resolveBackupRestoreSourceLabel(profile: ArkUiProfile): String =
    if (shouldUseMobileDocumentBackup(profile)) "本地备份文件" else "手机扫码上传"

internal class MobileBackupActions(
    val recent: RecentBackup?,
    val export: () -> Unit,
    val open: () -> Unit,
    val restoreRecent: () -> Unit,
    val share: () -> Unit,
    val exportLegacy: () -> Unit,
    val restoreLegacy: () -> Unit,
)

internal sealed interface BackupPrompt {
    data class Busy(val message: String) : BackupPrompt
    data class Notice(val title: String, val message: String) : BackupPrompt
    data class Restore(val preview: BackupPreview) : BackupPrompt
    data class Exported(val entry: RecentBackup) : BackupPrompt
    data class Share(val entry: RecentBackup) : BackupPrompt
}

private fun createBackupDocument(name: String) = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
    addCategory(Intent.CATEGORY_OPENABLE)
    type = "application/json"
    putExtra(Intent.EXTRA_TITLE, name)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        putExtra(
            DocumentsContract.EXTRA_INITIAL_URI,
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download"),
        )
    }
}

/** Keep the launchers above the settings category and responsive layout branches. */
@Composable
internal fun rememberMobileBackupActions(
    onRestore: (suspend (BackupManager.RestoreData) -> Result<BackupManager.BackupResult>)?,
    onSnapshot: (suspend () -> String)? = null,
): MobileBackupActions? {
    if (!shouldUseMobileDocumentBackup(LocalArkUiProfile.current)) return null
    val context = LocalContext.current
    val files = remember(context) { MobileBackupFiles(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var prompt by remember { mutableStateOf<BackupPrompt?>(null) }
    var recent by remember { mutableStateOf<RecentBackup?>(null) }
    var exportName by rememberSaveable { mutableStateOf("") }
    var exportingLegacy by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(files) {
        val saved = withContext(Dispatchers.IO) { files.recent() }
        if (recent == null) recent = saved
    }

    fun runTask(message: String, failure: String, work: suspend () -> BackupPrompt?) {
        if (prompt is BackupPrompt.Busy) return
        prompt = BackupPrompt.Busy(message)
        scope.launch {
            prompt = try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                BackupPrompt.Notice("操作失败", failure)
            }
        }
    }

    fun preview(failureMessage: String, load: () -> BackupPreview) {
        runTask("正在验证备份…", failureMessage) {
            try {
                BackupPrompt.Restore(withContext(Dispatchers.IO) { load() })
            } catch (_: IllegalArgumentException) {
                BackupPrompt.Notice("备份无效", "请选择有效的 CineArk 备份文件（支持 JSON 或 GZ，文件不能超过 4 MiB，解压后不能超过 16 MiB）。")
            } catch (_: ZipException) {
                BackupPrompt.Notice("备份无效", "所选压缩文件已损坏或不是有效的 CineArk 备份。")
            }
        }
    }

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            preview("无法读取所选备份文件，请确认文件可访问后重试。") { files.preview(uri) }
        }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) {
            runTask("正在保存备份…", "未能保存备份。请检查存储空间、文件权限和备份内容后重试。") {
                try {
                    val snapshot = if (exportingLegacy) null else checkNotNull(onSnapshot).invoke()
                    val saved = withContext(Dispatchers.IO) { files.save(uri, exportName, snapshot) }
                    recent = saved
                    BackupPrompt.Exported(saved)
                } catch (e: IllegalArgumentException) {
                    BackupPrompt.Notice("无法保存备份", e.message ?: "备份内容无效，请检查后重试。")
                }
            }
        }
    }

    fun launchPicker(launch: () -> Unit) {
        try {
            launch()
        } catch (_: Exception) {
            prompt = BackupPrompt.Notice("无法打开文件选择器", "请检查系统文件应用是否已启用。")
        }
    }

    fun export(legacy: Boolean) {
        exportingLegacy = legacy
        exportName = if (legacy) "CineArk_旧备份_${mobileBackupName().removePrefix("CineArk_")}" else mobileBackupName()
        launchPicker { create.launch(createBackupDocument(exportName)) }
    }

    fun share(entry: RecentBackup) {
        runTask("正在读取备份…", "上次导出的文件已无法访问（可能已移动、删除或权限失效），请重新导出备份后再分享。") {
            withContext(Dispatchers.IO) { files.preview(entry.uri) }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, entry.uri)
                putExtra(Intent.EXTRA_TITLE, entry.name)
                putExtra(Intent.EXTRA_SUBJECT, entry.name)
                clipData = ClipData.newUri(context.contentResolver, entry.name, entry.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "分享备份").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            null
        }
    }

    prompt?.let { current ->
        MobileBackupDialog(
            prompt = current,
            onDismiss = { prompt = null },
            onConfirm = {
                when (current) {
                    is BackupPrompt.Restore -> runTask("正在恢复备份…", "恢复失败，请检查备份文件后重试。") {
                        val result = checkNotNull(onRestore).invoke(current.preview.data).getOrThrow()
                        BackupPrompt.Notice("恢复成功", "已恢复 ${result.accountCount} 个账号和 ${result.settingCount} 项设置。")
                    }
                    is BackupPrompt.Exported -> prompt = BackupPrompt.Share(current.entry)
                    is BackupPrompt.Share -> share(current.entry)
                    is BackupPrompt.Notice -> prompt = null
                    is BackupPrompt.Busy -> Unit
                }
            },
        )
    }
    return MobileBackupActions(
        recent = recent,
        export = { export(false) },
        // Many file managers return text/plain or application/octet-stream. Validate the contents.
        open = { launchPicker { open.launch(arrayOf("*/*")) } },
        restoreRecent = {
            recent?.let {
                preview("上次导出的文件已无法访问（可能已移动、删除或权限失效），请点击「恢复备份」重新选择文件。") {
                    files.preview(it.uri)
                }
            }
        },
        share = { recent?.let { prompt = BackupPrompt.Share(it) } },
        exportLegacy = { export(true) },
        restoreLegacy = {
            preview("无法读取旧版备份文件，文件可能已损坏或已被清理。") {
                files.previewLegacy()
            }
        },
    )
}
