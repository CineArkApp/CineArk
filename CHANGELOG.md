# 更新日志（Changelog）

本项目遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 规范，并采用语义化版本号。

## [Unreleased]

- 持续完善实机 Android TV 遥控器体验、外部字幕兼容与社区文档。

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
