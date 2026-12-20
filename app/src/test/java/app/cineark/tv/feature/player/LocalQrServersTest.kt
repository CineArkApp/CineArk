package app.cineark.tv.feature.player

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
        val server = QrLoginServer(callbackDispatcher = Dispatchers.Unconfined)
        try {
            val latch = CountDownLatch(1)
            var captured: QrLoginServer.QrLoginResult? = null
            val url = server.start { res ->
                captured = res
                latch.countDown()
            }
            assertTrue(url.startsWith("http://"))
            val localUrl = "http://127.0.0.1:${server.port}/"

            val getConn = URL(localUrl).openConnection() as HttpURLConnection
            assertEquals(200, getConn.responseCode)
            val getHtml = getConn.inputStream.bufferedReader(Charsets.UTF_8).readText()
            assertTrue(getHtml.contains("添加账号 — CineArk"))
            assertTrue(getHtml.contains("#F5A623"))
            assertTrue(getHtml.contains("#0B0D12"))

            val postBody = "url=http%3A%2F%2F192.168.1.20%3A8096&name=%E6%88%91%E7%9A%84%E5%BD%B1%E5%BA%93&user=alice&pass=secret"
            val postConn = (URL("${localUrl}submit").openConnection() as HttpURLConnection).apply {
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
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun qrAddRouteServerServesFormAndDispatchesSubmittedRoute() {
        val server = QrAddRouteServer(callbackDispatcher = Dispatchers.Unconfined)
        try {
            val latch = CountDownLatch(1)
            var captured: QrAddRouteServer.QrRouteResult? = null
            val url = server.start(initialUrl = "https://old.example.com", initialName = "旧线路", isEdit = true) { res ->
                captured = res
                latch.countDown()
            }
            assertTrue(url.startsWith("http://"))
            val localUrl = "http://127.0.0.1:${server.port}/"

            val getConn = (URL(localUrl).openConnection() as HttpURLConnection)
            assertEquals(200, getConn.responseCode)
            val getHtml = getConn.inputStream.bufferedReader().readText()
            assertTrue(getHtml.contains("编辑线路"))
            assertTrue(getHtml.contains("https://old.example.com"))
            assertTrue(getHtml.contains("#F5A623"))
            assertTrue(getHtml.contains("#0B0D12"))

            val badConn = (URL("${localUrl}submit").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                outputStream.use { it.write("url=&name=Test".toByteArray()) }
            }
            assertEquals(200, badConn.responseCode)
            assertTrue(badConn.inputStream.bufferedReader().readText().contains("请填写线路地址"))

            val postConn = (URL("${localUrl}submit").openConnection() as HttpURLConnection).apply {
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
        } finally {
            server.shutdown()
        }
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
}
