package dev.klavia.ime.ui.keyboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardCapslock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.klavia.core.model.ImeActionType
import dev.klavia.core.model.KeyAction
import dev.klavia.core.model.KeySpec
import dev.klavia.core.model.KeyVisualRole
import dev.klavia.core.model.ShiftState
import dev.klavia.ime.ui.theme.KlaviaDirectionBTokens

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KeyboardKeyCell(
    key: KeySpec,
    isPressed: Boolean,
    shiftState: ShiftState,
    showBorders: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme

    val isShiftActive = key.role == KeyVisualRole.SHIFT_TOGGLE && shiftState != ShiftState.OFF

    val baseContainerColor = when (key.role) {
        KeyVisualRole.LETTER, KeyVisualRole.SPACE, KeyVisualRole.NUMPAD_DIGIT -> colors.surfaceContainerHighest
        KeyVisualRole.MODIFIER -> colors.secondaryContainer
        KeyVisualRole.SHIFT_TOGGLE -> if (isShiftActive) colors.primary else colors.secondaryContainer
        KeyVisualRole.PRIMARY_ACTION -> colors.primary
    }

    val contentColor = when (key.role) {
        KeyVisualRole.LETTER, KeyVisualRole.NUMPAD_DIGIT -> colors.onSurface
        KeyVisualRole.SPACE -> colors.onSurfaceVariant
        KeyVisualRole.MODIFIER -> colors.onSecondaryContainer
        KeyVisualRole.SHIFT_TOGGLE -> if (isShiftActive) colors.onPrimary else colors.onSecondaryContainer
        KeyVisualRole.PRIMARY_ACTION -> colors.onPrimary
    }

    // M3 pressed state layer: +10% content color over container via effects spring (no overshoot)
    val targetContainer = if (isPressed) {
        contentColor.copy(alpha = 0.10f).compositeOver(baseContainerColor)
    } else {
        baseContainerColor
    }
    val containerColor by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = motion.fastEffectsSpec(),
        label = "keyBg",
    )

    val targetCorner = when {
        isPressed && key.role == KeyVisualRole.PRIMARY_ACTION -> KlaviaDirectionBTokens.PrimaryActionPressedRadius
        isPressed && key.role == KeyVisualRole.NUMPAD_DIGIT -> KlaviaDirectionBTokens.NumpadPressedRadius
        isPressed -> KlaviaDirectionBTokens.LetterPressedRadius
        key.role == KeyVisualRole.PRIMARY_ACTION -> KlaviaDirectionBTokens.PrimaryActionRestRadius
        key.role == KeyVisualRole.SHIFT_TOGGLE -> if (isShiftActive) {
            KlaviaDirectionBTokens.ToggleSelectedRadius
        } else {
            KlaviaDirectionBTokens.ModifierRestRadius
        }
        key.role == KeyVisualRole.MODIFIER || key.role == KeyVisualRole.SPACE -> KlaviaDirectionBTokens.ModifierRestRadius
        key.role == KeyVisualRole.NUMPAD_DIGIT -> KlaviaDirectionBTokens.NumpadRestRadius
        else -> KlaviaDirectionBTokens.LetterRestRadius
    }

    val cornerRadius by animateDpAsState(
        targetValue = targetCorner,
        animationSpec = motion.fastSpatialSpec(),
        label = "keyCorner",
    )
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) KlaviaDirectionBTokens.PressedScale else 1f,
        animationSpec = motion.fastSpatialSpec(),
        label = "keyScale",
    )

    val shape = RoundedCornerShape(cornerRadius)
    val borderMod = if (showBorders && key.role != KeyVisualRole.PRIMARY_ACTION) {
        Modifier.border(BorderStroke(1.dp, colors.outlineVariant), shape)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(shape)
            .background(containerColor)
            .then(borderMod),
        contentAlignment = Alignment.Center,
    ) {
        KeyFaceContent(
            key = key,
            shiftState = shiftState,
            contentColor = contentColor,
            hintColor = colors.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun KeyFaceContent(
    key: KeySpec,
    shiftState: ShiftState,
    contentColor: Color,
    hintColor: Color,
) {
    when (val action = key.action) {
        KeyAction.Shift -> {
            val icon = when (shiftState) {
                ShiftState.CAPS_LOCK -> Icons.Rounded.KeyboardCapslock
                else -> Icons.Rounded.ArrowUpward
            }
            Icon(
                imageVector = icon,
                contentDescription = "Shift",
                tint = contentColor,
                modifier = Modifier.size(20.dp),
            )
        }
        KeyAction.Backspace -> {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Backspace,
                contentDescription = "Удалить",
                tint = contentColor,
                modifier = Modifier.size(20.dp),
            )
        }
        KeyAction.Globe -> {
            Icon(
                imageVector = Icons.Outlined.Language,
                contentDescription = "Сменить язык",
                tint = contentColor,
                modifier = Modifier.size(20.dp),
            )
        }
        KeyAction.Space -> {
            // Spacebar shows ONLY the language name (never "Инкогнито")
            Text(
                text = key.label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        is KeyAction.ImeAction -> {
            val icon = when (action.actionType) {
                ImeActionType.SEND -> Icons.AutoMirrored.Rounded.Send
                ImeActionType.SEARCH -> Icons.Rounded.Search
                ImeActionType.DONE -> Icons.Rounded.Check
                ImeActionType.NEXT, ImeActionType.GO -> Icons.AutoMirrored.Rounded.ArrowForward
                ImeActionType.ENTER -> Icons.AutoMirrored.Rounded.KeyboardReturn
            }
            Icon(
                imageVector = icon,
                contentDescription = action.actionType.name,
                tint = contentColor,
                modifier = Modifier.size(21.dp),
            )
        }
        is KeyAction.SwitchLayer -> {
            Text(
                text = key.label,
                style = MaterialTheme.typography.labelLargeEmphasized,
                color = contentColor,
                maxLines = 1,
            )
        }
        is KeyAction.Character -> {
            if (key.role == KeyVisualRole.NUMPAD_DIGIT) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = key.label,
                        style = MaterialTheme.typography.titleLarge,
                        color = contentColor,
                        maxLines = 1,
                    )
                    if (!key.secondaryLabel.isNullOrEmpty()) {
                        Text(
                            text = key.secondaryLabel!!,
                            fontSize = 9.sp,
                            lineHeight = 10.sp,
                            color = hintColor,
                            maxLines = 1,
                        )
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (!key.secondaryLabel.isNullOrEmpty() && key.role == KeyVisualRole.LETTER) {
                        Text(
                            text = key.secondaryLabel!!,
                            fontSize = 9.sp,
                            lineHeight = 10.sp,
                            color = hintColor.copy(alpha = 0.72f),
                            maxLines = 1,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 3.dp, end = 4.dp),
                        )
                    }
                    Text(
                        text = key.label,
                        fontSize = if (key.role == KeyVisualRole.MODIFIER) 18.sp else 17.sp,
                        fontWeight = if (key.role == KeyVisualRole.MODIFIER) FontWeight.SemiBold else FontWeight.Normal,
                        color = contentColor,
                        maxLines = 1,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
        }
    }
}
