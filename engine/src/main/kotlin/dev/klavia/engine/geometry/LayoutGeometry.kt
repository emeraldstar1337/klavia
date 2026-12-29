package dev.klavia.engine.geometry

import dev.klavia.core.model.KeyAction
import dev.klavia.core.model.KeyVisualRole
import dev.klavia.core.model.KeyboardLayout
import dev.klavia.engine.dict.GlidePoint
import dev.klavia.engine.dict.TypedTouchPoint
import kotlin.math.hypot

/**
 * Physical 2D keyboard geometry normalized to isotropic key-pitch units (1.0 U = 1/10 keyboard width,
 * i.e. one standard 10-column key width). Preserves true physical aspect ratio between X and Y so
 * vertical and horizontal distances match actual millimeter thumb travel on both 10-column QWERTY
 * and dense 11-column Russian ЙЦУКЕН layouts.
 */
class LayoutGeometry(
    private val centers: Map<Char, GlidePoint>,
    val averageKeyWidth: Float,
    val averageRowHeight: Float,
    val aspectRatio: Float = DEFAULT_ASPECT_RATIO,
) {
    val keyChars: CharArray
    val keyPhysX: FloatArray
    val keyPhysY: FloatArray
    val keyCount: Int get() = keyChars.size

    private val asciiIndex = IntArray(26) { -1 }
    private val cyrillicIndex = IntArray(32) { -1 }
    private var yoIndex: Int = -1
    private val extraIndex = HashMap<Char, Int>()

    init {
        val sorted = centers.entries.sortedBy { it.key }
        val n = sorted.size
        keyChars = CharArray(n)
        keyPhysX = FloatArray(n)
        keyPhysY = FloatArray(n)
        for (i in 0 until n) {
            val ch = sorted[i].key.lowercaseChar()
            val pt = sorted[i].value
            keyChars[i] = ch
            keyPhysX[i] = toPhysicalX(pt.x)
            keyPhysY[i] = toPhysicalY(pt.y)
            when {
                ch in 'a'..'z' -> asciiIndex[ch - 'a'] = i
                ch in 'а'..'я' -> cyrillicIndex[ch - 'а'] = i
                ch == 'ё' -> yoIndex = i
                else -> extraIndex[ch] = i
            }
        }
        if (yoIndex < 0) {
            yoIndex = cyrillicIndex['е' - 'а']
        }
    }

    /** Converts normalized X in [0..1] to isotropic physical units U (keyboard width = 10.0 U). */
    fun toPhysicalX(x: Float): Float = x / PHYSICAL_UNIT

    /** Converts normalized Y in [0..1] to isotropic physical units U (preserving real aspect ratio). */
    fun toPhysicalY(y: Float): Float = (y * aspectRatio) / PHYSICAL_UNIT

    /** O(1) allocation-free lookup of a letter's dense key index (-1 if absent from layout). */
    fun keyIndexOf(ch: Char): Int {
        val lower = ch.lowercaseChar()
        return when {
            lower in 'a'..'z' -> asciiIndex[lower - 'a']
            lower in 'а'..'я' -> cyrillicIndex[lower - 'а']
            lower == 'ё' -> yoIndex
            else -> extraIndex[lower] ?: -1
        }
    }

    fun keyCenter(ch: Char): GlidePoint? {
        val lower = ch.lowercaseChar()
        return centers[lower] ?: if (lower == 'ё') centers['е'] else null
    }

    fun keyDistance(a: Char, b: Char): Float {
        if (a == b) return 0f
        val pa = keyCenter(a) ?: return 2.5f
        val pb = keyCenter(b) ?: return 2.5f
        val dx = (pa.x - pb.x) / averageKeyWidth
        val dy = (pa.y - pb.y) / averageRowHeight
        return hypot(dx, dy)
    }

    /**
     * Physical thumb distance between two keys in key-width units, accounting for real physical
     * keyboard aspect ratio (`aspectRatio = letterAreaHeight / keyboardWidth`).
     * Same-row horizontal neighbor (и<->т, в<->ы, g<->h): ~1.00
     * Direct vertical neighbor (щ<->д): ~1.60–1.76
     * Diagonal neighbor: ~1.85–2.05
     */
    fun physicalKeyDistance(a: Char, b: Char): Float {
        if (a == b) return 0f
        val ia = keyIndexOf(a)
        val ib = keyIndexOf(b)
        if (ia < 0 || ib < 0) return 3.0f
        val unitScale = (PHYSICAL_UNIT / averageKeyWidth.coerceAtLeast(0.04f))
        val dx = (keyPhysX[ia] - keyPhysX[ib]) * unitScale
        val dy = (keyPhysY[ia] - keyPhysY[ib]) * unitScale
        return hypot(dx, dy)
    }

    /**
     * Physical thumb distance in key-width units from an actual finger tap point (x, y)
     * to the center of [targetChar]'s key (AOSP ProximityInfo-inspired isotropic physical model).
     */
    fun touchDistanceToKey(point: TypedTouchPoint, targetChar: Char): Float {
        val idx = keyIndexOf(targetChar)
        if (idx < 0) return 3.0f
        val unitScale = (PHYSICAL_UNIT / averageKeyWidth.coerceAtLeast(0.04f))
        val dx = (toPhysicalX(point.x) - keyPhysX[idx]) * unitScale
        val dy = (toPhysicalY(point.y) - keyPhysY[idx]) * unitScale
        return hypot(dx, dy)
    }

    /**
     * Anisotropic bivariate Gaussian squared distance (Goodman 2002 / Gboard 2017):
     * sigmaX = 0.50 * keyWidth, sigmaY = 0.56 * rowHeight.
     */
    fun gaussianSquaredDistance(point: TypedTouchPoint, targetChar: Char): Float {
        val center = keyCenter(targetChar) ?: return 25f
        val sigmaX = (averageKeyWidth * 0.50f).coerceAtLeast(0.02f)
        val sigmaY = (averageRowHeight * 0.56f).coerceAtLeast(0.04f)
        val dx = (point.x - center.x) / sigmaX
        val dy = (point.y - center.y) / sigmaY
        return dx * dx + dy * dy
    }

    /**
     * Returns top-[k] nearest keys in TRUE isotropic physical 2D space (never distorted by aspect ratio).
     */
    fun nearestKeys(point: GlidePoint, k: Int = 4): List<Char> {
        if (keyCount == 0 || k <= 0) return emptyList()
        val px = toPhysicalX(point.x)
        val py = toPhysicalY(point.y)
        val limit = minOf(k, keyCount)
        val bestIdx = IntArray(limit) { -1 }
        val bestDistSq = FloatArray(limit) { Float.MAX_VALUE }

        for (i in 0 until keyCount) {
            val dx = px - keyPhysX[i]
            val dy = py - keyPhysY[i]
            val d2 = dx * dx + dy * dy
            if (d2 < bestDistSq[limit - 1]) {
                var pos = limit - 1
                while (pos > 0 && d2 < bestDistSq[pos - 1]) {
                    bestDistSq[pos] = bestDistSq[pos - 1]
                    bestIdx[pos] = bestIdx[pos - 1]
                    pos--
                }
                bestDistSq[pos] = d2
                bestIdx[pos] = i
            }
        }
        val out = ArrayList<Char>(limit)
        for (i in 0 until limit) {
            if (bestIdx[i] >= 0) out.add(keyChars[bestIdx[i]])
        }
        return out
    }

    /**
     * Returns key indices within physical radius [maxRadiusU] (in isotropic 10-col key-width units U),
     * sorted by ascending physical distance, capped at [maxKeys], always including at least the closest key.
     */
    fun keyIndicesWithinPhysicalRadius(
        px: Float,
        py: Float,
        maxRadiusU: Float,
        maxKeys: Int = 8,
    ): IntArray {
        if (keyCount == 0 || maxKeys <= 0) return IntArray(0)
        val limit = minOf(maxKeys, keyCount)
        val bestIdx = IntArray(limit) { -1 }
        val bestDistSq = FloatArray(limit) { Float.MAX_VALUE }
        val maxR2 = maxRadiusU * maxRadiusU
        var countWithin = 0
        var closestIdx = 0
        var closestD2 = Float.MAX_VALUE

        for (i in 0 until keyCount) {
            val dx = px - keyPhysX[i]
            val dy = py - keyPhysY[i]
            val d2 = dx * dx + dy * dy
            if (d2 < closestD2) {
                closestD2 = d2
                closestIdx = i
            }
            if (d2 <= maxR2 && d2 < bestDistSq[limit - 1]) {
                var pos = minOf(countWithin, limit - 1)
                if (countWithin < limit) countWithin++
                while (pos > 0 && d2 < bestDistSq[pos - 1]) {
                    bestDistSq[pos] = bestDistSq[pos - 1]
                    bestIdx[pos] = bestIdx[pos - 1]
                    pos--
                }
                bestDistSq[pos] = d2
                bestIdx[pos] = i
            }
        }
        if (countWithin == 0) {
            return intArrayOf(closestIdx)
        }
        return bestIdx.copyOf(countWithin)
    }

    companion object {
        /** 1.0 physical unit = width of one standard 10-column key (1/10 of keyboard width). */
        const val PHYSICAL_UNIT: Float = 0.1f

        /** Typical portrait 3-letter-row aspect ratio (~172dp / 360dp ≈ 0.48). */
        const val DEFAULT_ASPECT_RATIO: Float = 0.48f

        fun fromMeasuredCenters(
            centers: Map<Char, GlidePoint>,
            averageKeyWidth: Float,
            averageRowHeight: Float,
            aspectRatio: Float,
        ): LayoutGeometry = LayoutGeometry(
            centers = centers,
            averageKeyWidth = averageKeyWidth.coerceIn(0.05f, 0.25f),
            averageRowHeight = averageRowHeight.coerceIn(0.15f, 0.5f),
            aspectRatio = aspectRatio.coerceIn(0.20f, 0.90f),
        )

        fun fromLayout(
            layout: KeyboardLayout,
            aspectRatio: Float = DEFAULT_ASPECT_RATIO,
        ): LayoutGeometry {
            val map = HashMap<Char, GlidePoint>()
            val letterRows = layout.rows.filter { row ->
                row.any { it.role == KeyVisualRole.LETTER && (it.action as? KeyAction.Character)?.text?.firstOrNull()?.isLetter() == true }
            }
            val rowCount = letterRows.size.coerceAtLeast(1)
            val rowH = 1f / rowCount
            var totalKeyWidthSum = 0f
            var keyCount = 0

            letterRows.forEachIndexed { rowIdx, row ->
                val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(1f)
                var cursorX = 0f
                val cy = (rowIdx + 0.5f) * rowH
                for (key in row) {
                    val w = key.weight / totalWeight
                    val cx = cursorX + w * 0.5f
                    val ch = (key.action as? KeyAction.Character)?.text?.lowercase()?.singleOrNull()
                    if (ch != null && ch.isLetter()) {
                        map[ch] = GlidePoint(cx, cy)
                        totalKeyWidthSum += w
                        keyCount++
                    }
                    cursorX += w
                }
            }

            val avgW = if (keyCount > 0) totalKeyWidthSum / keyCount else 0.1f
            return LayoutGeometry(
                centers = map,
                averageKeyWidth = avgW,
                averageRowHeight = rowH,
                aspectRatio = aspectRatio.coerceIn(0.20f, 0.90f),
            )
        }
    }
}
