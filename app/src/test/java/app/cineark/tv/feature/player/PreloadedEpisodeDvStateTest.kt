package app.cineark.tv.feature.player

import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreloadedEpisodeDvStateTest {
    @Test
    fun samePipelineMustKeepAcceptingItsRendererAfterEpisodeSwitch() {
        val output = PlayerOutputModeController()
        output.dvCompatMode = DolbyVisionCompatMode.CONVERT_P81
        val pipelineGeneration = output.stageDvRuntimeForBuild(false)
        var appliedCount = 0
        // Use the production dispatcher factory captured once per pipeline.
        val dispatch = PlayerPipelineLifecycle.createDvRuntimeStateDispatcher(
            outputMode = output,
            dvGen = pipelineGeneration,
            post = { it() },
            onFormatChanged = { appliedCount += 1 },
        )
        val firstEpisodeGen = output.currentDvMediaItemGeneration()
        dispatch(firstEpisodeGen, DolbyVisionRuntimeState(sourceProfile = "5"))
        assertEquals(1, appliedCount)
        assertEquals("5", output.dvRuntimeState.sourceProfile)

        // Preloaded transition keeps the same pipeline/renderer and advances only the media-item generation.
        val preloadedEpisodeGen = output.allocateDvMediaItemGeneration()
        output.resetDvForNextEpisode("7", preloadedEpisodeGen)
        val next = DolbyVisionRuntimeState(
            configuredMode = DolbyVisionCompatMode.CONVERT_P81,
            activePath = ActiveDvOutputPath.CONVERTED_P81,
            sourceProfile = "7",
        )
        dispatch(preloadedEpisodeGen, next)
        assertEquals(2, appliedCount)
        assertEquals(next.activePath, output.dvRuntimeState.activePath)
        assertEquals(next.sourceProfile, output.dvRuntimeState.sourceProfile)
    }

    @Test
    fun replacedPipelineMustStillRejectItsOldRenderer() {
        val output = PlayerOutputModeController()
        val oldPipelineGen = output.stageDvRuntimeForBuild(false)
        val oldMediaItemGen = output.currentDvMediaItemGeneration()
        output.stageDvRuntimeForBuild(false)
        val currentMediaItemGen = output.currentDvMediaItemGeneration()
        assertFalse(output.applyDvRuntimeIfCurrent(oldPipelineGen, oldMediaItemGen, DolbyVisionRuntimeState()))
        assertFalse(output.applyDvRuntimeIfCurrent(oldPipelineGen, currentMediaItemGen, DolbyVisionRuntimeState()))
    }
}
