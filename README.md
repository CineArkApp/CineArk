<p align="center">
  <img src="docs/branding/cineark_logo.svg" width="96" height="96" alt="CineArk Logo" />
</p>

<h1 align="center">CineArk（影舟）</h1>

<p align="center">
  面向 <strong>Android TV、手机与平板</strong> 的开源 Jellyfin / Emby 影院级媒体播放器<br />
  <sub>Kotlin · Jetpack Compose · Media3 1.9.3 · libass · FFmpeg · GPL-3.0</sub>
</p>

<p align="center">
  <a href="https://github.com/CineArkApp/CineArk/actions/workflows/ci.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/CineArkApp/CineArk/ci.yml?branch=main&label=CI" alt="CI" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-GPL--3.0-blue.svg" alt="License: GPL-3.0" />
  </a>
  <img src="https://img.shields.io/badge/Platform-Android%20TV%20%26%20Mobile%20(API%2024%2B)-F5A623.svg" alt="Platform: Android TV & Mobile" />
  <img src="https://img.shields.io/badge/Engine-Media3%201.9.3%20%2B%20libass%20%2B%20FFmpeg-1F2937.svg" alt="Media3 + libass + FFmpeg" />
</p>

<p align="center">
  <strong>快速入口：</strong>
  <a href="downloads/tv.md">Android TV 下载</a> ·
  <a href="downloads/mobile.md">手机和平板下载</a> ·
  <a href="#界面预览">界面预览</a> ·
  <a href="#核心亮点">核心亮点</a> ·
  <a href="CHANGELOG.md">更新日志</a> ·
  <a href="docs/development.md">开发手册</a>
</p>

> 首次安装请按设备类型选择 **Android TV（`app.cineark.tv`）** 或 **手机和平板（`app.cineark.app`）** 独立正式包。后续更新由本端自动检查，使用同一签名覆盖安装并完整保留账号、线路、播放进度与设置。

<p align="center">
  <img src="docs/screenshots/tv-home.png" width="100%" alt="CineArk Android TV 首页 Hero 沉浸视界" />
</p>

---

## 界面预览

> 以下全部截图均由 CineArk 真实应用界面在 Android TV 与手机真机上渲染截取（使用脱敏原创演示素材）。

### Android TV（遥控器优先 · 影院毛玻璃界面）

| 影片详情 · 多源评分与活规格切轨 | 影院播控 · Bento 控制台与弹幕 / 字幕 |
| :---: | :---: |
| <img src="docs/screenshots/tv-details.png" alt="TV 详情页" /> | <img src="docs/screenshots/tv-player.png" alt="TV 播放器与 Bento 控制台" /> |

| 多服影库聚合（Dashboard Hub） | 设置中心（Cinema Control Deck） |
| :---: | :---: |
| <img src="docs/screenshots/tv-hub.png" alt="TV 多服影库聚合" /> | <img src="docs/screenshots/tv-settings.png" alt="TV 设置中心" /> |

### 手机与平板（连续响应式 · 悬浮底栏与触控手势）

| 首页 Hero 与四键悬浮坞 | 影片详情与智能选集 | 多服影库聚合与管理 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/mobile-home.png" width="260" alt="手机首页" /> | <img src="docs/screenshots/mobile-details.png" width="260" alt="手机详情页" /> | <img src="docs/screenshots/mobile-hub.png" width="260" alt="手机影库聚合" /> |

---

## 核心亮点

### 1. 影院级播放引擎与全格式字幕 / 音画栈
- **Media3 `1.9.3` 高可靠播放管线**：内置 **64 MB 自适应预读缓冲**、起播首块预热（Prefetch）与 403 临时直链过期自动重解析；支持杜比视界（Dolby Vision Profile 7/8/5）异常回退与 `org.jellyfin.media3:media3-ffmpeg-decoder` 多声道无损/影院音频软解（AC3 / E-AC3 / DTS / TrueHD / FLAC / Opus / ALAC 等）。
- **原生 ASS / SSA 特效字幕与实时时间轴偏移**：集成 `ass-media` / `libass` 渲染复杂特效字幕并自动扫描注入外置字体；支持在播放中**实时微调 ASS 与 SRT/VTT 字幕偏移**（外挂非 ASS 字幕采用独立子周期精准偏移 Seek，内嵌非 ASS 字幕采用有界样本环形缓冲即时重放）。
- **TV 专属硬件音画与长暂停稳定机制**：支持 **IEC61937 音频直通**（`SpdifMuxer`）、**HDMI 片源帧率自动匹配**（切换不同帧率版本自动重新匹配）；TV 端退后台或屏保恢复超 15 分钟自动干净重建播放管线，短暂停则配合 Surface 关键帧重同步秒级复播。

### 2. 沉浸观影增强：弹幕、片头片尾跳过与剧集记忆
- **多源弹幕系统**：支持 `弹弹play`、自定义弹幕服务与本地弹幕源自由组合；提供全区间防重叠分轨（含底部固定弹幕轨道隔离）、透明度/字号/速度/区域/延迟实时调校、移动端按实际画面宽高比精准裁切，以及 TV 暂停态进入弹幕面板实时预览。
- **多源片头 / 片尾跳过与章节预览**：融合本地按季手动记忆、Emby/Jellyfin 服务端标记、MKV/MP4 内嵌章节、ASS OP/ED 歌词识别、TheIntroDB / AniSkip（以及可选 TheOtherDB / Seekr），搭配独立章节抽屉、进度条章节刻度与 Trickplay / BIF / 章节缩略图拖动预览。
- **剧集记忆与无缝追剧**：按剧集持久化记忆音轨（跨集语言安全匹配）、字幕偏好、倍速与画幅；首页融合服务端 **Next Up** 接力，详情页主按钮直接展示续播集号与时间进度，片尾提供可一键取消的下一集倒计时卡片。

### 3. 多服务器影库聚合与灵活编排
- **Emby & Jellyfin 原生双支持**：支持局域网自动发现、多服务器多账号切换、单服隔离模式与跨服务器同片源搜索。
- **Dashboard Hub 多服聚合**：统一收纳跨服观看记录、全部媒体库与我的收藏，支持按服务器筛选及**自定义隐藏/重排首页媒体库目录**（双端独立持久化配置）。
- **多级容器与片单浏览**：支持合集（`BoxSet`）、播放列表（`Playlist`，默认保留原片单顺序并支持本地去重排序与状态/类型筛选）及文件夹（`Folder`）多级下钻浏览。
- **多源元数据与发现榜单**：聚合 TMDB、Bangumi（及按需开启的豆瓣 / IMDb / 烂番茄）多源评分与演职员详情页，支持首页发现榜单与多片源规格摘要。

### 4. TV 与手机 / 平板双端独立原生体验

| 能力维度 | Android TV（`app.cineark.tv`） | 手机与平板（`app.cineark.app`） |
| :--- | :--- | :--- |
| **导航与交互** | 遥控器零丢焦 D-Pad 导航、顶部毛玻璃胶囊、焦点呼吸光晕、单键/长按菜单与 Bento 播控面板 | 连续响应式度量排版（竖屏手机 / 横屏短屏 / 平板多栏）、四键悬浮底栏、亮度/音量/进度手势与锁屏防误触 |
| **画中画与大屏专属** | 自动刷新率匹配、IEC61937 音频直通、低配机型首页自动预告片开关、Coil 图片解码并发限流 | Android **画中画（PiP）**小窗播放（支持切回桌面自动小窗、平板形态防跳变、锁屏自动暂停与完播收起） |
| **账号与数据流转** | 局域网**手机扫码登录**、扫码添加/编辑线路与局域网扫码传输备份 | 触控快捷表单与系统文件选择器导入导出备份（跨端导入自动按 `DeviceSettingsSchema` 过滤对端专属项） |

### 5. 安全、隐私与线路可靠性加固
- **强制 HTTPS 与防降级保护**：无协议公网域名及公网 TLS 端口仅尝试 `https://`（绝不静默降级至明文 HTTP），TLS 证书校验失败时立即阻断密码发送；登录重定向仅放行同域或内网/组网地址。
- **防伪造线路探测与自动容灾**：支持多线路并发测速与物理 `ServerId` 身份核验——明确指向不同服务器时一律硬拦截；当隐私公服隐藏 `Id` 或匿名探测受 403/离线阻断时，绝不发送凭据，改为显式二次确认由用户决策。
- **控制面与流媒体明文策略隔离**：仅放行用户显式配置的 `http://` 服务器原始 Origin；跨源 302 跳转（如网盘签名直链）自动剥离鉴权头与服务端 Token 参数，且崩溃与图片日志自动脱敏敏感凭据。
- **可验证的应用内更新**：直接对接 `CineArkApp/CineArk` 独立端侧更新分支，下载后强制校验包名、ABI、版本、体积、SHA-256 与历史签名证书指纹。

---

## 外置 ASS 字幕字体指南

播放内嵌或外挂 ASS / SSA 特效字幕时，如需补充设备系统缺失字体，可将字体文件放入应用专属外部目录：

- **Android TV**：`Android/data/app.cineark.tv/files/fonts/`
- **手机和平板**：`Android/data/app.cineark.app/files/fonts/`
- Debug 版在包名后追加 `.debug`。

规则（与 `AssSubtitleSupport.kt` 一致）：
- 支持格式：`.ttf`、`.otf`、`.ttc`、`.woff`、`.woff2`
- 体积限制：单个字体文件最大 **24 MB**
- 放入字体后重新起播即可自动扫描并注入 `libass`

---

## 第三方数据源说明

CineArk 默认尽量减少外部网络请求，以下表格明确区分**默认开启**与**按需开启（默认关闭）**的数据源：

| 类别 | 数据源 | 默认状态 | 说明 |
| :--- | :--- | :---: | :--- |
| 评分来源 | `媒体库` | 默认开启 | 读取 Emby / Jellyfin 服务端自带社区评分 |
| 评分来源 | `TMDB` | 默认开启 | 需配置 TMDB API Key 后生效 |
| 评分来源 | `Bangumi` | 默认开启 | 公开免登录，用于动画/番剧条目匹配 |
| 评分来源 | `豆瓣` / `IMDb` / `烂番茄` | 默认关闭 | 可选第三方公开源，可在「设置 -> 界面与视觉 -> 评分来源」按需开启 |
| 片头片尾跳过 | `本地手动` / `服务器标记` / `内嵌章节` | 默认开启 | 本地记录、Emby/Jellyfin 标记、MKV/MP4 章节与 ASS OP/ED 识别 |
| 片头片尾跳过 | `TheIntroDB` / `AniSkip` | 默认开启 | 公开免登录时间轴库 |
| 片头片尾跳过 | `TheOtherDB` / `Seekr` | 默认关闭 | 可选社区补充源，可在「设置 -> 播控与跳过 -> 片头片尾数据来源」开启 |
| 首页发现榜单 | TMDB / 豆瓣公开榜单接口 | 默认关闭 | 可在「设置 -> 媒体库与服务 -> 首页影视榜单」手动开启 |
| 弹幕服务 | `弹弹play` / `自定义` / `仅本地` | 默认仅 `弹弹play` | 可在「设置 -> 弹幕体验」自由组合或填入自建服务地址 |
| 应用更新检查 | `GithubReleaseUpdater` | 默认开启 | 对接 `CineArkApp/CineArk` GitHub Releases 自动匹配 ABI 与 SHA-256 校验，可在「设置 -> 数据与关于」关闭 |

---

## 架构、构建与测试

本项目采用 **「TV 与手机端分开开发、公共模块共同更新」** 的四模块架构：

- **`:app-tv`**（`app.cineark.tv`）与 **`:app-mobile`**（`app.cineark.app`，含平板）分别拥有独立的界面、交互、资源、版本号与发布通道，严格隔离、互不依赖。
- **`:core`**（播放内核、字幕/弹幕/跳过引擎、网络、缓存、备份与更新校验）与 **`:feature`**（领域状态切片与协调器）为双端共同维护的公共模块。

详细开发规范、模块边界与验证矩阵请参见 [双端开发手册](docs/development.md)、[架构拆分记录](docs/device-migration.md) 与 [测试及发布手册](docs/testing-and-release.md)。

### 本地构建环境与命令

需要 **JDK 17**、**Android SDK Platform 36** 与 **Build Tools 35.0.0**（以下为 Windows PowerShell 命令，Linux / macOS 请改用 `./gradlew`）：

```powershell
.\gradlew.bat :core:testDebugUnitTest :feature:testDebugUnitTest
.\gradlew.bat :app-tv:testDebugUnitTest :app-tv:assembleDebug :app-tv:lintDebug
.\gradlew.bat :app-mobile:testDebugUnitTest :app-mobile:assembleDebug :app-mobile:lintDebug
```

Debug 产物位于各模块的 `build/outputs/apk/debug/`（包名后缀 `.debug`）；Release 默认按两种 ARM ABI 分包输出至 `build/outputs/apk/release/`（Debug 与 `-PsplitAbi=false` 通用包亦包含 `x86_64`）。

### 可选本地配置

- **TMDB API Key**：可在应用内设置填写，或在构建时通过 `local.properties`（`tmdb.api.key=...`）或环境变量 `TMDB_API_KEY` 注入。
- **弹弹play 凭据（可选）**：可在应用内设置填写，或在构建时通过 `local.properties`（`dandan.app.id=...`、`dandan.app.secret=...`）或环境变量 `DANDAN_APP_ID`、`DANDAN_APP_SECRET` 注入。
- **Release 签名**：未配置时仅产出 `-unsigned.apk`；正式发布使用 `-PrequireReleaseSigning=true` 强制校验签名。本地签发可在根目录创建被 `.gitignore` 忽略的 `keystore.properties`（`storeFile`、`storePassword`、`keyAlias`、`keyPassword`），或通过环境变量 `RELEASE_STORE_FILE`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD` 传入。

---

## GitHub Actions CI / 双端独立发布

- **CI（`.github/workflows/ci.yml`）**：在 `push main` 和 `pull_request` 时自动执行四模块单元测试、Lint 与双端 Debug 构建，并归档测试报告与 Debug APK。
- **独立发布通道（`release-tv.yml` / `release-mobile.yml`）**：

| 端 | 应用 ID | Release 标签示例 | 分包 APK 后缀 |
| :--- | :--- | :--- | :--- |
| Android TV | `app.cineark.tv` | `tv-v0.1.13` | `tv-arm64-v8a`、`tv-armeabi-v7a` |
| 手机和平板 | `app.cineark.app` | `mobile-v0.1.12` | `mobile-aarch64`、`mobile-armv7` |

发布时在目标模块的 `build.gradle.kts` 单独递增 `versionCode` 与 `versionName` 后推送对应端标签；工作流会校验标签版本、包名隔离、关键类保留及 ABI 产物完整性，仅上传本端双 ABI 签名包、`SHA256SUMS.txt` 与稳定版清单。普通 `v*` 标签不再触发发布；带 `-beta.1` 等后缀的预发布版本不会进入正式更新通道。

发布正式包前，请在仓库 **Settings -> Secrets and variables -> Actions** 中配置以下 Secrets：

| Secret 名称 | 必填 | 用途 |
| :--- | :---: | :--- |
| `RELEASE_KEYSTORE_BASE64` | 是 | Release Keystore 文件的 Base64 编码内容 |
| `RELEASE_STORE_PASSWORD` | 是 | Keystore 密码 |
| `RELEASE_KEY_ALIAS` | 是 | 签名密钥别名 |
| `RELEASE_KEY_PASSWORD` | 是 | 签名密钥密码 |
| `RELEASE_CERT_SHA256` | 是 | 首次发布前确定的正式签名证书 SHA-256 指纹（64 位十六进制无冒号），后续自动校验历史签名连续性 |
| `TMDB_API_KEY` | 否 | 构建时可选注入的 TMDB API Key |
| `DANDAN_APP_ID` | 否 | 构建时可选注入的弹弹play AppId |
| `DANDAN_APP_SECRET` | 否 | 构建时可选注入的弹弹play AppSecret |

---

## 开源协议与免责声明

- 本项目采用 **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** 许可协议。
- 第三方组件与开源许可说明见 [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) 及应用内「设置 -> 数据与关于 -> 开源许可与声明」（对应资源文件：[TV](app-tv/src/main/assets/licenses/THIRD_PARTY_NOTICES.txt) · [手机](app-mobile/src/main/assets/licenses/THIRD_PARTY_NOTICES.txt)）。
- 参与贡献请阅读 [CONTRIBUTING.md](CONTRIBUTING.md)；安全漏洞报告请阅读 [SECURITY.md](SECURITY.md)；完整版本变更记录见 [CHANGELOG.md](CHANGELOG.md)。

> **商标与非关联声明**：Jellyfin、Emby、TMDB、Bangumi、豆瓣、IMDb、烂番茄、弹弹play 及其他提及的第三方名称与商标均归各自所有者所有，本项目仅用于描述接口互操作性，与上述服务及其运营方不存在任何官方关联或背书关系。CineArk 不提供、不托管也不分发任何影视内容。
