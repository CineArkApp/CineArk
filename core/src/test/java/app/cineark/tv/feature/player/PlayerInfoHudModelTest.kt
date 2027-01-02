package app.cineark.tv.feature.player

import androidx.media3.common.C
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.player.audio.ActiveAudioOutputPath
import app.cineark.tv.feature.player.audio.AudioOutputHudTone
import app.cineark.tv.feature.player.audio.AudioOutputRouteType
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import app.cineark.tv.feature.player.audio.resolveAudioOutputRouteType
import app.cineark.tv.feature.player.audio.resolveAudioTrackChannelCount
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.player.dv.DetectedDvElType
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerInfoHudModelTest {

    private fun PlayerInfoHudModel.rowText(label: String): String? =
        rows.firstOrNull { it.label == label }?.segments?.joinToString("") { it.text }

    private fun PlayerInfoHudModel.row(label: String): PlayerInfoHudRow? =
        rows.firstOrNull { it.label == label }

    @Test
    fun fullDolbyVisionRemuxProducesTenCleanRowsWithoutRemovedLegacyFields() {
        val version = MediaVersion(
            id = "v1",
            name = "4K Remux",
            container = "mkv",
            bitrate = 66_200_000L,
            sizeBytes = (58.4 * 1024 * 1024 * 1024).toLong(),
            videoCodec = "HEVC",
            videoRange = "Dolby Vision",
            dvProfile = "7.6",
            videoProfile = "Main 10",
            videoLevel = "5.1",
            videoBitDepth = 10,
            videoBitrate = 62_400_000L,
            videoColorSpace = "bt2020nc",
            fileName = "/media/movies/Dune.Part.Two.2024.2160p.UHD.BluRay.REMUX.mkv",
            audioTracks = listOf(
                MediaAudioTrack(
                    streamIndex = 1,
                    audioOrderIndex = 0,
                    language = "chi",
                    title = "国语 TrueHD Atmos 7.1",
                    codec = "TrueHD",
                    channels = 8,
                    sampleRate = 48_000,
                    bitrate = 3_800_000L,
                ),
            ),
        )
        val stats = PlayerMediaStats(
            videoWidth = 3840,
            videoHeight = 2160,
            videoCodec = "DV P7",
            videoFps = 23.976f,
            audioCodec = "TrueHD",
            audioChannels = 8,
            audioSampleRate = 48_000,
            audioLanguage = "中文",
            streamContainer = "mkv",
            directPlay = true,
            dvProfile = "7",
            videoBaseCodec = "HEVC",
            dvRuntimeState = DolbyVisionRuntimeState(
                configuredMode = DolbyVisionCompatMode.CONVERT_P81,
                activePath = ActiveDvOutputPath.CONVERTED_P81,
                sourceProfile = "7.6",
                elType = DetectedDvElType.FEL,
            ),
            videoBitDepth = 10,
            videoColorSpace = C.COLOR_SPACE_BT2020,
            videoColorTransfer = C.COLOR_TRANSFER_ST2084,
            videoColorRange = C.COLOR_RANGE_LIMITED,
            videoDecodeMode = VideoDecodeMode.HARDWARE,
            audioOutputState = AudioOutputRuntimeState(
                configuredMode = AudioOutputMode.IEC61937,
                activePath = ActiveAudioOutputPath.IEC61937_ACTIVE,
                carrierLabel = "HBR 192kHz 8ch",
            ),
            audioTrackSampleRate = 192_000,
            audioTrackChannels = 8,
        )

        val model = buildPlayerInfoHudModel(
            stats = stats,
            activeVersion = version,
            hasVersions = true,
            serverName = "家里 Emby",
            streamUrl = "https://nas.home.test/Videos/1/stream?api_key=secret-token",
            resolvedStreamUrl = "https://cdn.cloud115.test/file/abc?token=topsecret",
            droppedVideoFrames = 0,
            bufferedAheadMs = 32_500L,
            downloadBytesPerSec = (12.4 * 1024 * 1024).toLong(),
            isNextEpisodePreloaded = true,
            displayOutputInfo = PlayerDisplayOutputInfo(
                physicalWidth = 3840,
                physicalHeight = 2160,
                refreshRateHz = 24f,
                supportedHdrLabels = listOf("DV", "HDR10", "HLG"),
            ),
            selectedAudioTrackIndex = 0,
        )

        assertEquals(HudHeaderBadge("已转 P8.1", HudTextTone.INFO), model.headerBadge)
        assertEquals(
            listOf("视频", "色彩", "解码", "显示", "音频", "输出", "片源", "文件", "来源", "缓冲"),
            model.rows.map { it.label },
        )
        assertEquals("3840×2160 · DV P7.6→P8.1 (HEVC Main 10@L5.1) · 62.4 Mbps", model.rowText("视频"))
        assertEquals("杜比视界 · BT.2020 · PQ · 10-bit · Limited", model.rowText("色彩"))
        assertEquals("硬件解码 · 23.98 fps · 转 P8.1（已剥离 FEL）", model.rowText("解码"))
        assertEquals("3840×2160 · 24 Hz · 支持 DV/HDR10/HLG", model.rowText("显示"))
        assertEquals("中文 · TrueHD Atmos 7.1 · 48 kHz · 3.8 Mbps", model.rowText("音频"))
        assertEquals("IEC 源码直通 · HBR 192 kHz · 8ch", model.rowText("输出"))
        assertEquals("原画直连 · MKV · 58.4 GB · 总码率 66.2 Mbps", model.rowText("片源"))
        assertEquals("Dune.Part.Two.2024.2160p.UHD.BluRay.REMUX.mkv", model.rowText("文件"))
        assertEquals("家里 Emby · HTTPS · 302 直链 (cdn.cloud115.test)", model.rowText("来源"))
        assertEquals("已缓冲 32s · 12.4 MB/s · 下集就绪", model.rowText("缓冲"))

        val allText = model.rows.joinToString("\n") { it.label + ":" + it.segments.joinToString("") { s -> s.text } }
        assertFalse(allText.contains("片名"))
        assertFalse(allText.contains("字幕"))
        assertFalse(allText.contains("片头片尾"))
        assertFalse(allText.contains("弹幕"))
        assertFalse(allText.contains("倍速"))
        assertFalse(allText.contains("丢帧"))
        assertFalse(allText.contains("堆外预读"))
        assertFalse(allText.contains("ass-media"))
        assertFalse(allText.contains("secret-token"))
        assertFalse(allText.contains("topsecret"))
        assertFalse(allText.contains("c2."))
    }

    @Test
    fun droppedFramesAppearOnlyWhenPositiveAndSoftwareDecodeUsesWarningTone() {
        val baseStats = PlayerMediaStats(
            videoWidth = 1920,
            videoHeight = 1080,
            videoCodec = "HEVC",
            videoFps = 60f,
            videoDecodeMode = VideoDecodeMode.SOFTWARE,
            videoColorSpace = C.COLOR_SPACE_BT709,
            videoColorTransfer = C.COLOR_TRANSFER_SDR,
            videoBitDepth = 8,
            audioCodec = "AAC",
            audioChannels = 2,
            audioSampleRate = 48_000,
            audioBitrateBps = 192_000L,
            audioOutputState = AudioOutputRuntimeState(
                configuredMode = AudioOutputMode.SYSTEM,
                activePath = ActiveAudioOutputPath.FFMPEG_PCM,
            ),
            audioSpeedForcedPcm = true,
            audioTrackEncoding = C.ENCODING_PCM_16BIT,
            audioTrackSampleRate = 48_000,
            audioTrackChannels = 2,
            streamContainer = "strm",
            directPlay = false,
            transcodeReasons = listOf("ContainerBitrateExceedsLimit", "AudioCodecNotSupported"),
        )

        val zeroDrop = buildPlayerInfoHudModel(stats = baseStats, droppedVideoFrames = 0)
        assertEquals("软件解码 · 60 fps", zeroDrop.rowText("解码"))
        assertEquals(HudTextTone.WARNING, zeroDrop.row("解码")?.segments?.first()?.tone)
        assertEquals("SDR · BT.709 · 8-bit", zeroDrop.rowText("色彩"))
        assertEquals("AAC 2.0 · 48 kHz · 192 kbps", zeroDrop.rowText("音频"))
        assertEquals("软解 PCM · 16-bit 48 kHz · 2.0（倍速临时切换）", zeroDrop.rowText("输出"))
        assertEquals(HudTextTone.WARNING, zeroDrop.row("输出")?.segments?.first()?.tone)
        // STRM 容器不展示，转码原因自动中文化并标告警色
        assertEquals("转码播放（码率超限、音频编码不兼容）", zeroDrop.rowText("片源"))
        assertEquals(HudTextTone.WARNING, zeroDrop.row("片源")?.segments?.first()?.tone)

        val withDrops = buildPlayerInfoHudModel(stats = baseStats, droppedVideoFrames = 7)
        assertEquals("软件解码 · 60 fps · 丢帧 7", withDrops.rowText("解码"))
        val dropSeg = withDrops.row("解码")?.segments?.firstOrNull { it.text.contains("丢帧 7") }
        assertEquals(HudTextTone.WARNING, dropSeg?.tone)
    }

    @Test
    fun audioOutputDetailedFormatsChannelsForPassthroughPcmAndIecWithoutDuplication() {
        val passthrough = AudioOutputRuntimeState(
            configuredMode = AudioOutputMode.SYSTEM,
            activePath = ActiveAudioOutputPath.SYSTEM_PASSTHROUGH,
        )
        assertEquals(
            "系统输出 · 48 kHz · 7.1",
            passthrough.formatDetailedHudOutput(trackSampleRate = 48_000, trackChannels = 8),
        )
        assertFalse(passthrough.isDegraded())
        assertEquals(
            "HDMI ARC 输出 · 48 kHz · 7.1（可能转码）",
            passthrough.formatDetailedHudOutput(
                trackEncoding = C.ENCODING_DOLBY_TRUEHD,
                trackSampleRate = 48_000,
                trackChannels = 8,
                routeType = AudioOutputRouteType.HDMI_ARC,
            ),
        )
        assertEquals(
            AudioOutputHudTone.INFO,
            passthrough.resolveHudTone(
                trackEncoding = C.ENCODING_DOLBY_TRUEHD,
                routeType = AudioOutputRouteType.HDMI_ARC,
            ),
        )
        assertEquals(
            "HDMI eARC 输出 · 48 kHz · 7.1",
            passthrough.formatDetailedHudOutput(
                trackEncoding = C.ENCODING_DOLBY_TRUEHD,
                trackSampleRate = 48_000,
                trackChannels = 8,
                routeType = AudioOutputRouteType.HDMI_EARC,
            ),
        )
        assertEquals(
            "扬声器解码 · 48 kHz · 7.1",
            passthrough.formatDetailedHudOutput(
                trackEncoding = C.ENCODING_DOLBY_TRUEHD,
                trackSampleRate = 48_000,
                trackChannels = 8,
                routeType = AudioOutputRouteType.SPEAKER,
            ),
        )
        assertTrue(
            passthrough.isDegraded(
                trackEncoding = C.ENCODING_DOLBY_TRUEHD,
                routeType = AudioOutputRouteType.SPEAKER,
            ),
        )
        assertEquals(
            "光纤输出 · 48 kHz · 7.1（不支持无损）",
            passthrough.formatDetailedHudOutput(
                trackEncoding = C.ENCODING_DOLBY_TRUEHD,
                trackSampleRate = 48_000,
                trackChannels = 8,
                routeType = AudioOutputRouteType.SPDIF,
            ),
        )
        assertEquals(AudioOutputRouteType.HDMI_ARC, resolveAudioOutputRouteType(10))
        assertEquals(AudioOutputRouteType.HDMI_EARC, resolveAudioOutputRouteType(29))
        assertEquals(AudioOutputRouteType.SPDIF, resolveAudioOutputRouteType(6))
        assertEquals(AudioOutputRouteType.SPEAKER, resolveAudioOutputRouteType(2))

        val sysPcm = AudioOutputRuntimeState(
            configuredMode = AudioOutputMode.SYSTEM,
            activePath = ActiveAudioOutputPath.SYSTEM_PCM,
        )
        assertEquals(
            "系统 PCM · 24-bit 48 kHz · 5.1",
            sysPcm.formatDetailedHudOutput(
                trackEncoding = C.ENCODING_PCM_24BIT,
                trackSampleRate = 48_000,
                trackChannels = 6,
            ),
        )

        val iecWithCarrier = AudioOutputRuntimeState(
            configuredMode = AudioOutputMode.IEC61937,
            activePath = ActiveAudioOutputPath.IEC61937_ACTIVE,
            carrierLabel = "48kHz 2ch",
        )
        assertEquals(
            "IEC 源码直通 · 48 kHz · 2ch",
            iecWithCarrier.formatDetailedHudOutput(trackSampleRate = 48_000, trackChannels = 2),
        )

        val iecFallback = AudioOutputRuntimeState(
            configuredMode = AudioOutputMode.IEC61937,
            activePath = ActiveAudioOutputPath.SYSTEM_PASSTHROUGH,
            fallbackReason = "未打包 spdif 组件",
        )
        assertTrue(iecFallback.isDegraded())
        assertEquals(
            "HDMI ARC 输出 · 48 kHz · 5.1（未打包 spdif 组件）",
            iecFallback.formatDetailedHudOutput(
                trackEncoding = C.ENCODING_DOLBY_TRUEHD,
                trackSampleRate = 48_000,
                trackChannels = 6,
                routeType = AudioOutputRouteType.HDMI_ARC,
            ),
        )
    }

    @Test
    fun decoderClassifierAndChannelMaskAndRefreshRateHelpersWorkAccurately() {
        assertTrue(isSoftwareVideoDecoderName("c2.android.hevc.decoder"))
        assertTrue(isSoftwareVideoDecoderName("OMX.google.h264.decoder"))
        assertTrue(isSoftwareVideoDecoderName("c2.ffmpeg.av1.decoder"))
        assertFalse(isSoftwareVideoDecoderName("c2.amlogic.hevc.decoder.awesome"))
        assertFalse(isSoftwareVideoDecoderName("OMX.qcom.video.decoder.hevc"))

        assertEquals(0, resolveAudioTrackChannelCount(0))
        assertEquals(0, resolveAudioTrackChannelCount(1)) // CHANNEL_OUT_DEFAULT
        assertEquals(2, resolveAudioTrackChannelCount(0xC)) // CHANNEL_OUT_STEREO
        assertEquals(6, resolveAudioTrackChannelCount(0xFC)) // CHANNEL_OUT_5POINT1
        assertEquals(8, resolveAudioTrackChannelCount(0x18FC)) // CHANNEL_OUT_7POINT1_SURROUND

        assertEquals("24 Hz", formatRefreshRateLabel(24.0f))
        assertEquals("23.98 Hz", formatRefreshRateLabel(23.976f))
        assertEquals("60 Hz", formatRefreshRateLabel(60.0f))
        assertEquals("120 Hz", formatRefreshRateLabel(120.0f))
        assertEquals("", formatRefreshRateLabel(0f))
        assertNull(formatHudBitrate(0L))
        assertEquals("1.5 Mbps", formatHudBitrate(1_500_000L))
        assertEquals("640 kbps", formatHudBitrate(640_000L))
    }

    @Test
    fun hlgTransferDoesNotDuplicateHlgLabel() {
        val stats = PlayerMediaStats(
            videoWidth = 3840,
            videoHeight = 2160,
            videoCodec = "HEVC",
            videoColorSpace = C.COLOR_SPACE_BT2020,
            videoColorTransfer = C.COLOR_TRANSFER_HLG,
            videoBitDepth = 10,
            videoDecodeMode = VideoDecodeMode.HARDWARE,
        )
        val model = buildPlayerInfoHudModel(stats = stats)
        assertEquals("HLG · BT.2020 · 10-bit", model.rowText("色彩"))
    }

    @Test
    fun mismatchedLivePcmTrackNeverInheritsAtmosFromServerTrueHdMetadata() {
        val version = MediaVersion(
            id = "v1",
            name = "4K",
            videoCodec = "HEVC",
            videoProfile = "Main 10",
            videoLevel = "5.1",
            audioTracks = listOf(
                MediaAudioTrack(
                    streamIndex = 1,
                    audioOrderIndex = 0,
                    language = "eng",
                    title = "English TrueHD Atmos 7.1",
                    codec = "TrueHD",
                    channels = 8,
                    sampleRate = 48_000,
                    bitrate = 3_800_000L,
                ),
            ),
        )
        val livePcmStats = PlayerMediaStats(
            videoWidth = 0,
            videoHeight = 0,
            videoCodec = null,
            audioCodec = "PCM",
            audioChannels = 1,
            audioSampleRate = 8_000,
            audioBitrateBps = 128_000L,
        )
        val model = buildPlayerInfoHudModel(
            stats = livePcmStats,
            activeVersion = version,
            hasVersions = true,
            selectedAudioTrackIndex = 0,
        )
        assertEquals("读取中… · HEVC Main 10@L5.1", model.rowText("视频"))
        assertEquals("PCM 单声道 · 8 kHz · 128 kbps", model.rowText("音频"))
        assertFalse(model.rowText("音频").orEmpty().contains("Atmos"))
    }

    @Test
    fun mkvFallbackUsesServerFrameRateAndPreservesPqTransferCurveAndSeparateStreamBitrates() {
        val version = MediaVersion(
            id = "v-mkv",
            name = "4K Remux",
            container = "mkv",
            bitrate = 76_000_000L,
            sizeBytes = (54.78 * 1024 * 1024 * 1024).toLong(),
            videoCodec = "HEVC",
            videoRange = "DV+HDR10",
            dvProfile = "8.1",
            videoFrameRate = 23.976f,
            videoProfile = "Main 10",
            videoLevel = "L5.1",
            videoBitDepth = 10,
            videoBitrate = 68_400_000L,
            videoColorSpace = "BT.2020 · PQ",
            fileName = "冰雪奇缘2 (2019) - 2160p - HEVC - TrueHD 7.1.mkv",
            audioTracks = listOf(
                MediaAudioTrack(
                    streamIndex = 1,
                    audioOrderIndex = 0,
                    language = "eng",
                    title = "English TrueHD 7.1",
                    codec = "TrueHD",
                    channels = 8,
                    sampleRate = 48_000,
                    bitrate = 4_200_000L,
                ),
            ),
        )
        // 模拟 MKV 容器下 ExoPlayer currentTracks 未提供帧率、色彩传输曲线与音轨码率
        val stats = PlayerMediaStats(
            videoWidth = 3840,
            videoHeight = 2160,
            videoCodec = "DV P8",
            videoFps = 0f,
            audioCodec = "TrueHD",
            audioChannels = 8,
            audioSampleRate = 48_000,
            audioLanguage = "英语",
            streamContainer = "mkv",
            directPlay = true,
            dvProfile = "8",
            videoBaseCodec = "HEVC",
            videoDecodeMode = VideoDecodeMode.HARDWARE,
        )
        val model = buildPlayerInfoHudModel(
            stats = stats,
            activeVersion = version,
            hasVersions = true,
            selectedAudioTrackIndex = 0,
        )
        assertEquals("3840×2160 · DV P8.1 (HEVC Main 10@L5.1) · 68.4 Mbps", model.rowText("视频"))
        assertEquals("杜比视界 · BT.2020 · PQ · 10-bit", model.rowText("色彩"))
        assertEquals("硬件解码 · 23.98 fps", model.rowText("解码"))
        assertEquals("英语 · TrueHD 7.1 · 48 kHz · 4.2 Mbps", model.rowText("音频"))
        assertEquals("原画直连 · MKV · 54.78 GB · 总码率 76.0 Mbps", model.rowText("片源"))
    }

    @Test
    fun displayPhysicalSizePrefersCompatHardwareSizeForSingleResolutionTvAndRespectsMultiModeBoxesAndRotation() {
        // TCL MT5879 Android TV 11：supportedModes 仅 1920x1080，vendor.display-size = 3840x2160
        assertEquals(
            3840 to 2160,
            resolveEffectiveDisplayPhysicalSize(
                modeWidth = 1920,
                modeHeight = 1080,
                hasMultipleDistinctModeResolutions = false,
                compatWidth = 3840,
                compatHeight = 2160,
                rotation = android.view.Surface.ROTATION_0,
            ),
        )
        // 支持多分辨率 HDMI 切换的盒子当前切到 1080p：不得被静态 vendor.display-size 误覆盖
        assertEquals(
            1920 to 1080,
            resolveEffectiveDisplayPhysicalSize(
                modeWidth = 1920,
                modeHeight = 1080,
                hasMultipleDistinctModeResolutions = true,
                compatWidth = 3840,
                compatHeight = 2160,
                rotation = android.view.Surface.ROTATION_0,
            ),
        )
        // 原生 4K UI 单分辨率设备：不得被较小的 compat 值降级
        assertEquals(
            3840 to 2160,
            resolveEffectiveDisplayPhysicalSize(
                modeWidth = 3840,
                modeHeight = 2160,
                hasMultipleDistinctModeResolutions = false,
                compatWidth = 1920,
                compatHeight = 1080,
                rotation = android.view.Surface.ROTATION_0,
            ),
        )
        // 移动端横屏旋转 90°：保留物理宽高交换
        assertEquals(
            3168 to 1440,
            resolveEffectiveDisplayPhysicalSize(
                modeWidth = 1440,
                modeHeight = 3168,
                hasMultipleDistinctModeResolutions = true,
                compatWidth = 1440,
                compatHeight = 3168,
                rotation = android.view.Surface.ROTATION_90,
            ),
        )
    }
}
