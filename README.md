<p align="center">
  <img src="docs/branding/cineark_logo.svg" width="96" height="96" alt="CineArk Logo" />
</p>

<h1 align="center">CineArk（影舟）</h1>

<p align="center">
  面向 Android TV 的开源 Jellyfin / Emby 媒体播放器（Kotlin · Jetpack Compose · Media3 · GPL-3.0）
</p>

## 特性

- **双服务支持**：原生对接 Jellyfin 与 Emby 服务器，支持局域网自动发现、多账号切换、多线路备用地址。
- **电视遥控优先**：专为 D-Pad 方向键与焦点导航设计的界面、卡片缩放动效与环境光晕。
- **强力播放栈**：
  - AndroidX Media3 / ExoPlayer（`1.9.3`）核心播放器。
  - `org.jellyfin.media3:media3-ffmpeg-decoder` 软件音频解码（AC3 / E-AC3 / DTS / TrueHD / FLAC / Opus / ALAC 等）。
  - `ass-media` / `libass` 原生 ASS / SSA 特效字幕渲染（支持外置字体目录 `Android/data/app.cineark.tv/files/fonts/`）。
- **观影增强**：
  - 多源弹幕聚合与时间轴渲染。
  - 多源片头 / 片尾跳过（服务端标记、章节、ASS 歌词区间、TheIntroDB、AniSkip、TheOtherDB、Seekr 及本地按季记忆）。
  - TMDB / Bangumi 等元数据补充。
- **局域网扫码工具**：手机扫码添加账号、配置线路、导出/恢复 `.json` 或 `.gz` 备份（`cineark.backup` 格式）。

## 构建与测试

环境要求：JDK 17、Android SDK Platform 35、Build Tools 35.0.0。

```powershell
# 运行单元测试并构建 Release APK
.\gradlew.bat :app:testDebugUnitTest :app:assembleRelease
```

### 可选配置

- **TMDB API Key**：可在应用内设置填写，或在构建时通过 `local.properties`（`tmdb.api.key=...`）或环境变量 `TMDB_API_KEY` 注入。
- **Release 签名**：默认未配置正式签名时回退为本地 debug 签名；发布正式包请在根目录创建被忽略的 `keystore.properties`（包含 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`），或通过对应环境变量传入。

## 开源协议

本项目采用 **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** 许可协议。

第三方组件与开源许可说明见 [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md)。
