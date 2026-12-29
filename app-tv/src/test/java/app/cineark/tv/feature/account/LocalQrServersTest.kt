package app.cineark.tv.feature.account

import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.backup.BackupManager
import app.cineark.tv.core.data.backup.BackupTransferServer
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

class LocalQrServersTest {

    @Test
    fun qrLoginServerServesAmberGoldFormAndSavedPage() {
        var nowMs = 100_000L
        val server = QrLoginServer(
            callbackDispatcher = Dispatchers.Unconfined,
            clockMs = { nowMs },
        )
        try {
            val latch = CountDownLatch(1)
            var captured: QrLoginServer.QrLoginResult? = null
            val url = server.start { res ->
                captured = res
                latch.countDown()
            }
            assertTrue(url.startsWith("http://"))
            assertTrue(url.contains("/login/"))
            val token = url.substringAfterLast('/')
            val base = "http://127.0.0.1:${server.port}"

            // 无 Token 根路径应拒绝（404）
            val noTokenConn = URL("$base/").openConnection() as HttpURLConnection
            assertEquals(404, noTokenConn.responseCode)

            val getConn = URL("$base/login/$token").openConnection() as HttpURLConnection
            assertEquals(200, getConn.responseCode)
            val getHtml = getConn.inputStream.bufferedReader(Charsets.UTF_8).readText()
            assertTrue(getHtml.contains("添加账号 — CineArk"))
            assertTrue(getHtml.contains("/submit/$token"))
            assertTrue(getHtml.contains("#F5A623"))
            assertTrue(getHtml.contains("#0B0D12"))

            // 超出 64 KiB 上限（含恶意大 Content-Length）应立刻返回 413 而不分配超大数组致 OOM
            val oversizeStatus = java.net.Socket("127.0.0.1", server.port).use { sock ->
                sock.soTimeout = 3_000
                val req = "POST /submit/$token HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 100000000\r\n\r\n"
                sock.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                sock.getOutputStream().flush()
                sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine().orEmpty()
            }
            assertTrue("应返回 413：$oversizeStatus", oversizeStatus.contains("413"))

            val postBody = "url=http%3A%2F%2F192.168.1.20%3A8096&name=%E6%88%91%E7%9A%84%E5%BD%B1%E5%BA%93&user=alice&pass=secret"
            val postConn = (URL("$base/submit/$token").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                outputStream.use { it.write(postBody.toByteArray(Charsets.UTF_8)) }
            }
            assertEquals(200, postConn.responseCode)
            val postHtml = postConn.inputStream.bufferedReader(Charsets.UTF_8).readText()
            assertTrue(postHtml.contains("服务器「我的影库」已保存"))
            assertTrue(postHtml.contains("#F5A623"))
            assertTrue(postHtml.contains("#FFD166"))
            assertTrue(postHtml.contains("#0B0D12"))
            assertTrue(latch.await(3, TimeUnit.SECONDS))
            assertEquals("http://192.168.1.20:8096", captured?.serverUrl)
            assertEquals("我的影库", captured?.serverName)
            assertEquals("alice", captured?.username)
            assertEquals("secret", captured?.password)

            // 过期后应返回 410 Gone
            nowMs += QrLoginServer.TTL_MS + 1L
            val expiredConn = URL("$base/login/$token").openConnection() as HttpURLConnection
            assertEquals(410, expiredConn.responseCode)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun qrLoginServerRejectsOverflowOrInvalidContentLengthAndSuppressesCallbackAfterStop() {
        val server = QrLoginServer(callbackDispatcher = Dispatchers.Unconfined)
        try {
            val callbackCount = java.util.concurrent.atomic.AtomicInteger(0)
            val url = server.start { callbackCount.incrementAndGet() }
            val token = url.substringAfterLast('/')
            val port = server.port

            // 1) Content-Length > Int.MAX_VALUE（9999999999）必须返回 413 且不得提前发送 100 Continue
            val overflowStatus = java.net.Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 3_000
                val req = "POST /submit/$token HTTP/1.1\r\n" +
                    "Host: 127.0.0.1\r\n" +
                    "Expect: 100-continue\r\n" +
                    "Content-Length: 9999999999\r\n\r\n"
                sock.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                sock.getOutputStream().flush()
                sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine().orEmpty()
            }
            assertTrue("超 Int.MAX_VALUE 应返回 413：$overflowStatus", overflowStatus.contains("413"))

            // 2) 非法 Content-Length（abc）必须返回 400 且不得提前发送 100 Continue
            val invalidStatus = java.net.Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 3_000
                val req = "POST /submit/$token HTTP/1.1\r\n" +
                    "Host: 127.0.0.1\r\n" +
                    "Expect: 100-continue\r\n" +
                    "Content-Length: abc\r\n\r\n"
                sock.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                sock.getOutputStream().flush()
                sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine().orEmpty()
            }
            assertTrue("非法 Content-Length 应返回 400：$invalidStatus", invalidStatus.contains("400"))

            // 3) 头部包含 \r\r\n\r\n 边界时也能正常解析返回 200
            val crEdgeStatus = java.net.Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 3_000
                val req = "GET /login/$token HTTP/1.1\r\nHost: 127.0.0.1\r\r\n\r\n"
                sock.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                sock.getOutputStream().flush()
                sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine().orEmpty()
            }
            assertTrue("\\r\\r\\n\\r\\n 边界应正常返回 200：$crEdgeStatus", crEdgeStatus.contains("200"))

            // 4) 在途 POST 请求收到头之后调用 stop()，再写入请求体不得触发 onResult 回调
            val bodyBytes = "url=http%3A%2F%2F192.168.1.99%3A8096&name=Late&user=bob&pass=pw".toByteArray(Charsets.UTF_8)
            java.net.Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 3_000
                val headersOnly = "POST /submit/$token HTTP/1.1\r\n" +
                    "Host: 127.0.0.1\r\n" +
                    "Content-Length: ${bodyBytes.size}\r\n\r\n"
                val out = sock.getOutputStream()
                out.write(headersOnly.toByteArray(Charsets.US_ASCII))
                out.flush()
                Thread.sleep(60)

                server.stop()

                runCatching {
                    out.write(bodyBytes)
                    out.flush()
                }
                val respLine = runCatching {
                    sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine()
                }.getOrNull()
                assertTrue("stop() 后的在途 POST 不得返回 200：$respLine", respLine == null || !respLine.contains("200"))
            }
            Thread.sleep(50)
            assertEquals("stop() 后不得触发 onResult 回调", 0, callbackCount.get())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun qrAddRouteServerServesFormAndDispatchesSubmittedRoute() {
        var nowMs = 1_000_000L
        val server = QrAddRouteServer(
            callbackDispatcher = Dispatchers.Unconfined,
            clockMs = { nowMs },
        )
        try {
            val latch = CountDownLatch(1)
            var captured: QrAddRouteServer.QrRouteResult? = null
            val url = server.start(initialUrl = "https://old.example.com", initialName = "旧线路", isEdit = true) { res ->
                captured = res
                latch.countDown()
            }
            assertTrue(url.startsWith("http://") && url.contains("/route/"))
            val token = url.substringAfterLast('/')
            assertEquals(16, token.length)
            val base = "http://127.0.0.1:${server.port}"

            // 无 Token 根路径与错误 Token 不得暴露预填线路或接受跨站盲交
            assertEquals(404, (URL("$base/").openConnection() as HttpURLConnection).responseCode)
            val unauthPost = (URL("$base/submit").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                outputStream.use { it.write("url=https://evil.example.com&name=Evil".toByteArray()) }
            }
            assertEquals(404, unauthPost.responseCode)

            val getConn = (URL("$base/route/$token").openConnection() as HttpURLConnection)
            assertEquals(200, getConn.responseCode)
            val getHtml = getConn.inputStream.bufferedReader().readText()
            assertTrue(getHtml.contains("编辑线路"))
            assertTrue(getHtml.contains("https://old.example.com"))
            assertTrue(getHtml.contains("/submit/$token"))
            assertTrue(getHtml.contains("#F5A623"))
            assertTrue(getHtml.contains("#0B0D12"))

            // 超出 64 KiB Content-Length 必须返回 413
            java.net.Socket("127.0.0.1", server.port).use { sock ->
                sock.soTimeout = 3000
                val req = "POST /submit/$token HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: ${QrAddRouteServer.MAX_BODY_BYTES + 1}\r\nConnection: close\r\n\r\n"
                sock.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                sock.getOutputStream().flush()
                val statusLine = sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine().orEmpty()
                assertTrue("超限请求应返回 413：$statusLine", statusLine.contains("413"))
            }

            val badConn = (URL("$base/submit/$token").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                outputStream.use { it.write("url=&name=Test".toByteArray()) }
            }
            assertEquals(200, badConn.responseCode)
            assertTrue(badConn.inputStream.bufferedReader().readText().contains("请填写线路地址"))

            val postConn = (URL("$base/submit/$token").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                outputStream.use {
                    it.write("url=https%3A%2F%2Fmedia.example.com%3A8443&name=%E5%85%AC%E7%BD%91%E7%BA%BF%E8%B7%AF".toByteArray())
                }
            }
            assertEquals(200, postConn.responseCode)
            val postHtml = postConn.inputStream.bufferedReader().readText()
            assertTrue(postHtml.contains("已保存"))
            assertTrue(latch.await(3, TimeUnit.SECONDS))
            assertEquals("https://media.example.com:8443", captured?.url)
            assertEquals("公网线路", captured?.name)

            // 过期后返回 410 Gone 且不再触发回调
            nowMs += QrAddRouteServer.TTL_MS + 1L
            assertEquals(410, (URL("$base/route/$token").openConnection() as HttpURLConnection).responseCode)
        } finally {
            server.shutdown()
        }
        // Starting after shutdown must return empty and leave no bound port leaked
        assertEquals("", server.start(initialUrl = "https://late.example.com") {})
        assertEquals(-1, server.port)
    }

    @Test
    fun backupTransferServerExportsJsonAndValidatesJsonAndGzipUploads() {
        val sampleJson = BackupManager.encodeSnapshot(
            accounts = listOf(
                ServerAccount(
                    serverId = "s-qr",
                    userId = "u-1",
                    name = "家庭服务器",
                    baseUrl = "http://192.168.1.10:8096",
                    accessToken = "tok-1",
                    type = ServerType.JELLYFIN,
                    username = "alice",
                ),
            ),
            prefsMap = mapOf("danmaku_enabled" to true),
            appVersion = "0.1.0",
            createdAtUtc = "2026-12-20T08:00:00Z",
        )

        val exportServer = BackupTransferServer(callbackDispatcher = Dispatchers.Unconfined)
        try {
            val startedLatch = CountDownLatch(1)
            val exportUrl = exportServer.startExport(
                snapshotProvider = { sampleJson },
                onEvent = { ev -> if (ev is BackupTransferServer.Event.DownloadStarted) startedLatch.countDown() },
            )
            val token = exportUrl.substringAfterLast('/')
            val base = "http://127.0.0.1:${exportServer.port}"

            val pageConn = URL("$base/export/$token").openConnection() as HttpURLConnection
            assertEquals(200, pageConn.responseCode)
            assertTrue(pageConn.inputStream.bufferedReader().readText().contains("下载 CineArk 备份"))

            val dlConn = URL("$base/download/$token").openConnection() as HttpURLConnection
            assertEquals(200, dlConn.responseCode)
            assertTrue(dlConn.getHeaderField("Content-Disposition").contains("cineark-backup.json"))
            val downloaded = dlConn.inputStream.bufferedReader().readText()
            assertEquals(sampleJson, downloaded)
            assertTrue(startedLatch.await(3, TimeUnit.SECONDS))
        } finally {
            exportServer.shutdown()
        }

        val restoreServer = BackupTransferServer(callbackDispatcher = Dispatchers.Unconfined)
        try {
            val uploadedList = mutableListOf<BackupManager.RestoreData>()
            val latch = CountDownLatch(2)
            val restoreUrl = restoreServer.startRestore { ev ->
                if (ev is BackupTransferServer.Event.Uploaded) {
                    uploadedList += ev.data
                    latch.countDown()
                }
            }
            val token = restoreUrl.substringAfterLast('/')
            val base = "http://127.0.0.1:${restoreServer.port}"

            val pageConn = URL("$base/restore/$token").openConnection() as HttpURLConnection
            assertEquals(200, pageConn.responseCode)
            assertTrue(pageConn.inputStream.bufferedReader().readText().contains("恢复 CineArk 备份"))

            val badConn = (URL("$base/upload/$token").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                outputStream.use { it.write("{broken".toByteArray()) }
            }
            assertEquals(400, badConn.responseCode)

            val jsonConn = (URL("$base/upload/$token").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                outputStream.use { it.write(sampleJson.toByteArray(Charsets.UTF_8)) }
            }
            assertEquals(200, jsonConn.responseCode)

            val gzBytes = ByteArrayOutputStream().also { baos ->
                GZIPOutputStream(baos).use { it.write(sampleJson.toByteArray(Charsets.UTF_8)) }
            }.toByteArray()
            val gzConn = (URL("$base/upload/$token").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                outputStream.use { it.write(gzBytes) }
            }
            assertEquals(200, gzConn.responseCode)

            assertTrue(latch.await(3, TimeUnit.SECONDS))
            assertEquals(2, uploadedList.size)
            assertNotNull(uploadedList[0].accounts.firstOrNull { it.serverId == "s-qr" })
            assertEquals(true, uploadedList[1].settings["danmaku_enabled"])
        } finally {
            restoreServer.shutdown()
        }
    }

    @Test
    fun backupTransferServerHandlesShutdownStopsStaleEventsAndDefers100Continue() {
        val server = BackupTransferServer(callbackDispatcher = Dispatchers.Unconfined)
        try {
            val events = java.util.concurrent.CopyOnWriteArrayList<BackupTransferServer.Event>()
            val validatingLatch = CountDownLatch(1)
            val url = server.startRestore { ev ->
                events += ev
                if (ev is BackupTransferServer.Event.ValidatingUpload) validatingLatch.countDown()
            }
            val token = url.substringAfterLast('/')
            val port = server.port

            // 1) 错误 token + Expect: 100-continue：绝不提前回 100 Continue，直接返回 404
            val wrongTokenResp = java.net.Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 3_000
                val req = "POST /upload/wrong-token HTTP/1.1\r\n" +
                    "Host: 127.0.0.1\r\n" +
                    "Expect: 100-continue\r\n" +
                    "Content-Length: 10\r\n\r\n"
                sock.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                sock.getOutputStream().flush()
                sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine().orEmpty()
            }
            assertTrue("错误 token 不得发送 100 Continue 且应返回 404：$wrongTokenResp", wrongTokenResp.contains("404"))

            // 2) 超大 Content-Length + Expect: 100-continue：绝不提前回 100 Continue，直接返回 413
            val oversizeResp = java.net.Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 3_000
                val req = "POST /upload/$token HTTP/1.1\r\n" +
                    "Host: 127.0.0.1\r\n" +
                    "Expect: 100-continue\r\n" +
                    "Content-Length: 9999999999\r\n\r\n"
                sock.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                sock.getOutputStream().flush()
                sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine().orEmpty()
            }
            assertTrue("超大 Content-Length 不得发送 100 Continue 且应返回 413：$oversizeResp", oversizeResp.contains("413"))

            // 3) 在途上传收到头进入校验后调用 stop()，再写入合法备份体不得返回 200 或派发 Uploaded / 新事件
            val validBody = BackupManager.encodeSnapshot(
                accounts = emptyList(),
                prefsMap = mapOf("danmaku_enabled" to true),
                appVersion = "0.1.0",
                createdAtUtc = "2026-12-20T08:00:00Z",
            ).toByteArray(Charsets.UTF_8)
            java.net.Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 3_000
                val req = "POST /upload/$token HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: ${validBody.size}\r\n\r\n"
                sock.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                sock.getOutputStream().flush()
                assertTrue("应先收到 ValidatingUpload 事件", validatingLatch.await(3, TimeUnit.SECONDS))
                server.stop()
                val countAfterStop = events.size
                runCatching {
                    sock.getOutputStream().write(validBody)
                    sock.getOutputStream().flush()
                }
                val respLine = runCatching {
                    sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine()
                }.getOrNull()
                assertTrue("stop() 后的在途上传不得返回 200：$respLine", respLine == null || !respLine.contains("200"))
                Thread.sleep(50)
                assertTrue("stop() 后不得派发 Uploaded：$events", events.none { it is BackupTransferServer.Event.Uploaded })
                assertEquals("stop() 后不得再派发任何旧世代事件：$events", countAfterStop, events.size)
            }

            // 4) shutdown() 后再次启动返回空字符串且 port == -1
            server.shutdown()
            assertEquals("", server.startExport(snapshotProvider = { "{}" }, onEvent = {}))
            assertEquals(-1, server.port)
            assertEquals("", server.startRestore(onEvent = {}))
            assertEquals(-1, server.port)
        } finally {
            server.shutdown()
        }
    }
}
