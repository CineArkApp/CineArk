package app.cineark.tv.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.player.MainViewModel
import app.cineark.tv.feature.player.QrLoginServer
import app.cineark.tv.feature.server.MediaServer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * 局域网扫码登录会话控制器：封装后台单线程启动、端口释放与防重入序列号。
 */
internal class QrLoginSessionController(
    context: Context,
    private val vm: MainViewModel,
    private val isActivityAlive: () -> Boolean,
    private val runOnUiThread: (() -> Unit) -> Unit,
    private val isOnAddAccountRoute: () -> Boolean,
    private val onLoginSuccess: (MediaServer) -> Unit,
) {
    private val qrLoginServer by lazy { QrLoginServer(context.applicationContext) }
    private val qrLoginStartSeq = AtomicLong(0L)
    private val qrLoginExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "qr-login-start").apply { isDaemon = true }
    }

    @Volatile
    private var qrLoginStarting = false

    var qrUrl by mutableStateOf<String?>(null)
        private set

    fun stop() {
        qrLoginStartSeq.incrementAndGet()
        qrLoginStarting = false
        qrUrl = null
        qrLoginServer.stop()
    }

    fun startAsync() {
        if (qrUrl != null || qrLoginStarting) return
        qrLoginStarting = true
        val seq = qrLoginStartSeq.incrementAndGet()
        android.util.Log.i("QrLogin", "startQrLoginAsync: launching seq=$seq")
        runCatching {
            qrLoginExecutor.execute {
                if (qrLoginStartSeq.get() != seq) return@execute
                val url = qrLoginServer.start { result ->
                    if (qrLoginStartSeq.get() != seq) return@start
                    val preparedUrl = result.serverUrl.trim().trimEnd('/')
                    val srv = MediaServer(
                        id = "srv-${System.currentTimeMillis()}",
                        name = result.serverName.ifBlank { preparedUrl },
                        baseUrl = preparedUrl,
                        type = ServerType.JELLYFIN,
                    )
                    vm.loginServer(srv, result.username, result.password) { logged ->
                        stop()
                        onLoginSuccess(logged)
                    }
                }
                if (qrLoginStartSeq.get() != seq) {
                    qrLoginServer.stop()
                    return@execute
                }
                runOnUiThread {
                    if (qrLoginStartSeq.get() != seq) return@runOnUiThread
                    qrLoginStarting = false
                    if (isActivityAlive() && isOnAddAccountRoute()) {
                        qrUrl = url.takeIf { it.isNotBlank() }
                        android.util.Log.i("QrLogin", "startQrLoginAsync: qrUrl set to $url")
                    } else {
                        stop()
                    }
                }
            }
        }.onFailure {
            if (qrLoginStartSeq.get() == seq) qrLoginStarting = false
        }
    }

    fun shutdown() {
        qrLoginStartSeq.incrementAndGet()
        qrLoginExecutor.shutdownNow()
        qrLoginServer.shutdown()
    }
}
