package dev.klavia.ime.ui.keyboard

import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import dev.klavia.ime.ui.theme.KlaviaDirectionBTokens
import dev.klavia.ime.ui.theme.KlaviaExpressiveTheme

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KlaviaKeyboardRoot(
    uiState: KeyboardUiState,
    settings: KlaviaSettings,
    inlineAutofillViews: List<View>,
    clipboardItems: List<ClipboardItemModel>,
    recentEmojis: List<String>,
    isDirectBootLocked: Boolean,
    onKeyTap: (KeyAction) -> Unit,
    onLongPressAlternate: (String) -> Unit,
    onGlobeLongPress: () -> Unit,
    onGlideComplete: (List<GlidePoint>, LayoutGeometry) -> Unit,
    onSpacebarCursorMove: (Int) -> Unit,
    onBackspaceSwipeDeleteWord: () -> Unit,
    onSuggestionTap: (SuggestionCandidate) -> Unit,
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
        val motion = MaterialTheme.motionScheme
        // Comfortable row height (lifted proportionally when no separate number row is shown)
        val baseRowHeight = settings.heightPreset.rowHeightDp
        val effectiveRowHeight = if (settings.showNumberRow) (baseRowHeight - 4).coerceAtLeast(44) else baseRowHeight
        val estimatedGridHeight = (uiState.layout.rows.size * effectiveRowHeight) + ((uiState.layout.rows.size - 1) * 7)
        val shellShape = RoundedCornerShape(
            topStart = KlaviaDirectionBTokens.ShellTopRadius,
            topEnd = KlaviaDirectionBTokens.ShellTopRadius,
        )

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
                isComposing = uiState.composingWord.isNotEmpty(),
                inlineAutofillViews = inlineAutofillViews,
                showSuggestionsEnabled = settings.showSuggestions && uiState.policy.allowSuggestions,
                masterMenuOpen = uiState.showMasterMenu,
                activePanel = uiState.activePanel,
                isIncognito = uiState.policy.useIncognitoTheme,
                onSuggestionTap = onSuggestionTap,
                onToggleMasterMenu = onToggleMasterMenu,
                onOpenPanel = onOpenPanel,
                onToggleIncognito = onToggleIncognito,
                onOpenSettings = onOpenSettings,
            )

            Spacer(modifier = Modifier.height(6.dp))

            AnimatedContent(
                targetState = uiState.activePanel,
                transitionSpec = {
                    (fadeIn(motion.fastEffectsSpec()) + scaleIn(initialScale = 0.96f, animationSpec = motion.defaultSpatialSpec())) togetherWith
                        fadeOut(motion.fastEffectsSpec())
                },
                label = "activePanel",
            ) { panel ->
                when (panel) {
                    ActivePanel.KEYBOARD -> {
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
                    ActivePanel.EMOJI -> {
                        EmojiPanel(
                            recentEmojis = recentEmojis,
                            isIncognito = uiState.policy.mode != PrivacyMode.NORMAL,
                            panelHeightDp = estimatedGridHeight.coerceAtLeast(245),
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
                            panelHeightDp = estimatedGridHeight.coerceAtLeast(245),
                            onPaste = onClipboardPaste,
                            onTogglePin = onClipboardTogglePin,
                            onDelete = onClipboardDelete,
                            onClearUnpinned = onClipboardClearUnpinned,
                            onBackToKeyboard = { onOpenPanel(ActivePanel.KEYBOARD) },
                        )
                    }
                    ActivePanel.CALCULATOR -> {
                        CalculatorPanel(
                            panelHeightDp = estimatedGridHeight.coerceAtLeast(255),
                            onInsertResult = onCalculatorInsert,
                            onBackToKeyboard = { onOpenPanel(ActivePanel.KEYBOARD) },
                            onHapticTick = { onHapticTick(false) },
                        )
                    }
                }
            }
        }
    }
}
