package app.cineark.tv.feature.home

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Test

class TvServerLibraryLayoutOverlayKeyTest {

    @Test
    fun reorderModeDoesNotSwallowBackOrSystemKeys() {
        assertEquals(
            TvLibraryLayoutRowKeyAction.NONE,
            resolveTvLibraryLayoutRowKeyAction(Key.Back, isReordering = true, canReorder = true),
        )
        assertEquals(
            TvLibraryLayoutRowKeyAction.NONE,
            resolveTvLibraryLayoutRowKeyAction(Key.VolumeUp, isReordering = true, canReorder = true),
        )
        assertEquals(
            TvLibraryLayoutRowKeyAction.NONE,
            resolveTvLibraryLayoutRowKeyAction(Key.VolumeDown, isReordering = true, canReorder = true),
        )
    }

    @Test
    fun reorderModeHandlesMoveExitAndFocusLockKeys() {
        assertEquals(
            TvLibraryLayoutRowKeyAction.MOVE_UP,
            resolveTvLibraryLayoutRowKeyAction(Key.DirectionUp, isReordering = true, canReorder = true),
        )
        assertEquals(
            TvLibraryLayoutRowKeyAction.MOVE_DOWN,
            resolveTvLibraryLayoutRowKeyAction(Key.DirectionDown, isReordering = true, canReorder = true),
        )
        listOf(Key.DirectionLeft, Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Escape).forEach { exitKey ->
            assertEquals(
                "Expected $exitKey to exit reorder mode",
                TvLibraryLayoutRowKeyAction.EXIT_REORDER,
                resolveTvLibraryLayoutRowKeyAction(exitKey, isReordering = true, canReorder = true),
            )
        }
        listOf(Key.DirectionRight, Key.Tab, Key.PageUp, Key.PageDown, Key.MoveHome, Key.MoveEnd).forEach { lockKey ->
            assertEquals(
                "Expected $lockKey to be consumed while reordering",
                TvLibraryLayoutRowKeyAction.CONSUME_ONLY,
                resolveTvLibraryLayoutRowKeyAction(lockKey, isReordering = true, canReorder = true),
            )
        }
    }

    @Test
    fun normalModeOnlyEntersReorderOnDirectionRightWhenMultipleViewsExist() {
        assertEquals(
            TvLibraryLayoutRowKeyAction.ENTER_REORDER,
            resolveTvLibraryLayoutRowKeyAction(Key.DirectionRight, isReordering = false, canReorder = true),
        )
        assertEquals(
            TvLibraryLayoutRowKeyAction.NONE,
            resolveTvLibraryLayoutRowKeyAction(Key.DirectionRight, isReordering = false, canReorder = false),
        )
        assertEquals(
            TvLibraryLayoutRowKeyAction.NONE,
            resolveTvLibraryLayoutRowKeyAction(Key.Back, isReordering = false, canReorder = true),
        )
    }
}
