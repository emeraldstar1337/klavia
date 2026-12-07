package dev.klavia.engine.glide

import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.engine.dict.DictionaryRepository
import dev.klavia.engine.dict.GlideDecoder
import dev.klavia.engine.dict.GlidePoint
import dev.klavia.engine.dict.StaticDictionary
import dev.klavia.engine.dict.SuggestionCandidate
import dev.klavia.engine.dict.UserDictionarySource
import dev.klavia.engine.geometry.LayoutGeometry
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * SHARK²-inspired continuous swipe decoder:
 * Resamples touch path and dictionary templates to N=24 equidistant points,
 * prunes candidates via (startKey, endKey) buckets, and scores combined
 * location + scale/translation-normalized shape + frequency/bigram channels.
 */
class Shark2GlideDecoder(
    private val dictionaryRepository: DictionaryRepository,
    private val userDictionary: UserDictionarySource,
) : GlideDecoder {

    private class WordTemplate(
        val wordId: Int,
        val locationX: FloatArray,
        val locationY: FloatArray,
        val shapeX: FloatArray,
        val shapeY: FloatArray,
        val pathLength: Float,
    )

    private class LanguageTemplateIndex(
        val dictionary: StaticDictionary,
        val buckets: Map<Int, List<WordTemplate>>,
    )

    private val indexCache = ConcurrentHashMap<KeyboardLanguage, LanguageTemplateIndex>()

    private fun indexFor(language: KeyboardLanguage, dict: StaticDictionary, geometry: LayoutGeometry): LanguageTemplateIndex {
        val existing = indexCache[language]
        if (existing != null && existing.dictionary === dict) {
            return existing
        }
        return indexCache.compute(language) { _, current ->
            if (current != null && current.dictionary === dict) current else buildIndex(dict, geometry)
        }!!
    }

    /** Pre-warms template buckets atomically on a background thread. */
    fun warmUp(language: KeyboardLanguage, geometry: LayoutGeometry) {
        val dict = dictionaryRepository.dictionaryFor(language) ?: return
        indexFor(language, dict, geometry)
    }

    override fun decode(
        points: List<GlidePoint>,
        previousWord: String?,
        language: KeyboardLanguage,
        geometry: LayoutGeometry,
        allowUserHistory: Boolean,
        hideOffensive: Boolean,
        maxResults: Int,
    ): List<SuggestionCandidate> {
        if (points.size < 2) return emptyList()
        val dict = dictionaryRepository.dictionaryFor(language) ?: return emptyList()
        val index = indexFor(language, dict, geometry)

        val userResampled = resampleAndNormalize(points) ?: return emptyList()
        val startKeys = geometry.nearestKeys(points.first(), k = 4)
        val endKeys = geometry.nearestKeys(points.last(), k = 4)

        val bigramMap = HashMap<Int, Int>()
        if (!previousWord.isNullOrBlank()) {
            dict.forEachBigramAfter(previousWord) { nextId, weight ->
                bigramMap[nextId] = weight
            }
        }

        val scored = ArrayList<SuggestionCandidate>(64)
        val seenIds = HashSet<Int>(128)

        for (sIdx in startKeys.indices) {
            val sc = startKeys[sIdx]
            for (eIdx in endKeys.indices) {
                val ec = endKeys[eIdx]
                val bucket = index.buckets[bucketKey(sc, ec)] ?: continue
                val endpointPenalty = (sIdx + eIdx) * 0.045

                for (tpl in bucket) {
                    if (!seenIds.add(tpl.wordId)) continue
                    if (hideOffensive && dict.isOffensive(tpl.wordId)) continue

                    // Fast length ratio prune
                    val maxLen = max(userResampled.pathLength, tpl.pathLength).coerceAtLeast(0.05f)
                    val minLen = min(userResampled.pathLength, tpl.pathLength)
                    if (minLen / maxLen < 0.32f && abs(userResampled.pathLength - tpl.pathLength) > 0.25f) {
                        continue
                    }

                    val locErr = meanDistance(userResampled.locationX, userResampled.locationY, tpl.locationX, tpl.locationY)
                    if (locErr > 0.34) continue
                    val shapeErr = meanDistance(userResampled.shapeX, userResampled.shapeY, tpl.shapeX, tpl.shapeY)

                    val freq = dict.frequency(tpl.wordId)
                    val freqPrior = (freq.toDouble() / 255.0) * 0.45
                    val bigramPrior = ((bigramMap[tpl.wordId] ?: 0) / 255.0) * 0.25

                    val score = -(locErr * 3.2 + shapeErr * 1.15 + endpointPenalty) + freqPrior + bigramPrior
                    scored += SuggestionCandidate(
                        word = dict.words[tpl.wordId],
                        score = score,
                    )
                }
            }
        }

        // Include user-learned words ONLY when allowUserHistory == true
        if (allowUserHistory) {
            val userSeen = HashSet<String>()
            for (sc in startKeys.take(2)) {
                val userWords = userDictionary.lookupPrefix(sc.toString(), language, limit = 16)
                for (uw in userWords) {
                    val norm = StaticDictionary.foldText(uw.word.lowercase())
                    if (norm.length < 2 || norm.last() !in endKeys || !userSeen.add(norm)) continue
                    val tpl = buildWordTemplate(-1, norm, geometry) ?: continue
                    val locErr = meanDistance(userResampled.locationX, userResampled.locationY, tpl.locationX, tpl.locationY)
                    if (locErr > 0.28) continue
                    val shapeErr = meanDistance(userResampled.shapeX, userResampled.shapeY, tpl.shapeX, tpl.shapeY)
                    val score = -(locErr * 3.1 + shapeErr * 1.15) + ln(uw.frequency.toDouble() + 2.0) * 0.11 + 0.12
                    scored += SuggestionCandidate(word = uw.word, score = score)
                }
            }
        }

        return scored
            .sortedByDescending { it.score }
            .distinctBy { it.word.lowercase() }
            .take(maxResults)
    }

    private fun buildIndex(dict: StaticDictionary, geometry: LayoutGeometry): LanguageTemplateIndex {
        val maxIndexedWords = minOf(dict.size, 15_000)
        val map = HashMap<Int, MutableList<WordTemplate>>(1024)
        for (id in 0 until maxIndexedWords) {
            val folded = dict.foldedWords[id]
            if (folded.length < 2) continue
            val first = folded.first()
            val last = folded.last()
            if (!first.isLetter() || !last.isLetter()) continue
            val tpl = buildWordTemplate(id, folded, geometry) ?: continue
            map.getOrPut(bucketKey(first, last)) { ArrayList(16) }.add(tpl)
        }
        return LanguageTemplateIndex(dictionary = dict, buckets = map)
    }

    private fun buildWordTemplate(wordId: Int, foldedWord: String, geometry: LayoutGeometry): WordTemplate? {
        val rawPts = ArrayList<GlidePoint>(foldedWord.length)
        var prevChar = '\u0000'
        for (ch in foldedWord) {
            if (!ch.isLetter() || ch == prevChar) continue
            val pt = geometry.keyCenter(ch) ?: return null
            rawPts.add(pt)
            prevChar = ch
        }
        if (rawPts.isEmpty()) return null
        if (rawPts.size == 1) {
            // Double-letter word like "аа"
            rawPts.add(rawPts[0])
        }
        val res = resampleAndNormalize(rawPts) ?: return null
        return WordTemplate(
            wordId = wordId,
            locationX = res.locationX,
            locationY = res.locationY,
            shapeX = res.shapeX,
            shapeY = res.shapeY,
            pathLength = res.pathLength,
        )
    }

    private class ResampledPath(
        val locationX: FloatArray,
        val locationY: FloatArray,
        val shapeX: FloatArray,
        val shapeY: FloatArray,
        val pathLength: Float,
    )

    private fun resampleAndNormalize(points: List<GlidePoint>): ResampledPath? {
        if (points.size < 2) return null

        val cumLen = FloatArray(points.size)
        var totalLen = 0f
        for (i in 1 until points.size) {
            totalLen += hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
            cumLen[i] = totalLen
        }

        val lx = FloatArray(SAMPLE_COUNT)
        val ly = FloatArray(SAMPLE_COUNT)

        if (totalLen < 1e-5f) {
            val p0 = points[0]
            for (k in 0 until SAMPLE_COUNT) {
                lx[k] = p0.x
                ly[k] = p0.y
            }
        } else {
            val step = totalLen / (SAMPLE_COUNT - 1)
            var seg = 0
            for (k in 0 until SAMPLE_COUNT) {
                val targetD = if (k == SAMPLE_COUNT - 1) totalLen else k * step
                while (seg < points.size - 2 && cumLen[seg + 1] < targetD) {
                    seg++
                }
                val segStart = cumLen[seg]
                val segEnd = cumLen[seg + 1]
                val span = segEnd - segStart
                val t = if (span > 1e-6f) ((targetD - segStart) / span).coerceIn(0f, 1f) else 0f
                val a = points[seg]
                val b = points[seg + 1]
                lx[k] = a.x + (b.x - a.x) * t
                ly[k] = a.y + (b.y - a.y) * t
            }
        }

        // Compute scale- and translation-normalized shape channel
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var sumX = 0f
        var sumY = 0f
        for (k in 0 until SAMPLE_COUNT) {
            val x = lx[k]
            val y = ly[k]
            sumX += x
            sumY += y
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        val meanX = sumX / SAMPLE_COUNT
        val meanY = sumY / SAMPLE_COUNT
        val scale = max(maxX - minX, maxY - minY).coerceAtLeast(0.05f)

        val sx = FloatArray(SAMPLE_COUNT)
        val sy = FloatArray(SAMPLE_COUNT)
        for (k in 0 until SAMPLE_COUNT) {
            sx[k] = (lx[k] - meanX) / scale
            sy[k] = (ly[k] - meanY) / scale
        }

        return ResampledPath(lx, ly, sx, sy, totalLen)
    }

    private fun meanDistance(ax: FloatArray, ay: FloatArray, bx: FloatArray, by: FloatArray): Double {
        var sum = 0.0
        for (i in 0 until SAMPLE_COUNT) {
            val dx = ax[i] - bx[i]
            val dy = ay[i] - by[i]
            sum += hypot(dx.toDouble(), dy.toDouble())
        }
        return sum / SAMPLE_COUNT
    }

    private fun bucketKey(start: Char, end: Char): Int = (start.code shl 16) or end.code

    companion object {
        private const val SAMPLE_COUNT = 24
    }
}
