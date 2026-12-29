# 更新日志（Changelog）

本项目遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 规范，并采用语义化版本号。

## [Unreleased]

## [0.1.11] - 2026-12-29

> **老版本升级提示**：从 `0.1.11` 起，Android TV 与手机/平板彻底拆分为独立发布通道（标签分别为 `tv-v*` 与 `mobile-v*`）。原 `v0.1.10` 用户请按设备前往 [TV 下载页](downloads/tv.md) 或 [手机和平板下载页](downloads/mobile.md) 手动覆盖安装一次同签名正式包（无需卸载，保留原账号、线路、播放进度与适用设置）；升级后即可通过本端应用内更新自动发现后续稳定版本。

### 架构拆分与独立发布

- **四模块架构正式落地**：将原单模块 `:app`（product flavors）彻底拆分为 `:core`（播放内核、数据、网络与更新校验）、`:feature`（业务状态与会话协调）、`:app-tv`（Android TV 独立应用，`app.cineark.tv`）与 `:app-mobile`（手机和平板独立应用，`app.cineark.app`），移除旧 `:app` 模块并通过 `ClientPlatform` SPI 解耦公共库与应用构建配置。
- **双端专属能力编译期完全隔离**：
  - TV 端独占遥控器焦点/长按守卫、扫码登录/加线路/备份传输（ZXing）、显示刷新率匹配、IEC61937 源码直通及 `libcineark_spdif.so`（同步迁移 `native/ffmpeg-spdif` 与构建工作流输出路径至 `app-tv/src/main/jniLibs`）。
  - 手机与平板端独占触屏手势、方向/亮度/音量控制、底部导航与系统文件选择器备份，安装包彻底排除 SPDIF 原生库、ZXing 及 TV 播控/设置类。
- **独立 CI、Release 与应用内更新通道**：拆分为 `release-tv.yml` 与 `release-mobile.yml` 独立发布流程，基于专属分支 `updates-tv` / `updates-mobile` 原子更新清单与下载页；客户端 `DeviceUpdateFeed` 仅检查本端清单（支持 GitHub Contents API 镜像回退，禁止回退至全仓库 `releases/latest`），并在 `UpdateCoordinator` 安装前严格校验文件大小、SHA-256、包名、`versionCode` 递增及签名一致性。

### 增强与修复

- **端侧设置与跨端备份隔离**：将 7 项 TV 专属设置（遥控快进步长/延迟、卡片光效/呼吸边、自由焦点、帧率匹配及切换延迟）收口至 `TvSettingsStore`，并通过 `DeviceSettingsSchema` 注入 `BackupManager`；跨端恢复备份自动过滤不支持的端侧键与移动端不支持的 `IEC61937` 音频模式。
- **定向深链支持**：新增 `cineark-tv://open` 与 `cineark-mobile://open` 端侧定向深链，同时保留旧 `cineark://open` 兼容入口。
- **诊断与扫码日志脱敏**：`PlayerDiagnosticLogger` 统一脱敏异常原文与敏感字段；`QrLoginServer` 与 `QrLoginSessionController` 不再向日志输出含一次性令牌的完整局域网会话地址。
- **TV 端全链路返回焦点恢复与浮层隔离**：打通首页、多服历史/收藏、行末「全部」全屏网格、详情页、演职员页、搜索页、媒体库（含翻页刷新保留已加载条数）、设置页、账号切换/服务器选择及扫码备份浮层的返回焦点精确恢复；修复播放器下集倒计时、OSD 底部胶囊/剧集抽屉、简介/传记浮层、账号移除确认与服务器线路子菜单的焦点逃逸及返回键处理问题。
- **TV 多服历史与多服收藏展示修复**：修正多服历史与收藏页纵向枢轴偏小导致上下翻页时服务器标题及「电影/剧集」子标题被顶部裁切遮挡的问题；恢复完整 `24dp`/`20dp` 行上下留白消除聚焦放大时的顶部边框与光晕裁切；修复超时服「重试」按钮丢焦及左右越界、列表滚离首行后顶栏按向下键失效、切入首帧闪现空态，以及双端 16:9 续播卡缺少横图时启用竖版海报氛围兜底。
- **手机与平板端交互与布局修复**：修复剧集简介浮层层级被底板遮挡、演职员传记弹窗点透与横屏安全区、平板触控模式按返回退出设置页、横屏「谁在看」可滚网格与弹窗响应式适配、弹幕与面板输入法避让、详情/演职员页返回滚动位恢复、搜索返回防误重搜、触屏返回不抢拉列表滚动以及媒体库切换排序/筛选自动回顶；修复双端 `navigateToPlayer` / `playbackCompleted` 粘性事件重复触发问题。
- **发布校验、许可声明与开发文档完善**：加固 `verifySigner` / `normalizeCertSha256` 对带前缀（`SHA256:`、`Signer #1 certificate SHA-256 digest:`、`0x`）及 `keytool` 多行指纹的规范化解析并补齐缺失 `RELEASE_CERT_SHA256` 时的 CI 明确报错提示；同步清理移动端开源许可声明中的 TV 专属组件说明、双端死分支与历史迁移草稿文档，并在 `docs/development.md` 固化双端分开开发与公用模块同步更新规范。

## [0.1.10] - 2026-12-27

### 新增与增强

- **杜比视界 Profile 7 两级自动降级**：默认「原生直出」模式在设备无法硬解 P7（含 P7.6）时，自动通过 `libdovi` 实时剥离增强层并改写 RPU 降级为 P8.1，若仍不兼容再安全回退至标准 HDR10 基础层（保留「原生直出 / P7 转 P8.1 / P7 转 HDR10」三档手动切换）；同时严格保护无 HDR10 基础层的 Profile 5，不支持时安全停播并提示切换版本，避免绿紫偏色。
- **TV 端 IEC61937 音频源码直通加固与双端收敛**：加固 IEC61937 路由守卫、非安全输出设备实时拦截静音、播放头单调进度追踪、跨 Seek 复用与异步释放可靠性；移动端自动隐藏 IEC 直通设置并在 `mobile` 构建变体中排除 `libcineark_spdif.so`。
- **播放器播控、自适应布局与回归测试补齐**：按播放会话身份隔离 TV 延迟快进预览与移动端拖拽进度条，收窄平板/手机窄窗表单与二维码登录/加线路并发安全，补齐杜比视界、IEC61937、播控快进与 TMDB 校验的单元测试及仪器回归测试。
- **播放与多账户底层可靠性升级**：引入独立本地账户键与 `auth.db` v4→v5 迁移（分离 `physical_server_id` 与本地账户键），支持原子事务账户移除与跨重启残留清理；新增应用级持久化播放进度/已看/取消续播补报队列（`PlaybackProgressSync` + `playback_state.db` v3→v4 + 恢复联网自动补报 + `resetResume` 失败补偿）；强制原片直连 DirectPlay 并阻断跨源认证及 302 重定向凭据泄漏。
- **播放分级恢复、剧集任务隔离与预取首段复用**：播放失败按 HTTP 401 引导重登、403/404/410 刷新 `PlaybackInfo`、一次同源重试后自动升级重解析（保留播放进度、音字幕轨与倍速）；剧集切集按代次取消旧片头与弹幕后台任务；`MediaPrefetcher` 缓存经校验的 256 KiB 首段字节并由 `PrefetchedHeadDataSource` 零重下无缝续读。
- **多线路物理身份校验、自动容灾与单账号隔离**：切换/编辑/新增线路前无令牌探测 `/System/Info/Public` 核验物理服务器身份（拒绝跨服错切并在「服务器线路」浮层内直观报错）；首页与播放失败时按内网优先、延迟与熔断自动切换至健康备用线路并同步 UI 状态；新增「单账号隔离模式」开关（即时联动首页历史/收藏、左侧抽屉与搜索）；新增 `ActiveAccountStore` 独立持久化上次活跃账号（与置顶顺序解耦）。
- **缓存安全与清理加固**：首页快照新增 7 天硬过期；落盘前剥离 URL 中的 `api_key`/令牌凭据（Emby 同源读取时动态回填）；HTTP 401 自动清理失效首页缓存并透出重登提示；清除本地缓存前取消在途写回任务并返回结构化清理结果。
- **弹幕源与播放器界面优化**：支持弹弹play 官方 `AppId/AppSecret` 凭据配置、自定义弹幕根地址规范化、平台前缀剥离、空结果多候选回退与 429 短路，并在 OSD 展示弹幕状态提示；优化移动端竖屏/横屏触屏控制栏与底栏标签页自适应，TV/移动端按实际媒体能力自动隐藏无用 OSD 胶囊，并收敛刷新率匹配为仅 TV 端生效。

### 修复

- 修复播放器诊断日志可能记录播放地址和认证信息的问题。Logcat 和本地日志统一脱敏，保留错误码、异常类型及关键堆栈，省略异常原文。
- 修复杜比视界 P7 自动降级至 P8.1 后若触发音轨 FFmpeg 回退重建管线时丢失 P8.1 降级状态的问题，以及厂商 DV MIME 别名（`video/hevcdv`、`video/dv_hevc`）在配置与输入缓冲改写判断不一致的问题。
- 修复 IEC61937 切音频会话 ID、首帧冷启动停滞误判、API 33+ 双活跃输出漏检及同步释放时序引发的杂音或管线卡死风险。
- 修复播放器触屏手势 HUD 状态残留、同帧方向键+确认键提交快进丢失、设置页弹出输入法重置选中项、扫码加线路 `ServerSocket` 竞态泄漏及 TMDB 连通性校验并发覆盖问题。
- 修复播放链路因 `playSource` 兜底吞掉 `IOException` 导致备用线路容灾未触发及切换后 UI 状态未同步的问题。
- 修复单账号隔离模式切换后搜索页、左侧抽屉与个人书架未即时响应的问题。
- 修复线路身份校验拒绝切换时错误未在「服务器线路」浮层显示及关闭未清错的问题。
- 修复 `MediaPrefetcher` 对未知总长 HTTP 206 响应误缓存首段可能诱发 HTTP 416 的边界问题。

## [0.1.9] - 2026-12-25

### 新增与增强

- **服务器登录兼容与设备身份隔离加固**：新增独立于账号备份的每安装实例持久化 `DeviceId`（`DeviceIdentityStore`），补齐完整 `X-Emby-*` 客户端请求头；无协议公网域名智能优先尝试 HTTPS 并回退 HTTP；登录 POST 手动跟随 301/302/303/307/308 重定向并持久化落地地址（拒绝 HTTPS→HTTP 降级）；登录页新增「类型: 自动 / Emby / Jellyfin」手动切换，并在 401/403 时透出 Cloudflare/反代网关错误线索。
- **应用内更新限流与异常自动降级**：`GithubReleaseUpdater` 升级为结构化 `CheckResult`，主通道 `api.github.com` 遇到 403/429/5xx 或网络异常时自动切换 `releases/latest` 同源 HTTPS 跳转与 `SHA256SUMS.txt` 校验解析，拒绝跨主机及 HTTPS→HTTP 降级重定向，并区分限流、断网、校验缺失与无适配包提示。
- **左侧「服务器与媒体库」抽屉默认折叠**：每次打开抽屉时默认折叠媒体库列表，减少界面拥挤并支持按需展开。

### 修复

- 修复根容器 `focusProperties` 覆写子滚动容器与禁用导航栏 `canFocus` 导致的 TV 设置页无法左右切焦点、子页左键逃逸及详情页按一次硬件返回键吞键失焦问题；清理顶栏、登录页、媒体库、搜索栏等处的重复焦点节点与面板底壳抢焦问题。
- 修复左侧抽屉跨服进入媒体库、全屏 2:1 目录网格、搜索页、谁在看及添加账号页的 TV 焦点丢失，以及媒体库首帧闪现旧列表抢焦后失焦的问题；剧集收藏长按菜单去重「立即观看」并自动落焦首项。
- 修复 Emby 请求携带标准 `Authorization` 头与反代网关冲突、跨源 302 播放残留 `X-Emby-*` 客户端头、URL 规范化误裁纯 `emby`/`web` 主机名、公共探测被 403/200 HTML 干扰、错误体含 `404` 时误触发 401 备选协议重试以及扫码登录误裁密码首尾空格的问题。

## [0.1.8] - 2026-12-25

### 新增与增强

- **全局共享流媒体专用连接池与调度器**：`AppGraph` 新增流媒体专用 `Dispatcher`（单主机 6 并发 / 全局 16）与 `ConnectionPool`，彻底与 API / 海报 3 并发队列隔离，并在 `PlayerController`、`MediaPrefetcher` 预热与首页 Hero 预告片之间复用暖 TCP/TLS 连接，同时按会话精准追踪与取消请求，消除连接池与线程泄漏。
- **302 慢节点播放中途自动换边**：`SessionRedirectDataSource` 升级为 8 秒滑动活跃读窗口（不受暂停与满缓冲背压影响，也不被开播突发速率掩盖），在持续极低吞吐时自动驱逐慢 CDN 边缘节点、200ms 快速重连并从当前精确字节偏移无缝换边续传（小文件与低码率流豁免、单会话上限 2 次防循环）；正常 Seek 与探测关闭不再误删健康 302 缓存。
- **缓冲策略、堆保护与堆外预读加固**：精简 `LoadControl` 回看缓冲至 3–6 秒并为无码率 `.strm`/302 流预留更高自动缓冲预算，新增 4s/6s 紧急前向填充迟滞防止高码率 4K 饿死；`HeapGuardedLoadControl` 改为危急堆水位迟滞触发避免 ART 未 GC 垃圾误限速；`SingleStreamReadAheadDataSource` 支持真实 `OkHttp Call.cancel()` 毫秒解阻塞、低水位批量回填合并及 `pos=0` 探测期 2 MiB 封顶。
- **起播并发争抢治理与 `PlaybackInfo` 保护**：起播前立即取消在途 `prefetchJob`、`detailJob`、`homeJob` 与 `heroFocusJob`（退出播放自动恢复被中断的首页加载且不闪烁清空），按堆压力在后台按需清理 Coil 内存缓存，延后非关键选集/片头/弹幕加载不抢占首帧；起播链路 `PlaybackInfo` / `seasons` / `episodes` / `itemDetail` 豁免周边海报/首页退避并增加 `PlaybackInfo` 瞬时失败自动重试，同时隔离 Hero 预告片避免污染播放限流。

### 修复

- 修复 HUD 实时网速 `RealtimeBandwidthMeter` 在跨整秒边界与起播首秒偏低及 2.0–2.5s 提前归零问题，将堆外预读实时缓存时长计入前向缓冲并隔离下集预载归属，修正 MKV / `.strm` 视频轨缺失码率时误用纯音频码率导致缓冲时长虚高的问题。
- 为每个 `ExoPlayer` 实例分配独立 `DefaultBandwidthMeter`，避免直连流长时间暂停或背压污染全局带宽估计拖累后续 HLS 起播码率。
- 修复开播 0–1.5s 延后窗口内先关闭弹幕再重新开启时不触发初始弹幕加载的问题，并补齐跨线程码率可见性（`@Volatile`）。

## [0.1.7] - 2026-12-24

### 新增与增强

- **多服务器导航与左侧滑抽屉升级**：左上角精简为纯净账号名入口；TV 顶栏调整为「首页 / 历史 / 收藏」，移动端底栏调整为「首页 / 历史 / 收藏 / 搜索」；统一通过左侧滑抽屉切换服务器并直达各服 2:1 媒体库目录（支持最近打开置顶与全屏 2:1 媒体库目录网格）。
- **跨服务器「历史」与「收藏」页**：历史页仅聚合各服未看完续播内容，收藏页按服务器拆分为「电影 / 剧集」分区；均以当前服务器置顶、自动隐藏空在线服、保留超时/失败服并支持单服重试；行尾提供「全部」入口展开全屏多列网格，支持跨服移除续播与取消收藏。
- **详情页与搜索页多服务器提示与筛选**：跨服打开详情时在眉标只读追加来源服务器名称；多服务器搜索新增「跨服开/关」与服务器范围胶囊，全服搜索结果卡片左上角展示简洁来源服务器文字标签（单服或单范围模式自动隐藏）。
- **显示刷新率自动匹配**：新增「自动匹配视频帧率」（支持 23.976 / 24 / 25 / 50 / 60Hz 等标准影视帧率与旧版系统同分辨率模式兜底）及「切换黑屏延迟起播」设置，防止电视 HDMI 刷新率切换吞片头。
- **下一集无缝预加载与缓冲内存保护**：新增「下一集无缝预加载」与触发进度配置（80%–95%），复用共享内存预算实现集尾预缓冲秒开切集（ASS 字幕保守回退重载，信息浮层显示预载状态）；优化起播/恢复与低内存回看缓冲阈值，并加入 64MB 剩余 JVM 堆实时熔断保护。
- **账号头像配置精简**：移除内置 Emoji 头像选择器，预留后续第三方图标包扩展槽位。

### 修复

- 修复首页未完整展示服务器全部媒体库分区及遥控器下键无法到达末尾媒体库的问题，确保全量媒体库分区正常渲染且 TV / 移动端均能顺畅浏览到底。
- 修复从左抽屉跨服进入媒体库时后台首页预热与目录加载态竞争、跨服搜索切换范围残留旧结果及退出未重置范围的问题。
- 修复移出续播远端失败时未回滚乐观更新，以及连续修订触发重复全服刷新并冲掉异常服错误提示的问题。
- 修复 `PlayerController` 中 Media3 `UnstableApi` 注解缺失导致的 Lint 报错。

## [0.1.6] - 2026-12-24

### 新增与增强

- TV 和手机播放器支持按片名手动搜索弹幕、选择具体集数，以及在暂停时调整弹幕时间。
- 优化多服务器搜索、首页分区加载和快进预览缓存，减少等待与重复请求。

### 修复

- 关闭自动弹幕后，首次手动开启会加载当前视频的弹幕。手动换集后清除旧弹幕，延后显示时从设定时间开始渲染。
- 快速切换播放目标时，取消的请求不会再把错误写入新会话。跨服播放重试和切换版本沿用原播放服务器。
- 修复不同服务器的同 ID 条目互相影响收藏状态的问题。退出其他版本的播放后，恢复原详情页的服务器和选集。
- 搜索其他版本时跳过无法确认季号、集号的候选，避免误播。部分服务器搜索失败时保留已返回的结果并显示提示。
- 修复重新登录时线路选择丢失、媒体库类型筛选缓存混用和恢复空账号备份后的导航问题。
- 改进备份恢复失败时的回滚，清理过期更新安装包。

## [0.1.5] - 2026-12-23

### 新增与增强

- **Android 移动端双端适配与统一体验（`app.cineark.app`）**：新增 `mobile` 独立构建变体，提供触屏播放器手势与底栏、底部导航栏、自适应弹层及 Storage Access Framework（SAF）本地文档备份/恢复流程，并统一精简 TV 与移动端界面文案。
- **首页 Hero 预告片播放升级**：
  - `ExternalVideoProvider` 升级豆瓣 Rexxar v2 与 IMDb GraphQL 预告片查询，支持电影/剧集类型识别、正片预告优先排序、瞬态异常立即短路及 HTTP 200 HTML/错误体防护。
  - `HomeAndAccountCoordinator` 支持本地/直链、豆瓣与 IMDb 并发解析（先到先播、播放报错自动切换下一候选源，瞬态异常不污染 15 分钟负缓存）。
  - `DashboardHero` 引入 `hero_trailer_player_view.xml`（`TextureView` 版 `PlayerView`）并在上层 Backdrop 做平滑淡出，避免 Android TV 黑屏闪烁与 `alpha=0f` 绘制死锁。

### 架构与模块拆分

- **第一轮五大核心文件拆分（Phase 1–3）**：
  - `MainViewModel.kt`（3,592 → 503 行）收敛为门面与代次协调器，拆出 `MainUiState`、`MediaMatchingRules` 及 6 个专职 Coordinator（`LibraryBrowseCoordinator`、`AppMaintenanceCoordinator`、`CrossServerAndSearchCoordinator`、`HomeAndAccountCoordinator`、`DetailsNavigationCoordinator`、`PlaybackSessionCoordinator`）。
  - 同步完成 `SettingsScreenV2`、`MediaDetailsScreen`、`DashboardScreen`、`PlayerScreen` 的无状态模型与子区块拆分。
- **第二轮详情与首页深度拆分（A1–A3 / B1–B3）**：
  - `DetailsNavigationCoordinator.kt`（1,101 → 660 行）拆出 `DetailsSnapshotStack`、`DetailsEpisodeLoader`、`DetailsActionHandler` 并补齐单测。
  - `DashboardScreen.kt`（1,242 → 770 行）拆出 `DashboardSections`、`DashboardFavoritesList`、`DashboardHomeList` 及双端回归测试。

### 性能优化与修复

- **全局限流退避与低并发调度**：
  - 新增共享拦截器 `RequestBackoff`，统一遵守 `Retry-After`（429 与 502/503/504，含秒数与 HTTP-date 解析及 15 分钟上限）、按凭据隔离 401/403 退避（提取 `X-Emby-Token`、`api_key`、`Authorization`/`X-Emby-Authorization` 中的 `Token` 与 `Bearer`，放行无 Token 登录请求），在播视频流自动移除退避拦截器避免中断播放。
  - `AppGraph` 将单主机并发收紧为 API 3 路 + 图片 2 路（共享连接池与退避状态，合计峰值由 8 降至 5）；复用 Jellyfin HTTP 客户端并改善局域网多服务器发现。
  - 统一海报 400/640 分档宽度，焦点取色严格禁止联网下载，并收敛 Jellyfin URL 不再拼接 `api_key`、Emby `api_key` 统一 URL 编码。
- **请求合并、缓存一致性与负缓存防污染**：
  - 引入 `CoalescingTtlCache` 实现详情、季/集、目录、收藏、相似推荐、本地预告片与媒体片段的短周期缓存及并发去重；缓存 `similarItemsWithFallback` 完整兜底链路；Jellyfin `MediaSegments` 缓存键纳入 `durationMs` 修复片尾时长缓存失效问题，并缓存服务端能力探测结果。
  - 统一区分权威空结果与瞬态异常/HTTP 200 HTML/错误 JSON：`LibraryItemParser`、弹幕仓库（v2/v3 及评论接口）、四大外部片头源（TheIntroDB / AniSkip / Seekr / TheOtherDB）与外部预告片在 429/5xx/401/403/超载或错误页响应时立即短路且不污染负缓存，异常时保留已有首页、继续观看与磁盘缓存。
  - 首页快照按 `accountScope` 校验并启用 3 分钟软 TTL（冷启动与切号返回仅刷新 `/Resume`）；账号资料同步 10 分钟冷却持久化落盘；收藏、已看与停播上报通过 `libraryRevisions` 联动失效并自动刷新媒体库筛选及首页栏目状态。
  - 弹幕强制刷新或权威确认空结果时自动清理旧磁盘缓存，避免旧弹幕复活；BIF 404/405/410 跨会话负缓存 30 分钟。
- **缩略图预览与播放进度上报节流**：
  - 快进缩略图新增 150ms 预览防抖、同瓦片 350ms 取消宽限窗口及 404 15 分钟冷却，避免遥控器连续快进重复下载同一瓦片。
  - 播放进度周期心跳调整为 20 秒且暂停态禁发；连续快进与弱网瞬时缓冲均加入 1.5 秒防抖；新增 `PauseReportFilter` 合并暂停、失焦与退后台 `onStop()` 重复上报；本地播放进度改为 `SerializedProgressPersister` 串行 FIFO 落盘。
- **TV 聚焦胶囊裁切与首页横向焦点逸出修复**：
  - 为详情页与播放页分季/分段胶囊 `LazyRow`、播控栏操作胶囊 `LazyRow` 补齐缩放留白 `contentPadding` 及聚焦 `zIndex`，并为 Bento 滚动列表补充垂直留白，修复选中放大后首尾圆角与边缘被裁切溢出的问题。
  - 将 `DashboardTopBar` 的 `canFocus` 下沉至 `focusGroup` 入组门禁与全部顶栏子按钮并同步校验 `firstVisibleItemScrollOffset < 120`，同时为 `ArkMediaBookshelfRow`、Hero 缩略图条、媒体库目录网格与选集剧照行首尾卡片增加横向边界按键拦截，彻底修复首页「继续观看」等短行按右键跳入顶栏「搜索 / 设置」的问题。

## [0.1.4] - 2026-12-20

### 修复

- **剧集完播与中断续播进度回传修复**：
  - `EmbyClient.playSource` 提取并透传 `PlaySessionId`，补齐 `MediaSourceId`、`EventName`（`TimeUpdate`/`Pause`）、`Failed: false`、`api_key` 及 Jellyfin `Authorization` 请求头（含 `Version`）；主上报接口失败时自动回退无状态 `/Users/{uid}/PlayingItems/{id}` 接口。
  - 引入独立 `playbackReportScope` 与互斥锁严格串行上报，避免退出或切集取消最终 `Stopped` 包或并发乱序覆盖；暂停/恢复、快进/快退跳转、失焦与退后台 `onStop()` 即时补报进度。
  - 完播（`STATE_ENDED` 或 ≥90%）先上报停止并补调 `setPlayed(true)`，自动刷新首页「继续观看」与当前剧集选集列表；预取源新增 `consumeSource` 防止复用过期 `PlaySessionId`。
  - 修复 `mergeLibraryItemPreservingExisting` 与 `resolveResumePositionMs`，不再用旧续播进度复活已看剧集。
- **弹幕滚屏速度与消失时机修复**：新增自适应物理滚动模式，字号与速度随实际画布宽高自动缩放，存活时长严格按 `(canvasWidth + textWidth) / itemSpeed` 计算（完整滑出左边界后才回收），并补齐 CJK 字符宽度估算防重叠分轨、顶部/底部居中及 4K/切集画布尺寸同步。
- **详情页纵向滚动裁切与回翻不显示集数栏修复**：新增非对称前后安全留白（顶部 `96.dp` / 底部 `112.dp`），向下翻看「更多类似的」完整显示片名与年份，从「演职员」回翻选集一步完整露出顶部集数与分段栏。

### 变更

- **弹幕源合规收敛**：移除 B 站、腾讯视频、爱奇艺等非授权第三方站点抓取源，仅保留弹弹play 开放平台 API、自定义弹弹兼容服务与本地/外挂 XML 弹幕（默认 `"弹弹play,仅本地"`），并自动清洗迁移历史设置值。

## [0.1.3] - 2026-12-20

### 新增与增强

- **多源公开弹幕匹配增强**：B 站公开弹幕接入真实 `buvid3`/`buvid4` 与 WBI 签名检索（防 412/-352）、GZIP/deflate 解压、预告过滤及 `list.so` 兜底；新增免鉴权腾讯视频与爱奇艺公开弹幕兜底及多季检索匹配。
- **首页每日推荐榜单来源标签**：在每日推荐分类标题旁展示数据来源小字标注。
- **详情页音视频规格完整显示与联动**：规格胶囊始终完整展示，切换版本或音轨后自动同步更新。

### 修复与性能优化

- **跳过片头/片尾交互优化**：胶囊文案精简为「跳过片头」「跳过片尾」，可跳过时自动将遥控器焦点移至按钮，并修复离开片段后的状态重置。
- **修复剧集收藏提示误触发**：解决进入剧集详情页时误弹「已添加到收藏」提示的问题。
- **全应用 TV 界面渲染深度优化**：
  - 消除全代码库组合期 `by animate*AsState` 60fps 逐帧重组与布局期 `.scale()` 缩放，统一迁移至 GPU `graphicsLayer` 与绘制期 `drawBehind` 环境光晕；
  - 修复设置预览页 `PosterCardPreview` 无限呼吸动画导致 60fps 连续重组与画笔分配的问题，改为按开关门控并在绘制期读取；
  - 全面静态化高频页面（`AccountMenuOverlay`、`DashboardScreen`、`PlayerScreen`、`PlayerBentoOsdPanel`、`MediaDetailsScreen`、`EpisodePickerComponents`、`LibraryScreen`、`PersonDetailsScreen`、`WhoIsWatchingScreen`、`SearchScreen`、`SettingsScreenV2`、`SettingsPreviewPane`、`SettingsControls`、`AddAccountScreen`、`BackupQrOverlay`、`TvFocus`）中的圆角形状、渐变画笔与阴影对象，移除 TV 端无用的 Material 涟漪分配，并补齐头像与剧照的按需降采样。

## [0.1.2] - 2026-12-20

### 新增

- **快进缩略图预览**：新增 `SeekThumbnailProvider` 与播放器预览卡片，支持 Jellyfin `Trickplay` 雪碧图、Emby `.bif` 索引与章节缩略图三级回退。
- **免鉴权 B 站公开弹幕源与弹弹play v2 协议**：新增 B 站番剧/影视 XML 弹幕（含 raw deflate 解压）及标准弹弹play v2（含签名头与自建 `danmu_api` 兼容），解决旧版 `/api/v3` 404 与官方 `/api/v2` 403 导致无法命中弹幕的问题。
- **搜索页实时防抖输入即搜**：输入 320ms 自动增量搜索，不收起输入法、不抢焦点且保留上一帧结果防闪烁。
- **首页影视榜单卡片版式自定义**：支持智能混排、横竖交替、全部横版、全部竖版及单榜覆盖配置。

### 修复与优化

- **长按确定键松手误确认与文案统一**：新增 `TvLongPressKeyGuard` 在 `MainActivity.dispatchKeyEvent` 吞掉长按弹窗后的残余连发 `KeyDown` 与松手 `KeyUp`，并将全应用可见提示中的「OK」统一为「确定」。
- **豆瓣评分精确匹配**：新增 `ProviderIds.Douban` 与 IMDb `tt` 编号直查豆瓣（单集详情优先继承父剧集整剧 ID），强化标题硬门槛、年份/评价人数权重与缓存版本升级（`meta_v3`），彻底避免错配低分片。
- **快进确认等待新增 1 秒档位并设为默认**：设置档位更新为 `即时 / 1 秒 / 3 秒 / 5 秒 / 8 秒`，每档按精确秒数执行。

## [0.1.1] - 2026-12-20

### 新增

- **GitHub Releases 自动更新通道**：接入 `CineArkApp/CineArk` Releases API，支持语义化版本比较、`arm64-v8a` / `armeabi-v7a` 按 ABI 选包、下载流式进度与 `SHA256SUMS.txt` 校验，并在「数据与关于 -> 应用更新与关于」新增「启动自动检查更新」开关。
- **Emby / Jellyfin 全量媒体库目录接线**：首页新增「媒体库」目录网格并支持进入媒体库后顶部横向切换服务器返回的全部媒体库目录（含非标准影视目录的直属子项兼容浏览）。
- **详情页「更多类似的」兜底推荐**：在服务器 `/Similar` 接口返回为空时按同类型/同流派自动补充推荐，并修复剧集播放项按 `seriesId` 查询及跨服务器跳转。

### 修复与优化

- **播放结束自动返回详情页**：单集/影片播放完成（或无下一集）时自动退出播放器并回到对应详情页，同时本地同步已看状态。
- **播放器「更多设置」与弹幕栏焦点切换**：修复倍速与弹幕紧凑项吞掉左右键导致无法切到「画幅」等问题，修复最小值边界越界 Bug。
- **详情页演职员与「更多类似的」排版间距**：收紧行间距与标题留白，确保 540dp TV 视口下影片名称与年份完整可见。
- **首页上下移动焦点流畅度**：优化焦点弹簧刚度、`graphicsLayer` 延迟读取、背景氛围流式更新与抢占式纵向焦点切换。
- **详情页 / 选集 / 演职员卡片焦点左对齐**：默认与首页一致采用左侧固定对齐（继续受「关闭焦点左对齐固定」实验项控制）。

## [0.1.0] - 2026-12-20

### 新增

- **Android TV 原生播放器基线（`app.cineark.tv`）**
  - 原生对接 Jellyfin 与 Emby 双媒体服务器，支持局域网发现、多账号切换与多线路备用地址。
  - 基于 AndroidX Media3 / ExoPlayer `1.9.3`、`org.jellyfin.media3:media3-ffmpeg-decoder`（GPL-3.0）音频软解及 `ass-media` / `libass` 原生 ASS/SSA 特效字幕渲染（支持外置字体目录 `Android/data/app.cineark.tv/files/fonts/`）。
  - 支持多源弹幕聚合、多源片头/片尾跳过（含本地按季记忆）、详情页多版本策略及多语言元数据补充。
  - 支持局域网手机扫码添加账号、配置线路与备份/恢复（`cineark.backup`）。
- **CineArk 琥珀金主题与 Ark Dock 导航**
  - 统一清理播放器与设置中心硬编码颜色至 `CineArkTheme` / `TvFocus` 语义色板。
  - 完成首页 Ark Dock 导航栏、卡片样式与详情页关闭弹层后的焦点恢复。
- **设置中心「开源许可与声明」子页**
  - 在「数据与关于 -> 应用更新与关于」中新增开源许可入口，展示 GPL-3.0 与 `assets/licenses/THIRD_PARTY_NOTICES.txt` 完整声明，支持遥控器 D-Pad 滚动阅读并返回恢复焦点。
- **GitHub Actions CI / Release 与社区文档**
  - 新增 `.github/workflows/ci.yml`（单元测试与 Debug APK 构建归档）与 `.github/workflows/release.yml`（`v*` 标签按 `arm64-v8a` / `armeabi-v7a` 分 ABI 签名构建、SHA256 校验与发布）。
  - 新增 `CONTRIBUTING.md`、`SECURITY.md`、Issue / PR 模板并完善 `README.md`。

### 变更

- **外部数据源默认值收敛为合规策略**
  - 评分来源默认启用：`TMDB`、`Bangumi`、`媒体库`（`豆瓣`、`IMDb`、`烂番茄` 仍保留在设置中供用户按需开启）。
  - 片头片尾时间轴来源默认启用：`本地手动`、`服务器标记`、`内嵌章节`、`TheIntroDB`、`AniSkip`（`TheOtherDB`、`Seekr` 仍保留供按需开启）。
  - 首页影视榜单（`homeRankings`）默认改为关闭，并在设置页标注开启后会请求 TMDB / 豆瓣公开接口。
