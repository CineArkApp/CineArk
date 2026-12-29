# CineArk 双端开发手册（TV / 手机独立演进 · 公共模块共同更新）

本文是 CineArk 拆分后的长期工程开发规范。仓库采用 **四模块单仓（Monorepo）** 结构：**Android TV**（`:app-tv`）与 **手机/平板**（`:app-mobile`）各自独立开发功能、UI、交互与发版；底层引擎与核心业务留在公共模块（`:core`、`:feature`）共同维护、共同更新。

> 关联文档：[拆分架构记录](device-migration.md) · [测试、升级与独立发布](testing-and-release.md) · [参与贡献](../CONTRIBUTING.md) · [SPDIF 原生库说明](../native/ffmpeg-spdif/README.md)

---

## 1. 核心协作原则

```text
   ┌─────────────────────────┐          ┌─────────────────────────┐
   │        :app-tv          │          │       :app-mobile       │
   │    app.cineark.tv       │   严禁   │    app.cineark.app      │
   │  TV 独立功能 / UI / 资源 │ ◄──✕──► │ 手机和平板功能 / UI / 资源 │
   │  独立版本号 · tv-v*      │  互相引用 │ 独立版本号 · mobile-v*  │
   └────────────┬────────────┘          └────────────┬────────────┘
                │                                    │
                │  显式注入 AppGraph / 端侧回调       │
                │  实现 ClientPlatform (SPI)         │
                ▼                                    ▼
   ┌──────────────────────────────────────────────────────────────┐
   │                          :feature                            │
   │     共享业务状态、MainViewModel、页面/播放会话/搜索/维护协调器     │
   │              （无 Compose UI · 无端侧分支）                    │
   └──────────────────────────────┬───────────────────────────────┘
                                  ▼
   ┌──────────────────────────────────────────────────────────────┐
   │                           :core                              │
   │   播放内核、解码/字幕/DV/弹幕、网络策略、Room 数据库、备份、更新校验  │
   │              （无 Compose UI · 无端侧分支）                    │
   └──────────────────────────────────────────────────────────────┘
```

后续所有迭代必须遵守以下 **四条铁律**：

1. **TV 端独立开发**：TV 专属页面、焦点交互、遥控器播控、扫码服务、刷新率同步、音频直通与 TV 设置只在 `:app-tv` 内演进，**不需要也不应被迫改动 `:app-mobile`**。
2. **手机与平板端独立开发**：手机/平板专属页面、底部导航、触屏手势、横竖屏与平板分栏、系统文件备份只在 `:app-mobile` 内演进，**不需要也不应被迫改动 `:app-tv`**。
3. **公共模块共同更新**：播放引擎、解码兼容、音字幕与弹幕、服务器协议、多线路容灾、数据库、缓存、备份内核、更新协议与业务状态管理统一在 `:core` / `:feature` 维护；**改一次公共模块，双端共享能力同步升级**。
4. **版本号与发版彻底解耦**：`:app-tv` 与 `:app-mobile` 各自管理 `versionCode` / `versionName` 与发布标签（`tv-vX.Y.Z` / `mobile-vX.Y.Z`）。单端改 UI 可单独发本端版本；公共模块更新后，既可双端同时发版，也可先发一端，另一端在下次发版时自动带入最新公共能力。

---

## 2. 模块职责与边界红线

> **重要提示（历史包名约定）**：为了兼容 Room 数据库、JNI 原生绑定（`SpdifMuxer`）及已发布应用的升级组件，四个模块的 Kotlin 源码包名仍沿用 `app.cineark.tv.*` 前缀。**判断代码归属一律以模块目录（`core/`、`feature/`、`app-tv/`、`app-mobile/`）为准，严禁仅凭包名里的 `tv` 字样判断。**

| 模块 / 目录 | 归属职责 | 严禁事项（红线） |
|---|---|---|
| **`:core`**<br>`core/src/main` | 播放内核（`PlayerController`、`PlayerRendererFactory`、缓冲/预读/302 换边）、DV/ASS/弹幕/片头片尾、Emby/Jellyfin 网络与安全策略、Room 数据库（`auth.db`、`playback_state.db`、`content_cache.db`）、`AppSettingsStore` 公共设置、`BackupManager`、`DeviceUpdateFeed` / `UpdateCoordinator`、`StartupGuard` / `CrashHandler`、`ClientPlatform` 接口。 | 严禁依赖 `:feature` 或任一应用模块；严禁引入 `androidx.compose.ui`、Activity/View、应用 `R` 或 `BuildConfig`；严禁写死 TV/手机专属 UI 逻辑或引入 `ZXing` / `libcineark_spdif.so`。 |
| **`:feature`**<br>`feature/src/main` | `AppGraph`、`MainViewModel`、`MainStateStore`、`MainUiState` 及各业务协调器（首页、媒体库、个人书架、搜索、详情、预告片、播放会话、维护/更新）。 | 严禁依赖 `:app-tv` 或 `:app-mobile`；严禁引入 `androidx.compose.ui`、焦点请求器（`FocusRequester`）、导航栈、弹窗或系统 UI 控制。 |
| **`:app-tv`**<br>`app-tv/src/main` | `app.cineark.tv` 入口（`MainActivity`、`CineArkAppHost`、`InstalledClient`）、TV 专属 UI/主题/导航/三栏设置、遥控器焦点与长按守卫、扫码登录/加线路/备份传输（ZXing）、`DisplayRefreshRateController`、`TvSettingsStore`、`TvAudioSink` / `SpdifMuxer` + `jniLibs/*/libcineark_spdif.so`、TV 资源（含 `ic_banner`）与 `cineark-tv://`。 | 严禁引用 `:app-mobile`；严禁引入手机触屏手势层、底部导航、系统文件选择器备份或手机/平板布局死分支。 |
| **`:app-mobile`**<br>`app-mobile/src/main` | `app.cineark.app` 入口（`MainActivity`、`CineArkAppHost`、`InstalledClient`）、手机竖/横屏与平板响应式 UI/底部导航/单双栏设置、触屏播控手势与锁屏、系统栏沉浸、`MobileAudioSink`、系统 SAF 文件备份（`MobileBackupFlow` / `MobileBackupFiles`）、`cineark-mobile://`。 | 严禁引用 `:app-tv`；严禁引入 `libcineark_spdif.so`、`SpdifMuxer`、`ZXing`、扫码 HTTP 服务、刷新率控制器、TV 长按守卫、TV 焦点陷阱或 TV 专属设置项。 |
| **`testing/`**<br>`testing/src` | 仅存放双端通用的跨客户端测试（如 `DeviceIsolationTest`、`ThirdPartyNoticesAssetTest`、共享备份/设置/播放/页面回归测试）与库测试夹具 `library-fixtures/TestClient.kt`。 | 端专属测试（TV 焦点、手机手势、平板表单、各端 `ArkUiProfile`）必须放进对应应用的 `src/test` 或 `src/androidTest`，不得塞回 `testing/`。 |

### 公共库与应用层的标准解耦桥接

需要让 `:core` 或 `:feature` 使用端侧差异化能力时，**严禁在公共库内做端侧硬编码判断**，统一走以下两种受控机制：

1. **`ClientPlatform` SPI（`:core` 层）**：定义在 `core/.../core/ClientPlatform.kt`，由 `:app-tv` 与 `:app-mobile` 各自的 `InstalledClient` 实现，并通过 `src/main/resources/META-INF/services/app.cineark.tv.core.ClientPlatform` 注册（由 `ServiceLoader` 加载，受 R8 `-keep class app.cineark.tv.app.InstalledClient { *; }` 保护）。提供版本、端标识、`DeviceSettingsSchema`、三方 API Key 与 `buildAudioSink(...)` 工厂。
2. **显式工厂注入（`:feature` 层）**：由各端 `MainActivity` 通过 `MainViewModel.factory(app, graph, ...)` 显式注入 `AppGraph` 与端侧策略回调（如 TV 端注入 `disableExoFrameRateSwitching`），公共业务层不强转或反向访问 `CineArkApplication`。

---

## 3. 开发决策树：接到需求先确定改哪里

| 需求类型 | 修改范围 | 是否需要同步改另一端 | 最低验证要求 |
|---|---|---|---|
| **1. TV 专属功能 / UI / 交互**<br>如：调整 TV 首页焦点动效、Bento OSD 样式、遥控快进交互、扫码页布局、TV 专属设置项 | 只改 `:app-tv`（含 `TvSettingsStore`、`app-tv/src/test`、`app-tv/src/androidTest`） | **不需要** | `:app-tv` 单测 + Lint + Debug 构建（涉及 UI 交互加测 TV 设备回归） |
| **2. 手机/平板专属功能 / UI / 交互**<br>如：改底栏样式、手势亮度/音量、横竖屏/平板双栏排版、SAF 备份交互 | 只改 `:app-mobile`（含 `app-mobile/src/test`、`app-mobile/src/androidTest`） | **不需要** | `:app-mobile` 单测 + Lint + Debug 构建（涉及 UI 交互加测手机/平板设备回归） |
| **3. 公共底层能力升级**<br>如：修复解码/DV/ASS/弹幕/302 换边/网络容灾/数据库迁移/更新校验 | 改 `:core` 或 `:feature`（及对应单测） | 逻辑自动共享；**仅当公共 API 签名变动时**同步适配双端调用点 | `:core` + `:feature` + **双端** 单测、Lint 与构建 |
| **4. 双端共同新功能（状态共享 + UI 各自设计）**<br>如：新增「按标签筛选」或「新弹幕源」 | 先在 `:core` / `:feature` 增加数据模型、状态字段与 `MainViewModel` 操作方法（带默认值保持兼容）；再按需分别在 `:app-tv`（遥控交互）与 `:app-mobile`（触控交互）实现各自 UI | 可同 PR 一起做，也允许**先合公共层 + 一端 UI，另一端后续迭代接入**（前提是另一端编译与单测保持全绿） | 改了公共层即跑**双端**单测与构建 |
| **5. 新增设置项**<br>区分「端专属」与「双端公共」 | **端专属**：留在目标端（TV 放 `TvSettingsStore` 并注册到 `SCHEMA`，手机端同理）；<br>**双端公共**：定义在 `core/.../AppSettingsStore.kt`（加入 `commonKeys` 与严格校验），双端各自决定如何展示 | 公共设置需在两端设置页分别决定是否暴露入口及文案；跨端备份自动按白名单过滤 | 双端单测（含 `BackupManagerTest` 与 `SettingsPersistenceTest`） |
| **6. 原生库 / 混淆 / 依赖升级**<br>如：`native/ffmpeg-spdif`、`gradle/libs.versions.toml`、`proguard-rules.pro` | SPDIF 仅动 `native/ffmpeg-spdif` 与 `:app-tv`；公共依赖动 `gradle/libs.versions.toml` | 公共依赖升级影响双端，需同步评估 | 双端 Release 构建 + `release.mjs --check` + 真机复验 |

### 代码快速定位索引（根目录均为 `<模块>/src/main/java/app/cineark/tv/`）

| 领域 | 公共层（`:core` / `:feature`） | TV 专属（`:app-tv`） | 手机与平板专属（`:app-mobile`） |
|---|---|---|---|
| **应用入口与路由** | `feature`: `app/AppGraph.kt`、`feature/main/MainViewModel.kt` | `app/MainActivity.kt`、`CineArkAppHost.kt`、`DeviceLogin.kt`、`InstalledClient.kt` | `app/MainActivity.kt`、`CineArkAppHost.kt`、`InstalledClient.kt` |
| **自适应与主题** | — | `core/ui/adaptive/ArkUiProfile.kt`（恒定 `TV`）、`core/ui/theme/TvFocus.kt`、`TvInputGestures.kt`、`TvDeferredTextField.kt` | `core/ui/adaptive/ArkUiProfile.kt`（`PHONE`/`TABLET`/`DESKTOP`）、`core/ui/theme/ArkMobileControls.kt`、`ArkSurfaceTokens.kt` |
| **首页与导航** | `feature`: `feature/home/*`、`feature/state/*` | `feature/home/TvNavigation.kt`、`TvDashboardTopBar.kt`、`TvHistoryCards.kt` | `feature/home/MobileNavigation.kt`、`DashboardMobileChrome.kt`、`MobileHistoryCards.kt` |
| **账号与线路** | `core`: `core/auth/*`<br>`feature`: `feature/account/AccountAndRouteCoordinator.kt` | `feature/account/TvAddAccountLayout.kt`、`QrLoginServer.kt`、`QrAddRouteServer.kt` | `feature/account/MobileAddAccountLayout.kt`、`MobileEditProfile.kt` |
| **设置与备份** | `core`: `core/settings/AppSettingsStore.kt`、`AudioOutputMode.kt`、`core/data/backup/BackupManager.kt` | `feature/settings/TvSettingsStore.kt`、`TvSettingsLayout.kt`、`TvControls.kt`、`BackupQrOverlay.kt`、`core/data/backup/BackupTransferServer.kt` | `feature/settings/MobileSettingsLayout.kt`、`DocumentBackup.kt`、`MobileBackupFlow.kt`、`core/data/backup/MobileBackupFiles.kt` |
| **播放器与音视频** | `core`: `feature/player/PlayerController.kt`、`PlayerRendererFactory.kt`、`dv/*`、`ass/*`<br>`feature`: `feature/player/PlaybackSessionCoordinator.kt`、`PlaybackSourceResolver.kt` | `feature/player/TvPlaybackControls.kt`、`TvVideoInput.kt`、`PlayerBentoOsdPanel.kt`、`TvDisplaySync.kt`、`DisplayRefreshRateController.kt`、`TvAudioSink.kt`、`audio/SpdifMuxer.kt` | `feature/player/MobilePlaybackControls.kt`、`MobilePlaybackInteraction.kt`、`PlayerTouchGestureLayer.kt`、`MobilePlayerOsdOverlay.kt`、`MobilePlayerSheetPanel.kt`、`MobileAudioSink.kt` |
| **更新与崩溃保护** | `core`: `feature/update/*`、`core/crash/StartupGuard.kt`、`CrashHandler.kt`<br>`feature`: `feature/main/AppMaintenanceCoordinator.kt` | `core/crash/CrashReportActivity.kt`、`RecoveryActivity.kt`、`AndroidManifest.xml` | `core/crash/CrashReportActivity.kt`、`RecoveryActivity.kt`、`AndroidManifest.xml` |

---

## 4. 公共模块（`:core` / `:feature`）共同更新规范

公共模块是 TV 与手机端共享的底座，每次改动都要遵守 **「向前兼容、接口克制、双端验证」** 原则：

1. **保持向后兼容与合理默认值**：
   * 给 `MainUiState`、`AppSettingsStore.Settings`、`PlayerController` 或协调器方法新增字段/参数时，优先提供默认值，避免单端迭代时强迫另一端立刻改 UI。
   * 如果必须修改现有公开方法签名或删除字段，**必须在同一提交中同步更新 `:app-tv`、`:app-mobile` 与 `testing/`**，严禁留下半截编译失败。
2. **绝不向公共层回流 UI 或平台判断**：
   * `:core` / `:feature` 只暴露**纯业务状态与业务意图**（如 `play(...)`、`toggleFavorite()`、`setSubtitleSize(...)`），不关心点击方式、焦距、弹窗样式、安全区或屏幕方向。
   * 需要端侧策略差异时，通过 `ClientPlatform`（如 `deviceSettingsSchema`、`buildAudioSink`）或 `MainViewModel.factory` 回调注入。
3. **设置与跨端备份一致性**：
   * 所有公共设置键必须同时登记在 `AppSettingsStore.commonKeys`、`SettingsReader` 严格类型校验与读写方法中，确保启动容错与 `BackupManager` 严格恢复使用同一套定义。
   * 像 `audio_output_mode` 这类「公共键、按端限定取值」的设置，必须在 `AppSettingsStore.deviceSettings(...)` 与枚举 `effectiveForPlatform(isTv)` 中统一过滤非法端侧值，严禁只在 UI 层隐藏选项。
4. **数据库与存储升级**：
   * 现有持久化基线：`auth.db`（v5）、`playback_state.db`（v4）、`content_cache.db`、`cineark_settings`、`cineark_device_identity`。
   * 升级任意数据库表结构时，必须在 `:core` 中递增版本号、编写完整 Room `Migration` 并补充升级单测，确保 TV 与手机老用户覆盖安装均无损迁移。
   * `cineark_device_identity` 严禁进入备份导出，防止跨设备恢复引发账号互踢。
5. **敏感信息与日志脱敏**：
   * 播放器诊断统一使用 `PlayerDiagnosticLogger`（只记错误码、异常类名与精简堆栈，绝不拼入异常原文、播放 URL、Token 或 Cookie）。
   * 任何公共网络请求统一复用 `AppGraph` 的受限客户端或 `MediaNetworkPolicy.restrictCleartextToLan()`，固定公网域名禁止明文 HTTP。
6. **公共改动强制双端验证**：
   * 只要修改了 `core/`、`feature/`、`testing/`、`gradle/libs.versions.toml` 或 `.github/`，提交前必须同时通过 TV 与手机两端的编译、单元测试与 Lint。

---

## 5. 双端独立开发规范

### 5.1 TV 端（`:app-tv`）独立开发规范

* **布局与形态约束**：`:app-tv` 恒为 TV 形态（`ArkFormFactor.TV`、`TvDefaultArkDimens`、960×540dp 归一化密度、顶部悬浮 Dock、设置页固定三栏）。**禁止在 `:app-tv` 中新增手机竖屏、底部导航或底部抽屉分支**。
* **遥控器焦点与按键体验**：
  * 所有新增页面、列表、弹窗与表单项必须支持 D-Pad 上/下/左/右导航及 `OK` / `Back` 按键。
  * 长按菜单统一走 `GlobalTvLongPressKeyGuard` 与 `TvInputGestures`，避免抬键误触发或弹出两次菜单。
  * 关闭弹层、抽屉或从子页返回时，必须将焦点恢复到原触发控件。
  * 文本输入优先复用 `TvDeferredTextField`（浏览态不弹输入法，按确认键进入编辑态）。
* **TV 专属设置写法**：
  * 新增 TV 专属设置时，**不要写入 `core/.../AppSettingsStore.kt`**；统一写在 `app-tv/.../feature/settings/TvSettingsStore.kt`（定义 Key、默认值、校验规则加入 `TvSettingsStore.SCHEMA`、通过 `AppSettingsStore.updateDeviceSetting(...)` 落盘并刷新 `revision`），Composable 层通过 `rememberTvSettings(store)` 响应式订阅。
* **TV 专属硬件与局域网服务**：
  * 扫码服务（`QrLoginServer`、`QrAddRouteServer`、`BackupTransferServer`）必须在页面销毁时（`DisposableEffect`）及时 `stop()`，且**严禁在日志中打印含一次性 Token 的完整局域网地址**。
  * 修改 `SpdifMuxer` 或 `native/ffmpeg-spdif` 时，必须保持 `app.cineark.tv.feature.player.audio.SpdifMuxer` 类名、JNI 签名及 `app-tv/proguard-rules.pro` 中的 `-keep` 规则不变，同步核对 `arm64-v8a` / `armeabi-v7a` / `x86_64` 产物。
  * 刷新率匹配修改需通过 `TvDisplaySync` 与 `DisplayRefreshRateController` 维护，退出播放器必须恢复原显示模式。

### 5.2 手机与平板端（`:app-mobile`）独立开发规范

* **多形态响应式约束**：`:app-mobile` 同时服务手机竖屏（`COMPACT`）、手机横屏、平板（`TABLET` / `MEDIUM`）及外接键鼠。新页面必须消费 `LocalArkUiProfile`、`LocalArkDimens`、`ArkLayoutPolicies` 并正确处理安全区（`rememberCompactTopSafePadding`、`horizontalDisplayCutoutPadding`、`navigationBarsPadding`、`imePadding`），确保旋转屏幕与展开键盘不遮挡内容、不中断输入。
* **触控与外接键盘规范**：
  * 交互以点击、长按、滑动为主，文本输入直接使用标准系统输入法联动。
  * **严禁引入 TV 专属交互**（如两段式输入框、D-Pad 长按守卫、`arkHorizontalRowBoundaryTrap` 边界焦点陷阱、遥控器键位提示文案 `↑↓`/`←→`）。外接键盘仅保留标准浏览与激活，不得切换为 TV 形态。
* **手机专属设置与备份**：
  * 若后续需要新增**手机专属设置**（如手势灵敏度、默认横屏方向等），参照 TV 模式在 `app-mobile` 中新建 `MobileSettingsStore` 与 `SCHEMA` 并通过 `app-mobile/.../InstalledClient.kt` 注册给 `ClientPlatform.deviceSettingsSchema`，不要把手机专属键塞进公共 `AppSettingsStore`。
  * 备份导入导出统一走系统 SAF（`MobileBackupFlow` / `MobileBackupFiles`），严禁引入局域网 HTTP 扫码传输服务或 `ZXing`。
* **纯净度与开源声明**：
  * 严禁在 `app-mobile/build.gradle.kts` 中引入 `zxing-core`、`libcineark_spdif.so` 或任何 TV 专属依赖。
  * 新增移动端独有第三方依赖时，同步更新 `app-mobile/src/main/assets/licenses/THIRD_PARTY_NOTICES.txt`（保持不含 `spdif` / `ZXing`，由 `ThirdPartyNoticesAssetTest` 自动守护）。

### 5.3 关于双端同名 UI 文件的维护策略

当前 `:app-tv` 与 `:app-mobile` 各自持有独立演进的 UI 文件（如两端的 `DashboardScreen.kt`、`MediaDetailsScreen.kt`、`SettingsScreenV2.kt` 等）。

* **产品设计分化时**：直接按本端最佳体验自由修改，**不必为了“代码长得像”而迁就另一端**。
* **修补双端共有的 UI 逻辑 Bug 时**：在提交前用 `batch_search` 确认另一端是否也有同源实现；若两端均受影响，在同一 PR 或紧随其后的独立提交中一并修复并各自验证。

---

## 6. 常见开发场景实战步骤

### 示例 A：单独开发一个 TV 新功能或 UI 改版（不碰手机端）

以「调整 TV 遥控快进步长与预览提示」为例：
1. 定位代码：`app-tv/.../feature/settings/TvSettingsStore.kt`（键值与校验）、`TvControls.kt`（设置页控件）、`feature/player/PlayerOverlayState.kt` & `PlayerHudPromptHost.kt`（预览计算与 HUD）。
2. 全程只在 `app-tv/` 内修改，不改动 `core/`、`feature/`、`app-mobile/`。
3. 在 `app-tv/src/test` 补单测，在 `app-tv/src/androidTest`（如 `SeekReviewTest`）补焦点/按键回归。
4. 运行 TV 最小验证集即可提交；发布时只需递增 `app-tv/build.gradle.kts` 的版本号并推送 `tv-v*` 标签。

### 示例 B：单独开发一个手机/平板新功能或 UI 改版（不碰 TV 端）

以「优化手机播放器进度条拖动与双指/滑动手势」为例：
1. 定位代码：`app-mobile/.../feature/player/PlayerTouchGestureLogic.kt`（纯手势计算）、`PlayerTouchGestureLayer.kt`（手势识别）、`MobilePlayerOsdOverlay.kt`（移动端播控栏）。
2. 全程只在 `app-mobile/` 内修改，公共播放器只接收最终确认的 `seekTo(targetMs)`，切集或取消手势时清理临时拖动状态。
3. 在 `app-mobile/src/test`（`PlayerTouchGestureLogicTest`、`MobileScrubGestureTest`）与 `app-mobile/src/androidTest`（`MobileSeekReviewTest`、`MobilePlayerInteractionTest`）补充用例。
4. 运行手机最小验证集即可提交；发布时只需递增 `app-mobile/build.gradle.kts` 的版本号并推送 `mobile-v*` 标签。

### 示例 C：升级公共播放/网络能力，让 TV 与手机共同更新

以「新增一种字幕兼容策略或优化 Emby/Jellyfin 断网重试」为例：
1. 在 `core/`（如 `PlayerController.kt`、`AssSubtitleSupport.kt`、`ServerRepository.kt`）或 `feature/`（如 `PlaybackSessionCoordinator.kt`）完成实现。
2. 在 `core/src/test` 或 `feature/src/test` 补齐单元测试（库测试通过 `testing/library-fixtures/TestClient.kt` 替身运行，无需真实应用上下文）。
3. 若不改变公开方法签名，TV 与手机端**零代码修改即可自动获得升级**；若新增了可选回调或状态字段，赋予默认值并视需要在两端 UI 展示提示。
4. 运行公共层 + 双端全量单测与 Lint，确保两端均无回归。

### 示例 D：新增一个双端共享的设置项（如「新字幕样式选项」）

1. 在 `core/.../core/settings/AppSettingsStore.kt` 中：
   * 添加字段到 `Settings` data class（带合理默认值）；
   * 添加 Key 常量并加入 `commonKeys`；
   * 在 `SettingsReader` 中读取并做严格类型校验；
   * 添加 `setXxx(...)` 写入方法。
2. 在 `core/src/test` 与 `testing/src/test/.../BackupManagerTest.kt` 补充新安装、升级兼容、备份导出/恢复与损坏值拒绝用例。
3. 分别在 `app-tv/.../feature/settings/SettingsSections.kt`（配遥控步进与右侧预览说明）和 `app-mobile/.../feature/settings/SettingsSections.kt`（配触控交互与简洁副标题）挂载入口。
4. 运行双端单测与 Lint 验证。

---

## 7. 环境配置、测试归属与验证命令

### 7.1 开发环境基线

| 项目 | 当前工程配置 | 说明 |
|---|---|---|
| JDK / Gradle | JDK 17，Gradle Wrapper `8.13` | 始终使用仓库根目录 `gradlew` / `gradlew.bat`，Android Studio Gradle JDK 选 17。 |
| Android SDK | `compileSdk / targetSdk = 36`，`buildToolsVersion = 35.0.0`，`minSdk = 24` | CI 模拟器使用 API 35 `x86_64`。 |
| 核心工具链 | AGP `8.11.1`、Kotlin `2.2.21`、KSP `2.2.21-2.0.5`、Media3 `1.9.3`、Room `2.8.5` | 统一声明在 `gradle/libs.versions.toml`，依赖升级单独评审。 |
| 可选本地配置 | `tmdb.api.key`、`dandan.app.id`、`dandan.app.secret`（`local.properties` 或同名大写环境变量） | 严禁将 `local.properties`、`keystore.properties`、私钥或真实账号日志提交到仓库。 |

### 7.2 测试目录归属规则

| 测试目录 | 放什么测试 |
|---|---|
| `core/src/test` | 播放引擎、解码/DV/ASS、弹幕、网络策略、更新清单与校验、崩溃守卫等纯公共单测。 |
| `feature/src/test` | `MainStateStore`、详情/搜索/首页/播放会话协调器等业务状态单测。 |
| `app-tv/src/test` | TV 专属单测（`TvSettingsStore`、`TvArkUiProfile`、`TvFocus`、扫码、刷新率、IEC61937/SPDIF、TV 播控按键）。 |
| `app-tv/src/androidTest` | TV 专属仪器测试（`SettingsTvFocusRegressionTest`、`ServerDrawerTvFocusRegressionTest`、`TvFormReviewTest`、`SeekReviewTest`）。 |
| `app-mobile/src/test` | 手机/平板专属单测（`ArkUiProfile`、`ArkDimens`、`ArkLayoutPolicies`、`MobileInputMode`、触屏手势、手机备份、移动播控）。 |
| `app-mobile/src/androidTest` | 手机/平板专属仪器测试（`MobileSettingsRegressionTest`、`MobileServerDrawerRegressionTest`、`TabletFormReviewTest`、`MobilePlayerInteractionTest`、`MobileSeekReviewTest`）。 |
| `testing/src/test` & `androidTest` | 两端共同执行的隔离与回归测试（`DeviceIsolationTest`、`ThirdPartyNoticesAssetTest`、`BackupManagerTest`、`RestoreTransactionTest`、`SettingsPersistenceTest`、`NetworkConfigTest` 等）。 |

### 7.3 精准验证命令速查（Windows PowerShell；Linux/macOS 将 `.\gradlew.bat` 换为 `./gradlew`）

**① 仅改动 `:app-tv`（TV 独立开发）**：

```powershell
.\gradlew.bat :app-tv:testDebugUnitTest :app-tv:lintDebug :app-tv:assembleDebug :app-tv:compileDebugAndroidTestKotlin
# 若连接了 TV 设备/模拟器：
.\gradlew.bat :app-tv:connectedDebugAndroidTest
```

**② 仅改动 `:app-mobile`（手机/平板独立开发）**：

```powershell
.\gradlew.bat :app-mobile:testDebugUnitTest :app-mobile:lintDebug :app-mobile:assembleDebug :app-mobile:compileDebugAndroidTestKotlin
# 若连接了手机/平板设备/模拟器：
.\gradlew.bat :app-mobile:connectedDebugAndroidTest
```

**③ 改动公共模块（`:core` / `:feature` / `testing` / 依赖目录）**：

```powershell
.\gradlew.bat :core:testDebugUnitTest :feature:testDebugUnitTest :core:lintDebug :feature:lintDebug
.\gradlew.bat :app-tv:testDebugUnitTest :app-tv:lintDebug :app-tv:assembleDebug :app-tv:compileDebugAndroidTestKotlin
.\gradlew.bat :app-mobile:testDebugUnitTest :app-mobile:lintDebug :app-mobile:assembleDebug :app-mobile:compileDebugAndroidTestKotlin
```

**④ 发版前 Release 分包、依赖隔离与跨端泄漏自检**：

```powershell
# 1. 验证任务图无交叉引用（输出应为空）
.\gradlew.bat :app-tv:assembleDebug --dry-run | Select-String ':app-mobile'
.\gradlew.bat :app-mobile:assembleDebug --dry-run | Select-String ':app-tv'

# 2. 发布脚本单测 + 双端 Release 分 ABI 构建 + APK/R8 隔离核验（版本号替换成目标版本）
node --test .github/scripts/release.test.mjs
.\gradlew.bat :app-tv:assembleRelease :app-mobile:assembleRelease -PsplitAbi=true
node .github/scripts/release.mjs tv tv-v0.1.11 --check
node .github/scripts/release.mjs mobile mobile-v0.1.11 --check
```

Debug 安装包输出目录：`app-tv/build/outputs/apk/debug/`（`app.cineark.tv.debug`）与 `app-mobile/build/outputs/apk/debug/`（`app.cineark.app.debug`），两款 Debug 包可同机并存。

---

## 8. 独立版本管理、提交规范与发版节奏

### 8.1 双端独立发布对照

| 项目 | Android TV | 手机和平板 |
|---|---|---|
| 应用 ID | `app.cineark.tv` | `app.cineark.app` |
| 版本配置文件 | `app-tv/build.gradle.kts` | `app-mobile/build.gradle.kts` |
| 触发工作流 | `.github/workflows/release-tv.yml` | `.github/workflows/release-mobile.yml` |
| 发布标签格式 | `tv-vX.Y.Z`（预发布 `tv-vX.Y.Z-beta.1`） | `mobile-vX.Y.Z`（预发布 `mobile-vX.Y.Z-beta.1`） |
| 稳定更新分支 | `updates-tv`（`updates/tv.json`、`downloads/tv.md`） | `updates-mobile`（`updates/mobile.json`、`downloads/mobile.md`） |

* **发版互不干扰**：TV 发布 `tv-v0.1.12` 时，完全不影响手机端的 `versionCode`、下载页和 `updates-mobile` 清单，反之亦然。
* **公共模块更新如何随端发布**：公共 `:core` / `:feature` 合并到 `main` 后，两端代码即时共享最新逻辑。你可以先只给其中一端递增 `versionCode`/`versionName` 打标签发版；另一端无需陪跑，等它下次发版时会自动包含该公共更新。
* 完整发版校验、签名指纹配置、故障演练与回退操作详见 [测试、升级与独立发布](testing-and-release.md)。

### 8.2 提交与 PR 规范

推荐使用带作用域的 Conventional Commits，一眼区分改动范围：

* TV 专属：`feat(tv): ...`、`fix(tv): ...`、`refactor(tv): ...`、`test(tv): ...`
* 手机/平板专属：`feat(mobile): ...`、`fix(mobile): ...`、`refactor(mobile): ...`、`test(mobile): ...`
* 公共底层：`feat(core): ...`、`fix(player): ...`、`feat(feature): ...`、`test(shared): ...`
* 构建/文档/发布：`build(gradle): ...`、`ci(release): ...`、`docs: ...`

**PR 评审自检清单**：
- [ ] **归属正确**：TV 代码只在 `app-tv`，手机代码只在 `app-mobile`，公共代码不含 UI 与端侧分支。
- [ ] **无反向泄漏**：`DeviceIsolationTest`、`ThirdPartyNoticesAssetTest` 与双端编译通过；未向手机端引入 TV 依赖/文案，未向 TV 端引入手机布局死分支。
- [ ] **兼容与迁移**：新增公共接口带兼容默认值；数据库/设置/备份变更已验证升级与跨端过滤。
- [ ] **验证完整**：已按第 7.3 节执行对应范围的单测、Lint、构建（公共改动须双端全测）。
- [ ] **文档同步**：改动对外行为或版本变更同步更新 `CHANGELOG.md`；改动构建/发布/原生库同步更新对应文档。

---

## 9. 常见排错速查

| 症状 | 优先检查 |
|---|---|
| 改了 `:core` / `:feature` 后只测了一端，CI 另一端编译失败 | 是否修改了公共方法签名、构造参数或移除了字段而未同步适配另一端；公共改动务必跑双端编译与单测。 |
| `ServiceLoader` 找不到 `ClientPlatform` 或单测报错 | 检查目标模块的 `META-INF/services/app.cineark.tv.core.ClientPlatform`、`InstalledClient` 及 Release 的 R8 `-keep` 规则；库单测依赖 `testing/library-fixtures/TestClient.kt`。 |
| 改了 TV 专属设置后界面/播放器没有立即生效 | 确认写入走 `AppSettingsStore.updateDeviceSetting(...)`（触发 `revision` 递增），读取走 `rememberTvSettings(store)` 或 `TvSettingsStore.read(store)`。 |
| Debug 播放正常，TV 正式版直通音频失败 | 检查 `app-tv/src/main/jniLibs/<abi>/libcineark_spdif.so`、`SpdifMuxer` 类名及 `app-tv/proguard-rules.pro` 的 `-keep` 规则，再用 `release.mjs tv <tag> --check` 核验。 |
| Release 流水线第 10 步证书校验失败 | 核对 GitHub Secret `RELEASE_CERT_SHA256` 与 `RELEASE_KEYSTORE_BASE64` 实际签出证书的 SHA-256 指纹是否一致（且非 `CN=Android Debug`）。 |
| 应用内更新提示失败或检测不到新版 | 核对目标端 `updates-<channel>` 分支是否已成功推送最新 `updates/<channel>.json`、`versionCode` 是否严格高于已安装版本，以及本地网络能否访问 `raw.githubusercontent.com` / `api.github.com`。 |
