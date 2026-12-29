package app.cineark.tv.feature.account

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
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * 服务器「添加线路 / 编辑线路」手机扫码填表服务。
 *
 * - 电视端启动随机端口本地 HTTP 服务（一次性会话 Token + 10 分钟有效期），生成 `http://<电视局域网IP>:<端口>/route/<token>` 二维码；
 * - 手机扫码打开填表页（线路地址 + 名称），提交 `POST /submit/<token>` 后电视自动保存并回调 [onResult]；
 * - 支持预填初始地址与名称（编辑线路场景），无新增第三方依赖。
 */
class QrAddRouteServer(
    private val callbackDispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    data class QrRouteResult(val url: String, val name: String)

    private val stateLock = Any()
    @Volatile
    private var serverSocket: ServerSocket? = null
    private var isShutdown = false
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "qr-route").apply { isDaemon = true } }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val generation = AtomicLong(0L)
    @Volatile
    private var startedAtMs: Long = 0L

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
        var newSocket: ServerSocket? = null
        return try {
            synchronized(stateLock) {
                if (isShutdown) return ""
            }
            val ip = QrLoginServer.localIpAddress()
            val socket = ServerSocket(0)
            newSocket = socket
            val prevSocket: ServerSocket?
            val token: String
            val gen: Long
            synchronized(stateLock) {
                if (isShutdown) {
                    runCatching { socket.close() }
                    return ""
                }
                this.initialUrl = initialUrl
                this.initialName = initialName
                this.isEditMode = isEdit
                token = UUID.randomUUID().toString().replace("-", "").take(16)
                gen = generation.incrementAndGet()
                startedAtMs = clockMs()
                prevSocket = serverSocket
                serverSocket = socket
            }
            runCatching { prevSocket?.close() }
            val url = "http://$ip:${socket.localPort}/route/$token"
            try {
                pool.execute {
                    try {
                        socket.use { ss ->
                            while (!ss.isClosed && generation.get() == gen) {
                                val client = ss.accept() ?: continue
                                try {
                                    pool.execute {
                                        runCatching { handleClient(client, token, gen, onResult) }
                                    }
                                } catch (_: Exception) {
                                    runCatching { client.close() }
                                }
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            } catch (_: Exception) {
                synchronized(stateLock) {
                    if (serverSocket === socket) {
                        generation.incrementAndGet()
                        serverSocket = null
                    }
                }
                runCatching { socket.close() }
                return ""
            }
            url
        } catch (_: Exception) {
            newSocket?.let { s ->
                synchronized(stateLock) {
                    if (serverSocket === s) {
                        generation.incrementAndGet()
                        serverSocket = null
                    }
                }
                runCatching { s.close() }
            }
            ""
        }
    }

    fun stop() {
        val toClose = synchronized(stateLock) {
            generation.incrementAndGet()
            val prev = serverSocket
            serverSocket = null
            prev
        }
        runCatching { toClose?.close() }
    }

    fun shutdown() {
        val toClose = synchronized(stateLock) {
            isShutdown = true
            generation.incrementAndGet()
            val prev = serverSocket
            serverSocket = null
            prev
        }
        runCatching { toClose?.close() }
        pool.shutdownNow()
        scope.cancel()
    }

    private fun isExpired(): Boolean = clockMs() - startedAtMs > TTL_MS

    private fun handleClient(
        socket: Socket,
        token: String,
        gen: Long,
        onResult: (QrRouteResult) -> Unit,
    ) {
        socket.use { s ->
            if (generation.get() != gen) return
            runCatching { s.soTimeout = SOCKET_TIMEOUT_MS }
            val input = s.getInputStream()
            val out = s.getOutputStream()
            val headBytes = readHeaderBlock(input) ?: return
            if (generation.get() != gen) return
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
            if (isExpired()) {
                respondHtml(out, 410, "Gone", "<h1>二维码已过期，请在电视刷新重试</h1>")
                return
            }

            when {
                method == "GET" && path == "/route/$token" -> {
                    respondHtml(out, 200, "OK", formPage(token, initialName, initialUrl, null))
                }
                method == "POST" && path == "/submit/$token" -> {
                    val rawLenHeader = headers["content-length"]
                    val len = if (rawLenHeader != null) {
                        val parsed = rawLenHeader.trim().toLongOrNull()
                        if (parsed == null || parsed < 0L) {
                            respondHtml(out, 400, "Bad Request", "<h1>Bad Request</h1>")
                            runCatching { s.shutdownOutput() }
                            return
                        }
                        if (parsed > MAX_BODY_BYTES.toLong()) {
                            respondHtml(out, 413, "Payload Too Large", "<h1>Payload Too Large</h1>")
                            runCatching { s.shutdownOutput() }
                            return
                        }
                        parsed.toInt()
                    } else {
                        0
                    }
                    if (headers["expect"]?.equals("100-continue", ignoreCase = true) == true) {
                        out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
                        out.flush()
                    }
                    val bodyBytes = readFixedBytes(input, len)
                    if (generation.get() != gen || isExpired()) return
                    val form = parseForm(bodyBytes.toString(Charsets.UTF_8))
                    val rawUrl = form["url"].orEmpty().trim()
                    val rawName = form["name"].orEmpty().trim()
                    when {
                        rawUrl.isEmpty() -> respondHtml(out, 200, "OK", formPage(token, rawName, rawUrl, "请填写线路地址。"))
                        rawName.isEmpty() -> respondHtml(out, 200, "OK", formPage(token, rawName, rawUrl, "请填写名称。"))
                        else -> {
                            if (generation.get() != gen) return
                            respondHtml(out, 200, "OK", savedPage(rawName, rawUrl))
                            scope.launch(callbackDispatcher) {
                                if (generation.get() == gen && !isExpired()) {
                                    onResult(QrRouteResult(rawUrl, rawName))
                                }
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
        while (buf.size() < MAX_HEADER_BYTES) {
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
        val head = "HTTP/1.1 $code $reason\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun formPage(token: String, name: String, url: String, error: String?): String {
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
                     justify-content:center;background:#0B0D12;color:#F4F6FA;padding:20px;
                     font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;}
                .card{width:100%;max-width:420px;padding:28px 24px;background:#151821;border:1px solid #262B3A;border-radius:18px;}
                h1{font-size:22px;margin:0 0 8px;}
                .sub{color:#9AA3B2;font-size:14px;line-height:1.5;margin:0 0 24px;}
                label{display:block;font-size:12px;color:#9AA3B2;margin-bottom:6px;}
                input{width:100%;padding:14px 16px;font-size:16px;
                      background:#0B0D12;border:1px solid #2B303E;border-radius:12px;color:#F4F6FA;
                      outline:none;margin-bottom:16px;}
                input:focus{border-color:#F5A623;}
                button{width:100%;padding:14px;font-size:16px;font-weight:600;margin-top:4px;
                       background:#F5A623;color:#0B0D12;border:none;border-radius:12px;cursor:pointer;}
                .err{color:#F87171;font-size:13px;margin:-8px 0 12px;}
              </style>
            </head>
            <body>
              <div class="card">
                <h1>$titleText</h1>
                <p class="sub">填写后提交，电视将自动保存。</p>
                <form method="post" action="/submit/$token">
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
                 justify-content:center;background:#0B0D12;color:#F4F6FA;padding:20px;
                 font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;}
            .card{width:100%;max-width:420px;padding:32px 24px;text-align:center;background:#151821;border:1px solid #262B3A;border-radius:18px;}
            h1{font-size:22px;margin:0 0 8px;}
            .sub{color:#9AA3B2;font-size:14px;line-height:1.5;margin:0 0 24px;}
            .url{color:#FFD166;word-break:break-all;font-size:14px;}
            .ok-icon{font-size:48px;margin-bottom:16px;color:#F5A623;}
          </style>
        </head>
        <body>
          <div class="card">
            <div class="ok-icon">✓</div>
            <h1>已保存</h1>
            <p class="sub">线路「${esc(name)}」已保存：<br><span class="url">${esc(url)}</span></p>
            <p class="sub" style="margin-bottom:0;">可关闭本页。</p>
          </div>
        </body>
        </html>
    """.trimIndent()

    private fun esc(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    companion object {
        const val TTL_MS = 10 * 60 * 1000L
        const val MAX_BODY_BYTES = 64 * 1024
        private const val MAX_HEADER_BYTES = 32 * 1024
        private const val SOCKET_TIMEOUT_MS = 10_000
    }
}
