package dev.klavia.engine.suggest

import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.engine.dict.DictionaryRepository
import dev.klavia.engine.dict.StaticDictionary
import dev.klavia.engine.dict.SuggestionCandidate
import dev.klavia.engine.dict.SuggestionEngine
import dev.klavia.engine.dict.SuggestionResult
import dev.klavia.engine.dict.UserDictionarySource
import dev.klavia.engine.geometry.LayoutGeometry
import kotlin.math.abs
import kotlin.math.min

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

        // 2. Prefix completions (tap-to-complete suggestions; NEVER auto-corrected on Space!)
        for (id in dict.prefixMatches(folded, maxCandidates = 20)) candidateIds.add(id)

        // 3. SymSpell delete-1 typo retrieval
        if (folded.length >= 2) {
            // 3a. Query itself is a delete-1 of a longer word (missing letter, e.g., helo -> hello)
            for (id in dict.delete1Matches(folded)) candidateIds.add(id)

            // 3b. Delete-1 of query matches exact word (extra letter) or another word's delete-1 (substitution)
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

        // Score static candidates
        val scored = HashMap<String, ScoredEntry>(candidateIds.size + 8)
        for (id in candidateIds) {
            if (hideOffensive && dict.isOffensive(id)) continue
            val word = dict.words[id]
            val wordFolded = dict.foldedWords[id]
            val freq = dict.frequency(id)
            val bigramBoost = bigramWeights[dict.lowerWords[id]] ?: 0.0

            val distanceInfo = computeDistance(folded, wordFolded, dict.lowerWords[id], lower, geometry)
            if (distanceInfo.editCost > 1.85 && !distanceInfo.isPrefixCompletion) continue

            // AOSP frequencies (1..255) are log-scaled -> linear divide yields balanced log-odds score
            val freqScore = freq.toDouble() / 20.0
            val exactBonus = when {
                dict.lowerWords[id] == lower -> 5.2
                wordFolded == folded -> 4.6 // е/ё match (e.g. елка -> ёлка)
                else -> 0.0
            }

            val total = if (distanceInfo.isPrefixCompletion) {
                val extraChars = wordFolded.length - folded.length
                val prefixPenalty = when {
                    isExactKnown -> 0.30 + extraChars * 0.28 // User typed a valid word: offer natural completions (про -> просто)
                    folded.length <= 3 -> 1.35 + extraChars * 0.85 // Unknown short input: close typos (тв -> ты) beat long prefixes (творчество)
                    else -> 0.35 + extraChars * 0.42
                }
                freqScore + bigramBoost - prefixPenalty
            } else {
                // Penalize length mismatch on very short 2-char inputs so "иы"/"тв" prefer 2-char "ты"/"мы"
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
                )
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
                    )
                }
            }
        }

        val ranked = scored.values.sortedByDescending { it.score }
        val top = ranked.firstOrNull()

        // Strict, physically-grounded autocorrect policy:
        // 1. NEVER autocorrect an already-valid word (incl. modern RU/EN slang & abbreviations).
        // 2. NEVER autocorrect a prefix completion (e.g. "тв" -> "творчество", "ив" -> "иван").
        // 3. NEVER autocorrect intentional chat patterns: stretched letters ("даааа"), laughter ("ахахах"),
        //    short ALL-CAPS acronyms ("API", "США"), or mixed-script / alphanumeric tokens.
        // 4. For 2-char unknown typos ("иы", "тв"), ONLY auto-correct same-row horizontal slips or transpositions
        //    (physical cost <= 0.56) into top everyday words (freq >= 180) — vertical jumps like щ<->д are blocked!
        val protectedToken = isProtectedExpressiveOrAbbrev(composing)
        val firstCharBlocked = top != null &&
            folded.length >= 4 &&
            top.word.length >= 4 &&
            !top.isExactOrYo &&
            run {
                val tf = StaticDictionary.foldText(top.word.lowercase())
                val firstDiffers = tf[0] != folded[0]
                val isFirstSwap = tf[0] == folded[1] && tf[1] == folded[0]
                firstDiffers && !isFirstSwap && geometry.physicalKeyDistance(folded[0], tf[0]) > 1.25f
            }

        val shouldAutoCorrect = top != null &&
            composing.length >= 2 &&
            !isExactKnown &&
            !protectedToken &&
            !firstCharBlocked &&
            !top.isPrefixCompletion &&
            !top.word.equals(composing, ignoreCase = true) &&
            when {
                top.isExactOrYo -> true // e.g. елка -> ёлка when exact form is absent
                composing.length == 2 ->
                    top.word.length == 2 && top.editCost <= 0.56 && top.frequency >= 180
                composing.length == 3 ->
                    abs(top.word.length - 3) <= 1 && top.editCost <= 0.72 && top.frequency >= 145
                composing.length <= 5 ->
                    abs(top.word.length - composing.length) <= 1 && top.editCost <= 0.88 && top.frequency >= 115
                else ->
                    abs(top.word.length - composing.length) <= 1 && top.editCost <= 1.05 && top.frequency >= 80
            }

        val finalList = ArrayList<SuggestionCandidate>(maxResults)
        if (top != null) {
            finalList += SuggestionCandidate(
                word = top.word,
                score = top.score,
                isVerbatim = top.word.equals(composing, ignoreCase = true),
                isAutoCorrectTarget = shouldAutoCorrect,
            )
        }

        // Always keep user's exact verbatim input selectable when top suggestion differs
        val topDiffers = top == null || !top.word.equals(composing, ignoreCase = true)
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
        for (edge in dict.bigramsAfter(previousWord)) {
            if (list.size >= maxResults) break
            if (hideOffensive && dict.isOffensive(edge.nextWordId)) continue
            val w = dict.words[edge.nextWordId]
            if (seen.add(w.lowercase())) {
                list += SuggestionCandidate(word = w, score = edge.weight / 25.0)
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
        val map = HashMap<String, Double>()
        for (edge in dict.bigramsAfter(previousWord)) {
            map[dict.lowerWords[edge.nextWordId]] = (edge.weight / 255.0) * 3.5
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
    ): DistanceInfo {
        if (queryLower == targetLower) return DistanceInfo(0.0, isPrefixCompletion = false)
        if (queryFolded == targetFolded) return DistanceInfo(0.05, isPrefixCompletion = false)
        if (targetFolded.startsWith(queryFolded) && targetFolded.length > queryFolded.length) {
            return DistanceInfo(0.0, isPrefixCompletion = true)
        }
        if (abs(queryFolded.length - targetFolded.length) > 2) {
            return DistanceInfo(3.0, isPrefixCompletion = false)
        }

        val dist = weightedDamerauLevenshtein(queryFolded, targetFolded, geometry)
        return DistanceInfo(dist, isPrefixCompletion = false)
    }

    private fun weightedDamerauLevenshtein(a: String, b: String, geometry: LayoutGeometry): Double {
        val m = a.length
        val n = b.length
        val dp = Array(m + 1) { DoubleArray(n + 1) }
        for (i in 0..m) dp[i][0] = i.toDouble()
        for (j in 0..n) dp[0][j] = j.toDouble()

        for (i in 1..m) {
            val ca = a[i - 1]
            for (j in 1..n) {
                val cb = b[j - 1]
                val subCost = when {
                    ca == cb -> 0.0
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
                // Omitting or accidentally doubling a repeated letter is very common (helo->hello, клас->класс)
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

    /**
     * Detects intentional chat expressions that auto-correct must never mangle:
     * short ALL-CAPS acronyms, stretched letters ("даааа", "орууу", "soooo"),
     * laughter sequences ("ахахаха", "хахах", "hahaha"), or mixed-script / alphanumeric tokens.
     */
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
                    if (runCount >= 3) return true // Stretched expressive letters ("дааа", "неетт", "loool")
                } else {
                    runCount = 1
                }
            }
        }
        if (hasLatin && hasCyrillic) return true
        // Laughter patterns made solely of {а,х,е,и,п} or {h,a,e,i,o} with >= 4 chars and >= 2 'х'/'h'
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
    )
}
