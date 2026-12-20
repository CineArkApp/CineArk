package app.cineark.tv.core.auth.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 账号头像配置模型。
 * - `null` 表示默认头像（使用媒体服务器用户头像或服务器品牌徽标）。
 * - [Emoji] 表示圆形底色 + 居中 Emoji 字符。
 * - [Library] 表示从在线图标目录选取的自定义图标（支持本地缓存）。
 */
@Serializable
sealed interface AccountAvatar {

    @Serializable
    @SerialName("emoji")
    data class Emoji(
        val character: String,
        val color: Long,
    ) : AccountAvatar

    @Serializable
    @SerialName("library")
    data class Library(
        val fileName: String = "",
        val catalogUrl: String = AccountAvatarPresets.DEFAULT_AVATAR_CATALOG_URL,
        val imageUrl: String,
        val name: String,
    ) : AccountAvatar
}

/** 媒体服务器备用线路配置。 */
@Serializable
data class ServerRoute(
    val id: String,
    val name: String,
    val url: String,
)

/** 在线图标目录响应根对象。 */
@Serializable
data class AccountIconCatalog(
    val icons: List<AccountLibraryIcon> = emptyList(),
)

/** 在线图标目录单条记录。 */
@Serializable
data class AccountLibraryIcon(
    val name: String,
    val url: String,
)

object AccountAvatarPresets {
    const val DEFAULT_AVATAR_CATALOG_URL =
        "https://cdn.jsdelivr.net/gh/RebornQ/Emby-icon-collection@main/lige47/QuanX-icon-rule/lige-emby-icon.json"

    val CATALOG_MIRROR_URLS: List<String> = listOf(
        DEFAULT_AVATAR_CATALOG_URL,
        "https://raw.githubusercontent.com/RebornQ/Emby-icon-collection/refs/heads/main/lige47/QuanX-icon-rule/lige-emby-icon.json",
    )

    /** CineArk 影院暖色与现代强调色 12 色板。 */
    val emojiColors: List<Long> = listOf(
        0xFFF5A623L,
        0xFFFF6B4AL,
        0xFFD97706L,
        0xFF0EA5E9L,
        0xFF14B8A6L,
        0xFF10B981L,
        0xFF6366F1L,
        0xFFEC4899L,
        0xFF8B5CF6L,
        0xFF64748BL,
        0xFFEAB308L,
        0xFFEF4444L,
    )

    /** CineArk 精选头像 Emoji 分组（5 组 × 12 枚）。 */
    val emojiCategories: List<Pair<String, List<String>>> = listOf(
        "影院" to listOf("🎬", "🍿", "🎞️", "🎧", "📺", "🎭", "🎟️", "🎙️", "🎵", "🎮", "📸", "✨"),
        "动物" to listOf("🦊", "🦉", "🐱", "🐶", "🐺", "🐻", "🐼", "🦁", "🐧", "🐬", "🦋", "🐢"),
        "美食" to listOf("☕", "🍵", "🍕", "🍜", "🍣", "🍔", "🥐", "🍩", "🍓", "🍑", "🥑", "🍋"),
        "自然" to listOf("🌙", "⭐", "☀️", "🔥", "🌊", "🌈", "❄️", "🍀", "🌸", "🌲", "🍁", "💎"),
        "探索" to listOf("🚀", "🧭", "⛵", "🪐", "✈️", "🏔️", "🏝️", "🏰", "🔭", "🗺️", "🎈", "⚡"),
    )

    const val EMOJI_SCHEME = "cineark-emoji"
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeAvatarOverride(avatar: AccountAvatar?): String =
        if (avatar == null) "" else json.encodeToString(AccountAvatar.serializer(), avatar)

    fun decodeAvatarOverride(raw: String?): AccountAvatar? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        return runCatching { json.decodeFromString(AccountAvatar.serializer(), text) }.getOrNull()
    }

    fun encodeRoutes(routes: List<ServerRoute>): String =
        if (routes.isEmpty()) "[]" else json.encodeToString(ListSerializer(ServerRoute.serializer()), routes)

    fun decodeRoutes(raw: String?): List<ServerRoute> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text == "[]") return emptyList()
        return runCatching { json.decodeFromString(ListSerializer(ServerRoute.serializer()), text) }.getOrDefault(emptyList())
    }

    /** 构造 `cineark-emoji://avatar?character=...&color=...` URI。 */
    fun emojiAvatarUri(character: String, color: Long): String {
        val encodedChar = URLEncoder.encode(character, "UTF-8")
        return "$EMOJI_SCHEME://avatar?character=$encodedChar&color=$color"
    }

    /** 解析 `cineark-emoji://avatar?character=...&color=...` 为 `(character, argbInt)`；非该协议返回 null。 */
    fun parseEmojiAvatarUri(uri: String?): Pair<String, Int>? {
        val raw = uri?.trim().orEmpty()
        if (!raw.startsWith("$EMOJI_SCHEME://", ignoreCase = true)) return null
        val query = raw.substringAfter('?', missingDelimiterValue = "")
        if (query.isEmpty()) return null
        var character: String? = null
        var colorLong: Long? = null
        query.split('&').forEach { part ->
            val key = part.substringBefore('=')
            val value = part.substringAfter('=', missingDelimiterValue = "")
            when (key) {
                "character" -> character = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrNull()
                "color" -> colorLong = value.toLongOrNull()
            }
        }
        val ch = character?.takeIf { it.isNotEmpty() } ?: return null
        val col = (colorLong ?: emojiColors.first()).toInt()
        return ch to col
    }

    /** 计算最终展示的头像模型 URL（本地图标缓存 > 远程 URL > Emoji URI > 服务器头像）。 */
    fun resolveEffectiveAvatarUrl(
        serverAvatarUrl: String?,
        avatarOverride: AccountAvatar?,
        filesDir: File? = null,
    ): String? = when (avatarOverride) {
        null -> serverAvatarUrl
        is AccountAvatar.Emoji -> emojiAvatarUri(avatarOverride.character, avatarOverride.color)
        is AccountAvatar.Library -> {
            val cached = if (filesDir != null && avatarOverride.fileName.isNotBlank()) {
                File(File(filesDir, "account-avatars"), avatarOverride.fileName).takeIf { it.isFile && it.length() > 0L }
            } else {
                null
            }
            cached?.toURI()?.toString() ?: avatarOverride.imageUrl.takeIf { it.isNotBlank() } ?: serverAvatarUrl
        }
    }
}
