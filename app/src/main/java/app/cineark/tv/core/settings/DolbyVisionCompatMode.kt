package app.cineark.tv.core.settings

/**
 * 杜比视界 Profile 7 兼容模式：
 * - [NATIVE]：保留原始码流直出，解码异常时自动剥离 EL/RPU 并降级到基础层 HDR10；
 * - [CONVERT_P81]：剥离 NAL 63（EL 增强层）并用 libdovi 将 NAL 62（RPU）实时改写为 P8.1，若仍异常或屏幕不支持 DV 再自动回退 HDR10；
 * - [CONVERT_HDR10]：主动剥离 NAL 63（EL）与 NAL 62（RPU），按标准 10-bit HEVC HDR10 硬解。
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
        subtitle = "不改写码流（报错时自动剥离 EL/RPU 降级 HDR10）",
        description = "优先原样交给设备解码器；适合原生支持 P7 的高端盒子，其他设备触发报错后自动安全降级至 HDR10 基础层。",
    ),
    CONVERT_P81(
        prefValue = "p81",
        label = "P7 转 P8.1",
        shortLabel = "转 P8.1",
        subtitle = "推荐给支持 DV 的电视/盒子（libdovi 实时改写 RPU + 去 EL）",
        description = "实时剥离 P7 的增强层（NAL 63）并使用 libdovi 将 RPU 转为 P8.1，点亮杜比视界动态映射；若盒子仍失败则自动回退 HDR10。",
    ),
    CONVERT_HDR10(
        prefValue = "hdr10",
        label = "P7 转 HDR10",
        shortLabel = "转 HDR10",
        subtitle = "兼容性最高（主动剥离 EL/RPU，纯 HEVC 硬解）",
        description = "主动移除 P7 的增强层（NAL 63）与杜比元数据（NAL 62），交由标准 10-bit HEVC 硬解播放原生 HDR10 基础层。",
    ),
    ;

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
