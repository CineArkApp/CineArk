# Third-Party Licenses

CineArk is licensed under the **GNU General Public License v3.0 (GPL-3.0)** (see [LICENSE](LICENSE)).

The application links against the following open-source libraries via Maven Central / Google Maven / JitPack:

| Library / Artifact | License | Source / Notes |
| --- | --- | --- |
| `org.jellyfin.media3:media3-ffmpeg-decoder` | **GPL-3.0** | [jellyfin/jellyfin-androidx-media](https://github.com/jellyfin/jellyfin-androidx-media) — software audio decoding (AC3/E-AC3/DTS/TrueHD/FLAC/Opus/ALAC etc.) |
| FFmpeg `libavformat`/`libavcodec`/`libavutil` (`spdif` muxer) | **LGPL-2.1+** | [FFmpeg/FFmpeg](https://ffmpeg.org/) — static-linked minimal IEC61937 `spdif` muxer (`libcineark_spdif.so`, see `native/ffmpeg-spdif/`) |
| `io.github.peerless2012:ass-media`, `ass-kt` | MIT / ISC / LGPL-2.1+ | [peerless2012/ass-media](https://github.com/peerless2012/ass-media) — bundles `libass` (ISC), FreeType (FTL/GPLv2), FriBidi (LGPL-2.1+), HarfBuzz (MIT), Fontconfig (MIT) |
| `libdovi_android.so` (vendored from `suyash192/ExoplayerHdrUtils` v0.4.1 / `quietvoid/dolby_vision` 3.3) | MIT | [suyash192/ExoplayerHdrUtils](https://github.com/suyash192/ExoplayerHdrUtils) & [quietvoid/dovi_tool](https://github.com/quietvoid/dovi_tool) — prebuilt Dolby Vision RPU parser & Profile 7 → 8.1 converter vendored in `core/src/main/jniLibs/` |
| `androidx.media3:*` | Apache-2.0 | [androidx/media](https://github.com/androidx/media) — ExoPlayer playback engine & UI |
| `androidx.compose.*`, `androidx.core:*`, `androidx.lifecycle:*`, `androidx.activity:*`, `androidx.room:*`, `androidx.startup:*`, `androidx.profileinstaller:*` | Apache-2.0 | Android Jetpack libraries |
| `org.jetbrains.kotlin:*`, `kotlinx-coroutines-android`, `kotlinx-serialization-json` | Apache-2.0 | JetBrains Kotlin ecosystem |
| `com.squareup.okhttp3:okhttp` | Apache-2.0 | [square/okhttp](https://github.com/square/okhttp) |
| `io.coil-kt.coil3:coil-compose`, `coil-network-okhttp` | Apache-2.0 | [coil-kt/coil](https://github.com/coil-kt/coil) |
| `com.google.zxing:core` | Apache-2.0 | [zxing/zxing](https://github.com/zxing/zxing) — QR code generation |
| `com.android.tools:desugar_jdk_libs` | GPL-2.0 with Classpath Exception | [google/desugar_jdk_libs](https://github.com/google/desugar_jdk_libs) — Android core library desugaring |
| `junit:junit` (test only) | EPL-1.0 | [junit-team/junit4](https://github.com/junit-team/junit4) |

> **Trademarks**: Jellyfin, Emby, TMDB, Bangumi, and other third-party names mentioned in this project belong to their respective owners and are used solely to describe API interoperability.
