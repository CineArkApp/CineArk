package app.cineark.tv.feature.player

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors

/**
 * 服务器「添加线路 / 编辑线路」手机扫码填表服务。
 *
 * - 电视端启动随机端口本地 HTTP 服务，生成 `http://<电视局域网IP>:<端口>/` 二维码；
 * - 手机扫码打开填表页（线路地址 + 名称），提交 `POST /submit` 后电视自动保存并回调 [onResult]；
 * - 支持预填初始地址与名称（编辑线路场景），无新增第三方依赖。
 */
class QrAddRouteServer(
    private val callbackDispatcher: CoroutineDispatcher = Dispatchers.Main,
) {
    data class QrRouteResult(val url: String, val name: String)

    private var serverSocket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "qr-route").apply { isDaemon = true } }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var initialUrl: String = ""
    @Volatile
    private var initialName: String = ""
    @Volatile
    private var isEditMode: Boolean = false

    val port: Int get() = serverSocket?.localPort ?: -1

    fun start(
        initialUrl: String = "",
        initialName: String = "",
        isEdit: Boolean = false,
        onResult: (QrRouteResult) -> Unit,
    ): String {
        return try {
            stop()
            this.initialUrl = initialUrl
            this.initialName = initialName
            this.isEditMode = isEdit
            val socket = ServerSocket(0)
            serverSocket = socket
            val url = "http://${QrLoginServer.localIpAddress()}:${socket.localPort}/"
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
        } catch (_: Exception) {
            ""
        }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    fun shutdown() {
        stop()
        pool.shutdownNow()
        scope.cancel()
    }

    private fun handleClient(socket: Socket, onResult: (QrRouteResult) -> Unit) {
        socket.use { s ->
            val input = s.getInputStream()
            val out = s.getOutputStream()
            val headBytes = readHeaderBlock(input) ?: return
            val headText = headBytes.toString(Charsets.UTF_8)
            val lines = headText.split("\r\n")
            val reqLine = lines.firstOrNull() ?: return
            val parts = reqLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val path = parts[1].substringBefore('?')

            val headers = HashMap<String, String>()
            for (i in 1 until lines.size) {
                val line = lines[i]
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
            }
            if (headers["expect"]?.equals("100-continue", ignoreCase = true) == true) {
                out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
                out.flush()
            }

            when {
                method == "GET" && path == "/" -> {
                    respondHtml(out, 200, "OK", formPage(initialName, initialUrl, null))
                }
                method == "POST" && path == "/submit" -> {
                    val len = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 64 * 1024) ?: 0
                    val bodyBytes = readFixedBytes(input, len)
                    val form = parseForm(bodyBytes.toString(Charsets.UTF_8))
                    val rawUrl = form["url"].orEmpty().trim()
                    val rawName = form["name"].orEmpty().trim()
                    when {
                        rawUrl.isEmpty() -> respondHtml(out, 200, "OK", formPage(rawName, rawUrl, "请填写线路地址。"))
                        rawName.isEmpty() -> respondHtml(out, 200, "OK", formPage(rawName, rawUrl, "请填写名称。"))
                        else -> {
                            respondHtml(out, 200, "OK", savedPage(rawName, rawUrl))
                            scope.launch(callbackDispatcher) {
                                onResult(QrRouteResult(rawUrl, rawName))
                            }
                        }
                    }
                }
                else -> respondHtml(out, 404, "Not Found", "<h1>404</h1>")
            }
        }
    }

    private fun readHeaderBlock(input: InputStream): ByteArray? {
        val buf = ByteArrayOutputStream(512)
        var state = 0
        while (buf.size() < 32 * 1024) {
            val b = input.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toByteArray()
            buf.write(b)
            state = when {
                b == '\r'.code && (state == 0 || state == 2) -> state + 1
                b == '\n'.code && (state == 1 || state == 3) -> state + 1
                else -> 0
            }
            if (state == 4) return buf.toByteArray()
        }
        return null
    }

    private fun readFixedBytes(input: InputStream, len: Int): ByteArray {
        if (len <= 0) return ByteArray(0)
        val data = ByteArray(len)
        var offset = 0
        while (offset < len) {
            val r = input.read(data, offset, len - offset)
            if (r <= 0) break
            offset += r
        }
        return if (offset == len) data else data.copyOf(offset)
    }

    private fun parseForm(body: String): Map<String, String> {
        if (body.isBlank()) return emptyMap()
        return body.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null else {
                val k = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrDefault(pair.substring(0, idx))
                val v = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrDefault(pair.substring(idx + 1))
                k to v
            }
        }.toMap()
    }

    private fun respondHtml(out: OutputStream, code: Int, reason: String, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code $reason\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun formPage(name: String, url: String, error: String?): String {
        val titleText = if (isEditMode) "编辑线路" else "添加线路"
        val errHtml = if (error != null) "<p class=\"err\">${esc(error)}</p>" else ""
        return """
            <!DOCTYPE html>
            <html lang="zh">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
              <title>$titleText — CineArk</title>
              <style>
                *{box-sizing:border-box;}
                body{margin:0;min-height:100vh;min-height:100svh;display:flex;align-items:center;
                     justify-content:center;background:#0e0e0f;color:#fff;
                     font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;}
                .card{width:100%;max-width:400px;padding:32px 24px;}
                h1{font-size:22px;margin:0 0 8px;}
                .sub{color:#9a9a9e;font-size:14px;line-height:1.5;margin:0 0 24px;}
                label{display:block;font-size:12px;color:#6c6c70;margin-bottom:6px;}
                input{width:100%;padding:14px 16px;font-size:16px;
                      background:#1c1c1e;border:1px solid #2e2e30;border-radius:12px;color:#fff;
                      outline:none;margin-bottom:16px;}
                input:focus{border-color:#6c6c70;}
                button{width:100%;padding:14px;font-size:16px;font-weight:600;margin-top:4px;
                       background:#fff;color:#0e0e0f;border:none;border-radius:12px;cursor:pointer;}
                .err{color:#cf6679;font-size:13px;margin:-8px 0 12px;}
              </style>
            </head>
            <body>
              <div class="card">
                <h1>$titleText</h1>
                <p class="sub">在手机上填写信息，提交后电视将自动保存。</p>
                <form method="post" action="/submit">
                  <label>线路地址</label>
                  <input name="url" type="text" inputmode="url" placeholder="https://example.com:8096"
                         value="${esc(url)}" autocomplete="off" autocorrect="off"
                         autocapitalize="none" spellcheck="false" required>
                  <label>名称</label>
                  <input name="name" type="text" placeholder="线路名称"
                         value="${esc(name)}" autocomplete="off" required>
                  $errHtml
                  <button type="submit">保存</button>
                </form>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun savedPage(name: String, url: String): String = """
        <!DOCTYPE html>
        <html lang="zh">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
          <title>已保存 — CineArk</title>
          <style>
            *{box-sizing:border-box;}
            body{margin:0;min-height:100vh;min-height:100svh;display:flex;align-items:center;
                 justify-content:center;background:#0e0e0f;color:#fff;
                 font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;}
            .card{width:100%;max-width:400px;padding:32px 24px;}
            h1{font-size:22px;margin:0 0 8px;}
            .sub{color:#9a9a9e;font-size:14px;line-height:1.5;margin:0 0 24px;}
            .url{color:#fff;word-break:break-all;font-size:14px;}
            .ok-icon{font-size:48px;margin-bottom:16px;}
          </style>
        </head>
        <body>
          <div class="card">
            <div class="ok-icon">✓</div>
            <h1>已保存</h1>
            <p class="sub">线路「${esc(name)}」已保存：<br><span class="url">${esc(url)}</span></p>
            <p class="sub" style="margin-bottom:0;">可以关闭此页面了。</p>
          </div>
        </body>
        </html>
    """.trimIndent()

    private fun esc(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
