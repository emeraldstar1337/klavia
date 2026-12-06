package dev.klavia.ime.ui.keyboard

import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.inline.InlineContentView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.klavia.core.calc.InlineMathMatch
import dev.klavia.core.model.ActivePanel
import dev.klavia.core.model.OneHandedMode
import dev.klavia.engine.dict.SuggestionCandidate
import dev.klavia.ime.R
import dev.klavia.ime.ime.ClipboardSuggestion
import dev.klavia.ime.ui.theme.KlaviaColorSchemes
import dev.klavia.ime.ui.theme.KlaviaDirectionBTokens
import dev.klavia.ime.ui.theme.KlaviaGoogleSans

private enum class CenterStripMode {
    MASTER_MENU,
    INLINE_MATH,
    INLINE_AUTOFILL,
    CLIPBOARD_CHIP,
    SUGGESTIONS,
}

/**
 * Strictly follows reference TopBar layout:
 * [ Master Grid / Incognito Hat+Glasses ] [ Suggestions / Clipboard Chip / Inline Math / Autofill / Master Menu ] [ Clipboard ] [ Emoji ]
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KlaviaTopBar(
    suggestions: List<SuggestionCandidate>,
    inlineMath: InlineMathMatch?,
    clipboardSuggestion: ClipboardSuggestion?,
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
    onClipboardSuggestionPaste: (String) -> Unit,
    onClipboardSuggestionDismiss: () -> Unit,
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
        inlineAutofillViews.isNotEmpty() && !isComposing && activePanel == ActivePanel.KEYBOARD -> CenterStripMode.INLINE_AUTOFILL
        clipboardSuggestion != null && !isComposing && activePanel == ActivePanel.KEYBOARD -> CenterStripMode.CLIPBOARD_CHIP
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

        // Center: Suggestions / Clipboard Chip / Inline Math / Inline Autofill / Expanded Master Menu
        var centerStripWidthPx by remember { mutableIntStateOf(0) }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .onSizeChanged { centerStripWidthPx = it.width },
            contentAlignment = Alignment.Center,
        ) {
            // Render InlineAutofillStrip OUTSIDE AnimatedContent so remote SurfaceView-backed
            // InlineContentView chips (Bitwarden, KeePassDX, Google Password Manager) are never
            // hidden or torn down by a Compose alpha graphicsLayer.
            if (centerMode == CenterStripMode.INLINE_AUTOFILL) {
                InlineAutofillStrip(views = inlineAutofillViews)
            } else {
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
                        CenterStripMode.CLIPBOARD_CHIP -> {
                            val clip = clipboardSuggestion
                            if (clip != null) {
                                ClipboardSuggestionChip(
                                    suggestion = clip,
                                    onPaste = { onClipboardSuggestionPaste(clip.text) },
                                    onDismiss = onClipboardSuggestionDismiss,
                                )
                            } else {
                                Spacer(modifier = Modifier.fillMaxWidth())
                            }
                        }
                        CenterStripMode.INLINE_AUTOFILL -> {
                            Spacer(modifier = Modifier.fillMaxWidth())
                        }
                        CenterStripMode.SUGGESTIONS -> {
                            if (showSuggestionsEnabled && suggestions.isNotEmpty() && activePanel == ActivePanel.KEYBOARD) {
                                val shown = suggestions.take(3)
                                AdaptiveSuggestionStrip(
                                    suggestions = shown,
                                    viewportWidthPx = centerStripWidthPx,
                                    expandPrimarySuggestion = expandPrimarySuggestion,
                                    primaryBg = primaryBg,
                                    primaryFg = primaryFg,
                                    onSuggestionTap = onSuggestionTap,
                                )
                            } else {
                                Spacer(modifier = Modifier.fillMaxWidth())
                            }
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ClipboardSuggestionChip(
    suggestion: ClipboardSuggestion,
    onPaste: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val radius by animateDpAsState(
        targetValue = if (pressed) 8.dp else 18.dp,
        animationSpec = motion.fastSpatialSpec(),
        label = "clipChipRadius",
    )
    val bg = if (suggestion.isSensitive) colors.tertiaryContainer else colors.secondaryContainer
    val fg = if (suggestion.isSensitive) colors.onTertiaryContainer else colors.onSecondaryContainer

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(radius))
            .background(bg)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onPaste)
            .padding(start = 10.dp, end = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.ContentPaste,
            contentDescription = "Вставить из буфера",
            tint = fg,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = suggestion.displayPreview,
            fontFamily = KlaviaGoogleSans,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(fg.copy(alpha = 0.12f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Скрыть",
                tint = fg,
                modifier = Modifier.size(14.dp),
            )
        }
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
 * Master Menu hidden behind the left grid button: Incognito (hat+glasses), One-Handed Mode (hand+phone), Settings.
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

        // One-Handed Mode toggle pill (hand holding phone icon)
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
                painter = painterResource(R.drawable.ic_one_handed),
                contentDescription = "Режим одной рукой",
                tint = if (oneHandedActive) colors.onPrimary else colors.onSecondaryContainer,
                modifier = Modifier.size(21.dp),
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

@Composable
private fun AdaptiveSuggestionStrip(
    suggestions: List<SuggestionCandidate>,
    viewportWidthPx: Int,
    expandPrimarySuggestion: Boolean,
    primaryBg: Color,
    primaryFg: Color,
    onSuggestionTap: (SuggestionCandidate) -> Unit,
) {
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val gapPx = with(density) { 6.dp.roundToPx() }
    val pillHeightPx = with(density) { 36.dp.roundToPx() }
    val minPillPx = with(density) { 54.dp.roundToPx() }
    val maxPillPx = with(density) { 260.dp.roundToPx() }

    LaunchedEffect(suggestions.firstOrNull()?.word, suggestions.size) {
        if (scrollState.value != 0) {
            scrollState.scrollTo(0)
        }
    }

    Layout(
        content = {
            suggestions.forEachIndexed { idx, candidate ->
                SuggestionPillChip(
                    word = candidate.word,
                    isPrimary = idx == 0,
                    primaryBg = primaryBg,
                    primaryFg = primaryFg,
                    onClick = { onSuggestionTap(candidate) },
                )
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState),
    ) { measurables, _ ->
        val count = measurables.size
        if (count == 0) {
            return@Layout layout(viewportWidthPx.coerceAtLeast(0), pillHeightPx) {}
        }

        val naturalWidths = IntArray(count) { i ->
            measurables[i].maxIntrinsicWidth(pillHeightPx).coerceIn(minPillPx, maxPillPx)
        }
        val totalGaps = gapPx * (count - 1)
        val totalNatural = naturalWidths.sum() + totalGaps

        val targetWidths = IntArray(count)
        if (viewportWidthPx <= 0 || totalNatural >= viewportWidthPx) {
            // Long words overflow the narrow center strip: keep full readable width for every pill
            // so words are never chopped to "перез…" and let the strip scroll smoothly.
            for (i in 0 until count) targetWidths[i] = naturalWidths[i]
        } else if (expandPrimarySuggestion || count >= 3) {
            // All pills fit inside the strip: distribute spare width proportionally across pills.
            val extra = viewportWidthPx - totalNatural
            val naturalSum = naturalWidths.sum().coerceAtLeast(1)
            var assignedExtra = 0
            for (i in 0 until count) {
                val share = if (i == count - 1) {
                    extra - assignedExtra
                } else {
                    (extra.toLong() * naturalWidths[i] / naturalSum).toInt()
                }
                assignedExtra += share
                targetWidths[i] = naturalWidths[i] + share
            }
        } else {
            // Compact mode (expandPrimarySuggestion == false) with 1–2 suggestions:
            // keep short words compact (~1/3 width) while letting a long word take its full natural width.
            val slotThird = ((viewportWidthPx - gapPx * 2) / 3).coerceAtLeast(minPillPx)
            var used = 0
            for (i in 0 until count) {
                val w = maxOf(naturalWidths[i], slotThird)
                targetWidths[i] = w
                used += w
            }
            val overflow = (used + totalGaps) - viewportWidthPx
            if (overflow > 0) {
                // Keep full natural width when 2 medium pills exceed 2/3, never shrinking below naturalWidths
                for (i in 0 until count) {
                    targetWidths[i] = naturalWidths[i]
                }
            }
        }

        val placeables = Array(count) { i ->
            measurables[i].measure(Constraints.fixed(targetWidths[i], pillHeightPx))
        }
        val contentWidth = targetWidths.sum() + totalGaps
        val layoutWidth = maxOf(contentWidth, viewportWidthPx)
        layout(layoutWidth, pillHeightPx) {
            var x = 0
            for (i in 0 until count) {
                placeables[i].placeRelative(x = x, y = 0)
                x += placeables[i].width + gapPx
            }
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
    val adaptiveFontSp = when {
        word.length >= 15 -> 12.sp
        word.length >= 11 -> 13.sp
        else -> 14.sp
    }

    Box(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(radius))
            .background(if (isPrimary) primaryBg else colors.surfaceContainerHigh)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = word,
            fontFamily = KlaviaGoogleSans,
            fontWeight = if (isPrimary) FontWeight.Bold else FontWeight.SemiBold,
            fontSize = adaptiveFontSp,
            color = if (isPrimary) primaryFg else colors.onSurface,
            maxLines = 1,
            softWrap = false,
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
            .fillMaxHeight(),
        factory = { ctx ->
            HorizontalScrollView(ctx).apply {
                isHorizontalScrollBarEnabled = false
                isFillViewport = true
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(
                    LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    },
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        Gravity.CENTER_VERTICAL,
                    ),
                )
            }
        },
        update = { scroll ->
            val container = scroll.getChildAt(0) as LinearLayout
            val unchanged = container.childCount == views.size &&
                (0 until container.childCount).all { idx -> container.getChildAt(idx) === views[idx] }
            if (unchanged) return@AndroidView

            runCatching {
                container.removeAllViews()
                val gapPx = (6 * scroll.resources.displayMetrics.density).toInt()
                views.forEachIndexed { idx, child ->
                    (child.parent as? ViewGroup)?.removeView(child)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && child is InlineContentView) {
                        runCatching { child.setZOrderedOnTop(true) }
                    }
                    val lp = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        marginEnd = if (idx < views.lastIndex) gapPx else 0
                    }
                    container.addView(child, lp)
                }
                scroll.requestLayout()
            }
        },
        onRelease = { scroll ->
            runCatching { (scroll.getChildAt(0) as? ViewGroup)?.removeAllViews() }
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
