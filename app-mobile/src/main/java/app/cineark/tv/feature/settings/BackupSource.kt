package app.cineark.tv.feature.settings

import app.cineark.tv.core.ui.adaptive.ArkFormFactor
import app.cineark.tv.core.ui.adaptive.ArkUiProfile

internal fun shouldUseMobileDocumentBackup(profile: ArkUiProfile): Boolean =
    profile.formFactor == ArkFormFactor.PHONE || profile.formFactor == ArkFormFactor.TABLET

internal fun resolveBackupRestoreSourceLabel(profile: ArkUiProfile): String =
    if (shouldUseMobileDocumentBackup(profile)) "本地备份文件" else "手机扫码上传"
