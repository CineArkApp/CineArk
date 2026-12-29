package app.cineark.tv.core.crash

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class StartupGuardTest {

    private fun testApp(root: File): Application = object : Application() {
        override fun getFilesDir(): File = root
    }

    @Test
    fun cleanStartupMarkOkAndExternalKillsDoNotEnterRecovery() {
        val dir = Files.createTempDirectory("startup_guard_clean").toFile()
        try {
            val app = testApp(dir)
            val pidFile = StartupGuard.pidFile(app)

            // 1) 正常启动 -> markOk -> 读回 0
            StartupGuard.write(app, 0)
            StartupGuard.markOk(app)
            assertTrue(StartupGuard.startupCompleted)
            assertEquals(0, StartupGuard.recoveryCount)
            assertFalse(StartupGuard.recoveryMode)
            assertEquals(0, StartupGuard.readFile(pidFile, StartupGuard.VERSION))
            assertEquals("ok", pidFile.readText())

            // 2) 多次在 markOk 前被外部强杀（首行为数字 PID）：每次均停留在 1，不误进恢复模式
            repeat(3) {
                pidFile.writeText("12345\n${StartupGuard.VERSION}\n1")
                assertEquals(1, StartupGuard.readFile(pidFile, StartupGuard.VERSION))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun consecutiveStartupCrashesTriggerRecoveryWhilePostStartupCrashDoesNot() {
        val dir = Files.createTempDirectory("startup_guard_crash").toFile()
        try {
            val app = testApp(dir)
            val pidFile = StartupGuard.pidFile(app)

            // 1) 首帧前连续两次未捕获崩溃：retry(1) -> recovery(2)
            assertEquals(1, StartupGuard.onUncaughtCrashFile(pidFile, previousCount = 0, currentVersion = "1.0.0"))
            assertTrue(pidFile.readText().startsWith("retry\n1.0.0\n1"))
            assertEquals(1, StartupGuard.readFile(pidFile, "1.0.0"))

            assertEquals(2, StartupGuard.onUncaughtCrashFile(pidFile, previousCount = 1, currentVersion = "1.0.0"))
            assertTrue(pidFile.readText().startsWith("recovery\n1.0.0\n2"))
            assertEquals(2, StartupGuard.readFile(pidFile, "1.0.0"))

            // 2) 版本升级后自动重置为 0
            assertEquals(0, StartupGuard.readFile(pidFile, "2.0.0"))

            // 3) 首帧确认（markOk）后的运行期崩溃不得改写 ok 文件或置 recoveryMode
            StartupGuard.markOk(app)
            StartupGuard.onUncaughtCrash(app)
            assertEquals("ok", pidFile.readText())
            assertEquals(0, StartupGuard.recoveryCount)
            assertFalse(StartupGuard.recoveryMode)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun crashHandlerSanitizesCredentialsTokensAndUserinfoWhilePreservingStackFrames() {
        val raw = """
            java.io.IOException: HTTP 403 for https://alice:hunter2@emby.example.com:8920/emby/Videos/42/stream?Static=true&api_key=sec_ret_123&MediaSourceId=99
            X-Emby-Token: tok_999888
            Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.secretpayload
                at app.cineark.tv.feature.player.PlayerController.prepare(PlayerController.kt:142)
        """.trimIndent()
        val sanitized = CrashHandler.sanitizeCrashText(raw)
        assertFalse(sanitized.contains("sec_ret_123"))
        assertFalse(sanitized.contains("hunter2"))
        assertFalse(sanitized.contains("tok_999888"))
        assertFalse(sanitized.contains("eyJhbGciOiJIUzI1NiJ9.secretpayload"))
        assertTrue(sanitized.contains("api_key=[REDACTED]"))
        assertTrue(sanitized.contains("https://[REDACTED]@emby.example.com:8920"))
        assertTrue(sanitized.contains("PlayerController.prepare(PlayerController.kt:142)"))
    }
}
