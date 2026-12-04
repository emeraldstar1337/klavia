package dev.klavia.ime.ime

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import dev.klavia.core.model.ImeActionType

interface InputConnectionBridge {
    fun commitText(text: CharSequence, newCursorPosition: Int = 1)
    fun setComposingText(text: CharSequence, newCursorPosition: Int = 1)
    fun finishComposingText()
    fun deleteSurroundingText(beforeLength: Int, afterLength: Int)
    fun getTextBeforeCursor(n: Int): String
    fun getTextAfterCursor(n: Int): String
    fun moveCursorBy(deltaChars: Int)
    fun performEditorAction(action: ImeActionType)
    fun sendBackspaceKeyEvent()
}

class AndroidInputConnectionBridge(
    private val inputConnectionProvider: () -> InputConnection?,
) : InputConnectionBridge {

    override fun commitText(text: CharSequence, newCursorPosition: Int) {
        runCatching { inputConnectionProvider()?.commitText(text, newCursorPosition) }
    }

    override fun setComposingText(text: CharSequence, newCursorPosition: Int) {
        runCatching { inputConnectionProvider()?.setComposingText(text, newCursorPosition) }
    }

    override fun finishComposingText() {
        runCatching { inputConnectionProvider()?.finishComposingText() }
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) {
        runCatching { inputConnectionProvider()?.deleteSurroundingText(beforeLength, afterLength) }
    }

    override fun getTextBeforeCursor(n: Int): String =
        runCatching { inputConnectionProvider()?.getTextBeforeCursor(n, 0)?.toString().orEmpty() }
            .getOrDefault("")

    override fun getTextAfterCursor(n: Int): String =
        runCatching { inputConnectionProvider()?.getTextAfterCursor(n, 0)?.toString().orEmpty() }
            .getOrDefault("")

    override fun moveCursorBy(deltaChars: Int) {
        runCatching {
            val ic = inputConnectionProvider() ?: return
            ic.finishComposingText()
            if (deltaChars == 0) return
            val keyCode = if (deltaChars < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            repeat(kotlin.math.abs(deltaChars)) {
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            }
        }
    }

    override fun performEditorAction(action: ImeActionType) {
        runCatching {
            val ic = inputConnectionProvider() ?: return
            when (action) {
                ImeActionType.SEND -> ic.performEditorAction(EditorInfo.IME_ACTION_SEND)
                ImeActionType.SEARCH -> ic.performEditorAction(EditorInfo.IME_ACTION_SEARCH)
                ImeActionType.DONE -> ic.performEditorAction(EditorInfo.IME_ACTION_DONE)
                ImeActionType.NEXT, ImeActionType.GO -> ic.performEditorAction(EditorInfo.IME_ACTION_NEXT)
                ImeActionType.ENTER -> {
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                }
            }
        }
    }

    override fun sendBackspaceKeyEvent() {
        runCatching {
            val ic = inputConnectionProvider() ?: return
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
        }
    }
}
