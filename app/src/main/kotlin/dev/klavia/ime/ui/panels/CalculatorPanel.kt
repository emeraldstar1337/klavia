package dev.klavia.ime.ui.panels

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.klavia.core.calc.CalculatorEvaluator
import dev.klavia.ime.ui.theme.KlaviaGoogleSans

private enum class CalcKeyRole { DIGIT, OPERATOR, UTILITY, EQUALS }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CalculatorPanel(
    panelHeightDp: Int,
    onInsertResult: (String) -> Unit,
    onBackToKeyboard: () -> Unit,
    onHapticTick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var expression by remember { mutableStateOf("") }
    val preview = remember(expression) { CalculatorEvaluator.evaluate(expression) }

    val insertableText = preview ?: expression.trim()

    fun appendToken(token: String) {
        onHapticTick()
        val ops = setOf('+', '−', '×', '÷')
        if (token.length == 1 && token[0] in ops) {
            if (expression.isEmpty()) {
                if (token == "−") expression = "−"
                return
            }
            if (expression.last() in ops) {
                expression = expression.dropLast(1) + token
                return
            }
        }
        expression += token
    }

    val rows: List<List<Pair<String, CalcKeyRole>>> = listOf(
        listOf("C" to CalcKeyRole.UTILITY, "( )" to CalcKeyRole.OPERATOR, "%" to CalcKeyRole.OPERATOR, "÷" to CalcKeyRole.OPERATOR),
        listOf("7" to CalcKeyRole.DIGIT, "8" to CalcKeyRole.DIGIT, "9" to CalcKeyRole.DIGIT, "×" to CalcKeyRole.OPERATOR),
        listOf("4" to CalcKeyRole.DIGIT, "5" to CalcKeyRole.DIGIT, "6" to CalcKeyRole.DIGIT, "−" to CalcKeyRole.OPERATOR),
        listOf("1" to CalcKeyRole.DIGIT, "2" to CalcKeyRole.DIGIT, "3" to CalcKeyRole.DIGIT, "+" to CalcKeyRole.OPERATOR),
        listOf("0" to CalcKeyRole.DIGIT, "." to CalcKeyRole.DIGIT, "DEL" to CalcKeyRole.OPERATOR, "=" to CalcKeyRole.EQUALS),
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height((panelHeightDp + 34).dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Expression & Live Result Bar + 1-tap Insert pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(colors.surfaceContainerHigh)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(colors.secondaryContainer)
                    .clickable(onClick = onBackToKeyboard)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "АБВ",
                    fontFamily = KlaviaGoogleSans,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = colors.onSecondaryContainer,
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = expression.ifEmpty { "0" },
                    fontFamily = KlaviaGoogleSans,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (preview != null && preview != expression) 14.sp else 19.sp,
                    color = if (preview != null && preview != expression) colors.onSurfaceVariant else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
                if (preview != null && preview != expression) {
                    Text(
                        text = "= $preview",
                        fontFamily = KlaviaGoogleSans,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = colors.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(if (insertableText.isNotEmpty()) colors.primary else colors.surfaceContainerHighest)
                    .clickable(enabled = insertableText.isNotEmpty()) {
                        onHapticTick()
                        onInsertResult(insertableText)
                    }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardReturn,
                    contentDescription = "Вставить",
                    tint = if (insertableText.isNotEmpty()) colors.onPrimary else colors.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Вставить",
                    fontFamily = KlaviaGoogleSans,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = if (insertableText.isNotEmpty()) colors.onPrimary else colors.onSurfaceVariant,
                )
            }
        }

        // 4×5 M3E Calculator Pad
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (row in rows) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for ((label, role) in row) {
                        CalcKeyButton(
                            label = label,
                            role = role,
                            onClick = {
                                when (label) {
                                    "C" -> {
                                        onHapticTick()
                                        expression = ""
                                    }
                                    "DEL" -> {
                                        onHapticTick()
                                        if (expression.isNotEmpty()) expression = expression.dropLast(1)
                                    }
                                    "( )" -> {
                                        onHapticTick()
                                        expression += CalculatorEvaluator.nextParenthesis(expression)
                                    }
                                    "=" -> {
                                        onHapticTick()
                                        val res = CalculatorEvaluator.evaluate(expression)
                                        if (res != null) expression = res
                                    }
                                    else -> appendToken(label)
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CalcKeyButton(
    label: String,
    role: CalcKeyRole,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    val radius by animateDpAsState(
        targetValue = if (pressed) 10.dp else if (role == CalcKeyRole.EQUALS) 20.dp else 26.dp,
        animationSpec = motion.fastSpatialSpec(),
        label = "calcRadius",
    )
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = motion.fastSpatialSpec(),
        label = "calcScale",
    )

    val (bg: Color, fg: Color) = when (role) {
        CalcKeyRole.DIGIT -> colors.surfaceContainerHighest to colors.onSurface
        CalcKeyRole.OPERATOR -> colors.secondaryContainer to colors.onSecondaryContainer
        CalcKeyRole.UTILITY -> colors.tertiaryContainer to colors.onTertiaryContainer
        CalcKeyRole.EQUALS -> colors.primary to colors.onPrimary
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(radius))
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (label == "DEL") {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Backspace,
                contentDescription = "Стереть",
                tint = fg,
                modifier = Modifier.size(20.dp),
            )
        } else {
            Text(
                text = label,
                fontFamily = KlaviaGoogleSans,
                fontWeight = FontWeight.Bold,
                fontSize = if (role == CalcKeyRole.DIGIT) 21.sp else 19.sp,
                color = fg,
            )
        }
    }
}
