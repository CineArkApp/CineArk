package app.cineark.tv.feature.update

import app.cineark.tv.core.clientPlatform
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

internal object ReleaseAssetMatcher {
    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull ?: ""

    /** 语义化版本比较：remote > current 返回正数，相等返回 0，小于返回负数。 */
    internal fun compareSemVer(remoteTag: String, currentVersion: String): Int {
        val remote = parseSemVer(remoteTag)
        val current = parseSemVer(currentVersion)
        val maxLen = maxOf(remote.core.size, current.core.size)
        for (i in 0 until maxLen) {
            val r = remote.core.getOrElse(i) { 0 }
            val c = current.core.getOrElse(i) { 0 }
            if (r != c) return r.compareTo(c)
        }
        return when {
            remote.preRelease == null && current.preRelease == null -> 0
            remote.preRelease == null -> 1
            current.preRelease == null -> -1
            else -> comparePreRelease(remote.preRelease, current.preRelease)
        }
    }

    fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean =
        compareSemVer(remoteTag, currentVersion) > 0

    private data class ParsedSemVer(val core: List<Int>, val preRelease: String?)

    private fun parseSemVer(raw: String): ParsedSemVer {
        val trimmed = raw.trim().removePrefix("tv-").removePrefix("mobile-").removePrefix("v").removePrefix("V").substringBefore('+')
        val dashIdx = trimmed.indexOf('-')
        val corePart = if (dashIdx >= 0) trimmed.substring(0, dashIdx) else trimmed
        val prePart = if (dashIdx >= 0) trimmed.substring(dashIdx + 1).takeIf { it.isNotBlank() } else null
        val nums = corePart.split('.').map { seg ->
            seg.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }.ifEmpty { listOf(0) }
        return ParsedSemVer(nums, prePart)
    }

    private fun comparePreRelease(a: String, b: String): Int {
        val aParts = a.split('.')
        val bParts = b.split('.')
        val len = maxOf(aParts.size, bParts.size)
        for (i in 0 until len) {
            val ap = aParts.getOrNull(i) ?: return -1
            val bp = bParts.getOrNull(i) ?: return 1
            if (ap == bp) continue
            val an = ap.toIntOrNull()
            val bn = bp.toIntOrNull()
            return when {
                an != null && bn != null -> an.compareTo(bn)
                an != null -> -1
                bn != null -> 1
                else -> ap.compareTo(bp, ignoreCase = true)
            }
        }
        return 0
    }

    /** 识别发布包文件名中的端变体标记（tv / mobile / null=旧版通用包）。 */
    internal fun detectAssetFlavorTag(assetName: String): String? {
        val lower = assetName.trim().lowercase()
        return when {
            lower.contains("-tv-") || lower.contains("-tv.") ||
                lower.contains("_tv_") || lower.contains("_tv.") -> "tv"
            lower.contains("-mobile-") || lower.contains("-mobile.") ||
                lower.contains("_mobile_") || lower.contains("_mobile.") ||
                lower.contains("-app-") || lower.contains("-app.") ||
                lower.contains("_app_") || lower.contains("_app.") -> "mobile"
            else -> null
        }
    }

    // 发布时移动包使用短别名，避免旧版 TV 按完整 ABI 子串误选。仍兼容早期的全称。
    private val apkAbiNames = mapOf(
        "arm64-v8a" to listOf("arm64-v8a", "aarch64"),
        "armeabi-v7a" to listOf("armeabi-v7a", "armv7"),
        "x86_64" to listOf("x86_64"),
        "x86" to listOf("x86"),
    )

    private fun assetAbi(fileName: String): String? {
        val stem = fileName.lowercase().removeSuffix(".apk")
        return apkAbiNames.entries.firstOrNull { (_, names) ->
            names.any { stem.endsWith("-$it") || stem.endsWith("_$it") }
        }?.key
    }

    /** 按变体标记与设备支持 ABI 优先级挑选最佳 APK；若 Release 已区分端变体，严禁跨端安装。 */
    internal fun selectApkAsset(
        assets: List<GithubReleaseUpdater.ReleaseAsset>,
        supportedAbis: List<String>,
        flavorTag: String = clientPlatform.flavorTag,
    ): GithubReleaseUpdater.ReleaseAsset? {
        val apks = assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) && it.downloadUrl.isNotBlank()
        }
        if (apks.isEmpty()) return null
        val target = flavorTag.trim().lowercase().let { if (it == "app") "mobile" else it }
        if (target !in setOf("mobile", "tv")) return null
        val tagged = apks.any { detectAssetFlavorTag(it.name) != null }
        // 无变体标记的历史版本只发布过 TV，移动端不能将它作为自身升级包。
        val candidates = apks.filter { if (tagged) detectAssetFlavorTag(it.name) == target else target == "tv" }
        for (abi in supportedAbis) {
            val normalized = abi.trim().lowercase()
            if (normalized !in apkAbiNames) continue
            candidates.firstOrNull { assetAbi(it.name) == normalized }?.let { return it }
        }
        return candidates.firstOrNull {
            val name = it.name.lowercase().removeSuffix(".apk")
            name.endsWith("-universal") || name.endsWith("-all") ||
                name.endsWith("-$target") || (!tagged && name.matches(Regex("cineark-v?[0-9]+(?:[.][0-9]+)*")))
        }
    }

    /** 解析 GitHub Release 附件 SHA256SUMS.txt 中的所有有效文件名与校验摘要（保留原有顺序）。 */
    internal fun parseSha256Entries(content: String): Map<String, String> {
        if (content.isBlank()) return emptyMap()
        val entries = LinkedHashMap<String, String>()
        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val parts = line.split(Regex("\\s+"), limit = 2)
            if (parts.size < 2) continue
            val hash = parts[0].trim().lowercase()
            val fileName = parts[1].trim().removePrefix("*").substringAfterLast('/')
            if (fileName.isBlank() || fileName == "." || fileName == "..") continue
            if (hash.length == 64 && hash.all { it in '0'..'9' || it in 'a'..'f' }) {
                entries[fileName] = hash
            }
        }
        return entries
    }

    /** 解析 GitHub Release 附件 SHA256SUMS.txt 中指定文件名的校验摘要。 */
    internal fun parseSha256Sums(content: String, assetName: String): String? {
        if (content.isBlank() || assetName.isBlank()) return null
        val target = assetName.trim()
        return parseSha256Entries(content).entries
            .firstOrNull { (fileName, _) -> fileName.equals(target, ignoreCase = true) }
            ?.value
    }

    internal fun parseAssetsFromJson(rawJson: String): List<GithubReleaseUpdater.ReleaseAsset> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
        return parseAssets(root)
    }

    internal fun parseAssets(root: JsonObject): List<GithubReleaseUpdater.ReleaseAsset> {
        val arr = root["assets"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val o = elem as? JsonObject ?: return@mapNotNull null
            val name = o.str("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val url = o.str("browser_download_url").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val size = (o["size"] as? JsonPrimitive)?.longOrNull ?: 0L
            GithubReleaseUpdater.ReleaseAsset(name = name, downloadUrl = url, size = size)
        }
    }

}
