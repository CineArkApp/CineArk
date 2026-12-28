# CineArk FFmpeg `spdif` Muxer (IEC61937)

本模块提供极简 LGPL-2.1+ FFmpeg `spdif` 复用器的 JNI 封装（`libcineark_spdif.so`），用于将
AC-3 / E-AC-3 (DD+/Atmos) / DTS / DTS-HD (MA/HRA/DTS:X) / TrueHD (MAT 2.0) 封装为
Android `AudioFormat.ENCODING_IEC61937` 所需的 16-bit Little-Endian 突发流。

## 关键特性

- 仅启用 `--enable-muxer=spdif`（纯帧封装与字节序排列，无需汇编加速），体积极小且遵循 LGPL-2.1+。
- 静态链接 `libavformat.a`、`libavcodec.a`、`libavutil.a` 并通过 `-Wl,--exclude-libs,ALL` 隐藏符号，
  避免与 `org.jellyfin.media3:media3-ffmpeg-decoder` 自带的 `libffmpegJNI.so` 发生符号冲突。
- 支持 Android 15 16KB 页对齐（`-Wl,-z,max-page-size=16384`）。
- 对 DTS-HD 自动传递 `dtshd_rate=768000` 与 `dtshd_fallback_time=-1`，防止 FFmpeg 默认值 `0` 将无损轨剥离为 DTS Core。
- 使用自定义内存 `AVIOContext`，零文件 I/O。
- 若 APK 尚未打包 `libcineark_spdif.so`，Kotlin 层 `SpdifMuxer.isNativeAvailable` 会安全捕获
  `UnsatisfiedLinkError` 并自动降级至系统直通 / FFmpeg PCM 软解，不影响构建与播放稳定性。

## 构建方式

### 方式一：GitHub Actions 一键构建（推荐）

运行仓库工作流 `.github/workflows/build-ffmpeg-spdif.yml`（`workflow_dispatch`），
下载 Artifact 并解压到 `app-tv/src/main/jniLibs/`。

### 方式二：Linux / WSL / macOS 本地构建

```bash
export ANDROID_NDK_HOME=/path/to/android-ndk-r27c
ABIS="arm64-v8a armeabi-v7a x86_64" bash native/ffmpeg-spdif/build_ffmpeg_spdif.sh
```

产出的 `.so` 文件会自动写入 `app-tv/src/main/jniLibs/<abi>/libcineark_spdif.so`。

## 与 Kotlin 层对接

JNI 导出函数严格对应 `app.cineark.tv.feature.player.audio.SpdifMuxer`：

- `nativeCreate(codecId, sampleRate, channelCount, dtshdRate): Long`
- `nativeWritePacket(handle, input, offset, length): ByteArray?`
- `nativeReset(handle): Boolean`
- `nativeDestroy(handle): Unit`
