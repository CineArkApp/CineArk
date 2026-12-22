package app.cineark.tv.feature.player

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
    HOME_REC_FILTER("首页推荐过滤", "勾选内容类型与屏蔽项，返回自动生效"),
    RATING_SOURCES("评分来源", "作用于详情页与首页 Hero，选哪个就拉取并显示哪个"),
    VIDEO_VERSION_POLICY("默认视频版本", "仅在多版本片源时按规则自动优选"),
    SEARCH_SOURCE("搜索来源", "可同时启用多个搜索范围"),
    HOME_CHART_LAYOUTS("榜单卡片版式", "一键套用预设或逐个榜单自定义横版 16:9 / 竖版 2:3"),
    PREFERRED_SUBTITLES("首选字幕版本", "多选字幕优先级或保持自动匹配"),
    INTRO_SOURCES("片头片尾数据来源", "多选聚合跳过时间轴数据库"),
    DANMAKU_SOURCES("弹幕源与地址", "可同时开启公共库与自建源"),
    OPEN_SOURCE_LICENSES("开源许可与声明", "GNU GPL v3.0 与第三方开源组件致谢"),
}

internal fun defaultInspectorFor(category: SettingsCategory): SettingInspectorInfo = when (category) {
    SettingsCategory.DisplayVisual -> SettingInspectorInfo(
        section = "界面与视觉",
        title = "影院视觉与焦点质感",
        description = "调整启动入口、推荐过滤、海报比例、角标与光晕，右侧实时预览效果。",
        hint = "→ 进入配置 · 确定直达",
    )
    SettingsCategory.PlaybackDecode -> SettingInspectorInfo(
        section = "播放与解码",
        title = "画质、音频与字幕",
        description = "配置默认视频版本、FFmpeg 音频软解偏好，以及字幕字号、位置和颜色。",
        hint = "→ 进入配置 · 确定直达",
    )
    SettingsCategory.ControlsSkip -> SettingInspectorInfo(
        section = "播控与跳过",
        title = "快进体验与片头尾跳过",
        description = "设定遥控器步进秒数、跳转确认延迟，以及片头片尾标记与多源自动跳过。",
        hint = "→ 进入配置 · 确定直达",
    )
    SettingsCategory.Danmaku -> SettingInspectorInfo(
        section = "弹幕体验",
        title = "弹幕源与画面表现",
        description = "自由组合弹弹play、自建弹弹兼容服务或本地 XML 弹幕，实时调节透明度、字号、速度与显示区域。",
        hint = "→ 进入配置 · 确定直达",
    )
    SettingsCategory.LibraryServices -> SettingInspectorInfo(
        section = "媒体库与服务",
        title = "排序、检索与 TMDb",
        description = "管理媒体库默认排序、跨服务器搜索、首页榜单、后台预取与 TMDb API 密钥。",
        hint = "→ 进入配置 · 确定直达",
    )
    SettingsCategory.DataAbout -> SettingInspectorInfo(
        section = "数据与关于",
        title = "备份、缓存与版本更新",
        description = "通过手机扫码或本地文件安全备份账号与设置，清理元数据缓存并检查应用更新。",
        hint = "→ 进入配置 · 确定直达",
    )
}

internal val STARTUP_PAGE_OPTIONS = listOf("首页推荐", "谁在看", "收藏")
internal val METADATA_LANG_OPTIONS = listOf("zh", "en", "ja")
internal val SUBTITLE_SIZE_OPTIONS = listOf("小", "标准", "大", "特大")
internal val BUFFER_MODE_OPTIONS = listOf("自动", "标准", "高码率大缓冲", "自定义")
internal val BUFFER_DURATION_OPTIONS = listOf(15, 30, 50, 90, 120, 180)
internal val BUFFER_MEMORY_OPTIONS = listOf(32, 64, 96, 128, 160, 192, 256)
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
    "影院发烧" to "优先 4K · DV · 无损源码 7.1 · 最高码率",
    "均衡高画质" to "优先 4K · 杜比 5.1 · 码率 ≤30 Mbps",
    "电视兼容优先" to "避开 DV · 兼容音轨 5.1 · ≤30 Mbps",
    "流畅省流" to "封顶 1080p · SDR · 兼容音轨 · ≤8 Mbps",
)
internal val INTRO_SOURCE_OPTIONS = listOf(
    "本地手动" to "默认启用 · 播放页手动标记（国产剧按季自动沿用，最高优先级）",
    "服务器标记" to "默认启用 · Emby MarkerType / Jellyfin MediaSegments 音频指纹",
    "内嵌章节" to "默认启用 · MKV/MP4 章节名及 ASS 歌词 OP/ED 样式自动识别",
    "TheIntroDB" to "默认启用 · 公开免登录众包库（欧美剧 / 电影 OP/ED/前情/预告）",
    "AniSkip" to "默认启用 · 公开免登录番剧跳过库（自动经 AniList 换算 MAL ID）",
    "TheOtherDB" to "可选社区补充源 · 第三方时间轴数据库（默认关闭）",
    "Seekr" to "可选第三方补充源 · 按文件指纹匹配跳过点（默认关闭）",
)
internal val DANMAKU_SOURCE_OPTIONS = listOf(
    "弹弹play" to "弹弹play 开放平台 API（标准 v2 协议，需自备或配置应用凭据）",
    "自定义" to "自建弹弹play v2/v3 兼容服务（填写下方根地址后生效）",
    "仅本地" to "读取影片同目录、应用 danmaku 目录或服务端外挂 XML 弹幕",
)
internal val SUBTITLE_LANG_OPTIONS = listOf(
    "简体中文" to "优先匹配简中 / CHS 字幕轨",
    "双语" to "优先匹配简英 / 繁英双语字幕",
    "繁体中文" to "优先匹配繁中 / CHT / Big5 字幕轨",
    "英文" to "优先匹配 English 字幕轨",
)
internal val HOME_REC_COMMON_EXCLUDES = listOf("恐怖", "惊悚", "动画", "纪录片", "儿童", "R", "TV-MA", "PG-13")
