package dev.klavia.ime.ui.keyboard

import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.klavia.core.model.ActivePanel
import dev.klavia.engine.dict.SuggestionCandidate
import dev.klavia.ime.ui.theme.KlaviaDirectionBTokens

private enum class TopBarVisualMode {
    UNDO_RESTORE,
    INLINE_AUTOFILL,
    SUGGESTIONS,
    ICON_TOOLBAR,
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KlaviaTopBar(
    suggestions: List<SuggestionCandidate>,
    isComposing: Boolean,
    inlineAutofillViews: List<View>,
    undoRestoreText: String?,
    showSuggestionsEnabled: Boolean,
    toolbarExpanded: Boolean,
    activePanel: ActivePanel,
    isIncognito: Boolean,
    onSuggestionTap: (SuggestionCandidate) -> Unit,
    onRestoreDeletedWords: () -> Unit,
    onToggleToolbar: () -> Unit,
    onOpenPanel: (ActivePanel) -> Unit,
    onToggleIncognito: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = MaterialTheme.motionScheme
    val mode = when {
        !undoRestoreText.isNullOrEmpty() -> TopBarVisualMode.UNDO_RESTORE
        inlineAutofillViews.isNotEmpty() && !isComposing && !toolbarExpanded -> TopBarVisualMode.INLINE_AUTOFILL
        showSuggestionsEnabled && suggestions.isNotEmpty() && !toolbarExpanded && activePanel == ActivePanel.KEYBOARD ->
            TopBarVisualMode.SUGGESTIONS
        else -> TopBarVisualMode.ICON_TOOLBAR
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(KlaviaDirectionBTokens.TopBarHeight)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = mode,
            transitionSpec = {
                fadeIn(motion.fastEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec())
            },
            label = "topBarMode",
        ) { currentMode ->
            when (currentMode) {
                TopBarVisualMode.UNDO_RESTORE -> {
                    UndoRestoreStrip(
                        preview = undoRestoreText.orEmpty(),
                        isIncognito = isIncognito,
                        onToggleIncognito = onToggleIncognito,
                        onRestore = onRestoreDeletedWords,
                    )
                }
                TopBarVisualMode.INLINE_AUTOFILL -> {
                    InlineAutofillStrip(
                        views = inlineAutofillViews,
                        isIncognito = isIncognito,
                        onToggleToolbar = onToggleToolbar,
                        onToggleIncognito = onToggleIncognito,
                    )
                }
                TopBarVisualMode.SUGGESTIONS -> {
                    SuggestionsStrip(
                        suggestions = suggestions,
                        isIncognito = isIncognito,
                        onSuggestionTap = onSuggestionTap,
                        onToggleToolbar = onToggleToolbar,
                        onOpenEmoji = { onOpenPanel(ActivePanel.EMOJI) },
                        onOpenClipboard = { onOpenPanel(ActivePanel.CLIPBOARD) },
                    )
                }
                TopBarVisualMode.ICON_TOOLBAR -> {
                    IconToolbarStrip(
                        activePanel = activePanel,
                        isIncognito = isIncognito,
                        onOpenPanel = onOpenPanel,
                        onToggleIncognito = onToggleIncognito,
                        onOpenSettings = onOpenSettings,
                    )
                }
            }
        }
    }
}

/**
 * Hero Moment #2: Expressive Incognito emblem badge rendered in M3 MaterialShapes.SoftBurst
 * with tertiary color role (replaces text labels on Spacebar).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun IncognitoHeroBadge(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val burstShape = MaterialShapes.SoftBurst.toShape()
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(burstShape)
            .background(colors.tertiary)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Shield,
            contentDescription = "Режим Инкогнито активен",
            tint = colors.onTertiary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun IconToolbarStrip(
    activePanel: ActivePanel,
    isIncognito: Boolean,
    onOpenPanel: (ActivePanel) -> Unit,
    onToggleIncognito: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolbarIconPill(
            icon = if (activePanel == ActivePanel.EMOJI) Icons.Rounded.EmojiEmotions else Icons.Outlined.EmojiEmotions,
            contentDescription = "Эмодзи",
            selected = activePanel == ActivePanel.EMOJI,
            onClick = {
                onOpenPanel(if (activePanel == ActivePanel.EMOJI) ActivePanel.KEYBOARD else ActivePanel.EMOJI)
            },
        )
        ToolbarIconPill(
            icon = if (activePanel == ActivePanel.CLIPBOARD) Icons.Rounded.ContentPaste else Icons.Outlined.ContentPaste,
            contentDescription = "Буфер обмена",
            selected = activePanel == ActivePanel.CLIPBOARD,
            onClick = {
                onOpenPanel(if (activePanel == ActivePanel.CLIPBOARD) ActivePanel.KEYBOARD else ActivePanel.CLIPBOARD)
            },
        )
        if (isIncognito) {
            IncognitoHeroBadge(onClick = onToggleIncognito)
        } else {
            ToolbarIconPill(
                icon = Icons.Outlined.Shield,
                contentDescription = "Инкогнито",
                selected = false,
                onClick = onToggleIncognito,
            )
        }
        ToolbarIconPill(
            icon = if (activePanel == ActivePanel.QUICK_THEME) Icons.Rounded.Palette else Icons.Outlined.Palette,
            contentDescription = "Быстрая тема",
            selected = activePanel == ActivePanel.QUICK_THEME,
            onClick = {
                onOpenPanel(if (activePanel == ActivePanel.QUICK_THEME) ActivePanel.KEYBOARD else ActivePanel.QUICK_THEME)
            },
        )
        ToolbarIconPill(
            icon = Icons.Outlined.Settings,
            contentDescription = "Настройки",
            selected = false,
            onClick = onOpenSettings,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SuggestionsStrip(
    suggestions: List<SuggestionCandidate>,
    isIncognito: Boolean,
    onSuggestionTap: (SuggestionCandidate) -> Unit,
    onToggleToolbar: () -> Unit,
    onOpenEmoji: () -> Unit,
    onOpenClipboard: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isIncognito) {
            IncognitoHeroBadge(onClick = onToggleToolbar)
        } else {
            ToolbarIconPill(
                icon = Icons.Rounded.Apps,
                contentDescription = "Панель инструментов",
                selected = false,
                onClick = onToggleToolbar,
            )
        }

        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            suggestions.take(3).forEachIndexed { idx, candidate ->
                val isPrimary = idx == 0
                SuggestionPillChip(
                    word = candidate.word,
                    isPrimary = isPrimary,
                    onClick = { onSuggestionTap(candidate) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        ToolbarIconPill(
            icon = Icons.Outlined.EmojiEmotions,
            contentDescription = "Эмодзи",
            selected = false,
            containerColor = colors.surfaceContainerHigh,
            contentColor = colors.onSurfaceVariant,
            onClick = onOpenEmoji,
        )
        ToolbarIconPill(
            icon = Icons.Outlined.ContentPaste,
            contentDescription = "Буфер обмена",
            selected = false,
            containerColor = colors.surfaceContainerHigh,
            contentColor = colors.onSurfaceVariant,
            onClick = onOpenClipboard,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SuggestionPillChip(
    word: String,
    isPrimary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val radius by animateDpAsState(
        targetValue = if (pressed) 8.dp else 20.dp,
        animationSpec = motion.fastSpatialSpec(),
        label = "chipRadius",
    )

    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(radius))
            .background(if (isPrimary) colors.tertiaryContainer else colors.surfaceContainerHigh)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = word,
            // M3E Emphasized Label Large (Bold) for top suggestion vs Baseline Label Large (Medium)
            style = if (isPrimary) {
                MaterialTheme.typography.labelLargeEmphasized
            } else {
                MaterialTheme.typography.labelLarge
            },
            color = if (isPrimary) colors.onTertiaryContainer else colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UndoRestoreStrip(
    preview: String,
    isIncognito: Boolean,
    onToggleIncognito: () -> Unit,
    onRestore: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isIncognito) {
            IncognitoHeroBadge(onClick = onToggleIncognito)
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.tertiaryContainer)
                .clickable(onClick = onRestore)
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Undo,
                contentDescription = null,
                tint = colors.onTertiaryContainer,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "Вернуть «${preview.trim().take(24)}»",
                style = MaterialTheme.typography.labelLargeEmphasized,
                color = colors.onTertiaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InlineAutofillStrip(
    views: List<View>,
    isIncognito: Boolean,
    onToggleToolbar: () -> Unit,
    onToggleIncognito: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clipToBounds(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isIncognito) {
            IncognitoHeroBadge(onClick = onToggleIncognito)
        } else {
            ToolbarIconPill(
                icon = Icons.Rounded.Apps,
                contentDescription = "Панель инструментов",
                selected = false,
                onClick = onToggleToolbar,
            )
        }

        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clipToBounds(),
            factory = { ctx ->
                HorizontalScrollView(ctx).apply {
                    isHorizontalScrollBarEnabled = false
                    clipToPadding = true
                    clipChildren = true
                    addView(
                        LinearLayout(ctx).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = android.view.Gravity.CENTER_VERTICAL
                        },
                        ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        ),
                    )
                }
            },
            update = { scroll ->
                val container = scroll.getChildAt(0) as LinearLayout
                container.removeAllViews()
                val gapPx = (6 * scroll.resources.displayMetrics.density).toInt()
                for (child in views) {
                    (child.parent as? ViewGroup)?.removeView(child)
                    val lp = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { marginEnd = gapPx }
                    container.addView(child, lp)
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ToolbarIconPill(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    onClick: () -> Unit,
    containerColor: Color? = null,
    contentColor: Color? = null,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val radius by animateDpAsState(
        targetValue = when {
            pressed -> KlaviaDirectionBTokens.ModifierPressedRadius
            selected -> KlaviaDirectionBTokens.ToggleSelectedRadius
            else -> KlaviaDirectionBTokens.ModifierRestRadius
        },
        animationSpec = motion.fastSpatialSpec(),
        label = "tbRadius",
    )

    val bg = containerColor ?: if (selected) colors.primary else colors.secondaryContainer
    val fg = contentColor ?: if (selected) colors.onPrimary else colors.onSecondaryContainer

    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(radius))
            .background(bg)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = fg,
            modifier = Modifier.size(19.dp),
        )
    }
}
