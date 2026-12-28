package app.cineark.tv.feature.account

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.TvCardBorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 二维码图：有 URL 时渲染真实二维码（zxing），无则显示占位块。 */
@Composable
internal fun QrCodeImage(content: String?, modifier: Modifier = Modifier) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, content) {
        value = null
        if (!content.isNullOrBlank()) value = withContext(Dispatchers.Default) {
            runCatching { QrLoginServer.qrBitmap(content) }
                .onFailure { android.util.Log.e("QrCodeImage", "qr encode failed", it) }
                .getOrNull()
        }
    }
    Box(
        modifier = modifier
            .background(Color.White, AddAccountQrShape)
            .border(1.dp, TvCardBorder, AddAccountQrShape),
        contentAlignment = Alignment.Center,
    ) {
        val code = bitmap
        if (code != null) {
            Image(
                bitmap = code.asImageBitmap(),
                contentDescription = "添加账号二维码",
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text("二维码", color = CardIdleBg, style = MaterialTheme.typography.bodySmall)
        }
    }
}
