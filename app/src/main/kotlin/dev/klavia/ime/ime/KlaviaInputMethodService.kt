package dev.klavia.ime.ime

import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputMethodManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.klavia.core.model.ActivePanel
import dev.klavia.core.model.ThemeMode
import dev.klavia.engine.glide.Shark2GlideDecoder
import dev.klavia.engine.suggest.KlaviaSuggestionEngine
import dev.klavia.ime.data.ClipboardItemModel
import dev.klavia.ime.data.DirectBootStorageGateway
import dev.klavia.ime.data.KlaviaStorageProvider
import dev.klavia.ime.data.PersonalUserDictionary
import dev.klavia.ime.data.PreferencesRepository
import dev.klavia.ime.settings.SettingsActivity
import dev.klavia.ime.ui.keyboard.KlaviaKeyboardRoot
import dev.klavia.ime.ui.panels.Noto3dEmojiPack
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class KlaviaInputMethodService :
    InputMethodService(),
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

    private lateinit var serviceScope: CoroutineScope
    private lateinit var prefsRepository: PreferencesRepository
    private lateinit var storageGateway: DirectBootStorageGateway
    private lateinit var personalUserDictionary: PersonalUserDictionary
    private lateinit var dictionaryRepository: AssetDictionaryRepository
    private lateinit var controller: KlaviaInputController
    private lateinit var hapticController: HapticController
    private lateinit var inlineAutofillHandler: InlineAutofillHandler
    private lateinit var clipboardMonitor: ClipboardMonitor
    private lateinit var emojiPack: Noto3dEmojiPack

    private val clipboardItemsFlow = MutableStateFlow<List<ClipboardItemModel>>(emptyList())
    private val recentEmojisFlow = MutableStateFlow<List<String>>(emptyList())
    private val sessionResetTokenFlow = MutableStateFlow(0)
    private var activeInputComposeView: ComposeView? = null
    private var auxRefreshJob: Job? = null
    private var lastDictSyncElapsedMs: Long = 0L

    private var unlockReceiverRegistered = false
    private val userUnlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_USER_UNLOCKED) {
                prefsRepository.migrateLegacyOnUserUnlocked()
                storageGateway.onUserUnlocked()
                personalUserDictionary.loadAsyncIfUnlocked()
                if (controller.uiState.value.activePanel != ActivePanel.KEYBOARD) {
                    refreshAuxiliaryData()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performAttach()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)

        val exceptionHandler = CoroutineExceptionHandler { _, _ -> /* Never crash IME process on background failure */ }
        serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + exceptionHandler)
        prefsRepository = KlaviaStorageProvider.preferencesRepository(this)
        storageGateway = KlaviaStorageProvider.storageGateway(this)
        personalUserDictionary = KlaviaStorageProvider.personalUserDictionary(this)

        if (!storageGateway.isUnlocked.value) {
            val filter = IntentFilter(Intent.ACTION_USER_UNLOCKED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(userUnlockReceiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(userUnlockReceiver, filter)
            }
            unlockReceiverRegistered = true
        }

        dictionaryRepository = AssetDictionaryRepository(this, serviceScope)
        emojiPack = Noto3dEmojiPack(this).also { it.startPreload(serviceScope) }
        val suggestionEngine = KlaviaSuggestionEngine(dictionaryRepository, personalUserDictionary)
        val glideDecoder = Shark2GlideDecoder(dictionaryRepository, personalUserDictionary)
        dictionaryRepository.startPreload(
            languages = prefsRepository.settings.value.enabledLanguages,
        )
        lastDictSyncElapsedMs = SystemClock.elapsedRealtime()

        controller = KlaviaInputController(
            suggestionEngine = suggestionEngine,
            glideDecoder = glideDecoder,
            onSwitchSystemIme = { showSystemImePicker() },
            onLanguageChanged = { newLang ->
                prefsRepository.updateAsync { it.copy(activeLanguage = newLang) }
            },
            onLearnWord = { word, prevWord, lang, trustedImmediately, policy ->
                personalUserDictionary.recordCommittedWord(
                    word = word,
                    previousWord = prevWord,
                    language = lang,
                    trustedImmediately = trustedImmediately,
                    policy = policy,
                )
            },
            onRejectAutoCorrect = { typed, rejected, lang, policy ->
                personalUserDictionary.recordAutoCorrectRejection(
                    typedWord = typed,
                    rejectedCandidate = rejected,
                    language = lang,
                    policy = policy,
                )
            },
        )
        controller.attachBridge(
            AndroidInputConnectionBridge(
                inputConnectionProvider = { currentInputConnection },
                editorInfoProvider = { currentInputEditorInfo },
                defaultEditorActionSender = { fromEnterKey -> sendDefaultEditorAction(fromEnterKey) },
            ),
        )

        hapticController = HapticController(this)
        inlineAutofillHandler = InlineAutofillHandler(this)
        clipboardMonitor = ClipboardMonitor(
            context = this,
            scope = serviceScope,
            storageGateway = storageGateway,
            policyProvider = { controller.uiState.value.policy },
            settingsProvider = { prefsRepository.settings.value },
            onHistoryUpdated = {
                serviceScope.launch {
                    if (controller.uiState.value.activePanel == ActivePanel.CLIPBOARD) {
                        refreshAuxiliaryData()
                    }
                }
            },
        )
        clipboardMonitor.start()

        // Collect persistedSettings (real disk-loaded emissions, never the pre-load placeholder)
        // so saved AMOLED / autoCapitalize / language settings always take effect cleanly.
        serviceScope.launch {
            prefsRepository.persistedSettings.collectLatest { settings ->
                controller.updateSettings(settings)
                dictionaryRepository.syncEnabledLanguages(settings.enabledLanguages)
                lastDictSyncElapsedMs = SystemClock.elapsedRealtime()
            }
        }
    }

    override fun onCreateInputView(): View {
        // Dispose any previous ComposeView composition so config/orientation changes never stack
        // zombie Compose trees that keep recomposing on every keystroke until Force Stop.
        activeInputComposeView?.disposeComposition()
        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnLifecycleDestroyed(this@KlaviaInputMethodService.lifecycle),
            )
            setContent {
                val uiState by controller.uiState.collectAsState()
                val settings by prefsRepository.settings.collectAsState()
                val inlineViews by inlineAutofillHandler.inlineViews.collectAsState()
                val clipboardSuggestion by clipboardMonitor.freshSuggestion.collectAsState()
                val clipboardItems by clipboardItemsFlow.collectAsState()
                val recentEmojis by recentEmojisFlow.collectAsState()
                val isUnlocked by storageGateway.isUnlocked.collectAsState()
                val sessionResetToken by sessionResetTokenFlow.collectAsState()

                // Remember all IME callbacks so keystroke recompositions never allocate new lambdas
                // or defeat Compose skipping on KeyboardGridWithGestures.
                val onKeyTap = remember {
                    { action: dev.klavia.core.model.KeyAction, tp: dev.klavia.engine.dict.TypedTouchPoint? ->
                        if (action is dev.klavia.core.model.KeyAction.Character ||
                            action == dev.klavia.core.model.KeyAction.Space ||
                            action == dev.klavia.core.model.KeyAction.Backspace
                        ) {
                            inlineAutofillHandler.clear()
                        }
                        controller.onKeyTap(action, touchPoint = tp)
                    }
                }
                val onBackspaceRepeat = remember {
                    { deleteWord: Boolean ->
                        inlineAutofillHandler.clear()
                        controller.onBackspaceRepeat(deleteWord)
                    }
                }
                val onBackspaceRepeatFinished = remember {
                    { controller.onBackspaceRepeatFinished() }
                }
                val onLongPressAlternate = remember {
                    { alt: String ->
                        inlineAutofillHandler.clear()
                        controller.onLongPressAlternate(alt)
                    }
                }
                val onGlobeLongPress = remember { { showSystemImePicker() } }
                val onGlideComplete = remember {
                    { pts: List<dev.klavia.engine.dict.GlidePoint>, geo: dev.klavia.engine.geometry.LayoutGeometry ->
                        inlineAutofillHandler.clear()
                        controller.onGlideComplete(pts, geo)
                    }
                }
                val onSpacebarCursorMove = remember { { steps: Int -> controller.onSpacebarCursorMove(steps) } }
                val onBackspaceSwipeDeleteWord = remember { { controller.onBackspaceSwipeDeleteWord() } }
                val onSuggestionTap = remember { { candidate: dev.klavia.engine.dict.SuggestionCandidate -> controller.onSuggestionTap(candidate) } }
                val onInlineMathTap = remember { { replace: Boolean -> controller.onInlineMathTap(replace) } }
                val onClipboardSuggestionPaste = remember {
                    { text: String ->
                        controller.onCommitDirectText(text)
                        clipboardMonitor.dismissSuggestion()
                    }
                }
                val onClipboardSuggestionDismiss = remember { { clipboardMonitor.dismissSuggestion() } }
                val onToggleMasterMenu = remember {
                    {
                        inlineAutofillHandler.clear()
                        controller.onToggleMasterMenu()
                    }
                }
                val onOpenPanel = remember {
                    { panel: ActivePanel ->
                        if (panel != ActivePanel.KEYBOARD) {
                            inlineAutofillHandler.clear()
                            refreshAuxiliaryData()
                        }
                        controller.onSetActivePanel(panel)
                    }
                }
                val onToggleIncognito = remember {
                    {
                        controller.onToggleIncognito()
                        if (controller.uiState.value.activePanel != ActivePanel.KEYBOARD) {
                            refreshAuxiliaryData()
                        }
                    }
                }
                val onSetOneHandedMode = remember {
                    { mode: dev.klavia.core.model.OneHandedMode ->
                        prefsRepository.updateAsync { it.copy(oneHandedMode = mode) }
                    }
                }
                val onSplitModeChanged = remember { { split: Boolean -> controller.setSplitLayoutActive(split) } }
                val onEmojiSelected = remember {
                    { emoji: String ->
                        controller.onCommitDirectText(emoji)
                        serviceScope.launch {
                            storageGateway.recordRecentEmoji(emoji, controller.uiState.value.policy)
                            refreshAuxiliaryData()
                        }
                        Unit
                    }
                }
                val onClipboardPaste = remember {
                    { text: String ->
                        controller.onCommitDirectText(text)
                        clipboardMonitor.dismissIfMatches(text)
                        controller.onSetActivePanel(ActivePanel.KEYBOARD)
                    }
                }
                val onClipboardTogglePin = remember {
                    { id: Long ->
                        serviceScope.launch {
                            storageGateway.togglePinClipboardItem(id)
                            refreshAuxiliaryData()
                        }
                        Unit
                    }
                }
                val onClipboardDelete = remember {
                    { id: Long ->
                        serviceScope.launch {
                            storageGateway.deleteClipboardItem(id)
                            refreshAuxiliaryData()
                        }
                        Unit
                    }
                }
                val onClipboardClearUnpinned = remember {
                    {
                        serviceScope.launch {
                            storageGateway.clearUnpinnedClipboard()
                            refreshAuxiliaryData()
                        }
                        Unit
                    }
                }
                val onOpenSettings = remember { { openSettingsApp() } }
                val onHapticTick = remember {
                    { strong: Boolean ->
                        val s = prefsRepository.settings.value
                        hapticController.performKeyFeedback(s.hapticStrength, s.soundOnKeypress, strong)
                    }
                }

                KlaviaKeyboardRoot(
                    uiState = uiState,
                    settings = settings,
                    inlineAutofillViews = inlineViews,
                    clipboardSuggestion = clipboardSuggestion,
                    clipboardItems = clipboardItems,
                    recentEmojis = recentEmojis,
                    emojiPack = emojiPack,
                    isDirectBootLocked = !isUnlocked,
                    sessionResetToken = sessionResetToken,
                    onKeyTap = onKeyTap,
                    onBackspaceRepeat = onBackspaceRepeat,
                    onBackspaceRepeatFinished = onBackspaceRepeatFinished,
                    onLongPressAlternate = onLongPressAlternate,
                    onGlobeLongPress = onGlobeLongPress,
                    onGlideComplete = onGlideComplete,
                    onSpacebarCursorMove = onSpacebarCursorMove,
                    onBackspaceSwipeDeleteWord = onBackspaceSwipeDeleteWord,
                    onSuggestionTap = onSuggestionTap,
                    onInlineMathTap = onInlineMathTap,
                    onClipboardSuggestionPaste = onClipboardSuggestionPaste,
                    onClipboardSuggestionDismiss = onClipboardSuggestionDismiss,
                    onToggleMasterMenu = onToggleMasterMenu,
                    onOpenPanel = onOpenPanel,
                    onToggleIncognito = onToggleIncognito,
                    onSetOneHandedMode = onSetOneHandedMode,
                    onSplitModeChanged = onSplitModeChanged,
                    onEmojiSelected = onEmojiSelected,
                    onClipboardPaste = onClipboardPaste,
                    onClipboardTogglePin = onClipboardTogglePin,
                    onClipboardDelete = onClipboardDelete,
                    onClipboardClearUnpinned = onClipboardClearUnpinned,
                    onOpenSettings = onOpenSettings,
                    onHapticTick = onHapticTick,
                )
            }
        }

        activeInputComposeView = composeView
        bindViewTreeOwners(composeView)
        return composeView
    }

    private fun bindViewTreeOwners(root: View) {
        window?.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeViewModelStoreOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
        }
        root.setViewTreeLifecycleOwner(this)
        root.setViewTreeViewModelStoreOwner(this)
        root.setViewTreeSavedStateRegistryOwner(this)
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        if (!restarting) {
            inlineAutofillHandler.clear()
        }
        val info = attribute ?: return
        val hintPieces = listOfNotNull(
            info.hintText?.toString(),
            info.fieldName,
            info.label?.toString(),
        ).joinToString(" ").takeIf { it.isNotBlank() }
        controller.onStartInput(
            inputType = info.inputType,
            imeOptions = info.imeOptions,
            hintText = hintPieces,
        )
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        controller.onUpdateSelection(
            newSelStart = newSelStart,
            newSelEnd = newSelEnd,
            candidatesStart = candidatesStart,
            candidatesEnd = candidatesEnd,
        )
    }

    override fun onStartInputView(editorInfo: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(editorInfo, restarting)
        moveLifecycleTo(Lifecycle.State.RESUMED)
        window?.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeViewModelStoreOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
        }
        clipboardMonitor.checkOnInputFocus()
        val nowElapsed = SystemClock.elapsedRealtime()
        if (nowElapsed - lastDictSyncElapsedMs >= 2_000L) {
            lastDictSyncElapsedMs = nowElapsed
            dictionaryRepository.syncEnabledLanguages(prefsRepository.settings.value.enabledLanguages)
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        sessionResetTokenFlow.value += 1
        moveLifecycleTo(Lifecycle.State.CREATED)
    }

    private fun moveLifecycleTo(target: Lifecycle.State) {
        runCatching {
            if (lifecycleRegistry.currentState != Lifecycle.State.DESTROYED &&
                lifecycleRegistry.currentState != target
            ) {
                lifecycleRegistry.currentState = target
            }
        }
    }

    override fun onFinishInput() {
        super.onFinishInput()
        inlineAutofillHandler.clear()
        controller.onFinishInput()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest {
        val settings = prefsRepository.settings.value
        val darkTheme = when (settings.themeMode) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM ->
                (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        return inlineAutofillHandler.createRequest(
            uiExtras = uiExtras,
            palette = settings.palette,
            useDynamicColor = settings.useDynamicColor,
            darkTheme = darkTheme,
            incognito = controller.uiState.value.policy.useIncognitoTheme,
            amoledBlack = settings.amoledBlack,
            customAccentArgb = settings.customAccentArgb,
        )
    }

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        return runCatching { inlineAutofillHandler.onResponse(response, mainExecutor) }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            emojiPack.trimCache()
        }
    }

    override fun onDestroy() {
        activeInputComposeView?.disposeComposition()
        activeInputComposeView = null
        clipboardMonitor.stop()
        emojiPack.close()
        if (unlockReceiverRegistered) {
            runCatching { unregisterReceiver(userUnlockReceiver) }
            unlockReceiverRegistered = false
        }
        runCatching { lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY) }
        store.clear()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun refreshAuxiliaryData() {
        auxRefreshJob?.cancel()
        auxRefreshJob = serviceScope.launch {
            val policy = controller.uiState.value.policy
            val retention = prefsRepository.settings.value.clipboardRetentionHours
            val (clips, emojis) = withContext(Dispatchers.IO) {
                storageGateway.getClipboardItems(policy, retentionHours = retention) to
                    storageGateway.getRecentEmojis(policy)
            }
            clipboardItemsFlow.value = clips
            recentEmojisFlow.value = emojis
        }
    }

    private fun showSystemImePicker() {
        val imm = getSystemService(InputMethodManager::class.java)
        imm?.showInputMethodPicker()
    }

    private fun openSettingsApp() {
        val intent = Intent(this, SettingsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
        requestHideSelf(0)
    }
}
