package dev.klavia.ime.ime

import android.os.SystemClock
import android.view.KeyCharacterMap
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
    private val editorInfoProvider: () -> EditorInfo? = { null },
    private val defaultEditorActionSender: (Boolean) -> Boolean = { false },
) : InputConnectionBridge {

    override fun commitText(text: CharSequence, newCursorPosition: Int) {
        runCatching {
            val ic = inputConnectionProvider() ?: return
            if (text.length <= COMMIT_CHUNK_CHARS) {
                ic.commitText(text, newCursorPosition)
                return
            }
            // Chunk large pastes inside a batch edit so Binder IPC never hits TransactionTooLargeException
            val chunks = chunkTextSafely(text, COMMIT_CHUNK_CHARS)
            ic.beginBatchEdit()
            try {
                for (chunk in chunks) {
                    ic.commitText(chunk, 1)
                }
            } finally {
                ic.endBatchEdit()
            }
        }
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
                sendVirtualKey(ic, keyCode)
            }
        }
    }

    override fun performEditorAction(action: ImeActionType) {
        runCatching {
            val ic = inputConnectionProvider() ?: return
            val info = editorInfoProvider()
            dispatchEditorAction(
                action = action,
                customActionId = info?.actionId ?: 0,
                noEnterAction = ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0,
                performAction = { code -> ic.performEditorAction(code) },
                sendDefaultAction = { defaultEditorActionSender(true) },
                sendEnterKey = { sendVirtualKey(ic, KeyEvent.KEYCODE_ENTER) },
            )
        }
    }

    override fun sendBackspaceKeyEvent() {
        runCatching {
            val ic = inputConnectionProvider() ?: return
            sendVirtualKey(ic, KeyEvent.KEYCODE_DEL)
        }
    }

    private fun sendVirtualKey(ic: InputConnection, keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        ic.sendKeyEvent(
            KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags),
        )
        ic.sendKeyEvent(
            KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags),
        )
    }

    companion object {
        internal const val COMMIT_CHUNK_CHARS = 16_384

        /**
         * Splits large text into Binder-safe slices without ever breaking a UTF-16 surrogate pair.
         */
        internal fun chunkTextSafely(text: CharSequence, maxChunkChars: Int = COMMIT_CHUNK_CHARS): List<CharSequence> {
            val limit = maxChunkChars.coerceAtLeast(2)
            if (text.length <= limit) return listOf(text)
            val result = ArrayList<CharSequence>((text.length / limit) + 1)
            var start = 0
            while (start < text.length) {
                var end = (start + limit).coerceAtMost(text.length)
                if (end < text.length && Character.isHighSurrogate(text[end - 1]) && Character.isLowSurrogate(text[end])) {
                    end--
                }
                if (end <= start) end = (start + 1).coerceAtMost(text.length)
                result.add(text.subSequence(start, end))
                start = end
            }
            return result
        }

        /**
         * Pure-JVM testable dispatch logic following AOSP LatinIME / Android IME contract:
         * - Honors custom `EditorInfo.actionId` first when `IME_FLAG_NO_ENTER_ACTION` is clear.
         * - Maps every `ImeActionType` to its exact `EditorInfo.IME_ACTION_*` (including `GO -> IME_ACTION_GO`,
         *   fixing Chrome/Firefox/browser search & URL bars!).
         * - Falls back to virtual `KEYCODE_ENTER` when `SEARCH`/`GO`/`SEND` returns false (WebViews & custom search inputs).
         * - Sends virtual `KEYCODE_ENTER` directly for `ENTER` so both `OnKeyListener` and `OnEditorActionListener` fire.
         */
        internal fun dispatchEditorAction(
            action: ImeActionType,
            customActionId: Int,
            noEnterAction: Boolean,
            performAction: (Int) -> Boolean,
            sendDefaultAction: () -> Boolean,
            sendEnterKey: () -> Unit,
        ) {
            if (customActionId != 0 && !noEnterAction) {
                if (!performAction(customActionId)) {
                    sendEnterKey()
                }
                return
            }

            when (action) {
                ImeActionType.SEND -> {
                    if (!performAction(EditorInfo.IME_ACTION_SEND)) sendEnterKey()
                }
                ImeActionType.SEARCH -> {
                    if (!performAction(EditorInfo.IME_ACTION_SEARCH)) sendEnterKey()
                }
                ImeActionType.GO -> {
                    if (!performAction(EditorInfo.IME_ACTION_GO)) sendEnterKey()
                }
                ImeActionType.DONE -> {
                    if (!performAction(EditorInfo.IME_ACTION_DONE)) sendDefaultAction()
                }
                ImeActionType.NEXT -> {
                    if (!performAction(EditorInfo.IME_ACTION_NEXT)) sendDefaultAction()
                }
                ImeActionType.ENTER -> {
                    sendEnterKey()
                }
            }
        }
    }
}
