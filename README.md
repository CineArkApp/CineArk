<p align="center">
  <img src="docs/branding/cineark_logo.svg" width="96" height="96" alt="CineArk Logo" />
</p>

<h1 align="center">CineArk（影舟）</h1>

<p align="center">
  面向 Android TV、手机和平板的开源 Jellyfin / Emby 媒体播放器（Kotlin · Jetpack Compose · Media3 · GPL-3.0）
</p>

<p align="center">
  <a href="https://github.com/CineArkApp/CineArk/actions/workflows/ci.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/CineArkApp/CineArk/ci.yml?branch=main&label=CI" alt="CI" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-GPL--3.0-blue.svg" alt="License: GPL-3.0" />
  </a>
  <img src="https://img.shields.io/badge/Platform-Android%20TV%20%26%20Mobile%20(API%2024%2B)-F5A623.svg" alt="Platform: Android TV & Mobile" />
</p>

**下载与升级**　[Android TV](downloads/tv.md) · [手机和平板](downloads/mobile.md)

首次安装请按设备选择 TV 或手机版。后续升级由各端独立检查，使用同一签名并保留本机数据。

## 界面预览（占位）

> 创建仓库并完成实机/模拟器截图后，请将图片放入 `docs/screenshots/` 目录并替换下方占位说明。

| 首页 Ark Dock | 影片详情页 |
| :---: | :---: |
| `docs/screenshots/home.png`（待补充） | `docs/screenshots/details.png`（待补充） |

| ASS 特效字幕播放 | 设置中心（Cinema Control Deck） |
| :---: | :---: |
| `docs/screenshots/player-ass.png`（待补充） | `docs/screenshots/settings.png`（待补充） |

## 特性

- **双服务支持**：原生对接 Jellyfin 与 Emby 服务器，支持局域网自动发现、多账号切换、多线路并发测速与物理 `ServerId` 身份核验，以及合集（`BoxSet`）、播放列表（`Playlist`）和文件夹多级浏览。公网和经代理访问的服务器请优先填写 `https://` 地址；无协议公网域名仅尝试 HTTPS，绝不静默降级为明文 HTTP。
- **电视遥控优先**：专为 D-Pad 方向键与焦点导航设计的影院毛玻璃界面、琥珀金语义主题、卡片缩放动效与环境光晕。
- **强力播放栈**：
  - AndroidX Media3 / ExoPlayer（`1.9.3`）核心播放器与 64 MB 自适应缓冲预读。
  - `org.jellyfin.media3:media3-ffmpeg-decoder` 软件音频解码（AC3 / E-AC3 / DTS / TrueHD / FLAC / Opus / ALAC 等）。
  - `ass-media` / `libass` 原生 ASS / SSA 特效字幕渲染，支持加载外置字体与播放中实时调节 ASS / SRT 字幕时间轴偏移。
- **观影增强**：
  - 多源弹幕聚合、防重叠分轨与有效画面比例贴合渲染。
  - 多源片头 / 片尾跳过（本地按季记忆、服务端标记、内嵌章节 / ASS 歌词 OP/ED、TheIntroDB、AniSkip，以及可选补充源）与章节列表跳转。
  - 首页 Next Up 新集接力、按剧集记忆音字幕轨/倍速/画幅、多版本片源智能优选策略与 TMDB / Bangumi 等元数据补充。
- **TV 版**支持遥控器焦点、方向键快进、影库聚合与按服务器隐藏/重排首页媒体库目录、刷新率匹配、IEC61937 音频直通，以及通过局域网扫码登录、配置线路和传输备份。
- **手机版**支持手机和平板，提供连续响应式排版、底部导航、触控手势、画中画（PiP）小窗播放、按服务器隐藏/重排首页媒体库目录、锁屏、旋转和系统文件选择器备份。跨端导入备份时自动按本端 `DeviceSettingsSchema` 过滤对端专属设置。
- **应用内开源声明**：在「设置 -> 数据与关于 -> 开源许可与声明」中可直接浏览 GPL-3.0 与第三方组件声明。

## 外置 ASS 字幕字体指南

播放内嵌或外挂 ASS / SSA 特效字幕时，如需补充电视系统缺失的字体，可将字体文件放入应用专属外部目录：

- **TV** 使用 `Android/data/app.cineark.tv/files/fonts/`
- **Mobile** 使用 `Android/data/app.cineark.app/files/fonts/`
- Debug 版在应用 ID 后追加 `.debug`。

说明（与 `AssSubtitleSupport.kt` 实现一致）：

- 支持格式：`.ttf`、`.otf`、`.ttc`、`.woff`、`.woff2`
- 体积限制：单个字体文件最大 **24 MB**
- 放入字体后重新起播即可自动扫描并注入 `libass`

## 第三方数据源说明

CineArk 在默认状态下尽量减少不必要的外部网络请求；以下表格明确区分**默认开启**与**按需开启（默认关闭）**的数据源：

| 类别 | 数据源 | 默认状态 | 说明 |
| --- | --- | --- | --- |
| 评分来源 | `媒体库` | 默认开启 | 读取 Emby / Jellyfin 服务端自带社区评分 |
| 评分来源 | `TMDB` | 默认开启 | 需配置 TMDB API Key 后生效 |
| 评分来源 | `Bangumi` | 默认开启 | 公开免登录，用于动画/番剧条目匹配 |
| 评分来源 | `豆瓣` / `IMDb` / `烂番茄` | 默认关闭 | 可选第三方公开源，可在「设置 -> 界面与视觉 -> 评分来源」按需开启 |
| 片头片尾跳过 | `本地手动` / `服务器标记` / `内嵌章节` | 默认开启 | 本地记录、Emby/Jellyfin 标记、MKV/MP4 章节与 ASS OP/ED 识别 |
| 片头片尾跳过 | `TheIntroDB` / `AniSkip` | 默认开启 | 公开免登录时间轴库 |
| 片头片尾跳过 | `TheOtherDB` / `Seekr` | 默认关闭 | 可选社区/第三方补充源，可在「设置 -> 播控与跳过 -> 片头片尾数据来源」开启 |
| 首页发现榜单 | TMDB / 豆瓣公开榜单接口 | 默认关闭 | 可在「设置 -> 媒体库与服务 -> 首页影视榜单」手动开启 |
| 弹幕服务 | `弹弹play` / `自定义` / `仅本地` | 默认仅 `弹弹play` | 可在「设置 -> 弹幕体验」自由组合或填入自建服务地址 |
| 应用更新检查 | `GithubReleaseUpdater` | 默认开启 | 对接 `CineArkApp/CineArk` GitHub Releases 自动匹配 ABI 与 SHA-256 校验，可在「设置 -> 数据与关于 -> 启动自动检查更新」关闭 |

## 构建与测试

本项目采用 **「TV 与手机端分开开发、公共模块共同更新」** 的四模块结构：

- **`:app-tv`**（`app.cineark.tv`）与 **`:app-mobile`**（`app.cineark.app`，含平板）分别拥有独立的功能、UI、交互、资源、版本号与发布通道，互不引用、各自演进。
- **`:core`**（播放内核、网络、数据、备份与更新校验）与 **`:feature`**（业务状态与协调器）为双端共同维护的公共模块，一次更新双端共享。

详细分工、开发决策树、边界红线与精准验证命令见 [双端开发手册](docs/development.md)，架构演进与发布细则见 [拆分记录](docs/device-migration.md) 与 [测试及发布手册](docs/testing-and-release.md)。

使用 JDK 17、Android SDK Platform 36 和 Build Tools 35.0.0。以下为 Windows PowerShell 命令，Linux 或 macOS 改用 `./gradlew`。

```powershell
.\gradlew.bat :core:testDebugUnitTest :feature:testDebugUnitTest
.\gradlew.bat :app-tv:testDebugUnitTest :app-tv:assembleDebug :app-tv:lintDebug
.\gradlew.bat :app-mobile:testDebugUnitTest :app-mobile:assembleDebug :app-mobile:lintDebug
```

Debug 产物位于各应用的 `build/outputs/apk/debug/`，包名后缀为 `.debug`。Release 默认按两种 ARM 架构分包，输出到各自的 `build/outputs/apk/release/`。调试包和 `-PsplitAbi=false` 通用包还包含 x86_64。

### 可选本地配置

- **TMDB API Key**：可在应用内设置填写，或在构建时通过 `local.properties`（`tmdb.api.key=...`）或环境变量 `TMDB_API_KEY` 注入。
- **弹弹play 凭据（可选）**：可在应用内设置填写，或在构建时通过 `local.properties`（`dandan.app.id=...`、`dandan.app.secret=...`）或环境变量 `DANDAN_APP_ID`、`DANDAN_APP_SECRET` 注入。
- **Release 签名**：未配置时仅生成 -unsigned.apk 文件。正式发布使用 -PrequireReleaseSigning=true 强制检查签名配置。发布正式包请在根目录创建被 `.gitignore` 忽略的 `keystore.properties`（包含 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`），或通过环境变量 `RELEASE_STORE_FILE`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD` 传入。

## GitHub Actions CI / Release

- **CI（`.github/workflows/ci.yml`）**：在 `push main` 和 `pull_request` 时自动执行双端单元测试、Lint 与 Debug 构建，归档测试报告和 Debug APK。

| 端 | 应用 ID | Release 标签示例 | APK 文件后缀 |
| --- | --- | --- | --- |
| TV | `app.cineark.tv` | `tv-v0.1.11` | `tv-arm64-v8a`、`tv-armeabi-v7a` |
| 手机和平板 | `app.cineark.app` | `mobile-v0.1.11` | `mobile-aarch64`、`mobile-armv7` |

发布时在 `app-tv/build.gradle.kts` 或 `app-mobile/build.gradle.kts` 中单独递增目标端的 `versionCode` 并更新 `versionName`，再推送对应端的标签。工作流会检查标签版本与 APK 一致，每个 Release 只上传该端的两个签名包、`SHA256SUMS.txt` 及稳定版的本端 JSON 清单。普通 `v*` 标签不再触发发布。带 `-beta.1` 等后缀的预发布版本不会进入正式更新通道。

客户端先读本端更新分支的清单，网络或 HTTP 失败时通过 GitHub Contents API 读取同一分支的同一文件。只有校验通过并提交到该分支的版本才会进入应用内更新。下载后核对大小、SHA-256、包名、版本和签名。TV 和手机的标签分别由 `release-tv.yml`、`release-mobile.yml` 处理。

发布正式包前，请在 GitHub 仓库的 **Settings -> Secrets and variables -> Actions** 中配置以下 Secrets：

| Secret 名称 | 必填 | 用途 |
| --- | :---: | --- |
| `RELEASE_KEYSTORE_BASE64` | 是 | Release Keystore 文件的 Base64 编码内容 |
| `RELEASE_STORE_PASSWORD` | 是 | Keystore 密码 |
| `RELEASE_KEY_ALIAS` | 是 | 签名密钥别名 |
| `RELEASE_KEY_PASSWORD` | 是 | 签名密钥密码 |
| `RELEASE_CERT_SHA256` | 是 | 首次发布前确定的正式签名证书 SHA-256 指纹，64 位十六进制，无冒号。后续还会核对该端历史签名 |
| `TMDB_API_KEY` | 否 | 构建时可选注入的 TMDB API Key |
| `DANDAN_APP_ID` | 否 | 构建时可选注入的弹弹play AppId |
| `DANDAN_APP_SECRET` | 否 | 构建时可选注入的弹弹play AppSecret |

## 开源协议与免责声明

- 本项目采用 **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** 许可协议。
- 第三方组件与开源许可说明见 [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) 及应用内「设置 -> 数据与关于 -> 开源许可与声明」（对应资源文件 [TV](app-tv/src/main/assets/licenses/THIRD_PARTY_NOTICES.txt) 和 [手机](app-mobile/src/main/assets/licenses/THIRD_PARTY_NOTICES.txt)）。
- 参与贡献请阅读 [CONTRIBUTING.md](CONTRIBUTING.md)；安全漏洞报告请阅读 [SECURITY.md](SECURITY.md)；版本变更记录见 [CHANGELOG.md](CHANGELOG.md)。

> **商标与非关联声明**：Jellyfin、Emby、TMDB、Bangumi、豆瓣、IMDb、烂番茄、弹弹play 及其他提及的第三方名称与商标均归各自所有者所有，本项目仅用于描述接口互操作性，与上述服务及其运营方不存在任何官方关联或背书关系。CineArk 不提供、不托管也不分发任何影视内容。
