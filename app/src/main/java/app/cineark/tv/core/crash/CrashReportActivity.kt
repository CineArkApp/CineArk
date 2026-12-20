package app.cineark.tv.core.crash

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.CineArkTheme
import java.io.File

/**
 * 崩溃详情展示页（独立 `:crash` 进程）：
 * 读取崩溃日志文件路径并展示可读的 Compose 崩溃卡片。
 */
class CrashReportActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val crashPath = intent.getStringExtra(CrashHandler.EXTRA_CRASH_FILE)
        val content = crashPath?.let { runCatching { File(it).readText() }.getOrNull() }
            ?: "未找到崩溃文件（" + (crashPath ?: "无路径") + "）"
        setContent { CineArkTheme { CrashReportScreen(content) } }
    }
}

@Composable
private fun CrashReportScreen(content: String) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("CineArk 发生崩溃", style = MaterialTheme.typography.headlineSmall)
            Text("崩溃详情已写入本地，可通过设置页导出上报。", style = MaterialTheme.typography.bodyMedium)
            Text(content, style = MaterialTheme.typography.bodySmall)
        }
    }

}
