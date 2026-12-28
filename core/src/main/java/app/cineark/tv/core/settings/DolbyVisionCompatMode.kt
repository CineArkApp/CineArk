package app.cineark.tv.core.settings

/**
 * 杜比视界 Profile 7 兼容模式：
 * - [NATIVE]：优先原样硬解；P7 解码失败时先自动尝试转 P8.1，仍不兼容再降级到 HDR10；
 * - [CONVERT_P81]：主动实时转为更通用的杜比视界 P8.1，播不了时自动回退 HDR10；
 * - [CONVERT_HDR10]：去掉杜比视界附加层，直接按标准 HDR10 硬解。
 */
enum class DolbyVisionCompatMode(
    val prefValue: String,
    val label: String,
    val shortLabel: String,
    val subtitle: String,
    val description: String,
) {
    NATIVE(
        prefValue = "native",
        label = "原生直出",
        shortLabel = "原生直出",
        subtitle = "原样解码，失败时自动降级 P8.1 / HDR10",
        description = "优先原样硬解；Profile 7 失败时先自动尝试转 P8.1，仍不兼容再回退 HDR10。",
    ),
    CONVERT_P81(
        prefValue = "p81",
        label = "P7 转 P8.1",
        shortLabel = "转 P8.1",
        subtitle = "实时转为 P8.1，支持杜比视界的设备推荐",
        description = "实时将 Profile 7 转为 P8.1；解码失败时自动回退 HDR10。",
    ),
    CONVERT_HDR10(
        prefValue = "hdr10",
        label = "P7 转 HDR10",
        shortLabel = "转 HDR10",
        subtitle = "转为标准 HDR10 硬解，兼容性最佳",
        description = "移除杜比视界层，以标准 HDR10 硬解，避免偏色。",
    ),
    ;

    fun subtitleFor(isTv: Boolean): String = subtitle

    fun descriptionFor(isTv: Boolean): String = description

    companion object {
        val DEFAULT: DolbyVisionCompatMode = NATIVE

        fun fromPrefValueOrNull(raw: String?): DolbyVisionCompatMode? {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.prefValue == normalized }
        }

        fun fromPrefValue(raw: String?): DolbyVisionCompatMode =
            fromPrefValueOrNull(raw) ?: DEFAULT
    }
}
