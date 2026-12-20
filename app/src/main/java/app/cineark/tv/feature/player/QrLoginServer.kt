package app.cineark.tv.feature.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Enumeration
import java.util.concurrent.Executors

/**
 * 添加账号局域网扫码登录 HTTP 服务。
 *
 * 工作流程：
 *  1. 电视起一个本地 HTTP 服务（随机端口），二维码内容 = http://<电视局域网IP>:<端口>/；
 *  2. 手机浏览器打开后显示填表页（服务器地址/用户名/密码）；
 *  3. 手机 POST /submit → 电视解析表单 → 自动保存+登录 → 电视跳首页，手机显示"已保存"。
 *
 * 壳实现：同一机制，表单字段 name/url/user/pass；成功后回调主线程 [QrLoginResult]。
 * 无新增依赖（zxing:core 仅生成 Bitmap，不引 UI 库）。
 */
class QrLoginServer(
    @Suppress("unused") private val context: Context? = null,
    private val callbackDispatcher: CoroutineDispatcher = Dispatchers.Main,
) {

    data class QrLoginResult(val serverUrl: String, val username: String, val password: String, val serverName: String)

    /** 当前会话；stop() 后可重新 start()。 */
    private var serverSocket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "qr-login").apply { isDaemon = true } }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var running = false

    val port: Int get() = serverSocket?.localPort ?: -1

    /** 电视局域网 IP（优先 192.168./10./172. 私有段；失败回 127.0.0.1）。 */
    fun localIpAddress(): String = Companion.localIpAddress()

    /** 启动本地服务；返回二维码内容 URL。重复调用先停旧再启新。 */
    fun start(onResult: (QrLoginResult) -> Unit): String {
        return try {
            stop()
            val socket = ServerSocket(0)
            serverSocket = socket
            running = true
            val url = "http://${localIpAddress()}:${socket.localPort}/"
            android.util.Log.i("QrLogin", "server started at $url")
            pool.execute {
                try {
                    socket.use { ss ->
                        while (!ss.isClosed) {
                            val client = ss.accept() ?: continue
                            pool.execute { handleClient(client, onResult) }
                        }
                    }
                } catch (_: Exception) {
                }
            }
            url
        } catch (e: Exception) {
            android.util.Log.e("QrLogin", "server start failed", e)
            ""
        }
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    fun shutdown() {
        stop()
        pool.shutdownNow()
        scope.cancel()
    }

    private fun handleClient(socket: Socket, onResult: (QrLoginResult) -> Unit) {
        socket.use { s ->
            val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val path = parts[1]
            // 读头部直到空行（POST 需读 body）。
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) headers[line.substring(0, idx).lowercase()] = line.substring(idx + 1).trim()
            }
            val out = s.getOutputStream()
            when {
                method == "GET" && (path == "/" || path.startsWith("/?")) -> {
                    respondHtml(out, 200, formPage(null))
                }
                method == "POST" && path == "/submit" -> {
                    val len = headers["content-length"]?.toIntOrNull() ?: 0
                    val body = if (len > 0) CharArray(len).also { buf ->
                        var read = 0
                        while (read < len) {
                            val r = reader.read(buf, read, len - read)
                            if (r < 0) break
                            read += r
                        }
                    }.concatToString() else ""
                    val form = parseForm(body)
                    val url = form["url"].orBlank()
                    val user = form["user"].orBlank()
                    val pass = form["pass"].orBlank()
                    val name = form["name"].orBlank().ifBlank { url }
                    when {
                        url.isEmpty() -> respondHtml(out, 200, formPage("请输入 API 地址。"))
                        user.isEmpty() -> respondHtml(out, 200, formPage("请输入用户名。", url, name))
                        else -> {
                            respondHtml(out, 200, savedPage(name, url))
                            scope.launch(callbackDispatcher) {
                                onResult(QrLoginResult(url, user, pass, name))
                            }
                        }
                    }
                }
                else -> respondHtml(out, 404, "<h1>404</h1>")
            }
        }
    }

    private fun parseForm(body: String): Map<String, String> {
        return body.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null else {
                val k = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrDefault(pair.substring(0, idx))
                val v = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrDefault(pair.substring(idx + 1))
                k to v
            }
        }.toMap()
    }

    private fun respondHtml(out: OutputStream, code: Int, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    /** 手机填表页（深色卡片表单）。 */
    private fun formPage(error: String?, url: String = "", name: String = ""): String {
        val errHtml = if (error != null) "<p class=\"err\">${esc(error)}</p>" else ""
        return """
            <!DOCTYPE html>
            <html lang="zh">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
              <title>添加账号 — CineArk</title>
              <style>
                *{box-sizing:border-box;}
                body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;
                     background:#0B0D12;color:#F4F6FA;font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;padding:20px;}
                .card{width:100%;max-width:420px;padding:28px 24px;background:#151821;border:1px solid #262B3A;border-radius:18px;}
                h1{font-size:22px;margin:0 0 8px;}
                .sub{color:#9AA3B2;font-size:14px;line-height:1.5;margin:0 0 24px;}
                label{display:block;font-size:12px;color:#9AA3B2;margin-bottom:6px;}
                input{width:100%;padding:14px 16px;font-size:16px;background:#0B0D12;border:1px solid #2B303E;
                      border-radius:12px;color:#F4F6FA;outline:none;margin-bottom:16px;}
                input:focus{border-color:#F5A623;}
                button{width:100%;padding:14px;font-size:16px;font-weight:600;margin-top:4px;
                       background:#F5A623;color:#0B0D12;border:none;border-radius:12px;cursor:pointer;}
                .err{color:#F87171;font-size:13px;margin:-8px 0 12px;}
              </style>
            </head>
            <body>
              <div class="card">
                <h1>添加账号</h1>
                <p class="sub">在手机上填写服务器信息，电视将自动保存并登录。</p>
                <form method="post" action="/submit">
                  <label>服务器地址</label>
                  <input name="url" type="text" inputmode="url" placeholder="192.168.1.100:8096" value="${esc(url)}" autocomplete="off" required>
                  <label>服务器名称（可选）</label>
                  <input name="name" type="text" placeholder="我的 Jellyfin" value="${esc(name)}" autocomplete="off">
                  <label>用户名</label>
                  <input name="user" type="text" autocomplete="username" required>
                  <label>密码</label>
                  <input name="pass" type="password" autocomplete="current-password">
                  $errHtml
                  <button type="submit">保存并登录</button>
                </form>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    /** 手机"已保存"页。 */
    private fun savedPage(name: String, url: String): String = """
        <!DOCTYPE html>
        <html lang="zh">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
          <title>已保存 — CineArk</title>
          <style>
            *{box-sizing:border-box;}
            body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;
                 background:#0B0D12;color:#F4F6FA;font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;padding:20px;}
            .card{width:100%;max-width:420px;padding:32px 24px;text-align:center;background:#151821;border:1px solid #262B3A;border-radius:18px;}
            .ok-icon{font-size:48px;margin-bottom:16px;color:#F5A623;}
            h1{font-size:22px;margin:0 0 8px;}
            .sub{color:#9AA3B2;font-size:14px;line-height:1.5;}
            .url{color:#FFD166;word-break:break-all;font-size:14px;}
          </style>
        </head>
        <body>
          <div class="card">
            <div class="ok-icon">✓</div>
            <h1>已保存</h1>
            <p class="sub">服务器「${esc(name)}」已保存：<br><span class="url">${esc(url)}</span></p>
            <p class="sub">电视正在登录，可以关闭此页面了。</p>
          </div>
        </body>
        </html>
    """.trimIndent()

    private fun esc(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun String?.orBlank(): String = this?.trim() ?: ""

    companion object {
        /** 电视局域网 IP（优先活跃网卡 192.168./10./172.16-31 私有段；失败回 127.0.0.1）。 */
        fun localIpAddress(): String {
            val fallback = runCatching { InetAddress.getByName(null).hostAddress }.getOrNull() ?: "127.0.0.1"
            val candidates = runCatching {
                val list = mutableListOf<String>()
                val ifaces: Enumeration<NetworkInterface> = NetworkInterface.getNetworkInterfaces()
                while (ifaces.hasMoreElements()) {
                    val iface = ifaces.nextElement()
                    if (runCatching { !iface.isUp || iface.isLoopback }.getOrDefault(false)) continue
                    val addrs: Enumeration<InetAddress> = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is java.net.Inet4Address && !addr.isLoopbackAddress) {
                            addr.hostAddress?.let { list.add(it) }
                        }
                    }
                }
                list
            }.getOrDefault(emptyList())
            return candidates.firstOrNull { ip ->
                ip.startsWith("192.168.") || ip.startsWith("10.") || isPrivate172(ip)
            } ?: candidates.firstOrNull() ?: fallback
        }

        private fun isPrivate172(ip: String): Boolean {
            if (!ip.startsWith("172.")) return false
            val second = ip.removePrefix("172.").substringBefore('.').toIntOrNull() ?: return false
            return second in 16..31
        }

        /** 把 URL 编成黑白二维码 Bitmap（白底黑块，手机扫得动）。 */
        fun qrBitmap(content: String, sizePx: Int = 512): Bitmap {
            val hints = mapOf(EncodeHintType.MARGIN to 1)
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val w = matrix.width
            val h = matrix.height
            // 逐像素直写，避免行打包移位把黑白写反。
            val pixels = IntArray(w * h)
            for (y in 0 until h) {
                val off = y * w
                for (x in 0 until w) {
                    pixels[off + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            bmp.setPixels(pixels, 0, w, 0, 0, w, h)
            return bmp
        }
    }
}
