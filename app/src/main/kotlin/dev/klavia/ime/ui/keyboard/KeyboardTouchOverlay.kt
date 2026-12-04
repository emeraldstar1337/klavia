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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.klavia.core.model.KeyAction
import dev.klavia.core.model.KeyCornerStyle
import dev.klavia.core.model.KeySpec
import dev.klavia.core.model.KeyVisualRole
import dev.klavia.core.model.KeyboardLayer
import dev.klavia.core.model.KeyboardLayout
import dev.klavia.core.model.ShiftState
import dev.klavia.engine.dict.GlidePoint
import dev.klavia.engine.dict.TypedTouchPoint
import dev.klavia.engine.geometry.LayoutGeometry
import dev.klavia.ime.ui.theme.KlaviaDirectionBTokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

internal data class KeyHitBox(
    val key: KeySpec,
    val rect: Rect,
)

/**
 * Tracks active key bounds synchronized strictly with the current [KeyboardLayout].
 * Prunes stale key rectangles on language/layer/number-row switches and always resolves
 * the live [KeySpec] (including Shift uppercase updates even when bounds don't change).
 */
internal class KeyHitBoxRegistry {
    private val boundsById = HashMap<String, Rect>(64)
    private var keysById: Map<String, KeySpec> = emptyMap()

    fun syncLayout(layout: KeyboardLayout) {
        val nextKeys = HashMap<String, KeySpec>(64)
        for (row in layout.rows) {
            for (key in row) {
                if (key.role != KeyVisualRole.SPACER) {
                    nextKeys[key.id] = key
                }
            }
        }
        keysById = nextKeys
        boundsById.keys.retainAll(nextKeys.keys)
    }

    fun updateBounds(keyId: String, rect: Rect) {
        if (keysById.containsKey(keyId)) {
            boundsById[keyId] = rect
        }
    }

    fun letterBoundsVerticalRange(): Pair<Float, Float>? {
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var found = false
        for ((id, rect) in boundsById) {
            val spec = keysById[id] ?: continue
            val isLetter = spec.role == KeyVisualRole.LETTER &&
                (spec.action as? KeyAction.Character)?.text?.firstOrNull()?.isLetter() == true
            if (isLetter) {
                if (rect.top < minY) minY = rect.top
                if (rect.bottom > maxY) maxY = rect.bottom
                found = true
            }
        }
        return if (found) minY to maxY else null
    }

    fun hitTest(pos: Offset, maxGapPx: Float): KeyHitBox? {
        for ((id, rect) in boundsById) {
            val spec = keysById[id] ?: continue
            if (rect.contains(pos)) return KeyHitBox(spec, rect)
        }
        var bestSpec: KeySpec? = null
        var bestRect: Rect? = null
        var bestDist = Float.MAX_VALUE
        for ((id, rect) in boundsById) {
            val spec = keysById[id] ?: continue
            val cx = pos.x.coerceIn(rect.left, rect.right)
            val cy = pos.y.coerceIn(rect.top, rect.bottom)
            val d = hypot(pos.x - cx, pos.y - cy)
            if (d < bestDist) {
                bestDist = d
                bestSpec = spec
                bestRect = rect
            }
        }
        return if (bestSpec != null && bestRect != null && bestDist <= maxGapPx) {
            KeyHitBox(bestSpec, bestRect)
        } else {
            null
        }
    }
}

private data class LongPressPopupState(
    val anchorKey: KeySpec,
    val anchorRect: Rect,
    val options: List<String>,
    val selectedIndex: Int,
    val stripLeftPx: Float,
    val stripWidthPx: Float,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KeyboardGridWithGestures(
    layout: KeyboardLayout,
    shiftState: ShiftState,
    rowHeightDp: Int,
    showKeyBorders: Boolean,
    keyCornerStyle: KeyCornerStyle = KeyCornerStyle.CAPSULE,
    glideEnabled: Boolean,
    showGlideTrail: Boolean,
    spacebarCursorEnabled: Boolean,
    backspaceSwipeEnabled: Boolean,
    inputEnabled: Boolean = true,
    onKeyTap: (KeyAction, TypedTouchPoint?) -> Unit,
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

    val hitBoxRegistry = remember { KeyHitBoxRegistry() }
    SideEffect { hitBoxRegistry.syncLayout(layout) }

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

    // Read latest state & callbacks inside pointerInput(Unit) without restarting mid-gesture!
    val latestLayout by rememberUpdatedState(layout)
    val latestGeometry by rememberUpdatedState(layoutGeometry)
    val latestGlideEnabled by rememberUpdatedState(glideEnabled)
    val latestSpacebarCursor by rememberUpdatedState(spacebarCursorEnabled)
    val latestBackspaceSwipe by rememberUpdatedState(backspaceSwipeEnabled)
    val latestInputEnabled by rememberUpdatedState(inputEnabled)
    val latestOnKeyTap by rememberUpdatedState(onKeyTap)

    LaunchedEffect(inputEnabled) {
        if (!inputEnabled) {
            pressedKeyIds.clear()
            activeLetterPopup = null
            longPressPopup = null
        }
    }
    val latestOnLongPressAlt by rememberUpdatedState(onLongPressAlternate)
    val latestOnGlobeLongPress by rememberUpdatedState(onGlobeLongPress)
    val latestOnGlideComplete by rememberUpdatedState(onGlideComplete)
    val latestOnSpacebarCursorMove by rememberUpdatedState(onSpacebarCursorMove)
    val latestOnBackspaceSwipeDelete by rememberUpdatedState(onBackspaceSwipeDeleteWord)
    val latestOnHapticTick by rememberUpdatedState(onHapticTick)

    val touchSlopPx = with(density) { 10.dp.toPx() }
    val maxGapPx = with(density) { 16.dp.toPx() }
    val cursorStepPx = with(density) { 14.dp.toPx() }
    val backspaceStepPx = with(density) { 36.dp.toPx() }
    val popupItemWidthPx = with(density) { 44.dp.toPx() }
    val popupPadPx = with(density) { 12.dp.toPx() }

    fun toNormalizedGlidePoint(pos: Offset): GlidePoint {
        val range = hitBoxRegistry.letterBoundsVerticalRange()
        val minY = range?.first ?: 0f
        val maxY = range?.second ?: gridSize.height.toFloat().coerceAtLeast(1f)
        val w = gridSize.width.toFloat().coerceAtLeast(1f)
        val h = (maxY - minY).coerceAtLeast(1f)
        return GlidePoint(
            x = (pos.x / w).coerceIn(0f, 1f),
            y = ((pos.y - minY) / h).coerceIn(0f, 1f),
        )
    }

    fun toNormalizedTouchPoint(pos: Offset): TypedTouchPoint {
        val gp = toNormalizedGlidePoint(pos)
        return TypedTouchPoint(gp.x, gp.y)
    }

    val rowGap = if (layout.layer == KeyboardLayer.NUMPAD || layout.layer == KeyboardLayer.PHONE) 8.dp else 7.dp
    val keyGap = if (layout.layer == KeyboardLayer.NUMPAD || layout.layer == KeyboardLayer.PHONE) 8.dp else 4.dp
    val effectiveRowH = if (layout.layer == KeyboardLayer.NUMPAD || layout.layer == KeyboardLayer.PHONE) {
        (rowHeightDp + 4).dp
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
            .pointerInput(Unit) {
                coroutineScope {
                    val pointerScope = this
                    var activeMode: GestureMode = GestureMode.IDLE
                    var primaryPointerId: PointerId? = null
                    var startPos = Offset.Zero
                    var startBox: KeyHitBox? = null
                    var lastStepX = 0f
                    val rawGlideNorm = ArrayList<GlidePoint>(64)
                    var longPressJob: Job? = null
                    var repeatBackspaceJob: Job? = null

                    fun cancelTimers() {
                        longPressJob?.cancel()
                        longPressJob = null
                        repeatBackspaceJob?.cancel()
                        repeatBackspaceJob = null
                    }

                    try {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                for (change in event.changes) {
                                    val id = change.id
                                    val pos = change.position

                                    // DOWN
                                    if (change.pressed && !change.previousPressed) {
                                        if (!latestInputEnabled) {
                                            continue
                                        }
                                        // Ignore stray second finger while an active continuous gesture is running
                                        if (primaryPointerId != null &&
                                            activeMode != GestureMode.IDLE &&
                                            activeMode != GestureMode.TAP
                                        ) {
                                            change.consume()
                                            continue
                                        }

                                        val hit = hitBoxRegistry.hitTest(pos, maxGapPx)
                                        if (hit != null) {
                                            // Multi-touch rollover (including Shift+letter chords): commit previous held key
                                            if (primaryPointerId != null && primaryPointerId != id && activeMode == GestureMode.TAP) {
                                                val prevBox = startBox
                                                if (prevBox != null &&
                                                    (prevBox.key.role == KeyVisualRole.LETTER ||
                                                        prevBox.key.role == KeyVisualRole.SHIFT_TOGGLE ||
                                                        prevBox.key.role == KeyVisualRole.MODIFIER)
                                                ) {
                                                    cancelTimers()
                                                    latestOnKeyTap(prevBox.key.action, toNormalizedTouchPoint(startPos))
                                                    pressedKeyIds.remove(primaryPointerId)
                                                }
                                            }

                                            // Re-read hit after possible Shift rollover updated layout specs
                                            val liveHit = hitBoxRegistry.hitTest(pos, maxGapPx) ?: hit
                                            primaryPointerId = id
                                            startPos = pos
                                            startBox = liveHit
                                            lastStepX = pos.x
                                            activeMode = GestureMode.TAP
                                            pressedKeyIds[id] = liveHit.key.id
                                            activeLetterPopup = if (liveHit.key.role == KeyVisualRole.LETTER) liveHit else null
                                            longPressPopup = null
                                            latestOnHapticTick(false)

                                            cancelTimers()
                                            when (liveHit.key.action) {
                                                KeyAction.Backspace -> {
                                                    repeatBackspaceJob = pointerScope.launch {
                                                        delay(360L)
                                                        while (activeMode == GestureMode.TAP && primaryPointerId == id) {
                                                            latestOnKeyTap(KeyAction.Backspace, null)
                                                            latestOnHapticTick(false)
                                                            delay(65L)
                                                        }
                                                    }
                                                }
                                                KeyAction.Globe -> {
                                                    longPressJob = pointerScope.launch {
                                                        delay(360L)
                                                        if (activeMode == GestureMode.TAP && primaryPointerId == id) {
                                                            activeMode = GestureMode.CONSUMED
                                                            latestOnHapticTick(true)
                                                            latestOnGlobeLongPress()
                                                        }
                                                    }
                                                }
                                                else -> {
                                                    if (liveHit.key.alternates.isNotEmpty()) {
                                                        longPressJob = pointerScope.launch {
                                                            delay(320L)
                                                            if (activeMode == GestureMode.TAP && primaryPointerId == id) {
                                                                activeMode = GestureMode.LONG_PRESS_POPUP
                                                                activeLetterPopup = null
                                                                latestOnHapticTick(true)
                                                                val opts = liveHit.key.alternates
                                                                val stripW = popupItemWidthPx * opts.size + popupPadPx
                                                                val stripLeft = (liveHit.rect.center.x - stripW / 2f)
                                                                    .coerceIn(4f, (gridSize.width - stripW - 4f).coerceAtLeast(4f))
                                                                val initialIdx = (((pos.x - stripLeft) / stripW) * opts.size)
                                                                    .toInt()
                                                                    .coerceIn(0, opts.lastIndex)
                                                                longPressPopup = LongPressPopupState(
                                                                    anchorKey = liveHit.key,
                                                                    anchorRect = liveHit.rect,
                                                                    options = opts,
                                                                    selectedIndex = initialIdx,
                                                                    stripLeftPx = stripLeft,
                                                                    stripWidthPx = stripW,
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
                                                    val isStartAlphaLetter = sb.key.role == KeyVisualRole.LETTER &&
                                                        (sb.key.action as? KeyAction.Character)?.text?.firstOrNull()?.isLetter() == true
                                                    when {
                                                        sb.key.action == KeyAction.Space && latestSpacebarCursor && abs(dx) > abs(dy) -> {
                                                            cancelTimers()
                                                            activeMode = GestureMode.SPACEBAR_CURSOR
                                                            lastStepX = pos.x
                                                        }
                                                        sb.key.action == KeyAction.Backspace && latestBackspaceSwipe && dx < -touchSlopPx -> {
                                                            cancelTimers()
                                                            activeMode = GestureMode.BACKSPACE_SWIPE
                                                            lastStepX = pos.x
                                                        }
                                                        isStartAlphaLetter &&
                                                            latestGlideEnabled &&
                                                            latestLayout.layer == KeyboardLayer.LETTERS -> {
                                                            val curHit = hitBoxRegistry.hitTest(pos, maxGapPx)
                                                            if (curHit != null && curHit.key.id != sb.key.id) {
                                                                cancelTimers()
                                                                activeMode = GestureMode.GLIDE
                                                                activeLetterPopup = null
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
                                                    val frac = ((pos.x - lp.stripLeftPx) / lp.stripWidthPx.coerceAtLeast(1f))
                                                    val nextIdx = (frac * lp.options.size).toInt().coerceIn(0, lp.options.lastIndex)
                                                    if (nextIdx != lp.selectedIndex) {
                                                        longPressPopup = lp.copy(selectedIndex = nextIdx)
                                                        latestOnHapticTick(false)
                                                    }
                                                }
                                            }
                                            GestureMode.SPACEBAR_CURSOR -> {
                                                val stepDelta = ((pos.x - lastStepX) / cursorStepPx).toInt()
                                                if (stepDelta != 0) {
                                                    latestOnSpacebarCursorMove(stepDelta)
                                                    latestOnHapticTick(false)
                                                    lastStepX += stepDelta * cursorStepPx
                                                }
                                            }
                                            GestureMode.BACKSPACE_SWIPE -> {
                                                val leftSteps = ((lastStepX - pos.x) / backspaceStepPx).toInt()
                                                if (leftSteps > 0) {
                                                    repeat(leftSteps) { latestOnBackspaceSwipeDelete() }
                                                    latestOnHapticTick(true)
                                                    lastStepX -= leftSteps * backspaceStepPx
                                                }
                                            }
                                            GestureMode.GLIDE -> {
                                                val prev = glideTrailPoints.lastOrNull()
                                                if (prev == null || hypot(pos.x - prev.x, pos.y - prev.y) >= 6f) {
                                                    glideTrailPoints.add(pos)
                                                    if (glideTrailPoints.size > 34) glideTrailPoints.removeAt(0)
                                                    rawGlideNorm.add(toNormalizedGlidePoint(pos))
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
                                                        val tp = if (sb.key.role == KeyVisualRole.LETTER) {
                                                            toNormalizedTouchPoint(pos)
                                                        } else {
                                                            null
                                                        }
                                                        latestOnKeyTap(sb.key.action, tp)
                                                    }
                                                }
                                                GestureMode.LONG_PRESS_POPUP -> {
                                                    val lp = longPressPopup
                                                    if (lp != null) {
                                                        val chosen = lp.options.getOrNull(lp.selectedIndex)
                                                        if (chosen != null) latestOnLongPressAlt(chosen)
                                                    }
                                                }
                                                GestureMode.GLIDE -> {
                                                    val geo = latestGeometry
                                                    if (geo != null && rawGlideNorm.size >= 2) {
                                                        latestOnGlideComplete(rawGlideNorm.toList(), geo)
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
                    } finally {
                        cancelTimers()
                        pressedKeyIds.clear()
                        activeLetterPopup = null
                        longPressPopup = null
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
                        if (key.role == KeyVisualRole.SPACER) {
                            Box(modifier = Modifier.weight(key.weight))
                        } else {
                            KeyCellSlot(
                                key = key,
                                pressedKeyIds = pressedKeyIds,
                                shiftState = shiftState,
                                showBorders = showKeyBorders,
                                rowHeightDp = rowHeightDp,
                                keyCornerStyle = keyCornerStyle,
                                hitBoxRegistry = hitBoxRegistry,
                                gridOriginProvider = { gridOriginInRoot },
                                modifier = Modifier.weight(key.weight),
                            )
                        }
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

        // Single-key press preview popup hosted in unclipped Popup so row-1 keys never clip at IME top
        val popupBox = activeLetterPopup
        if (popupBox != null && longPressPopup == null) {
            val popupW = with(density) { 46.dp.toPx() }
            val popupH = with(density) { 50.dp.toPx() }
            val offsetX = (popupBox.rect.center.x - popupW / 2f)
                .coerceIn(4f, (gridSize.width - popupW - 4f).coerceAtLeast(4f))
            val offsetY = (popupBox.rect.top - popupH - with(density) { 6.dp.toPx() })

            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(offsetX.roundToInt(), offsetY.roundToInt()),
                properties = PopupProperties(focusable = false, clippingEnabled = false),
            ) {
                Surface(
                    shape = RoundedCornerShape(KlaviaDirectionBTokens.KeyPopupRadius),
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                    shadowElevation = 3.dp,
                    modifier = Modifier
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
        }

        // Long-press alternates pill strip popup (unclipped Popup aligned to stripLeftPx)
        val lp = longPressPopup
        if (lp != null) {
            val stripH = with(density) { 48.dp.toPx() }
            val offsetY = (lp.anchorRect.top - stripH - with(density) { 8.dp.toPx() })

            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(lp.stripLeftPx.roundToInt(), offsetY.roundToInt()),
                properties = PopupProperties(focusable = false, clippingEnabled = false),
            ) {
                Surface(
                    shape = RoundedCornerShape(KlaviaDirectionBTokens.KeyPopupRadius),
                    color = colors.surfaceContainerHigh,
                    shadowElevation = 6.dp,
                    modifier = Modifier.height(48.dp),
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
                                    .widthIn(min = 40.dp)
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
}

@Composable
private fun KeyCellSlot(
    key: KeySpec,
    pressedKeyIds: Map<PointerId, String>,
    shiftState: ShiftState,
    showBorders: Boolean,
    rowHeightDp: Int,
    keyCornerStyle: KeyCornerStyle,
    hitBoxRegistry: KeyHitBoxRegistry,
    gridOriginProvider: () -> Offset,
    modifier: Modifier = Modifier,
) {
    // Scoped derivedStateOf isolates press updates so tapping one key never recomposes the other 34 keys.
    val isPressed by remember(key.id) {
        derivedStateOf { pressedKeyIds.containsValue(key.id) }
    }
    KeyboardKeyCell(
        key = key,
        isPressed = isPressed,
        shiftState = shiftState,
        showBorders = showBorders,
        rowHeightDp = rowHeightDp,
        keyCornerStyle = keyCornerStyle,
        modifier = modifier.onGloballyPositioned { coords ->
            val posInGrid = coords.positionInRoot() - gridOriginProvider()
            val rect = Rect(
                left = posInGrid.x,
                top = posInGrid.y,
                right = posInGrid.x + coords.size.width,
                bottom = posInGrid.y + coords.size.height,
            )
            hitBoxRegistry.updateBounds(key.id, rect)
        },
    )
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
