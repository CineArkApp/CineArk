package app.cineark.tv.feature.player

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DvSurfaceLossRecoveryTest {

    @Test
    fun tvHardwareDecodersRequireReleaseOnSurfaceLoss() {
        assertTrue(shouldForceReleaseHardwareDecoderOnSurfaceLoss("OMX.amlogic.avc.decoder.awesome2", isTv = true))
        assertTrue(shouldForceReleaseHardwareDecoderOnSurfaceLoss("c2.amlogic.hevc.decoder", isTv = true))
        assertTrue(shouldForceReleaseHardwareDecoderOnSurfaceLoss("OMX.MTK.VIDEO.DECODER.AVC", isTv = true))
        assertTrue(shouldForceReleaseHardwareDecoderOnSurfaceLoss("c2.rk.avc.decoder", isTv = true))
        assertTrue(shouldForceReleaseHardwareDecoderOnSurfaceLoss("OMX.hisi.video.decoder.hevc", isTv = true))
    }

    @Test
    fun softwareDecodersAndBlankNamesNeverForceRelease() {
        assertFalse(shouldForceReleaseHardwareDecoderOnSurfaceLoss("OMX.google.h264.decoder", isTv = true))
        assertFalse(shouldForceReleaseHardwareDecoderOnSurfaceLoss("c2.android.avc.decoder", isTv = true))
        assertFalse(shouldForceReleaseHardwareDecoderOnSurfaceLoss("OMX.ffmpeg.h264.decoder", isTv = true))
        assertFalse(shouldForceReleaseHardwareDecoderOnSurfaceLoss("c2.ffmpeg.hevc.decoder", isTv = true))
        assertFalse(shouldForceReleaseHardwareDecoderOnSurfaceLoss("", isTv = true))
        assertFalse(shouldForceReleaseHardwareDecoderOnSurfaceLoss("   ", isTv = true))
    }

    @Test
    fun mobileNeverForcesReleaseOnSurfaceLoss() {
        assertFalse(shouldForceReleaseHardwareDecoderOnSurfaceLoss("OMX.amlogic.avc.decoder.awesome2", isTv = false))
        assertFalse(shouldForceReleaseHardwareDecoderOnSurfaceLoss("c2.qti.avc.decoder", isTv = false))
        assertFalse(shouldForceReleaseHardwareDecoderOnSurfaceLoss("OMX.MTK.VIDEO.DECODER.HEVC", isTv = false))
    }

    @Test
    fun surfaceRecreatedResyncRequiresTvActiveSeekableVodPlayback() {
        assertTrue(
            shouldResyncAfterVideoSurfaceRecreated(
                isTv = true,
                isCurrentPlayer = true,
                playbackState = Player.STATE_READY,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = false,
                isSeekable = true,
                isLive = false,
            ),
        )
        assertTrue(
            shouldResyncAfterVideoSurfaceRecreated(
                isTv = true,
                isCurrentPlayer = true,
                playbackState = Player.STATE_BUFFERING,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = false,
                isSeekable = true,
                isLive = false,
            ),
        )
        assertFalse(
            shouldResyncAfterVideoSurfaceRecreated(
                isTv = false,
                isCurrentPlayer = true,
                playbackState = Player.STATE_READY,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = false,
                isSeekable = true,
                isLive = false,
            ),
        )
        assertFalse(
            shouldResyncAfterVideoSurfaceRecreated(
                isTv = true,
                isCurrentPlayer = false,
                playbackState = Player.STATE_READY,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = false,
                isSeekable = true,
                isLive = false,
            ),
        )
        assertFalse(
            shouldResyncAfterVideoSurfaceRecreated(
                isTv = true,
                isCurrentPlayer = true,
                playbackState = Player.STATE_IDLE,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = false,
                isSeekable = true,
                isLive = false,
            ),
        )
        assertFalse(
            shouldResyncAfterVideoSurfaceRecreated(
                isTv = true,
                isCurrentPlayer = true,
                playbackState = Player.STATE_ENDED,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = false,
                isSeekable = true,
                isLive = false,
            ),
        )
        assertFalse(
            shouldResyncAfterVideoSurfaceRecreated(
                isTv = true,
                isCurrentPlayer = true,
                playbackState = Player.STATE_READY,
                playbackEnded = true,
                hasError = false,
                isWaitingForDisplaySync = false,
                isSeekable = true,
                isLive = false,
            ),
        )
        assertFalse(
            shouldResyncAfterVideoSurfaceRecreated(
                isTv = true,
                isCurrentPlayer = true,
                playbackState = Player.STATE_READY,
                playbackEnded = false,
                hasError = true,
                isWaitingForDisplaySync = false,
                isSeekable = true,
                isLive = false,
            ),
        )
        assertFalse(
            shouldResyncAfterVideoSurfaceRecreated(
                isTv = true,
                isCurrentPlayer = true,
                playbackState = Player.STATE_READY,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = true,
                isSeekable = true,
                isLive = false,
            ),
        )
        assertFalse(
            shouldResyncAfterVideoSurfaceRecreated(
                isTv = true,
                isCurrentPlayer = true,
                playbackState = Player.STATE_READY,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = false,
                isSeekable = false,
                isLive = false,
            ),
        )
        assertFalse(
            shouldResyncAfterVideoSurfaceRecreated(
                isTv = true,
                isCurrentPlayer = true,
                playbackState = Player.STATE_READY,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = false,
                isSeekable = true,
                isLive = true,
            ),
        )
    }

    @Test
    fun longBackgroundRebuildOnlyTriggersOnTvVodAfterThreshold() {
        assertTrue(
            shouldRebuildPipelineAfterBackground(
                isTv = true,
                backgroundDurationMs = LONG_BACKGROUND_REBUILD_THRESHOLD_MS,
                hasActiveSource = true,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = false,
                isLive = false,
            ),
        )
        assertTrue(
            shouldRebuildPipelineAfterBackground(
                isTv = true,
                backgroundDurationMs = 63L * 60L * 1000L,
                hasActiveSource = true,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = false,
                isLive = false,
            ),
        )
        assertFalse(
            shouldRebuildPipelineAfterBackground(
                isTv = true,
                backgroundDurationMs = LONG_BACKGROUND_REBUILD_THRESHOLD_MS - 1L,
                hasActiveSource = true,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = false,
                isLive = false,
            ),
        )
        assertFalse(
            shouldRebuildPipelineAfterBackground(
                isTv = false,
                backgroundDurationMs = 60L * 60L * 1000L,
                hasActiveSource = true,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = false,
                isLive = false,
            ),
        )
        assertFalse(
            shouldRebuildPipelineAfterBackground(
                isTv = true,
                backgroundDurationMs = 60L * 60L * 1000L,
                hasActiveSource = false,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = false,
                isLive = false,
            ),
        )
        assertFalse(
            shouldRebuildPipelineAfterBackground(
                isTv = true,
                backgroundDurationMs = 60L * 60L * 1000L,
                hasActiveSource = true,
                playbackEnded = true,
                hasError = false,
                isWaitingForDisplaySync = false,
                isLive = false,
            ),
        )
        assertFalse(
            shouldRebuildPipelineAfterBackground(
                isTv = true,
                backgroundDurationMs = 60L * 60L * 1000L,
                hasActiveSource = true,
                playbackEnded = false,
                hasError = true,
                isWaitingForDisplaySync = false,
                isLive = false,
            ),
        )
        assertFalse(
            shouldRebuildPipelineAfterBackground(
                isTv = true,
                backgroundDurationMs = 60L * 60L * 1000L,
                hasActiveSource = true,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = true,
                isLive = false,
            ),
        )
        assertFalse(
            shouldRebuildPipelineAfterBackground(
                isTv = true,
                backgroundDurationMs = 60L * 60L * 1000L,
                hasActiveSource = true,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = false,
                isLive = true,
            ),
        )
        assertFalse(
            shouldRebuildPipelineAfterBackground(
                isTv = true,
                backgroundDurationMs = 60L * 60L * 1000L,
                hasActiveSource = true,
                playbackEnded = false,
                hasError = false,
                isWaitingForDisplaySync = false,
                isLive = false,
                thresholdMs = 0L,
            ),
        )
    }
}
