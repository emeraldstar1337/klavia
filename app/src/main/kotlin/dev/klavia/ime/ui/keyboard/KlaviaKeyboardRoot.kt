package dev.klavia.ime.ui.keyboard

import android.view.View
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.klavia.core.model.ActivePanel
import dev.klavia.core.model.KeyAction
import dev.klavia.core.model.KlaviaSettings
import dev.klavia.core.model.PrivacyMode
import dev.klavia.engine.dict.GlidePoint
import dev.klavia.engine.dict.SuggestionCandidate
import dev.klavia.engine.geometry.LayoutGeometry
import dev.klavia.ime.data.ClipboardItemModel
import dev.klavia.ime.ime.KeyboardUiState
import dev.klavia.ime.ui.panels.CalculatorPanel
import dev.klavia.ime.ui.panels.ClipboardPanel
import dev.klavia.ime.ui.panels.EmojiPanel
import dev.klavia.ime.ui.panels.Noto3dEmojiPack
import dev.klavia.ime.ui.theme.KlaviaDirectionBTokens
import dev.klavia.ime.ui.theme.KlaviaExpressiveTheme

private val SmoothPanelEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KlaviaKeyboardRoot(
    uiState: KeyboardUiState,
    settings: KlaviaSettings,
    inlineAutofillViews: List<View>,
    clipboardItems: List<ClipboardItemModel>,
    recentEmojis: List<String>,
    emojiPack: Noto3dEmojiPack?,
    isDirectBootLocked: Boolean,
    onKeyTap: (KeyAction) -> Unit,
    onLongPressAlternate: (String) -> Unit,
    onGlobeLongPress: () -> Unit,
    onGlideComplete: (List<GlidePoint>, LayoutGeometry) -> Unit,
    onSpacebarCursorMove: (Int) -> Unit,
    onBackspaceSwipeDeleteWord: () -> Unit,
    onSuggestionTap: (SuggestionCandidate) -> Unit,
    onInlineMathTap: (replaceExpression: Boolean) -> Unit,
    onToggleMasterMenu: () -> Unit,
    onOpenPanel: (ActivePanel) -> Unit,
    onToggleIncognito: () -> Unit,
    onEmojiSelected: (String) -> Unit,
    onClipboardPaste: (String) -> Unit,
    onClipboardTogglePin: (Long) -> Unit,
    onClipboardDelete: (Long) -> Unit,
    onClipboardClearUnpinned: () -> Unit,
    onCalculatorInsert: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onHapticTick: (strong: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    KlaviaExpressiveTheme(
        palette = settings.palette,
        themeMode = settings.themeMode,
        useDynamicColor = settings.useDynamicColor,
        incognito = uiState.policy.useIncognitoTheme,
    ) {
        val colors = MaterialTheme.colorScheme
        val density = LocalDensity.current
        // Comfortable row height (lifted proportionally when no separate number row is shown)
        val baseRowHeight = settings.heightPreset.rowHeightDp
        val effectiveRowHeight = if (settings.showNumberRow) (baseRowHeight - 4).coerceAtLeast(44) else baseRowHeight
        val estimatedGridHeight = (uiState.layout.rows.size * effectiveRowHeight) + ((uiState.layout.rows.size - 1) * 7)
        val shellShape = RoundedCornerShape(
            topStart = KlaviaDirectionBTokens.ShellTopRadius,
            topEnd = KlaviaDirectionBTokens.ShellTopRadius,
        )

        // Track last active overlay so exit transition animates smoothly via GPU without tearing down keyboard
        var lastOverlayPanel by remember { mutableStateOf<ActivePanel?>(null) }
        val isOverlayTarget = uiState.activePanel != ActivePanel.KEYBOARD
        if (isOverlayTarget) {
            lastOverlayPanel = uiState.activePanel
        }
        val overlayProgress by animateFloatAsState(
            targetValue = if (isOverlayTarget) 1f else 0f,
            animationSpec = tween(durationMillis = 190, easing = SmoothPanelEasing),
            label = "panelOverlayProgress",
        )
        val showOverlay = isOverlayTarget || overlayProgress > 0.004f
        val slideOffsetPx = with(density) { 14.dp.toPx() }

        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(shellShape)
                .background(colors.surfaceContainer)
                .border(BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.28f)), shellShape)
                .navigationBarsPadding()
                .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 20.dp),
        ) {
            KlaviaTopBar(
                suggestions = uiState.suggestions,
                inlineMath = uiState.inlineMath,
                isComposing = uiState.composingWord.isNotEmpty(),
                inlineAutofillViews = inlineAutofillViews,
                showSuggestionsEnabled = settings.showSuggestions && uiState.policy.allowSuggestions,
                masterMenuOpen = uiState.showMasterMenu,
                activePanel = uiState.activePanel,
                isIncognito = uiState.policy.useIncognitoTheme,
                onSuggestionTap = onSuggestionTap,
                onInlineMathTap = onInlineMathTap,
                onToggleMasterMenu = onToggleMasterMenu,
                onOpenPanel = onOpenPanel,
                onToggleIncognito = onToggleIncognito,
                onOpenSettings = onOpenSettings,
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Fixed-height panel stage: zero IME window height resize when entering/leaving Emoji or Clipboard!
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(estimatedGridHeight.dp),
            ) {
                // Keyboard remains mounted during panel transitions -> zero recomposition storm on open/close!
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = (1f - overlayProgress).coerceIn(0f, 1f)
                            val kbScale = 1f - 0.03f * overlayProgress
                            scaleX = kbScale
                            scaleY = kbScale
                        },
                ) {
                    KeyboardGridWithGestures(
                        layout = uiState.layout,
                        shiftState = uiState.shiftState,
                        rowHeightDp = effectiveRowHeight,
                        showKeyBorders = settings.showKeyBorders,
                        glideEnabled = settings.glideTypingEnabled && uiState.policy.allowGlide,
                        showGlideTrail = settings.showGlideTrail,
                        spacebarCursorEnabled = settings.spacebarCursorControl,
                        backspaceSwipeEnabled = settings.backspaceSwipeDelete,
                        onKeyTap = onKeyTap,
                        onLongPressAlternate = onLongPressAlternate,
                        onGlobeLongPress = onGlobeLongPress,
                        onGlideComplete = onGlideComplete,
                        onSpacebarCursorMove = onSpacebarCursorMove,
                        onBackspaceSwipeDeleteWord = onBackspaceSwipeDeleteWord,
                        onHapticTick = onHapticTick,
                    )
                }

                // Pure-GPU overlay stage for Emoji / Clipboard / Calculator
                val renderedOverlay = lastOverlayPanel
                if (showOverlay && renderedOverlay != null) {
                    val touchShield = if (isOverlayTarget) {
                        Modifier.pointerInput(Unit) {
                            // Swallow any stray touches only while overlay is open; instant keyboard response on close
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent().changes.forEach { it.consume() }
                                }
                            }
                        }
                    } else {
                        Modifier
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds()
                            .then(touchShield)
                            .graphicsLayer {
                                alpha = overlayProgress.coerceIn(0f, 1f)
                                translationY = (1f - overlayProgress) * slideOffsetPx
                                val scale = 0.97f + 0.03f * overlayProgress
                                scaleX = scale
                                scaleY = scale
                            },
                    ) {
                        Crossfade(
                            targetState = renderedOverlay,
                            animationSpec = tween(durationMillis = 130, easing = SmoothPanelEasing),
                            label = "overlaySwitch",
                        ) { panel ->
                            when (panel) {
                                ActivePanel.EMOJI -> {
                                    EmojiPanel(
                                        emojiPack = emojiPack,
                                        recentEmojis = recentEmojis,
                                        isIncognito = uiState.policy.mode != PrivacyMode.NORMAL,
                                        onEmojiSelected = onEmojiSelected,
                                        onBackspace = { onKeyTap(KeyAction.Backspace) },
                                        onBackToKeyboard = { onOpenPanel(ActivePanel.KEYBOARD) },
                                    )
                                }
                                ActivePanel.CLIPBOARD -> {
                                    ClipboardPanel(
                                        items = clipboardItems,
                                        isIncognito = uiState.policy.mode != PrivacyMode.NORMAL,
                                        isDirectBootLocked = isDirectBootLocked,
                                        onPaste = onClipboardPaste,
                                        onTogglePin = onClipboardTogglePin,
                                        onDelete = onClipboardDelete,
                                        onClearUnpinned = onClipboardClearUnpinned,
                                        onBackToKeyboard = { onOpenPanel(ActivePanel.KEYBOARD) },
                                    )
                                }
                                ActivePanel.CALCULATOR -> {
                                    CalculatorPanel(
                                        onInsertResult = onCalculatorInsert,
                                        onBackToKeyboard = { onOpenPanel(ActivePanel.KEYBOARD) },
                                        onHapticTick = { onHapticTick(false) },
                                    )
                                }
                                ActivePanel.KEYBOARD -> Unit
                            }
                        }
                    }
                }
            }
        }
    }
}
