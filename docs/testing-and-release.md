# 测试、升级与独立发布

本文区分本地验证和线上操作。构建、单测、设备回归和 `--check` 都不会发布。只有推送匹配的标签才会触发目标端发布工作流。当前拆分没有推送版本或创建线上更新分支。

## 1　从干净检出复验

准备环境见[开发手册](development.md)。Windows 在仓库根目录执行，Linux 把 `.\gradlew.bat` 换成 `./gradlew`。

```powershell
.\gradlew.bat projects
.\gradlew.bat :core:testDebugUnitTest :feature:testDebugUnitTest :core:lintDebug :feature:lintDebug
.\gradlew.bat :app-tv:testDebugUnitTest :app-tv:lintDebug :app-tv:assembleDebug :app-tv:assembleDebugAndroidTest
.\gradlew.bat :app-mobile:testDebugUnitTest :app-mobile:lintDebug :app-mobile:assembleDebug :app-mobile:assembleDebugAndroidTest
adb devices
# 每次只连接目标测试设备
.\gradlew.bat :app-tv:connectedDebugAndroidTest
.\gradlew.bat :app-mobile:connectedDebugAndroidTest
```

单测结果看各模块 `build/test-results/testDebugUnitTest`，Lint 看 `build/reports/lint-results-debug.html`，设备报告看应用的 `build/reports/androidTests`。共享测试用例在 `testing/src`，两端分别编译运行。纯公共库单测按模块只计一次。查看 `--dry-run` 输出确认独立构建任务中没有另一应用的编译任务。

### 拆分后的 17 条 Lint 提示复核

下表按初始报告分组。建议版本取自该次 Lint 输出，实际构建版本由 [版本目录](../gradle/libs.versions.toml) 指定。

| 原条数 | 涉及项 | 原版本 → Lint 提示 | 处理 |
|---:|---|---|---|
| 1 | core-ktx | 1.15.0 → 1.18.0 | 更新 |
| 3 | lifecycle-runtime-compose、lifecycle-runtime-ktx、lifecycle-viewmodel-ktx | 2.8.7 → 2.10.0 | 暂留 2.8.7，随 Compose 一起评估 |
| 1 | activity-compose | 1.9.3 → 1.13.1 | 暂留 1.9.3，随 Compose 一起评估 |
| 1 | kotlinx-coroutines-android | 1.9.0 → 1.11.0 | 更新，复测会话、请求取消和播放 |
| 2 | okhttp、mockwebserver | 4.12.0 → 5.5.1 | 同步更新到 4.12.1。5.5.1 的 Android AAR 标注 minCompileSdk 37，当前为 36 |
| 3 | Kotlin Android、Compose、Serialization 编译插件 | 2.2.21 → 2.5.0 | 保留当前配套的 Kotlin、KSP 及构建插件，另行验证工具链升级 |
| 1 | kotlinx-serialization-json | 1.7.3 → 1.13.0 | 随 Kotlin 工具链评估，并复测备份、服务端 JSON 和更新清单 |
| 2 | coil-compose、coil-network-okhttp | 3.0.4 → 3.7.0 | 3.7.0 的依赖声明引入 Kotlin 标准库 2.5.0，随工具链评估 |
| 2 | InsecureBaseConfiguration | 双端默认允许 HTTP | 保留动态局域网地址所需的系统配置。固定更新及常用元数据域名由 Android 禁用 HTTP，应用网络层进一步限制直连目标 |
| 1 | UnnecessaryRequiredFeature | 手机端声明 touchscreen 必需 | 保留。触摸手势用于手机和平板，无触屏设备使用 TV 包。发布脚本核对两端差异 |

同时试升 Activity 和 Lifecycle 使实际解析的 Compose UI 从 1.7.5 变为 1.9.2，增加 81 条界面提示，包括窗口尺寸 40 条、Modifier 参数 40 条和资源读取 1 条。已撤回这两组试升。后续整体升级 Compose 时，需复验平板分栏、窗口尺寸变化、遥控焦点和硬件返回。

`MediaNetworkPolicy` 在写出 HTTP 请求与每次重定向前逐跳核对目标主机与标签授权：固定更新、元数据及弹幕域名（`github.com`、`githubusercontent.com`、`themoviedb.org`、`tmdb.org`、`douban.com`、`doubanio.com`、`imdb.com`、`dandanplay.net`）在 Android `network_security_config.xml` 与拦截器层双重强制 HTTPS；未标记请求仅允许直连回环、链路本地、IPv4 私网、CGNAT（`100.64.0.0/10`）与 IPv6 ULA 地址；无协议公网域名登录探测仅尝试 `https://`，绝不静默降级为 HTTP。用户显式填写的 `http://` 服务器地址仅通过 `AllowServerCleartextTag` 授权其原始 Origin（禁止控制面从 HTTPS 重定向降级至 HTTP）；流媒体播放（`AllowStreamingCleartextTag`）与外部图床 302 跳转在跨源时自动剥离全部认证头与同值服务器令牌。

复测时运行 `MediaNetworkPolicyTest`、`ServerAuthHardeningTest`、`DeviceUpdateFeedTest`、两端的 `NetworkConfigTest` 以及 `HttpSecurityEmulatorEndToEndTest`。新建网络入口应复用 AppGraph 的受限客户端，或显式应用 `restrictCleartextToLan()`。系统默认配置仍允许未列出的 HTTP 域名，绕开应用网络层会丢失逐跳检查与跨源凭据剥离保护。

## 2　回归用例和设备矩阵

| 编号 | 前置与操作 | 预期结果及证据 |
|---|---|---|
| T01 | 分别安装两端 Debug，冷启动、切后台、恢复。 | 入口、名称、主题正确，无 Provider 冲突。录下包名和首屏。 |
| T02 | TV 扫码登录，退出后重新进入。手机触摸输入密码并切换线路。 | TV 旧会话失效，新会话正常。手机不启动扫码服务。日志中没有完整会话地址。 |
| T03 | TV 长按确认键后松开。手机长按线路，再连接键盘按 Enter、Tab。 | 菜单只触发一次。手机不启动 TV 焦点模式或电视两段式编辑。 |
| T04 | 改字幕、弹幕及端专属设置，重启两次。 | 本端值持久化，对端没有对应入口和行为。 |
| T05 | 导出版本 1 备份，执行同端和跨端恢复，再模拟损坏和写入失败。 | 公共值兼容，本机设备 ID 不变，不支持的字段不生效。失败后账号及已触及设置恢复原值。 |
| T06 | 首页→搜索→详情→人物→作品→播放，逐级返回。 | TV 焦点、手机滚动位置、选集与当前账号保持一致。 |
| T07 | 手机旋转、展开键盘、切换平板双栏，滚到末项。 | 输入不中断，底栏、键盘和安全区不遮挡操作。 |
| T08 | 播放、跳转、换集、切音轨、字幕、断网重连、退出再续播。 | 进度和字幕正常，无重复上报。TV 遥控与移动触控各自可用。 |
| T09 | TV 实机开启直通和刷新率匹配，切音轨及切换输出设备。 | 原生库加载成功，无设备时按既有策略回退，退出恢复显示状态。 |
| T10 | 两端共存并分别打开定向链接，从冷启动和已运行状态进入。 | 指定端打开目标条目，另一端不跳转。旧通用链接单独记兼容结果。 |

**测试环境。** 沿用 CI 的 API 35 x86_64，TV 用 1920×1080、240 dpi，手机用 1080×2400、420 dpi。另覆盖最短边至少 600dp 的平板、手机横屏和最低支持的 API 24。正式包覆盖 `arm64-v8a` 与 `armeabi-v7a`。通过模拟器不能代替 TV 音频和刷新率实机结论。

`SeekReviewTest`、`TvFormReviewTest`、`SettingsTvFocusRegressionTest` 和 `TvRound2RuntimeVerificationTest` 归属 TV 模块；`TabletFormReviewTest`、`MobilePlayerInteractionTest`、`MobileSeekReviewTest`、`MobileSettingsRegressionTest`、`MobileServerDrawerRegressionTest`、`MobilePipRuntimeVerificationTest` 和 `MobileRound2RuntimeVerificationTest` 归属手机模块。`testing/src` 仅保留双端共享的回归用例（含 `HttpSecurityEmulatorEndToEndTest`）。

## 3　检查最终 APK 是否混入对方能力

分别构建两个 ABI。无签名时生成 `-unsigned.apk`，只用于结构检查。Node.js 脚本读取 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT` 中的 Build Tools。版本示例需与对应模块一致。

```powershell
.\gradlew.bat :app-tv:assembleRelease -PsplitAbi=true
.\gradlew.bat :app-mobile:assembleRelease -PsplitAbi=true
node --test .github/scripts/release.test.mjs
node .github/scripts/release.mjs tv tv-v0.1.11 --check
node .github/scripts/release.mjs mobile mobile-v0.1.11 --check
```

脚本校验输出元数据与 APK 的包名、版本、启动方式、深链接、初始化注册、R8 类映射、ABI 和原生库，打印本地清单预览。它不会为未签名包生成发布目录。签名验收另需使用 `-PrequireReleaseSigning=true` 构建并核对预先确定的正式证书指纹。

以每端的 `output-metadata.json` 定位实际 APK，不沿用旧文件名猜路径。分别对两个 ABI 做检查。下面以安装了 Android SDK 且已配置工具目录的 PowerShell 为例。`$apk` 替换成待检 APK 路径。

```powershell
$apk = "实际 APK 文件路径"
aapt dump badging "$apk"
apkanalyzer manifest print "$apk"
apkanalyzer dex packages --defined-only "$apk"
apksigner verify --verbose --print-certs "$apk"
Get-FileHash -Algorithm SHA256 -LiteralPath $apk
```

| 检查 | TV 必须满足 | 手机必须满足 |
|---|---|---|
| 身份 | `app.cineark.tv`，与该端固定的正式签名匹配。 | `app.cineark.app`，与该端固定的正式签名匹配。 |
| 启动 | 有 Leanback、横幅和普通桌面入口，触屏非必需。 | 触屏必需，无 Leanback 和 TV 横幅。 |
| 依赖 | 有对应 ABI 的 `libcineark_spdif.so`，扫码依赖仅本端使用。 | 无 SPDIF 原生库、ZXing 扫码服务、刷新率控制和电视面板。 |
| 交互 | 无手机触摸手势层、底部导航和文件选择备份入口。 | 无 TV 长按守卫、扫码服务器、TV 设置预览或遥控 OSD。 |

**三层检查。** 在 Gradle 依赖图检查模块与原生依赖，在 Debug 类路径扩充 `DeviceIsolationTest`，再对 Release 的合并 Manifest、DEX、资源、原生库和 R8 映射交叉核对。历史 Kotlin 包名含 `app.cineark.tv`，不能仅凭字符串 `tv` 判断污染。被内联的类需结合调用路径和功能测试确认。

## 4　发布任务与更新清单

CI 使用两条应用任务，分别运行 Debug、Lint 和设备回归。发布使用 `release-tv.yml` 或 `release-mobile.yml` 调用 `release.yml`。修改目标模块的 `versionName` 和 `versionCode`，编号为正整数，后续版本必须高于该端已发布的最高稳定版编号。普通 `v*` 标签不触发。预发布带版本后缀，不更新稳定清单。

| 项目 | TV | 手机和平板 |
|---|---|---|
| 版本标签示例 | `tv-v0.1.11` | `mobile-v0.1.11` |
| 更新分支 | `updates-tv` | `updates-mobile` |
| 分支内主清单及下载页 | `updates/tv.json`、`downloads/tv.md` | `updates/mobile.json`、`downloads/mobile.md` |
| Release 同名清单附件 | `tv.json` | `mobile.json` |
| APK 体系结构后缀 | 使用完整 ABI | `aarch64`、`armv7` |

1. 首版按全新安装验收。在受控环境按 [签名参数](../README.md#github-actions-ci--release) 配置密钥和必填的 `RELEASE_CERT_SHA256`。从选定的正式证书取得 SHA-256 指纹，填写 64 位十六进制字符，不加冒号。双 ABI 必须都使用该证书。首个稳定版起，签名和最高版本号由各端独立记录。
2. 工作流读取目标更新分支的 `updates/<端>.highest.json`。仅分支尚不存在时按首次发布处理。文件缺失、读取失败、签名变化、版本编号未超过记录时停止。预发布不更新稳定分支。
3. 执行 `node --test .github/scripts/release.test.mjs` 及公共库、目标端单测。在受控环境签名构建并运行 `release.mjs <端> <标签> --stage [最高版本清单路径]`。使用独立工作目录，要求 `dist` 尚不存在。脚本核实 APK 身份、ABI、版本、签名和端侧隔离。
4. 验证远端附件时，从 [GitHub Release Assets API](https://docs.github.com/en/rest/releases/assets) 取得名称、上传状态、大小和摘要。`--verify-release` 逐个比较本地文件与服务器 SHA-256，包括 APK、校验文件和稳定版清单。缺少摘要或任一项不符均中止。
5. 用单次 Git 提交同步本端清单、最高版本记录、下载页。仅允许快进更新。若出现并发冲突，保留远端结果，重新核对。单独创建 Release 或上传附件不会激活应用内更新。

`DeviceUpdateFeed` 只认本端分支的 `updates/<端>.json`。网络或 HTTP 错误时，通过 [GitHub Contents API](https://docs.github.com/en/rest/repos/contents#get-repository-content) 读取相同分支和路径的原始内容。两个入口都不遍历发布列表。清单损坏、跨端、暂停或缺摘要时停止，不改用其他版本。备用入口失败时提示检查失败。

稳定清单字段包括 `schemaVersion=1`、`channel`、`packageName`、`versionName`、`versionCode`、`tag`、`certificateSha256` 和 `assets`。每种 ABI 有固定的文件名、下载来源、字节数及 SHA-256。客户端以已安装应用的实际签名为准，核实下载文件长度、摘要、包名、版本和签名后才交给系统。

## 5　首装、后续升级与故障演练

| 用例 | 具体操作 | 必须观察到的结果 |
|---|---|---|
| U01 首次安装 | 在空白设备分别安装两端首版，设置账号、线路、进度和配置，连续冷启动两次。 | 两端可共存，设置持久化。 |
| U02 后续升级 | 从首版分别覆盖到下一版和跳过中间版本的同签名高版本。 | 保留会话、设备 ID、进度和适用配置，后续手动与自动检查一致。 |
| U03 单端发布 | 先模拟只发 TV，再只发手机，然后模拟并发。 | 对端清单、入口和更新提示均不被覆盖。 |
| U04 网络故障 | 主清单不可达，备用可用。再模拟备用限流，仓库最新发布属于另一端。 | 首次能取本端更新，第二次提示检查失败，不显示暂无适配。 |
| U05 异常附件 | 依次注入错误端、错 ABI、同版本、错包名、错签名、截断文件和错误摘要。 | 可在清单发现的问题不下载，文件不符时不调用安装器。 |
| U06 发布中断 | 模拟仅上传一个 ABI、缺摘要、清单写入冲突、预发布和较旧任务迟到。 | 旧稳定入口不被不完整版本或旧任务替换。 |

首次上线前用测试签名和本地模拟数据演练。正式签名包的覆盖验收从首个正式版开始记录。

### 在临时模拟器上复验 U02

先在一次性模拟器安装较低版本的 Debug 包，运行设备测试以生成账号库、播放库、设备标识及偏好。指定同签名、同端、编号更高的 Debug 包，在仓库根目录执行以下命令。替换示例中的设备序列号和文件路径。

```powershell
node .github/scripts/check-debug-upgrade.mjs mobile emulator-5580 path/to/new-mobile-debug.apk
node .github/scripts/check-debug-upgrade.mjs tv emulator-5582 path/to/new-tv-debug.apk
```

脚本检查目标包名和版本，停止旧进程，计算数据库、已有 WAL、账号偏好、设置和设备标识的摘要，覆盖安装并在首次启动前复核文件。启动后再次核对设备标识及进程状态。脚本不卸载应用，也不输出账号内容。此项验证安装时的数据保留。若变更数据库结构，还需以夹具验证迁移后的实际读写结果。正式签名和真实账号的验收单独进行。

## 6　回退和交付记录

在故障端更新分支的最新提交上，新建一次回退提交，仅从已核验的旧提交恢复 `updates/<端>.json` 和 `downloads/<端>.md` 两个文件。保留 `updates/<端>.highest.json`，不要重置分支或整体回退提交。若首版即需暂停，在当前清单加入 `"paused": true` 并同时撤下下载页链接。恢复分发时移除该字段。已安装故障版本的设备需要更高编号的修复包。

| 发生阶段 | 停止条件 | 恢复动作 |
|---|---|---|
| 代码迁移 | 新旧行为不一致、公共层反向依赖或数据丢失 | 暂停下一批，保留旧入口，回退本批独立变更并复跑相同用例。 |
| 发布前 | 任一架构缺失、证书不匹配、跨端混入 | 阻止对应端发布，保留原稳定清单和下载入口。 |
| 发布中 | 附件或清单未完整生效 | 核对已上传的端、标签和摘要。恢复上一个有效指向，避免重复创建版本。 |
| 发布后 | 用户已装入故障版本 | 暂停本端分发，提供更高编号修复包，不要求用户清除数据或强制降级。 |

**交付记录模板。** 每次验收填写提交号、端别、设备/API/ABI、旧版与新版编号、证书比对结论、通过与失败用例、跳过原因、报告路径、剩余风险及最近可回退版本。真实账号、令牌、签名私钥和完整备份均不进入报告。正式推送标签与对外发布需另行授权。
