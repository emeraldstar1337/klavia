package dev.klavia.ime.ime

import androidx.compose.runtime.Immutable
import dev.klavia.core.calc.CalculatorEvaluator
import dev.klavia.core.calc.InlineMathMatch
import dev.klavia.core.layout.KeyboardLayoutBuilder
import dev.klavia.core.model.ActivePanel
import dev.klavia.core.model.AutoCapMode
import dev.klavia.core.model.FieldContext
import dev.klavia.core.model.ImeActionType
import dev.klavia.core.model.InputPolicy
import dev.klavia.core.model.InputPolicyResolver
import dev.klavia.core.model.KeyAction
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.core.model.KeyboardLayer
import dev.klavia.core.model.KeyboardLayout
import dev.klavia.core.model.KlaviaSettings
import dev.klavia.core.model.PrivacyMode
import dev.klavia.core.model.ShiftState
import dev.klavia.engine.dict.GlideDecoder
import dev.klavia.engine.dict.GlidePoint
import dev.klavia.engine.dict.SuggestionCandidate
import dev.klavia.engine.dict.SuggestionEngine
import dev.klavia.engine.dict.TypedTouchPoint
import dev.klavia.engine.geometry.LayoutGeometry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Immutable
data class KeyboardUiState(
    val language: KeyboardLanguage = KeyboardLanguage.RU,
    val layer: KeyboardLayer = KeyboardLayer.LETTERS,
    val shiftState: ShiftState = ShiftState.OFF,
    val imeAction: ImeActionType = ImeActionType.ENTER,
    val fieldContext: FieldContext = FieldContext.NORMAL,
    val activePanel: ActivePanel = ActivePanel.KEYBOARD,
    val showMasterMenu: Boolean = false,
    val manualIncognito: Boolean = false,
    val policy: InputPolicy = InputPolicy(
        mode = PrivacyMode.NORMAL,
        allowLearning = true,
        allowPersonalRead = true,
        allowSuggestions = true,
        allowGlide = true,
        allowClipboardCapture = true,
        useIncognitoTheme = false,
    ),
    val composingWord: String = "",
    val suggestions: List<SuggestionCandidate> = emptyList(),
    val shouldAutoCorrect: Boolean = false,
    val inlineMath: InlineMathMatch? = null,
    val layout: KeyboardLayout = KeyboardLayoutBuilder.build(
        language = KeyboardLanguage.RU,
        layer = KeyboardLayer.LETTERS,
        shiftState = ShiftState.OFF,
        showNumberRow = false,
        imeAction = ImeActionType.ENTER,
        fieldContext = FieldContext.NORMAL,
    ),
)

class KlaviaInputController(
    private val suggestionEngine: SuggestionEngine,
    private val glideDecoder: GlideDecoder,
    private val onSwitchSystemIme: () -> Unit,
    private val onLanguageChanged: (KeyboardLanguage) -> Unit = {},
    private val onLearnWord: (
        word: String,
        previousWord: String?,
        language: KeyboardLanguage,
        trustedImmediately: Boolean,
        policy: InputPolicy,
    ) -> Unit = { _, _, _, _, _ -> },
    private val onRejectAutoCorrect: (
        typedWord: String,
        rejectedCandidate: String,
        language: KeyboardLanguage,
        policy: InputPolicy,
    ) -> Unit = { _, _, _, _ -> },
) {
    private val _uiState = MutableStateFlow(KeyboardUiState())
    val uiState: StateFlow<KeyboardUiState> = _uiState.asStateFlow()

    private var bridge: InputConnectionBridge? = null
    private var settings: KlaviaSettings = KlaviaSettings()
    private var hasAppliedInitialSettings: Boolean = false
    private var currentInputType: Int = 0
    private var currentImeOptions: Int = 0
    private var currentHintText: String? = null
    private var currentAutofillHints: List<String> = emptyList()
    private var autoCapMode: AutoCapMode = AutoCapMode.SENTENCES

    private var lastShiftTapMs: Long = 0L
    private var lastSpaceTapMs: Long = 0L
    private var lastComposingWriteMs: Long = 0L
    private var lastAutoCorrection: AutoCorrectionRecord? = null
    private var lastGlidedWord: GlidedWordRecord? = null
    // Purely in-memory per-session reject set (cleared on finishInput; zero disk persistence)
    private val sessionIgnoredWords = HashSet<String>()
    // Parallel normalized touch points (x, y) for each character in composingWord (AOSP spatial model)
    private val composingTouches = ArrayList<TypedTouchPoint?>(24)
    // Committed trailing word currently shown in suggestions when user edits end of an existing word
    private var attachedStemWord: String = ""
    // Cached previous word for the active composing session (avoids repeating Binder IPC on every letter)
    private var cachedPreviousWord: String? = null
    private var hasCachedPreviousWord: Boolean = false
    // Dynamic split-layout state pushed from IME screen width + settings
    private var splitLayoutActive: Boolean = false

    private data class AutoCorrectionRecord(
        val original: String,
        val corrected: String,
        val trailingSeparator: String,
    )

    private data class GlidedWordRecord(
        val word: String,
        val addedLeadingSpace: Boolean,
    )

    fun setSplitLayoutActive(active: Boolean) {
        if (splitLayoutActive == active) return
        splitLayoutActive = active
        _uiState.update { state ->
            state.copy(
                layout = rebuildLayout(state.language, state.layer, state.shiftState, state.imeAction, state.fieldContext),
            )
        }
    }

    /**
     * Called from InputMethodService.onUpdateSelection whenever cursor or selection moves in the editor.
     * Prevents the classic Android IME bug where tapping earlier in a message keeps an old composing span
     * active at the end of the text and teleports new keystrokes back to the end.
     */
    fun onUpdateSelection(
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val state = _uiState.value
        val ic = bridge
        val hasRangeSelection = newSelStart != newSelEnd

        if (state.composingWord.isNotEmpty()) {
            val noCandidateSpan = candidatesStart < 0 || candidatesEnd < 0
            val movedOutsideComposing =
                hasRangeSelection ||
                    noCandidateSpan ||
                    newSelStart != candidatesEnd
            if (movedOutsideComposing) {
                val before64 = if (!hasRangeSelection && ic != null) ic.getTextBeforeCursor(64) else ""
                // Ignore stale pre-keystroke async onUpdateSelection(0, 0, -1, -1) or editors that
                // haven't echoed the composing span yet while the live text before cursor still matches:
                // otherwise typing the first capital letter quickly ("Если") gets flipped back to
                // ShiftState.ONCE and capitalizes the second letter ("ЕСли").
                val isStaleAsyncEvent = !hasRangeSelection &&
                    noCandidateSpan &&
                    (before64.endsWith(state.composingWord) ||
                        (newSelStart == 0 && before64.isEmpty() && (nowMs - lastComposingWriteMs) in 0L..120L))
                if (isStaleAsyncEvent) {
                    return
                }
                ic?.finishComposingText()
                composingTouches.clear()
                attachedStemWord = ""
                hasCachedPreviousWord = false
                cachedPreviousWord = null
                lastAutoCorrection = null
                lastGlidedWord = null
                val nextShift = if (state.shiftState == ShiftState.CAPS_LOCK) {
                    ShiftState.CAPS_LOCK
                } else {
                    computeAutoCapShiftFromBefore(state.layer, before64)
                }
                val math = detectInlineMathFromBefore(state.policy.mode, before64)
                _uiState.update {
                    it.copy(
                        composingWord = "",
                        shiftState = nextShift,
                        suggestions = emptyList(),
                        shouldAutoCorrect = false,
                        inlineMath = math,
                        layout = if (nextShift != it.shiftState) {
                            rebuildLayout(it.language, it.layer, nextShift, it.imeAction, it.fieldContext)
                        } else {
                            it.layout
                        },
                    )
                }
            }
        } else {
            hasCachedPreviousWord = false
            cachedPreviousWord = null
            var clearSuggestions = hasRangeSelection

            // Single Binder IPC read reused across undo checks, attached-stem check, auto-cap, and inline math
            val before64 = if (!hasRangeSelection && ic != null) ic.getTextBeforeCursor(64) else ""

            // Keep lastAutoCorrection only if cursor is still immediately after the auto-corrected text
            lastAutoCorrection?.let { rec ->
                val expected = rec.corrected + rec.trailingSeparator
                if (hasRangeSelection || !before64.endsWith(expected)) {
                    lastAutoCorrection = null
                }
            }

            // Keep lastGlidedWord only if cursor is still immediately after the glided word
            lastGlidedWord?.let { rec ->
                val expected = (if (rec.addedLeadingSpace) " " else "") + rec.word
                if (hasRangeSelection || !before64.endsWith(expected)) {
                    lastGlidedWord = null
                }
            }

            // Keep attachedStemWord only if cursor is still at the end of that exact word
            if (attachedStemWord.isNotEmpty()) {
                val liveStem = if (!hasRangeSelection) extractTrailingWordFromBefore(before64) else null
                if (liveStem != attachedStemWord) {
                    attachedStemWord = ""
                    clearSuggestions = true
                }
            }

            val nextShift = if (state.shiftState == ShiftState.CAPS_LOCK) {
                ShiftState.CAPS_LOCK
            } else {
                computeAutoCapShiftFromBefore(state.layer, before64)
            }
            val nextMath = detectInlineMathFromBefore(state.policy.mode, before64)
            if (nextShift != state.shiftState || clearSuggestions || nextMath != state.inlineMath) {
                _uiState.update {
                    it.copy(
                        shiftState = nextShift,
                        suggestions = if (clearSuggestions) emptyList() else it.suggestions,
                        shouldAutoCorrect = if (clearSuggestions) false else it.shouldAutoCorrect,
                        inlineMath = nextMath,
                        layout = if (nextShift != it.shiftState) {
                            rebuildLayout(it.language, it.layer, nextShift, it.imeAction, it.fieldContext)
                        } else {
                            it.layout
                        },
                    )
                }
            }
        }
    }

    fun attachBridge(bridge: InputConnectionBridge?) {
        this.bridge = bridge
    }

    fun updateSettings(newSettings: KlaviaSettings) {
        val prevShowNum = settings.showNumberRow
        val prevAutoCap = settings.autoCapitalize
        val isInitialLoad = !hasAppliedInitialSettings
        hasAppliedInitialSettings = true
        settings = newSettings
        _uiState.update { state ->
            val validLang = when {
                isInitialLoad && newSettings.activeLanguage in newSettings.enabledLanguages -> newSettings.activeLanguage
                state.language in newSettings.enabledLanguages -> state.language
                else -> newSettings.activeLanguage
            }
            val nextShift = when {
                prevAutoCap == newSettings.autoCapitalize -> state.shiftState
                state.shiftState == ShiftState.CAPS_LOCK -> ShiftState.CAPS_LOCK
                !newSettings.autoCapitalize && state.shiftState == ShiftState.ONCE -> ShiftState.OFF
                newSettings.autoCapitalize && state.shiftState == ShiftState.OFF && state.composingWord.isEmpty() ->
                    computeAutoCapShift(state.layer)
                else -> state.shiftState
            }
            val nextSuggestions = if (!newSettings.showSuggestions || !state.policy.allowSuggestions) {
                emptyList()
            } else {
                state.suggestions
            }
            val layoutChanged = prevShowNum != newSettings.showNumberRow ||
                validLang != state.language ||
                nextShift != state.shiftState
            state.copy(
                language = validLang,
                shiftState = nextShift,
                suggestions = nextSuggestions,
                layout = if (layoutChanged) {
                    rebuildLayout(validLang, state.layer, nextShift, state.imeAction, state.fieldContext)
                } else {
                    state.layout
                },
            )
        }
    }

    fun onStartInput(
        inputType: Int,
        imeOptions: Int,
        hintText: String? = null,
        autofillHints: List<String> = emptyList(),
    ) {
        currentInputType = inputType
        currentImeOptions = imeOptions
        currentHintText = hintText
        currentAutofillHints = autofillHints
        lastAutoCorrection = null
        lastGlidedWord = null
        composingTouches.clear()
        attachedStemWord = ""
        hasCachedPreviousWord = false
        cachedPreviousWord = null

        val manualIncog = _uiState.value.manualIncognito
        val resolved = InputPolicyResolver.resolve(
            inputType = inputType,
            imeOptions = imeOptions,
            manualIncognito = manualIncog,
            hintText = hintText,
            autofillHints = autofillHints,
        )
        autoCapMode = resolved.autoCapMode

        val targetLang = when {
            resolved.preferLatin && KeyboardLanguage.EN in settings.enabledLanguages -> KeyboardLanguage.EN
            _uiState.value.language in settings.enabledLanguages -> _uiState.value.language
            else -> settings.activeLanguage
        }
        val initialShift = computeAutoCapShift(resolved.initialLayer)

        _uiState.update {
            it.copy(
                language = targetLang,
                layer = resolved.initialLayer,
                shiftState = initialShift,
                imeAction = resolved.imeAction,
                fieldContext = resolved.fieldContext,
                activePanel = ActivePanel.KEYBOARD,
                showMasterMenu = false,
                policy = resolved.policy,
                composingWord = "",
                suggestions = emptyList(),
                shouldAutoCorrect = false,
                inlineMath = null,
                layout = rebuildLayout(targetLang, resolved.initialLayer, initialShift, resolved.imeAction, resolved.fieldContext),
            )
        }

        if (resolved.policy.allowSuggestions && settings.showSuggestions && settings.nextWordPrediction) {
            refreshSuggestions(composing = "")
        }
        refreshInlineMath()
    }

    fun onFinishInput() {
        bridge?.finishComposingText()
        lastAutoCorrection = null
        lastGlidedWord = null
        composingTouches.clear()
        attachedStemWord = ""
        hasCachedPreviousWord = false
        cachedPreviousWord = null
        sessionIgnoredWords.clear()
        currentInputType = 0
        currentImeOptions = 0
        currentHintText = null
        currentAutofillHints = emptyList()
        val resetPolicy = InputPolicyResolver.resolve(0, 0, _uiState.value.manualIncognito).policy
        _uiState.update {
            it.copy(
                policy = resetPolicy,
                composingWord = "",
                suggestions = emptyList(),
                shouldAutoCorrect = false,
                inlineMath = null,
                activePanel = ActivePanel.KEYBOARD,
                showMasterMenu = false,
            )
        }
    }

    fun onToggleIncognito() {
        val nextManual = !_uiState.value.manualIncognito
        val resolved = InputPolicyResolver.resolve(
            inputType = currentInputType,
            imeOptions = currentImeOptions,
            manualIncognito = nextManual,
            hintText = currentHintText,
            autofillHints = currentAutofillHints,
        )
        _uiState.update { state ->
            state.copy(
                manualIncognito = nextManual,
                policy = resolved.policy,
                showMasterMenu = false,
                suggestions = emptyList(),
                shouldAutoCorrect = false,
            )
        }
        if (resolved.policy.allowSuggestions && settings.showSuggestions) {
            refreshSuggestions(_uiState.value.composingWord)
        }
    }

    fun onSetActivePanel(panel: ActivePanel) {
        if (panel != ActivePanel.KEYBOARD) {
            commitComposingVerbatim()
        }
        _uiState.update { it.copy(activePanel = panel, showMasterMenu = false) }
    }

    fun onToggleMasterMenu() {
        _uiState.update { it.copy(showMasterMenu = !it.showMasterMenu) }
    }

    fun onCommitDirectText(text: String) {
        commitComposingVerbatim()
        lastAutoCorrection = null
        lastGlidedWord = null
        attachedStemWord = ""
        hasCachedPreviousWord = false
        cachedPreviousWord = null
        composingTouches.clear()
        bridge?.commitText(text, 1)
        val state = _uiState.value
        val nextShift = if (state.shiftState == ShiftState.CAPS_LOCK) {
            ShiftState.CAPS_LOCK
        } else {
            computeAutoCapShift(state.layer)
        }
        _uiState.update {
            it.copy(
                shiftState = nextShift,
                suggestions = emptyList(),
                shouldAutoCorrect = false,
                layout = if (nextShift != it.shiftState) {
                    rebuildLayout(it.language, it.layer, nextShift, it.imeAction, it.fieldContext)
                } else {
                    it.layout
                },
            )
        }
        refreshInlineMath()
    }

    /**
     * Applies the detected inline math suggestion (e.g. `50*50` -> `2500` or `50*50 = 2500`).
     */
    fun onInlineMathTap(replaceExpression: Boolean) {
        val match = _uiState.value.inlineMath ?: return
        val ic = bridge ?: return
        commitComposingVerbatim()
        lastAutoCorrection = null
        lastGlidedWord = null
        composingTouches.clear()

        if (match.endsWithEquals) {
            ic.commitText(match.result, 1)
        } else if (replaceExpression) {
            val before = ic.getTextBeforeCursor(match.expression.length)
            if (before == match.expression) {
                ic.deleteSurroundingText(match.expression.length, 0)
                ic.commitText(match.result, 1)
            } else {
                ic.commitText(" = ${match.result}", 1)
            }
        } else {
            ic.commitText(" = ${match.result}", 1)
        }
        _uiState.update { it.copy(inlineMath = null) }
    }

    fun onKeyTap(
        action: KeyAction,
        nowMs: Long = System.currentTimeMillis(),
        touchPoint: TypedTouchPoint? = null,
    ) {
        when (action) {
            is KeyAction.Character -> handleCharacterTap(action.text, touchPoint, applyLiveShift = true, nowMs = nowMs)
            KeyAction.Space -> handleSpaceTap(nowMs)
            KeyAction.Backspace -> handleBackspaceTap()
            KeyAction.Shift -> handleShiftTap(nowMs)
            KeyAction.Globe -> handleGlobeTap()
            is KeyAction.SwitchLayer -> handleSwitchLayer(action.target)
            is KeyAction.ImeAction -> handleImeAction(action.actionType)
            KeyAction.Spacer -> Unit
        }
    }

    fun onLongPressAlternate(text: String) {
        handleCharacterTap(text, touchPoint = null, applyLiveShift = false)
    }

    /**
     * Lightweight high-speed repeat deletion while Backspace is held down.
     * Skips T9 suggestion lookups, inline math detection, and auto-cap queries until release
     * so holding Backspace deletes smoothly even inside heavy WebViews and chat apps.
     */
    fun onBackspaceRepeat(deleteWord: Boolean) {
        val ic = bridge ?: return
        val state = _uiState.value
        lastAutoCorrection = null
        lastGlidedWord = null
        attachedStemWord = ""
        hasCachedPreviousWord = false
        cachedPreviousWord = null

        if (state.composingWord.isNotEmpty()) {
            if (deleteWord) {
                composingTouches.clear()
                ic.commitText("", 1)
                _uiState.update {
                    it.copy(
                        composingWord = "",
                        suggestions = emptyList(),
                        shouldAutoCorrect = false,
                        inlineMath = null,
                    )
                }
            } else {
                val trimmed = removeLastCodePoint(state.composingWord)
                if (composingTouches.isNotEmpty()) {
                    composingTouches.removeAt(composingTouches.lastIndex)
                }
                if (trimmed.isEmpty()) {
                    composingTouches.clear()
                    ic.commitText("", 1)
                } else {
                    ic.setComposingText(trimmed, 1)
                }
                _uiState.update {
                    it.copy(
                        composingWord = trimmed,
                        suggestions = emptyList(),
                        shouldAutoCorrect = false,
                        inlineMath = null,
                    )
                }
            }
            return
        }

        if (deleteWord) {
            val before = ic.getTextBeforeCursor(48)
            if (before.isEmpty()) {
                ic.sendBackspaceKeyEvent()
            } else {
                var cut = before.length
                while (cut > 0 && before[cut - 1].isWhitespace()) cut--
                while (cut > 0 && !before[cut - 1].isWhitespace()) cut--
                val deleteLen = (before.length - cut).coerceAtLeast(1)
                ic.deleteSurroundingText(deleteLen, 0)
            }
        } else {
            val before = ic.getTextBeforeCursor(24)
            if (before.isEmpty()) {
                ic.sendBackspaceKeyEvent()
            } else {
                ic.deleteSurroundingText(lastGraphemeLength(before), 0)
            }
        }

        if (state.suggestions.isNotEmpty() || state.shouldAutoCorrect || state.inlineMath != null) {
            _uiState.update {
                it.copy(
                    suggestions = emptyList(),
                    shouldAutoCorrect = false,
                    inlineMath = null,
                )
            }
        }
    }

    /**
     * Reconciles auto-cap shift, trailing-word suggestions, and inline math once after Backspace hold ends.
     */
    fun onBackspaceRepeatFinished() {
        val ic = bridge ?: return
        val state = _uiState.value
        if (state.composingWord.isNotEmpty()) {
            if (state.policy.allowSuggestions && settings.showSuggestions) {
                refreshSuggestions(state.composingWord)
            }
            return
        }
        val before64 = ic.getTextBeforeCursor(64)
        val nextShift = if (state.shiftState == ShiftState.CAPS_LOCK) {
            ShiftState.CAPS_LOCK
        } else {
            computeAutoCapShiftFromBefore(state.layer, before64)
        }
        val charAfter = ic.getTextAfterCursor(1).firstOrNull()
        val trailingWord = if (charAfter == null || !charAfter.isLetter()) {
            extractTrailingWordFromBefore(before64)
        } else {
            null
        }
        val showStemSuggestions = trailingWord != null &&
            state.policy.allowSuggestions &&
            settings.showSuggestions &&
            state.layer == KeyboardLayer.LETTERS
        attachedStemWord = if (showStemSuggestions) trailingWord else ""
        val nextMath = detectInlineMathFromBefore(state.policy.mode, before64)
        _uiState.update {
            it.copy(
                shiftState = nextShift,
                suggestions = if (showStemSuggestions) it.suggestions else emptyList(),
                shouldAutoCorrect = false,
                inlineMath = nextMath,
                layout = if (nextShift != it.shiftState) {
                    rebuildLayout(it.language, it.layer, nextShift, it.imeAction, it.fieldContext)
                } else {
                    it.layout
                },
            )
        }
        if (showStemSuggestions) {
            refreshSuggestionsForCommittedStem(trailingWord)
        }
    }

    fun onSuggestionTap(candidate: SuggestionCandidate) {
        val state = _uiState.value
        val ic = bridge ?: return

        when {
            state.composingWord.isNotEmpty() -> {
                val tappedVerbatim = candidate.isVerbatim && candidate.word.equals(state.composingWord, ignoreCase = true)
                if (tappedVerbatim) {
                    sessionIgnoredWords.add(state.composingWord.lowercase())
                }
                val prevWord = if (hasCachedPreviousWord) {
                    cachedPreviousWord
                } else {
                    extractPreviousWord(ic, excludeComposingLen = state.composingWord.length)
                }
                onLearnWord(candidate.word, prevWord, state.language, tappedVerbatim, state.policy)
                ic.commitText(candidate.word + " ", 1)
                lastAutoCorrection = null
                lastGlidedWord = null
                composingTouches.clear()
                attachedStemWord = ""
            }
            attachedStemWord.isNotEmpty() -> {
                val stem = attachedStemWord
                val len = stem.length
                attachedStemWord = ""
                if (ic.getTextBeforeCursor(len) == stem) {
                    ic.deleteSurroundingText(len, 0)
                    val after = ic.getTextAfterCursor(1)
                    val trailingSpace = if (after.isNotEmpty() && after[0].isWhitespace()) "" else " "
                    ic.commitText(candidate.word + trailingSpace, 1)
                } else {
                    val before = ic.getTextBeforeCursor(1)
                    val prefixSpace = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
                    ic.commitText(prefixSpace + candidate.word + " ", 1)
                }
                lastAutoCorrection = null
                lastGlidedWord = null
            }
            lastGlidedWord != null -> {
                val rec = lastGlidedWord!!
                ic.deleteSurroundingText(rec.word.length, 0)
                val replacement = if (rec.word.firstOrNull()?.isUpperCase() == true) {
                    candidate.word.replaceFirstChar { it.uppercaseChar() }
                } else {
                    candidate.word
                }
                ic.commitText(replacement, 1)
                lastGlidedWord = rec.copy(word = replacement)
            }
            else -> {
                val before = ic.getTextBeforeCursor(1)
                val prefixSpace = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
                ic.commitText(prefixSpace + candidate.word + " ", 1)
            }
        }

        val nextShift = if (state.shiftState == ShiftState.CAPS_LOCK) {
            ShiftState.CAPS_LOCK
        } else {
            computeAutoCapShift(state.layer)
        }
        _uiState.update {
            it.copy(
                composingWord = "",
                shiftState = nextShift,
                layout = if (nextShift != it.shiftState) rebuildLayout(it.language, it.layer, nextShift, it.imeAction, it.fieldContext) else it.layout,
            )
        }
        if (state.policy.allowSuggestions && settings.showSuggestions && settings.nextWordPrediction) {
            refreshSuggestions(composing = "")
        }
    }

    fun onGlideComplete(points: List<GlidePoint>, geometry: LayoutGeometry) {
        val state = _uiState.value
        if (!state.policy.allowGlide || !settings.glideTypingEnabled || state.layer != KeyboardLayer.LETTERS) return
        val ic = bridge ?: return

        commitComposingVerbatim()
        val prevWord = extractPreviousWord(ic, excludeComposingLen = 0)
        val candidates = glideDecoder.decode(
            points = points,
            previousWord = prevWord,
            language = state.language,
            geometry = geometry,
            allowUserHistory = state.policy.allowPersonalRead,
            hideOffensive = settings.hideOffensiveWords,
            maxResults = 3,
        )
        val top = candidates.firstOrNull() ?: return

        val before = ic.getTextBeforeCursor(2)
        val needsSpace = before.isNotEmpty() && !before.last().isWhitespace() && before.last() !in setOf('(', '[', '{', '"', '«', '\n')
        fun applyGlideCase(word: String): String = when (state.shiftState) {
            ShiftState.CAPS_LOCK -> word.uppercase()
            ShiftState.ONCE -> word.replaceFirstChar { it.uppercaseChar() }
            ShiftState.OFF -> word
        }
        val cased = applyGlideCase(top.word)
        val casedCandidates = candidates.map { it.copy(word = applyGlideCase(it.word)) }

        ic.commitText((if (needsSpace) " " else "") + cased, 1)
        onLearnWord(top.word, prevWord, state.language, false, state.policy)
        lastGlidedWord = GlidedWordRecord(word = cased, addedLeadingSpace = needsSpace)
        lastAutoCorrection = null

        val nextShift = if (state.shiftState == ShiftState.ONCE) ShiftState.OFF else state.shiftState
        _uiState.update {
            it.copy(
                composingWord = "",
                shiftState = nextShift,
                suggestions = if (settings.showSuggestions && state.policy.allowSuggestions) casedCandidates else emptyList(),
                shouldAutoCorrect = false,
                showMasterMenu = false,
                layout = if (nextShift != it.shiftState) rebuildLayout(it.language, it.layer, nextShift, it.imeAction, it.fieldContext) else it.layout,
            )
        }
    }

    fun onSpacebarCursorMove(deltaChars: Int) {
        if (!settings.spacebarCursorControl || deltaChars == 0) return
        commitComposingVerbatim()
        lastAutoCorrection = null
        lastGlidedWord = null
        composingTouches.clear()
        bridge?.moveCursorBy(deltaChars)
    }

    fun onBackspaceSwipeDeleteWord() {
        if (!settings.backspaceSwipeDelete) return
        val ic = bridge ?: return
        commitComposingVerbatim()
        lastAutoCorrection = null
        lastGlidedWord = null
        composingTouches.clear()

        val before = ic.getTextBeforeCursor(64)
        if (before.isEmpty()) return

        var cut = before.length
        while (cut > 0 && before[cut - 1].isWhitespace()) cut--
        while (cut > 0 && !before[cut - 1].isWhitespace()) cut--
        val deleteLen = before.length - cut
        if (deleteLen <= 0) return

        ic.deleteSurroundingText(deleteLen, 0)
        val remainingBefore = before.substring(0, cut)
        val currentState = _uiState.value
        val nextShift = if (currentState.shiftState == ShiftState.CAPS_LOCK) {
            ShiftState.CAPS_LOCK
        } else {
            computeAutoCapShiftFromBefore(currentState.layer, remainingBefore)
        }
        val nextMath = detectInlineMathFromBefore(currentState.policy.mode, remainingBefore)
        _uiState.update { state ->
            state.copy(
                shiftState = nextShift,
                suggestions = emptyList(),
                shouldAutoCorrect = false,
                inlineMath = nextMath,
                layout = if (nextShift != state.shiftState) {
                    rebuildLayout(state.language, state.layer, nextShift, state.imeAction, state.fieldContext)
                } else {
                    state.layout
                },
            )
        }
    }

    private fun syncStaleComposing(ic: InputConnectionBridge): KeyboardUiState {
        val state = _uiState.value
        if (state.composingWord.isNotEmpty()) {
            val actualBefore = ic.getTextBeforeCursor(state.composingWord.length)
            if (actualBefore != state.composingWord) {
                ic.finishComposingText()
                composingTouches.clear()
                attachedStemWord = ""
                _uiState.update { it.copy(composingWord = "", suggestions = emptyList(), shouldAutoCorrect = false) }
                return _uiState.value
            }
        }
        return state
    }

    private fun handleCharacterTap(
        rawText: String,
        touchPoint: TypedTouchPoint? = null,
        applyLiveShift: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val ic = bridge ?: return
        val state = syncStaleComposing(ic)
        lastAutoCorrection = null
        lastGlidedWord = null

        // Always resolve letter case from the live authoritative shiftState so fast multi-touch rollover
        // (before Compose finishes syncing the next frame's layout) never produces "ЕСли" double-caps
        // or drops a fast Shift+letter chord.
        val text = if (applyLiveShift && state.layer == KeyboardLayer.LETTERS && rawText.length == 1 && rawText[0].isLetter()) {
            if (state.shiftState == ShiftState.OFF) rawText.lowercase() else rawText.uppercase()
        } else {
            rawText
        }

        val isWordChar = text.length == 1 && (text[0].isLetter() || (text[0] == '\'' && state.composingWord.isNotEmpty()))
        if (isWordChar && state.policy.allowSuggestions && state.layer == KeyboardLayer.LETTERS) {
            val charBeforeCursor = if (state.composingWord.isEmpty()) ic.getTextBeforeCursor(1).lastOrNull() else null
            // Only query getTextAfterCursor (Binder IPC) when cursor is immediately after a committed letter!
            // Avoids an extra blocking Binder IPC on 99% of normal keystrokes while composing or after spaces.
            val charAfterCursor = if (state.composingWord.isEmpty() && charBeforeCursor != null && charBeforeCursor.isLetter()) {
                ic.getTextAfterCursor(1).firstOrNull()
            } else {
                null
            }
            val editingMidWord = charAfterCursor != null && charAfterCursor.isLetter()
            val appendingToCommittedWord = state.composingWord.isEmpty() &&
                charBeforeCursor != null && charBeforeCursor.isLetter() &&
                !editingMidWord

            if (editingMidWord) {
                // Cursor is inside an existing word: commit cleanly at live cursor without breaking composing/T9
                attachedStemWord = ""
                hasCachedPreviousWord = false
                cachedPreviousWord = null
                ic.commitText(text, 1)
                val nextShift = if (state.shiftState == ShiftState.ONCE) ShiftState.OFF else state.shiftState
                _uiState.update {
                    it.copy(
                        composingWord = "",
                        shiftState = nextShift,
                        suggestions = emptyList(),
                        shouldAutoCorrect = false,
                        inlineMath = null,
                        showMasterMenu = false,
                        layout = if (nextShift != it.shiftState) rebuildLayout(it.language, it.layer, nextShift, it.imeAction, it.fieldContext) else it.layout,
                    )
                }
            } else if (appendingToCommittedWord) {
                // User tapped or backspaced to the end of an already-committed word: commit directly at cursor
                // and compute suggestions for the FULL trailing word (no broken 1-letter composing fragment!)
                hasCachedPreviousWord = false
                cachedPreviousWord = null
                ic.commitText(text, 1)
                val fullWord = extractTrailingWordAtCursor(ic)
                attachedStemWord = fullWord.orEmpty()
                val nextShift = if (state.shiftState == ShiftState.ONCE) ShiftState.OFF else state.shiftState
                _uiState.update {
                    it.copy(
                        composingWord = "",
                        shiftState = nextShift,
                        inlineMath = null,
                        showMasterMenu = false,
                        layout = if (nextShift != it.shiftState) rebuildLayout(it.language, it.layer, nextShift, it.imeAction, it.fieldContext) else it.layout,
                    )
                }
                if (fullWord != null) {
                    refreshSuggestionsForCommittedStem(fullWord)
                }
            } else {
                attachedStemWord = ""
                if (state.composingWord.isEmpty()) {
                    hasCachedPreviousWord = false
                }
                val nextComposing = state.composingWord + text
                composingTouches.add(touchPoint)
                lastComposingWriteMs = nowMs
                ic.setComposingText(nextComposing, 1)
                val nextShift = if (state.shiftState == ShiftState.ONCE) ShiftState.OFF else state.shiftState
                _uiState.update {
                    it.copy(
                        composingWord = nextComposing,
                        shiftState = nextShift,
                        inlineMath = null,
                        showMasterMenu = false,
                        layout = if (nextShift != it.shiftState) rebuildLayout(it.language, it.layer, nextShift, it.imeAction, it.fieldContext) else it.layout,
                    )
                }
                refreshSuggestions(nextComposing)
            }
            // Letter taps can never complete an inline math expression — skip getTextBeforeCursor(64) IPC!
            return
        } else {
            attachedStemWord = ""
            hasCachedPreviousWord = false
            cachedPreviousWord = null
            val isPunct = text.length == 1 && text[0] in setOf('.', ',', '!', '?', ';', ':')
            val allowPunctAutoCorrect = isPunct &&
                !(text == "." && state.fieldContext == FieldContext.URI)
            if (state.composingWord.isNotEmpty()) {
                val prevWordForLearn = if (hasCachedPreviousWord) {
                    cachedPreviousWord
                } else {
                    extractPreviousWord(ic, excludeComposingLen = state.composingWord.length)
                }
                if (allowPunctAutoCorrect && settings.autoCorrect && state.shouldAutoCorrect && state.suggestions.isNotEmpty()) {
                    val corrected = state.suggestions.first().word
                    ic.commitText(corrected + text, 1)
                    onLearnWord(corrected, prevWordForLearn, state.language, false, state.policy)
                    lastAutoCorrection = AutoCorrectionRecord(state.composingWord, corrected, text)
                } else {
                    ic.commitText(state.composingWord + text, 1)
                    onLearnWord(state.composingWord, prevWordForLearn, state.language, false, state.policy)
                }
            } else {
                ic.commitText(text, 1)
            }

            val nextShift = when {
                state.shiftState == ShiftState.CAPS_LOCK -> ShiftState.CAPS_LOCK
                state.shiftState == ShiftState.ONCE -> ShiftState.OFF
                else -> computeAutoCapShift(state.layer)
            }
            composingTouches.clear()
            _uiState.update {
                it.copy(
                    composingWord = "",
                    shiftState = nextShift,
                    suggestions = emptyList(),
                    shouldAutoCorrect = false,
                    layout = if (nextShift != it.shiftState) rebuildLayout(it.language, it.layer, nextShift, it.imeAction, it.fieldContext) else it.layout,
                )
            }
        }
        val mayCompleteMath = text.lastOrNull()?.let { it.isDigit() || it in setOf(')', '%', '=') } == true
        if (mayCompleteMath) {
            refreshInlineMath()
        } else if (_uiState.value.inlineMath != null) {
            _uiState.update { it.copy(inlineMath = null) }
        }
    }

    private fun handleSpaceTap(nowMs: Long) {
        val ic = bridge ?: return
        val state = syncStaleComposing(ic)
        lastGlidedWord = null

        if (state.composingWord.isNotEmpty()) {
            val prevWordForLearn = if (hasCachedPreviousWord) {
                cachedPreviousWord
            } else {
                extractPreviousWord(ic, excludeComposingLen = state.composingWord.length)
            }
            val autoCorrect = settings.autoCorrect &&
                state.policy.allowSuggestions &&
                state.shouldAutoCorrect &&
                state.suggestions.isNotEmpty()
            val committed = if (autoCorrect) state.suggestions.first().word else state.composingWord
            ic.commitText("$committed ", 1)
            onLearnWord(committed, prevWordForLearn, state.language, false, state.policy)
            lastAutoCorrection = if (autoCorrect) {
                AutoCorrectionRecord(state.composingWord, committed, " ")
            } else {
                null
            }
        } else {
            lastAutoCorrection = null
            val before = ic.getTextBeforeCursor(3)
            val canDoubleSpace = settings.doubleSpacePeriod &&
                (nowMs - lastSpaceTapMs) in 1L..600L &&
                before.length >= 2 &&
                before.endsWith(" ") &&
                before[before.length - 2].isLetterOrDigit()
            if (canDoubleSpace) {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
            } else {
                ic.commitText(" ", 1)
            }
        }

        lastSpaceTapMs = nowMs

        val nextLayer = if (
            settings.autoReturnToLettersAfterSpace &&
            (state.layer == KeyboardLayer.SYMBOLS_PRIMARY || state.layer == KeyboardLayer.SYMBOLS_SECONDARY)
        ) {
            KeyboardLayer.LETTERS
        } else {
            state.layer
        }
        val nextShift = if (state.shiftState == ShiftState.CAPS_LOCK && nextLayer == KeyboardLayer.LETTERS) {
            ShiftState.CAPS_LOCK
        } else {
            computeAutoCapShift(nextLayer)
        }

        composingTouches.clear()
        attachedStemWord = ""
        hasCachedPreviousWord = false
        cachedPreviousWord = null
        _uiState.update {
            it.copy(
                composingWord = "",
                layer = nextLayer,
                shiftState = nextShift,
                shouldAutoCorrect = false,
                inlineMath = null,
                layout = if (nextLayer != it.layer || nextShift != it.shiftState) {
                    rebuildLayout(it.language, nextLayer, nextShift, it.imeAction, it.fieldContext)
                } else {
                    it.layout
                },
            )
        }

        if (state.policy.allowSuggestions && settings.showSuggestions && settings.nextWordPrediction && nextLayer == KeyboardLayer.LETTERS) {
            refreshSuggestions(composing = "")
        } else {
            _uiState.update { it.copy(suggestions = emptyList()) }
        }
    }

    private fun handleBackspaceTap() {
        val ic = bridge ?: return
        val state = syncStaleComposing(ic)

        // 1. Revert last autocorrect in 1 tap and suppress re-correcting this word during the session
        val autoRec = lastAutoCorrection
        if (autoRec != null && state.composingWord.isEmpty()) {
            val expectedSuffix = autoRec.corrected + autoRec.trailingSeparator
            val before = ic.getTextBeforeCursor(expectedSuffix.length)
            if (before == expectedSuffix) {
                sessionIgnoredWords.add(autoRec.original.lowercase())
                onRejectAutoCorrect(autoRec.original, autoRec.corrected, state.language, state.policy)
                ic.deleteSurroundingText(expectedSuffix.length, 0)
                ic.setComposingText(autoRec.original, 1)
                lastAutoCorrection = null
                _uiState.update { it.copy(composingWord = autoRec.original) }
                refreshSuggestions(autoRec.original)
                return
            }
            lastAutoCorrection = null
        }

        // 2. Undo whole glided word in 1 tap
        val glideRec = lastGlidedWord
        if (glideRec != null && state.composingWord.isEmpty()) {
            val deleteCount = glideRec.word.length + if (glideRec.addedLeadingSpace) 1 else 0
            val expected = (if (glideRec.addedLeadingSpace) " " else "") + glideRec.word
            if (ic.getTextBeforeCursor(deleteCount) == expected) {
                ic.deleteSurroundingText(deleteCount, 0)
                lastGlidedWord = null
                val nextShift = if (state.shiftState == ShiftState.CAPS_LOCK) {
                    ShiftState.CAPS_LOCK
                } else {
                    computeAutoCapShift(state.layer)
                }
                _uiState.update {
                    it.copy(
                        shiftState = nextShift,
                        suggestions = emptyList(),
                        layout = if (nextShift != it.shiftState) {
                            rebuildLayout(it.language, it.layer, nextShift, it.imeAction, it.fieldContext)
                        } else {
                            it.layout
                        },
                    )
                }
                return
            }
            lastGlidedWord = null
        }

        // 3. Delete last code point from composing word
        if (state.composingWord.isNotEmpty()) {
            val trimmed = removeLastCodePoint(state.composingWord)
            if (composingTouches.isNotEmpty()) {
                composingTouches.removeAt(composingTouches.lastIndex)
            }
            if (trimmed.isEmpty()) {
                composingTouches.clear()
                ic.commitText("", 1)
            } else {
                ic.setComposingText(trimmed, 1)
            }
            val nextShift = if (trimmed.isEmpty()) {
                if (state.shiftState == ShiftState.CAPS_LOCK) {
                    ShiftState.CAPS_LOCK
                } else {
                    computeAutoCapShift(state.layer)
                }
            } else {
                state.shiftState
            }
            _uiState.update {
                it.copy(
                    composingWord = trimmed,
                    shiftState = nextShift,
                    inlineMath = null,
                    layout = if (nextShift != it.shiftState) {
                        rebuildLayout(it.language, it.layer, nextShift, it.imeAction, it.fieldContext)
                    } else {
                        it.layout
                    },
                )
            }
            if (state.policy.allowSuggestions && settings.showSuggestions) {
                refreshSuggestions(trimmed)
            }
            return
        }

        hasCachedPreviousWord = false
        cachedPreviousWord = null

        // 4. Grapheme-cluster safe delete before cursor (ZWJ families, flags, keycaps, skin tones, combining marks)
        val before = ic.getTextBeforeCursor(24)
        if (before.isEmpty()) {
            ic.sendBackspaceKeyEvent()
        } else {
            val deleteUnits = lastGraphemeLength(before)
            ic.deleteSurroundingText(deleteUnits, 0)
        }

        val nextShift = if (state.shiftState == ShiftState.CAPS_LOCK) {
            ShiftState.CAPS_LOCK
        } else {
            computeAutoCapShift(state.layer)
        }
        val charAfter = ic.getTextAfterCursor(1).firstOrNull()
        val trailingWord = if (charAfter == null || !charAfter.isLetter()) {
            extractTrailingWordAtCursor(ic)
        } else {
            null
        }
        val showStemSuggestions = trailingWord != null &&
            state.policy.allowSuggestions &&
            settings.showSuggestions &&
            state.layer == KeyboardLayer.LETTERS
        attachedStemWord = if (showStemSuggestions) trailingWord else ""
        _uiState.update {
            it.copy(
                shiftState = nextShift,
                suggestions = if (showStemSuggestions) it.suggestions else emptyList(),
                shouldAutoCorrect = false,
                layout = if (nextShift != it.shiftState) rebuildLayout(it.language, it.layer, nextShift, it.imeAction, it.fieldContext) else it.layout,
            )
        }
        if (showStemSuggestions) {
            refreshSuggestionsForCommittedStem(trailingWord)
        }
        refreshInlineMath()
    }

    private fun handleShiftTap(nowMs: Long) {
        val state = _uiState.value
        val next = when (state.shiftState) {
            ShiftState.OFF -> ShiftState.ONCE
            ShiftState.ONCE -> if (nowMs - lastShiftTapMs <= 400L) ShiftState.CAPS_LOCK else ShiftState.OFF
            ShiftState.CAPS_LOCK -> ShiftState.OFF
        }
        lastShiftTapMs = nowMs
        _uiState.update {
            it.copy(
                shiftState = next,
                layout = rebuildLayout(it.language, it.layer, next, it.imeAction, it.fieldContext),
            )
        }
    }

    private fun handleGlobeTap() {
        val langs = settings.enabledLanguages
        if (langs.size <= 1) {
            onSwitchSystemIme()
            return
        }
        commitComposingVerbatim()
        val state = _uiState.value
        val nextIdx = (langs.indexOf(state.language) + 1) % langs.size
        val nextLang = langs[nextIdx]
        onLanguageChanged(nextLang)
        _uiState.update {
            it.copy(
                language = nextLang,
                suggestions = emptyList(),
                shouldAutoCorrect = false,
                layout = rebuildLayout(nextLang, it.layer, it.shiftState, it.imeAction, it.fieldContext),
            )
        }
        if (state.policy.allowSuggestions && settings.showSuggestions && settings.nextWordPrediction) {
            refreshSuggestions(composing = "")
        }
    }

    private fun handleSwitchLayer(target: KeyboardLayer) {
        commitComposingVerbatim()
        val state = _uiState.value
        val nextShift = if (target == KeyboardLayer.LETTERS) computeAutoCapShift(target) else ShiftState.OFF
        _uiState.update {
            it.copy(
                layer = target,
                shiftState = nextShift,
                suggestions = emptyList(),
                shouldAutoCorrect = false,
                layout = rebuildLayout(it.language, target, nextShift, it.imeAction, it.fieldContext),
            )
        }
    }

    private fun handleImeAction(actionType: ImeActionType) {
        commitComposingVerbatim()
        lastAutoCorrection = null
        lastGlidedWord = null
        attachedStemWord = ""
        hasCachedPreviousWord = false
        cachedPreviousWord = null
        lastSpaceTapMs = 0L
        composingTouches.clear()
        bridge?.performEditorAction(actionType)
        val state = _uiState.value
        val nextShift = when {
            state.shiftState == ShiftState.CAPS_LOCK -> ShiftState.CAPS_LOCK
            actionType == ImeActionType.ENTER -> computeAutoCapShift(state.layer)
            else -> state.shiftState
        }
        _uiState.update {
            it.copy(
                composingWord = "",
                shiftState = nextShift,
                suggestions = emptyList(),
                shouldAutoCorrect = false,
                inlineMath = null,
                layout = if (nextShift != it.shiftState) {
                    rebuildLayout(it.language, it.layer, nextShift, it.imeAction, it.fieldContext)
                } else {
                    it.layout
                },
            )
        }
    }

    private fun commitComposingVerbatim() {
        val state = _uiState.value
        composingTouches.clear()
        attachedStemWord = ""
        if (state.composingWord.isNotEmpty()) {
            bridge?.finishComposingText()
            _uiState.update { it.copy(composingWord = "", shouldAutoCorrect = false) }
        }
    }

    private fun extractTrailingWordAtCursor(ic: InputConnectionBridge): String? =
        extractTrailingWordFromBefore(ic.getTextBeforeCursor(40))

    private fun extractTrailingWordFromBefore(raw: String): String? {
        if (raw.isEmpty() || !raw.last().isLetter()) return null
        val lastBreak = raw.indexOfLast { !it.isLetter() && it != '\'' }
        val word = if (lastBreak >= 0) raw.substring(lastBreak + 1) else raw
        return word.takeIf { it.isNotEmpty() }
    }

    private fun detectInlineMathFromBefore(mode: PrivacyMode, before: String): InlineMathMatch? {
        if (mode == PrivacyMode.PASSWORD_FIELD) return null
        return CalculatorEvaluator.detectTrailingExpression(before)
    }

    private fun refreshSuggestionsForCommittedStem(stem: String) {
        val state = _uiState.value
        if (!state.policy.allowSuggestions || !settings.showSuggestions) return
        val prevWord = bridge?.let { extractPreviousWord(it, excludeComposingLen = stem.length) }
        val result = suggestionEngine.suggest(
            composing = stem,
            previousWord = prevWord,
            language = state.language,
            allowUserHistory = state.policy.allowPersonalRead,
            hideOffensive = settings.hideOffensiveWords,
            maxResults = 3,
        )
        _uiState.update {
            it.copy(
                suggestions = result.candidates.map { c -> c.copy(isAutoCorrectTarget = false) },
                shouldAutoCorrect = false,
            )
        }
    }

    private fun refreshInlineMath() {
        val state = _uiState.value
        if (state.policy.mode == PrivacyMode.PASSWORD_FIELD) {
            if (state.inlineMath != null) _uiState.update { it.copy(inlineMath = null) }
            return
        }
        val before = bridge?.getTextBeforeCursor(64).orEmpty()
        val match = CalculatorEvaluator.detectTrailingExpression(before)
        if (match != state.inlineMath) {
            _uiState.update { it.copy(inlineMath = match) }
        }
    }

    private fun refreshSuggestions(composing: String) {
        val state = _uiState.value
        if (!state.policy.allowSuggestions || !settings.showSuggestions) {
            _uiState.update { it.copy(suggestions = emptyList(), shouldAutoCorrect = false) }
            return
        }
        if (composing.isEmpty() && !settings.nextWordPrediction) {
            _uiState.update { it.copy(suggestions = emptyList(), shouldAutoCorrect = false) }
            return
        }
        val prevWord = if (composing.isNotEmpty() && hasCachedPreviousWord) {
            cachedPreviousWord
        } else {
            bridge?.let { extractPreviousWord(it, excludeComposingLen = composing.length) }.also {
                if (composing.isNotEmpty()) {
                    cachedPreviousWord = it
                    hasCachedPreviousWord = true
                } else {
                    cachedPreviousWord = null
                    hasCachedPreviousWord = false
                }
            }
        }
        val result = suggestionEngine.suggest(
            composing = composing,
            previousWord = prevWord,
            language = state.language,
            allowUserHistory = state.policy.allowPersonalRead,
            hideOffensive = settings.hideOffensiveWords,
            maxResults = 3,
            touchPoints = if (composing.isNotEmpty()) composingTouches.toList() else emptyList(),
        )
        val ignoredInSession = composing.isNotEmpty() && sessionIgnoredWords.contains(composing.lowercase())
        val effectiveCandidates = if (ignoredInSession) {
            result.candidates.map { it.copy(isAutoCorrectTarget = false) }
        } else {
            result.candidates
        }
        _uiState.update {
            it.copy(
                suggestions = effectiveCandidates,
                shouldAutoCorrect = result.shouldAutoCorrect && !ignoredInSession,
            )
        }
    }

    private fun computeAutoCapShift(layer: KeyboardLayer): ShiftState {
        if (layer != KeyboardLayer.LETTERS || !settings.autoCapitalize) return ShiftState.OFF
        return when (autoCapMode) {
            AutoCapMode.NONE -> ShiftState.OFF
            AutoCapMode.CHARACTERS -> ShiftState.CAPS_LOCK
            AutoCapMode.WORDS, AutoCapMode.SENTENCES -> {
                val before = bridge?.getTextBeforeCursor(4).orEmpty()
                computeAutoCapShiftFromBefore(layer, before)
            }
        }
    }

    private fun computeAutoCapShiftFromBefore(layer: KeyboardLayer, before: String): ShiftState {
        if (layer != KeyboardLayer.LETTERS || !settings.autoCapitalize) return ShiftState.OFF
        return when (autoCapMode) {
            AutoCapMode.NONE -> ShiftState.OFF
            AutoCapMode.CHARACTERS -> ShiftState.CAPS_LOCK
            AutoCapMode.WORDS -> {
                if (before.isEmpty() || before.last().isWhitespace()) ShiftState.ONCE else ShiftState.OFF
            }
            AutoCapMode.SENTENCES -> {
                val trimmed = before.trimEnd(' ')
                when {
                    before.isEmpty() -> ShiftState.ONCE
                    before.endsWith('\n') -> ShiftState.ONCE
                    before.endsWith(' ') && trimmed.isNotEmpty() && trimmed.last() in setOf('.', '!', '?') -> ShiftState.ONCE
                    else -> ShiftState.OFF
                }
            }
        }
    }

    private fun extractPreviousWord(ic: InputConnectionBridge, excludeComposingLen: Int): String? {
        val raw = ic.getTextBeforeCursor(40 + excludeComposingLen)
        val withoutComposing = if (excludeComposingLen > 0 && raw.length >= excludeComposingLen) {
            raw.dropLast(excludeComposingLen)
        } else {
            raw
        }
        val trimmed = withoutComposing.trimEnd()
        if (trimmed.isEmpty()) return null
        val lastBreak = trimmed.indexOfLast { !it.isLetter() && it != '\'' && it != '-' }
        val word = if (lastBreak >= 0) trimmed.substring(lastBreak + 1) else trimmed
        return word.takeIf { it.isNotEmpty() }
    }

    private fun rebuildLayout(
        language: KeyboardLanguage,
        layer: KeyboardLayer,
        shiftState: ShiftState,
        imeAction: ImeActionType,
        fieldContext: FieldContext,
    ): KeyboardLayout = KeyboardLayoutBuilder.build(
        language = language,
        layer = layer,
        shiftState = shiftState,
        showNumberRow = settings.showNumberRow,
        imeAction = imeAction,
        fieldContext = fieldContext,
        splitMode = splitLayoutActive,
    )

    companion object {
        internal fun removeLastCodePoint(s: String): String {
            if (s.isEmpty()) return s
            val cpCount = Character.charCount(Character.codePointBefore(s, s.length))
            return s.substring(0, (s.length - cpCount).coerceAtLeast(0))
        }

        internal fun lastGraphemeLength(text: String): Int {
            if (text.isEmpty()) return 0
            var idx = text.length
            val lastCp = Character.codePointBefore(text, idx)
            idx -= Character.charCount(lastCp)

            // Unicode UAX #29 GB12/GB13: Regional Indicator flag pairs (e.g. 🇷🇺 inside 🇺🇸🇷🇺 deletes only 🇷🇺)
            if (isRegionalIndicator(lastCp)) {
                var riCount = 1
                var scan = idx
                while (scan > 0) {
                    val prev = Character.codePointBefore(text, scan)
                    if (isRegionalIndicator(prev)) {
                        riCount++
                        scan -= Character.charCount(prev)
                    } else {
                        break
                    }
                }
                if (riCount % 2 == 0 && idx > 0) {
                    val partner = Character.codePointBefore(text, idx)
                    idx -= Character.charCount(partner)
                }
                return text.length - idx
            }

            while (idx > 0) {
                val nextCp = Character.codePointAt(text, idx)
                val prevCp = Character.codePointBefore(text, idx)
                val nextType = Character.getType(nextCp)
                val joinsBackward = nextCp == 0xFE0F ||
                    nextCp == 0xFE0E ||
                    nextCp == 0x200D ||
                    nextCp == 0x20E3 ||
                    nextCp in 0x1F3FB..0x1F3FF ||
                    nextCp in 0xE0020..0xE007F ||
                    nextType == Character.NON_SPACING_MARK.toInt() ||
                    nextType == Character.ENCLOSING_MARK.toInt() ||
                    prevCp == 0x200D
                if (joinsBackward) {
                    idx -= Character.charCount(prevCp)
                } else {
                    break
                }
            }
            return text.length - idx
        }

        private fun isRegionalIndicator(cp: Int): Boolean = cp in 0x1F1E6..0x1F1FF
    }
}
