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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Smartphone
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.klavia.core.calc.InlineMathMatch
import dev.klavia.core.model.ActivePanel
import dev.klavia.core.model.OneHandedMode
import dev.klavia.engine.dict.SuggestionCandidate
import dev.klavia.ime.R
import dev.klavia.ime.ui.theme.KlaviaColorSchemes
import dev.klavia.ime.ui.theme.KlaviaDirectionBTokens
import dev.klavia.ime.ui.theme.KlaviaGoogleSans

private enum class CenterStripMode {
    MASTER_MENU,
    INLINE_MATH,
    INLINE_AUTOFILL,
    SUGGESTIONS,
}

/**
 * Strictly follows reference TopBar layout:
 * [ Master Grid / Incognito Hat+Glasses ] [ Suggestions / Inline Math / Autofill / Master Menu ] [ Clipboard ] [ Emoji ]
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KlaviaTopBar(
    suggestions: List<SuggestionCandidate>,
    inlineMath: InlineMathMatch?,
    isComposing: Boolean,
    inlineAutofillViews: List<View>,
    showSuggestionsEnabled: Boolean,
    expandPrimarySuggestion: Boolean,
    highlightPrimarySuggestion: Boolean,
    suggestionHighlightArgb: Long?,
    masterMenuOpen: Boolean,
    activePanel: ActivePanel,
    isIncognito: Boolean,
    oneHandedMode: OneHandedMode,
    onSuggestionTap: (SuggestionCandidate) -> Unit,
    onInlineMathTap: (replaceExpression: Boolean) -> Unit,
    onToggleMasterMenu: () -> Unit,
    onOpenPanel: (ActivePanel) -> Unit,
    onToggleIncognito: () -> Unit,
    onToggleOneHanded: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme

    val centerMode = when {
        masterMenuOpen -> CenterStripMode.MASTER_MENU
        inlineMath != null && activePanel == ActivePanel.KEYBOARD -> CenterStripMode.INLINE_MATH
        inlineAutofillViews.isNotEmpty() && !isComposing -> CenterStripMode.INLINE_AUTOFILL
        else -> CenterStripMode.SUGGESTIONS
    }

    val primaryBg = if (!highlightPrimarySuggestion) {
        colors.surfaceContainerHigh
    } else if (suggestionHighlightArgb != null) {
        Color(suggestionHighlightArgb)
    } else {
        colors.tertiaryContainer
    }
    val primaryFg = if (!highlightPrimarySuggestion) {
        colors.onSurface
    } else if (suggestionHighlightArgb != null) {
        KlaviaColorSchemes.contrastOnColor(Color(suggestionHighlightArgb))
    } else {
        colors.onTertiaryContainer
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(KlaviaDirectionBTokens.TopBarHeight)
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left: Master Button (or Hero #2 Incognito Hat-and-Glasses in MaterialShapes.SoftBurst)
        if (isIncognito && !masterMenuOpen) {
            IncognitoHeroBadge(onClick = onToggleMasterMenu)
        } else {
            TopBarCircleButton(
                icon = Icons.Rounded.GridView,
                contentDescription = "Меню инструментов",
                selected = masterMenuOpen,
                containerColor = if (masterMenuOpen) colors.primary else colors.secondaryContainer,
                contentColor = if (masterMenuOpen) colors.onPrimary else colors.onSecondaryContainer,
                onClick = onToggleMasterMenu,
            )
        }

        // Center: Suggestions / Inline Math / Inline Autofill / Expanded Master Menu
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = centerMode,
                transitionSpec = {
                    fadeIn(motion.fastEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec())
                },
                label = "topBarCenter",
            ) { mode ->
                when (mode) {
                    CenterStripMode.MASTER_MENU -> {
                        MasterMenuStrip(
                            isIncognito = isIncognito,
                            oneHandedActive = oneHandedMode != OneHandedMode.OFF,
                            onToggleIncognito = onToggleIncognito,
                            onToggleOneHanded = onToggleOneHanded,
                            onOpenSettings = onOpenSettings,
                        )
                    }
                    CenterStripMode.INLINE_MATH -> {
                        val math = inlineMath
                        if (math != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (math.endsWithEquals) {
                                    SuggestionPillChip(
                                        word = math.result,
                                        isPrimary = true,
                                        primaryBg = primaryBg,
                                        primaryFg = primaryFg,
                                        onClick = { onInlineMathTap(false) },
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    SuggestionPillChip(
                                        word = math.result,
                                        isPrimary = true,
                                        primaryBg = primaryBg,
                                        primaryFg = primaryFg,
                                        onClick = { onInlineMathTap(true) },
                                        modifier = Modifier.weight(1f),
                                    )
                                    SuggestionPillChip(
                                        word = "= ${math.result}",
                                        isPrimary = false,
                                        primaryBg = primaryBg,
                                        primaryFg = primaryFg,
                                        onClick = { onInlineMathTap(false) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        } else {
                            Spacer(modifier = Modifier.fillMaxWidth())
                        }
                    }
                    CenterStripMode.INLINE_AUTOFILL -> {
                        InlineAutofillStrip(views = inlineAutofillViews)
                    }
                    CenterStripMode.SUGGESTIONS -> {
                        if (showSuggestionsEnabled && suggestions.isNotEmpty() && activePanel == ActivePanel.KEYBOARD) {
                            val shown = suggestions.take(3)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (expandPrimarySuggestion) {
                                    shown.forEachIndexed { idx, candidate ->
                                        SuggestionPillChip(
                                            word = candidate.word,
                                            isPrimary = idx == 0,
                                            primaryBg = primaryBg,
                                            primaryFg = primaryFg,
                                            onClick = { onSuggestionTap(candidate) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                } else {
                                    // Fixed 3-slot grid so a single suggestion never expands across the whole bar
                                    for (slot in 0 until 3) {
                                        val candidate = shown.getOrNull(slot)
                                        if (candidate != null) {
                                            SuggestionPillChip(
                                                word = candidate.word,
                                                isPrimary = slot == 0,
                                                primaryBg = primaryBg,
                                                primaryFg = primaryFg,
                                                onClick = { onSuggestionTap(candidate) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        } else {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        } else {
                            Spacer(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }

        // Right: Clipboard + Emoji (always visible on the right of suggestions)
        TopBarCircleButton(
            icon = if (activePanel == ActivePanel.CLIPBOARD) Icons.Rounded.ContentPaste else Icons.Outlined.ContentPaste,
            contentDescription = "Буфер обмена",
            selected = activePanel == ActivePanel.CLIPBOARD,
            containerColor = if (activePanel == ActivePanel.CLIPBOARD) colors.primary else colors.surfaceContainerHigh,
            contentColor = if (activePanel == ActivePanel.CLIPBOARD) colors.onPrimary else colors.onSurface,
            onClick = {
                onOpenPanel(if (activePanel == ActivePanel.CLIPBOARD) ActivePanel.KEYBOARD else ActivePanel.CLIPBOARD)
            },
        )
        TopBarCircleButton(
            icon = if (activePanel == ActivePanel.EMOJI) Icons.Rounded.EmojiEmotions else Icons.Outlined.EmojiEmotions,
            contentDescription = "Смайлики",
            selected = activePanel == ActivePanel.EMOJI,
            containerColor = if (activePanel == ActivePanel.EMOJI) colors.primary else colors.surfaceContainerHigh,
            contentColor = if (activePanel == ActivePanel.EMOJI) colors.onPrimary else colors.onSurface,
            onClick = {
                onOpenPanel(if (activePanel == ActivePanel.EMOJI) ActivePanel.KEYBOARD else ActivePanel.EMOJI)
            },
        )
    }
}

/**
 * Hero Moment #2: Incognito hat-and-glasses emblem inside MaterialShapes.SoftBurst.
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
            .size(38.dp)
            .clip(burstShape)
            .background(colors.tertiary)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_incognito),
            contentDescription = "Инкогнито",
            tint = colors.onTertiary,
            modifier = Modifier.size(21.dp),
        )
    }
}

/**
 * Master Menu hidden behind the left grid button: Incognito (hat+glasses), One-Handed Mode, Settings.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MasterMenuStrip(
    isIncognito: Boolean,
    oneHandedActive: Boolean,
    onToggleIncognito: () -> Unit,
    onToggleOneHanded: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Incognito toggle pill (hat + glasses)
        Row(
            modifier = Modifier
                .weight(1f)
                .height(38.dp)
                .clip(RoundedCornerShape(if (isIncognito) 12.dp else 20.dp))
                .background(if (isIncognito) colors.tertiary else colors.secondaryContainer)
                .clickable(onClick = onToggleIncognito)
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_incognito),
                contentDescription = "Инкогнито",
                tint = if (isIncognito) colors.onTertiary else colors.onSecondaryContainer,
                modifier = Modifier.size(19.dp),
            )
        }

        // One-Handed Mode toggle pill
        Row(
            modifier = Modifier
                .weight(1f)
                .height(38.dp)
                .clip(RoundedCornerShape(if (oneHandedActive) 12.dp else 20.dp))
                .background(if (oneHandedActive) colors.primary else colors.secondaryContainer)
                .clickable(onClick = onToggleOneHanded)
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (oneHandedActive) Icons.Rounded.Smartphone else Icons.Outlined.Smartphone,
                contentDescription = "Режим одной рукой",
                tint = if (oneHandedActive) colors.onPrimary else colors.onSecondaryContainer,
                modifier = Modifier.size(19.dp),
            )
        }

        // Settings pill
        Row(
            modifier = Modifier
                .weight(1f)
                .height(38.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.secondaryContainer)
                .clickable(onClick = onOpenSettings)
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = "Настройки",
                tint = colors.onSecondaryContainer,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SuggestionPillChip(
    word: String,
    isPrimary: Boolean,
    primaryBg: Color,
    primaryFg: Color,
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
            .height(36.dp)
            .clip(RoundedCornerShape(radius))
            .background(if (isPrimary) primaryBg else colors.surfaceContainerHigh)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = word,
            fontFamily = KlaviaGoogleSans,
            fontWeight = if (isPrimary) FontWeight.Bold else FontWeight.SemiBold,
            fontSize = 14.sp,
            color = if (isPrimary) primaryFg else colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun InlineAutofillStrip(
    views: List<View>,
) {
    AndroidView(
        modifier = Modifier
            .fillMaxWidth()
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TopBarCircleButton(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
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
        label = "topBtnRadius",
    )

    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(radius))
            .background(containerColor)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = contentColor,
            modifier = Modifier.size(20.dp),
        )
    }
}
