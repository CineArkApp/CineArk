package app.cineark.tv.feature.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import app.cineark.tv.core.ui.theme.CineArkPalette

/**
 * 「Cinema Control Deck · 影院控制台」精简 6 大分类。
 * 一屏完整容纳无需滚动左栏，每类自带低饱和强调色与矢量图标。
 */
enum class SettingsCategory(
    val label: String,
    val subtitle: String,
    val accent: Color,
    val icon: ImageVector,
) {
    DisplayVisual("界面与视觉", "首页、海报与焦点", CineArkPalette.SettingsCategories.DisplayVisual, Icons.Rounded.Palette),
    PlaybackDecode("播放与解码", "画质、音频与字幕", CineArkPalette.SettingsCategories.PlaybackDecode, Icons.Rounded.PlayCircle),
    ControlsSkip("播控与跳过", "快进与片头尾跳过", CineArkPalette.SettingsCategories.ControlsSkip, Icons.Rounded.FastForward),
    Danmaku("弹幕体验", "弹幕源与画面样式", CineArkPalette.SettingsCategories.Danmaku, Icons.Rounded.Subtitles),
    LibraryServices("媒体库与服务", "排序、搜索与 TMDb", CineArkPalette.SettingsCategories.LibraryServices, Icons.Rounded.VideoLibrary),
    DataAbout("数据与关于", "备份、缓存与更新", CineArkPalette.SettingsCategories.DataAbout, Icons.Rounded.Storage),
}

internal enum class SettingsSubPage(val title: String, val subtitle: String) {
    HOME_REC_FILTER("首页推荐过滤", "筛选推荐类型与屏蔽项"),
    RATING_SOURCES("评分来源", "详情页与首页 Hero 评分源"),
    VIDEO_VERSION_POLICY("默认视频版本", "多版本片源自动选流规则"),
    SEARCH_SOURCE("搜索来源", "可多选搜索范围"),
    HOME_CHART_LAYOUTS("榜单卡片版式", "设置各榜单横版 16:9 / 竖版 2:3"),
    PREFERRED_SUBTITLES("首选字幕版本", "多选字幕优先级或自动匹配"),
    INTRO_SOURCES("片头片尾数据来源", "多选跳过时间轴来源"),
    DANMAKU_SOURCES("弹幕源与地址", "可同时启用公共库与自建源"),
    OPEN_SOURCE_LICENSES("开源许可与声明", "GPL-3.0 与第三方开源致谢"),
}

internal fun defaultInspectorFor(category: SettingsCategory): SettingInspectorInfo = when (category) {
    SettingsCategory.DisplayVisual -> SettingInspectorInfo(
        section = "界面与视觉",
        title = "视觉与焦点",
        description = "调整启动页、推荐过滤、海报比例与光效。",
        hint = "→ 进入配置",
    )
    SettingsCategory.PlaybackDecode -> SettingInspectorInfo(
        section = "播放与解码",
        title = "画质、音频与字幕",
        description = "配置视频版本、FFmpeg 音频、缓冲与字幕样式。",
        hint = "→ 进入配置",
    )
    SettingsCategory.ControlsSkip -> SettingInspectorInfo(
        section = "播控与跳过",
        title = "快进与片头尾跳过",
        description = "调整快进步长、跳转延迟与自动跳过规则。",
        hint = "→ 进入配置",
    )
    SettingsCategory.Danmaku -> SettingInspectorInfo(
        section = "弹幕体验",
        title = "弹幕源与样式",
        description = "配置弹幕源与透明度、字号、速度、区域。",
        hint = "→ 进入配置",
    )
    SettingsCategory.LibraryServices -> SettingInspectorInfo(
        section = "媒体库与服务",
        title = "媒体库与服务",
        description = "设置排序、跨服搜索、榜单与 TMDb 密钥。",
        hint = "→ 进入配置",
    )
    SettingsCategory.DataAbout -> SettingInspectorInfo(
        section = "数据与关于",
        title = "备份、缓存与更新",
        description = "备份账号与设置、清理缓存并检查更新。",
        hint = "→ 进入配置",
    )
}

internal val STARTUP_PAGE_OPTIONS = listOf("首页推荐", "谁在看", "收藏")
internal val METADATA_LANG_OPTIONS = listOf("zh", "en", "ja")
internal val SUBTITLE_SIZE_OPTIONS = listOf("小", "标准", "大", "特大")
internal val BUFFER_MODE_OPTIONS = listOf("自动", "标准", "高码率大缓冲", "自定义")
internal val BUFFER_DURATION_OPTIONS = listOf(15, 30, 50, 90, 120, 180)
internal val BUFFER_MEMORY_OPTIONS = listOf(32, 64, 96, 128, 160, 192, 256)
internal val REFRESH_RATE_DELAY_OPTIONS = listOf(0, 1_500, 2_000, 3_000, 5_000)
internal val NEXT_EPISODE_PRELOAD_TRIGGER_OPTIONS = listOf(80, 85, 90, 95)

internal fun formatRefreshRateDelayLabel(delayMs: Int): String = when {
    delayMs <= 0 -> "关闭"
    delayMs % 1000 == 0 -> "${delayMs / 1000} 秒"
    else -> "%.1f 秒".format(delayMs / 1000.0)
}
internal val SUBTITLE_POS_OPTIONS = listOf("底部", "标准", "偏高")
internal val SUBTITLE_COLOR_OPTIONS = listOf("白色", "黄色", "浅灰")
internal val SEEK_STEP_OPTIONS = listOf(10_000L, 15_000L, 30_000L, 60_000L)
internal val SEEK_DELAY_OPTIONS = listOf(0, 1, 3, 5, 8)
internal val INTRO_BEHAVIOR_OPTIONS = listOf("自动跳过", "仅提示", "关闭")
internal val DANMAKU_OPACITY_OPTIONS = listOf(0.2f, 0.4f, 0.6f, 0.8f, 1.0f)
internal val DANMAKU_FONT_OPTIONS = listOf("小", "标准", "大")
internal val DANMAKU_SPEED_OPTIONS = listOf("0.75×", "1×", "1.25×", "1.5×")
internal val DANMAKU_AREA_OPTIONS = listOf("1/4 屏", "半屏", "3/4 屏", "全屏")
internal val LIBRARY_SORT_OPTIONS = listOf("添加日期", "名称", "年份", "时长")
internal val SEARCH_SOURCE_POOL = listOf("媒体库", "TMDB")
internal val VIDEO_VERSION_PRESETS = listOf(
    "影院发烧" to "4K · DV · 无损 7.1 · 最高码率",
    "均衡高画质" to "4K · 杜比 5.1 · ≤30 Mbps",
    "电视兼容优先" to "避开 DV · 兼容 5.1 · ≤30 Mbps",
    "流畅省流" to "≤1080p · SDR · 兼容音轨 · ≤8 Mbps",
)
internal val INTRO_SOURCE_OPTIONS = listOf(
    "本地手动" to "默认 · 手动标记，按季沿用（最高优先）",
    "服务器标记" to "默认 · Emby / Jellyfin 服务端标记",
    "内嵌章节" to "默认 · 媒体章节名与 ASS OP/ED 识别",
    "TheIntroDB" to "默认 · 公开众包库（剧集 / 电影）",
    "AniSkip" to "默认 · 公开番剧跳过库",
    "TheOtherDB" to "可选 · 第三方时间轴补充源",
    "Seekr" to "可选 · 按文件指纹匹配跳过点",
)
internal val DANMAKU_SOURCE_OPTIONS = listOf(
    "弹弹play" to "弹弹play 开放平台 v2（需 AppId/Secret）",
    "自定义" to "自建弹弹play 兼容服务（优先于弹弹play）",
    "仅本地" to "本地或服务端外挂 XML 弹幕（最高优先级）",
)
internal val SUBTITLE_LANG_OPTIONS = listOf(
    "简体中文" to "优先简中 / CHS 字幕",
    "双语" to "优先简英 / 繁英双语字幕",
    "繁体中文" to "优先繁中 / CHT 字幕",
    "英文" to "优先 English 字幕",
)
internal val HOME_REC_COMMON_EXCLUDES = listOf("恐怖", "惊悚", "动画", "纪录片", "儿童", "R", "TV-MA", "PG-13")
