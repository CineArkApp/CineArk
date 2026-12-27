package app.cineark.tv.feature.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import app.cineark.tv.BuildConfig
import app.cineark.tv.feature.player.ass.CineArkAssMatroskaExtractor
import app.cineark.tv.feature.player.ass.CineArkAssSubtitleParserFactory
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import app.cineark.tv.feature.player.audio.Iec61937AudioOutputProvider
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import app.cineark.tv.feature.player.dv.LibDoviRpuConverter
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.PlaySource
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.factory.AssRenderersFactory

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun buildCineArkCodecSelector(
    forceDvFallback: Boolean,
    excludedVideoDecoders: Set<String>,
    baseSelector: MediaCodecSelector = MediaCodecSelector.DEFAULT,
): MediaCodecSelector = MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
    val rawCandidates = baseSelector.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
    if (excludedVideoDecoders.isNotEmpty() && MimeTypes.isVideo(mimeType)) {
        rawCandidates.filterNot { it.name in excludedVideoDecoders }.ifEmpty { rawCandidates }
    } else {
        rawCandidates
    }
}

internal data class DvMediaItemTag(
    val mediaItemGen: Long,
    val sourceDvProfile: String? = null,
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun buildCineArkRenderersFactory(
    context: Context,
    audioOutputMode: AudioOutputMode,
    codecSelector: MediaCodecSelector,
    assHandler: AssHandler,
    dvCompatMode: DolbyVisionCompatMode = DolbyVisionCompatMode.DEFAULT,
    forceDvP81Fallback: Boolean = false,
    forceDvFallback: Boolean = false,
    sourceDvProfileProvider: () -> String? = { null },
    onDvRuntimeStateChanged: (mediaItemGen: Long?, state: DolbyVisionRuntimeState) -> Unit = { _, _ -> },
    onAudioOutputRuntimeStateChanged: (AudioOutputRuntimeState) -> Unit = {},
    onAudioOutputRuntimeEvent: ((outputToken: Long, sourceEncoding: Int, state: AudioOutputRuntimeState) -> Unit)? = null,
    dvFallbackReason: String? = null,
    activeAudioDecoderNameProvider: () -> String? = { null },
): AssRenderersFactory {
    val effectiveAudioOutputMode = AudioOutputMode.effectiveForPlatform(audioOutputMode, BuildConfig.IS_TV_FLAVOR)
    val rpuConverter = LibDoviRpuConverter()
    val extMode = if (effectiveAudioOutputMode == AudioOutputMode.PCM) {
        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
    } else {
        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
    }
    val baseRenderersFactory = object : DefaultRenderersFactory(context) {
        override fun buildVideoRenderers(
            context: Context,
            extensionRendererMode: Int,
            mediaCodecSelector: MediaCodecSelector,
            enableDecoderFallback: Boolean,
            eventHandler: Handler,
            eventListener: VideoRendererEventListener,
            allowedVideoJoiningTimeMs: Long,
            out: ArrayList<Renderer>,
        ) {
            val startSize = out.size
            super.buildVideoRenderers(
                context,
                extensionRendererMode,
                mediaCodecSelector,
                enableDecoderFallback,
                eventHandler,
                eventListener,
                allowedVideoJoiningTimeMs,
                out,
            )
            val customRenderer = DvFallbackMediaCodecVideoRenderer(
                builder = MediaCodecVideoRenderer.Builder(context)
                    .setCodecAdapterFactory(getCodecAdapterFactory())
                    .setMediaCodecSelector(mediaCodecSelector)
                    .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                    .setEnableDecoderFallback(enableDecoderFallback)
                    .setEventHandler(eventHandler)
                    .setEventListener(eventListener)
                    .setMaxDroppedFramesToNotify(DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY),
                dvCompatMode = dvCompatMode,
                forceDvP81Fallback = forceDvP81Fallback,
                forceDvFallback = forceDvFallback,
                sourceDvProfileProvider = sourceDvProfileProvider,
                rpuConverter = rpuConverter,
                onDvRuntimeStateChanged = onDvRuntimeStateChanged,
                dvFallbackReason = dvFallbackReason,
            )
            val replaceIndex = (startSize until out.size).firstOrNull { idx ->
                out[idx]::class.java == MediaCodecVideoRenderer::class.java
            }
            if (replaceIndex != null) {
                out[replaceIndex] = customRenderer
            } else {
                out.add(startSize, customRenderer)
            }
        }

        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean,
        ): AudioSink? {
            PlayerDiagnosticLogger.i(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "buildAudioSink mode=$effectiveAudioOutputMode extMode=$extMode floatOutput=$enableFloatOutput playbackParams=$enableAudioTrackPlaybackParams",
            )
            return when (effectiveAudioOutputMode) {
                AudioOutputMode.PCM -> DefaultAudioSink.Builder(context)
                    .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(false)
                    .build()
                AudioOutputMode.SYSTEM -> super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
                AudioOutputMode.IEC61937 -> {
                    val provider = Iec61937AudioOutputProvider(
                        context = context,
                        onRuntimeStateChanged = onAudioOutputRuntimeStateChanged,
                        onRuntimeStateEvent = onAudioOutputRuntimeEvent,
                        activeAudioDecoderNameProvider = activeAudioDecoderNameProvider,
                    )
                    DefaultAudioSink.Builder(context)
                        .setAudioOutputProvider(provider)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
                        .build()
                }
            }
        }
    }
        .setEnableDecoderFallback(true)
        .setExtensionRendererMode(extMode)
        .setMediaCodecSelector(codecSelector)
    return AssRenderersFactory(assHandler, baseRenderersFactory)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun buildCineArkExtractorsFactory(
    assHandler: AssHandler,
    onAssIntroHints: (List<IntroSegment>) -> Unit,
): Pair<CineArkAssSubtitleParserFactory, ExtractorsFactory> {
    val assParserFactory = CineArkAssSubtitleParserFactory(assHandler, onAssIntroHints)
    val baseExtractorsFactory = DefaultExtractorsFactory()
        .setSubtitleParserFactory(assParserFactory)
    val extractorsFactory = object : ExtractorsFactory {
        override fun createExtractors(): Array<Extractor> =
            wrapMatroska(baseExtractorsFactory.createExtractors())

        override fun createExtractors(
            uri: Uri,
            responseHeaders: Map<String, List<String>>,
        ): Array<Extractor> =
            wrapMatroska(baseExtractorsFactory.createExtractors(uri, responseHeaders))

        @Deprecated("Deprecated in Media3")
        @Suppress("DEPRECATION")
        override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): ExtractorsFactory {
            baseExtractorsFactory.setSubtitleParserFactory(subtitleParserFactory)
            return this
        }

        @Deprecated("Deprecated in Media3")
        @Suppress("DEPRECATION")
        override fun experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled: Boolean): ExtractorsFactory {
            baseExtractorsFactory.experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled)
            return this
        }

        private fun wrapMatroska(arr: Array<Extractor>): Array<Extractor> {
            for (i in arr.indices) {
                if (arr[i] is MatroskaExtractor) {
                    arr[i] = CineArkAssMatroskaExtractor(assParserFactory, assHandler)
                }
            }
            return arr
        }
    }
    return assParserFactory to extractorsFactory
}

internal fun buildCineArkMediaItem(
    source: PlaySource,
    dvMediaItemTag: DvMediaItemTag? = null,
): MediaItem {
    val builder = MediaItem.Builder().setUri(source.streamUrl)
    if (dvMediaItemTag != null) builder.setTag(dvMediaItemTag)
    if (isHlsPlaySource(source)) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
    val realSubtitles = source.externalSubtitles.filterNot(::isExternalDanmakuTrack)
    if (realSubtitles.isNotEmpty()) {
        builder.setSubtitleConfigurations(
            realSubtitles.map { sub ->
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                    .setId("ext:${sub.index}")
                    .setMimeType(resolveSubtitleMimeType(sub.codec))
                    .setLanguage(sub.language)
                    .setLabel(sub.title)
                    .setSelectionFlags(0)
                    .build()
            },
        )
    }
    return builder.build()
}
