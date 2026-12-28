package app.cineark.tv.core.data

import android.content.SharedPreferences
import androidx.core.content.edit

/** 恢复备份和清理账号必须检查落盘结果。KTX edit(commit = true) 不返回提交结果。 */
inline fun SharedPreferences.commitChecked(
    failureMessage: String,
    change: SharedPreferences.Editor.() -> Unit,
) {
    var committed = false
    edit(commit = true) {
        change()
        committed = commit()
    }
    check(committed) { failureMessage }
}
