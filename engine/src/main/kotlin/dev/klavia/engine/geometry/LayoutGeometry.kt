package dev.klavia.engine.geometry

import dev.klavia.core.model.KeyAction
import dev.klavia.core.model.KeyVisualRole
import dev.klavia.core.model.KeyboardLayout
import dev.klavia.engine.dict.GlidePoint
import dev.klavia.engine.dict.TypedTouchPoint
import kotlin.math.hypot

class LayoutGeometry(
    private val centers: Map<Char, GlidePoint>,
    val averageKeyWidth: Float,
    val averageRowHeight: Float,
) {
    private val centerEntries: List<Pair<Char, GlidePoint>> = centers.entries.map { it.key to it.value }

    fun keyCenter(ch: Char): GlidePoint? {
        val lower = ch.lowercaseChar()
        return centers[lower] ?: if (lower == 'ё') centers['е'] else null
    }

    fun keyDistance(a: Char, b: Char): Float {
        if (a == b) return 0f
        val pa = keyCenter(a) ?: return 2.5f
        val pb = keyCenter(b) ?: return 2.5f
        // Distance normalized in key-width units
        val dx = (pa.x - pb.x) / averageKeyWidth
        val dy = (pa.y - pb.y) / averageRowHeight
        return hypot(dx, dy)
    }

    /**
     * Physical thumb distance between two keys in key-width units, accounting for tall portrait
     * mobile keys (~1.65x taller than wide).
     * Same-row horizontal neighbor (и<->т, в<->ы, g<->h): ~1.00
     * Direct vertical neighbor (щ<->д): ~1.65
     * Diagonal neighbor: ~1.85+
     */
    fun physicalKeyDistance(a: Char, b: Char): Float {
        if (a == b) return 0f
        val pa = keyCenter(a) ?: return 3.0f
        val pb = keyCenter(b) ?: return 3.0f
        val dx = (pa.x - pb.x) / averageKeyWidth
        val dy = ((pa.y - pb.y) / averageRowHeight) * 1.65f
        return hypot(dx, dy)
    }

    /**
     * Physical thumb distance in key-width units from an actual finger tap point (x, y)
     * to the center of [targetChar]'s key (AOSP ProximityInfo-inspired 2D spatial model).
     */
    fun touchDistanceToKey(point: TypedTouchPoint, targetChar: Char): Float {
        val center = keyCenter(targetChar) ?: return 3.0f
        val dx = (point.x - center.x) / averageKeyWidth
        val dy = ((point.y - center.y) / averageRowHeight) * 1.65f
        return hypot(dx, dy)
    }

    fun nearestKeys(point: GlidePoint, k: Int = 4): List<Char> {
        return centerEntries
            .sortedBy { (_, c) ->
                val dx = point.x - c.x
                val dy = point.y - c.y
                dx * dx + dy * dy
            }
            .take(k)
            .map { it.first }
    }

    companion object {
        fun fromLayout(layout: KeyboardLayout): LayoutGeometry {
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
            return LayoutGeometry(centers = map, averageKeyWidth = avgW, averageRowHeight = rowH)
        }
    }
}
