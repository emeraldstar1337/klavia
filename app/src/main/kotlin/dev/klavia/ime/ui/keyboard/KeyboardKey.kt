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
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Language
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.klavia.core.model.ImeActionType
import dev.klavia.core.model.KeyAction
import dev.klavia.core.model.KeyCornerStyle
import dev.klavia.core.model.KeySpec
import dev.klavia.core.model.KeyVisualRole
import dev.klavia.core.model.ShiftState
import dev.klavia.ime.R
import dev.klavia.ime.ui.theme.KlaviaDirectionBTokens
import dev.klavia.ime.ui.theme.KlaviaGoogleSans

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KeyboardKeyCell(
    key: KeySpec,
    isPressed: Boolean,
    shiftState: ShiftState,
    showBorders: Boolean,
    rowHeightDp: Int,
    keyCornerStyle: KeyCornerStyle = KeyCornerStyle.CAPSULE,
    modifier: Modifier = Modifier,
) {
    if (key.role == KeyVisualRole.SPACER) {
        Box(modifier = modifier.fillMaxHeight())
        return
    }
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme

    val isShiftActive = key.role == KeyVisualRole.SHIFT_TOGGLE && shiftState != ShiftState.OFF

    val baseContainerColor = when (key.role) {
        KeyVisualRole.LETTER, KeyVisualRole.SPACE, KeyVisualRole.NUMPAD_DIGIT -> colors.surfaceContainerHighest
        KeyVisualRole.MODIFIER -> colors.secondaryContainer
        KeyVisualRole.SHIFT_TOGGLE -> if (isShiftActive) colors.primary else colors.secondaryContainer
        KeyVisualRole.PRIMARY_ACTION -> colors.primary
        KeyVisualRole.SPACER -> Color.Transparent
    }

    val contentColor = when (key.role) {
        KeyVisualRole.LETTER, KeyVisualRole.NUMPAD_DIGIT -> colors.onSurface
        KeyVisualRole.SPACE -> colors.onSurfaceVariant
        KeyVisualRole.MODIFIER -> colors.onSecondaryContainer
        KeyVisualRole.SHIFT_TOGGLE -> if (isShiftActive) colors.onPrimary else colors.onSecondaryContainer
        KeyVisualRole.PRIMARY_ACTION -> colors.onPrimary
        KeyVisualRole.SPACER -> Color.Transparent
    }

    // M3 pressed state layer: +10% content color over container via effects spring (zero overshoot)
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

    val letterRestCorner = keyCornerStyle.restRadiusDp.dp
    val modifierRestCorner = if (keyCornerStyle == KeyCornerStyle.SOFT_SQUARE) 12.dp else KlaviaDirectionBTokens.ModifierRestRadius

    val targetCorner = when {
        isPressed && key.role == KeyVisualRole.PRIMARY_ACTION -> KlaviaDirectionBTokens.PrimaryActionPressedRadius
        isPressed && key.role == KeyVisualRole.NUMPAD_DIGIT -> KlaviaDirectionBTokens.NumpadPressedRadius
        isPressed -> KlaviaDirectionBTokens.LetterPressedRadius
        key.role == KeyVisualRole.PRIMARY_ACTION -> if (keyCornerStyle == KeyCornerStyle.SOFT_SQUARE) 14.dp else KlaviaDirectionBTokens.PrimaryActionRestRadius
        key.role == KeyVisualRole.SHIFT_TOGGLE -> if (isShiftActive) {
            KlaviaDirectionBTokens.ToggleSelectedRadius
        } else {
            modifierRestCorner
        }
        key.role == KeyVisualRole.MODIFIER || key.role == KeyVisualRole.SPACE -> modifierRestCorner
        key.role == KeyVisualRole.NUMPAD_DIGIT -> letterRestCorner
        else -> letterRestCorner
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
            rowHeightDp = rowHeightDp,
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
    rowHeightDp: Int,
) {
    val letterFontSp = when {
        rowHeightDp >= 60 -> 23.sp
        rowHeightDp >= 54 -> 21.sp
        else -> 19.sp
    }

    when (val action = key.action) {
        KeyAction.Shift -> {
            when (shiftState) {
                ShiftState.CAPS_LOCK -> Icon(
                    imageVector = Icons.Rounded.KeyboardCapslock,
                    contentDescription = "Caps Lock",
                    tint = contentColor,
                    modifier = Modifier.size(22.dp),
                )
                ShiftState.ONCE -> Icon(
                    painter = painterResource(R.drawable.ic_shift_filled),
                    contentDescription = "Shift активен",
                    tint = contentColor,
                    modifier = Modifier.size(22.dp),
                )
                ShiftState.OFF -> Icon(
                    painter = painterResource(R.drawable.ic_shift_outline),
                    contentDescription = "Shift",
                    tint = contentColor,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        KeyAction.Backspace -> {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Backspace,
                contentDescription = "Удалить",
                tint = contentColor,
                modifier = Modifier.size(22.dp),
            )
        }
        KeyAction.Globe -> {
            Icon(
                imageVector = Icons.Outlined.Language,
                contentDescription = "Сменить язык",
                tint = contentColor,
                modifier = Modifier.size(22.dp),
            )
        }
        KeyAction.Space -> {
            // Spacebar shows ONLY the language name (never "Инкогнито")
            Text(
                text = key.label,
                fontFamily = KlaviaGoogleSans,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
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
                ImeActionType.ENTER -> Icons.AutoMirrored.Rounded.ArrowForward
            }
            Icon(
                imageVector = icon,
                contentDescription = action.actionType.name,
                tint = contentColor,
                modifier = Modifier.size(24.dp),
            )
        }
        is KeyAction.SwitchLayer -> {
            Text(
                text = key.label,
                fontFamily = KlaviaGoogleSans,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
            )
        }
        is KeyAction.Character -> {
            if (key.role == KeyVisualRole.NUMPAD_DIGIT) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = key.label,
                        fontFamily = KlaviaGoogleSans,
                        fontWeight = FontWeight.Bold,
                        fontSize = 24.sp,
                        color = contentColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (!key.secondaryLabel.isNullOrEmpty()) {
                        Text(
                            text = key.secondaryLabel!!,
                            fontFamily = KlaviaGoogleSans,
                            fontWeight = FontWeight.Medium,
                            fontSize = 10.sp,
                            lineHeight = 11.sp,
                            color = hintColor,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            } else {
                val hint = key.secondaryLabel
                if (!hint.isNullOrEmpty() && key.role == KeyVisualRole.LETTER) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // Subtle hint tucked inside the top dome of the tall capsule so rounded edges never clip it
                        Text(
                            text = hint,
                            fontFamily = KlaviaGoogleSans,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 10.sp,
                            lineHeight = 11.sp,
                            color = hintColor.copy(alpha = 0.72f),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 3.dp),
                        )
                        Text(
                            text = key.label,
                            fontFamily = KlaviaGoogleSans,
                            fontWeight = FontWeight.Bold,
                            fontSize = letterFontSp,
                            color = contentColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(top = 6.dp),
                        )
                    }
                } else {
                    Text(
                        text = key.label,
                        fontFamily = KlaviaGoogleSans,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (key.role == KeyVisualRole.MODIFIER) 21.sp else letterFontSp,
                        color = contentColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        KeyAction.Spacer -> Unit
    }
}
