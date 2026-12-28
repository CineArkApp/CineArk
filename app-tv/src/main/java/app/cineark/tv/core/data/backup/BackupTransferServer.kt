package app.cineark.tv.core.data.backup

import app.cineark.tv.core.data.net.localLanIpAddress
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * 局域网扫码备份与恢复 HTTP 服务。
 *
 * - 导出模式：二维码指向 `/export/<token>`，点击下载后请求 `/download/<token>` 即时返回备份 JSON。
 * - 恢复模式：二维码指向 `/restore/<token>`，上传 JSON 或 GZIP 备份到 `POST /upload/<token>`，
 *   电视端校验通过后弹出确认界面，确认前不会覆盖本地数据。
 */
class BackupTransferServer(
    private val callbackDispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    sealed interface Event {
        data class DownloadGenerating(val fileName: String) : Event
        data class DownloadStarted(val fileName: String, val sizeBytes: Long) : Event
        data class ValidatingUpload(val sizeBytes: Long) : Event
        data class Uploaded(val data: BackupManager.RestoreData, val sizeBytes: Int) : Event
        data class Expired(val message: String) : Event
        data class Error(val message: String) : Event
    }

    private val lifecycleLock = Any()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var shutdownRequested: Boolean = false

    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "cineark-backup-qr").apply { isDaemon = true } }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val generation = AtomicLong(0L)

    @Volatile
    private var activeToken: String = ""

    @Volatile
    private var startedAtMs: Long = 0L

    val port: Int get() = serverSocket?.localPort ?: -1

    fun startExport(
        snapshotProvider: suspend () -> String,
        onEvent: (Event) -> Unit,
    ): String {
        return startInternal(
            pathPrefix = "/export/",
            handler = { gen, method, path, _, _, out, token ->
                handleExportRequest(gen, method, path, out, token, snapshotProvider, onEvent)
            },
        )
    }

    fun startRestore(
        onEvent: (Event) -> Unit,
    ): String {
        return startInternal(
            pathPrefix = "/restore/",
            handler = { gen, method, path, headers, input, out, token ->
                handleRestoreRequest(gen, method, path, headers, input, out, token, onEvent)
            },
        )
    }

    private fun startInternal(
        pathPrefix: String,
        handler: (gen: Long, method: String, path: String, headers: Map<String, String>, input: InputStream, out: OutputStream, token: String) -> Unit,
    ): String {
        if (shutdownRequested) return ""
        val lanIp = runCatching { localLanIpAddress() }.getOrElse { return "" }
        return synchronized(lifecycleLock) {
            if (shutdownRequested) return@synchronized ""
            var boundSocket: ServerSocket? = null
            try {
                generation.incrementAndGet()
                runCatching { serverSocket?.close() }
                serverSocket = null
                val token = UUID.randomUUID().toString().replace("-", "").take(16)
                val gen = generation.incrementAndGet()
                activeToken = token
                startedAtMs = clockMs()
                val socket = ServerSocket(0)
                boundSocket = socket
                serverSocket = socket
                val url = "http://$lanIp:${socket.localPort}$pathPrefix$token"
                pool.execute {
                    try {
                        socket.use { ss ->
                            while (!ss.isClosed && generation.get() == gen) {
                                val client = ss.accept() ?: continue
                                try {
                                    pool.execute {
                                        runCatching {
                                            handleRawHttp(client, gen, token, handler)
                                        }
                                    }
                                } catch (_: Throwable) {
                                    runCatching { client.close() }
                                }
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
                url
            } catch (_: Throwable) {
                boundSocket?.let { socket ->
                    runCatching { socket.close() }
                    if (serverSocket === socket) serverSocket = null
                }
                ""
            }
        }
    }

    fun stop() {
        synchronized(lifecycleLock) {
            generation.incrementAndGet()
            runCatching { serverSocket?.close() }
            serverSocket = null
        }
    }

    fun shutdown() {
        synchronized(lifecycleLock) {
            shutdownRequested = true
            generation.incrementAndGet()
            runCatching { serverSocket?.close() }
            serverSocket = null
            pool.shutdownNow()
            scope.cancel()
        }
    }

    private fun dispatchEvent(gen: Long, onEvent: (Event) -> Unit, event: Event) {
        if (generation.get() != gen) return
        scope.launch(callbackDispatcher) {
            if (generation.get() == gen) {
                onEvent(event)
            }
        }
    }

    private fun isExpired(): Boolean = clockMs() - startedAtMs > TTL_MS

    private fun handleRawHttp(
        socket: Socket,
        gen: Long,
        token: String,
        handler: (gen: Long, method: String, path: String, headers: Map<String, String>, input: InputStream, out: OutputStream, token: String) -> Unit,
    ) {
        socket.use { s ->
            runCatching { s.soTimeout = SOCKET_TIMEOUT_MS }
            val input = s.getInputStream()
            val out = s.getOutputStream()
            val headBytes = readHeaderBlock(input) ?: return
            val lines = headBytes.toString(Charsets.UTF_8).split("\r\n")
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
            handler(gen, method, path, headers, input, out, token)
        }
    }

    private fun handleExportRequest(
        gen: Long,
        method: String,
        path: String,
        out: OutputStream,
        token: String,
        snapshotProvider: suspend () -> String,
        onEvent: (Event) -> Unit,
    ) {
        if (generation.get() != gen) return
        if (isExpired()) {
            respondText(out, 410, "Gone", "text/plain; charset=UTF-8", "二维码已过期，请重试。")
            dispatchEvent(gen, onEvent, Event.Expired("二维码已过期，请重试。"))
            return
        }
        when {
            method == "GET" && path == "/export/$token" -> {
                respondText(out, 200, "OK", "text/html; charset=UTF-8", exportHtml(token))
            }
            method == "GET" && path == "/download/$token" -> {
                val fileName = BackupManager.DEFAULT_FILE_NAME
                dispatchEvent(gen, onEvent, Event.DownloadGenerating(fileName))
                val payload = runCatching { runBlocking { snapshotProvider() } }.getOrElse { e ->
                    respondText(out, 500, "Internal Server Error", "text/plain; charset=UTF-8", "生成备份失败：${e.message}")
                    dispatchEvent(gen, onEvent, Event.Error("生成备份失败：${e.message}"))
                    return
                }
                if (generation.get() != gen) return
                val bytes = payload.toByteArray(Charsets.UTF_8)
                val head = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: application/json; charset=UTF-8\r\n")
                    append("Content-Disposition: attachment; filename=\"$fileName\"\r\n")
                    append("Content-Length: ${bytes.size}\r\n")
                    append("Cache-Control: no-store\r\n")
                    append("X-Content-Type-Options: nosniff\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(head.toByteArray(Charsets.US_ASCII))
                out.write(bytes)
                out.flush()
                dispatchEvent(gen, onEvent, Event.DownloadStarted(fileName, bytes.size.toLong()))
            }
            method != "GET" -> respondText(out, 405, "Method Not Allowed", "text/plain; charset=UTF-8", "Method Not Allowed")
            else -> respondText(out, 404, "Not Found", "text/plain; charset=UTF-8", "Not Found")
        }
    }

    private fun handleRestoreRequest(
        gen: Long,
        method: String,
        path: String,
        headers: Map<String, String>,
        input: InputStream,
        out: OutputStream,
        token: String,
        onEvent: (Event) -> Unit,
    ) {
        if (generation.get() != gen) return
        if (isExpired()) {
            respondText(out, 410, "Gone", "text/plain; charset=UTF-8", "二维码已过期，请重试。")
            dispatchEvent(gen, onEvent, Event.Expired("二维码已过期，请重试。"))
            return
        }
        when {
            method == "GET" && path == "/restore/$token" -> {
                respondText(out, 200, "OK", "text/html; charset=UTF-8", restoreHtml(token))
            }
            method == "POST" && path == "/upload/$token" -> {
                val len = headers["content-length"]?.trim()?.toLongOrNull()
                if (len == null || len <= 0L) {
                    respondText(out, 400, "Bad Request", "text/plain; charset=UTF-8", "缺少文件大小或文件为空。")
                    return
                }
                if (len > BackupManager.MAX_UPLOAD_BYTES.toLong()) {
                    respondText(out, 413, "Payload Too Large", "text/plain; charset=UTF-8", "备份文件超过 4 MiB。")
                    return
                }
                val contentLength = len.toInt()
                if (generation.get() != gen) return
                if (headers["expect"]?.equals("100-continue", ignoreCase = true) == true) {
                    out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    out.flush()
                }
                dispatchEvent(gen, onEvent, Event.ValidatingUpload(len))
                val rawBytes = readFixedBytes(input, contentLength)
                if (generation.get() != gen) return
                if (rawBytes.size != contentLength) {
                    respondText(out, 400, "Bad Request", "text/plain; charset=UTF-8", "读取备份失败，请重试。")
                    return
                }
                val parsed = runCatching { BackupManager.decodeBackupBytes(rawBytes) }.getOrElse { e ->
                    respondText(out, 400, "Bad Request", "text/plain; charset=UTF-8", "备份文件无效：${e.message}")
                    return
                }
                if (parsed.accounts.isEmpty() && parsed.settings.isEmpty()) {
                    respondText(out, 400, "Bad Request", "text/plain; charset=UTF-8", "备份为空。")
                    return
                }
                if (generation.get() != gen) return
                respondText(out, 200, "OK", "text/plain; charset=UTF-8", "已上传，请在电视确认。")
                dispatchEvent(gen, onEvent, Event.Uploaded(parsed, rawBytes.size))
            }
            method !in setOf("GET", "POST") -> respondText(out, 405, "Method Not Allowed", "text/plain; charset=UTF-8", "Method Not Allowed")
            else -> respondText(out, 404, "Not Found", "text/plain; charset=UTF-8", "Not Found")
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
        val data = ByteArray(len)
        var offset = 0
        while (offset < len) {
            val r = input.read(data, offset, len - offset)
            if (r <= 0) break
            offset += r
        }
        return if (offset == len) data else data.copyOf(offset)
    }

    private fun respondText(out: OutputStream, code: Int, reason: String, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun exportHtml(token: String): String = """
        <!doctype html>
        <html lang="zh"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <title>下载 CineArk 备份</title>
        <style>
          body{margin:0;background:#0B0D12;color:#F4F6FA;font-family:system-ui,-apple-system,sans-serif;display:grid;place-items:center;min-height:100vh}
          main{width:min(420px,calc(100% - 40px));background:#151821;padding:28px;border-radius:18px;border:1px solid #262B3A}
          h1{margin:0 0 10px;font-size:22px}
          button{width:100%;padding:14px;border:0;border-radius:12px;font-size:16px;font-weight:600;background:#F5A623;color:#0B0D12;cursor:pointer}
          p{color:#9AA3B2;line-height:1.6}.warn{color:#FFD166;font-size:14px}#status{min-height:24px;margin-bottom:0}
        </style></head><body><main>
          <h1>下载 CineArk 备份</h1>
          <p class="warn">含登录凭证，请妥善保管。</p>
          <button id="download">下载备份</button><p id="status"></p>
          <script>
            const button=document.getElementById('download'),status=document.getElementById('status');
            button.onclick=async()=>{button.disabled=true;status.textContent='生成中…';try{
              const response=await fetch('/download/$token',{cache:'no-store'});
              if(!response.ok)throw new Error(await response.text());
              const blob=await response.blob();
              const disposition=response.headers.get('Content-Disposition')||'';
              const name=/filename="([^"]+)"/.exec(disposition)?.[1]||'${BackupManager.DEFAULT_FILE_NAME}';
              const link=document.createElement('a');link.href=URL.createObjectURL(blob);link.download=name;link.click();
              setTimeout(()=>URL.revokeObjectURL(link.href),1000);status.textContent='已开始下载，可关闭页面。';
            }catch(error){status.textContent=error.message||'生成失败，请重试。';}finally{button.disabled=false;}};
          </script>
        </main></body></html>
    """.trimIndent()

    private fun restoreHtml(token: String): String = """
        <!doctype html>
        <html lang="zh"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <title>恢复 CineArk 备份</title>
        <style>
          body{margin:0;background:#0B0D12;color:#F4F6FA;font-family:system-ui,-apple-system,sans-serif;display:grid;place-items:center;min-height:100vh}
          main{width:min(420px,calc(100% - 40px));background:#151821;padding:28px;border-radius:18px;border:1px solid #262B3A}
          h1{margin:0 0 10px;font-size:22px}
          button,input{width:100%;padding:14px;margin-top:12px;box-sizing:border-box}
          input{background:#0B0D12;color:#F4F6FA;border:1px solid #2B303E;border-radius:12px}
          button{border:0;border-radius:12px;font-size:16px;font-weight:600;background:#F5A623;color:#0B0D12;cursor:pointer}
          p{color:#9AA3B2;line-height:1.6}.warn{color:#FFD166;font-size:14px}#status{min-height:24px;margin-bottom:0}
        </style></head><body><main>
          <h1>恢复 CineArk 备份</h1>
          <p class="warn">上传后需在电视确认才会生效。</p>
          <p>支持 .json / .gz 文件</p>
          <input id="file" type="file" accept=".json,.gz,application/json,application/gzip">
          <button id="upload">上传备份</button><p id="status"></p>
          <script>
            const button=document.getElementById('upload'),file=document.getElementById('file'),status=document.getElementById('status');
            button.onclick=async()=>{if(!file.files[0]){status.textContent='请先选择文件。';return;}
              button.disabled=true;status.textContent='上传校验中…';try{
                const response=await fetch('/upload/$token',{method:'POST',headers:{'Content-Type':'application/octet-stream'},body:file.files[0]});
                const message=await response.text();if(!response.ok)throw new Error(message);status.textContent=message;
              }catch(error){status.textContent=error.message||'上传失败，请重试。';}finally{button.disabled=false;}};
          </script>
        </main></body></html>
    """.trimIndent()

    companion object {
        const val TTL_MS = 10 * 60 * 1000L
        private const val SOCKET_TIMEOUT_MS = 10_000
    }
}
