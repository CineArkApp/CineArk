# 参与贡献（Contributing to CineArk）

感谢你关注并考虑为 **CineArk（影舟）** 贡献代码、文档或问题反馈！

## 开发环境

- **JDK**: 17（推荐 Eclipse Temurin 17）
- **Android SDK**: Platform 36、`buildToolsVersion = 35.0.0`
- **Gradle**: 使用仓库自带 `./gradlew`（Gradle 8.13）
- **推荐 IDE**: Android Studio Ladybug 或更新版本

## 常用构建与测试命令

请先阅读[开发手册](docs/development.md)和[测试矩阵](docs/testing-and-release.md)。两端页面、设置和设备能力分别归属 `app-tv` 与 `app-mobile`。公共业务和引擎改动需要验证两端。

Linux / macOS:

```bash
chmod +x gradlew
./gradlew testDebugUnitTest :app-tv:assembleDebug :app-mobile:assembleDebug
```

Windows PowerShell:

```powershell
.\gradlew.bat testDebugUnitTest :app-tv:assembleDebug :app-mobile:assembleDebug
```

## 代码与设计规范

1. **按端验证交互**
   - 手机和平板验证触控、长按、横竖屏、外接键盘和系统返回。
   - TV 新增交互控件与弹层必须支持 D-Pad 上/下/左/右导航及 `OK` / `Back` 按键。
   - 关闭弹层或从设置子页返回时，需确保焦点准确恢复到原入口控件。
2. **统一语义色板**
   - 界面配色统一使用 `CineArkTheme`、`CineArkPalette`、`TvFocus` 或 `SettingsDeckPalette` 语义令牌，避免在业务 UI 中新增硬编码 `Color(0x...)` 色值。
3. **外部数据源合规原则**
   - 新增非官方/可选第三方外部接口默认应保持**关闭（opt-in）**，并在设置项中清晰标注其数据来源与用途。
   - 涉及敏感凭据或 Token 的功能（如 TMDB API Key、服务器访问令牌）不得写入仓库代码或日志。
4. **提交与 PR 规范**
   - 推荐采用 [Conventional Commits](https://www.conventionalcommits.org/)（如 `feat(player): ...`、`fix(details): ...`、`docs: ...`、`ci: ...`）。
   - 切勿提交 `local.properties`、`keystore.properties`、`*.jks`、`*.keystore`、`*.local.md` 等本地敏感文件。
   - 改动逻辑或默认行为时，请同步更新或补充对应的 JUnit 单元测试。

## 开源许可说明

CineArk 采用 **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** 协议发布。向本仓库提交 Pull Request 即表示你同意你的贡献以相同的 GPL-3.0 协议授权。

## 问题反馈

- Bug 报告请使用仓库的 **Bug Report** Issue 模板。
- 功能建议请使用 **Feature Request** Issue 模板。
- 安全漏洞请勿公开提交 Issue，请参阅 [SECURITY.md](SECURITY.md)。
