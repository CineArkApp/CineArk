# TV 与手机拆分记录

面向维护者。实际入口以 [settings.gradle.kts](../settings.gradle.kts) 为准。旧 `:app` 及其 product flavors 已退出构建。两端可分别变更版本和构建。没有公共过渡发布。

## 1　迁移基线

v0.1.10 仅作为代码对照。首个正式发布版本建立各端的升级基线。开发工作区已有按源集划分的代码、播放及服务器改动，迁移以工作区实际文件为准。两份代码不能按同一版本覆盖。测试基线原来 TV 766、手机 690 次执行，含重复公共测试。原有 TMDB 请求取消用例存在完成回调到达前就断言的竞态，现等待回调。播放日志及扫码服务不记录完整会话地址。

## 2　构建和代码归属

| 原位置 | 现位置 | 约定 |
|---|---|---|
| 主源集数据、网络、存储、播放、更新 | `core/src/main` | 可独立编译，不依赖 `compose-ui`、不导入应用的 `BuildConfig` 或页面；承载公共 `CrashHandler`/`StartupGuard`、`DeviceSettingsSchema` 与共用 `libdovi`。 |
| MainViewModel、会话与业务协调器 | `feature/src/main` | 依赖 `core`，不依赖 `compose-ui` 与平台分支；`MainViewModel.factory` 由应用层显式注入 `AppGraph` 与端侧回调（已移除 `AppGraphOwner` 强转）。 |
| TV 入口、页面、设置、扫码和直通 | `app-tv/src/main` | 仅此模块带 ZXing 与 SPDIF。TV 具备 Leanback 和普通桌面入口。 |
| 手机、平板、文档选择及手势 | `app-mobile/src/main` | 触屏必需，独立桌面入口。 |
| 原共用 Compose 界面、主题及资源 | 两个应用各自的 `src/main` | 各自演进，同名页面只编入所在应用。共同行为修复需分别验证。 |
| 测试 | 各模块 `src/test`、应用 `src/androidTest` 及 `testing` | 跨端用例复用测试源码，库测试用替身。仅测试编译配置 Kotlin friend paths。 |

`InstalledClient` 通过 `ClientPlatform` 提供构建信息、设备标识、端专属设置契约（`DeviceSettingsSchema`）、第三方配置与音频输出工厂；已彻底移除旧的 `BuildConfig.IS_TV_FLAVOR` / `FLAVOR_TAG` 常量。保持原 Kotlin 包路径，以兼容 JNI 和现有组件。应用身份看 `applicationId`。按端运行 `:app-tv:assembleDebug --dry-run` 或 `:app-mobile:assembleDebug --dry-run` 核对依赖方向。

## 3　设置、输入与备份

| 设置或数据 | 归属 | 处理规则 |
|---|---|---|
| 字幕、弹幕、语言、片头片尾、推荐过滤、自动更新 | 公共 | 在两个应用各自的沙箱读写，复用定义和校验。 |
| `seek_step_ms`、`seek_delay_sec` | TV | 手机不读取遥控器步长，双击和拖动保持原触屏行为。 |
| `card_glow_enabled`、`card_border_breathing`、`exp_unpin_focus` | TV | 手机端不显示、不应用、不导出。 |
| `auto_match_frame_rate`、`refresh_rate_switch_delay_ms` | TV | 手机播放器不得启动刷新率控制器。 |
| `tv_auto_play_hero_trailer`、`tv_server_library_layouts` | TV | 收口于 `app-tv` 的 `TvSettingsStore`，手机端不显示、不应用、导入备份时自动过滤。 |
| `audio_output_mode` | 公共键，按端限定可选值 | 手机过滤 IEC61937，使用原移动端支持的默认值。不得丢弃其他兼容设置。 |
| `mobile_auto_enter_pip`、`mobile_server_library_layouts`、触屏手势与本地文件入口 | 手机 | 收口于 `app-mobile` 的 `MobileSettingsStore`，TV 端不显示、不应用、导入备份时自动过滤。 |

两个包沿用各自的 `cineark_settings`。公共 `AppSettingsStore` 仅保留公共设置键与状态流，九个 TV 专属键收口在 `app-tv` 的 `feature/settings/TvSettingsStore.kt`，两个移动端专属键（`mobile_auto_enter_pip`、`mobile_server_library_layouts`）收口在 `app-mobile` 的 `feature/settings/MobileSettingsStore.kt`，各自通过 `ClientPlatform.deviceSettingsSchema` 注入公共 `BackupManager`。各端导出时仅输出公共键与本端支持值；恢复 v1 备份时先按本端 schema 排除对端专属键并过滤不支持的 `audio_output_mode`，再严格校验本端类型。公共项损坏时拒绝恢复。写入失败沿用数据库事务及偏好补偿。备份不迁移本机 `cineark_device_identity`。

保留现有数据库平滑升级基线（`auth.db` 版本 6、`playback_state.db` 版本 5）与完整 Room 迁移路径。TV 账号线路用遥控短按、长按和菜单，退出页面释放扫码服务。手机使用点击、长按和普通文本框，外接键盘不改变应用形态。

## 4　页面与链接

两个应用都从自己的 `MainActivity`、`CineArkAppHost`、主次路由进入页面。检查登录、选服、首页、搜索、详情、播放、返回和设置整条路径。TV 侧检查焦点和遥控返回。手机侧检查旋转、键盘、安全区，以及宽屏平板布局。

新入口分别使用 `cineark-tv://open?itemId=…` 和 `cineark-mobile://open?itemId=…`。两端仍识别旧 `cineark://open`，并存时系统可能询问打开方式。需要定向唤起时使用专属 scheme 或指定应用包名。

## 5　播放和原生能力

公共引擎在 core，播放会话在 feature。TV 自行处理遥控预览、延迟提交、OSD、刷新率与音频直通。手机自行处理触摸预览、滑动、旋转和移动面板。手机不加载 `SpdifMuxer`。共用 FFmpeg 解码器、ASS 和 libdovi。更新 [SPDIF](../native/ffmpeg-spdif/README.md) 时保持 JNI 类名及 R8 规则，核对两种 ARM 架构。真实 HDMI 输出和屏幕切换需要支持对应能力的电视。

## 6　验证与切换

详见[测试及独立发布手册](testing-and-release.md)。首版使用全新安装，后续按端独立升级。首个候选构建暂用 0.1.11（12）。更新入口和备用 API 指向同一份已验证的稳定清单，回退时保留历史最高编号和证书指纹。

### 本次修复后的复核（基于 `679abe5` 的工作区）

| 检查项 | 本次结果 |
|---|---|
| 四模块单测 | core 335、feature 84、TV 356、手机 263，共 1,038 项，失败和跳过均为 0。公共模块按实际任务计一次。手机外接键盘及平板布局由单测覆盖。 |
| API 36 模拟器 | 手机 76 项、TV 83 项，两轮均通过。包含损坏备份恢复、触屏、遥控焦点、返回落焦、播放和设置。 |
| 后续覆盖升级 | 两个临时模拟器均从 Debug 0.1.11（12）跳至同签名 0.1.13（14）。每端 7 个文件的摘要在覆盖安装前后相同，包括账号和播放数据库及 WAL、当前账号偏好、设备标识和设置。启动成功且设备标识未变。降级回 12 被系统拒绝。编号 14 只用于隔离副本。 |
| 构建与检查 | 双端 Debug 和测试包构建成功。四模块 Debug Lint 零错误，14 条依赖版本提示、2 条网络配置提示、1 条触屏声明提示。两端 Release 构建和 lintVitalRelease 通过。 |
| 分发与回退 | 使用一次性测试证书核验两端共 4 个 ARM 包及模拟上传结果。11 项发布脚本测试通过，包括签名变化、同大小错摘要、漏包、发布冲突和回退后复用旧编号。 |
| 更新源 | 主地址不可用时只读取对应更新分支的同一份清单。损坏、暂停或跨端清单均不触发更新。已上传但未切换的版本不会通过 Release 列表被发现。 |

此次只验证本地构建、模拟器和模拟发布数据。覆盖安装使用相同数据库结构，未验证未来新增的数据库迁移。未使用正式证书、推送标签、写远端更新分支或创建 Release。真机直通、刷新率切换、最低 API 及正式签名升级仍需单独实测。

## 7　首次拆分时的历史核验记录（基线 `cde90f2`）

### 构建与隔离核验

- 依赖隔离：`:app-tv:assembleDebug --dry-run` 不含任何 `:app-mobile:` 任务；`:app-mobile:assembleDebug --dry-run` 不含任何 `:app-tv:` 任务；旧 `:app` 模块及构建目录已移除。
- Release 分 ABI 产物与内容检查（`node .github/scripts/release.mjs tv tv-v0.1.11 --check`、`node .github/scripts/release.mjs mobile mobile-v0.1.11 --check`）及 `apkanalyzer dex packages --defined-only` 反向隔离审计：
  - TV（`app.cineark.tv`，`versionCode=12`）：具备普通桌面 + Leanback 双入口与 `banner`、触屏非必需、深链接 `cineark-tv://` 与 `cineark://`、单次注册 `ServerDiscoveryInitializer`、含对应 ABI 的 `libcineark_spdif.so` 及公共 `.so`、R8 保留 `SpdifMuxer` 与 `InstalledClient`、无手机专属类（含 `ArkSurfaceTokensKt` / `ArkMobileControlsKt` / `ArkCardDecorationsKt` 等，`TV_DEX_LEAKS=0`）。
  - 手机和平板（`app.cineark.app`，`versionCode=12`）：仅普通桌面入口、无 Leanback 与 `banner`、触屏必需、深链接 `cineark-mobile://` 与 `cineark://`、单次注册 `ServerDiscoveryInitializer`、无 `libcineark_spdif.so`、含公共 `.so`、R8 保留 `InstalledClient`、无 TV/ZXing/SPDIF/刷新率专属类（含 `TvFocusKt` / `TvButtonsAndCardsKt` / `TvScrollAndBadgesKt` / `TvSettingsStore` 等，`MOBILE_DEX_LEAKS=0`）。
- 发布脚本单测：`node --test .github/scripts/release.test.mjs` **8 / 8 通过**（含错误包名/标签/ABI/降级版本、`previous.json` 跨端拒绝，以及 `--verify-release` 稳定版与预发布附件完整性校验）。

### 测试迁移对应表（全量 0 失败、0 跳过）

| 维度 | 拆分前基线 | 拆分后结果 | 说明 |
|---|---|---|---|
| 公共单测（`:core` + `:feature`） | 并入两端重复执行 | `core` 32 类 329 项 + `feature` 12 类 83 项 = **412 项** | `StartupGuardTest` 随公共启动保护迁入 `:core`；移除已废弃的 `GithubReleaseUpdater` 网页 `releases/latest` 重定向解析用例 4 项；保留 `DeviceUpdateFeedTest`（8 项，含分页耗尽、他端发布隔离与 `UpdateCoordinator` 截断/超长/错摘要校验）。 |
| TV 单测（合计） | 766 项 | 公共 412 + `app-tv` 45 类 361 项 = **773 项（+7）** | 新增 `TvSettingsStoreTest`、`TvFocusPaletteAliasesTest`，`TvViewportScaleTest` 归位至 `app-tv`，共享卡片图片 URL 用例拆分为 `CardImageUrlTest`；涵盖 `DeviceIsolationTest`、`TvPlayerKeyHandlingTest` 及全部 TV 专属遥控/扫码/刷新率/IEC61937 单测。 |
| 手机单测（合计） | 690 项 | 公共 412 + `app-mobile` 34 类 263 项 = **675 项（-15）** | 彻底剥离原单 `:app` 阶段混跑的 TV 专属单测（`TvFocusTest`、`TvViewportScaleTest`、TV 焦点色板别名、扫码、刷新率、Bento OSD、IEC61937 等），新增 `DeviceIsolationTest`、`MobilePlayerKeyHandlingTest`、`MobilePlayerSeekOverlayTest` 与跨端备份过滤测试；基线文件零遗漏。 |
| TV 设备回归（`flow_tv_1080p`，API 36 x86_64，1920×1080，240 dpi） | 原 14 项设备测试类 | 14 类 **72 / 72 通过** | `SettingsTvFocusRegressionTest` 与 `ServerDrawerTvFocusRegressionTest` 已归位至 `app-tv/src/androidTest`；报告：`app-tv/build/reports/androidTests/connected/debug/index.html`。 |
| 手机设备回归（`cineark_phone_api36`，API 36 x86_64，1080×2400，420 dpi） | 原 14 项设备测试类 | 15 类 **70 / 70 通过** | 原共享 TV 焦点测试中手机端跳过的 1 条 TV 专属焦点用例已隔离至 `app-tv`，由 `MobileSettingsRegressionTest`、`MobileServerDrawerRegressionTest`、`TabletFormReviewTest`、`MobilePlayerInteractionTest`、`MobileSeekReviewTest` 完整覆盖；报告：`app-mobile/build/reports/androidTests/connected/debug/index.html`。 |
| 双端共存与深链接（T01 / T10，API 36 模拟器） | — | **通过** | `app.cineark.tv.debug` 与 `app.cineark.app.debug` 同机安装无冲突；`cineark-tv://` 仅解析 TV、`cineark-mobile://` 仅解析手机（冷/热启动均 `Status: ok` 且 `FATAL_COUNT=0`）、旧 `cineark://` 匹配两端。 |
| Lint（四模块 `lintDebug` + 双端 `lintVitalRelease`） | — | **0 错误** | `:feature` 0 告警；`:app-tv` 1 条预期 `InsecureBaseConfiguration`；`:app-mobile` 2 条预期告警（`InsecureBaseConfiguration`、`touchscreen required=true`）；深链接 `IntentFilterUniqueDataAttributes` 已清零。 |

### 明确标注：尚未验证项（需外部硬件 / 正式证书 / 发布授权）

- **正式签名验收**　从首次正式发布开始记录，后续同端版本检查签名、版本递增和数据保留。
- **T09 TV 真机 HDMI/eARC 音频直通与帧率切换**：`x86_64` 模拟器不能代替 `arm64-v8a` / `armeabi-v7a` 真机与功放输出实测。
- **API 24 最低版本设备与实体平板真机**：本次模拟器回归基于 API 36 `x86_64`（CI 覆盖 API 35 `x86_64`），实体平板及 API 24 需另行复验。
- **远端 GitHub 标签推送与线上发布演练（`release-tv.yml` / `release-mobile.yml`）**：实际推送标签与写入 `updates-tv` / `updates-mobile` 远端分支需另行授权。
