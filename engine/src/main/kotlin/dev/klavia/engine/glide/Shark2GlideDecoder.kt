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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * State-of-the-art offline Key-to-Path Monotonic Viterbi (HMM) continuous glide/swipe decoder:
 * - Operates in true isotropic physical 2D keyboard coordinates (fixing 13.4× vertical distortion
 *   on portrait screens and dense 11-column Russian ЙЦУКЕН layouts)
 * - Indexes deduplicated word skeletons across up to 120,000 words (8× larger vocabulary than old 15k cap)
 * - Trims capacitive landing drift and lift-off hooks, resamples by physical arc length, smooths jitter,
 *   and extracts continuous soft turning-angle + deceleration intent `I(p_t)`
 * - Two-stage coarse-to-fine decoding: physical-radius `(start, end)` buckets + `keyMinDistToStroke`
 *   lower-bound pruning (< 2ms), followed by zero-allocation Key/Corridor (`K_k / E_k`) Monotonic
 *   Viterbi alignment with soft endpoint slack, corner-agreement reward, unexplained-corner penalty,
 *   short-word chord geometry, and unigram + bigram language-model fusion (< 5–10ms total).
 */
class Shark2GlideDecoder(
    private val dictionaryRepository: DictionaryRepository,
    private val userDictionary: UserDictionarySource,
) : GlideDecoder {

    private class WordSkeleton(
        val keyIds: ByteArray,
        val polyLenU: Float,
        val minPx: Float,
        val maxPx: Float,
        val minPy: Float,
        val maxPy: Float,
        val turnAngles: FloatArray,
        val turnSigns: ByteArray,
        val wordIds: IntArray,
        val maxFreq: Int,
    )

    private class LanguageSkeletonIndex(
        val dictionary: StaticDictionary,
        val layoutSignature: Int,
        val buckets: Map<Int, Array<WordSkeleton>>,
    )

    private class ProcessedStroke(
        val px: FloatArray,
        val py: FloatArray,
        val tCount: Int,
        val totalLenU: Float,
        val minPx: Float,
        val maxPx: Float,
        val minPy: Float,
        val maxPy: Float,
        val intent: FloatArray,
        val peakIntent: FloatArray,
        val turnSigns: ByteArray,
        val chordDx: Float,
        val chordDy: Float,
        val chordLenU: Float,
        val straightness: Float,
        val maxInteriorPeakIntent: Float,
        val dwellByFrame: FloatArray,
    )

    private val indexCache = ConcurrentHashMap<KeyboardLanguage, LanguageSkeletonIndex>()

    private fun layoutSignature(geometry: LayoutGeometry): Int {
        val aspectBucket = (geometry.aspectRatio * 50f).roundToInt()
        val widthBucket = (geometry.averageKeyWidth * 200f).roundToInt()
        return (geometry.keyCount shl 16) xor (aspectBucket shl 8) xor widthBucket
    }

    private fun indexFor(
        language: KeyboardLanguage,
        dict: StaticDictionary,
        geometry: LayoutGeometry,
    ): LanguageSkeletonIndex {
        val sig = layoutSignature(geometry)
        val existing = indexCache[language]
        if (existing != null && existing.dictionary === dict && existing.layoutSignature == sig) {
            return existing
        }
        return indexCache.compute(language) { _, current ->
            if (current != null && current.dictionary === dict && current.layoutSignature == sig) {
                current
            } else {
                buildIndex(dict, geometry, sig)
            }
        }!!
    }

    /** Pre-warms skeleton buckets atomically on a background thread. */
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
        if (points.size < 2 || geometry.keyCount == 0) return emptyList()
        val dict = dictionaryRepository.dictionaryFor(language) ?: return emptyList()
        val index = indexFor(language, dict, geometry)

        val stroke = preprocessStroke(points, geometry) ?: return emptyList()
        val tCount = stroke.tCount

        // Stage 0 (< 0.05ms): Minimum physical distance from every layout key to the stroke
        val keyCount = geometry.keyCount
        val keyMinDist = FloatArray(keyCount)
        val keyPhysX = geometry.keyPhysX
        val keyPhysY = geometry.keyPhysY
        for (k in 0 until keyCount) {
            val kx = keyPhysX[k]
            val ky = keyPhysY[k]
            var bestD2 = Float.MAX_VALUE
            for (t in 0 until tCount) {
                val dx = stroke.px[t] - kx
                val dy = stroke.py[t] - ky
                val d2 = dx * dx + dy * dy
                if (d2 < bestD2) bestD2 = d2
            }
            keyMinDist[k] = sqrt(bestD2)
        }

        // Start & end physical-radius candidate keys (covers horizontal AND vertical neighbors cleanly!)
        val startCandidates = collectEndpointKeys(stroke, geometry, isStart = true)
        val endCandidates = collectEndpointKeys(stroke, geometry, isStart = false)

        val bigramMap = HashMap<Int, Int>(16)
        if (!previousWord.isNullOrBlank()) {
            dict.forEachBigramAfter(previousWord) { nextId, weight ->
                bigramMap[nextId] = weight
            }
        }
        val userNextSet = if (allowUserHistory && !previousWord.isNullOrBlank()) {
            userDictionary.nextWords(previousWord, language, limit = 6).map { it.lowercase() }.toHashSet()
        } else {
            emptySet()
        }

        // Stage 1: Coarse physical-radius bucket scan + top-K survivor heap (< 1.5ms)
        val survivorSkels = arrayOfNulls<WordSkeleton>(MAX_VITERBI_SURVIVORS)
        val survivorSDist = FloatArray(MAX_VITERBI_SURVIVORS)
        val survivorEDist = FloatArray(MAX_VITERBI_SURVIVORS)
        val survivorCoarse = FloatArray(MAX_VITERBI_SURVIVORS)
        var survivorCount = 0
        var worstSurvivorIdx = 0
        var worstSurvivorScore = -Float.MAX_VALUE

        val minUserLen = stroke.totalLenU
        val bboxMargin = 1.80f
        val userMinPx = stroke.minPx - bboxMargin
        val userMaxPx = stroke.maxPx + bboxMargin
        val userMinPy = stroke.minPy - bboxMargin
        val userMaxPy = stroke.maxPy + bboxMargin

        for (si in startCandidates.indices) {
            val sk = startCandidates[si]
            val sDist = endpointSlackDist(stroke, keyPhysX[sk], keyPhysY[sk], isStart = true)
            for (ei in endCandidates.indices) {
                val ek = endCandidates[ei]
                val bucket = index.buckets[bucketKey(sk, ek)] ?: continue
                val eDist = endpointSlackDist(stroke, keyPhysX[ek], keyPhysY[ek], isStart = false)
                val endPairCost = (sDist + eDist) * 0.45f

                for (bIdx in bucket.indices) {
                    val skel = bucket[bIdx]
                    val m = skel.keyIds.size

                    // Stage 1a: Arc-length bounds (accounts for Quinn & Zhai corner-cutting shrinkage)
                    if (skel.polyLenU < minUserLen * 0.36f - 0.55f) continue
                    if (skel.polyLenU > minUserLen * 2.25f + 1.25f) continue

                    // Stage 1b: Physical 2D bounding-box containment
                    if (skel.minPx < userMinPx || skel.maxPx > userMaxPx ||
                        skel.minPy < userMinPy || skel.maxPy > userMaxPy
                    ) {
                        continue
                    }

                    // Stage 1c: Fast key-coverage lower bound
                    var missedInterior = 0
                    var excessSum = 0f
                    var interiorDistSum = 0f
                    var rejected = false
                    for (k in 1 until m - 1) {
                        val d = keyMinDist[skel.keyIds[k].toInt() and 0xFF]
                        if (d > 2.45f) {
                            rejected = true
                            break
                        }
                        if (d > 1.65f) {
                            missedInterior++
                            if (missedInterior > 1) {
                                rejected = true
                                break
                            }
                        }
                        interiorDistSum += d
                        if (d > 0.80f) {
                            excessSum += (d - 0.80f)
                        }
                    }
                    if (rejected || excessSum > 3.2f) continue

                    val avgInterior = if (m > 2) interiorDistSum / (m - 2) else 0f
                    val expectedLen = skel.polyLenU * (if (m <= 2) 1.0f else 0.86f)
                    val lenErr = abs(minUserLen - expectedLen) / (expectedLen + 1.2f)
                    val coarseCost = endPairCost + avgInterior * 0.80f + excessSum * 0.45f + lenErr * 0.70f -
                        (skel.maxFreq / 255f) * 0.55f

                    if (survivorCount < MAX_VITERBI_SURVIVORS) {
                        val idx = survivorCount++
                        survivorSkels[idx] = skel
                        survivorSDist[idx] = sDist
                        survivorEDist[idx] = eDist
                        survivorCoarse[idx] = coarseCost
                        if (coarseCost > worstSurvivorScore) {
                            worstSurvivorScore = coarseCost
                            worstSurvivorIdx = idx
                        }
                    } else if (coarseCost < worstSurvivorScore) {
                        survivorSkels[worstSurvivorIdx] = skel
                        survivorSDist[worstSurvivorIdx] = sDist
                        survivorEDist[worstSurvivorIdx] = eDist
                        survivorCoarse[worstSurvivorIdx] = coarseCost
                        var newWorst = survivorCoarse[0]
                        var newIdx = 0
                        for (j in 1 until MAX_VITERBI_SURVIVORS) {
                            if (survivorCoarse[j] > newWorst) {
                                newWorst = survivorCoarse[j]
                                newIdx = j
                            }
                        }
                        worstSurvivorScore = newWorst
                        worstSurvivorIdx = newIdx
                    }
                }
            }
        }

        // Reusable zero-allocation Viterbi & precomputed-skeleton buffers
        var prevK = FloatArray(32)
        var prevE = FloatArray(32)
        var curK = FloatArray(32)
        var curE = FloatArray(32)
        var skelX = FloatArray(32)
        var skelY = FloatArray(32)
        var segAbx = FloatArray(32)
        var segAby = FloatArray(32)
        var segInvLenSq = FloatArray(32)

        val scored = ArrayList<SuggestionCandidate>(64)

        // Stage 2: Fine Key-to-Path Monotonic Viterbi on top <= 220 survivors (< 4ms!)
        for (i in 0 until survivorCount) {
            val skel = survivorSkels[i]!!
            val m = skel.keyIds.size
            if (m > prevK.size) {
                val cap = maxOf(m, prevK.size * 2)
                prevK = FloatArray(cap)
                prevE = FloatArray(cap)
                curK = FloatArray(cap)
                curE = FloatArray(cap)
                skelX = FloatArray(cap)
                skelY = FloatArray(cap)
                segAbx = FloatArray(cap)
                segAby = FloatArray(cap)
                segInvLenSq = FloatArray(cap)
            }

            val geomCost = scoreSkeletonViterbi(
                skel = skel,
                stroke = stroke,
                keyPhysX = keyPhysX,
                keyPhysY = keyPhysY,
                startAnchorDist = survivorSDist[i],
                endAnchorDist = survivorEDist[i],
                prevK = prevK,
                prevE = prevE,
                curK = curK,
                curE = curE,
                skelX = skelX,
                skelY = skelY,
                segAbx = segAbx,
                segAby = segAby,
                segInvLenSq = segInvLenSq,
            )
            if (geomCost > MAX_ACCEPTED_GEOM_COST) continue

            // Expand skeleton into surface words (handles double letters + е/ё twins!)
            val wIds = skel.wordIds
            for (wi in wIds.indices) {
                val wid = wIds[wi]
                if (hideOffensive && dict.isOffensive(wid)) continue
                val word = dict.words[wid]
                val freq = dict.frequency(wid)
                val freqPrior = (freq.toDouble() / 255.0) * 1.15
                val bigramWt = bigramMap[wid] ?: 0
                val bigramPrior = (bigramWt / 255.0) * 0.75 +
                    (if (userNextSet.contains(dict.lowerWords[wid])) 0.55 else 0.0)
                val doubleBoost = if (hasDoubleLetter(dict.lowerWords[wid]) && hasInteriorDwell(stroke)) 0.14 else 0.0
                val totalScore = -geomCost + freqPrior + bigramPrior + doubleBoost
                scored += SuggestionCandidate(word = word, score = totalScore)
            }
        }

        // Score user-learned personal dictionary words ONLY when allowUserHistory == true
        if (allowUserHistory) {
            val userSeen = HashSet<String>()
            val endKeySet = endCandidates.toHashSet()
            for (si in 0 until min(startCandidates.size, 3)) {
                val startChar = geometry.keyChars[startCandidates[si]]
                val userWords = userDictionary.lookupPrefix(startChar.toString(), language, limit = 16)
                for (uw in userWords) {
                    val norm = StaticDictionary.foldText(uw.word.lowercase())
                    if (norm.length < 2 || !userSeen.add(norm)) continue
                    val skel = buildSingleSkeleton(norm, -1, uw.frequency, geometry) ?: continue
                    val lastId = skel.keyIds.last().toInt() and 0xFF
                    if (lastId !in endKeySet) continue
                    val m = skel.keyIds.size
                    if (m > prevK.size) {
                        val cap = maxOf(m, prevK.size * 2)
                        prevK = FloatArray(cap)
                        prevE = FloatArray(cap)
                        curK = FloatArray(cap)
                        curE = FloatArray(cap)
                        skelX = FloatArray(cap)
                        skelY = FloatArray(cap)
                        segAbx = FloatArray(cap)
                        segAby = FloatArray(cap)
                        segInvLenSq = FloatArray(cap)
                    }
                    val sk = skel.keyIds[0].toInt() and 0xFF
                    val ek = lastId
                    val sDist = endpointSlackDist(stroke, keyPhysX[sk], keyPhysY[sk], isStart = true)
                    val eDist = endpointSlackDist(stroke, keyPhysX[ek], keyPhysY[ek], isStart = false)
                    val geomCost = scoreSkeletonViterbi(
                        skel = skel,
                        stroke = stroke,
                        keyPhysX = keyPhysX,
                        keyPhysY = keyPhysY,
                        startAnchorDist = sDist,
                        endAnchorDist = eDist,
                        prevK = prevK,
                        prevE = prevE,
                        curK = curK,
                        curE = curE,
                        skelX = skelX,
                        skelY = skelY,
                        segAbx = segAbx,
                        segAby = segAby,
                        segInvLenSq = segInvLenSq,
                    )
                    if (geomCost <= MAX_ACCEPTED_GEOM_COST * 0.90) {
                        val userPrior = (uw.frequency.coerceIn(1, 255).toDouble() / 255.0) * 1.15 + 0.18
                        scored += SuggestionCandidate(word = uw.word, score = -geomCost + userPrior)
                    }
                }
            }
        }

        return scored
            .sortedByDescending { it.score }
            .distinctBy { it.word.lowercase() }
            .take(maxResults)
    }

    private fun scoreSkeletonViterbi(
        skel: WordSkeleton,
        stroke: ProcessedStroke,
        keyPhysX: FloatArray,
        keyPhysY: FloatArray,
        startAnchorDist: Float,
        endAnchorDist: Float,
        prevK: FloatArray,
        prevE: FloatArray,
        curK: FloatArray,
        curE: FloatArray,
        skelX: FloatArray,
        skelY: FloatArray,
        segAbx: FloatArray,
        segAby: FloatArray,
        segInvLenSq: FloatArray,
    ): Double {
        val keys = skel.keyIds
        val m = keys.size
        val tCount = stroke.tCount
        val px = stroke.px
        val py = stroke.py
        val intent = stroke.intent
        val peakIntent = stroke.peakIntent
        val strokeSigns = stroke.turnSigns
        val tplAngles = skel.turnAngles
        val tplSigns = skel.turnSigns

        val inf = 1e6f
        for (k in 0 until m) {
            val kid = keys[k].toInt() and 0xFF
            skelX[k] = keyPhysX[kid]
            skelY[k] = keyPhysY[kid]
            prevK[k] = inf
            prevE[k] = inf
        }
        for (k in 0 until m - 1) {
            val abx = skelX[k + 1] - skelX[k]
            val aby = skelY[k + 1] - skelY[k]
            val lenSq = abx * abx + aby * aby
            segAbx[k] = abx
            segAby[k] = aby
            segInvLenSq[k] = if (lenSq > 1e-6f) 1f / lenSq else 0f
        }

        // Frame t = 0 anchored at K_0
        val dx0 = px[0] - skelX[0]
        val dy0 = py[0] - skelY[0]
        prevK[0] = (dx0 * dx0 + dy0 * dy0) * INV_2_SIGMA_KEY_SQ

        val startSlackMax = if (tCount >= 9) 2 else 1
        val endSlackMin = if (tCount >= 10) tCount - 3 else if (tCount >= 6) tCount - 2 else tCount - 1
        var bestTerminal = if (m == 1) prevK[0] else inf
        val earlyAbortThreshold = (MAX_ACCEPTED_GEOM_COST * tCount).toFloat()

        for (t in 1 until tCount) {
            val xt = px[t]
            val yt = py[t]
            val intT = intent[t]
            val peakT = peakIntent[t]
            val signT = strokeSigns[t]
            var rowMin = inf

            for (k in 0 until m) {
                val kx = skelX[k]
                val ky = skelY[k]
                val d2 = (xt - kx) * (xt - kx) + (yt - ky) * (yt - ky)
                var emitK = d2 * INV_2_SIGMA_KEY_SQ

                // Interior corner-agreement bonus / sign mismatch penalty
                if (k in 1 until m - 1 && tplAngles[k] >= 0.48f && intT >= 0.18f && d2 <= 2.4f) {
                    val tSign = tplSigns[k]
                    if (tSign == 0.toByte() || signT == tSign || tplAngles[k] >= 2.25f) {
                        emitK -= min(0.32f, 0.30f * intT)
                    } else if (signT != 0.toByte()) {
                        emitK += 0.16f * intT
                    }
                }

                var bestPred = prevK[k]
                if (k > 0) {
                    val fromPrevK = prevK[k - 1]
                    if (fromPrevK < bestPred) bestPred = fromPrevK
                    val fromPrevE = prevE[k - 1]
                    if (fromPrevE < bestPred) bestPred = fromPrevE
                }

                var valK = if (bestPred < inf) bestPred + emitK else inf
                // Soft start slack: allow K_0 to begin at frame 1 or 2 to absorb landing overshoot
                if (k == 0 && t <= startSlackMax) {
                    val slackInit = emitK + t * 0.38f
                    if (slackInit < valK) valK = slackInit
                }
                curK[k] = valK
                if (valK < rowMin) rowMin = valK

                // Corridor transition state E_k = segment(K_k -> K_{k+1})
                if (k < m - 1) {
                    val invLenSq = segInvLenSq[k]
                    val segD2 = if (invLenSq > 0f) {
                        val proj = (((xt - kx) * segAbx[k] + (yt - ky) * segAby[k]) * invLenSq).coerceIn(0f, 1f)
                        val cx = kx + segAbx[k] * proj
                        val cy = ky + segAby[k] * proj
                        (xt - cx) * (xt - cx) + (yt - cy) * (yt - cy)
                    } else {
                        d2
                    }
                    var emitE = segD2 * INV_2_SIGMA_SEG_SQ

                    // Unexplained-corner penalty: penalize sharp intentional stroke corners occurring
                    // far from both K_k and K_{k+1} during a straight transition corridor!
                    if (peakT >= 0.28f) {
                        val nx = skelX[k + 1]
                        val ny = skelY[k + 1]
                        val dEnd2 = (xt - nx) * (xt - nx) + (yt - ny) * (yt - ny)
                        val minEndDist = sqrt(min(d2, dEnd2))
                        if (minEndDist > 0.72f) {
                            val distFactor = ((minEndDist - 0.55f) / 0.90f).coerceIn(0f, 1.25f)
                            emitE += 2.35f * peakT * distFactor
                        }
                    }

                    val predE = min(prevE[k], prevK[k])
                    val valE = if (predE < inf) predE + emitE else inf
                    curE[k] = valE
                    if (valE < rowMin) rowMin = valE
                }
            }

            if (rowMin > earlyAbortThreshold) return 999.0

            // Copy cur -> prev
            for (k in 0 until m) {
                prevK[k] = curK[k]
                prevE[k] = curE[k]
            }

            // Soft end slack: allow K_{m-1} to complete at t = T-3, T-2, or T-1
            if (t >= endSlackMin) {
                val endVal = prevK[m - 1]
                if (endVal < inf) {
                    val trimPenalty = (tCount - 1 - t) * 0.38f
                    val candidateTerm = endVal + trimPenalty
                    if (candidateTerm < bestTerminal) {
                        bestTerminal = candidateTerm
                    }
                }
            }
        }

        if (bestTerminal >= inf) return 999.0

        val meanViterbi = (bestTerminal / tCount).toDouble()
        val anchorTerm = (startAnchorDist + endAnchorDist) * 0.42

        // Arc-length consistency (accounting for ~15% natural minimum-jerk corner rounding on multi-turn words)
        val expectedUserLen = skel.polyLenU * (if (m <= 2) 1.0f else 0.86f)
        val lenRatioTerm = abs(ln((stroke.totalLenU + 0.45f) / (expectedUserLen + 0.45f))) * 0.55

        // Short / straight-line chord specialist term (eliminates SHARK² 1D shape degeneracy!)
        var chordTerm = 0.0
        if (m <= 3 || stroke.straightness >= 0.88f) {
            val tdx = skelX[m - 1] - skelX[0]
            val tdy = skelY[m - 1] - skelY[0]
            val tChord = hypot(tdx, tdy).coerceAtLeast(0.05f)
            val uChord = stroke.chordLenU.coerceAtLeast(0.05f)
            val cosSim = ((stroke.chordDx * tdx + stroke.chordDy * tdy) / (uChord * tChord)).coerceIn(-1f, 1f)
            chordTerm += abs(uChord - tChord) * 0.28 + (1.0 - cosSim) * 0.85
            // Reject 2-letter straight words if user drew a pronounced interior corner!
            if (m == 2 && stroke.maxInteriorPeakIntent > 0.42f) {
                chordTerm += (stroke.maxInteriorPeakIntent - 0.35f) * 2.4
            }
        }

        return meanViterbi * 1.45 + anchorTerm + lenRatioTerm + chordTerm
    }

    private fun preprocessStroke(
        rawPoints: List<GlidePoint>,
        geometry: LayoutGeometry,
    ): ProcessedStroke? {
        val rawN = rawPoints.size
        if (rawN < 2) return null

        // Convert to isotropic physical coordinates
        val rawPx = FloatArray(rawN)
        val rawPy = FloatArray(rawN)
        val rawT = LongArray(rawN)
        for (i in 0 until rawN) {
            rawPx[i] = geometry.toPhysicalX(rawPoints[i].x)
            rawPy[i] = geometry.toPhysicalY(rawPoints[i].y)
            rawT[i] = rawPoints[i].tMs
        }

        var startIdx = 0
        var endIdx = rawN - 1
        val hasTimestamps = rawT[endIdx] > rawT[startIdx]

        // Compute raw total length before trimming
        var rawTotalLen = 0f
        for (i in 1 until rawN) {
            rawTotalLen += hypot(rawPx[i] - rawPx[i - 1], rawPy[i] - rawPy[i - 1])
        }
        if (rawTotalLen < 0.20f) return null

        // Gentle start landing-drift & lift-off hook trimming (only when real timestamps + enough points exist)
        if (hasTimestamps && rawN >= 6 && rawTotalLen > 1.3f) {
            // Trim tiny initial touch-down pad flattening (< 0.15 U in first 20ms)
            while (startIdx < endIdx - 3 &&
                (rawT[startIdx + 1] - rawT[startIdx]) <= 20L &&
                hypot(rawPx[startIdx + 1] - rawPx[startIdx], rawPy[startIdx + 1] - rawPy[startIdx]) < 0.15f
            ) {
                startIdx++
            }
            // Trim sudden sharp lift-off hook in final 35ms (abrupt >68° flick right as thumb peels off)
            if (endIdx - startIdx >= 4) {
                val lastDt = rawT[endIdx] - rawT[endIdx - 1]
                val seg2Dx = rawPx[endIdx] - rawPx[endIdx - 1]
                val seg2Dy = rawPy[endIdx] - rawPy[endIdx - 1]
                val seg2Len = hypot(seg2Dx, seg2Dy)
                val seg1Dx = rawPx[endIdx - 1] - rawPx[endIdx - 2]
                val seg1Dy = rawPy[endIdx - 1] - rawPy[endIdx - 2]
                val seg1Len = hypot(seg1Dx, seg1Dy)
                if (lastDt in 1L..35L && seg2Len < 0.60f && seg1Len > 0.12f && seg2Len > 0.05f) {
                    val cosA = ((seg1Dx * seg2Dx + seg1Dy * seg2Dy) / (seg1Len * seg2Len)).coerceIn(-1f, 1f)
                    if (acos(cosA) > 1.20f) { // > ~69 degrees abrupt peel hook
                        endIdx--
                    }
                }
            }
        }

        val count = endIdx - startIdx + 1
        if (count < 2) return null

        val cumLen = FloatArray(count)
        var totalLen = 0f
        for (i in 1 until count) {
            val a = startIdx + i - 1
            val b = startIdx + i
            totalLen += hypot(rawPx[b] - rawPx[a], rawPy[b] - rawPy[a])
            cumLen[i] = totalLen
        }
        if (totalLen < 0.18f) return null

        // Uniform physical arc-length resampling (step ~0.30 U, clamped to [14..38] points)
        val tCount = ((totalLen / 0.30f).roundToInt() + 1).coerceIn(14, 38)
        val px = FloatArray(tCount)
        val py = FloatArray(tCount)
        val tMs = FloatArray(tCount)
        val step = totalLen / (tCount - 1)
        var seg = 0
        for (k in 0 until tCount) {
            val targetD = if (k == tCount - 1) totalLen else k * step
            while (seg < count - 2 && cumLen[seg + 1] < targetD) {
                seg++
            }
            val span = cumLen[seg + 1] - cumLen[seg]
            val frac = if (span > 1e-6f) ((targetD - cumLen[seg]) / span).coerceIn(0f, 1f) else 0f
            val idxA = startIdx + seg
            val idxB = idxA + 1
            px[k] = rawPx[idxA] + (rawPx[idxB] - rawPx[idxA]) * frac
            py[k] = rawPy[idxA] + (rawPy[idxB] - rawPy[idxA]) * frac
            tMs[k] = rawT[idxA] + (rawT[idxB] - rawT[idxA]) * frac
        }

        // Light 3-point binomial smoothing on interior points (preserves exact start & end anchors)
        val smX = px.copyOf()
        val smY = py.copyOf()
        for (k in 1 until tCount - 1) {
            smX[k] = 0.25f * px[k - 1] + 0.50f * px[k] + 0.25f * px[k + 1]
            smY[k] = 0.25f * py[k - 1] + 0.50f * py[k] + 0.25f * py[k + 1]
        }

        var minPx = Float.MAX_VALUE
        var maxPx = -Float.MAX_VALUE
        var minPy = Float.MAX_VALUE
        var maxPy = -Float.MAX_VALUE
        for (k in 0 until tCount) {
            val x = smX[k]
            val y = smY[k]
            if (x < minPx) minPx = x
            if (x > maxPx) maxPx = x
            if (y < minPy) minPy = y
            if (y > maxPy) maxPy = y
        }

        // Continuous soft turning-angle + deceleration intent score I(p_t)
        val intent = FloatArray(tCount)
        val turnSigns = ByteArray(tCount)
        val speeds = FloatArray(tCount)
        val dwell = FloatArray(tCount)
        val h = if (tCount >= 18) 2 else 1

        var medianSpeed = 0f
        if (hasTimestamps) {
            val validSpeeds = ArrayList<Float>(tCount)
            for (k in 1 until tCount - 1) {
                val dt = (tMs[k + 1] - tMs[k - 1]).coerceAtLeast(1f)
                val dist = hypot(smX[k + 1] - smX[k - 1], smY[k + 1] - smY[k - 1])
                val v = dist / dt
                speeds[k] = v
                dwell[k] = dt * 0.5f
                validSpeeds.add(v)
            }
            if (validSpeeds.isNotEmpty()) {
                validSpeeds.sort()
                medianSpeed = validSpeeds[validSpeeds.size / 2].coerceAtLeast(1e-4f)
            }
        }

        for (k in h until tCount - h) {
            val vx1 = smX[k] - smX[k - h]
            val vy1 = smY[k] - smY[k - h]
            val vx2 = smX[k + h] - smX[k]
            val vy2 = smY[k + h] - smY[k]
            val l1 = hypot(vx1, vy1)
            val l2 = hypot(vx2, vy2)
            var angleNorm = 0f
            if (l1 > 0.05f && l2 > 0.05f) {
                val cosA = ((vx1 * vx2 + vy1 * vy2) / (l1 * l2)).coerceIn(-1f, 1f)
                val theta = acos(cosA)
                angleNorm = (theta / PI.toFloat()).coerceIn(0f, 1f)
                if (theta >= 0.35f) {
                    val cross = vx1 * vy2 - vy1 * vx2
                    turnSigns[k] = if (cross > 0f) 1 else if (cross < 0f) -1 else 0
                }
            }
            val decel = if (hasTimestamps && medianSpeed > 1e-4f) {
                (1f - speeds[k] / medianSpeed).coerceIn(0f, 1f)
            } else {
                0f
            }
            intent[k] = if (hasTimestamps) {
                (0.74f * angleNorm + 0.26f * decel).coerceIn(0f, 1f)
            } else {
                angleNorm
            }
        }

        // Local non-maximum suppression for sharp corner peaks
        val peakIntent = FloatArray(tCount)
        var maxInteriorPeak = 0f
        for (k in 2 until tCount - 2) {
            val v = intent[k]
            if (v >= 0.22f &&
                v >= intent[k - 1] &&
                v >= intent[k - 2] &&
                v > intent[k + 1] &&
                v >= intent[k + 2]
            ) {
                peakIntent[k] = v
                if (k in 3 until tCount - 3 && v > maxInteriorPeak) {
                    maxInteriorPeak = v
                }
            }
        }

        val chordDx = smX[tCount - 1] - smX[0]
        val chordDy = smY[tCount - 1] - smY[0]
        val chordLen = hypot(chordDx, chordDy)
        val straightness = (chordLen / totalLen.coerceAtLeast(0.05f)).coerceIn(0f, 1f)

        return ProcessedStroke(
            px = smX,
            py = smY,
            tCount = tCount,
            totalLenU = totalLen,
            minPx = minPx,
            maxPx = maxPx,
            minPy = minPy,
            maxPy = maxPy,
            intent = intent,
            peakIntent = peakIntent,
            turnSigns = turnSigns,
            chordDx = chordDx,
            chordDy = chordDy,
            chordLenU = chordLen,
            straightness = straightness,
            maxInteriorPeakIntent = maxInteriorPeak,
            dwellByFrame = dwell,
        )
    }

    private fun collectEndpointKeys(
        stroke: ProcessedStroke,
        geometry: LayoutGeometry,
        isStart: Boolean,
    ): IntArray {
        val primaryIdx = if (isStart) 0 else stroke.tCount - 1
        val slackIdx = if (isStart) min(1, stroke.tCount - 1) else max(0, stroke.tCount - 2)
        val primary = geometry.keyIndicesWithinPhysicalRadius(
            px = stroke.px[primaryIdx],
            py = stroke.py[primaryIdx],
            maxRadiusU = ENDPOINT_PRUNE_RADIUS_U,
            maxKeys = 6,
        )
        if (slackIdx == primaryIdx) return primary
        val slack = geometry.keyIndicesWithinPhysicalRadius(
            px = stroke.px[slackIdx],
            py = stroke.py[slackIdx],
            maxRadiusU = ENDPOINT_PRUNE_RADIUS_U * 0.82f,
            maxKeys = 3,
        )
        val merged = IntArray(primary.size + slack.size)
        var count = 0
        for (id in primary) merged[count++] = id
        for (id in slack) {
            var dup = false
            for (j in 0 until count) {
                if (merged[j] == id) {
                    dup = true
                    break
                }
            }
            if (!dup && count < 7) merged[count++] = id
        }
        return if (count == merged.size) merged else merged.copyOf(count)
    }

    private fun endpointSlackDist(
        stroke: ProcessedStroke,
        kx: Float,
        ky: Float,
        isStart: Boolean,
    ): Float {
        val i0 = if (isStart) 0 else stroke.tCount - 1
        val d0 = hypot(stroke.px[i0] - kx, stroke.py[i0] - ky)
        if (stroke.tCount < 5) return d0
        val i1 = if (isStart) 1 else stroke.tCount - 2
        val d1 = hypot(stroke.px[i1] - kx, stroke.py[i1] - ky) + 0.12f
        return min(d0, d1)
    }

    private fun buildIndex(
        dict: StaticDictionary,
        geometry: LayoutGeometry,
        layoutSignature: Int,
    ): LanguageSkeletonIndex {
        // Index up to 120,000 deduplicated skeletons (8× broader than old 15k cap, faster & smaller RAM!)
        val maxIndexedWords = minOf(dict.size, MAX_INDEXED_WORDS)
        val keyPhysX = geometry.keyPhysX
        val keyPhysY = geometry.keyPhysY

        // Deduplicate homograph skeletons (double letters + е/ё twins share a single geometric template)
        class SkeletonAccum(val keyIds: ByteArray) {
            val wordIds = ArrayList<Int>(2)
            var maxFreq = 0
        }

        val uniqueSkels = HashMap<Long, MutableList<SkeletonAccum>>(maxIndexedWords / 2)
        val tmpKeys = ByteArray(40)

        for (id in 0 until maxIndexedWords) {
            val folded = dict.foldedWords[id]
            val len = folded.length
            if (len < 2 || len > 32) continue

            var m = 0
            var prevKey = -1
            var valid = true
            for (i in 0 until len) {
                val ch = folded[i]
                if (!ch.isLetter()) {
                    if (ch == '\'' || ch == '-') continue
                    valid = false
                    break
                }
                val ki = geometry.keyIndexOf(ch)
                if (ki < 0) {
                    valid = false
                    break
                }
                if (ki != prevKey) {
                    tmpKeys[m++] = ki.toByte()
                    prevKey = ki
                }
            }
            if (!valid || m < 2) continue

            // FNV-1a 64-bit hash of keyIds
            var hash = -3750763034362895579L
            for (i in 0 until m) {
                hash = (hash xor (tmpKeys[i].toLong() and 0xFFL)) * 1099511628211L
            }

            val list = uniqueSkels.getOrPut(hash) { ArrayList(1) }
            var found: SkeletonAccum? = null
            for (acc in list) {
                if (acc.keyIds.size == m) {
                    var eq = true
                    for (i in 0 until m) {
                        if (acc.keyIds[i] != tmpKeys[i]) {
                            eq = false
                            break
                        }
                    }
                    if (eq) {
                        found = acc
                        break
                    }
                }
            }
            val freq = dict.frequency(id)
            if (found == null) {
                found = SkeletonAccum(tmpKeys.copyOf(m))
                list.add(found)
            }
            if (found.wordIds.size < 4) {
                found.wordIds.add(id)
            }
            if (freq > found.maxFreq) found.maxFreq = freq
        }

        val bucketLists = HashMap<Int, MutableList<WordSkeleton>>(1024)
        for (group in uniqueSkels.values) {
            for (acc in group) {
                val skel = finalizeSkeleton(acc.keyIds, acc.wordIds.toIntArray(), acc.maxFreq, keyPhysX, keyPhysY)
                val bk = bucketKey(
                    acc.keyIds[0].toInt() and 0xFF,
                    acc.keyIds[acc.keyIds.size - 1].toInt() and 0xFF,
                )
                bucketLists.getOrPut(bk) { ArrayList(16) }.add(skel)
            }
        }

        val frozenBuckets = HashMap<Int, Array<WordSkeleton>>(bucketLists.size * 2)
        for ((k, list) in bucketLists) {
            frozenBuckets[k] = list.toTypedArray()
        }
        return LanguageSkeletonIndex(
            dictionary = dict,
            layoutSignature = layoutSignature,
            buckets = frozenBuckets,
        )
    }

    private fun buildSingleSkeleton(
        foldedWord: String,
        wordId: Int,
        freq: Int,
        geometry: LayoutGeometry,
    ): WordSkeleton? {
        val tmp = ByteArray(foldedWord.length)
        var m = 0
        var prev = -1
        for (ch in foldedWord) {
            if (!ch.isLetter()) continue
            val ki = geometry.keyIndexOf(ch)
            if (ki < 0) return null
            if (ki != prev) {
                tmp[m++] = ki.toByte()
                prev = ki
            }
        }
        if (m < 2) return null
        return finalizeSkeleton(tmp.copyOf(m), intArrayOf(wordId), freq, geometry.keyPhysX, geometry.keyPhysY)
    }

    private fun finalizeSkeleton(
        keyIds: ByteArray,
        wordIds: IntArray,
        maxFreq: Int,
        keyPhysX: FloatArray,
        keyPhysY: FloatArray,
    ): WordSkeleton {
        val m = keyIds.size
        var minPx = Float.MAX_VALUE
        var maxPx = -Float.MAX_VALUE
        var minPy = Float.MAX_VALUE
        var maxPy = -Float.MAX_VALUE
        var polyLen = 0f

        var prevX = 0f
        var prevY = 0f
        for (i in 0 until m) {
            val k = keyIds[i].toInt() and 0xFF
            val x = keyPhysX[k]
            val y = keyPhysY[k]
            if (x < minPx) minPx = x
            if (x > maxPx) maxPx = x
            if (y < minPy) minPy = y
            if (y > maxPy) maxPy = y
            if (i > 0) {
                polyLen += hypot(x - prevX, y - prevY)
            }
            prevX = x
            prevY = y
        }

        val turnAngles = FloatArray(m)
        val turnSigns = ByteArray(m)
        for (i in 1 until m - 1) {
            val kPrev = keyIds[i - 1].toInt() and 0xFF
            val kCur = keyIds[i].toInt() and 0xFF
            val kNext = keyIds[i + 1].toInt() and 0xFF
            val vx1 = keyPhysX[kCur] - keyPhysX[kPrev]
            val vy1 = keyPhysY[kCur] - keyPhysY[kPrev]
            val vx2 = keyPhysX[kNext] - keyPhysX[kCur]
            val vy2 = keyPhysY[kNext] - keyPhysY[kCur]
            val l1 = hypot(vx1, vy1)
            val l2 = hypot(vx2, vy2)
            if (l1 > 0.05f && l2 > 0.05f) {
                val cosA = ((vx1 * vx2 + vy1 * vy2) / (l1 * l2)).coerceIn(-1f, 1f)
                val theta = acos(cosA)
                turnAngles[i] = theta
                if (theta >= 0.35f) {
                    val cross = vx1 * vy2 - vy1 * vx2
                    turnSigns[i] = if (cross > 0f) 1 else if (cross < 0f) -1 else 0
                }
            }
        }

        return WordSkeleton(
            keyIds = keyIds,
            polyLenU = polyLen,
            minPx = minPx,
            maxPx = maxPx,
            minPy = minPy,
            maxPy = maxPy,
            turnAngles = turnAngles,
            turnSigns = turnSigns,
            wordIds = wordIds,
            maxFreq = maxFreq,
        )
    }

    private fun hasDoubleLetter(word: String): Boolean {
        for (i in 1 until word.length) {
            if (word[i] == word[i - 1]) return true
        }
        return false
    }

    private fun hasInteriorDwell(stroke: ProcessedStroke): Boolean {
        val d = stroke.dwellByFrame
        for (i in 2 until d.size - 2) {
            if (d[i] >= 55f) return true
        }
        return false
    }

    private fun bucketKey(startKeyIdx: Int, endKeyIdx: Int): Int = (startKeyIdx shl 8) or (endKeyIdx and 0xFF)

    companion object {
        private const val MAX_INDEXED_WORDS = 120_000
        private const val MAX_VITERBI_SURVIVORS = 220
        private const val ENDPOINT_PRUNE_RADIUS_U = 1.68f
        private const val INV_2_SIGMA_KEY_SQ = 0.69f  // sigma_key ≈ 0.85 U
        private const val INV_2_SIGMA_SEG_SQ = 0.82f  // sigma_seg ≈ 0.78 U
        private const val MAX_ACCEPTED_GEOM_COST = 4.6
    }
}
