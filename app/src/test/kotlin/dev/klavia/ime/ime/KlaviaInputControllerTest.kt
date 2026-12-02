package dev.klavia.ime.ime

import dev.klavia.core.layout.KeyboardLayoutBuilder
import dev.klavia.core.model.FieldContext
import dev.klavia.core.model.ImeActionType
import dev.klavia.core.model.ImeOptionFlags
import dev.klavia.core.model.InputTypeFlags
import dev.klavia.core.model.KeyAction
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.core.model.KeyboardLayer
import dev.klavia.core.model.KlaviaSettings
import dev.klavia.core.model.PrivacyMode
import dev.klavia.core.model.ShiftState
import dev.klavia.engine.dict.GlideDecoder
import dev.klavia.engine.dict.GlidePoint
import dev.klavia.engine.dict.SuggestionCandidate
import dev.klavia.engine.dict.SuggestionEngine
import dev.klavia.engine.dict.SuggestionResult
import dev.klavia.engine.geometry.LayoutGeometry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KlaviaInputControllerTest {

    private class FakeInputBridge : InputConnectionBridge {
        private val buffer = StringBuilder()
        var cursor: Int = 0
        var composingStart: Int = -1
        var composingEnd: Int = -1
        var lastAction: ImeActionType? = null

        val fullText: String get() = buffer.toString()

        override fun commitText(text: CharSequence, newCursorPosition: Int) {
            if (composingStart >= 0 && composingEnd >= composingStart) {
                buffer.replace(composingStart, composingEnd, text.toString())
                cursor = composingStart + text.length
                composingStart = -1
                composingEnd = -1
            } else {
                buffer.insert(cursor, text)
                cursor += text.length
            }
        }

        override fun setComposingText(text: CharSequence, newCursorPosition: Int) {
            if (composingStart >= 0 && composingEnd >= composingStart) {
                buffer.replace(composingStart, composingEnd, text.toString())
                composingEnd = composingStart + text.length
                cursor = composingEnd
            } else {
                composingStart = cursor
                buffer.insert(cursor, text)
                composingEnd = composingStart + text.length
                cursor = composingEnd
            }
        }

        override fun finishComposingText() {
            composingStart = -1
            composingEnd = -1
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) {
            val start = (cursor - beforeLength).coerceAtLeast(0)
            val end = (cursor + afterLength).coerceAtMost(buffer.length)
            buffer.delete(start, end)
            cursor = start
            composingStart = -1
            composingEnd = -1
        }

        override fun getTextBeforeCursor(n: Int): String {
            val start = (cursor - n).coerceAtLeast(0)
            return buffer.substring(start, cursor)
        }

        override fun getTextAfterCursor(n: Int): String {
            val end = (cursor + n).coerceAtMost(buffer.length)
            return buffer.substring(cursor, end)
        }

        override fun moveCursorBy(deltaChars: Int) {
            finishComposingText()
            cursor = (cursor + deltaChars).coerceIn(0, buffer.length)
        }

        override fun performEditorAction(action: ImeActionType) {
            lastAction = action
        }

        override fun sendBackspaceKeyEvent() {
            if (cursor > 0) deleteSurroundingText(1, 0)
        }
    }

    private class StubSuggestionEngine : SuggestionEngine {
        var lastAllowUserHistory: Boolean? = null

        override fun suggest(
            composing: String,
            previousWord: String?,
            language: KeyboardLanguage,
            allowUserHistory: Boolean,
            hideOffensive: Boolean,
            maxResults: Int,
        ): SuggestionResult {
            lastAllowUserHistory = allowUserHistory
            if (composing == "привнт") {
                return SuggestionResult(
                    candidates = listOf(
                        SuggestionCandidate("привет", 10.0, isAutoCorrectTarget = true),
                        SuggestionCandidate("привнт", 9.0, isVerbatim = true),
                    ),
                    shouldAutoCorrect = true,
                )
            }
            if (composing.isEmpty() && previousWord == "привет") {
                return SuggestionResult(
                    candidates = listOf(SuggestionCandidate("как", 8.0), SuggestionCandidate("всем", 7.0)),
                    shouldAutoCorrect = false,
                )
            }
            return SuggestionResult(
                candidates = if (composing.isNotEmpty()) listOf(SuggestionCandidate(composing, 5.0, isVerbatim = true)) else emptyList(),
                shouldAutoCorrect = false,
            )
        }
    }

    private class StubGlideDecoder : GlideDecoder {
        override fun decode(
            points: List<GlidePoint>,
            previousWord: String?,
            language: KeyboardLanguage,
            geometry: LayoutGeometry,
            allowUserHistory: Boolean,
            hideOffensive: Boolean,
            maxResults: Int,
        ): List<SuggestionCandidate> = listOf(
            SuggestionCandidate("спасибо", 10.0),
            SuggestionCandidate("спасиб", 8.0),
        )
    }

    private fun createController(
        scope: TestScope,
        bridge: FakeInputBridge,
        suggest: StubSuggestionEngine = StubSuggestionEngine(),
        glide: StubGlideDecoder = StubGlideDecoder(),
        learnedWords: MutableList<String> = mutableListOf(),
    ): KlaviaInputController {
        val controller = KlaviaInputController(
            scope = scope,
            suggestionEngine = suggest,
            glideDecoder = glide,
            onWordCommitted = { word, _, _, _, policy ->
                if (policy.allowLearning) learnedWords += word
            },
            onSwitchSystemIme = {},
        )
        controller.attachBridge(bridge)
        controller.updateSettings(KlaviaSettings(activeLanguage = KeyboardLanguage.RU, autoCapitalize = false))
        return controller
    }

    @Test
    fun autoCorrectCommitsOnSpaceAndSingleBackspaceRevertsToVerbatim() = runTest {
        val bridge = FakeInputBridge()
        val suggest = StubSuggestionEngine()
        val controller = createController(this, bridge, suggest)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_SEND)

        "привнт".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        advanceUntilIdle()
        assertEquals("привет", controller.uiState.value.suggestions.first().word)

        controller.onKeyTap(KeyAction.Space)
        advanceUntilIdle()
        assertEquals("привет ", bridge.fullText)

        // Single Backspace reverts the autocorrection back to verbatim "привнт"
        controller.onKeyTap(KeyAction.Backspace)
        advanceUntilIdle()
        assertEquals("привнт", bridge.fullText)
    }

    @Test
    fun glideCommitsWordWithAutoSpaceAndSingleBackspaceUndoesEntireWord() = runTest {
        val bridge = FakeInputBridge()
        val controller = createController(this, bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)

        bridge.commitText("привет")
        val ruGeo = LayoutGeometry.fromLayout(
            KeyboardLayoutBuilder.build(
                KeyboardLanguage.RU, KeyboardLayer.LETTERS, ShiftState.OFF,
                false, ImeActionType.ENTER, FieldContext.NORMAL,
            ),
        )
        controller.onGlideComplete(listOf(GlidePoint(0.1f, 0.2f), GlidePoint(0.8f, 0.5f)), ruGeo)
        advanceUntilIdle()
        assertEquals("привет спасибо", bridge.fullText)

        // Single Backspace removes whole glided word + auto-inserted space
        controller.onKeyTap(KeyAction.Backspace)
        advanceUntilIdle()
        assertEquals("привет", bridge.fullText)
    }

    @Test
    fun backspaceSwipeDeletesWholeWordsAndOffersOneTapRestoreChip() = runTest {
        val bridge = FakeInputBridge()
        val controller = createController(this, bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)
        bridge.commitText("доброе утро друг")

        controller.onBackspaceSwipeDeleteWord()
        controller.onBackspaceSwipeDeleteWord()
        assertEquals("доброе ", bridge.fullText)
        assertEquals("утро друг", controller.uiState.value.undoRestoreText)

        controller.onRestoreDeletedWords()
        assertEquals("доброе утро друг", bridge.fullText)
        assertNull(controller.uiState.value.undoRestoreText)
    }

    @Test
    fun backspaceDeletesSurrogatePairEmojiCleanlyWithoutBrokenHalfSurrogate() = runTest {
        val bridge = FakeInputBridge()
        val controller = createController(this, bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)

        bridge.commitText("ок 😀")
        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("ок ", bridge.fullText)
    }

    @Test
    fun doubleSpaceInsertsPeriodAndPasswordFieldDisablesT9WithoutIncognitoTheme() = runTest {
        val bridge = FakeInputBridge()
        val suggest = StubSuggestionEngine()
        val learned = mutableListOf<String>()
        val controller = createController(this, bridge, suggest, learnedWords = learned)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)

        bridge.commitText("привет")
        controller.onKeyTap(KeyAction.Space, nowMs = 1000L)
        controller.onKeyTap(KeyAction.Space, nowMs = 1200L)
        assertEquals("привет. ", bridge.fullText)

        // Switch to password field
        controller.onStartInput(
            InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_VARIATION_PASSWORD,
            ImeOptionFlags.IME_ACTION_DONE,
        )
        assertEquals(PrivacyMode.PASSWORD_FIELD, controller.uiState.value.policy.mode)
        assertFalse(controller.uiState.value.policy.useIncognitoTheme)
        assertTrue(controller.uiState.value.suggestions.isEmpty())

        // Toggle manual incognito on normal field -> isolates reads and writes
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)
        controller.onToggleIncognito()
        assertTrue(controller.uiState.value.policy.useIncognitoTheme)
        controller.onKeyTap(KeyAction.Character("п"))
        advanceUntilIdle()
        assertEquals(false, suggest.lastAllowUserHistory)
        controller.onKeyTap(KeyAction.Space)
        assertTrue("Incognito must not learn words", learned.isEmpty())
    }

    @Test
    fun capsLockPersistsAcrossSpaceAndSuggestionTapAndFinishInputResetsPolicy() = runTest {
        val bridge = FakeInputBridge()
        val controller = createController(this, bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)

        // Double tap Shift -> CAPS_LOCK
        controller.onKeyTap(KeyAction.Shift, nowMs = 100L)
        controller.onKeyTap(KeyAction.Shift, nowMs = 250L)
        assertEquals(ShiftState.CAPS_LOCK, controller.uiState.value.shiftState)

        controller.onKeyTap(KeyAction.Character("П"))
        controller.onKeyTap(KeyAction.Space, nowMs = 500L)
        assertEquals("CAPS_LOCK must remain active after Space", ShiftState.CAPS_LOCK, controller.uiState.value.shiftState)

        controller.onSuggestionTap(SuggestionCandidate("ПРИВЕТ", 10.0))
        assertEquals("CAPS_LOCK must remain active after suggestion tap", ShiftState.CAPS_LOCK, controller.uiState.value.shiftState)

        // Plain Backspace clears stale undoRestoreText
        controller.onBackspaceSwipeDeleteWord()
        assertTrue(controller.uiState.value.undoRestoreText != null)
        controller.onKeyTap(KeyAction.Backspace)
        assertNull("Plain Backspace must clear stale undoRestoreText", controller.uiState.value.undoRestoreText)

        // Password policy resets on onFinishInput
        controller.onStartInput(
            InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_VARIATION_PASSWORD,
            ImeOptionFlags.IME_ACTION_DONE,
        )
        assertEquals(PrivacyMode.PASSWORD_FIELD, controller.uiState.value.policy.mode)
        controller.onFinishInput()
        assertEquals(PrivacyMode.NORMAL, controller.uiState.value.policy.mode)
    }

    @Test
    fun initialSettingsApplySavedEnglishActiveLanguage() = runTest {
        val bridge = FakeInputBridge()
        val controller = KlaviaInputController(
            scope = this,
            suggestionEngine = StubSuggestionEngine(),
            glideDecoder = StubGlideDecoder(),
            onWordCommitted = { _, _, _, _, _ -> },
            onSwitchSystemIme = {},
        )
        controller.attachBridge(bridge)
        controller.updateSettings(
            KlaviaSettings(
                enabledLanguages = listOf(KeyboardLanguage.RU, KeyboardLanguage.EN),
                activeLanguage = KeyboardLanguage.EN,
            ),
        )
        assertEquals(KeyboardLanguage.EN, controller.uiState.value.language)
    }
}
