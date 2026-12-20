# 更新日志（Changelog）

本项目遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 规范，并采用语义化版本号。

## [Unreleased]

- 持续完善实机 Android TV 遥控器体验、外部字幕兼容与社区文档。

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
  - 新增 `.github/workflows/ci.yml`（单元测试与 Debug APK 构建归档）与 `.github/workflows/release.yml`（`v*` 标签签名构建、SHA256 校验与发布）。
  - 新增 `CONTRIBUTING.md`、`SECURITY.md`、Issue / PR 模板并完善 `README.md`。

### 变更

- **外部数据源默认值收敛为合规策略**
  - 评分来源默认启用：`TMDB`、`Bangumi`、`媒体库`（`豆瓣`、`IMDb`、`烂番茄` 仍保留在设置中供用户按需开启）。
  - 片头片尾时间轴来源默认启用：`本地手动`、`服务器标记`、`内嵌章节`、`TheIntroDB`、`AniSkip`（`TheOtherDB`、`Seekr` 仍保留供按需开启）。
  - 首页影视榜单（`homeRankings`）默认改为关闭，并在设置页标注开启后会请求 TMDB / 豆瓣公开接口。
- **清理遗留配置**：移除已废弃的 `useGiteeUpdate` / `K_GITEE_UPDATE` 设置项。
