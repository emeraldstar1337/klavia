package dev.klavia.ime.ui.keyboard

import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import dev.klavia.core.model.ThemeMode
import dev.klavia.core.model.ThemePalette
import dev.klavia.engine.dict.GlidePoint
import dev.klavia.engine.dict.SuggestionCandidate
import dev.klavia.engine.geometry.LayoutGeometry
import dev.klavia.ime.data.ClipboardItemModel
import dev.klavia.ime.ime.KeyboardUiState
import dev.klavia.ime.ui.panels.ClipboardPanel
import dev.klavia.ime.ui.panels.EmojiPanel
import dev.klavia.ime.ui.panels.QuickThemePanel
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
    onRestoreDeletedWords: () -> Unit,
    onSuggestionTap: (SuggestionCandidate) -> Unit,
    onToggleToolbar: () -> Unit,
    onOpenPanel: (ActivePanel) -> Unit,
    onToggleIncognito: () -> Unit,
    onEmojiSelected: (String) -> Unit,
    onClipboardPaste: (String) -> Unit,
    onClipboardTogglePin: (Long) -> Unit,
    onClipboardDelete: (Long) -> Unit,
    onClipboardClearUnpinned: () -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit,
    onSelectPalette: (ThemePalette) -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onToggleBorders: (Boolean) -> Unit,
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
        val rowHeight = settings.heightPreset.rowHeightDp
        val estimatedGridHeight = (uiState.layout.rows.size * rowHeight) + ((uiState.layout.rows.size - 1) * 6)

        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(
                    RoundedCornerShape(
                        topStart = KlaviaDirectionBTokens.ShellTopRadius,
                        topEnd = KlaviaDirectionBTokens.ShellTopRadius,
                    ),
                )
                .background(colors.surfaceContainer)
                .navigationBarsPadding()
                .padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 8.dp),
        ) {
            KlaviaTopBar(
                suggestions = uiState.suggestions,
                isComposing = uiState.composingWord.isNotEmpty(),
                inlineAutofillViews = inlineAutofillViews,
                undoRestoreText = uiState.undoRestoreText,
                showSuggestionsEnabled = settings.showSuggestions && uiState.policy.allowSuggestions,
                toolbarExpanded = uiState.showToolbarExpanded,
                activePanel = uiState.activePanel,
                isIncognito = uiState.policy.useIncognitoTheme,
                onSuggestionTap = onSuggestionTap,
                onRestoreDeletedWords = onRestoreDeletedWords,
                onToggleToolbar = onToggleToolbar,
                onOpenPanel = onOpenPanel,
                onToggleIncognito = onToggleIncognito,
                onOpenSettings = onOpenSettings,
            )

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
                            rowHeightDp = rowHeight,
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
                            isIncognito = !uiState.policy.allowPersonalRead,
                            panelHeightDp = estimatedGridHeight.coerceAtLeast(210),
                            onEmojiSelected = onEmojiSelected,
                            onBackspace = { onKeyTap(KeyAction.Backspace) },
                            onBackToKeyboard = { onOpenPanel(ActivePanel.KEYBOARD) },
                        )
                    }
                    ActivePanel.CLIPBOARD -> {
                        ClipboardPanel(
                            items = clipboardItems,
                            isIncognito = !uiState.policy.allowPersonalRead,
                            isDirectBootLocked = isDirectBootLocked,
                            panelHeightDp = estimatedGridHeight.coerceAtLeast(210),
                            onPaste = onClipboardPaste,
                            onTogglePin = onClipboardTogglePin,
                            onDelete = onClipboardDelete,
                            onClearUnpinned = onClipboardClearUnpinned,
                            onBackToKeyboard = { onOpenPanel(ActivePanel.KEYBOARD) },
                        )
                    }
                    ActivePanel.QUICK_THEME -> {
                        QuickThemePanel(
                            settings = settings,
                            panelHeightDp = estimatedGridHeight.coerceAtLeast(210),
                            onToggleDynamicColor = onToggleDynamicColor,
                            onSelectPalette = onSelectPalette,
                            onSelectThemeMode = onSelectThemeMode,
                            onToggleBorders = onToggleBorders,
                            onOpenSettings = onOpenSettings,
                            onBackToKeyboard = { onOpenPanel(ActivePanel.KEYBOARD) },
                        )
                    }
                }
            }
        }
    }
}
