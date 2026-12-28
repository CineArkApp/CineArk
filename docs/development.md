# CineArk Android 开发手册

TV 和手机是两个 Android 应用，分别位于 `app-tv` 与 `app-mobile`。平板使用手机版。共用代码沿 `应用 → feature → core` 调用，两个应用也直接依赖 `core`。要改设置或播放器，先看下方的职责分配，再按示例选测试。另见[拆分记录](device-migration.md)和[测试与发布](testing-and-release.md)。

## 1　准备开发环境

| 项目 | 当前工程使用的配置 | 注意事项 |
|---|---|---|
| JDK 和 Gradle | JDK 17，仓库 Wrapper 8.13 | 在项目根目录使用 Wrapper，IDE 的 Gradle JDK 也选 17。 |
| Android SDK | Platform 36，Build Tools 35.0.0，最低 API 24 | API 35 是 CI 模拟器版本。 |
| 编译工具链 | AGP 8.11.1，Kotlin 2.2.21，KSP 2.2.21-2.0.5 | 以 `gradle/libs.versions.toml` 为准。迁移期间避免顺带升级工具链。 |
| 播放和数据 | Media3 1.9.3，Room 2.8.5 | 解码库、原生库或数据结构升级分别评审，保留可对照的旧构建。 |

在本机配置 Android SDK 路径。需要第三方能力时，按项目现有读取顺序使用 Gradle 属性、根目录 `local.properties` 或环境变量。可选项为 `TMDB_API_KEY`、`DANDAN_APP_ID`、`DANDAN_APP_SECRET`，本地属性分别为 `tmdb.api.key`、`dandan.app.id`、`dandan.app.secret`。缺少配置时先验证不依赖该服务的路径。

调试使用 Debug 包。正式签名只在受控环境注入。不要把 `local.properties`、`keystore.properties`、证书私钥、账号备份、播放器原始地址或凭据放进提交、日志和截图。

### 首次运行

在 PowerShell 中从仓库根目录执行以下命令。安装前用 `adb devices` 确认测试设备。在 Android Studio 中选择 `app-tv` 或 `app-mobile` 运行配置，构建类型选 `debug`。

```powershell
java -version
.\gradlew.bat --version
.\gradlew.bat projects
.\gradlew.bat :app-tv:assembleDebug
.\gradlew.bat :app-mobile:assembleDebug
```

当前输出目录是 `app-tv/build/outputs/apk/debug/` 与 `app-mobile/build/outputs/apk/debug/`。Debug 包名为 `app.cineark.tv.debug` 和 `app.cineark.app.debug`。若找不到 APK，先读该目录的 `output-metadata.json`。正式升级验证需要同端正式签名包。

## 2　从需求找到代码

当前 Kotlin 文件从 `<模块>/src/main/java/app/cineark/tv/` 开始查找。历史包路径中出现 `tv` 并不能证明该文件只在 TV 运行。先核对源集、引用方和依赖图。

| 我要修改 | 现有入口 | 归属模块 | 建议一起检查 |
|---|---|---|---|
| TV 首页导航 | `feature/home/TvNavigation.kt`、`TvDashboardTopBar.kt` | `app-tv` | 遥控方向、顶部返回和焦点恢复。 |
| 手机首页导航 | `feature/home/MobileNavigation.kt`、`DashboardMobileChrome.kt` | `app-mobile` | 手机横竖屏、平板、手势导航安全区。 |
| 账号和线路 | `feature/account/AccountServerRouteOverlay.kt` 与两端 `AccountAddRouteOverlay.kt` | 业务在 `feature`，界面归各端 | 切换服务器时清除旧结果，编辑菜单只打开一次。 |
| TV 专属设置 | `feature/settings/TvControls.kt`、`TvSettingsLayout.kt`、`TvSettingsStore.kt` | `app-tv` | 设置默认值、预览、按键、持久化、备份。 |
| 手机备份 | `feature/settings/DocumentBackup.kt`、`core/data/backup/MobileBackupFiles.kt` | `app-mobile` | 取消、无权限、异常文件、跨端恢复。 |
| 搜索、详情数据 | `CrossServerAndSearchCoordinator`、`DetailsNavigationCoordinator` | `feature` | 服务器切换、请求取消和过期响应。 |
| 触屏手势 | `feature/player/PlayerTouchGestureLayer.kt`、`PlayerTouchGestureLogic.kt` | `app-mobile` | 锁屏、旋转、取消拖动、结束边界。 |
| TV 音频直通 | `feature/player/TvAudioSink.kt`、`audio/SpdifMuxer.kt` | `app-tv` | JNI 绑定、R8、真机音频输出。 |
| 播放兼容 | `feature/player/PlayerController.kt`、`PlayerRendererFactory.kt` | 引擎归 `core`，会话归 `feature` | 两端播放、切轨、异常恢复和字幕同步。 |
| 应用更新 | `AppMaintenanceCoordinator`、`GithubReleaseUpdater`、`UpdateCoordinator` | 客户端提供通道，公共层解析校验 | 自动与手动检查一致，校验不通过不得交给安装器。 |

例如 `TvControls.kt` 位于 `app-tv/src/main/java/app/cineark/tv/feature/settings/`。两个应用允许有同名文件。先定位目标模块，跨端改动分别核对两份入口。

## 3　写代码前先确定职责

每个应用有自己的 Manifest、资源、版本、`MainActivity` 和 `InstalledClient`。`core` 通过 `ServiceLoader` 读取 `ClientPlatform`，每个应用必须且只能在 `src/main/resources/META-INF/services/app.cineark.tv.core.ClientPlatform` 注册一个实现。它提供版本、设备身份、端专属设置契约（`DeviceSettingsSchema`）、服务配置和音频工厂。修改实现时检查 R8 保留规则与 `DeviceIsolationTest`。`MainViewModel.factory` 由各端 `MainActivity` 显式注入 `AppGraph` 与端侧播放回调。

`app-tv` 与 `app-mobile` 各自负责界面和 Android 系统交互。`feature` 提供可观察的业务状态，接受用户意图。`core` 实现存储、网络、媒体处理和数据校验。两端共享静态颜色和排版时，保留原有无设备行为的设计定义。TV 焦点和手机手势分别留在应用内。

| 信息或操作 | 所有者 | 生命周期与交接方式 |
|---|---|---|
| 当前账号、服务连接、缓存 | 应用装配服务，业务层调度 | 切换账号时以账号或服务器标识区分结果，旧请求不得写入新账号界面。 |
| 首页内容、搜索结果、影片详情 | `feature` | 暴露只读状态，用户操作交给业务方法。页面仅消费当前会话结果。 |
| 当前路由、焦点、滚动、弹层、键盘 | 各端应用 | 按页面和条目标识恢复。UI 离开时取消定时器、焦点请求和界面监听。 |
| 播放位置、时长、错误与音轨 | 公共引擎和业务会话 | 会话持有播放器，页面只发送操作并观察结果。旋转不重复创建播放会话。 |
| 音频输出、刷新率、方向和系统栏 | 各端应用 | 页面或播放会话结束时释放监听并还原原状态。 |
| 设置和备份 | 公共校验加端侧允许项 | 设置写入、运行时读取、导入和导出遵守同一归属。设备 ID 只在本机使用。 |

**现有入口。** 从 `MainActivity` 进入 `CineArkAppHost`，再按 `NavState` 进入主路由或次级路由。业务侧通过 `MainViewModel` 进入各协调器。排错时先确认页面读取的是哪份状态，再检查生产这份状态的服务。不要从某个页面直接重复建立数据库或播放会话。

## 4　三种常见改动怎么做

### 示例 A　调整 TV 遥控快进

当前 `TvControls.kt` 写入步长和确认延迟，`PlayerOverlayState.kt` 计算预览位置，`PlayerScreenEffects.kt` 处理自动确认，`PlayerHudPromptHost.kt` 显示提示。七个 TV 专属键的定义、状态流、类型校验和写入函数全部集中在同模块的 `TvSettingsStore.kt`，并通过 `InstalledClient.deviceSettingsSchema` 注册给公共 `BackupManager`；公共 `AppSettingsStore` 不再保存任何 TV 专属键。

1. TV 设置层读取 `seek_step_ms` 和 `seek_delay_sec`，保留原有类型、单位、有效范围和默认值。遥控器连按、确定、返回及超时统一由 TV 控制层决策。
2. 预览位置始终限制在媒体有效范围内。确认后只向公共播放器提交一次目标时间。用户取消、切集或会话结束时清理待提交任务。
3. 覆盖单按、连续按、同帧方向键与确定、延迟为零、返回取消、临界位置、切集后旧计时器失效。参考 `SeekReviewTest`，同时复验手机滑动进度。用 `MobileSeekReviewTest` 验证旧遥控偏好对手机无效。

### 示例 B　调整手机进度条拖动

从 `PlayerTouchGestureLayer.kt` 查手势事件，从 `PlayerTouchGestureLogic.kt` 查 `computeTouchSeekTargetMs` 和 `resolveTouchScrubTargetMs`。拖动识别、轨道宽度、预览提示和取消交给移动控制层。公共播放器只处理已确认的目标时间。

同一段视频从第 120 秒拖到第 150 秒。松手后公共引擎收到一次 150 秒的跳转。取消手势时不跳转。切换新剧集后旧手势不得改变新进度。用 `PlayerTouchGestureLogicTest`、`MobileScrubGestureTest`、`MobileSeekReviewTest` 分别覆盖纯计算、拖动状态和真实控件。

### 示例 C　修改两端共享的播放或字幕设置

在设置定义中明确键、类型、默认值、取值范围和旧值兼容策略。在公共层统一校验，TV 与手机分别实现交互和文案。对会触发重建播放器的设置，定义是立即生效还是下一次播放生效，先记录现有行为再迁移。

同时测试新安装、从旧值升级、备份导出后恢复、损坏值回退和正在播放时切换。跨端导入时保留兼容字段。若同名键只支持部分值，如 `audio_output_mode`，按目标端能力过滤值。

## 5　测试选择和排错

| 变化 | 最小验证集 | 加测条件 |
|---|---|---|
| 单端排版与资源 | 本端单测、Lint、Debug 和受影响页面设备测试 | 涉及公共主题、资源或布局策略时两端都跑。 |
| 公共状态、网络、播放或设置 | 公共单测、双端构建及对应设备路径 | 账号变更需测切换和旧请求，数据变更需测升级及失败回退。 |
| 原生库、R8、依赖和 Manifest | 双端混淆包检查及对应 ABI 实机测试 | 修改 JNI 类名时核对原生绑定和保留规则。 |
| 更新与发布 | `DeviceUpdateFeedTest`、`GithubReleaseUpdaterTest`、错误资产用例、目标端签名和单端演练 | 协议变更时双端执行完整更新矩阵。 |

| 症状 | 优先检查 |
|---|---|
| 开发机能编译，干净检出失败 | 未跟踪的端侧源码、资源、JNI 库及 Gradle 仍指向的旧路径。 |
| 出现同名函数冲突或找不到函数 | 两个端侧源集是否同时进入同一构建，或公共库仍直接调用变体实现。 |
| 迁移后出现不可访问的 `internal` | 调用者和白盒测试是否随实现迁走。跨模块只开放调用者确实需要的接口。 |
| Debug 能播放，正式版直通失败 | APK 中的 ABI、`SpdifMuxer` 类名、JNI 绑定、R8 映射，再检查真实输出设备能力。 |
| 覆盖安装后像全新应用 | 当前是 Debug 还是正式包、应用 ID、签名、存储文件名和原账号选择。保留现场，避免清数据。 |
| 更新检查找不到包 | 端标识、稳定标签、版本编号、ABI 与别名、清单状态和备用通道错误。不要把网络失败归为没有更新。 |

## 6　提交和交接

推荐按完整功能路径提交。文件搬迁与行为修改分开评审，但改动接口时应把提供者、调用者和测试一并合入。示例提交名为 `refactor(tv): isolate remote seek handling` 或 `test(mobile): cover scrub cancellation`。

**评审说明模板**

- 改动端别和用户路径：说明从哪个入口进入、操作后观察到什么。
- 代码归属：列出迁移前后模块、保留的公共接口和已移除的端侧依赖。
- 兼容影响：记录包名、数据库、设置键、备份格式和升级方式是否变化。
- 验证结果：列出实际执行的任务、设备、构建类型、报告位置和未验证项。
- 回退方案：标注能恢复上一版行为的提交、配置或发布入口。

构建入口或环境变更时同步 [README](../README.md) 与 [贡献指南](../CONTRIBUTING.md)。原生库路径变更同步 [SPDIF 说明](../native/ffmpeg-spdif/README.md)。端别、升级或备份规则变化同步[测试与发布手册](testing-and-release.md)。
