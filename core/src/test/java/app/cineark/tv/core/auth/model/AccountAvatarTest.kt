package app.cineark.tv.core.auth.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class AccountAvatarTest {

    @Test
    fun emojiAndLibraryAvatarRoundTripJson() {
        val emoji = AccountAvatar.Emoji(character = "🎬", color = 0xFFF5A623L)
        val encodedEmoji = AccountAvatarPresets.encodeAvatarOverride(emoji)
        assertEquals(emoji, AccountAvatarPresets.decodeAvatarOverride(encodedEmoji))

        assertEquals("", AccountAvatarPresets.DEFAULT_AVATAR_CATALOG_URL)
        val lib = AccountAvatar.Library(
            fileName = "icon_abc.png",
            catalogUrl = "https://example.com/catalog.json",
            imageUrl = "https://example.com/emby.png",
            name = "测试图标",
        )
        val encodedLib = AccountAvatarPresets.encodeAvatarOverride(lib)
        assertEquals(lib, AccountAvatarPresets.decodeAvatarOverride(encodedLib))

        assertEquals("", AccountAvatarPresets.encodeAvatarOverride(null))
        assertNull(AccountAvatarPresets.decodeAvatarOverride(""))
        assertNull(AccountAvatarPresets.decodeAvatarOverride("not-json"))
    }

    @Test
    fun serverRoutesRoundTripJson() {
        val routes = listOf(
            ServerRoute(id = "r1", name = "内网直连", url = "http://192.168.1.10:8096"),
            ServerRoute(id = "r2", name = "公网域名", url = "https://media.example.com"),
        )
        val encoded = AccountAvatarPresets.encodeRoutes(routes)
        assertEquals(routes, AccountAvatarPresets.decodeRoutes(encoded))
        assertEquals("[]", AccountAvatarPresets.encodeRoutes(emptyList()))
        assertEquals(emptyList<ServerRoute>(), AccountAvatarPresets.decodeRoutes("[]"))
    }

    @Test
    fun emojiUriRoundTripsAndResolvesEffectiveAvatar() {
        val uri = AccountAvatarPresets.emojiAvatarUri("🚀", 0xFF0EA5E9L)
        val parsed = AccountAvatarPresets.parseEmojiAvatarUri(uri)
        assertEquals("🚀" to 0xFF0EA5E9L.toInt(), parsed)
        assertNull(AccountAvatarPresets.parseEmojiAvatarUri("https://example.com/avatar.png"))

        assertEquals(
            "https://srv/avatar",
            AccountAvatarPresets.resolveEffectiveAvatarUrl("https://srv/avatar", null),
        )
        assertEquals(
            uri,
            AccountAvatarPresets.resolveEffectiveAvatarUrl("https://srv/avatar", AccountAvatar.Emoji("🚀", 0xFF0EA5E9L)),
        )

        val tmpDir = java.nio.file.Files.createTempDirectory("avatar_test").toFile()
        try {
            val avatarDir = File(tmpDir, "account-avatars").apply { mkdirs() }
            val localFile = File(avatarDir, "cached.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val libWithFile = AccountAvatar.Library(
                fileName = "cached.png",
                imageUrl = "https://remote/icon.png",
                name = "Icon",
            )
            assertEquals(
                localFile.toURI().toString(),
                AccountAvatarPresets.resolveEffectiveAvatarUrl("https://srv/avatar", libWithFile, tmpDir),
            )
            val libRemoteOnly = libWithFile.copy(fileName = "missing.png")
            assertEquals(
                "https://remote/icon.png",
                AccountAvatarPresets.resolveEffectiveAvatarUrl("https://srv/avatar", libRemoteOnly, tmpDir),
            )
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
