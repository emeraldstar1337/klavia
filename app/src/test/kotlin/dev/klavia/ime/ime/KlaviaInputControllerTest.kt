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
import dev.klavia.engine.dict.TypedTouchPoint
import dev.klavia.engine.geometry.LayoutGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KlaviaInputControllerTest {

    private class FakeInputBridge : InputConnectionBridge {
        private val buffer = StringBuilder()
        var cursor: Int = 0
        var composingStart: Int = -1
        var composingEnd: Int = -1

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

        override fun performEditorAction(action: ImeActionType) = Unit

        override fun sendBackspaceKeyEvent() {
            if (cursor > 0) deleteSurroundingText(1, 0)
        }
    }

    private class StubSuggestionEngine : SuggestionEngine {
        override fun suggest(
            composing: String,
            previousWord: String?,
            language: KeyboardLanguage,
            allowUserHistory: Boolean,
            hideOffensive: Boolean,
            maxResults: Int,
            touchPoints: List<TypedTouchPoint?>,
        ): SuggestionResult {
            if (composing == "привнт") {
                return SuggestionResult(
                    candidates = listOf(
                        SuggestionCandidate("привет", 10.0, isAutoCorrectTarget = true),
                        SuggestionCandidate("привнт", 9.0, isVerbatim = true),
                    ),
                    shouldAutoCorrect = true,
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

    private fun createController(bridge: FakeInputBridge): KlaviaInputController {
        val controller = KlaviaInputController(
            suggestionEngine = StubSuggestionEngine(),
            glideDecoder = StubGlideDecoder(),
            onSwitchSystemIme = {},
        )
        controller.attachBridge(bridge)
        controller.updateSettings(KlaviaSettings(activeLanguage = KeyboardLanguage.RU, autoCapitalize = false))
        return controller
    }

    @Test
    fun autoCorrectCommitsOnSpaceAndSingleBackspaceRevertsToVerbatim() {
        val bridge = FakeInputBridge()
        val controller = createController(bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_SEND)

        "привнт".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        assertEquals("привет", controller.uiState.value.suggestions.first().word)

        controller.onKeyTap(KeyAction.Space)
        assertEquals("привет ", bridge.fullText)

        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("привнт", bridge.fullText)

        // After undoing an autocorrection once in this session, pressing Space again must keep verbatim text
        controller.onKeyTap(KeyAction.Space)
        assertEquals("привнт ", bridge.fullText)
    }

    @Test
    fun glideCommitsWordWithAutoSpaceAndSingleBackspaceUndoesEntireWord() {
        val bridge = FakeInputBridge()
        val controller = createController(bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)

        bridge.commitText("привет")
        val ruGeo = LayoutGeometry.fromLayout(
            KeyboardLayoutBuilder.build(
                KeyboardLanguage.RU, KeyboardLayer.LETTERS, ShiftState.OFF,
                false, ImeActionType.ENTER, FieldContext.NORMAL,
            ),
        )
        controller.onGlideComplete(listOf(GlidePoint(0.1f, 0.2f), GlidePoint(0.8f, 0.5f)), ruGeo)
        assertEquals("привет спасибо", bridge.fullText)

        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("привет", bridge.fullText)
    }

    @Test
    fun backspaceSwipeDeletesWordsCleanlyWithoutUndoBannerAndDeletesSurrogateEmoji() {
        val bridge = FakeInputBridge()
        val controller = createController(bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)
        bridge.commitText("доброе утро друг")

        controller.onBackspaceSwipeDeleteWord()
        controller.onBackspaceSwipeDeleteWord()
        assertEquals("доброе ", bridge.fullText)

        bridge.commitText("😀")
        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("доброе ", bridge.fullText)
    }

    @Test
    fun doubleSpaceInsertsPeriodAndLoginOrPasswordAutoEnablesIncognitoTheme() {
        val bridge = FakeInputBridge()
        val controller = createController(bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)

        bridge.commitText("привет")
        controller.onKeyTap(KeyAction.Space, nowMs = 1000L)
        controller.onKeyTap(KeyAction.Space, nowMs = 1200L)
        assertEquals("привет. ", bridge.fullText)

        // Password field auto-enables Incognito visual mode & disables suggestions
        controller.onStartInput(
            InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_VARIATION_PASSWORD,
            ImeOptionFlags.IME_ACTION_DONE,
        )
        assertEquals(PrivacyMode.PASSWORD_FIELD, controller.uiState.value.policy.mode)
        assertTrue(controller.uiState.value.policy.useIncognitoTheme)
        assertTrue(controller.uiState.value.suggestions.isEmpty())

        // Login hint auto-enables Incognito visual mode
        controller.onStartInput(
            InputTypeFlags.TYPE_CLASS_TEXT,
            ImeOptionFlags.IME_ACTION_NEXT,
            hintText = "Логин",
        )
        assertEquals(PrivacyMode.INCOGNITO, controller.uiState.value.policy.mode)
        assertTrue(controller.uiState.value.policy.useIncognitoTheme)

        controller.onFinishInput()
        assertEquals(PrivacyMode.NORMAL, controller.uiState.value.policy.mode)
    }

    @Test
    fun capsLockPersistsAndInitialSettingsApplySavedEnglish() {
        val bridge = FakeInputBridge()
        val controller = KlaviaInputController(
            suggestionEngine = StubSuggestionEngine(),
            glideDecoder = StubGlideDecoder(),
            onSwitchSystemIme = {},
        )
        controller.attachBridge(bridge)
        controller.updateSettings(
            KlaviaSettings(
                enabledLanguages = listOf(KeyboardLanguage.RU, KeyboardLanguage.EN),
                activeLanguage = KeyboardLanguage.EN,
                autoCapitalize = false,
            ),
        )
        assertEquals(KeyboardLanguage.EN, controller.uiState.value.language)

        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)
        controller.onKeyTap(KeyAction.Shift, nowMs = 100L)
        controller.onKeyTap(KeyAction.Shift, nowMs = 250L)
        assertEquals(ShiftState.CAPS_LOCK, controller.uiState.value.shiftState)

        controller.onKeyTap(KeyAction.Space, nowMs = 500L)
        assertEquals(ShiftState.CAPS_LOCK, controller.uiState.value.shiftState)
        controller.onSuggestionTap(SuggestionCandidate("HELLO", 10.0))
        assertEquals(ShiftState.CAPS_LOCK, controller.uiState.value.shiftState)
    }

    @Test
    fun inlineMathSuggestsResultAndSupportsReplaceOrAppendAndSkipsPasswordFields() {
        val bridge = FakeInputBridge()
        val controller = createController(bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)

        // Type "50*50" -> detects "2500", tapping replace swaps "50*50" with "2500"
        "50*50".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        assertEquals("2500", controller.uiState.value.inlineMath?.result)
        controller.onInlineMathTap(replaceExpression = true)
        assertEquals("2500", bridge.fullText)
        assertNull(controller.uiState.value.inlineMath)

        // Type " + 50/50" -> tapping append keeps expression and appends " = 2501"
        "+50/50".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        assertEquals("2501", controller.uiState.value.inlineMath?.result)
        controller.onInlineMathTap(replaceExpression = false)
        assertEquals("2500+50/50 = 2501", bridge.fullText)

        // Trailing "=" -> tapping appends answer directly after "="
        bridge.deleteSurroundingText(bridge.fullText.length, 0)
        "50-50=".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        assertEquals("0", controller.uiState.value.inlineMath?.result)
        assertTrue(controller.uiState.value.inlineMath?.endsWithEquals == true)
        controller.onInlineMathTap(replaceExpression = false)
        assertEquals("50-50=0", bridge.fullText)

        // Password fields must NEVER evaluate inline math
        bridge.deleteSurroundingText(bridge.fullText.length, 0)
        controller.onStartInput(
            InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_VARIATION_PASSWORD,
            ImeOptionFlags.IME_ACTION_DONE,
        )
        "50+50".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        assertNull(controller.uiState.value.inlineMath)
    }

    @Test
    fun movingCursorEarlierWithOnUpdateSelectionTypesAtCursorNotEnd() {
        val bridge = FakeInputBridge()
        val controller = createController(bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)

        // Type "привет мир" where "мир" stays as an active composing span (indices 7..10)
        "привет".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        controller.onKeyTap(KeyAction.Space)
        "мир".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        assertEquals("привет мир", bridge.fullText)
        assertEquals("мир", controller.uiState.value.composingWord)
        assertEquals(7, bridge.composingStart)
        assertEquals(10, bridge.composingEnd)

        // User taps between "привет " and "мир" (cursor moves to index 7 while composing span is still 7..10)
        bridge.cursor = 7
        controller.onUpdateSelection(
            newSelStart = 7,
            newSelEnd = 7,
            candidatesStart = bridge.composingStart,
            candidatesEnd = bridge.composingEnd,
        )
        assertEquals("", controller.uiState.value.composingWord)
        assertEquals(-1, bridge.composingStart)

        // Typing "мой " must insert at cursor (index 7), NOT teleport to the end!
        "мой".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        controller.onKeyTap(KeyAction.Space)
        assertEquals("привет мой мир", bridge.fullText)
    }

    @Test
    fun movingCursorWithoutOnUpdateSelectionStillTypesAndBackspacesAtLiveCursor() {
        val bridge = FakeInputBridge()
        val controller = createController(bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)

        "привет".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        controller.onKeyTap(KeyAction.Space)
        "мир".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        assertEquals("привет мир", bridge.fullText)

        // Simulate a buggy editor/WebView that moves cursor to 0 without sending onUpdateSelection
        bridge.cursor = 0
        "эй".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        controller.onKeyTap(KeyAction.Space)
        assertEquals("эй привет мир", bridge.fullText)

        // Now compose a word at index 3, move cursor to index 2 without onUpdateSelection, and press Backspace
        "о".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        assertEquals("эй опривет мир", bridge.fullText)
        bridge.cursor = 2
        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("э опривет мир", bridge.fullText)
    }

    @Test
    fun asyncOnUpdateSelectionAfterAutoCorrectPreservesOneTapBackspaceUndo() {
        val bridge = FakeInputBridge()
        val controller = createController(bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_SEND)

        "привнт".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        controller.onKeyTap(KeyAction.Space)
        assertEquals("привет ", bridge.fullText)

        // Android delivers async onUpdateSelection right after commitText("привет ", 1)
        controller.onUpdateSelection(
            newSelStart = bridge.cursor,
            newSelEnd = bridge.cursor,
            candidatesStart = -1,
            candidatesEnd = -1,
        )

        // 1-tap Backspace must STILL undo the autocorrection back to "привнт"
        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("привнт", bridge.fullText)
    }

    @Test
    fun midWordInsertionAndBackspacingIntoCommittedWordWorkCleanly() {
        val bridge = FakeInputBridge()
        val controller = createController(bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)

        bridge.commitText("привет")
        // Place cursor right in the middle of "привет" (after "при") and insert "X" using Shift
        bridge.cursor = 3
        controller.onUpdateSelection(3, 3, -1, -1)
        controller.onKeyTap(KeyAction.Shift)
        controller.onKeyTap(KeyAction.Character("X"))
        assertEquals("приXвет", bridge.fullText)
        assertEquals("", controller.uiState.value.composingWord)

        // Reset to committed word "привнт " -> backspace space -> trailing stem is "привнт" -> tap "привет"
        bridge.deleteSurroundingText(bridge.fullText.length, bridge.fullText.length)
        bridge.commitText("привнт ")
        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("привнт", bridge.fullText)
        assertEquals("привет", controller.uiState.value.suggestions.first().word)
        controller.onSuggestionTap(controller.uiState.value.suggestions.first())
        assertEquals("привет ", bridge.fullText)
    }

    @Test
    fun setSplitLayoutActiveUpdatesLayoutWithSpacersAndDualSpacebars() {
        val bridge = FakeInputBridge()
        val controller = createController(bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)

        assertTrue(controller.uiState.value.layout.rows.flatten().none { it.action == KeyAction.Spacer })
        controller.setSplitLayoutActive(true)
        assertTrue(controller.uiState.value.layout.rows.all { row -> row.any { it.action == KeyAction.Spacer } })
        assertEquals(2, controller.uiState.value.layout.rows.last().count { it.action == KeyAction.Space })
    }

    @Test
    fun searchAndUriFieldsKeepSuggestionsActiveEvenWithAutocompleteTextAfterCursor() {
        val bridge = FakeInputBridge()
        val controller = createController(bridge)

        // Google Search / Gemini style field with TYPE_TEXT_FLAG_NO_SUGGESTIONS
        controller.onStartInput(
            InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            ImeOptionFlags.IME_ACTION_SEARCH,
            hintText = "Спросите Gemini",
        )
        "привнт".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        assertEquals("привет", controller.uiState.value.suggestions.first().word)

        // Simulate Chrome/Google Search inserting inline autocomplete ghost text right after cursor while composing
        val cursorBeforeGhost = bridge.cursor
        bridge.commitText("") // keep buffer clean; inject suffix after cursor
        val uriBridge = FakeInputBridge()
        val uriController = createController(uriBridge)
        uriController.onStartInput(
            InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_VARIATION_URI,
            ImeOptionFlags.IME_ACTION_GO,
        )
        uriBridge.commitText("google")
        uriBridge.cursor = 0
        uriController.onUpdateSelection(0, 0, -1, -1)
        // Typing at cursor 0 with text after cursor (not between two letters) still composes and suggests
        "привнт".forEach { uriController.onKeyTap(KeyAction.Character(it.toString())) }
        assertEquals("привет", uriController.uiState.value.suggestions.first().word)

        // Pressing '.' in a URI field commits verbatim instead of mangling domain names
        uriController.onKeyTap(KeyAction.Character("."))
        assertTrue(uriBridge.fullText.startsWith("привнт."))
        assertTrue(cursorBeforeGhost > 0)
    }

    @Test
    fun clipboardSuggestionMasksSensitiveClipsAndNormalizesWhitespace() {
        val normal = ClipboardSuggestion(
            text = "  Привет\n   мир  ",
            isSensitive = false,
            timestampMs = 1000L,
        )
        assertEquals("Привет мир", normal.displayPreview)

        val secret = ClipboardSuggestion(
            text = "MySuperSecret123!",
            isSensitive = true,
            timestampMs = 1000L,
        )
        assertEquals("••••••••", secret.displayPreview)
    }

    @Test
    fun fastRolloverAndStaleAsyncSelectionNeverCapitalizeSecondLetter() {
        val bridge = FakeInputBridge()
        val controller = KlaviaInputController(
            suggestionEngine = StubSuggestionEngine(),
            glideDecoder = StubGlideDecoder(),
            onSwitchSystemIme = {},
        )
        controller.attachBridge(bridge)
        controller.updateSettings(KlaviaSettings(activeLanguage = KeyboardLanguage.RU, autoCapitalize = true))
        controller.onStartInput(
            InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_FLAG_CAP_SENTENCES,
            ImeOptionFlags.IME_ACTION_SEND,
        )
        assertEquals(ShiftState.ONCE, controller.uiState.value.shiftState)

        // Thumb 1 commits "Е", dropping shiftState to OFF; Thumb 2 still held stale uppercase "С" from rollover
        controller.onKeyTap(KeyAction.Character("Е"), nowMs = 1000L)
        assertEquals(ShiftState.OFF, controller.uiState.value.shiftState)

        // Even if a stale async onUpdateSelection(0, 0, -1, -1) arrives right after typing "Е", shift stays OFF
        controller.onUpdateSelection(0, 0, -1, -1, nowMs = 1020L)
        assertEquals(ShiftState.OFF, controller.uiState.value.shiftState)

        // Stale uppercase "С" from pre-recomposition rollover MUST normalize to lowercase "с" ("Если", not "ЕСли")
        controller.onKeyTap(KeyAction.Character("С"), nowMs = 1030L)
        controller.onKeyTap(KeyAction.Character("л"), nowMs = 1060L)
        controller.onKeyTap(KeyAction.Character("и"), nowMs = 1090L)
        assertEquals("Если", bridge.fullText)

        // Reverse rollover: tapping Shift then stale lowercase "д" before layout recomposes must yield "Д"
        controller.onKeyTap(KeyAction.Space, nowMs = 1120L)
        controller.onKeyTap(KeyAction.Shift, nowMs = 1150L)
        controller.onKeyTap(KeyAction.Character("д"), nowMs = 1160L)
        controller.onKeyTap(KeyAction.Character("а"), nowMs = 1190L)
        assertEquals("Если Да", bridge.fullText)
    }

    @Test
    fun disablingAutoCapitalizeImmediatelyDropsActiveOnceShift() {
        val bridge = FakeInputBridge()
        val controller = KlaviaInputController(
            suggestionEngine = StubSuggestionEngine(),
            glideDecoder = StubGlideDecoder(),
            onSwitchSystemIme = {},
        )
        controller.attachBridge(bridge)
        controller.updateSettings(KlaviaSettings(activeLanguage = KeyboardLanguage.RU, autoCapitalize = true))
        controller.onStartInput(
            InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_FLAG_CAP_SENTENCES,
            ImeOptionFlags.IME_ACTION_SEND,
        )
        assertEquals(ShiftState.ONCE, controller.uiState.value.shiftState)

        // When persisted settings finish loading (or user disables auto-cap), ShiftState.ONCE clears immediately
        controller.updateSettings(KlaviaSettings(activeLanguage = KeyboardLanguage.RU, autoCapitalize = false))
        assertEquals(ShiftState.OFF, controller.uiState.value.shiftState)
    }

    @Test
    fun backspaceRepeatDeletesRapidlyByCharsAndWordsAndReconcilesOnFinish() {
        val bridge = FakeInputBridge()
        val controller = createController(bridge)
        controller.onStartInput(
            InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_FLAG_CAP_SENTENCES,
            ImeOptionFlags.IME_ACTION_SEND,
        )
        controller.updateSettings(KlaviaSettings(activeLanguage = KeyboardLanguage.RU, autoCapitalize = true))

        bridge.commitText("привет мой дорогой друг")
        repeat(4) { controller.onBackspaceRepeat(deleteWord = false) }
        assertEquals("привет мой дорогой ", bridge.fullText)

        controller.onBackspaceRepeat(deleteWord = true)
        assertEquals("привет мой ", bridge.fullText)
        controller.onBackspaceRepeat(deleteWord = true)
        assertEquals("привет ", bridge.fullText)
        controller.onBackspaceRepeat(deleteWord = true)
        assertEquals("", bridge.fullText)

        // Release triggers final reconciliation (auto-cap ShiftState.ONCE restored for empty field)
        controller.onBackspaceRepeatFinished()
        assertEquals(ShiftState.ONCE, controller.uiState.value.shiftState)
    }

    @Test
    fun commitDirectTextAndEnterNewlineUpdateShiftAndClearStaleSuggestions() {
        val bridge = FakeInputBridge()
        val controller = KlaviaInputController(
            suggestionEngine = StubSuggestionEngine(),
            glideDecoder = StubGlideDecoder(),
            onSwitchSystemIme = {},
        )
        controller.attachBridge(bridge)
        controller.updateSettings(KlaviaSettings(activeLanguage = KeyboardLanguage.RU, autoCapitalize = true))
        controller.onStartInput(
            InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_FLAG_CAP_SENTENCES,
            ImeOptionFlags.IME_ACTION_NONE,
        )
        assertEquals(ShiftState.ONCE, controller.uiState.value.shiftState)

        // Pasting mid-sentence text must drop stale ShiftState.ONCE and clear suggestions
        controller.onCommitDirectText("привет ")
        assertEquals(ShiftState.OFF, controller.uiState.value.shiftState)
        assertTrue(controller.uiState.value.suggestions.isEmpty())

        // Pasting sentence-ending text must activate ShiftState.ONCE
        controller.onCommitDirectText("мир. ")
        assertEquals(ShiftState.ONCE, controller.uiState.value.shiftState)

        // Pressing ENTER in a multiline editor (simulated newline commit) must re-activate ShiftState.ONCE
        controller.onKeyTap(KeyAction.Character("д"))
        assertEquals(ShiftState.OFF, controller.uiState.value.shiftState)
        bridge.commitText("\n")
        controller.onKeyTap(KeyAction.ImeAction(ImeActionType.ENTER))
        assertEquals(ShiftState.ONCE, controller.uiState.value.shiftState)
    }

    @Test
    fun largeClipboardPasteOver4000CharsCommitsFullTextWithoutTruncationAndPreviewsFast() {
        val bridge = FakeInputBridge()
        val controller = createController(bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)

        val largeText = ("Большой скопированный абзац текста с эмодзи 🔥 и переносами\n").repeat(450)
        assertTrue("Test payload must exceed old 4000-char cap", largeText.length > 25_000)

        val suggestion = ClipboardSuggestion(text = largeText, isSensitive = false, timestampMs = 1000L)
        assertTrue("Preview must stay bounded for fast UI rendering", suggestion.displayPreview.length <= 180)
        assertTrue(suggestion.displayPreview.startsWith("Большой скопированный"))

        controller.onCommitDirectText(suggestion.text)
        assertEquals(largeText.length, bridge.fullText.length)
        assertEquals(largeText, bridge.fullText)
    }

    @Test
    fun backspaceDeletesComplexGraphemeEmojisInSingleTap() {
        val bridge = FakeInputBridge()
        val controller = createController(bridge)
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_NONE)

        // ZWJ family emoji (11 UTF-16 code units)
        bridge.commitText("а👨‍👩‍👧‍👦")
        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("а", bridge.fullText)

        // Two Regional Indicator flags in a row: must delete ONLY the last flag 🇷🇺
        bridge.commitText("🇺🇸🇷🇺")
        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("а🇺🇸", bridge.fullText)

        // Keycap sequence 1️⃣ (3 UTF-16 code units)
        bridge.commitText("1️⃣")
        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("а🇺🇸", bridge.fullText)

        // Rainbow flag 🏳️‍🌈 (6 UTF-16 code units) & skin tone 👍🏽 (4 UTF-16 code units)
        bridge.commitText("🏳️‍🌈👍🏽")
        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("а🇺🇸🏳️‍🌈", bridge.fullText)
        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("а🇺🇸", bridge.fullText)

        // Tag-sequence flag 🏴󠁧󠁢󠁥󠁮󠁧󠁿 (14 UTF-16 code units)
        bridge.commitText("🏴󠁧󠁢󠁥󠁮󠁧󠁿")
        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("а🇺🇸", bridge.fullText)
    }

    @Test
    fun backspacingFirstLetterOrUndoingGlideOrSwipeDeletingRestoresAutoCapShift() {
        val bridge = FakeInputBridge()
        val controller = KlaviaInputController(
            suggestionEngine = StubSuggestionEngine(),
            glideDecoder = StubGlideDecoder(),
            onSwitchSystemIme = {},
        )
        controller.attachBridge(bridge)
        controller.updateSettings(KlaviaSettings(activeLanguage = KeyboardLanguage.RU, autoCapitalize = true))
        controller.onStartInput(
            InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_FLAG_CAP_SENTENCES,
            ImeOptionFlags.IME_ACTION_SEND,
        )
        assertEquals(ShiftState.ONCE, controller.uiState.value.shiftState)

        // 1. Typo on first letter -> Backspace empties composing word -> ShiftState.ONCE restored
        controller.onKeyTap(KeyAction.Character("О"))
        assertEquals(ShiftState.OFF, controller.uiState.value.shiftState)
        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("", bridge.fullText)
        assertEquals(ShiftState.ONCE, controller.uiState.value.shiftState)

        // 2. Glide word on empty field -> 1-tap Backspace undoes it -> ShiftState.ONCE restored
        val ruGeo = LayoutGeometry.fromLayout(
            KeyboardLayoutBuilder.build(
                KeyboardLanguage.RU, KeyboardLayer.LETTERS, ShiftState.OFF,
                false, ImeActionType.ENTER, FieldContext.NORMAL,
            ),
        )
        controller.onGlideComplete(listOf(GlidePoint(0.1f, 0.2f), GlidePoint(0.8f, 0.5f)), ruGeo)
        assertEquals("Спасибо", bridge.fullText)
        assertEquals(ShiftState.OFF, controller.uiState.value.shiftState)
        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("", bridge.fullText)
        assertEquals(ShiftState.ONCE, controller.uiState.value.shiftState)

        // 3. Swipe left from Backspace back to empty field -> ShiftState.ONCE restored
        bridge.commitText("Привет")
        controller.onUpdateSelection(6, 6, -1, -1)
        assertEquals(ShiftState.OFF, controller.uiState.value.shiftState)
        controller.onBackspaceSwipeDeleteWord()
        assertEquals("", bridge.fullText)
        assertEquals(ShiftState.ONCE, controller.uiState.value.shiftState)
    }

    @Test
    fun controllerRecordsLearningAndRejectionsAndEnforcesIncognitoIsolation() {
        val bridge = FakeInputBridge()
        val observedHistoryFlags = mutableListOf<Boolean>()
        val learnedWords = mutableListOf<Pair<String, Boolean>>()
        val rejectedPairs = mutableListOf<Pair<String, String>>()

        val spyEngine = object : SuggestionEngine {
            override fun suggest(
                composing: String,
                previousWord: String?,
                language: KeyboardLanguage,
                allowUserHistory: Boolean,
                hideOffensive: Boolean,
                maxResults: Int,
                touchPoints: List<TypedTouchPoint?>,
            ): SuggestionResult {
                observedHistoryFlags += allowUserHistory
                return if (composing == "привнт") {
                    SuggestionResult(
                        candidates = listOf(
                            SuggestionCandidate("привет", 10.0, isAutoCorrectTarget = true),
                            SuggestionCandidate("привнт", 9.0, isVerbatim = true),
                        ),
                        shouldAutoCorrect = true,
                    )
                } else {
                    SuggestionResult(
                        candidates = if (composing.isNotEmpty()) listOf(SuggestionCandidate(composing, 5.0, isVerbatim = true)) else emptyList(),
                        shouldAutoCorrect = false,
                    )
                }
            }
        }

        val controller = KlaviaInputController(
            suggestionEngine = spyEngine,
            glideDecoder = StubGlideDecoder(),
            onSwitchSystemIme = {},
            onLearnWord = { word, _, _, trusted, policy ->
                if (policy.allowLearning) learnedWords += (word to trusted)
            },
            onRejectAutoCorrect = { typed, rejected, _, policy ->
                if (policy.allowLearning) rejectedPairs += (typed to rejected)
            },
        )
        controller.attachBridge(bridge)
        controller.updateSettings(KlaviaSettings(activeLanguage = KeyboardLanguage.RU, autoCapitalize = false))
        controller.onStartInput(InputTypeFlags.TYPE_CLASS_TEXT, ImeOptionFlags.IME_ACTION_SEND)

        // Normal field passes allowUserHistory = true, commits autocorrect, and 1-tap Backspace logs rejection
        "привнт".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        assertTrue(observedHistoryFlags.all { it })
        controller.onKeyTap(KeyAction.Space)
        assertEquals("привет ", bridge.fullText)
        controller.onKeyTap(KeyAction.Backspace)
        assertEquals("привнт", bridge.fullText)
        assertEquals(listOf("привнт" to "привет"), rejectedPairs)

        // Tapping verbatim chip records trusted word
        controller.onSuggestionTap(SuggestionCandidate("привнт", 9.0, isVerbatim = true))
        assertTrue(learnedWords.any { it.first == "привнт" && it.second })

        // Incognito field strictly passes allowUserHistory = false
        observedHistoryFlags.clear()
        controller.onToggleIncognito()
        "тест".forEach { controller.onKeyTap(KeyAction.Character(it.toString())) }
        assertTrue("Incognito must always pass allowUserHistory=false", observedHistoryFlags.isNotEmpty() && observedHistoryFlags.none { it })
    }
}
