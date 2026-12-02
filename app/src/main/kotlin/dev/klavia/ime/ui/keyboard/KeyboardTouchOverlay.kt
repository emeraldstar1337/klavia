package dev.klavia.ime.ui.keyboard

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.klavia.core.model.KeyAction
import dev.klavia.core.model.KeySpec
import dev.klavia.core.model.KeyVisualRole
import dev.klavia.core.model.KeyboardLayer
import dev.klavia.core.model.KeyboardLayout
import dev.klavia.core.model.ShiftState
import dev.klavia.engine.dict.GlidePoint
import dev.klavia.engine.geometry.LayoutGeometry
import dev.klavia.ime.ui.theme.KlaviaDirectionBTokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private data class KeyHitBox(
    val key: KeySpec,
    val rect: Rect,
)

private data class LongPressPopupState(
    val anchorKey: KeySpec,
    val anchorRect: Rect,
    val options: List<String>,
    val selectedIndex: Int,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KeyboardGridWithGestures(
    layout: KeyboardLayout,
    shiftState: ShiftState,
    rowHeightDp: Int,
    showKeyBorders: Boolean,
    glideEnabled: Boolean,
    showGlideTrail: Boolean,
    spacebarCursorEnabled: Boolean,
    backspaceSwipeEnabled: Boolean,
    onKeyTap: (KeyAction) -> Unit,
    onLongPressAlternate: (String) -> Unit,
    onGlobeLongPress: () -> Unit,
    onGlideComplete: (List<GlidePoint>, LayoutGeometry) -> Unit,
    onSpacebarCursorMove: (Int) -> Unit,
    onBackspaceSwipeDeleteWord: () -> Unit,
    onHapticTick: (strong: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val motion = MaterialTheme.motionScheme
    val colors = MaterialTheme.colorScheme

    val hitBoxes = remember { HashMap<String, KeyHitBox>(64) }
    var gridSize by remember { mutableStateOf(IntSize.Zero) }
    var gridOriginInRoot by remember { mutableStateOf(Offset.Zero) }

    val pressedKeyIds = remember { mutableStateMapOf<PointerId, String>() }
    var activeLetterPopup by remember { mutableStateOf<KeyHitBox?>(null) }
    var longPressPopup by remember { mutableStateOf<LongPressPopupState?>(null) }

    val glideTrailPoints = remember { mutableStateListOf<Offset>() }
    val glideAlpha = remember { Animatable(0f) }

    val layoutGeometry = remember(layout.language, layout.layer) {
        if (layout.layer == KeyboardLayer.LETTERS) LayoutGeometry.fromLayout(layout) else null
    }

    val touchSlopPx = with(density) { 10.dp.toPx() }
    val cursorStepPx = with(density) { 14.dp.toPx() }
    val backspaceStepPx = with(density) { 36.dp.toPx() }
    val popupItemWidthPx = with(density) { 38.dp.toPx() }

    fun hitTest(pos: Offset): KeyHitBox? {
        // Exact bounds match first
        for (hb in hitBoxes.values) {
            if (hb.rect.contains(pos)) return hb
        }
        // Nearest key fallback within tight margin for gap taps
        var best: KeyHitBox? = null
        var bestDist = Float.MAX_VALUE
        for (hb in hitBoxes.values) {
            val cx = pos.x.coerceIn(hb.rect.left, hb.rect.right)
            val cy = pos.y.coerceIn(hb.rect.top, hb.rect.bottom)
            val d = hypot(pos.x - cx, pos.y - cy)
            if (d < bestDist) {
                bestDist = d
                best = hb
            }
        }
        return if (bestDist <= with(density) { 16.dp.toPx() }) best else null
    }

    fun toNormalizedGlidePoint(pos: Offset): GlidePoint {
        val letterBoxes = hitBoxes.values.filter {
            it.key.role == KeyVisualRole.LETTER && (it.key.action as? KeyAction.Character)?.text?.firstOrNull()?.isLetter() == true
        }
        val minY = letterBoxes.minOfOrNull { it.rect.top } ?: 0f
        val maxY = letterBoxes.maxOfOrNull { it.rect.bottom } ?: gridSize.height.toFloat().coerceAtLeast(1f)
        val w = gridSize.width.toFloat().coerceAtLeast(1f)
        val h = (maxY - minY).coerceAtLeast(1f)
        return GlidePoint(
            x = (pos.x / w).coerceIn(0f, 1f),
            y = ((pos.y - minY) / h).coerceIn(0f, 1f),
        )
    }

    val rowGap = if (layout.layer == KeyboardLayer.NUMPAD || layout.layer == KeyboardLayer.PHONE) 7.dp else 6.dp
    val keyGap = if (layout.layer == KeyboardLayer.NUMPAD || layout.layer == KeyboardLayer.PHONE) 7.dp else 4.5.dp
    val effectiveRowH = if (layout.layer == KeyboardLayer.NUMPAD || layout.layer == KeyboardLayer.PHONE) {
        (rowHeightDp + 6).dp
    } else {
        rowHeightDp.dp
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                gridSize = coords.size
                gridOriginInRoot = coords.positionInRoot()
            }
            .pointerInput(
                layout,
                glideEnabled,
                spacebarCursorEnabled,
                backspaceSwipeEnabled,
            ) {
                var activeMode: GestureMode = GestureMode.IDLE
                var primaryPointerId: PointerId? = null
                var startPos = Offset.Zero
                var startBox: KeyHitBox? = null
                var lastStepX = 0f
                var glideVisitedKeys = HashSet<String>()
                val rawGlideNorm = ArrayList<GlidePoint>(64)
                var longPressJob: Job? = null
                var repeatBackspaceJob: Job? = null

                fun cancelTimers() {
                    longPressJob?.cancel()
                    longPressJob = null
                    repeatBackspaceJob?.cancel()
                    repeatBackspaceJob = null
                }

                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        for (change in event.changes) {
                            val id = change.id
                            val pos = change.position

                            // DOWN
                            if (change.pressed && !change.previousPressed) {
                                val hit = hitTest(pos)
                                if (hit != null) {
                                    // Multi-touch rollover: commit previous held letter key immediately
                                    if (primaryPointerId != null && primaryPointerId != id && activeMode == GestureMode.TAP) {
                                        val prevBox = startBox
                                        if (prevBox != null && prevBox.key.role == KeyVisualRole.LETTER) {
                                            cancelTimers()
                                            onKeyTap(prevBox.key.action)
                                            pressedKeyIds.remove(primaryPointerId)
                                        }
                                    }

                                    primaryPointerId = id
                                    startPos = pos
                                    startBox = hit
                                    lastStepX = pos.x
                                    activeMode = GestureMode.TAP
                                    pressedKeyIds[id] = hit.key.id
                                    activeLetterPopup = if (hit.key.role == KeyVisualRole.LETTER) hit else null
                                    longPressPopup = null
                                    onHapticTick(false)

                                    cancelTimers()
                                    when (hit.key.action) {
                                        KeyAction.Backspace -> {
                                            repeatBackspaceJob = scope.launch {
                                                delay(360L)
                                                while (activeMode == GestureMode.TAP && primaryPointerId == id) {
                                                    onKeyTap(KeyAction.Backspace)
                                                    onHapticTick(false)
                                                    delay(65L)
                                                }
                                            }
                                        }
                                        KeyAction.Globe -> {
                                            longPressJob = scope.launch {
                                                delay(360L)
                                                if (activeMode == GestureMode.TAP && primaryPointerId == id) {
                                                    activeMode = GestureMode.CONSUMED
                                                    onHapticTick(true)
                                                    onGlobeLongPress()
                                                }
                                            }
                                        }
                                        else -> {
                                            if (hit.key.alternates.isNotEmpty()) {
                                                longPressJob = scope.launch {
                                                    delay(320L)
                                                    if (activeMode == GestureMode.TAP && primaryPointerId == id) {
                                                        activeMode = GestureMode.LONG_PRESS_POPUP
                                                        activeLetterPopup = null
                                                        onHapticTick(true)
                                                        longPressPopup = LongPressPopupState(
                                                            anchorKey = hit.key,
                                                            anchorRect = hit.rect,
                                                            options = hit.key.alternates,
                                                            selectedIndex = 0,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                change.consume()
                            } else if (change.pressed && id == primaryPointerId) {
                                // MOVE
                                val dx = pos.x - startPos.x
                                val dy = pos.y - startPos.y
                                val moved = hypot(dx, dy)
                                val sb = startBox

                                when (activeMode) {
                                    GestureMode.TAP -> {
                                        if (sb != null && moved > touchSlopPx) {
                                            when {
                                                sb.key.action == KeyAction.Space && spacebarCursorEnabled && abs(dx) > abs(dy) -> {
                                                    cancelTimers()
                                                    activeMode = GestureMode.SPACEBAR_CURSOR
                                                    lastStepX = pos.x
                                                }
                                                sb.key.action == KeyAction.Backspace && backspaceSwipeEnabled && dx < -touchSlopPx -> {
                                                    cancelTimers()
                                                    activeMode = GestureMode.BACKSPACE_SWIPE
                                                    lastStepX = pos.x
                                                }
                                                sb.key.role == KeyVisualRole.LETTER &&
                                                    glideEnabled &&
                                                    layout.layer == KeyboardLayer.LETTERS -> {
                                                    val curHit = hitTest(pos)
                                                    if (curHit != null && curHit.key.id != sb.key.id) {
                                                        cancelTimers()
                                                        activeMode = GestureMode.GLIDE
                                                        activeLetterPopup = null
                                                        glideVisitedKeys = hashSetOf(sb.key.id, curHit.key.id)
                                                        rawGlideNorm.clear()
                                                        rawGlideNorm.add(toNormalizedGlidePoint(startPos))
                                                        rawGlideNorm.add(toNormalizedGlidePoint(pos))
                                                        glideTrailPoints.clear()
                                                        glideTrailPoints.add(startPos)
                                                        glideTrailPoints.add(pos)
                                                        scope.launch { glideAlpha.snapTo(1f) }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    GestureMode.LONG_PRESS_POPUP -> {
                                        val lp = longPressPopup
                                        if (lp != null && lp.options.isNotEmpty()) {
                                            val deltaIdx = ((pos.x - startPos.x) / popupItemWidthPx).roundToInt()
                                            val nextIdx = deltaIdx.coerceIn(0, lp.options.lastIndex)
                                            if (nextIdx != lp.selectedIndex) {
                                                longPressPopup = lp.copy(selectedIndex = nextIdx)
                                                onHapticTick(false)
                                            }
                                        }
                                    }
                                    GestureMode.SPACEBAR_CURSOR -> {
                                        val stepDelta = ((pos.x - lastStepX) / cursorStepPx).toInt()
                                        if (stepDelta != 0) {
                                            onSpacebarCursorMove(stepDelta)
                                            onHapticTick(false)
                                            lastStepX += stepDelta * cursorStepPx
                                        }
                                    }
                                    GestureMode.BACKSPACE_SWIPE -> {
                                        val leftSteps = ((lastStepX - pos.x) / backspaceStepPx).toInt()
                                        if (leftSteps > 0) {
                                            repeat(leftSteps) { onBackspaceSwipeDeleteWord() }
                                            onHapticTick(true)
                                            lastStepX -= leftSteps * backspaceStepPx
                                        }
                                    }
                                    GestureMode.GLIDE -> {
                                        val prev = glideTrailPoints.lastOrNull()
                                        if (prev == null || hypot(pos.x - prev.x, pos.y - prev.y) >= 6f) {
                                            glideTrailPoints.add(pos)
                                            if (glideTrailPoints.size > 34) glideTrailPoints.removeAt(0)
                                            rawGlideNorm.add(toNormalizedGlidePoint(pos))
                                            hitTest(pos)?.let { glideVisitedKeys.add(it.key.id) }
                                        }
                                    }
                                    else -> Unit
                                }
                                change.consume()
                            } else if (!change.pressed && change.previousPressed) {
                                // UP
                                pressedKeyIds.remove(id)
                                if (id == primaryPointerId) {
                                    cancelTimers()
                                    val sb = startBox
                                    when (activeMode) {
                                        GestureMode.TAP -> {
                                            if (sb != null) {
                                                onKeyTap(sb.key.action)
                                            }
                                        }
                                        GestureMode.LONG_PRESS_POPUP -> {
                                            val lp = longPressPopup
                                            if (lp != null) {
                                                val chosen = lp.options.getOrNull(lp.selectedIndex)
                                                if (chosen != null) onLongPressAlternate(chosen)
                                            }
                                        }
                                        GestureMode.GLIDE -> {
                                            val geo = layoutGeometry
                                            if (geo != null && rawGlideNorm.size >= 2) {
                                                onGlideComplete(rawGlideNorm.toList(), geo)
                                            }
                                            scope.launch {
                                                glideAlpha.animateTo(0f, animationSpec = motion.fastEffectsSpec())
                                                glideTrailPoints.clear()
                                            }
                                        }
                                        else -> Unit
                                    }
                                    activeLetterPopup = null
                                    longPressPopup = null
                                    primaryPointerId = null
                                    startBox = null
                                    activeMode = GestureMode.IDLE
                                }
                                change.consume()
                            }
                        }
                    }
                }
            },
    ) {
        // Static Column/Row grid (zero SubcomposeLayout/Lazy overhead for main keys)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(rowGap),
        ) {
            for (row in layout.rows) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(effectiveRowH),
                    horizontalArrangement = Arrangement.spacedBy(keyGap),
                ) {
                    for (key in row) {
                        val isPressed = pressedKeyIds.values.any { it == key.id }
                        KeyboardKeyCell(
                            key = key,
                            isPressed = isPressed,
                            shiftState = shiftState,
                            showBorders = showKeyBorders,
                            modifier = Modifier
                                .weight(key.weight)
                                .onGloballyPositioned { coords ->
                                    val posInGrid = coords.positionInRoot() - gridOriginInRoot
                                    val rect = Rect(
                                        left = posInGrid.x,
                                        top = posInGrid.y,
                                        right = posInGrid.x + coords.size.width,
                                        bottom = posInGrid.y + coords.size.height,
                                    )
                                    hitBoxes[key.id] = KeyHitBox(key, rect)
                                },
                        )
                    }
                }
            }
        }

        // Expressive Glide Ribbon Canvas overlay (isolated from key recompositions)
        if (showGlideTrail && glideTrailPoints.size >= 2 && glideAlpha.value > 0.01f) {
            val trailColor = colors.primary
            val alpha = glideAlpha.value
            Canvas(modifier = Modifier.matchParentSize()) {
                val path = Path().apply {
                    moveTo(glideTrailPoints[0].x, glideTrailPoints[0].y)
                    for (i in 1 until glideTrailPoints.size) {
                        val prev = glideTrailPoints[i - 1]
                        val cur = glideTrailPoints[i]
                        quadraticTo(prev.x, prev.y, (prev.x + cur.x) / 2f, (prev.y + cur.y) / 2f)
                    }
                    val last = glideTrailPoints.last()
                    lineTo(last.x, last.y)
                }
                drawPath(
                    path = path,
                    color = trailColor.copy(alpha = 0.22f * alpha),
                    style = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                drawPath(
                    path = path,
                    color = trailColor.copy(alpha = 0.92f * alpha),
                    style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }

        // Single-key press preview popup
        val popupBox = activeLetterPopup
        if (popupBox != null && longPressPopup == null) {
            val popupW = with(density) { 46.dp.toPx() }
            val popupH = with(density) { 50.dp.toPx() }
            val offsetX = (popupBox.rect.center.x - popupW / 2f)
                .coerceIn(4f, (gridSize.width - popupW - 4f).coerceAtLeast(4f))
            val offsetY = (popupBox.rect.top - popupH - with(density) { 6.dp.toPx() })

            Surface(
                shape = RoundedCornerShape(KlaviaDirectionBTokens.KeyPopupRadius),
                color = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
                shadowElevation = 3.dp,
                modifier = Modifier
                    .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                    .widthIn(min = 46.dp)
                    .height(50.dp),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                    Text(
                        text = popupBox.key.label,
                        style = MaterialTheme.typography.titleLargeEmphasized,
                    )
                }
            }
        }

        // Long-press alternates pill strip popup
        val lp = longPressPopup
        if (lp != null) {
            val stripW = popupItemWidthPx * lp.options.size + with(density) { 12.dp.toPx() }
            val stripH = with(density) { 48.dp.toPx() }
            val offsetX = (lp.anchorRect.center.x - stripW / 2f)
                .coerceIn(4f, (gridSize.width - stripW - 4f).coerceAtLeast(4f))
            val offsetY = (lp.anchorRect.top - stripH - with(density) { 8.dp.toPx() })

            Surface(
                shape = RoundedCornerShape(KlaviaDirectionBTokens.KeyPopupRadius),
                color = colors.surfaceContainerHigh,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                    .height(48.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    lp.options.forEachIndexed { idx, opt ->
                        val selected = idx == lp.selectedIndex
                        Box(
                            modifier = Modifier
                                .widthIn(min = 36.dp)
                                .height(40.dp)
                                .background(
                                    color = if (selected) colors.primary else colors.surfaceContainerHigh,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = opt,
                                style = if (selected) {
                                    MaterialTheme.typography.titleMediumEmphasized
                                } else {
                                    MaterialTheme.typography.titleMedium
                                },
                                color = if (selected) colors.onPrimary else colors.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class GestureMode {
    IDLE,
    TAP,
    LONG_PRESS_POPUP,
    GLIDE,
    SPACEBAR_CURSOR,
    BACKSPACE_SWIPE,
    CONSUMED,
}
