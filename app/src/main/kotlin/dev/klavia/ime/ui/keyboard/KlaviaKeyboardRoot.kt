package dev.klavia.ime.ui.keyboard

import android.view.View
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.klavia.core.model.ActivePanel
import dev.klavia.core.model.KeyAction
import dev.klavia.core.model.KlaviaSettings
import dev.klavia.core.model.OneHandedMode
import dev.klavia.core.model.PrivacyMode
import dev.klavia.engine.dict.GlidePoint
import dev.klavia.engine.dict.SuggestionCandidate
import dev.klavia.engine.dict.TypedTouchPoint
import dev.klavia.engine.geometry.LayoutGeometry
import dev.klavia.ime.data.ClipboardItemModel
import dev.klavia.ime.ime.ClipboardSuggestion
import dev.klavia.ime.ime.KeyboardUiState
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
    clipboardSuggestion: ClipboardSuggestion?,
    clipboardItems: List<ClipboardItemModel>,
    recentEmojis: List<String>,
    emojiPack: Noto3dEmojiPack?,
    isDirectBootLocked: Boolean,
    sessionResetToken: Int = 0,
    onKeyTap: (KeyAction, TypedTouchPoint?) -> Unit,
    onBackspaceRepeat: (deleteWord: Boolean) -> Unit,
    onBackspaceRepeatFinished: () -> Unit,
    onLongPressAlternate: (String) -> Unit,
    onGlobeLongPress: () -> Unit,
    onGlideComplete: (List<GlidePoint>, LayoutGeometry) -> Unit,
    onSpacebarCursorMove: (Int) -> Unit,
    onBackspaceSwipeDeleteWord: () -> Unit,
    onSuggestionTap: (SuggestionCandidate) -> Unit,
    onInlineMathTap: (replaceExpression: Boolean) -> Unit,
    onClipboardSuggestionPaste: (String) -> Unit,
    onClipboardSuggestionDismiss: () -> Unit,
    onToggleMasterMenu: () -> Unit,
    onOpenPanel: (ActivePanel) -> Unit,
    onToggleIncognito: () -> Unit,
    onSetOneHandedMode: (OneHandedMode) -> Unit,
    onSplitModeChanged: (Boolean) -> Unit,
    onEmojiSelected: (String) -> Unit,
    onClipboardPaste: (String) -> Unit,
    onClipboardTogglePin: (Long) -> Unit,
    onClipboardDelete: (Long) -> Unit,
    onClipboardClearUnpinned: () -> Unit,
    onOpenSettings: () -> Unit,
    onHapticTick: (strong: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val isOneHanded = settings.oneHandedMode != OneHandedMode.OFF
    val shouldSplit = !isOneHanded &&
        (settings.forceSplitLayout || (settings.splitLayoutOnWideScreens && screenWidthDp >= 600))

    LaunchedEffect(shouldSplit) {
        onSplitModeChanged(shouldSplit)
    }

    KlaviaExpressiveTheme(
        palette = settings.palette,
        themeMode = settings.themeMode,
        useDynamicColor = settings.useDynamicColor,
        incognito = uiState.policy.useIncognitoTheme,
        amoledBlack = settings.amoledBlack,
        customAccentArgb = settings.customAccentArgb,
    ) {
        val colors = MaterialTheme.colorScheme
        val density = LocalDensity.current
        val baseRowHeight = settings.heightPreset.rowHeightDp
        val effectiveRowHeight = if (settings.showNumberRow) (baseRowHeight - 4).coerceAtLeast(44) else baseRowHeight
        val estimatedGridHeight = (uiState.layout.rows.size * effectiveRowHeight) + ((uiState.layout.rows.size - 1) * 7)
        val shellShape = RoundedCornerShape(
            topStart = KlaviaDirectionBTokens.ShellTopRadius,
            topEnd = KlaviaDirectionBTokens.ShellTopRadius,
        )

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

        val keyboardBody: @Composable (Modifier) -> Unit = { bodyMod ->
            Column(modifier = bodyMod) {
                KlaviaTopBar(
                    suggestions = uiState.suggestions,
                    inlineMath = uiState.inlineMath,
                    clipboardSuggestion = clipboardSuggestion,
                    isComposing = uiState.composingWord.isNotEmpty(),
                    inlineAutofillViews = inlineAutofillViews,
                    showSuggestionsEnabled = settings.showSuggestions && uiState.policy.allowSuggestions,
                    expandPrimarySuggestion = settings.expandPrimarySuggestion,
                    highlightPrimarySuggestion = settings.highlightPrimarySuggestion,
                    suggestionHighlightArgb = settings.suggestionHighlightArgb,
                    masterMenuOpen = uiState.showMasterMenu,
                    activePanel = uiState.activePanel,
                    isIncognito = uiState.policy.useIncognitoTheme,
                    oneHandedMode = settings.oneHandedMode,
                    onSuggestionTap = onSuggestionTap,
                    onInlineMathTap = onInlineMathTap,
                    onClipboardSuggestionPaste = onClipboardSuggestionPaste,
                    onClipboardSuggestionDismiss = onClipboardSuggestionDismiss,
                    onToggleMasterMenu = onToggleMasterMenu,
                    onOpenPanel = onOpenPanel,
                    onToggleIncognito = onToggleIncognito,
                    onToggleOneHanded = {
                        onSetOneHandedMode(
                            if (settings.oneHandedMode == OneHandedMode.OFF) OneHandedMode.RIGHT else OneHandedMode.OFF,
                        )
                    },
                    onOpenSettings = onOpenSettings,
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Fixed-height panel stage: zero IME window resize when entering/leaving Emoji or Clipboard!
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(estimatedGridHeight.dp),
                ) {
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
                            keyCornerStyle = settings.keyCornerStyle,
                            glideEnabled = settings.glideTypingEnabled && uiState.policy.allowGlide,
                            showGlideTrail = settings.showGlideTrail,
                            spacebarCursorEnabled = settings.spacebarCursorControl,
                            backspaceSwipeEnabled = settings.backspaceSwipeDelete,
                            inputEnabled = !isOverlayTarget,
                            sessionResetToken = sessionResetToken,
                            onKeyTap = onKeyTap,
                            onBackspaceRepeat = onBackspaceRepeat,
                            onBackspaceRepeatFinished = onBackspaceRepeatFinished,
                            onLongPressAlternate = onLongPressAlternate,
                            onGlobeLongPress = onGlobeLongPress,
                            onGlideComplete = onGlideComplete,
                            onSpacebarCursorMove = onSpacebarCursorMove,
                            onBackspaceSwipeDeleteWord = onBackspaceSwipeDeleteWord,
                            onHapticTick = onHapticTick,
                        )
                    }

                    // Pure-GPU overlay stage (NO parent pointerInput so Emoji/Clipboard clicks & scrolls work natively!)
                    val renderedOverlay = lastOverlayPanel
                    if (showOverlay && renderedOverlay != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clipToBounds()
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
                                            onBackspace = { onKeyTap(KeyAction.Backspace, null) },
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
                                    ActivePanel.KEYBOARD -> Unit
                                }
                            }
                        }
                    }
                }
            }
        }

        Box(
            modifier = modifier
                .fillMaxWidth()
                .clip(shellShape)
                .background(colors.surfaceContainer)
                .border(BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.28f)), shellShape)
                .navigationBarsPadding()
                .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 20.dp),
        ) {
            if (!isOneHanded) {
                keyboardBody(Modifier.fillMaxWidth())
            } else {
                val totalHeight = KlaviaDirectionBTokens.TopBarHeight + 6.dp + estimatedGridHeight.dp
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (settings.oneHandedMode == OneHandedMode.RIGHT) {
                        OneHandedSideDock(
                            isAnchoredRight = true,
                            onFlipSide = { onSetOneHandedMode(OneHandedMode.LEFT) },
                            onExpandFull = { onSetOneHandedMode(OneHandedMode.OFF) },
                            modifier = Modifier
                                .weight(0.16f)
                                .height(totalHeight),
                        )
                        keyboardBody(Modifier.weight(0.84f))
                    } else {
                        keyboardBody(Modifier.weight(0.84f))
                        OneHandedSideDock(
                            isAnchoredRight = false,
                            onFlipSide = { onSetOneHandedMode(OneHandedMode.RIGHT) },
                            onExpandFull = { onSetOneHandedMode(OneHandedMode.OFF) },
                            modifier = Modifier
                                .weight(0.16f)
                                .height(totalHeight),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OneHandedSideDock(
    isAnchoredRight: Boolean,
    onFlipSide: () -> Unit,
    onExpandFull: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(colors.secondaryContainer)
                .clickable(onClick = onFlipSide),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isAnchoredRight) {
                    Icons.AutoMirrored.Rounded.KeyboardArrowLeft
                } else {
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight
                },
                contentDescription = "Перенести клавиатуру",
                tint = colors.onSecondaryContainer,
                modifier = Modifier.size(24.dp),
            )
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(colors.surfaceContainerHigh)
                .clickable(onClick = onExpandFull),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.OpenInFull,
                contentDescription = "Развернуть на всю ширину",
                tint = colors.onSurface,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
