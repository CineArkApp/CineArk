> 历史记录。当前模块、任务和测试流程见[开发手册](development.md)。

# CineArk 第二轮拆分与 Agent 交接方案

**状态**　已完成并合入 `main`（基线 `7fc0817`；Agent A 详情拆分 A1–A3 见 `7b33f24`；Agent B 首页拆分 B1–B3 见 `160c81d` / `788af67`；后续网络限流、缓存一致性与 Hero 预告片治理见 `2061db0`、`f176944`、`5f9d284`、`0f2aee3`）。Agent C（Lint 警告分批治理）仍为后续独立任务。接续 [第一轮重构及回归记录](refactoring-plan.md#65-独立设备交互回归与深链调整)。

## 1. 分工和执行顺序

| 负责人 | 工作范围 | 依赖 | 交付 |
| --- | --- | --- | --- |
| 集成负责人 | 保存可恢复的当前基线、分配工作区、最终验收 | 首先执行 | 基线提交号、测试结果 |
| Agent A | [DetailsNavigationCoordinator.kt](../app/src/main/java/app/cineark/tv/feature/player/DetailsNavigationCoordinator.kt) 及新增详情文件 | 基线完成后可与 B 并行 | A1 快照、A2 分集、A3 用户操作，三个独立提交 |
| Agent B | [DashboardScreen.kt](../app/src/main/java/app/cineark/tv/feature/player/DashboardScreen.kt) 及新增首页文件 | 基线完成后可与 A 并行 | B1 分区规则、B2 收藏、B3 首页，三个独立提交 |
| 集成负责人 | 合并 A、B，复查变更并跑第 5 节 | 两条任务完成 | 测试报告、变更摘要、未验证项 |
| Agent C（可选） | Lint 分类和第一批低风险修复 | 合并验收后单独启动 | 独立变更及告警差异，不影响 A、B 的验收 |

A 内部按 A1 → A2 → A3 执行，B 内部按 B1 → B2 → B3 执行。若只有一个执行者，建议先 B 后 A。以下 Kotlin 文件均位于 `app/src/main/java/app/cineark/tv/feature/player/`，保持现有包名。

### 交接前先保存基线

编写方案时，`main` 的 HEAD 为 `be48af1`。**直接从这个提交新建工作区会遗漏上一轮 P1 修复和 P2 交互回归。** 先重新检查当前状态，若这些改动已提交，使用包含它们的最新基线。

1. 运行 `git status --short --untracked-files=all`、`git diff` 和 `git diff --cached`。核对两个 Coordinator 的修改、`MainViewModel.kt`、`DashboardScreen.kt`、`MediaDetailsScreen.kt`、设备测试和文档。特别核对新增的 [InteractionRegressionTest.kt](../app/src/androidTest/java/app/cineark/tv/feature/player/InteractionRegressionTest.kt) 已纳入基线。
2. 由集成负责人将相关改动保存为独立本地提交，或使用同一份包含未跟踪测试的可恢复快照。排除无关改动、本地凭据、签名材料和构建产物。记录基线标识，两个执行者使用相同起点。不要清理或覆盖现有工作区。
3. 并行开发使用两个独立 worktree，建议分支 `codex/details-split` 和 `codex/dashboard-split`。只在各自目录中构建。共用一对模拟器时，设备测试排队执行，避免后一次安装覆盖前一次 APK。
4. 基线验证见第 5 节。遇到已有失败，先记录原始表现和复现步骤，区分环境问题与代码回归。

### 两条任务的共同约束

- 保持 `MainActivity`、`NavState`、`vm.*`、`MainUiState`、`AppGraph` 和现有 Coordinator 对外签名。沿用当前依赖与模块，不新增框架或拆分状态流。
- 功能、文案、样式、默认值和事件顺序保持一致。移动完整函数及其私有辅助逻辑。跨文件共享才使用 `internal`，Kotlin 顶层 `private` 只能在本文件访问。
- 不修改播放会话、首页请求、深链处理、数据库或 Gradle 配置。发现业务缺陷时单独记录复现路径和影响，避免把修复混入移动提交。
- A、B 各自新增测试文件。已有 [DeviceRegressionTest.kt](../app/src/androidTest/java/app/cineark/tv/feature/player/DeviceRegressionTest.kt)、[InteractionRegressionTest.kt](../app/src/androidTest/java/app/cineark/tv/feature/player/InteractionRegressionTest.kt) 和公共文档由集成负责人维护。禁止删除用例或放宽断言来消除失败。
- 行数用于识别职责集中的位置。验收看职责、状态归属、可独立回退和行为等价，不设强制行数上限。

## 2. Agent A · 详情业务拆分

当前 `DetailsNavigationCoordinator.kt` 约 1,101 行。保留它作为详情入口，集中处理导航顺序、服务器选择、详情加载和人物加载。不要把整个 Coordinator 实例传给子组件。

| 文件 | 唯一持有的状态 | 主要职责 |
| --- | --- | --- |
| `DetailsNavigationCoordinator.kt` | `detailJob`、`personJob`、`currentDetailServer` | 任务取消顺序、详情与人物入口、搜索命中、榜单、外部视频和子组件接线 |
| `DetailsSnapshotStack.kt` | 详情栈、人物栈、详情快照结构 | 捕获与恢复快照、出栈、清空 |
| `DetailsEpisodeLoader.kt` | `episodesJob`、`episodeGeneration` | 季集加载、续播合并、预览集和播后刷新 |
| `DetailsActionHandler.kt` | `detailsNoticeTick` | 收藏、已看、移除续播及提示消费 |

### A1 · 快照栈

- 迁移 `DetailSnapshot`、`detailBackStack`、`personBackStack` 和入栈条件。建议用接收当前状态和服务器的入栈方法、可空出栈结果及纯状态恢复函数。栈本身不启动协程、不持有仓库。
- 原 Coordinator 保留 `pushDetailSnapshot`、`popDetailSnapshot`、`pushPersonSnapshot`、`popPersonSnapshot`、`clearNavigationSnapshots` 的调用入口。由它先取消对应请求，再出栈并恢复服务器和状态，即使空栈也维持原取消行为。
- 详情快照保留原始可空的 `currentDetailServer`。不要用带回退逻辑的 `detailServer()` 替代。恢复时只合并原快照字段，清空跨服搜索结果、加载和错误，保留当前账号的新首页数据。人物栈独立恢复。
- 新增 `DetailsSnapshotStackTest.kt`。覆盖空栈、多级后进先出、两栈交错、跨服恢复、清空和返回时首页新数据不丢失。

### A2 · 季集与播放进度

- 整体迁移 `loadSeasons`、`selectSeason`、`loadEpisodes`、`mergeEpisodesWithLocalPositions`、`ensureEpisodesLoadedForEpisode`、`refreshSeriesEpisodesAfterPlayback` 和 `cancelEpisodes`。旧类不得留下第二份任务或代次计数。
- 按需传入现有作用域、仓库与 DAO 提供函数、只读状态、状态更新函数、账号代次、详情服务器和当前播放剧集 ID 的读取函数。服务器、账号和季必须在需要时读取，避免构造时固化。
- 保持现有挂起函数的调用方式。调用方等待完成的逻辑不能改成独立的 `launch`。保留取消检查，以及网络、Room、预览详情请求返回后的有效性检查。账号、详情服务器、条目、季与分集代次按原路径核对。
- `cancelPendingDetailLoad()` 保持先取消详情、再使分集失效。详情返回、清栈、切号、切服、重新选季都要接入同一个失效入口。保留 `homeEpoch` 与 `accountEpoch` 的区别。
- `toggleItemPlayed` 标记整剧后仍需重新加载选中季。给 A3 保留窄接口，例如 `reloadSelectedSeason(seriesId)`，由加载器读取当前选中季并按原条件重载。不能只按名字迁走私有 `loadEpisodes` 后遗漏该调用。
- 在 `DetailsEpisodeRegressionTest.kt` 增加同一剧集快速切季的延迟响应测试。先阻塞旧季请求，再完成新季请求，最后放行旧请求并等待其结束，断言选中季、列表和预览集一致。使用可控响应或任务完成信号，避免固定睡眠。

### A3 · 详情用户操作

- 迁移 `toggleFavorite`、`toggleItemFavorite`、`togglePlayed`、`toggleItemPlayed`、`removeFromResume`、`emitDetailsNotice` 和 `consumeDetailsNotice`。保留原入口和回调默认值。
- 明确收藏列表刷新、续播刷新和整剧分集重载三个回调。详情服务器与当前首页服务器可能不同。保留原有同服判断、局部更新、账号代次校验、提示与 `onResult` 的顺序。
- 增加操作测试，覆盖跨服同 ID 条目不会误改主服列表、成功与失败回调、整剧标记后的选季刷新、旧提示 tick 不会清掉新提示。若基线存在不符合预期的行为，先记录，单独安排修复。
- `prepareItem` 仍由普通详情与深链共用。`loadItemOnServer`、`loadSearchHit`、`loadChartWork` 和 `openPerson` 保留在原类。它们涉及同一批取消和写回逻辑，本轮不再拆查询层。

## 3. Agent B · 拆分 DashboardContent

当前 `DashboardScreen.kt` 约 1,244 行，`DashboardContent` 从第 485 行延续到文件末尾。按可见页面与纯计算分离，保留 [DashboardFocusModels.kt](../app/src/main/java/app/cineark/tv/feature/player/DashboardFocusModels.kt) 中已有的焦点恢复算法。

| 文件 | 保留或迁入内容 |
| --- | --- |
| `DashboardScreen.kt` | 页面入口、导航栏、续播菜单、共享焦点状态、Hero 初始化、标签分派、媒体库入口、首页等待与空态 |
| `DashboardSections.kt` | 分组、排序、分区索引和首个可聚焦行的纯计算 |
| `DashboardFavoritesList.kt` | 收藏空态、收藏分区、垂直导航、返回焦点和收藏列表 |
| `DashboardHomeList.kt` | 首页列表组合、各行的回调接线与内容边距 |
| `DashboardHomeNavigation.kt`（按需） | 仅当 B3 后仍难阅读时，提取首页局部的导航和返回效果。保持调用位置与生命周期 |

### B1 · 提取分区计算

- 将 `favGroups`、`favTypes`、`favSectionEntries` 与 `groups`、`orderedTypes`、`firstSectionKey`、`homeSectionEntries`、`homeSectionIndexMap` 的纯计算移入 `DashboardSections.kt`。复用已有的 `DashboardSectionEntry`，不创建第二套焦点模型。
- 调用方保留原有 `remember` 的输入与作用域。函数只接收构造分区所需数据，不接收整个 UI 状态或创建 `FocusRequester`。保持数据项顺序、已有排序常量、未知类型追加规则和空列表处理。
- 在 `DashboardSectionsTest.kt` 覆盖下表。检查逻辑分区位置与实际 `LazyColumn` 一一对应，返回目标缺失时沿用现有回退逻辑。

| 场景 | 必须保持的规则 |
| --- | --- |
| 首页显示推荐 | `hero` 占第一个位置，首个正文行仍按续播、媒体库入口、榜单、具体媒体库、类型分组的优先级选择 |
| 隐藏推荐、缺少部分分区 | `columnIndex` 连续，首个正文行可获焦，尾部 `bottom_spacer` 不进入可导航分区 |
| 有独立媒体库分区 | 使用 `sec_<viewId>`，不再重复生成类型分组 |
| 无独立媒体库分区 | 使用 `type_<类型名>`。它和具体媒体库分区均保留 `hasViewAllTail = true` |
| 收藏与首页存在相同条目 ID | 按分区和条目共同定位。收藏列表布局键为 `type.name`，返回和横向滚动键为 `fav_<类型名>` |

### B2 · 先拆收藏

- 将 `tab == DashboardTab.FAVORITES` 分支提取为 `DashboardFavoritesList`。保留分支的提前返回，避免收藏空态落入首页。保持空态时的加载判断、返回顶栏和消费返回目标的时机。
- 收藏页自己的 `favScope`、`favNavJob`、`pendingFavSectionIdx` 和恢复效果留在收藏分支的组合生命周期。继续使用父级传来的 `favoritesListState`、行状态读取函数、焦点请求器与定位算法。
- 父级持有 `activeReturnFocus`。通过清空目标的回调接线，区分仅通知外层消费与同时清空局部目标的现有路径。保留 `returnFocus` 和 `activeReturnFocus` 的语义差异。
- 增加 `DashboardFavoritesRegressionTest.kt`，覆盖空收藏、分组切换、打开收藏详情再返回、目标被移除后的回退。TV 验证焦点落点，手机验证列表位置与触摸可达。

### B3 · 再拆首页

- `DashboardContent` 保留共用状态和控制流，依次处理媒体库、收藏、首页等待或空态，再调用 `DashboardHomeList`。保留 `rowListStates`、`returnCardFocusRequester`、分区请求器映射、Hero 索引与焦点、首次落焦及回顶信号的原有所有者。
- 首页列表继续按原顺序渲染推荐、续播、媒体库入口、榜单、具体媒体库或类型分组、底部留白。复用现有 `DashboardHero` 和 `DashboardRows` 组件。保持插槽键、边距、`LocalBringIntoViewSpec`、`Modifier` 顺序以及点击前保存焦点的时机。
- `heroFocusedSync` 是函数内的匿名同步标志。留在父级，通过读取及更新回调共享，不复制为另一个 `remember`，也不向子组件暴露匿名对象。保留同步值和 Compose 状态的更新顺序。
- 若提取导航辅助函数，在首页同一分支中创建原有的作用域和任务。不要把共享状态移入 `LazyColumn.item`。不要复制整套页面参数给每个子组件，可按数据、样式和事件分组，避免引入缓存过期回调的长寿命对象。
- **防止 TV 焦点崩溃复发。** 收藏跳行、首页向上回推荐、首页向下跳行三处保留 `CoroutineStart.LAZY`、先登记任务再 `start()`、`finally` 只清理当前任务的约束。禁止恢复闭包读取尚未赋值的 `lateinit var job` 写法。
- 验证 TV 初始落焦、推荐与顶栏往返、连续上下键、续播长按、返回原卡片和回顶。手机检查竖屏评分、列表滚动、底栏切换、详情逐层返回。保留 [现有交互测试](../app/src/androidTest/java/app/cineark/tv/feature/player/InteractionRegressionTest.kt)，补测收藏分支和隐藏推荐时的首行。

## 4. Agent C · 后续 Lint 治理

等 A、B 合并并通过验收后再启动。当前报告每端 0 个错误、191 个警告、4 个提示。两端共享源码，同一位置的警告先去重，避免重复修改。以合并后重新生成的 XML 为准。

| 类别 | 审核时 TV 警告数 | 第一批处理方式 |
| --- | ---: | --- |
| `UseKtx` | 70 | 先挑语义等价、已有依赖支持的调用。检查空值、异常、资源关闭和提交时机 |
| `ModifierParameter` | 43 | 独立处理私有组件，先找齐位置参数调用，保持 Modifier 链顺序和默认值 |
| `UnusedResources` | 33 | 先出清单，交叉核对双变体、Manifest、动态查找和构建产物后再单独处理 |
| 依赖版本、图标及其他 | 45 | 分类记录，依赖升级、资源删除和构建链调整另开任务 |

第一批以一类、一个可独立回退的提交为单位。提交修复前后的告警 ID、相对文件和数量。禁止通过批量抑制、更新忽略基线或降低检查级别达标。

## 5. 验收、报告和回退

### 执行频率

- **每个独立提交** 跑双端 JVM 单测与 Debug 构建，另跑本次变动对应的设备用例。禁止两个 worktree 同时安装到同一设备。
- **分支交付与合并后** 运行两端全部设备测试和 Lint。最终合并后再检查分 ABI Release 构建，无需签名或发布。记录实际执行的任务、设备、结果及未执行项。
- **通过标准** 原有每端 278 项 JVM 和 20 项设备用例全部保留并通过，新增测试另计，无失败或跳过。Lint 零错误，按问题 ID、代码位置和内容对比，无新增警告。新文件导致行号变化时核对迁移前后的同一问题。失败时定位引入问题的最小提交，单独修复或回退该提交，保留他人的工作。

### 设备用例归属

| 任务 | 重点覆盖 |
| --- | --- |
| A | `returningToSeriesIgnoresLateEpisodesFromNestedDetail`、`rapidDetailSwitchesKeepFinalDetailPrefetchAndPlaybackServerConsistent`、`deepLinkOnlyNavigatesForLatestPlayableTarget`、同服刷新、切号、停止上报、剧集连播 |
| B | `dashboardDetailAndNestedRoutesReturnToResumeThenHero`、`homeResumeLongPressRemovesOnlySelectedItem`、`sixRatingsFitOnOneScrollableLineAtNarrowWidth`、新增收藏与首行用例 |
| 集成 | 完整运行 [DeviceRegressionTest](../app/src/androidTest/java/app/cineark/tv/feature/player/DeviceRegressionTest.kt)、[InteractionRegressionTest](../app/src/androidTest/java/app/cineark/tv/feature/player/InteractionRegressionTest.kt) 及新测试类，核对双端结果 |

### Windows 验证命令

在仓库根目录执行。以下为本机已有 AVD 名称和上轮端口。先启动对应模拟器并按实际端口调整，确认名称匹配后再安装。仅对测试模拟器执行，不向连接的个人设备安装。

```powershell
.\gradlew.bat :app:testTvDebugUnitTest :app:testMobileDebugUnitTest :app:assembleTvDebug :app:assembleMobileDebug
.\gradlew.bat :app:assembleTvDebugAndroidTest :app:assembleMobileDebugAndroidTest
.\gradlew.bat :app:lintTvDebug :app:lintMobileDebug
.\gradlew.bat :app:assembleTvRelease :app:assembleMobileRelease -PsplitAbi=true

$adb = Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe'
& $adb devices
$targets = @(
    @{ Serial='emulator-5562'; Avd='flow_tv_1080p'; Flavor='tv'; Package='app.cineark.tv.debug' }
    @{ Serial='emulator-5564'; Avd='cineark_phone_api36'; Flavor='mobile'; Package='app.cineark.app.debug' }
)
foreach ($target in $targets) {
    $serial = $target.Serial
    $flavor = $target.Flavor
    $name = & $adb -s $serial emu avd name | Select-Object -First 1
    if (!$name -or $name.Trim() -ne $target.Avd) { throw "设备不匹配 $serial" }
    & $adb -s $serial install -r -t "app/build/outputs/apk/$flavor/debug/app-$flavor-debug.apk"
    if ($LASTEXITCODE) { throw "安装应用失败 $flavor" }
    & $adb -s $serial install -r -t "app/build/outputs/apk/androidTest/$flavor/debug/app-$flavor-debug-androidTest.apk"
    if ($LASTEXITCODE) { throw "安装测试包失败 $flavor" }
    $runner = "$($target.Package).test/androidx.test.runner.AndroidJUnitRunner"
    $result = & $adb -s $serial shell am instrument -w -r $runner
    $result | Tee-Object -FilePath "app/build/reports/$flavor-instrumentation.txt"
    if ($LASTEXITCODE -or !($result -match '^OK \(\d+ tests?\)') -or ($result -match '^INSTRUMENTATION_STATUS_CODE: -')) {
        throw "设备测试未通过 $flavor"
    }
}
```

检查每个变体最终的 `OK (N tests)` 与新增用例数量。设备测试的原始输出包含每个用例的状态，不能只看 ADB 返回码。无设备时明确标记待验证。

### 交付模板

每个 Agent 提交说明包含基线标识、分支与提交号、修改文件、状态及任务归属变化、验证命令与通过数量、未验证项、需要集成负责人处理的冲突。集成负责人记录合并后的最终结果。遇到其余领域的缺陷时附复现步骤，另开修复任务。

## 6. 可直接转发的指令

**给 Agent A**

> 阅读 `docs/refactoring-phase2-handoff.md` 第 1、2、5 节。确认起点包含最近的 P1 和 P2 修复后，按 A1、A2、A3 顺序拆分详情协调器。只改详情业务文件和你新增的测试。保留现有外部接口、任务取消顺序、分集代次保护和深链行为。每步独立提交并验证，最终按交付模板汇报。不要修改首页、共享测试、公共文档或推送远端。

**给 Agent B**

> 阅读 `docs/refactoring-phase2-handoff.md` 第 1、3、5 节。确认起点包含最近的 P1 和 P2 修复后，按 B1、B2、B3 顺序拆分 DashboardContent。只改首页入口、拆出的首页文件和你新增的测试。保留滚动状态、焦点生命周期、返回目标、列表键和 TV 任务启动顺序。每步独立提交并验证，最终按交付模板汇报。不要修改详情业务、共享测试、公共文档或推送远端。

**给 Agent C**

> A、B 合并验收后，阅读 `docs/refactoring-phase2-handoff.md` 第 1、4、5 节。重新生成并对比双端 Lint 报告，先处理一批语义等价的 UseKtx 警告。单独提交，提供前后数量、涉及文件及验证结果。其他类别只列清单，不升级依赖、不删除资源、不批量抑制告警、不推送远端。

## 7. 合并与后续治理验收记录

| 里程碑 | 提交 | 主要产出与文件规模 | 验证结果 |
| --- | --- | --- | --- |
| 第二轮基线 | `7fc0817` | 固化 P1/P2 修复、设备交互回归与本交接方案 | 作为 A、B 并行拆分的共同起点 |
| Agent A（详情业务拆分 A1–A3） | `7b33f24` | `DetailsNavigationCoordinator.kt` 1,101 → 660 行；拆出 `DetailsSnapshotStack.kt`（86 行）、`DetailsEpisodeLoader.kt`（271 行）、`DetailsActionHandler.kt`（201 行）及 3 个专属单元测试文件 | JVM 单元测试通过；保持快照、分集代次与跨服隔离约束 |
| Agent B（首页列表拆分 B1–B3） | `160c81d` / `788af67` | `DashboardScreen.kt` 1,242 → 770 行；拆出 `DashboardSections.kt`（111 行）、`DashboardFavoritesList.kt`（184 行）、`DashboardHomeList.kt`（510 行）及单测/双端回归测试 | JVM 与双端回归测试通过；保持焦点恢复与 TV 任务启动约束 |
| 网络、并发与缓存三轮治理 | `2061db0` / `f176944` / `5f9d284` | 新增 `RequestBackoff.kt`、`CoalescingTtlCache.kt`；单主机并发收敛至 3 API + 2 图片（峰值 5）；修复 429/5xx/401/200 错误页级联与负缓存污染、首页切号 3 分钟软缓存、资料 10 分钟持久冷却、媒体库修订联动、缩略图防抖宽限与暂停去重 | TV 与 Mobile JVM 单元测试各通过 377/377（含新增回归）；`lintTvDebug` 0 错误 |
| Hero 预告片播放升级 | `0f2aee3` | `ExternalVideoProvider` 豆瓣 Rexxar v2 + IMDb GraphQL；`DashboardHero` + `hero_trailer_player_view.xml` TextureView 淡出与播放失败自动切源 | TV 与 Mobile JVM 单元测试各通过 377/377；`lintTvDebug` 0 错误；物理设备手工走查待后续补记 |
