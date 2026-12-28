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

`SeekReviewTest`、`TvFormReviewTest`、`SettingsTvFocusRegressionTest` 和 `ServerDrawerTvFocusRegressionTest` 归属 TV 模块；`TabletFormReviewTest`、`MobilePlayerInteractionTest`、`MobileSeekReviewTest`、`MobileSettingsRegressionTest` 和 `MobileServerDrawerRegressionTest` 归属手机模块。`testing/src` 仅保留双端共享的回归用例。

## 3　检查最终 APK 是否混入对方能力

分别构建两个 ABI。无签名时生成 `-unsigned.apk`，只用于结构检查。Node.js 脚本读取 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT` 中的 Build Tools。版本示例需与对应模块一致。

```powershell
.\gradlew.bat :app-tv:assembleRelease -PsplitAbi=true
.\gradlew.bat :app-mobile:assembleRelease -PsplitAbi=true
node --test .github/scripts/release.test.mjs
node .github/scripts/release.mjs tv tv-v0.1.11 --check
node .github/scripts/release.mjs mobile mobile-v0.1.11 --check
```

脚本校验输出元数据与 APK 的包名、版本、启动方式、深链接、初始化注册、R8 类映射、ABI 和原生库，打印本地清单预览。它不会为未签名包生成发布目录。签名验收另需使用 `-PrequireReleaseSigning=true` 构建并对照旧包证书。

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
| 身份 | `app.cineark.tv`，与该端旧正式包签名匹配。 | `app.cineark.app`，与该端旧正式包签名匹配。 |
| 启动 | 有 Leanback、横幅和普通桌面入口，触屏非必需。 | 触屏必需，无 Leanback 和 TV 横幅。 |
| 依赖 | 有对应 ABI 的 `libcineark_spdif.so`，扫码依赖仅本端使用。 | 无 SPDIF 原生库、ZXing 扫码服务、刷新率控制和电视面板。 |
| 交互 | 无手机触摸手势层、底部导航和文件选择备份入口。 | 无 TV 长按守卫、扫码服务器、TV 设置预览或遥控 OSD。 |

**三层检查。** 在 Gradle 依赖图检查模块与原生依赖，在 Debug 类路径扩充 `DeviceIsolationTest`，再对 Release 的合并 Manifest、DEX、资源、原生库和 R8 映射交叉核对。历史 Kotlin 包名含 `app.cineark.tv`，不能仅凭字符串 `tv` 判断污染。被内联的类需结合调用路径和功能测试确认。

## 4　发布任务与更新清单

CI 使用两条应用任务，分别运行 Debug、Lint 和设备回归。发布使用 `release-tv.yml` 或 `release-mobile.yml` 调用 `release.yml`。修改目标模块的 `versionName` 和 `versionCode`，编号必须高于旧版 11 和该端上一个稳定版。普通 `v*` 标签不触发。预发布带版本后缀，不更新稳定清单。

| 项目 | TV | 手机和平板 |
|---|---|---|
| 版本标签示例 | `tv-v0.1.11` | `mobile-v0.1.11` |
| 更新分支 | `updates-tv` | `updates-mobile` |
| 分支内主清单及下载页 | `updates/tv.json`、`downloads/tv.md` | `updates/mobile.json`、`downloads/mobile.md` |
| Release 同名清单附件 | `tv.json` | `mobile.json` |
| APK 体系结构后缀 | 使用完整 ABI | `aarch64`、`armv7` |

1. 在受控环境配置 [签名参数](../README.md#github-actions-ci--release)。用旧正式包的 SHA-256 证书指纹设置 `RELEASE_CERT_SHA256` 可增加证书比对，使用无冒号的十六进制。没有该值时流水线仍验证两个包的签名一致，人工必须核对旧证书。
2. 运行公共库与目标端单测，签名构建，执行 `release.mjs <端> <标签> --stage [前版清单路径]`。仅在独立工作目录操作，脚本要求 `dist` 不存在。两包都通过校验后生成两个 APK、`SHA256SUMS.txt` 和稳定版清单与含覆盖升级指引的下载页。
3. 线上任务先创建目标端 Release，随后通过 `release.mjs <端> <标签> --verify-release <published.json>` 核对已上传附件数量、文件大小与预发布标记一致，通过后再用隔离的 Git 索引更新本端稳定分支。每端独立串行，非快进推送失败时停下核查。未授权时不推送标签、不更新远端。不要使用仓库级 latest 作为分发入口。

`DeviceUpdateFeed` 读取主清单。协议字段包括整数 `schemaVersion=1`、`channel`、`packageName`、`versionName`、整数 `versionCode`、`tag`、`assets`。资产以两个完整 ABI 为键，值包含 `file`、固定仓库的 `url`、正整数 `size`（字节）和 64 位十六进制 `sha256`。可选 `notes` 提供更新说明。

主清单连接或 HTTP 失败时，客户端分页查询同端稳定发布并读取其清单附件。主清单内容错端、格式错误或缺摘要时直接失败。自动和手动检查按版本编号判断。下载后再查长度、摘要、包名、版本与签名，成功后才交给安装器。故障测试参见 `DeviceUpdateFeedTest`。

## 5　首次手动升级与故障演练

不创建公共过渡发布。项目首页提供两个明确的下载入口，分别指向本端稳定版本。发布说明提示旧用户先确认端别和架构，再直接覆盖安装，保留原应用。签名异常时停止并联系维护者核查来源，避免卸载丢失数据。

| 用例 | 具体操作 | 必须观察到的结果 |
|---|---|---|
| U01 同端覆盖 | 两端各装旧正式包，登录测试账号，保存线路、进度和非默认设置。覆盖安装首版，连续冷启动两次。 | 会话、设备 ID、进度和适用设置保持。无重复迁移。 |
| U02 跳过首版 | 还原旧包测试快照，直接覆盖到后续版本。再提供更高的同端版本。 | 手动覆盖仅一次，后续应用内自动检查和手动检查结果一致。 |
| U03 单端发布 | 先模拟只发 TV，再只发手机，然后模拟并发。 | 对端清单、入口和更新提示均不被覆盖。 |
| U04 网络故障 | 主清单不可达，备用可用。再模拟备用限流，仓库最新发布属于另一端。 | 首次能取本端更新，第二次提示检查失败，不显示暂无适配。 |
| U05 异常附件 | 依次注入错误端、错 ABI、同版本、错包名、错签名、截断文件和错误摘要。 | 可在清单发现的问题不下载，文件不符时不调用安装器。 |
| U06 发布中断 | 模拟仅上传一个 ABI、缺摘要、清单写入冲突、预发布和较旧任务迟到。 | 旧稳定入口不被不完整版本或旧任务替换。 |

首次上线前使用受控测试发布数据模拟后续版本。若没有旧正式包或同签名候选包，记录实际覆盖安装尚未验证。Debug 包、模拟数据和单元测试不能代替正式签名覆盖验收。

## 6　回退和交付记录

| 发生阶段 | 停止条件 | 恢复动作 |
|---|---|---|
| 代码迁移 | 新旧行为不一致、公共层反向依赖或数据丢失 | 暂停下一批，保留旧入口，回退本批独立变更并复跑相同用例。 |
| 发布前 | 任一架构缺失、证书不匹配、跨端混入 | 阻止对应端发布，保留原稳定清单和下载入口。 |
| 发布中 | 附件或清单未完整生效 | 核对已上传的端、标签和摘要。恢复上一个有效指向，避免重复创建版本。 |
| 发布后 | 用户已装入故障版本 | 暂停本端分发，提供更高编号修复包，不要求用户清除数据或强制降级。 |

**交付记录模板。** 每次验收填写提交号、端别、设备/API/ABI、旧版与新版编号、证书比对结论、通过与失败用例、跳过原因、报告路径、剩余风险及最近可回退版本。真实账号、令牌、签名私钥和完整备份均不进入报告。正式推送标签与对外发布需另行授权。
