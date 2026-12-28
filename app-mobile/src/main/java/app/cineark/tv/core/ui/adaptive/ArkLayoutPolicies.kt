package app.cineark.tv.core.ui.adaptive

/**
 * 首页导航壳形态：TV/宽屏桌面使用悬浮顶栏 Dock，手机和平板使用精简顶栏 + 底部导航栏。
 */
enum class ArkDashboardNavChrome {
    TOP_DOCK,
    COMPACT_TOP_AND_BOTTOM,
}

/** 根据画像解析首页导航壳形态（手机横竖屏及窄窗统一使用精简顶栏 + 底部胶囊坞）。 */
fun resolveDashboardNavChrome(profile: ArkUiProfile): ArkDashboardNavChrome =
    if (profile.isMobileLayout || profile.formFactor == ArkFormFactor.TABLET) {
        ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM
    } else {
        ArkDashboardNavChrome.TOP_DOCK
    }

/**
 * 设置页分栏模式：
 * - TV / 宽屏桌面：三栏（分类栏 + 设置项 + 预览说明舞台）
 * - 平板 / 中宽：两栏（分类栏 + 设置项）
 * - 手机竖屏 / 窄窗：单栏钻取（分类列表 ↔ 分类详情页）
 */
enum class ArkSettingsLayoutMode {
    THREE_PANE,
    TWO_PANE,
    SINGLE_PANE_DRILLDOWN,
}

/** 根据画像解析设置页分栏模式（手机横竖屏统一单栏钻取，避免 390dp 高度拥挤及暴露 TV 预览舞台）。 */
fun resolveSettingsLayoutMode(profile: ArkUiProfile): ArkSettingsLayoutMode = when {
    profile.isTv -> ArkSettingsLayoutMode.THREE_PANE
    profile.windowSize == ArkWindowSize.COMPACT || profile.isPhone -> ArkSettingsLayoutMode.SINGLE_PANE_DRILLDOWN
    profile.formFactor == ArkFormFactor.TABLET || profile.windowSize == ArkWindowSize.MEDIUM -> ArkSettingsLayoutMode.TWO_PANE
    else -> ArkSettingsLayoutMode.THREE_PANE
}

/** 设置页返回键语义动作（纯逻辑，供单测验证）。 */
enum class SettingsBackAction {
    CLOSE_SUB_PAGE,
    BACK_TO_CATEGORY_LIST,
    FOCUS_RAIL,
    EXIT_SCREEN,
}

/** 解析设置页当前状态下的返回键动作。 */
fun resolveSettingsBackAction(
    mode: ArkSettingsLayoutMode,
    hasSubPage: Boolean,
    compactDetailOpen: Boolean,
    middlePaneFocused: Boolean,
): SettingsBackAction = when {
    hasSubPage -> SettingsBackAction.CLOSE_SUB_PAGE
    mode == ArkSettingsLayoutMode.SINGLE_PANE_DRILLDOWN && compactDetailOpen ->
        SettingsBackAction.BACK_TO_CATEGORY_LIST
    mode != ArkSettingsLayoutMode.SINGLE_PANE_DRILLDOWN && middlePaneFocused ->
        SettingsBackAction.FOCUS_RAIL
    else -> SettingsBackAction.EXIT_SCREEN
}

/**
 * 媒体库海报网格列数：TV 保持固定 5 列，紧凑竖屏固定 3 列避免因间距误差退化为 2 列；其余形态返回 null，交由 `GridCells.Adaptive(dimens.libraryMinCellWidth)`。
 */
fun resolveLibraryGridColumns(profile: ArkUiProfile): Int? = when {
    profile.isTv -> 5
    profile.isCompact -> 3
    else -> null
}

/** 选集数字网格列数：TV 与宽屏 10 列，中宽/平板 8 列，紧凑手机竖屏 5 列。 */
fun resolveEpisodeGridColumns(profile: ArkUiProfile): Int = when {
    profile.isTv -> 10
    profile.windowSize == ArkWindowSize.COMPACT -> 5
    profile.windowSize == ArkWindowSize.MEDIUM -> 8
    else -> 10
}

/** 首页每日推荐底部缩略图点击语义：TV 端焦点已预览故点击直接进详情；非 TV 端先切 Hero 预览，再点已选中项进详情。 */
enum class HeroThumbClickAction {
    SELECT_HERO,
    OPEN_DETAILS,
}

fun resolveHeroThumbClickAction(
    profile: ArkUiProfile,
    tappedIndex: Int,
    activeIndex: Int,
): HeroThumbClickAction = when {
    profile.isTv -> HeroThumbClickAction.OPEN_DETAILS
    tappedIndex != activeIndex -> HeroThumbClickAction.SELECT_HERO
    else -> HeroThumbClickAction.OPEN_DETAILS
}

/** 媒体库目录卡片网格列数。 */
fun resolveLibraryDirectoryColumns(profile: ArkUiProfile): Int = when {
    profile.isTv -> 4
    profile.windowSize == ArkWindowSize.COMPACT -> 2
    profile.windowSize == ArkWindowSize.MEDIUM -> 3
    else -> 4
}

/** 「谁在看」网格列数：紧凑竖屏使用 2 列网格，其余形态保持居中横排。 */
fun resolveWhoIsWatchingColumns(profile: ArkUiProfile): Int? =
    if (!profile.isTv && profile.isCompact) 2 else null

/** 首页 Hero 背景宣传片是否自动静音播放（手机端横竖屏与窄窗默认关闭以省流量和电量）。 */
fun resolveShouldAutoPlayHeroTrailer(profile: ArkUiProfile): Boolean =
    profile.isTv || (!profile.isCompact && !profile.isPhone)

/** 首页 Hero 是否展示底部 16:9 缩略图横条：TV 与宽屏桌面/平板展示，手机横竖屏与窄窗取消以释放画幅。 */
fun resolveShouldShowHeroThumbStrip(profile: ArkUiProfile): Boolean =
    profile.isTv || (!profile.isCompact && !profile.isPhone)

/** 非播放器页面是否显示左上角返回按钮：仅桌面端（无系统返回手势）显示；Android 手机使用系统返回手势，TV 使用遥控器返回键。 */
fun resolveShouldShowPageBackButton(profile: ArkUiProfile): Boolean =
    profile.formFactor == ArkFormFactor.DESKTOP

/** 添加账号页是否启动扫码登录服务与二维码展示（紧凑桌面窗口走移动端布局，不启动隐藏的扫码服务）。 */
fun resolveShouldShowQrLogin(profile: ArkUiProfile): Boolean =
    profile.isTv || (profile.formFactor == ArkFormFactor.DESKTOP && !profile.isCompact)

/** 是否显示面向电视遥控器的键位提示胶囊。 */
fun resolveShouldShowTvHints(profile: ArkUiProfile): Boolean =
    profile.isTv

/** 是否展示并启用「显示与刷新率」设置及刷新率匹配能力（仅 TV 端生效，手机/平板端不显示也不启用）。 */
fun resolveShouldShowDisplayRefreshRate(profile: ArkUiProfile): Boolean =
    profile.isTv

/** 是否展示 TV 遥控器焦点光效与自由移动设置（触屏端不生效）。 */
fun resolveShouldShowTvFocusSettings(profile: ArkUiProfile): Boolean =
    profile.isTv

/** 是否展示方向键快进/快退步长与跳转确认延迟设置（触屏端双击固定 10s、拖动松手即跳）。 */
fun resolveShouldShowDpadSeekSettings(profile: ArkUiProfile): Boolean =
    profile.isTv

/** 是否展示并允许选择 IEC61937 源码直通（仅 HDMI/光纤接功放的 TV 端使用）。 */
fun resolveShouldShowIecPassthrough(profile: ArkUiProfile): Boolean =
    profile.isTv
