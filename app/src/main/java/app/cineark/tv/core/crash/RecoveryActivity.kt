package app.cineark.tv.core.crash

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import app.cineark.tv.app.MainActivity
import androidx.lifecycle.lifecycleScope
import app.cineark.tv.core.data.cache.LibraryCache
import app.cineark.tv.core.data.cache.db.ContentCacheDatabase
import app.cineark.tv.core.ui.theme.CineArkTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 连续启动异常时展示的恢复界面（exported=false, excludeFromRecents, noHistory）。
 * 恢复动作：清理可重建的 content_cache，复位恢复计数，重启 MainActivity。
 */
class RecoveryActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { CineArkTheme { RecoveryScreen(onRetry = { retry() }) } }
    }

    /** 清理可重建缓存 + 复位守卫 + 回主界面。 */
    private fun retry() {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { ContentCacheDatabase.get(this@RecoveryActivity).metadataCacheDao().clearAllTables() }
                runCatching { LibraryCache.clearAll(this@RecoveryActivity) }
                runCatching { File(cacheDir, "danmaku_cache").deleteRecursively() }
                runCatching { File(cacheDir, "bif_cache").deleteRecursively() }
            }
            StartupGuard.recoveryMode = false
            StartupGuard.recoveryCount = 0
            StartupGuard.write(this@RecoveryActivity, 0)
            val i = Intent(this@RecoveryActivity, MainActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            startActivity(i)
            finish()
        }
    }
}

@Composable
private fun RecoveryScreen(onRetry: () -> Unit) {
    val retryFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { retryFocus.requestFocus() } }
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("CineArk 启动遇到问题", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            Text("本地缓存可能已损坏，可清理后重试。", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onRetry,
                modifier = Modifier.focusRequester(retryFocus),
            ) { Text("清理缓存并重试") }
        }
    }
}

