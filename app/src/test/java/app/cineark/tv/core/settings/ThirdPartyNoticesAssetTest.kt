package app.cineark.tv.core.settings

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ThirdPartyNoticesAssetTest {

    @Test
    fun thirdPartyNoticesAssetExistsAndContainsRequiredLicenses() {
        val candidates = listOf(
            File("src/main/assets/licenses/THIRD_PARTY_NOTICES.txt"),
            File("app/src/main/assets/licenses/THIRD_PARTY_NOTICES.txt"),
        )
        val noticeFile = candidates.firstOrNull { it.isFile }
            ?: error("Missing THIRD_PARTY_NOTICES.txt in ${candidates.map { it.path }}")

        val content = noticeFile.readText(Charsets.UTF_8)
        assertTrue("THIRD_PARTY_NOTICES.txt should not be blank", content.isNotBlank())
        listOf("GPL-3.0", "libass", "Apache License 2.0", "Media3").forEach { keyword ->
            assertTrue("Expected '$keyword' in THIRD_PARTY_NOTICES.txt", content.contains(keyword))
        }
    }
}
