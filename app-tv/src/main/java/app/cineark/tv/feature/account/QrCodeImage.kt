package app.cineark.tv.feature.account

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 二维码图：有 URL 时渲染真实二维码（zxing），无则显示加载占位。 */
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
            .clip(AddAccountQrShape)
            .background(Color.White, AddAccountQrShape)
            .border(1.dp, CineArkGlassBorder, AddAccountQrShape)
            .padding(10.dp),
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
            CircularProgressIndicator(
                color = CardIdleBg,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(26.dp),
            )
        }
    }
}
