package app.cineark.tv.feature.player.dv

import androidx.compose.runtime.Immutable
import app.cineark.tv.core.settings.DolbyVisionCompatMode

/** 播放时实际生效的杜比视界输出路径。 */
enum class ActiveDvOutputPath {
    NATIVE,
    CONVERTED_P81,
    CONVERTED_HDR10,
    FALLBACK_HDR10,
}

/** libdovi 从 RPU 帧头识别的增强层类型。 */
enum class DetectedDvElType {
    UNKNOWN,
    NONE,
    MEL,
    FEL,
}

/** 播放器运行态杜比视界兼容快照（供 OSD 胶囊与播放信息 HUD 展示）。 */
@Immutable
data class DolbyVisionRuntimeState(
    val configuredMode: DolbyVisionCompatMode = DolbyVisionCompatMode.NATIVE,
    val activePath: ActiveDvOutputPath = ActiveDvOutputPath.NATIVE,
    val sourceProfile: String? = null,
    val elType: DetectedDvElType = DetectedDvElType.UNKNOWN,
    val fallbackReason: String? = null,
    val isBaseLayerActive: Boolean = (activePath == ActiveDvOutputPath.CONVERTED_HDR10),
) {
    fun formatHudSummary(baseCodec: String = "HEVC"): String? = when (activePath) {
        ActiveDvOutputPath.NATIVE -> null
        ActiveDvOutputPath.CONVERTED_P81 -> {
            val prefix = if (configuredMode == DolbyVisionCompatMode.NATIVE) "自动降级 P8.1" else "libdovi 转 P8.1"
            when (elType) {
                DetectedDvElType.FEL -> "$prefix（已剥离 FEL 增强层）"
                DetectedDvElType.MEL -> "$prefix（已剥离 MEL 增强层）"
                else -> if (configuredMode == DolbyVisionCompatMode.NATIVE) "P7 失败已自动转 P8.1" else "libdovi 实时转 P8.1"
            }
        }
        ActiveDvOutputPath.CONVERTED_HDR10 -> "P7 转 HDR10（已剥离 EL/RPU）"
        ActiveDvOutputPath.FALLBACK_HDR10 -> "$baseCodec 硬解（已剥离 EL/RPU，${fallbackReason ?: "异常自动降级"}）"
    }
}
