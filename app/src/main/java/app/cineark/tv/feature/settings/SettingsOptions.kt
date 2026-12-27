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
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowDpadSeekSettings
import app.cineark.tv.core.ui.adaptive.resolveShouldShowTvFocusSettings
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

internal fun SettingsCategory.subtitleFor(profile: ArkUiProfile): String = when (this) {
    SettingsCategory.DisplayVisual -> if (resolveShouldShowTvFocusSettings(profile)) "首页、海报与焦点" else "首页、海报与语言"
    SettingsCategory.PlaybackDecode -> "画质、音频与字幕"
    SettingsCategory.ControlsSkip -> if (resolveShouldShowDpadSeekSettings(profile)) "快进与片头尾跳过" else "退出确认与片头尾"
    SettingsCategory.Danmaku -> "弹幕源与样式"
    SettingsCategory.LibraryServices -> "排序、搜索与 TMDB"
    SettingsCategory.DataAbout -> "备份、缓存与更新"
}

internal fun defaultInspectorFor(
    category: SettingsCategory,
    profile: ArkUiProfile? = null,
): SettingInspectorInfo = when (category) {
    SettingsCategory.DisplayVisual -> if (profile != null && !resolveShouldShowTvFocusSettings(profile)) {
        SettingInspectorInfo(
            section = "界面与视觉",
            title = "首页与海报",
            description = "启动页、推荐过滤、海报样式与元数据语言。",
            hint = "→ 进入配置",
        )
    } else {
        SettingInspectorInfo(
            section = "界面与视觉",
            title = "首页与焦点",
            description = "启动页、推荐过滤、海报样式与焦点效果。",
            hint = "→ 进入配置",
        )
    }
    SettingsCategory.PlaybackDecode -> SettingInspectorInfo(
        section = "播放与解码",
        title = "画质、音频与字幕",
        description = "视频版本、音频输出、缓冲与字幕样式。",
        hint = "→ 进入配置",
    )
    SettingsCategory.ControlsSkip -> if (profile != null && !resolveShouldShowDpadSeekSettings(profile)) {
        SettingInspectorInfo(
            section = "播控与跳过",
            title = "进度与跳过",
            description = "片头片尾标记、退出确认与自动跳过。",
            hint = "→ 进入配置",
        )
    } else {
        SettingInspectorInfo(
            section = "播控与跳过",
            title = "快进与跳过",
            description = "快进步长、跳转延迟与片头片尾跳过。",
            hint = "→ 进入配置",
        )
    }
    SettingsCategory.Danmaku -> SettingInspectorInfo(
        section = "弹幕体验",
        title = "弹幕源与样式",
        description = "弹幕源、透明度、字号、速度与显示区域。",
        hint = "→ 进入配置",
    )
    SettingsCategory.LibraryServices -> SettingInspectorInfo(
        section = "媒体库与服务",
        title = "媒体库与服务",
        description = "排序、跨服搜索、榜单与 TMDB 密钥。",
        hint = "→ 进入配置",
    )
    SettingsCategory.DataAbout -> SettingInspectorInfo(
        section = "数据与关于",
        title = "备份、缓存与更新",
        description = "账号与设置备份、缓存清理与版本更新。",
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
    "影院发烧" to "4K · 杜比视界 · 无损 7.1 · 最高码率",
    "均衡高画质" to "4K · 杜比 5.1 · 码率 ≤30M",
    "电视兼容优先" to "避开杜比视界 · 兼容 5.1 · 码率 ≤30M",
    "流畅省流" to "最高 1080p · SDR · 码率 ≤8M",
)
internal val INTRO_SOURCE_OPTIONS = listOf(
    "本地手动" to "默认 · 手动标记（最优先）",
    "服务器标记" to "默认 · Emby / Jellyfin 服务端标记",
    "内嵌章节" to "默认 · 视频章节与字幕标记",
    "TheIntroDB" to "默认 · 公开剧集 / 电影片头库",
    "AniSkip" to "默认 · 公开番剧片头库",
    "TheOtherDB" to "可选 · 第三方补充库",
    "Seekr" to "可选 · 按文件特征匹配",
)
internal val DANMAKU_SOURCE_OPTIONS = listOf(
    "弹弹play" to "官方接口（需填写 AppId / Secret）",
    "自定义" to "自建弹幕服务（优先于弹弹play）",
    "仅本地" to "本地或服务端外挂 XML（最优先）",
)
internal val SUBTITLE_LANG_OPTIONS = listOf(
    "简体中文" to "优先简体中文",
    "双语" to "优先中英双语",
    "繁体中文" to "优先繁体中文",
    "英文" to "优先英文",
)
internal val HOME_REC_COMMON_EXCLUDES = listOf("恐怖", "惊悚", "动画", "纪录片", "儿童", "R", "TV-MA", "PG-13")
