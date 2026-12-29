package app.cineark.tv.core.settings

import app.cineark.tv.core.clientPlatform
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ThirdPartyNoticesAssetTest {

    @Test
    fun thirdPartyNoticesAssetExistsAndContainsRequiredLicenses() {
        val noticeFile = File("src/main/assets/licenses/THIRD_PARTY_NOTICES.txt")
        assertTrue("Missing THIRD_PARTY_NOTICES.txt at ${noticeFile.path}", noticeFile.isFile)

        val content = noticeFile.readText(Charsets.UTF_8)
        assertTrue("THIRD_PARTY_NOTICES.txt should not be blank", content.isNotBlank())
        listOf("GPL-3.0", "libass", "Apache License 2.0", "Media3").forEach { keyword ->
            assertTrue("Expected '$keyword' in THIRD_PARTY_NOTICES.txt", content.contains(keyword))
        }
        if (clientPlatform.isTv) {
            assertTrue("Expected spdif muxer in TV THIRD_PARTY_NOTICES.txt", content.contains("spdif muxer", ignoreCase = true))
            assertTrue("Expected ZXing in TV THIRD_PARTY_NOTICES.txt", content.contains("ZXing", ignoreCase = true))
        } else {
            assertFalse("Mobile THIRD_PARTY_NOTICES.txt must not list TV-only spdif muxer", content.contains("spdif", ignoreCase = true))
            assertFalse("Mobile THIRD_PARTY_NOTICES.txt must not list TV-only ZXing", content.contains("zxing", ignoreCase = true))
        }
    }
}
