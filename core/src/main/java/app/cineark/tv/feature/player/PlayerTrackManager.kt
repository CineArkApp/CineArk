package app.cineark.tv.feature.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.feature.server.ExternalSubtitle
import app.cineark.tv.feature.server.formatTrackLanguageName

internal class PlayerTrackManager(
    private val playerProvider: () -> ExoPlayer?,
    private val playbackReadySeenProvider: () -> Boolean,
    private val onTracksChanged: () -> Unit,
) {
    internal data class FlattenedTextTrack(
        val flatIndex: Int,
        val group: Tracks.Group,
        val trackIndex: Int,
        val format: Format,
        val isExternal: Boolean,
        val isSelected: Boolean,
    )

    internal data class FlattenedAudioTrack(
        val flatIndex: Int,
        val group: Tracks.Group,
        val trackIndex: Int,
        val format: Format,
        val isSelected: Boolean,
    )

    private var pendingSubtitlePolicy: Boolean? = null
    private var preferredSubtitleVersion: String = "自动"
    private var pendingPreferredSubtitle: PreferredSubtitleSpec? = null
    private var pendingPreferredAudio: PreferredAudioSpec? = null
    private var pendingAudioPolicy: AudioTrackPreferencePolicy? = null
    private var pendingRestoreSubtitleTrackIndex: Int? = null
    private var pendingRestoreSubtitlesDisabled: Boolean = false
    private var pendingRestoreAudioTrackIndex: Int? = null
    private var lastRequestedSubtitleTrackIndex: Int? = null
    private var lastRequestedSubtitlesDisabled: Boolean = false
    private var lastRequestedAudioTrackIndex: Int? = null

    fun hasPendingPolicies(): Boolean =
        pendingSubtitlePolicy != null ||
            pendingPreferredSubtitle != null ||
            pendingPreferredAudio != null ||
            pendingAudioPolicy != null ||
            pendingRestoreSubtitlesDisabled ||
            pendingRestoreSubtitleTrackIndex != null ||
            pendingRestoreAudioTrackIndex != null

    fun clearPendingPolicies() {
        pendingRestoreSubtitleTrackIndex = null
        pendingRestoreSubtitlesDisabled = false
        pendingRestoreAudioTrackIndex = null
        lastRequestedSubtitleTrackIndex = null
        lastRequestedSubtitlesDisabled = false
        lastRequestedAudioTrackIndex = null
        pendingSubtitlePolicy = null
        pendingPreferredSubtitle = null
        pendingPreferredAudio = null
        pendingAudioPolicy = null
    }

    fun captureCurrentTrackSelection(): Triple<Boolean, Int?, Int?> {
        val subDisabled = playerProvider()?.trackSelectionParameters?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) == true ||
            lastRequestedSubtitlesDisabled
        val subTrack = if (subDisabled) null else (selectedSubtitleTrackIndex() ?: lastRequestedSubtitleTrackIndex)
        val audioTrack = selectedAudioTrackIndex() ?: lastRequestedAudioTrackIndex
        return Triple(subDisabled, subTrack, audioTrack)
    }

    fun stageTrackRestore(subDisabled: Boolean, subTrackIndex: Int?, audioTrackIndex: Int?) {
        pendingRestoreSubtitlesDisabled = subDisabled
        pendingRestoreSubtitleTrackIndex = if (subDisabled) null else subTrackIndex
        pendingRestoreAudioTrackIndex = audioTrackIndex
    }

    /**
     * 解码器异常重建前捕获音轨/字幕选择：
     * - 首帧已就绪：按实时选中轨道覆盖待恢复状态；
     * - 首帧未就绪：保留尚未消费的预选策略；若预选策略已被消费，则补抓当前已选轨道防止重建后丢失。
     */
    fun captureSelectionForDecoderRebuild(playbackReadySeen: Boolean) {
        if (playbackReadySeen) {
            val (prevSubDisabled, prevSubTrack, prevAudioTrack) = captureCurrentTrackSelection()
            stageTrackRestore(prevSubDisabled, prevSubTrack, prevAudioTrack)
            return
        }
        if (pendingPreferredAudio == null && pendingAudioPolicy == null && pendingRestoreAudioTrackIndex == null) {
            (lastRequestedAudioTrackIndex ?: selectedAudioTrackIndex())?.let { pendingRestoreAudioTrackIndex = it }
        }
        if (pendingPreferredSubtitle == null && pendingSubtitlePolicy == null && !pendingRestoreSubtitlesDisabled && pendingRestoreSubtitleTrackIndex == null) {
            val subDisabled = lastRequestedSubtitlesDisabled ||
                playerProvider()?.trackSelectionParameters?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) == true
            if (subDisabled) {
                pendingRestoreSubtitlesDisabled = true
            } else {
                (lastRequestedSubtitleTrackIndex ?: selectedSubtitleTrackIndex())?.let { pendingRestoreSubtitleTrackIndex = it }
            }
        }
    }

    fun setPendingTrackRestore(snapshot: PlaybackRestoreSnapshot) {
        pendingSubtitlePolicy = null
        pendingPreferredSubtitle = null
        pendingPreferredAudio = null
        pendingAudioPolicy = null
        stageTrackRestore(snapshot.subtitlesDisabled, snapshot.subtitleTrackIndex, snapshot.audioTrackIndex)
        applyPendingTrackRestores()
    }

    fun flattenedTextTracks(): List<FlattenedTextTrack> {
        val p = playerProvider() ?: return emptyList()
        val list = mutableListOf<FlattenedTextTrack>()
        var idx = 0
        for (group in p.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until group.length) {
                val fmt = group.getTrackFormat(i)
                val isExt = fmt.id?.startsWith("ext:") == true
                list += FlattenedTextTrack(
                    flatIndex = idx++,
                    group = group,
                    trackIndex = i,
                    format = fmt,
                    isExternal = isExt,
                    isSelected = group.isTrackSelected(i),
                )
            }
        }
        return list
    }

    fun flattenedAudioTracks(): List<FlattenedAudioTrack> {
        val p = playerProvider() ?: return emptyList()
        val list = mutableListOf<FlattenedAudioTrack>()
        var idx = 0
        for (group in p.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) {
                list += FlattenedAudioTrack(
                    flatIndex = idx++,
                    group = group,
                    trackIndex = i,
                    format = group.getTrackFormat(i),
                    isSelected = group.isTrackSelected(i),
                )
            }
        }
        return list
    }

    fun hasSelectedAssTrack(): Boolean = flattenedTextTracks().any {
        it.isSelected && (it.format.sampleMimeType == MimeTypes.TEXT_SSA || it.format.codecs == MimeTypes.TEXT_SSA)
    }

    fun hasAnyAssTrack(): Boolean = flattenedTextTracks().any {
        it.format.sampleMimeType == MimeTypes.TEXT_SSA || it.format.codecs == MimeTypes.TEXT_SSA
    }

    fun selectedSubtitleTrackIndex(): Int? {
        val p = playerProvider() ?: return null
        if (p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) return null
        return flattenedTextTracks().firstOrNull { it.isSelected }?.flatIndex
    }

    fun selectedAudioTrackIndex(): Int? =
        flattenedAudioTracks().firstOrNull { it.isSelected }?.flatIndex

    fun setSubtitleEnabled(enabled: Boolean) {
        pendingRestoreSubtitleTrackIndex = null
        pendingRestoreSubtitlesDisabled = false
        pendingPreferredSubtitle = null
        pendingSubtitlePolicy = enabled
        applySubtitlePolicy()
    }

    fun setSubtitlePolicy(enabled: Boolean, preferredVersion: String) {
        pendingRestoreSubtitleTrackIndex = null
        pendingRestoreSubtitlesDisabled = false
        pendingPreferredSubtitle = null
        preferredSubtitleVersion = preferredVersion
        pendingSubtitlePolicy = enabled && preferredVersion.trim() != "关闭"
        applySubtitlePolicy()
    }

    fun setPreferredSubtitle(
        spec: PreferredSubtitleSpec?,
        fallbackEnabled: Boolean = true,
        fallbackPreferredVersion: String = "自动",
    ) {
        pendingRestoreSubtitleTrackIndex = null
        pendingRestoreSubtitlesDisabled = false
        preferredSubtitleVersion = fallbackPreferredVersion
        pendingPreferredSubtitle = spec
        pendingSubtitlePolicy = if (spec == null) {
            fallbackEnabled && fallbackPreferredVersion.trim() != "关闭"
        } else {
            fallbackEnabled && !spec.disabled && fallbackPreferredVersion.trim() != "关闭"
        }
        if (spec != null) {
            applyPreferredSubtitlePolicy()
        } else {
            applySubtitlePolicy()
        }
    }

    fun describeSubtitlePreferenceAt(index: Int): PreferredSubtitleSpec? {
        val target = flattenedTextTracks().getOrNull(index) ?: return null
        return PreferredSubtitleSpec(
            disabled = false,
            language = target.format.language,
            label = target.format.label,
            isExternal = target.isExternal,
        )
    }

    fun describeAudioPreferenceAt(index: Int): PreferredAudioSpec? {
        val target = flattenedAudioTracks().getOrNull(index) ?: return null
        return PreferredAudioSpec(
            audioOrderIndex = target.flatIndex,
            language = target.format.language,
            channels = target.format.channelCount.takeIf { it > 0 },
            codec = formatAudioCodecLabel(target.format.sampleMimeType, target.format.codecs),
        )
    }

    fun subtitleTracks(): List<Pair<Int, String>> {
        val tracks = flattenedTextTracks()
        val rawLabels = tracks.map { item ->
            val fmt = item.format
            val langName = formatTrackLanguageName(fmt.language)
            val label = fmt.label?.trim()?.takeIf { it.isNotBlank() }
            val isSsa = fmt.sampleMimeType == MimeTypes.TEXT_SSA || fmt.codecs == MimeTypes.TEXT_SSA
            val core = when {
                label != null && langName != null -> {
                    val lower = label.lowercase()
                    when {
                        lower.contains("simplified") || lower.contains("hans") || lower.contains("简体") || lower.contains("简中") -> "简体中文"
                        lower.contains("traditional") || lower.contains("hant") || lower.contains("繁体") || lower.contains("繁中") -> "繁体中文"
                        label.equals(langName, ignoreCase = true) || label.equals(fmt.language, ignoreCase = true) -> langName
                        else -> "$langName · $label"
                    }
                }
                label != null -> {
                    val lower = label.lowercase()
                    when {
                        lower.contains("simplified") -> "简体中文"
                        lower.contains("traditional") -> "繁体中文"
                        else -> label
                    }
                }
                langName != null -> langName
                else -> "字幕 ${item.flatIndex + 1}"
            }
            val tags = buildList {
                if (item.isExternal && "外挂" !in core) add("外挂")
                if (isSsa && "ASS" !in core.uppercase()) add("ASS")
            }
            if (tags.isNotEmpty()) "$core · ${tags.joinToString("/")}" else core
        }
        val uniqueLabels = disambiguateTrackLabels(rawLabels)
        return tracks.mapIndexed { i, item -> item.flatIndex to uniqueLabels[i] }
    }

    fun selectSubtitleTrack(index: Int) {
        val p = playerProvider() ?: return
        val target = flattenedTextTracks().getOrNull(index) ?: return
        pendingRestoreSubtitleTrackIndex = null
        pendingRestoreSubtitlesDisabled = false
        pendingSubtitlePolicy = null
        pendingPreferredSubtitle = null
        lastRequestedSubtitleTrackIndex = index
        lastRequestedSubtitlesDisabled = false
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setOverrideForType(TrackSelectionOverride(target.group.mediaTrackGroup, target.trackIndex))
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
        onTracksChanged()
    }

    fun disableSubtitles() {
        val p = playerProvider() ?: return
        pendingRestoreSubtitleTrackIndex = null
        pendingRestoreSubtitlesDisabled = false
        pendingSubtitlePolicy = null
        pendingPreferredSubtitle = null
        lastRequestedSubtitleTrackIndex = null
        lastRequestedSubtitlesDisabled = true
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        onTracksChanged()
    }

    fun audioTracks(): List<Pair<Int, String>> {
        val tracks = flattenedAudioTracks()
        if (tracks.isEmpty()) return emptyList()
        val rawLabels = tracks.map { item ->
            val fmt = item.format
            val langName = formatTrackLanguageName(fmt.language)
            val customLabel = fmt.label?.trim()?.takeIf { it.isNotBlank() && !it.equals(fmt.language, ignoreCase = true) }
            val codec = formatAudioCodecLabel(fmt.sampleMimeType, fmt.codecs)
            val ch = formatChannelLayout(fmt.channelCount)
            val tech = listOfNotNull(codec, ch).joinToString(" ")
            val head = customLabel ?: langName ?: "音轨 ${item.flatIndex + 1}"
            if (tech.isNotBlank()) "$head · $tech" else head
        }
        val uniqueLabels = disambiguateTrackLabels(rawLabels)
        return tracks.mapIndexed { i, item -> item.flatIndex to uniqueLabels[i] }
    }

    fun setPreferredAudio(
        spec: PreferredAudioSpec?,
        fallbackPolicy: AudioTrackPreferencePolicy? = null,
    ) {
        pendingRestoreAudioTrackIndex = null
        pendingPreferredAudio = spec
        pendingAudioPolicy = fallbackPolicy
        if (spec != null) {
            applyPreferredAudioPolicy()
        } else if (fallbackPolicy != null) {
            applyAudioTrackPolicy()
        }
    }

    fun setAudioTrackPolicy(policy: AudioTrackPreferencePolicy?) {
        pendingRestoreAudioTrackIndex = null
        pendingPreferredAudio = null
        pendingAudioPolicy = policy
        if (policy != null) applyAudioTrackPolicy()
    }

    fun selectAudioTrack(index: Int) {
        val p = playerProvider() ?: return
        val target = flattenedAudioTracks().getOrNull(index) ?: return
        pendingRestoreAudioTrackIndex = null
        pendingPreferredAudio = null
        pendingAudioPolicy = null
        lastRequestedAudioTrackIndex = index
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .setOverrideForType(TrackSelectionOverride(target.group.mediaTrackGroup, target.trackIndex))
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .build()
        onTracksChanged()
    }

    fun applyPendingPolicies() {
        applyPendingTrackRestores()
        if (pendingPreferredSubtitle != null) {
            applyPreferredSubtitlePolicy()
        } else if (pendingSubtitlePolicy != null) {
            applySubtitlePolicy()
        }
        if (pendingPreferredAudio != null) {
            applyPreferredAudioPolicy()
        } else if (pendingAudioPolicy != null) {
            applyAudioTrackPolicy()
        }
    }

    fun applyPendingTrackRestores() {
        if (pendingRestoreSubtitlesDisabled) {
            if (playerProvider() != null) {
                disableSubtitles()
            }
        } else {
            pendingRestoreSubtitleTrackIndex?.let { idx ->
                val tracks = flattenedTextTracks()
                when (resolvePendingTrackRestore(idx, tracks.size, playbackReadySeenProvider())) {
                    TrackRestoreDecision.APPLY -> selectSubtitleTrack(idx)
                    TrackRestoreDecision.DROP_OUT_OF_RANGE -> pendingRestoreSubtitleTrackIndex = null
                    TrackRestoreDecision.WAIT_FOR_TRACKS, TrackRestoreDecision.NONE -> Unit
                }
            }
        }
        pendingRestoreAudioTrackIndex?.let { idx ->
            val tracks = flattenedAudioTracks()
            when (resolvePendingTrackRestore(idx, tracks.size, playbackReadySeenProvider())) {
                TrackRestoreDecision.APPLY -> selectAudioTrack(idx)
                TrackRestoreDecision.DROP_OUT_OF_RANGE -> pendingRestoreAudioTrackIndex = null
                TrackRestoreDecision.WAIT_FOR_TRACKS, TrackRestoreDecision.NONE -> Unit
            }
        }
    }

    private fun applyPreferredAudioPolicy() {
        val spec = pendingPreferredAudio ?: return
        val tracks = flattenedAudioTracks()
        if (tracks.isEmpty()) return
        val candidates = tracks.map { t ->
            AudioTrackMatchCandidate(
                flatIndex = t.flatIndex,
                language = t.format.language,
                channels = t.format.channelCount,
                codecLabel = formatAudioCodecLabel(t.format.sampleMimeType, t.format.codecs),
            )
        }
        val chosen = matchExoAudioTrackIndex(candidates, spec)
        pendingPreferredAudio = null
        if (chosen != null) {
            pendingAudioPolicy = null
            selectAudioTrack(chosen)
        } else if (pendingAudioPolicy != null) {
            applyAudioTrackPolicy()
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun applyAudioTrackPolicy() {
        val policy = pendingAudioPolicy ?: return
        val tracks = flattenedAudioTracks()
        if (tracks.isEmpty()) return
        if (tracks.size == 1) {
            pendingAudioPolicy = null
            return
        }
        val candidates = tracks.map { t ->
            val roleFlags = t.format.roleFlags
            AudioTrackSelectionCandidate(
                index = t.flatIndex,
                language = t.format.language,
                title = t.format.label,
                codec = formatAudioCodecLabel(t.format.sampleMimeType, t.format.codecs),
                channels = t.format.channelCount.takeIf { it > 0 },
                isDefault = (t.format.selectionFlags and C.SELECTION_FLAG_DEFAULT) != 0,
                isCommentaryOrDescriptive = (roleFlags and (
                    C.ROLE_FLAG_COMMENTARY or
                        C.ROLE_FLAG_DESCRIBES_VIDEO or
                        C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND
                    )) != 0,
                bitrate = t.format.bitrate.takeIf { it > 0 }?.toLong(),
            )
        }
        val chosen = selectPreferredAudioTrackIndex(candidates, policy)
        pendingAudioPolicy = null
        if (chosen != null) {
            selectAudioTrack(chosen)
        }
    }

    private fun applyPreferredSubtitlePolicy() {
        val spec = pendingPreferredSubtitle ?: return
        if (playerProvider() == null) return
        if (spec.disabled) {
            disableSubtitles()
            pendingPreferredSubtitle = null
            pendingSubtitlePolicy = null
            return
        }
        val tracks = flattenedTextTracks()
        if (tracks.isEmpty()) return
        val candidates = tracks.map { t ->
            SubtitleTrackCandidate(
                index = t.flatIndex,
                language = t.format.language,
                label = t.format.label,
                isExternal = t.isExternal,
                isDefault = (t.format.selectionFlags and C.SELECTION_FLAG_DEFAULT) != 0,
            )
        }
        val matched = matchPreferredSubtitleTrackIndex(candidates, spec)
        pendingPreferredSubtitle = null
        if (matched != null) {
            selectSubtitleTrack(matched)
        } else if (pendingSubtitlePolicy != null) {
            applySubtitlePolicy()
        }
    }

    private fun applySubtitlePolicy() {
        val enabled = pendingSubtitlePolicy ?: return
        if (playerProvider() == null) return
        if (!enabled || preferredSubtitleVersion.trim() == "关闭") {
            disableSubtitles()
            pendingSubtitlePolicy = null
            return
        }
        val tracks = flattenedTextTracks()
        if (tracks.isEmpty()) return
        val candidates = tracks.map { t ->
            SubtitleTrackCandidate(
                index = t.flatIndex,
                language = t.format.language,
                label = t.format.label,
                isExternal = t.isExternal,
                isDefault = (t.format.selectionFlags and C.SELECTION_FLAG_DEFAULT) != 0,
            )
        }
        val chosen = selectPreferredSubtitleTrackIndex(candidates, subtitleEnabled = true, preferredVersion = preferredSubtitleVersion)
        if (chosen != null) {
            selectSubtitleTrack(chosen)
        } else {
            disableSubtitles()
        }
        pendingSubtitlePolicy = null
    }
}

internal fun resolveSubtitleMimeType(codec: String): String = when (codec.lowercase()) {
    "vtt", "webvtt" -> MimeTypes.TEXT_VTT
    "ass", "ssa" -> MimeTypes.TEXT_SSA
    "ttml", "dfxp" -> MimeTypes.APPLICATION_TTML
    "pgs", "pgssub", "hdmv_pgs_subtitle", "sup" -> MimeTypes.APPLICATION_PGS
    "vobsub", "dvdsub", "dvd_subtitle", "sub" -> MimeTypes.APPLICATION_VOBSUB
    "tx3g", "mov_text" -> MimeTypes.APPLICATION_TX3G
    else -> MimeTypes.APPLICATION_SUBRIP
}

/** 识别可能走透传直出的音频编码（变速时自动切 PCM 软解保证 TV 端倍速稳定生效）。 */
internal fun audioCodecLikelyPassthrough(codec: String?): Boolean {
    val c = codec?.trim()?.lowercase() ?: return false
    return c.contains("ac3") || c.contains("eac3") || c.contains("e-ac3") ||
        c.contains("dd+") || c.contains("dts") || c.contains("truehd") ||
        c.contains("mlp") || c.contains("atmos") || c.contains("dolby")
}

/** 识别服务端外挂轨道中的 XML 弹幕文件，避免混入字幕轨。 */
internal fun isExternalDanmakuTrack(sub: ExternalSubtitle): Boolean {
    val cleanUrl = sub.url.substringBefore('?')
    return sub.codec.equals("xml", ignoreCase = true) ||
        cleanUrl.endsWith(".xml", ignoreCase = true) ||
        sub.title.contains("弹幕") ||
        sub.title.contains("danmaku", ignoreCase = true)
}
