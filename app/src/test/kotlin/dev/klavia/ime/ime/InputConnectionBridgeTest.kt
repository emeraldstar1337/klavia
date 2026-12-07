package dev.klavia.ime.ime

import android.view.inputmethod.EditorInfo
import dev.klavia.core.model.ImeActionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InputConnectionBridgeTest {

    @Test
    fun goActionSendsImeActionGoNotNextAndFallsBackToEnterWhenUnhandled() {
        val actions = mutableListOf<Int>()
        var enterCount = 0

        AndroidInputConnectionBridge.dispatchEditorAction(
            action = ImeActionType.GO,
            customActionId = 0,
            noEnterAction = false,
            performAction = { code -> actions += code; true },
            sendDefaultAction = { false },
            sendEnterKey = { enterCount++ },
        )
        assertEquals(listOf(EditorInfo.IME_ACTION_GO), actions)
        assertEquals(0, enterCount)

        // When browser/WebView returns false from performEditorAction(IME_ACTION_GO), fall back to Enter key
        actions.clear()
        AndroidInputConnectionBridge.dispatchEditorAction(
            action = ImeActionType.GO,
            customActionId = 0,
            noEnterAction = false,
            performAction = { code -> actions += code; false },
            sendDefaultAction = { false },
            sendEnterKey = { enterCount++ },
        )
        assertEquals(listOf(EditorInfo.IME_ACTION_GO), actions)
        assertEquals(1, enterCount)
    }

    @Test
    fun searchAndSendActionsDispatchExactCodesAndFallbackToEnter() {
        val actions = mutableListOf<Int>()
        var enterCount = 0

        AndroidInputConnectionBridge.dispatchEditorAction(
            action = ImeActionType.SEARCH,
            customActionId = 0,
            noEnterAction = false,
            performAction = { code -> actions += code; false },
            sendDefaultAction = { false },
            sendEnterKey = { enterCount++ },
        )
        AndroidInputConnectionBridge.dispatchEditorAction(
            action = ImeActionType.SEND,
            customActionId = 0,
            noEnterAction = false,
            performAction = { code -> actions += code; true },
            sendDefaultAction = { false },
            sendEnterKey = { enterCount++ },
        )
        assertEquals(listOf(EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_SEND), actions)
        assertEquals(1, enterCount)
    }

    @Test
    fun customActionIdTakesPriorityUnlessNoEnterActionFlagSet() {
        val actions = mutableListOf<Int>()
        var enterCount = 0

        AndroidInputConnectionBridge.dispatchEditorAction(
            action = ImeActionType.SEARCH,
            customActionId = 42,
            noEnterAction = false,
            performAction = { code -> actions += code; true },
            sendDefaultAction = { false },
            sendEnterKey = { enterCount++ },
        )
        assertEquals(listOf(42), actions)
        assertEquals(0, enterCount)

        // With IME_FLAG_NO_ENTER_ACTION on multiline fields, ENTER sends virtual Enter key instead of custom action
        actions.clear()
        AndroidInputConnectionBridge.dispatchEditorAction(
            action = ImeActionType.ENTER,
            customActionId = 42,
            noEnterAction = true,
            performAction = { code -> actions += code; true },
            sendDefaultAction = { false },
            sendEnterKey = { enterCount++ },
        )
        assertTrue(actions.isEmpty())
        assertEquals(1, enterCount)
    }

    @Test
    fun doneAndNextFallBackToDefaultEditorActionWithoutInsertingNewline() {
        val actions = mutableListOf<Int>()
        var defaultCount = 0
        var enterCount = 0

        AndroidInputConnectionBridge.dispatchEditorAction(
            action = ImeActionType.NEXT,
            customActionId = 0,
            noEnterAction = false,
            performAction = { code -> actions += code; false },
            sendDefaultAction = { defaultCount++; true },
            sendEnterKey = { enterCount++ },
        )
        AndroidInputConnectionBridge.dispatchEditorAction(
            action = ImeActionType.DONE,
            customActionId = 0,
            noEnterAction = false,
            performAction = { code -> actions += code; false },
            sendDefaultAction = { defaultCount++; true },
            sendEnterKey = { enterCount++ },
        )
        assertEquals(listOf(EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_DONE), actions)
        assertEquals(2, defaultCount)
        assertEquals(0, enterCount)
    }
}
