package dev.klavia.engine.suggest

import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.engine.dict.DictionaryRepository
import dev.klavia.engine.dict.StaticDictionary
import dev.klavia.engine.dict.SuggestionCandidate
import dev.klavia.engine.dict.SuggestionEngine
import dev.klavia.engine.dict.SuggestionResult
import dev.klavia.engine.dict.TypedTouchPoint
import dev.klavia.engine.dict.UserDictionarySource
import dev.klavia.engine.geometry.LayoutGeometry
import kotlin.math.abs
import kotlin.math.min

/**
 * AOSP LatinIME-inspired pure-Kotlin spatial + bigram + missed-space T9 engine:
 * - True 2D finger touch-coordinate (x, y) proximity weighting (distinguishes edge slips from center taps)
 * - Zero-allocation CSR bigram context scoring (40,000+ RU/EN bigrams)
 * - Missed-space word splitting ("приветкак" -> "привет как", "чтоты" -> "что ты", "howare" -> "how are")
 * - Slang, abbreviation, laughter, and stretched-letter protection so live chat is never mangled
 */
class KlaviaSuggestionEngine(
    private val dictionaryRepository: DictionaryRepository,
    private val userDictionary: UserDictionarySource,
) : SuggestionEngine {

    override fun suggest(
        composing: String,
        previousWord: String?,
        language: KeyboardLanguage,
        allowUserHistory: Boolean,
        hideOffensive: Boolean,
        maxResults: Int,
        touchPoints: List<TypedTouchPoint?>,
    ): SuggestionResult {
        val dict = dictionaryRepository.dictionaryFor(language)
            ?: return SuggestionResult(emptyList(), shouldAutoCorrect = false)

        if (composing.isBlank()) {
            return suggestNextWords(dict, previousWord, language, allowUserHistory, hideOffensive, maxResults)
        }

        val geometry = dictionaryRepository.geometryFor(language)
        val lower = composing.lowercase()
        val folded = StaticDictionary.foldText(lower)

        val bigramWeights = buildBigramBonusMap(dict, previousWord, language, allowUserHistory)
        val userExact = if (allowUserHistory) userDictionary.lookupExact(lower, language) else null

        val exactStaticId = dict.exactId(lower)
        val isExactKnown = exactStaticId >= 0 || userExact != null

        // Gather candidate word IDs from static dictionary
        val candidateIds = LinkedHashSet<Int>(64)

        // 1. Folded exact matches (handles е <-> ё directly)
        for (id in dict.foldedIds(folded)) candidateIds.add(id)

        // 1b. Context-seeded candidates from previousWord's outgoing bigrams matching current prefix
        if (!previousWord.isNullOrBlank()) {
            dict.forEachBigramAfter(previousWord) { nextId, _ ->
                if (dict.foldedWords[nextId].startsWith(folded)) {
                    candidateIds.add(nextId)
                }
            }
        }

        // 2. Prefix completions (tap-to-complete suggestions; NEVER auto-corrected on Space!)
        for (id in dict.prefixMatches(folded, maxCandidates = 20)) candidateIds.add(id)

        // 3. SymSpell delete-1 typo retrieval
        if (folded.length >= 2) {
            // 3a. Query itself is a delete-1 of a longer word (missing letter, e.g., helo -> hello)
            for (id in dict.delete1Matches(folded)) candidateIds.add(id)

            // 3b. Delete-1 of query matches exact word (extra letter, e.g., оптимизщированно -> оптимизированно)
            //     or another word's delete-1 (1-letter substitution, e.g., днлай -> делай, иы -> ты)
            val sb = StringBuilder(folded.length - 1)
            for (skip in folded.indices) {
                sb.setLength(0)
                sb.append(folded, 0, skip)
                sb.append(folded, skip + 1, folded.length)
                val del = sb.toString()
                for (id in dict.foldedIds(del)) candidateIds.add(id)
                for (id in dict.delete1Matches(del)) candidateIds.add(id)
            }

            // 3c. Adjacent transpositions (teh -> the, сегодян -> сегодня, ot -> to)
            val chars = folded.toCharArray()
            for (i in 0 until chars.size - 1) {
                if (chars[i] == chars[i + 1]) continue
                val tmp = chars[i]
                chars[i] = chars[i + 1]
                chars[i + 1] = tmp
                val swapped = String(chars)
                for (id in dict.foldedIds(swapped)) candidateIds.add(id)
                if (folded.length >= 4) {
                    for (id in dict.delete1Matches(swapped).take(4)) candidateIds.add(id)
                }
                chars[i + 1] = chars[i]
                chars[i] = tmp
            }
        }

        // Align touch points safely to folded length
        val alignedTouches = if (touchPoints.size == folded.length) touchPoints else emptyList()

        // Score static candidates
        val scored = HashMap<String, ScoredEntry>(candidateIds.size + 12)
        for (id in candidateIds) {
            if (hideOffensive && dict.isOffensive(id)) continue
            val word = dict.words[id]
            val wordFolded = dict.foldedWords[id]
            val freq = dict.frequency(id)
            val bigramBoost = bigramWeights[dict.lowerWords[id]] ?: 0.0

            val distanceInfo = computeDistance(
                queryFolded = folded,
                targetFolded = wordFolded,
                targetLower = dict.lowerWords[id],
                queryLower = lower,
                geometry = geometry,
                touchPoints = alignedTouches,
            )
            if (distanceInfo.editCost > 1.85 && !distanceInfo.isPrefixCompletion) continue

            val freqScore = freq.toDouble() / 20.0
            val exactBonus = when {
                dict.lowerWords[id] == lower -> 5.2
                wordFolded == folded -> 4.6 // е/ё match (e.g. елка -> ёлка)
                else -> 0.0
            }

            val total = if (distanceInfo.isPrefixCompletion) {
                val extraChars = wordFolded.length - folded.length
                val prefixPenalty = when {
                    isExactKnown -> 0.30 + extraChars * 0.28
                    folded.length <= 3 -> 1.35 + extraChars * 0.85
                    else -> 0.35 + extraChars * 0.42
                }
                freqScore + bigramBoost - prefixPenalty
            } else {
                val shortLenPenalty = if (folded.length == 2 && wordFolded.length != 2) 1.8 else 0.0
                freqScore + bigramBoost + exactBonus - distanceInfo.editCost * 3.6 - shortLenPenalty
            }

            val cased = applyCasing(word, composing)
            val key = cased.lowercase()
            val prev = scored[key]
            if (prev == null || total > prev.score) {
                scored[key] = ScoredEntry(
                    word = cased,
                    score = total,
                    editCost = distanceInfo.editCost,
                    frequency = freq,
                    isPrefixCompletion = distanceInfo.isPrefixCompletion,
                    isExactOrYo = (wordFolded == folded),
                    isSpaceSplit = false,
                )
            }
        }

        // 4. AOSP-style missed-space splitting ("приветкак" -> "привет как", "чтоты" -> "что ты", "howare" -> "how are")
        val protectedToken = isProtectedExpressiveOrAbbrev(composing)
        if (!isExactKnown && !protectedToken && folded.length >= 4) {
            findBestSpaceSplit(dict, folded, composing, hideOffensive, bigramWeights)?.let { split ->
                val key = split.word.lowercase()
                val prev = scored[key]
                if (prev == null || split.score > prev.score) {
                    scored[key] = split
                }
            }
        }

        // Merge personal dictionary candidates ONLY when allowUserHistory == true
        if (allowUserHistory) {
            val userMatches = userDictionary.lookupPrefix(lower, language, limit = 8)
            for (u in userMatches) {
                val cased = applyCasing(u.word, composing)
                val extra = (u.word.length - lower.length).coerceAtLeast(0)
                val isExact = u.word.equals(lower, ignoreCase = true)
                val score = (u.frequency.coerceIn(1, 255).toDouble() / 20.0) + 1.4 - extra * 0.35 +
                    (if (isExact) 5.2 else 0.0) +
                    (bigramWeights[u.word.lowercase()] ?: 0.0)
                val key = cased.lowercase()
                val prev = scored[key]
                if (prev == null || score > prev.score) {
                    scored[key] = ScoredEntry(
                        word = cased,
                        score = score,
                        editCost = 0.0,
                        frequency = u.frequency.coerceIn(1, 255),
                        isPrefixCompletion = extra > 0,
                        isExactOrYo = isExact,
                        isSpaceSplit = false,
                    )
                }
            }
        }

        val ranked = scored.values.sortedByDescending { it.score }
        val top = ranked.firstOrNull()
        val runnerUp = ranked.firstOrNull { candidate ->
            top != null &&
                !candidate.word.equals(top.word, ignoreCase = true) &&
                !candidate.word.equals(composing, ignoreCase = true) &&
                !candidate.isPrefixCompletion
        }

        // Standalone English lowercase "i" -> "I" auto-capitalization
        val isEnglishStandaloneI = language == KeyboardLanguage.EN &&
            composing == "i" &&
            top != null &&
            top.word == "I"

        // Margin guard: for borderline typos (editCost > 0.72), don't auto-hijack if runner-up is nearly tied
        val hasClearConfidenceMargin = top != null && (
            top.isExactOrYo ||
                top.isSpaceSplit ||
                top.editCost <= 0.72 ||
                runnerUp == null ||
                (top.score - runnerUp.score) >= 0.65 ||
                top.frequency >= 165
            )

        val firstCharBlocked = top != null &&
            !top.isSpaceSplit &&
            folded.length >= 4 &&
            top.word.length >= 4 &&
            !top.isExactOrYo &&
            run {
                val tf = StaticDictionary.foldText(top.word.lowercase())
                val firstDiffers = tf[0] != folded[0]
                val isFirstSwap = tf[0] == folded[1] && tf[1] == folded[0]
                val tp0 = alignedTouches.getOrNull(0)
                val firstDist = if (tp0 != null) {
                    geometry.touchDistanceToKey(tp0, tf[0])
                } else {
                    geometry.physicalKeyDistance(folded[0], tf[0])
                }
                firstDiffers && !isFirstSwap && firstDist > 1.25f
            }

        val shouldAutoCorrect = isEnglishStandaloneI || (
            top != null &&
                composing.length >= 2 &&
                !isExactKnown &&
                !protectedToken &&
                !firstCharBlocked &&
                hasClearConfidenceMargin &&
                !top.isPrefixCompletion &&
                !top.word.equals(composing, ignoreCase = true) &&
                when {
                    top.isExactOrYo -> true
                    top.isSpaceSplit -> top.editCost <= 0.80
                    composing.length == 2 ->
                        top.word.length == 2 && top.editCost <= 0.56 && top.frequency >= 180
                    composing.length == 3 ->
                        abs(top.word.length - 3) <= 1 && top.editCost <= 0.72 && top.frequency >= 145
                    composing.length <= 5 ->
                        abs(top.word.length - composing.length) <= 1 && top.editCost <= 0.88 && top.frequency >= 115
                    else ->
                        abs(top.word.length - composing.length) <= 1 && top.editCost <= 1.05 && top.frequency >= 80
                }
            )

        val finalList = ArrayList<SuggestionCandidate>(maxResults)
        if (top != null) {
            finalList += SuggestionCandidate(
                word = top.word,
                score = top.score,
                isVerbatim = top.word == composing || (!isEnglishStandaloneI && top.word.equals(composing, ignoreCase = true)),
                isAutoCorrectTarget = shouldAutoCorrect,
            )
        }

        val topDiffers = top == null ||
            !top.word.equals(composing, ignoreCase = true) ||
            (isEnglishStandaloneI && top.word != composing)
        if (topDiffers && finalList.size < maxResults) {
            finalList += SuggestionCandidate(
                word = composing,
                score = (top?.score ?: 0.0) - 0.1,
                isVerbatim = true,
                isAutoCorrectTarget = false,
            )
        }

        for (entry in ranked) {
            if (finalList.size >= maxResults) break
            if (finalList.none { it.word.equals(entry.word, ignoreCase = true) }) {
                finalList += SuggestionCandidate(
                    word = entry.word,
                    score = entry.score,
                    isVerbatim = entry.word.equals(composing, ignoreCase = true),
                    isAutoCorrectTarget = false,
                )
            }
        }

        return SuggestionResult(candidates = finalList, shouldAutoCorrect = shouldAutoCorrect)
    }

    private fun findBestSpaceSplit(
        dict: StaticDictionary,
        folded: String,
        composing: String,
        hideOffensive: Boolean,
        prevBigramWeights: Map<String, Double>,
    ): ScoredEntry? {
        var best: ScoredEntry? = null

        // Direct missed-space split: left + right
        for (k in 1 until folded.length) {
            val leftStr = folded.substring(0, k)
            val rightStr = folded.substring(k)
            val leftId = dict.exactId(leftStr).takeIf { it >= 0 } ?: dict.foldedIds(leftStr).firstOrNull() ?: continue
            val rightId = dict.exactId(rightStr).takeIf { it >= 0 } ?: dict.foldedIds(rightStr).firstOrNull() ?: continue
            if (hideOffensive && (dict.isOffensive(leftId) || dict.isOffensive(rightId))) continue

            val leftFreq = dict.frequency(leftId)
            val rightFreq = dict.frequency(rightId)
            val bigramWt = dict.bigramWeight(leftId, rightId)

            // Guard 1-letter halves strictly so random unknown words don't split into junk
            if (leftStr.length == 1 && (leftFreq < 195 || rightStr.length < 2)) continue
            if (rightStr.length == 1 && (rightFreq < 195 || bigramWt < 140)) continue

            val minFreq = minOf(leftFreq, rightFreq)
            if (minFreq < 155) continue
            if (leftStr.length == 2 && rightStr.length == 2 && bigramWt < 120 && minFreq < 195) continue

            val prevBoost = prevBigramWeights[dict.lowerWords[leftId]] ?: 0.0
            val pairBoost = (bigramWt / 255.0) * 4.2
            val score = ((leftFreq + rightFreq) / 40.0) + pairBoost + prevBoost - 2.15
            val editCost = if (bigramWt >= 120) 0.55 else 0.78
            val candidateText = applyCasing("${dict.words[leftId]} ${dict.words[rightId]}", composing)

            if (best == null || score > best.score) {
                best = ScoredEntry(
                    word = candidateText,
                    score = score,
                    editCost = editCost,
                    frequency = minFreq,
                    isPrefixCompletion = false,
                    isExactOrYo = false,
                    isSpaceSplit = true,
                )
            }
        }

        // Bottom-row accidental key instead of Space (e.g. "приветмкак" or "howbare")
        if (folded.length >= 6) {
            for (k in 2..(folded.length - 3)) {
                if (folded[k] !in SPACE_ROW_NEIGHBORS) continue
                val leftStr = folded.substring(0, k)
                val rightStr = folded.substring(k + 1)
                val leftId = dict.exactId(leftStr).takeIf { it >= 0 } ?: dict.foldedIds(leftStr).firstOrNull() ?: continue
                val rightId = dict.exactId(rightStr).takeIf { it >= 0 } ?: dict.foldedIds(rightStr).firstOrNull() ?: continue
                if (hideOffensive && (dict.isOffensive(leftId) || dict.isOffensive(rightId))) continue

                val leftFreq = dict.frequency(leftId)
                val rightFreq = dict.frequency(rightId)
                val bigramWt = dict.bigramWeight(leftId, rightId)
                val minFreq = minOf(leftFreq, rightFreq)
                if (minFreq < 175 || bigramWt < 115) continue

                val prevBoost = prevBigramWeights[dict.lowerWords[leftId]] ?: 0.0
                val score = ((leftFreq + rightFreq) / 40.0) + (bigramWt / 255.0) * 4.0 + prevBoost - 2.65
                val candidateText = applyCasing("${dict.words[leftId]} ${dict.words[rightId]}", composing)

                if (best == null || score > best.score) {
                    best = ScoredEntry(
                        word = candidateText,
                        score = score,
                        editCost = 0.72,
                        frequency = minFreq,
                        isPrefixCompletion = false,
                        isExactOrYo = false,
                        isSpaceSplit = true,
                    )
                }
            }
        }

        return best
    }

    private fun suggestNextWords(
        dict: StaticDictionary,
        previousWord: String?,
        language: KeyboardLanguage,
        allowUserHistory: Boolean,
        hideOffensive: Boolean,
        maxResults: Int,
    ): SuggestionResult {
        if (previousWord.isNullOrBlank()) {
            return SuggestionResult(candidates = emptyList(), shouldAutoCorrect = false)
        }

        val list = ArrayList<SuggestionCandidate>(maxResults)
        val seen = HashSet<String>()

        if (allowUserHistory) {
            for (w in userDictionary.nextWords(previousWord, language, limit = maxResults)) {
                if (seen.add(w.lowercase())) {
                    list += SuggestionCandidate(word = w, score = 10.0)
                }
            }
        }
        dict.forEachBigramAfter(previousWord) { nextWordId, weight ->
            if (list.size < maxResults && !(hideOffensive && dict.isOffensive(nextWordId))) {
                val w = dict.words[nextWordId]
                if (seen.add(w.lowercase())) {
                    list += SuggestionCandidate(word = w, score = weight / 25.0)
                }
            }
        }

        return SuggestionResult(candidates = list.take(maxResults), shouldAutoCorrect = false)
    }

    private fun buildBigramBonusMap(
        dict: StaticDictionary,
        previousWord: String?,
        language: KeyboardLanguage,
        allowUserHistory: Boolean,
    ): Map<String, Double> {
        if (previousWord.isNullOrBlank()) return emptyMap()
        val map = HashMap<String, Double>(8)
        dict.forEachBigramAfter(previousWord) { nextWordId, weight ->
            map[dict.lowerWords[nextWordId]] = (weight / 255.0) * 3.8
        }
        if (allowUserHistory) {
            userDictionary.nextWords(previousWord, language, limit = 6).forEachIndexed { idx, w ->
                map[w.lowercase()] = maxOf(map[w.lowercase()] ?: 0.0, 4.2 - idx * 0.4)
            }
        }
        return map
    }

    private data class DistanceInfo(
        val editCost: Double,
        val isPrefixCompletion: Boolean,
    )

    private fun computeDistance(
        queryFolded: String,
        targetFolded: String,
        targetLower: String,
        queryLower: String,
        geometry: LayoutGeometry,
        touchPoints: List<TypedTouchPoint?>,
    ): DistanceInfo {
        if (queryLower == targetLower) return DistanceInfo(0.0, isPrefixCompletion = false)
        if (queryFolded == targetFolded) return DistanceInfo(0.05, isPrefixCompletion = false)
        if (targetFolded.startsWith(queryFolded) && targetFolded.length > queryFolded.length) {
            return DistanceInfo(0.0, isPrefixCompletion = true)
        }
        if (abs(queryFolded.length - targetFolded.length) > 2) {
            return DistanceInfo(3.0, isPrefixCompletion = false)
        }

        val dist = weightedDamerauLevenshtein(queryFolded, targetFolded, geometry, touchPoints)
        return DistanceInfo(dist, isPrefixCompletion = false)
    }

    private fun weightedDamerauLevenshtein(
        a: String,
        b: String,
        geometry: LayoutGeometry,
        touchPoints: List<TypedTouchPoint?>,
    ): Double {
        val m = a.length
        val n = b.length
        val dp = Array(m + 1) { DoubleArray(n + 1) }
        for (i in 0..m) dp[i][0] = i.toDouble()
        for (j in 0..n) dp[0][j] = j.toDouble()

        for (i in 1..m) {
            val ca = a[i - 1]
            val touchPt = touchPoints.getOrNull(i - 1)
            for (j in 1..n) {
                val cb = b[j - 1]
                val subCost = when {
                    ca == cb -> 0.0
                    touchPt != null -> {
                        // True 2D finger touch spatial model (AOSP ProximityInfo style)
                        val dTarget = geometry.touchDistanceToKey(touchPt, cb)
                        val dTyped = geometry.touchDistanceToKey(touchPt, ca)
                        val excess = (dTarget - dTyped).coerceAtLeast(0f)
                        when {
                            dTarget <= 0.68f || excess <= 0.20f -> 0.18 // Finger landed right on border toward target
                            dTarget <= 0.92f -> 0.30                     // Clear thumb lean toward target key
                            dTarget <= 1.25f -> 0.44                     // Same-row neighbor from center tap
                            dTarget <= 1.75f -> 0.80                     // Vertical jump on tall keys (щ<->д)
                            dTarget <= 2.15f -> 0.98                     // Diagonal jump
                            else -> 1.38                                 // Far key
                        }
                    }
                    else -> {
                        val keyDist = geometry.physicalKeyDistance(ca, cb)
                        when {
                            keyDist <= 1.25f -> 0.40 // Same-row horizontal neighbor (и<->т, в<->ы, g<->h)
                            keyDist <= 1.75f -> 0.78 // Direct vertical neighbor on tall phone keys (щ<->д)
                            keyDist <= 2.15f -> 0.96 // Diagonal neighbor
                            else -> 1.35             // Distant key substitution
                        }
                    }
                }
                val delCost = if (i > 1 && ca == a[i - 2]) 0.42 else 0.95
                val insCost = if (j > 1 && cb == b[j - 2]) 0.42 else 0.95
                var best = min(
                    min(dp[i - 1][j] + delCost, dp[i][j - 1] + insCost),
                    dp[i - 1][j - 1] + subCost,
                )
                if (i > 1 && j > 1 && ca == b[j - 2] && a[i - 2] == cb) {
                    best = min(best, dp[i - 2][j - 2] + 0.52) // Adjacent transposition (teh->the)
                }
                dp[i][j] = best
            }
        }
        return dp[m][n]
    }

    private fun isProtectedExpressiveOrAbbrev(word: String): Boolean {
        if (word.length in 2..5 && word.all { it.isLetter() && it.isUpperCase() }) return true
        val lower = word.lowercase()
        var hasLatin = false
        var hasCyrillic = false
        var runCount = 1
        for (i in lower.indices) {
            val c = lower[i]
            if (c.isDigit() || c == '_') return true
            if (c in 'a'..'z') hasLatin = true
            if (c in 'а'..'я' || c == 'ё') hasCyrillic = true
            if (i > 0) {
                if (c == lower[i - 1]) {
                    runCount++
                    if (runCount >= 3) return true
                } else {
                    runCount = 1
                }
            }
        }
        if (hasLatin && hasCyrillic) return true
        if (lower.length >= 4) {
            val ruLaughChars = lower.all { it in "ахеип" } && lower.count { it == 'х' } >= 2
            val enLaughChars = lower.all { it in "haeiou" } && lower.count { it == 'h' } >= 2
            if (ruLaughChars || enLaughChars) return true
        }
        return false
    }

    private fun applyCasing(candidate: String, typed: String): String {
        if (typed.isEmpty() || candidate.isEmpty()) return candidate
        if (typed.length >= 2 && typed.all { !it.isLetter() || it.isUpperCase() }) {
            return candidate.uppercase()
        }
        if (typed[0].isUpperCase()) {
            return candidate.replaceFirstChar { it.uppercaseChar() }
        }
        return candidate
    }

    private data class ScoredEntry(
        val word: String,
        val score: Double,
        val editCost: Double,
        val frequency: Int,
        val isPrefixCompletion: Boolean,
        val isExactOrYo: Boolean,
        val isSpaceSplit: Boolean,
    )

    companion object {
        // Keys situated directly above the spacebar on ЙЦУКЕН & QWERTY
        private val SPACE_ROW_NEIGHBORS = setOf('с', 'м', 'и', 'т', 'ь', 'б', 'c', 'v', 'b', 'n', 'm')
    }
}
