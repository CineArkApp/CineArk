package app.cineark.tv.core.ui.adaptive

/** TV 首页导航壳形态：固定使用悬浮顶栏 Dock。 */
enum class ArkDashboardNavChrome {
    TOP_DOCK,
}

/** 解析 TV 首页导航壳形态。 */
fun resolveDashboardNavChrome(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): ArkDashboardNavChrome =
    ArkDashboardNavChrome.TOP_DOCK

/** TV 设置页分栏模式：三栏（分类栏 + 设置项 + 预览说明舞台）。 */
enum class ArkSettingsLayoutMode {
    THREE_PANE,
}

/** 解析 TV 设置页分栏模式。 */
fun resolveSettingsLayoutMode(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): ArkSettingsLayoutMode =
    ArkSettingsLayoutMode.THREE_PANE

/** 设置页返回键语义动作（纯逻辑，供单测验证）。 */
enum class SettingsBackAction {
    CLOSE_SUB_PAGE,
    BACK_TO_CATEGORY_LIST,
    FOCUS_RAIL,
    EXIT_SCREEN,
}

/** 解析 TV 设置页当前状态下的返回键动作。 */
fun resolveSettingsBackAction(
    @Suppress("UNUSED_PARAMETER") mode: ArkSettingsLayoutMode,
    hasSubPage: Boolean,
    @Suppress("UNUSED_PARAMETER") compactDetailOpen: Boolean,
    middlePaneFocused: Boolean,
): SettingsBackAction = when {
    hasSubPage -> SettingsBackAction.CLOSE_SUB_PAGE
    middlePaneFocused -> SettingsBackAction.FOCUS_RAIL
    else -> SettingsBackAction.EXIT_SCREEN
}

/** TV 媒体库海报网格固定 5 列。 */
fun resolveLibraryGridColumns(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): Int = 5

/** TV 选集数字网格固定 10 列。 */
fun resolveEpisodeGridColumns(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): Int = 10

/** 首页每日推荐底部缩略图点击语义：TV 端焦点已预览故点击直接进详情。 */
enum class HeroThumbClickAction {
    OPEN_DETAILS,
}

fun resolveHeroThumbClickAction(
    @Suppress("UNUSED_PARAMETER") profile: ArkUiProfile,
    @Suppress("UNUSED_PARAMETER") tappedIndex: Int,
    @Suppress("UNUSED_PARAMETER") activeIndex: Int,
): HeroThumbClickAction = HeroThumbClickAction.OPEN_DETAILS

/** TV 媒体库目录卡片网格固定 4 列。 */
fun resolveLibraryDirectoryColumns(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): Int = 4

/** TV 「谁在看」保持居中横排（返回 null）。 */
fun resolveWhoIsWatchingColumns(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): Int? = null

/** TV 首页 Hero 背景宣传片允许自动静音播放。 */
fun resolveShouldAutoPlayHeroTrailer(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): Boolean = true

/** TV 首页 Hero 展示底部 16:9 缩略图横条。 */
fun resolveShouldShowHeroThumbStrip(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): Boolean = true

/** TV 端使用遥控器返回键，不展示左上角返回按钮。 */
fun resolveShouldShowPageBackButton(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): Boolean = false

/** TV 端启动扫码登录服务与二维码展示。 */
fun resolveShouldShowQrLogin(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): Boolean = true

/** TV 端显示面向电视遥控器的键位提示胶囊。 */
fun resolveShouldShowTvHints(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): Boolean = true

/** TV 端展示并启用「显示与刷新率」设置及刷新率匹配能力。 */
fun resolveShouldShowDisplayRefreshRate(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): Boolean = true

/** TV 端展示遥控器焦点光效与自由移动设置。 */
fun resolveShouldShowTvFocusSettings(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): Boolean = true

/** TV 端展示方向键快进/快退步长与跳转确认延迟设置。 */
fun resolveShouldShowDpadSeekSettings(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): Boolean = true

/** TV 端展示并允许选择 IEC61937 源码直通。 */
fun resolveShouldShowIecPassthrough(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): Boolean = true
