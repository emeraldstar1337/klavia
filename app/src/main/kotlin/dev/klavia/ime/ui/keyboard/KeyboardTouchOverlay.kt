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
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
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

    /**
     * Builds a true physical [LayoutGeometry] from live measured Compose key rectangles,
     * automatically reflecting key gaps, split layout spacers, one-handed width, and portrait/landscape ratio.
     */
    fun buildMeasuredGeometry(gridSize: IntSize): LayoutGeometry? {
        if (gridSize.width <= 0 || gridSize.height <= 0) return null
        val range = letterBoundsVerticalRange() ?: return null
        val minY = range.first
        val letterH = (range.second - minY).coerceAtLeast(1f)
        val w = gridSize.width.toFloat().coerceAtLeast(1f)

        val centers = HashMap<Char, GlidePoint>(36)
        var widthSum = 0f
        var heightSum = 0f
        var count = 0
        for ((id, rect) in boundsById) {
            val spec = keysById[id] ?: continue
            val ch = (spec.action as? KeyAction.Character)?.text?.lowercase()?.singleOrNull()
            if (spec.role == KeyVisualRole.LETTER && ch != null && ch.isLetter()) {
                centers[ch] = GlidePoint(
                    x = (rect.center.x / w).coerceIn(0f, 1f),
                    y = ((rect.center.y - minY) / letterH).coerceIn(0f, 1f),
                )
                widthSum += rect.width / w
                heightSum += rect.height / letterH
                count++
            }
        }
        if (count < 10) return null
        return LayoutGeometry.fromMeasuredCenters(
            centers = centers,
            averageKeyWidth = widthSum / count,
            averageRowHeight = heightSum / count,
            aspectRatio = letterH / w,
        )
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
    val columns: Int,
    val rows: Int,
    val reverseHorizontal: Boolean,
    val selectedIndex: Int,
    val cellWidthDp: Float,
    val cellHeightDp: Float,
    val stripLeftPx: Float,
    val stripTopPx: Float,
    val stripWidthPx: Float,
    val stripHeightPx: Float,
)

private fun popupOptionIndexAt(
    lp: LongPressPopupState,
    visualRow: Int,
    visualCol: Int,
): Int {
    // Bottom row (closest to the held key) carries primary options 0 until columns;
    // top row carries secondary options columns until options.size.
    val logicalRow = (lp.rows - 1) - visualRow
    val logicalCol = if (lp.reverseHorizontal) (lp.columns - 1 - visualCol) else visualCol
    val idx = logicalRow * lp.columns + logicalCol
    return if (idx in lp.options.indices) idx else -1
}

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
    sessionResetToken: Int = 0,
    onKeyTap: (KeyAction, TypedTouchPoint?) -> Unit,
    onBackspaceRepeat: (deleteWord: Boolean) -> Unit,
    onBackspaceRepeatFinished: () -> Unit,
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
    val latestOnBackspaceRepeat by rememberUpdatedState(onBackspaceRepeat)
    val latestOnBackspaceRepeatFinished by rememberUpdatedState(onBackspaceRepeatFinished)

    LaunchedEffect(inputEnabled, sessionResetToken) {
        if (!inputEnabled || sessionResetToken > 0) {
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
    val glideMinStartPx = with(density) { 24.dp.toPx() }
    val glideFastStartPx = with(density) { 36.dp.toPx() }
    val glideCooldownBonusPx = with(density) { 8.dp.toPx() }
    val glideBallisticDistPx = with(density) { 22.dp.toPx() }
    val glideBallisticSpeedPxPerMs = with(density) { 0.65.dp.toPx() }
    val glideRescueNetPx = with(density) { 28.dp.toPx() }
    val glideRescuePathPx = with(density) { 42.dp.toPx() }
    val glideRescueFastNetPx = with(density) { 36.dp.toPx() }
    val glideSampleStepPx = with(density) { 3.5.dp.toPx() }
    val maxGapPx = with(density) { 16.dp.toPx() }
    val cursorStepPx = with(density) { 14.dp.toPx() }
    val backspaceStepPx = with(density) { 36.dp.toPx() }
    val popupPadHPx = with(density) { 6.dp.toPx() }
    val popupPadVPx = with(density) { 4.dp.toPx() }
    val popupGapPx = with(density) { 2.dp.toPx() }
    val popupMinTopPx = -with(density) { 56.dp.toPx() }
    val popupAboveGapPx = with(density) { 6.dp.toPx() }

    fun toNormalizedGlidePoint(pos: Offset, tMs: Long = 0L): GlidePoint {
        val range = hitBoxRegistry.letterBoundsVerticalRange()
        val minY = range?.first ?: 0f
        val maxY = range?.second ?: gridSize.height.toFloat().coerceAtLeast(1f)
        val w = gridSize.width.toFloat().coerceAtLeast(1f)
        val h = (maxY - minY).coerceAtLeast(1f)
        return GlidePoint(
            x = (pos.x / w).coerceIn(0f, 1f),
            y = ((pos.y - minY) / h).coerceIn(0f, 1f),
            tMs = tMs,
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
            .pointerInput(sessionResetToken, inputEnabled) {
                if (!inputEnabled) return@pointerInput
                coroutineScope {
                    val pointerScope = this
                    var activeMode: GestureMode = GestureMode.IDLE
                    var primaryPointerId: PointerId? = null
                    var startPos = Offset.Zero
                    var downTimeMs = 0L
                    var lastTapCommitMs = 0L
                    var multiTouchLockUntilMs = 0L
                    var glideTotalDistPx = 0f
                    var lastGlideSamplePos = Offset.Zero
                    var startBox: KeyHitBox? = null
                    var lastStepX = 0f
                    val rawGlideNorm = ArrayList<GlidePoint>(96)
                    var longPressJob: Job? = null
                    var repeatBackspaceJob: Job? = null

                    fun cancelTimers() {
                        longPressJob?.cancel()
                        longPressJob = null
                        repeatBackspaceJob?.cancel()
                        repeatBackspaceJob = null
                    }

                    fun resetGestureState(notifyBackspaceFinish: Boolean = false) {
                        val wasBackspaceRepeat = activeMode == GestureMode.BACKSPACE_REPEAT
                        cancelTimers()
                        pressedKeyIds.clear()
                        activeLetterPopup = null
                        longPressPopup = null
                        primaryPointerId = null
                        startBox = null
                        activeMode = GestureMode.IDLE
                        if (notifyBackspaceFinish && wasBackspaceRepeat) {
                            latestOnBackspaceRepeatFinished()
                        }
                    }

                    try {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                // Self-heal if Android cancelled/dropped the primary pointer (e.g. Back edge swipe,
                                // notification shade, palm rejection, or system IME dialog stealing focus).
                                val trackedId = primaryPointerId
                                if (trackedId != null && event.changes.none { it.id == trackedId }) {
                                    resetGestureState(notifyBackspaceFinish = true)
                                }

                                for (change in event.changes) {
                                    val id = change.id
                                    val pos = change.position

                                    // DOWN
                                    if (change.pressed && !change.previousPressed) {
                                        if (!latestInputEnabled) {
                                            continue
                                        }
                                        // If previous primary pointer is no longer pressed in this event, recover immediately
                                        // instead of wedging the keyboard until Force Stop.
                                        if (primaryPointerId != null &&
                                            event.changes.none { it.id == primaryPointerId && it.pressed }
                                        ) {
                                            resetGestureState(notifyBackspaceFinish = true)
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
                                            // Multi-touch rollover (including Shift+letter, Space+letter, and fast Numpad chords):
                                            // commit previous held key and lock out accidental glide during overlapping two-thumb typing.
                                            if (primaryPointerId != null && primaryPointerId != id && activeMode == GestureMode.TAP) {
                                                val prevBox = startBox
                                                if (prevBox != null &&
                                                    (prevBox.key.role == KeyVisualRole.LETTER ||
                                                        prevBox.key.role == KeyVisualRole.SHIFT_TOGGLE ||
                                                        prevBox.key.role == KeyVisualRole.MODIFIER ||
                                                        prevBox.key.role == KeyVisualRole.SPACE ||
                                                        prevBox.key.role == KeyVisualRole.NUMPAD_DIGIT)
                                                ) {
                                                    cancelTimers()
                                                    val prevTp = if (prevBox.key.role == KeyVisualRole.LETTER) {
                                                        toNormalizedTouchPoint(startPos)
                                                    } else {
                                                        null
                                                    }
                                                    latestOnKeyTap(prevBox.key.action, prevTp)
                                                    lastTapCommitMs = change.uptimeMillis
                                                    multiTouchLockUntilMs = change.uptimeMillis + 240L
                                                    pressedKeyIds.remove(primaryPointerId)
                                                }
                                            }

                                            // Re-read hit after possible Shift rollover updated layout specs
                                            val liveHit = hitBoxRegistry.hitTest(pos, maxGapPx) ?: hit
                                            primaryPointerId = id
                                            startPos = pos
                                            downTimeMs = change.uptimeMillis
                                            glideTotalDistPx = 0f
                                            lastGlideSamplePos = pos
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
                                                        delay(280L)
                                                        if (activeMode != GestureMode.TAP || primaryPointerId != id) return@launch
                                                        activeMode = GestureMode.BACKSPACE_REPEAT
                                                        var tick = 0
                                                        while (activeMode == GestureMode.BACKSPACE_REPEAT && primaryPointerId == id) {
                                                            tick++
                                                            val deleteWord = tick >= 19
                                                            latestOnBackspaceRepeat(deleteWord)
                                                            if (deleteWord || tick <= 2 || tick % 2 == 0) {
                                                                latestOnHapticTick(false)
                                                            }
                                                            val nextDelay = when {
                                                                deleteWord -> 85L
                                                                tick >= 9 -> 24L
                                                                else -> 42L
                                                            }
                                                            delay(nextDelay)
                                                        }
                                                    }
                                                }
                                                KeyAction.Globe -> {
                                                    longPressJob = pointerScope.launch {
                                                        delay(360L)
                                                        if (activeMode == GestureMode.TAP && primaryPointerId == id) {
                                                            // Reset gesture state immediately so the system IME picker
                                                            // stealing focus before ACTION_UP can never freeze touches.
                                                            latestOnHapticTick(true)
                                                            resetGestureState()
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
                                                                val availW = (gridSize.width - with(density) { 8.dp.toPx() })
                                                                    .coerceAtLeast(with(density) { 180.dp.toPx() })
                                                                val maxOptLen = opts.maxOfOrNull { it.length } ?: 1
                                                                val prefCellWDp = when {
                                                                    maxOptLen > 2 -> (maxOptLen * 8.5f + 14f).coerceIn(48f, 84f)
                                                                    opts.size <= 6 -> 42f
                                                                    else -> 38f
                                                                }
                                                                val prefCellWPx = with(density) { prefCellWDp.dp.toPx() }
                                                                val singleRowW = opts.size * prefCellWPx +
                                                                    (opts.size - 1) * popupGapPx +
                                                                    popupPadHPx * 2f
                                                                val useTwoRows = opts.size > 7 || singleRowW > availW
                                                                val rowsCount = if (useTwoRows) 2 else 1
                                                                val colsCount = if (useTwoRows) (opts.size + 1) / 2 else opts.size
                                                                val cellHDp = if (useTwoRows) 36f else 40f
                                                                val cellHPx = with(density) { cellHDp.dp.toPx() }
                                                                val maxCellWPx = ((availW - popupPadHPx * 2f - (colsCount - 1) * popupGapPx) / colsCount)
                                                                    .coerceAtLeast(with(density) { 32.dp.toPx() })
                                                                val targetCellWPx = with(density) { maxOf(42f, prefCellWDp).dp.toPx() }
                                                                val cellWPx = minOf(targetCellWPx, maxCellWPx)
                                                                val cellWDp = cellWPx / density.density
                                                                val stripW = colsCount * cellWPx + (colsCount - 1) * popupGapPx + popupPadHPx * 2f
                                                                val stripH = rowsCount * cellHPx + (rowsCount - 1) * popupGapPx + popupPadVPx * 2f
                                                                val reverseH = liveHit.rect.center.x > gridSize.width * 0.65f
                                                                val desiredLeft = if (reverseH) {
                                                                    liveHit.rect.center.x - (stripW - popupPadHPx - cellWPx / 2f)
                                                                } else {
                                                                    liveHit.rect.center.x - popupPadHPx - cellWPx / 2f
                                                                }
                                                                val stripLeft = desiredLeft
                                                                    .coerceIn(4f, (gridSize.width - stripW - 4f).coerceAtLeast(4f))
                                                                val stripTop = (liveHit.rect.top - stripH - popupAboveGapPx)
                                                                    .coerceAtLeast(popupMinTopPx)
                                                                longPressPopup = LongPressPopupState(
                                                                    anchorKey = liveHit.key,
                                                                    anchorRect = liveHit.rect,
                                                                    options = opts,
                                                                    columns = colsCount,
                                                                    rows = rowsCount,
                                                                    reverseHorizontal = reverseH,
                                                                    selectedIndex = 0,
                                                                    cellWidthDp = cellWDp,
                                                                    cellHeightDp = cellHDp,
                                                                    stripLeftPx = stripLeft,
                                                                    stripTopPx = stripTop,
                                                                    stripWidthPx = stripW,
                                                                    stripHeightPx = stripH,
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
                                                            // AOSP PointerTracker-style tap-vs-glide disambiguation:
                                                            // time-decaying physical-dp threshold + fast-typing cooldown + rollover lock
                                                            // prevents narrow 30dp Russian key edge rolls from triggering accidental swipes.
                                                            val nowMs = change.uptimeMillis
                                                            val elapsedMs = (nowMs - downTimeMs).coerceAtLeast(1L)
                                                            val decayFrac = (elapsedMs / 320f).coerceIn(0f, 1f)
                                                            val fastTypingCooldown = (nowMs - lastTapCommitMs) in 1L..340L
                                                            val inMultiTouchBurst = nowMs < multiTouchLockUntilMs
                                                            val dynamicThresholdPx = glideFastStartPx -
                                                                (glideFastStartPx - glideMinStartPx) * decayFrac +
                                                                (if (fastTypingCooldown) glideCooldownBonusPx else 0f)
                                                            val avgSpeedPxPerMs = moved / elapsedMs.toFloat()
                                                            val isBallisticSwipe = !inMultiTouchBurst &&
                                                                moved >= glideBallisticDistPx &&
                                                                avgSpeedPxPerMs >= glideBallisticSpeedPxPerMs
                                                            val curHit = hitBoxRegistry.hitTest(pos, maxGapPx)
                                                            val crossedLetter = curHit != null && curHit.key.id != sb.key.id

                                                            if (!inMultiTouchBurst && crossedLetter && (moved >= dynamicThresholdPx || isBallisticSwipe)) {
                                                                cancelTimers()
                                                                activeMode = GestureMode.GLIDE
                                                                activeLetterPopup = null
                                                                rawGlideNorm.clear()
                                                                rawGlideNorm.add(toNormalizedGlidePoint(startPos, downTimeMs))
                                                                glideTrailPoints.clear()
                                                                glideTrailPoints.add(startPos)
                                                                lastGlideSamplePos = startPos
                                                                glideTotalDistPx = 0f
                                                                for (h in change.historical) {
                                                                    val stepD = hypot(h.position.x - lastGlideSamplePos.x, h.position.y - lastGlideSamplePos.y)
                                                                    if (stepD >= glideSampleStepPx) {
                                                                        glideTotalDistPx += stepD
                                                                        lastGlideSamplePos = h.position
                                                                        rawGlideNorm.add(toNormalizedGlidePoint(h.position, h.uptimeMillis))
                                                                        glideTrailPoints.add(h.position)
                                                                    }
                                                                }
                                                                val finalStep = hypot(pos.x - lastGlideSamplePos.x, pos.y - lastGlideSamplePos.y)
                                                                glideTotalDistPx += finalStep
                                                                lastGlideSamplePos = pos
                                                                rawGlideNorm.add(toNormalizedGlidePoint(pos, nowMs))
                                                                glideTrailPoints.add(pos)
                                                                scope.launch { glideAlpha.snapTo(1f) }
                                                            } else if (moved > touchSlopPx * 2.0f) {
                                                                longPressJob?.cancel()
                                                                longPressJob = null
                                                            }
                                                        }
                                                        moved > touchSlopPx * 2.2f -> {
                                                            // Cancel pending long-press if finger drifted well off the pressed key
                                                            longPressJob?.cancel()
                                                            longPressJob = null
                                                        }
                                                    }
                                                }
                                            }
                                            GestureMode.LONG_PRESS_POPUP -> {
                                                val lp = longPressPopup
                                                if (lp != null && lp.options.isNotEmpty()) {
                                                    val innerW = (lp.stripWidthPx - popupPadHPx * 2f).coerceAtLeast(1f)
                                                    val fracX = ((pos.x - lp.stripLeftPx - popupPadHPx) / innerW)
                                                    val visualCol = (fracX * lp.columns).toInt().coerceIn(0, lp.columns - 1)
                                                    val visualRow = if (lp.rows == 1) {
                                                        0
                                                    } else {
                                                        if (pos.y < lp.stripTopPx + lp.stripHeightPx * 0.52f) 0 else 1
                                                    }
                                                    val rawIdx = popupOptionIndexAt(lp, visualRow, visualCol)
                                                    val nextIdx = if (rawIdx >= 0) {
                                                        rawIdx
                                                    } else {
                                                        // Clamp onto nearest valid slot in that row if top row has fewer items
                                                        val logicalRow = (lp.rows - 1) - visualRow
                                                        (logicalRow * lp.columns).coerceIn(0, lp.options.lastIndex)
                                                            .let { rowStart -> minOf(lp.options.lastIndex, rowStart + lp.columns - 1) }
                                                    }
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
                                                // Ingest full 120Hz/240Hz historical touch samples + timestamps for smooth turns & speed cues
                                                for (h in change.historical) {
                                                    val hd = hypot(h.position.x - lastGlideSamplePos.x, h.position.y - lastGlideSamplePos.y)
                                                    if (hd >= glideSampleStepPx) {
                                                        glideTotalDistPx += hd
                                                        lastGlideSamplePos = h.position
                                                        glideTrailPoints.add(h.position)
                                                        if (glideTrailPoints.size > 40) glideTrailPoints.removeAt(0)
                                                        rawGlideNorm.add(toNormalizedGlidePoint(h.position, h.uptimeMillis))
                                                    }
                                                }
                                                val d = hypot(pos.x - lastGlideSamplePos.x, pos.y - lastGlideSamplePos.y)
                                                if (d >= glideSampleStepPx) {
                                                    glideTotalDistPx += d
                                                    lastGlideSamplePos = pos
                                                    glideTrailPoints.add(pos)
                                                    if (glideTrailPoints.size > 40) glideTrailPoints.removeAt(0)
                                                    rawGlideNorm.add(toNormalizedGlidePoint(pos, change.uptimeMillis))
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
                                                        // Pass initial landing point (startPos) so lift-off thumb drift doesn't skew T9 2D model
                                                        val tp = if (sb.key.role == KeyVisualRole.LETTER) {
                                                            toNormalizedTouchPoint(startPos)
                                                        } else {
                                                            null
                                                        }
                                                        latestOnKeyTap(sb.key.action, tp)
                                                        lastTapCommitMs = change.uptimeMillis
                                                    }
                                                }
                                                GestureMode.LONG_PRESS_POPUP -> {
                                                    val lp = longPressPopup
                                                    if (lp != null) {
                                                        val chosen = lp.options.getOrNull(lp.selectedIndex)
                                                        if (chosen != null) latestOnLongPressAlt(chosen)
                                                    }
                                                }
                                                GestureMode.BACKSPACE_REPEAT -> {
                                                    latestOnBackspaceRepeatFinished()
                                                }
                                                GestureMode.GLIDE -> {
                                                    // Always append final lift-off sample if moved
                                                    val tailD = hypot(pos.x - lastGlideSamplePos.x, pos.y - lastGlideSamplePos.y)
                                                    if (tailD > 1f) {
                                                        glideTotalDistPx += tailD
                                                        rawGlideNorm.add(toNormalizedGlidePoint(pos, change.uptimeMillis))
                                                    }
                                                    val netDistPx = hypot(pos.x - startPos.x, pos.y - startPos.y)
                                                    val durationMs = (change.uptimeMillis - downTimeMs).coerceAtLeast(0L)
                                                    // AOSP ACTION_UP Short-Swipe Tap Rescue: accidental micro-flicks commit as clean Tap!
                                                    val rescueAsTap = sb != null && (
                                                        (netDistPx < glideRescueNetPx && glideTotalDistPx < glideRescuePathPx) ||
                                                            (durationMs < 70L && netDistPx < glideRescueFastNetPx)
                                                        )
                                                    if (rescueAsTap && sb != null) {
                                                        val tp = if (sb.key.role == KeyVisualRole.LETTER) {
                                                            toNormalizedTouchPoint(startPos)
                                                        } else {
                                                            null
                                                        }
                                                        latestOnKeyTap(sb.key.action, tp)
                                                        lastTapCommitMs = change.uptimeMillis
                                                    } else {
                                                        val geo = hitBoxRegistry.buildMeasuredGeometry(gridSize) ?: latestGeometry
                                                        if (geo != null && rawGlideNorm.size >= 2) {
                                                            latestOnGlideComplete(rawGlideNorm.toList(), geo)
                                                        }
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

        // Pure-Compose key press preview overlay (zero WindowManager Popup addView/removeView per tap!)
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
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .zIndex(12f)
                    .graphicsLayer {
                        translationX = offsetX
                        translationY = offsetY
                    }
                    .widthIn(min = 46.dp)
                    .height(50.dp),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                    val previewLabel = if (layout.layer == KeyboardLayer.LETTERS &&
                        popupBox.key.label.length == 1 &&
                        popupBox.key.label[0].isLetter()
                    ) {
                        if (shiftState == ShiftState.OFF) popupBox.key.label.lowercase() else popupBox.key.label.uppercase()
                    } else {
                        popupBox.key.label
                    }
                    Text(
                        text = previewLabel,
                        style = MaterialTheme.typography.titleLargeEmphasized,
                    )
                }
            }
        }

        // Pure-Compose adaptive 1-or-2-row long-press alternates overlay (zero BadTokenException risk!)
        val lp = longPressPopup
        if (lp != null) {
            Surface(
                shape = RoundedCornerShape(KlaviaDirectionBTokens.KeyPopupRadius),
                color = colors.surfaceContainerHigh,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .zIndex(14f)
                    .graphicsLayer {
                        translationX = lp.stripLeftPx
                        translationY = lp.stripTopPx
                    },
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    for (visualRow in 0 until lp.rows) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            for (visualCol in 0 until lp.columns) {
                                val idx = popupOptionIndexAt(lp, visualRow, visualCol)
                                if (idx < 0) {
                                    Box(
                                        modifier = Modifier
                                            .width(lp.cellWidthDp.dp)
                                            .height(lp.cellHeightDp.dp),
                                    )
                                } else {
                                    val opt = lp.options[idx]
                                    val selected = idx == lp.selectedIndex
                                    Box(
                                        modifier = Modifier
                                            .width(lp.cellWidthDp.dp)
                                            .height(lp.cellHeightDp.dp)
                                            .background(
                                                color = if (selected) colors.primary else colors.surfaceContainerHigh,
                                                shape = RoundedCornerShape(12.dp),
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = opt,
                                            fontSize = if (opt.length > 2) 12.sp else 18.sp,
                                            maxLines = 1,
                                            softWrap = false,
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
    BACKSPACE_REPEAT,
    CONSUMED,
}
