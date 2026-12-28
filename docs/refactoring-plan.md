> 历史记录。当前模块、任务和测试流程见[开发手册](development.md)。

# CineArk 大文件拆分方案（P2 维护性治理）

**状态**　第一轮拆分基线为 `c9a65e8`，验收版本为 `7a9b165`（独立手机和 TV 模拟器的交互回归见第 6.5 节）。第二轮详情/首页拆分（A1–A3 / B1–B3）及后续网络限流、缓存一致性与 Hero 预告片治理均已完成并合入 `main`，详见 [第二轮拆分与合并验收记录](refactoring-phase2-handoff.md#7-合并与后续治理验收记录) 与 [CHANGELOG.md](../CHANGELOG.md)。物理设备手工走查仍待验证。

**目标**　让页面组件、业务规则和异步任务各有明确的维护位置。移动端和 TV 端的界面、焦点、导航、播放行为及对外接口保持一致。验收以行为和测试结果为准，文件行数只用于定位维护成本。

## 1. 范围与决策

本轮只拆下面五个源文件。允许同步更新直接调用方、增加必要的回归测试和文档。表中行数含空行，来自审核时的工作区。

| 源文件 | 行数 | 本轮边界 |
| --- | ---: | --- |
| [MainViewModel.kt](../app/src/main/java/app/cineark/tv/feature/player/MainViewModel.kt) | 3,592 | 先提取模型和纯函数，最后逐个移交异步任务 |
| [SettingsScreenV2.kt](../app/src/main/java/app/cineark/tv/feature/player/SettingsScreenV2.kt) | 2,345 | 分离选项、通用控件、设置分区与子页 |
| [MediaDetailsScreen.kt](../app/src/main/java/app/cineark/tv/feature/player/MediaDetailsScreen.kt) | 2,586 | 分离评分、首屏、内容行与面板，保留返回处理 |
| [DashboardScreen.kt](../app/src/main/java/app/cineark/tv/feature/player/DashboardScreen.kt) | 3,872 | 分离焦点规则、样式、导航、每日推荐与列表 |
| [PlayerScreen.kt](../app/src/main/java/app/cineark/tv/feature/player/PlayerScreen.kt) | 2,711 | 仅提取独立组件、模型和工具函数 |
| **合计** | **15,106** | |

### 已确定的五项决策

1. 在首次拆分前保存可恢复的独立基线，包含本轮需要的未跟踪文件。
2. 将纯函数移到 `MediaMatchingRules.kt`，同步更新全部调用方，删除相应转发。
3. 保持五个文件的范围及单一 `MainUiState`，暂缓分包和多 `StateFlow` 改造。
4. 播放器保留原有 `remember`，本轮不引入 `PlayerUiStateHolder`。
5. 以仓库中的 `docs/refactoring-plan.md` 跟踪方案和验收结果，使用相对链接与函数名定位代码。

### 架构约束

- 沿用 [AppGraph](../app/src/main/java/app/cineark/tv/core/di/AppGraph.kt) 手写依赖注入和 [MainActivity](../app/src/main/java/app/cineark/tv/app/MainActivity.kt) 的 `NavState`。保留单个 `MainViewModel`、现有 `vm.*` 调用和对外数据流，无需增加框架。
- 新文件留在 `app.cineark.tv.feature.player`。Kotlin 顶层 `private` 仅在本文件可见。优先让私有辅助函数和常量跟随使用方，仅将跨文件共享的声明改为模块内可见的 `internal`。
- 按完整声明和依赖关系移动代码。保留默认参数、回调顺序、协程作用域、线程切换及异常处理。测试补充、代码移动与行为改动分开提交，发现现有缺陷时单独记录。

## 2. 执行顺序与回退

先验证低风险的提取方式，再处理四个页面。等双端 UI 行为稳定后，最后拆分有共享状态和取消逻辑的业务代码。下文统一使用新阶段编号。

| 阶段 | 交付内容 | 风险 | 进入下一步的条件 |
| --- | --- | --- | --- |
| Phase 0 | 保存工作区并建立测试基线 | 低 | 可恢复代码，已记录双端测试、Lint、构建结果 |
| Phase 1a | 提取模型和纯函数 | 低 | 调用方全部迁移，双端单测通过 |
| Phase 1b | 拆分设置页 | 低 | 单栏、三栏及子页焦点回归通过 |
| Phase 2a | 拆分详情页 | 中 | 多级返回、面板互斥与焦点恢复通过 |
| Phase 2b | 拆分首页 | 中 | TV 导航、列表恢复与移动端评分验证通过 |
| Phase 2c | 拆分播放器独立组件 | 中高 | 按键、手势、定时器与切集验证通过 |
| Phase 3 | 分批提取业务 Coordinator | **高** | 每次只移交一个领域，逐次验证第 5 节约束 |
| 最终验收 | 双端完整回归与产物检查 | — | 第 6 节清单完成，结果可复查 |

每个阶段独立提交，Phase 3 每个 Coordinator 单独提交。每步都执行第 6 节规定的对应验证。若出现回归，暂停后续拆分，对照最后通过的基线复现，修正或单独回退引入问题的提交。保留用户已有改动和独立测试提交。

### Phase 0 · 建立基线

1. 用 `git status --short --untracked-files=all`、`git diff` 和 `git diff --cached` 核对工作区。审核时普通短状态有 95 条记录，目录折叠会影响数量，实际以展开后的文件清单为准。
2. 为 0.1.5 已有修复建立独立提交或等效的可恢复快照。核实新增源码、资源和设备测试均已纳入，排除本地签名材料、凭据与构建产物。记录提交号或快照位置。仅新建分支无法保存未提交内容。
3. 在拆分前执行第 6 节完整验证，记录设备、变体、测试数量、Lint 明细与构建产物。对缺少覆盖的高风险路径，先在原实现上补测并单独提交。若原实现未通过，先区分既有缺陷与环境问题，记录影响范围。

## 3. Phase 1 · 模型、规则与设置页

### 1a · 拆分 MainViewModel 的无状态部分

**先移模型。** 将 `CrossServerSearchGroup`、`CrossServerVersionCandidate`、`PersonDetailsState`、`MainUiState`、`MainUiState.forAccount`、`PlaybackEndedAction`、`resolvePlaybackEndedAction` 和 `PlayerSession` 放入 `MainUiState.kt`。保持字段顺序、默认值和账号切换时的保留字段。

**再移纯函数。** 将下表中的函数作为顶层声明放入 `MediaMatchingRules.kt`，同时迁移私有辅助函数 `normalizeTitle`。

| 领域 | 函数 |
| --- | --- |
| 首页与媒体库 | `filterHeroCandidates`、`computeExcludedViewItemIds`、`resolveLibraryViewTypes`、`matchServerItemForChartWork`、`mergeLibraryItemPreservingExisting` |
| 详情与跨服 | `mergeCastMembers`、`buildProviderIdQueries`、`matchCrossServerItem`、`buildCrossServerCandidates`、`resolveSimilarTargetId`、`resolveSimilarFallbackTypes`、`shouldEmitDetailsNoticeForItem` |
| 剧集与续播 | `resolveCurrentWatchingEpisode`、`syncCurrentEpisodeMetadata`、`mergeLocalPlaybackProgress`、`inferLatestLocalEpisodeId`、`resolveResumePositionMs` |

- 审核时在 `MediaDetailsScreen.kt`、`DashboardItemsTest.kt`、`DetailsInteractionsTest.kt`、`PlayerUiLogicTest.kt` 四个文件中检出 54 处相关引用。迁移时重新查找所有源码和测试中的限定调用、导入及函数引用。
- 同步移除类内委托给 `Companion` 的 `mergeLibraryItemPreservingExisting` 实例方法，避免同名递归或失效引用。编译确认类内调用也解析到顶层函数。
- `KEY_LAST_AUTO_UPDATE_CHECK_MS` 留在更新检查逻辑附近。只迁移纯函数，保留仍被使用的伴生对象成员。

### 1b · 设置页作为 UI 拆分试点

| 文件 | 职责 |
| --- | --- |
| `SettingsOptions.kt` | `SettingsCategory`、`SettingsSubPage`、`defaultInspectorFor`、选项、预设和首页排除项 |
| `SettingsChromeComponents.kt` | 共享形状、状态横幅、分类行、延迟输入状态与输入框 |
| `SettingsSections.kt` | 显示、解码、操控与跳过、弹幕、媒体库服务、数据与关于六个分区 |
| `SettingsSubPages.kt` | `SettingsMultiSelectSubPage` 和 `OpenSourceLicensesSubPage` |
| `SettingsScreenV2.kt` | 保留单栏与三栏调度、`SettingsDeckHeader`、返回键和父行焦点恢复 |

重点检查 `SettingsSubPage` 和 `SettingsHeaderShape` 的跨文件访问。保留现有 `SettingsControls.kt` 和 `SettingsPreviewPane.kt` 的职责。

## 4. Phase 2 · 页面组件拆分

各页先移动已有独立组件，再提取主函数中的展示区块。保留 `remember` 和副作用的创建位置、键与生命周期，保持 `FocusRequester` 的挂载时机、`Modifier` 顺序、列表键和滚动状态。需要改变这些语义的提取留待单独评审。

### 2a · 详情页

| 文件 | 职责 |
| --- | --- |
| `DetailsBadges.kt` | `RatingBadgeModel`、规格与评分构造、播放按钮文案、`DetailsSourceRatingBadge` 和 `DetailsGlassBadge` |
| `DetailsHeroSection.kt` | 背景、渐层、首屏信息、规格栏、演职员摘要、选择与操作按钮，复用上面的徽章 |
| `DetailsSidePanels.kt` | 简介阅读、侧栏容器、版本、音轨、跨服结果、单集长按菜单和子面板 |
| `DetailsContentRows.kt` | 演职员、预告片、相似推荐及对应卡片 |
| `MediaDetailsScreen.kt` | 保留状态、副作用、轻提示、子区块编排及现有七个 `ArkBackHandler` |

仅在 `DetailsBadges.kt` 定义一次 `DetailsGlassBadge`。保持七个返回处理器的注册顺序、启用条件和焦点恢复路径。本轮不合并返回处理器。

### 2b · 首页

| 文件 | 职责 |
| --- | --- |
| `DashboardFocusModels.kt` | 页签、返回目标、行索引、回顶规则、焦点恢复辅助函数、`dashboardItems` 和时钟格式化 |
| `DashboardStyles.kt` | 样式常量、画刷、背景缓存与 `DashboardAmbientBackdrop` |
| `DashboardChrome.kt` | TV 顶栏、移动端底栏、导航项、服务器标识、搜索入口与时钟 |
| `DashboardHero.kt` | `DashboardHero`、`HeroScrollDownCue`、`HeroFacts`、`HeroRatingPill` |
| `DashboardRows.kt` | 续播与删除菜单、媒体库、目录、榜单、书架、收藏和查看更多卡片 |
| `DashboardScreen.kt` | 保留顶层编排、滚动位置和焦点状态。首页与收藏列表可按现有边界提取 |

保留 `HeroFacts` 紧凑模式下摘要独占一行、评分另起一行横向滚动的布局。首页和详情复用评分构造逻辑，保持评分源筛选、顺序及双端来源文案现状。暂留 `optimizeCardImageUrl` 与现有测试的关联。

### 2c · 播放器

| 文件 | 职责 |
| --- | --- |
| `PlayerScreenModels.kt` | 字幕模式与样式辅助函数、面板类型、跳过片段规则、初始焦点目标、快进延时、倍速与时间格式化 |
| `PlayerOsdBottomBar.kt` | 共享样式、`MinimalPauseBar`、`OsdBottomBarV2`、`OsdActionPill` 和进度条标记 |
| `PlayerOverlays.kt` | 加载、错误、跳过片头、下集倒计时、信息与快进预览浮层、弹幕 |
| `PlayerScreen.kt` | 保留 `AndroidView(PlayerView)`、层级顺序、页面状态、定时器、手势和两处 `onPreviewKeyEvent` |

保持 `osdVisible`、`screenLocked` 等页面状态的原有作用域。保留 `autoNextCancelledForId`、`dismissedSkipSegmentKey` 等按 `session?.item?.id` 重建的状态。两处按键处理仍在各自层级消费事件，避免改变遥控器长按、松手提交和返回行为。

## 5. Phase 3 · 分批提取 MainViewModel 业务逻辑

**风险高。** `MainViewModel` 继续负责初始化、对外接口、`accountEpoch`、跨域调用顺序和 `onCleared()`。先用媒体库分页验证任务归属和取消机制，确认有效后再推广。下表是目标边界，迁移前每个尚未移交的任务仍由原类管理。

### 5.1 依赖与任务归属

- 每个 `Job` 只由一个对象保存、启动、替换和取消。移交时同步迁移所有写入点和取消入口，调用方通过明确的方法请求取消。禁止在新旧两处同时维护任务引用。
- 由门面装配各域需要的仓库、设置、只读状态和具体回调。按需传入现有作用域及当前代次读取函数。避免把整个 `AppGraph`、可写的 `MutableStateFlow<MainUiState>` 或 `MainViewModel` 引用传给每个对象。
- 共享 UI 状态的更新保留在门面的主线程写入路径。异步结果按原逻辑校验代次、目标条目和会话身份，基于最新状态合并。禁止用请求开始时复制的整份状态覆盖其他领域的新值。
- 先画出待迁移任务的启动、替换、取消、写回和清理路径。若无法保证单一归属，保留原有编排，先提取独立查询或规则。

| 顺序与目标文件 | 接管的任务（合计 13 个） | 迁移内容与阶段检查 |
| --- | --- | --- |
| 1. `LibraryBrowseCoordinator.kt` | `libraryPageJob`、`libraryReloadJob` | 视图补拉、分页、筛选、排序、收藏、`activeLibrary*` 和 `viewMemoryCache`。快速切换筛选和目录后，旧页不得追加到新列表 |
| 2. `AppMaintenanceCoordinator.kt` | `updateJob` | 更新检查与时间戳、缓存统计、文件清理、备份读写和服务测试。验证更新去重与缓存统计 |
| 3. `CrossServerAndSearchCoordinator.kt` | `searchJob`、`crossServerVersionJob` | 搜索、匹配和跨服版本查询。返回候选结果，导航与起播由门面协调。验证旧搜索结果不能覆盖新目标 |
| 4. `HomeAndAccountCoordinator.kt` | `homeJob`、`chartsJob`、`heroFocusJob` | 账号资料、首页、榜单、每日推荐、元数据与预告片缓存，带上 `isPlayableDirectUrl`。验证切号、同服刷新和快速切换焦点 |
| 5. `DetailsNavigationCoordinator.kt` | `detailJob`、`personJob`、`episodesJob` | 当前详情服务器、详情与人物快照栈、季集、收藏、已看、续播和轻提示。验证嵌套返回、快速换片及预取取消 |
| 6. `PlaybackSessionCoordinator.kt` | `playbackJob`、`prefetchJob` | 会话、控制器、预取、重试、连播、片段、窗口焦点和上报。验证旧会话停止、新会话启动、退出及资源释放 |

#### 跨域调用保留在门面

| 入口 | 协作边界 |
| --- | --- |
| `openSearchHit`、`openChartWork`、`openItemOnServer` | 保留各入口原有的搜索、详情、预取取消顺序。由相应所有者处理任务，搜索模块不得另建详情或预取任务 |
| `playCrossServerCandidate` | 门面协调详情服务器和新起播，候选选择逻辑只提供结果 |
| `deepLinkOpen` | 门面查询目标、切换详情、发出导航事件。播放模块用同一个 `playbackJob` 管理异步解析和起播，仅在会话发布后通知门面。无可播分集或已取消时不得跳转 |
| `clearMediaCache` | 门面依次调用播放预取、首页元数据与预告片、媒体库缓存的清理入口 |
| `restoreBackup` | 维护模块负责恢复数据，门面按原顺序处理账号状态与首页重载 |
| `loadServerHome`、`onCleared` | 门面决定何时刷新、切号、停止播放和释放资源，各域只处理自己持有的任务 |

### 5.2 必须保持的时序

**首页刷新与切号**

1. 每次进入 `loadServerHome()`，在主线程判断 `switched`。目标服务器为空，或服务器 ID、用户 ID、基础地址任一变化时，视为切号。
2. 取消原 `homeJob` 之前，始终递增首页请求代次 `homeEpoch`，仅在切号时递增 `accountEpoch`。同服刷新使旧首页请求失效，保留当前播放会话的进度同步、播完和连播回调。
3. 仅在切号分支按原顺序停止活动播放或起播任务、取消相关任务、清理导航快照和缓存、应用 `previous.forAccount(server)`。目标为空时结束，否则启动新的首页加载。保留原有取消范围。
4. 旧请求即使未响应取消，也不能把旧账号内容写回当前界面或污染当前缓存。检查同一账号快速刷新和 A → B → A 两类场景。

**分集请求与详情返回**

- 返回上级详情、切换详情目标或重新选季时，取消旧分集任务并更新 `episodeGeneration`。季列表、分集和播后刷新等异步结果写回前须核对请求所属的详情或季，避免旧结果覆盖恢复后的快照。

**播放停止与进度上报**

- 保留独立的 `playbackReportScope`（`SupervisorJob() + Dispatchers.IO`）、会话内 `reportMutex` 和 `sessionStopped` 去重。避免把待完成的停止上报绑定到随页面或账号结束的任务。
- 使用旧会话捕获的服务器、条目、媒体源和会话 ID，维持原有的上报顺序。停止时发送一次 `reportPlaybackStopped`，满足已看条件时再调用 `setPlayed`。
- 代次校验用于隔离本地进度、首页续播和剧集的界面更新。即使代次变化，也要允许旧会话完成对原服务器的停止上报。检查旧会话的回调无法修改新会话。

## 6. 验证与验收

### 6.1 执行频率与命令

从仓库根目录运行。每个独立拆分提交执行 A 组和相关场景。Phase 0、各页面拆分完成后、每次 Coordinator 移交后以及最终验收执行 B 组。Phase 0 与最终验收另执行 C 组。设备测试需准备对应的 TV 和移动设备或模拟器，分别核实实际运行的设备及结果。

```powershell
# A 组 · 双端 JVM 测试与 Debug 构建
.\gradlew.bat :app:testTvDebugUnitTest :app:testMobileDebugUnitTest
.\gradlew.bat :app:assembleTvDebug :app:assembleMobileDebug

# B 组 · 双端 Lint 与设备回归
.\gradlew.bat :app:lintTvDebug :app:lintMobileDebug
.\gradlew.bat :app:connectedTvDebugAndroidTest
.\gradlew.bat :app:connectedMobileDebugAndroidTest

# C 组 · 双端 Release 构建，按 ABI 拆包
.\gradlew.bat :app:assembleTvRelease :app:assembleMobileRelease -PsplitAbi=true
```

上次 P0/P1 验证结果仅供比较。下表的“每端”分别指 TV 和 Mobile，新增用例计入实际总数。

| 检查 | 上次记录 | 通过标准 |
| --- | --- | --- |
| JVM 测试 | 每端 271/271 | 原有及新增用例全部通过，核对用例数和跳过项 |
| 设备测试 | 每端 6/6 | 两端均实际执行，保留全部已有覆盖 |
| Lint | 每端 0 个错误、190 个警告 | 零错误，对比报告明细，无新增警告 |
| Debug 与 Release | 2 个 Debug 包、4 个未签名 Release 包 | 双端构建均成功，按现有 ABI 与签名配置检查产物，无需发布 |

重点核对 `MainActivityRoutingTest`、`DashboardItemsTest`、`DetailsInteractionsTest`、`DetailsRatingsTest`、`PlayerUiLogicTest`、`PlayerBentoOsdTest`、`PlayerTouchGestureLogicTest`、`AccountSwitchTest`、`SettingsControlsTest` 和 `TvViewportScaleTest`。

### 6.2 现有覆盖与待补用例

[AccountSwitchTest](../app/src/test/java/app/cineark/tv/feature/player/AccountSwitchTest.kt) 覆盖切号时的状态清理。[DeviceRegressionTest](../app/src/androidTest/java/app/cineark/tv/feature/player/DeviceRegressionTest.kt) 已覆盖延迟 A → B 回写和窄屏六个评分。保留上述用例，在对应业务迁移之前补齐以下验证。

| 场景 | 操作与预期 |
| --- | --- |
| A → B → A | 延迟首次 A 的响应，第二次 A 返回不同内容后再释放旧响应。首页、续播与缓存均保持第二次 A 的结果 |
| 同服刷新 | 播放中重载相同服务器、用户和地址。旧首页响应失效，控制器持续工作。电影播完触发一次完成事件，未取消连播的剧集自动进入下一集 |
| 同服跨剧返回 | 从 A 进入 B，延迟 B 的分集响应。返回 A 后放行 B 的请求并等待任务结束，确认详情、选中季和分集仍属于 A |
| 停止播放与切号交错 | 延迟旧会话上报，切到新账号并触发重复停止回调。原服务器只收到一次停止上报，已看状态符合原规则，新账号界面无旧进度 |
| 详情与预取竞争 | 连续打开搜索结果、榜单条目和跨服候选，延迟旧详情响应。最终详情、预取目标和起播服务器一致 |
| 连续切集 | 先取消连播或关闭跳过提示，再切换剧集。按剧集重置的标记不串集，页面级状态遵循原生命周期 |

### 6.3 双端交互走查

- **设置页**　验证单栏和三栏切换、多选子页返回父行焦点、开源协议滚动与返回。
- **详情页**　依次打开版本、音轨、跨服和单集菜单，检查逐层关闭。经演职员或相似推荐进入二级详情后逐层返回，确认焦点和选择项恢复。
- **首页**　TV 冷启动焦点落在推荐区，顶栏向下进入列表，返回回顶和详情返回时的滚动位置正确。检查续播长按删除。移动端竖屏分别验证 0、1、2、3 和 6 个评分，摘要与评分互不遮挡，窄屏可滑到最后一项。双端不重新出现已移除的冗余来源文案。
- **播放器**　TV 检查方向键、长按、控制栏、选集抽屉和 Bento 浮窗。移动端检查锁屏及触摸手势。双端检查暂停、自动隐藏、快进预览与松手提交、跳过片段、双击返回、自动连播和退回详情。

### 6.4 执行记录

实施时按阶段追加记录，Phase 3 每个 Coordinator 单独一行。未执行或因设备不可用而跳过的项目标记为待验证。最终验收需能追溯到各端报告和对应代码版本。

| 阶段 | 提交或快照 | 设备与变体 | 测试、Lint 与构建结果 | 交互走查及遗留问题 |
| --- | --- | --- | --- | --- |
| Phase 0（基线快照） | `c9a65e8` | `flow_tv_1080p` AVD (`sdk_google_atv64_x86_64`, API 36)；`tvDebug` / `mobileDebug` / `tvRelease` / `mobileRelease` (`-PsplitAbi=true`) | JVM 每端 271/271；设备测试每端 6/6；Lint 每端 0 错误、191 警告（4 提示，共 195 项，已存基线快照）；2 Debug + 4 未签名 Release 分 ABI 包均成功 | 仅本机含 TV 模拟器，无物理手机/手机 AVD；移动端设备测试以 `mobileDebug` 变体（`IS_TV_FLAVOR=false` + 手机/紧凑配置）在 `flow_tv_1080p` 上实跑；6.3 真机交互走查待验证 |
| Phase 1a（模型与纯函数） | `73b6386` | `tvDebug` / `mobileDebug`（A 组） | JVM 每端 271/271（0 失败 0 跳过）；双端 Debug 构建通过；54 处调用全部迁至 `MediaMatchingRules.kt` | 无新增问题 |
| Phase 1b（设置页拆分） | `3611a66` | `flow_tv_1080p` AVD (API 36)；`tvDebug` / `mobileDebug`（A+B 组） | JVM 每端 271/271；设备测试每端 6/6；Lint 每端 0 错误、191 警告（`DIFF: NONE`）；双端 Debug 构建通过（`SettingsScreenV2.kt` 2,345 → 735 行） | 6.3 设置页双端交互走查待验证 |
| Phase 2a（详情页拆分） | `742ed83` | `flow_tv_1080p` AVD (API 36)；`tvDebug` / `mobileDebug`（A+B 组） | JVM 每端 278/278（含工作区同期未提交的移动端备份新增 7 条单测，原 271 条全过）；设备测试每端 6/6；Lint 每端 0 错误、191 警告（`DIFF: NONE`）；双端 Debug 构建通过（`MediaDetailsScreen.kt` 2,586 → 861 行） | 已原样保留工作区未提交的 `MobileBackup*` 外部改动未混入提交；6.3 详情页双端交互走查待验证 |
| Phase 2b（首页拆分） | `0db6711` | `flow_tv_1080p` AVD (API 36)；`tvDebug` / `mobileDebug`（A+B 组） | JVM 每端 278/278；设备测试每端 6/6；Lint 每端 0 错误、191 警告（`DIFF: NONE`）；双端 Debug 构建通过（`DashboardScreen.kt` 3,872 → 1,242 行） | 6.3 首页双端交互走查待验证 |
| Phase 2c（播放器独立组件拆分） | `09ba212` | `flow_tv_1080p` AVD (API 36)；`tvDebug` / `mobileDebug`（A+B 组） | JVM 每端 278/278；设备测试每端 6/6；Lint 每端 0 错误、191 警告（`DIFF: NONE`）；双端 Debug 构建通过（`PlayerScreen.kt` 2,711 → 1,304 行） | 6.3 播放器双端交互走查待验证 |
| Phase 3 前置补测（6.2 五项场景） | `35900b0` | `flow_tv_1080p` AVD (API 36)；`tvDebug` / `mobileDebug`（A+B 组） | 在原 `MainViewModel` 实现上新增 5 项高风险设备回归（A→B→A、同服刷新、停播与切号交错含已看/未看双分支、详情与预取竞争、连续切集）：JVM 每端 278/278；设备测试每端 11/11；Lint `DIFF: NONE` | 独立测试提交，未改动业务实现 |
| Phase 3 #1（`LibraryBrowseCoordinator`） | `c4de592` | `flow_tv_1080p` AVD (API 36)；`tvDebug` / `mobileDebug`（A+B 组） | JVM 每端 278/278；设备测试每端 11/11；Lint 每端 0 错误、191 警告（`DIFF: NONE`）；双端 Debug 构建通过 | 接管 `libraryPageJob`、`libraryReloadJob`、`viewMemoryCache` 与 `activeLibrary*` |
| Phase 3 #2（`AppMaintenanceCoordinator`） | `dcf790f` | `flow_tv_1080p` AVD (API 36)；`tvDebug` / `mobileDebug`（A+B 组） | JVM 每端 278/278；设备测试每端 11/11；Lint 每端 0 错误、191 警告（`DIFF: NONE`）；双端 Debug 构建通过 | 接管 `updateJob`、缓存统计清理、备份恢复、TMDB 测试与更新检查 |
| Phase 3 #3（`CrossServerAndSearchCoordinator`） | `c5c5957` | `flow_tv_1080p` AVD (API 36)；`tvDebug` / `mobileDebug`（A+B 组） | JVM 每端 278/278；设备测试每端 11/11；Lint 每端 0 错误、191 警告（`DIFF: NONE`）；双端 Debug 构建通过 | 接管 `searchJob`、`crossServerVersionJob` |
| Phase 3 #4（`HomeAndAccountCoordinator`） | `7eac71a` | `flow_tv_1080p` AVD (API 36)；`tvDebug` / `mobileDebug`（A+B 组） | JVM 每端 278/278；设备测试每端 11/11；Lint 每端 0 错误、191 警告（`DIFF: NONE`）；双端 Debug 构建通过 | 接管 `homeJob`、`chartsJob`、`heroFocusJob` 与 `isPlayableDirectUrl`；`loadServerHome` 代次与切号留门面 |
| Phase 3 #5（`DetailsNavigationCoordinator`） | `6d39f65` | `flow_tv_1080p` AVD (API 36)；`tvDebug` / `mobileDebug`（A+B 组） | JVM 每端 278/278；设备测试每端 11/11；Lint 每端 0 错误、191 警告（`DIFF: NONE`）；双端 Debug 构建通过 | 接管 `detailJob`、`personJob`、`episodesJob`、导航栈与季集；跨域取消顺序留门面 |
| Phase 3 #6（`PlaybackSessionCoordinator`） | `7a9b165` | `flow_tv_1080p` AVD (API 36)；`tvDebug` / `mobileDebug`（A+B 组） | JVM 每端 278/278；设备测试每端 11/11；Lint 每端 0 错误、191 警告（`DIFF: NONE`）；双端 Debug 构建通过（`MainViewModel.kt` 3,592 → 550 行） | 接管 `playbackJob`、`prefetchJob` 与独立 `playbackReportScope` |
| 最终验收（A+B+C 全量） | `7a9b165`（本记录随后提交） | `flow_tv_1080p` AVD (API 36)；`tvDebug` / `mobileDebug` / `tvRelease` / `mobileRelease` (`-PsplitAbi=true`) | JVM 每端 278/278（6.1 全部 10 个重点测试类 0 失败 0 跳过）；设备测试每端 11/11；Lint 每端 0 错误、191 警告（`DIFF: NONE`）；2 个 Debug 包（`app-tv-debug.apk` 42.97 MB、`app-mobile-debug.apk` 42.97 MB）+ 4 个未签名 Release 分 ABI 包（`tv-arm64-v8a` 9.76 MB、`tv-armeabi-v7a` 8.38 MB、`mobile-arm64-v8a` 9.35 MB、`mobile-armeabi-v7a` 7.98 MB）及 `lintVital` 全部通过 | 物理 TV 与物理移动端 6.3 人工交互走查待验证；移动端 `connectedMobileDebugAndroidTest` 在 `flow_tv_1080p` 上完成（无物理手机/手机 AVD），后续真机验证后补记 |

### 6.5 独立设备交互回归与深链调整

本轮基于 `be48af1` 和工作区 P1 修复。两台模拟器均运行 Android 16（API 36），使用 ADB 序列号分别安装对应变体的应用和测试 APK。复测前用 `adb devices` 和 `adb -s <序列号> emu avd name` 核对映射，端口可能随启动方式变化。

| 变体 | AVD | 本次序列号 | 屏幕 |
| --- | --- | --- | --- |
| Mobile Debug | `cineark_phone_api36`（Pixel 6，Google APIs x86_64） | `emulator-5564` | 1080 × 2400，420 dpi |
| TV Debug | `flow_tv_1080p`（Android TV x86_64） | `emulator-5562` | 1920 × 1080，320 dpi |

[页面交互测试](../app/src/androidTest/java/app/cineark/tv/feature/player/InteractionRegressionTest.kt) 使用实际 Compose 页面和本地样例数据。设置页检查评分子页、父行焦点和协议滚动。首页检查遥控器上下切换、续播长按移除、经详情进入演员和相似影片后逐级返回、滚动位置恢复及回顶。详情页检查版本、音轨、跨服面板、单集长按和简介返回。播放器使用离线音频，覆盖暂停、快进提交、控制栏隐藏、双击返回、手机锁屏与解锁、TV 选集抽屉和设置面板。

[设备回归测试](../app/src/androidTest/java/app/cineark/tv/feature/player/DeviceRegressionTest.kt) 另覆盖窄屏 0、1、2、3、6 个评分、片头提示、连播、切号和延迟响应。深链用例通过本地模拟媒体服务验证 Intent 参数、连续打开时取消旧请求、详情未命中时回退到媒体库查询，以及空剧集不会重复导航。

回归中修复了 TV 首页焦点任务同步完成时访问未初始化变量的问题，以及手机单集简介返回时误关底层菜单的问题。调整深链前，两端分别通过 19/19 项设备用例。

深链调整后，TV 与 Mobile 各通过 20/20 项设备测试和 278/278 项 JVM 测试，无失败或跳过。双端 Debug 构建成功，Lint 各有 0 个错误、191 个警告、4 个提示。本次通过 AndroidJUnitRunner 在指定设备上执行，原始日志保存在本机构建目录 `app/build/reports/p2-interactions/`。本轮未复测 Release 构建或物理设备。

## 7. 后续单独评审

本轮暂缓 `PlayerUiStateHolder`、按键分发合并、详情返回策略重写、`MainUiState` 分片、子包整理及 CI 行数告警。后续可结合实际变更频率评估 `AccountMenuOverlay.kt`、`PlayerTouchChrome.kt`、`TvFocus.kt`、`PlayerBentoOsdPanel.kt`、`PlayerController.kt`、`LibraryScreen.kt` 和 `SettingsControls.kt`。不为达到固定行数拆散需要共享生命周期的代码。
