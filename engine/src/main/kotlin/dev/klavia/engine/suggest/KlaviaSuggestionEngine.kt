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
import kotlin.math.ln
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
        val candidateIds = LinkedHashSet<Int>(48)

        // 1. Folded exact matches (handles е <-> ё directly)
        for (id in dict.foldedIds(folded)) candidateIds.add(id)

        // 2. Prefix completions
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

            // 3c. Adjacent transpositions (teh -> the, сегодян -> сегодня)
            val chars = folded.toCharArray()
            for (i in 0 until chars.size - 1) {
                if (chars[i] == chars[i + 1]) continue
                val tmp = chars[i]
                chars[i] = chars[i + 1]
                chars[i + 1] = tmp
                val swapped = String(chars)
                for (id in dict.foldedIds(swapped)) candidateIds.add(id)
                // Also delete-1 of swapped for minor compound errors
                for (id in dict.delete1Matches(swapped).take(4)) candidateIds.add(id)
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

            val (editCost, isPrefix) = computeDistance(folded, wordFolded, dict.lowerWords[id], lower, geometry)
            if (editCost > 2.2 && !isPrefix) continue

            // AOSP frequencies (1..255) are already log-probability scaled
            val freqScore = freq.toDouble() / 22.0
            val prefixBonus = if (isPrefix && wordFolded.length > folded.length) {
                val extraChars = wordFolded.length - folded.length
                (1.1 - extraChars * 0.35).coerceAtLeast(-0.6)
            } else {
                0.0
            }
            val exactBonus = when {
                dict.lowerWords[id] == lower -> 4.8
                wordFolded == folded -> 4.3 // е/ё match (e.g. елка -> ёлка)
                else -> 0.0
            }

            val total = freqScore + bigramBoost + prefixBonus + exactBonus - editCost * 3.8
            val cased = applyCasing(word, composing)
            val key = cased.lowercase()
            val prev = scored[key]
            if (prev == null || total > prev.score) {
                scored[key] = ScoredEntry(cased, total, editCost, isExactOrYo = (wordFolded == folded))
            }
        }

        // Merge personal dictionary candidates ONLY when allowUserHistory == true
        if (allowUserHistory) {
            val userMatches = userDictionary.lookupPrefix(lower, language, limit = 8)
            for (u in userMatches) {
                val cased = applyCasing(u.word, composing)
                val extra = (u.word.length - lower.length).coerceAtLeast(0)
                val score = (u.frequency.coerceIn(1, 255).toDouble() / 20.0) + 1.4 - extra * 0.3 +
                    (if (u.word.equals(lower, ignoreCase = true)) 4.8 else 0.0) +
                    (bigramWeights[u.word.lowercase()] ?: 0.0)
                val key = cased.lowercase()
                val prev = scored[key]
                if (prev == null || score > prev.score) {
                    scored[key] = ScoredEntry(cased, score, editCost = 0.0, isExactOrYo = u.word.equals(lower, ignoreCase = true))
                }
            }
        }

        val ranked = scored.values.sortedByDescending { it.score }
        val top = ranked.firstOrNull()

        // Decide whether Space/punctuation should auto-correct
        val shouldAutoCorrect = top != null &&
            composing.length >= 2 &&
            !isExactKnown &&
            !top.word.equals(composing, ignoreCase = true) &&
            top.editCost <= 1.35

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
        val list = ArrayList<SuggestionCandidate>(maxResults)
        val seen = HashSet<String>()

        if (!previousWord.isNullOrBlank()) {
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
        }

        if (list.size < maxResults) {
            val defaults = if (language == KeyboardLanguage.RU) {
                listOf("Привет", "Как", "Спасибо")
            } else {
                listOf("I", "The", "Thanks")
            }
            for (w in defaults) {
                if (list.size >= maxResults) break
                if (seen.add(w.lowercase())) {
                    list += SuggestionCandidate(word = w, score = 1.0)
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

    private fun computeDistance(
        queryFolded: String,
        targetFolded: String,
        targetLower: String,
        queryLower: String,
        geometry: LayoutGeometry,
    ): Pair<Double, Boolean> {
        if (queryLower == targetLower) return 0.0 to true
        if (queryFolded == targetFolded) return 0.05 to true // е/ё match
        if (targetFolded.startsWith(queryFolded)) return 0.0 to true
        if (abs(queryFolded.length - targetFolded.length) > 2) return 3.0 to false

        val dist = weightedDamerauLevenshtein(queryFolded, targetFolded, geometry)
        return dist to false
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
                        val keyDist = geometry.keyDistance(ca, cb)
                        when {
                            keyDist <= 1.25f -> 0.55 // Immediate neighbor key fat-finger
                            keyDist <= 2.1f -> 0.85
                            else -> 1.15
                        }
                    }
                }
                // Omitting or accidentally doubling a repeated letter is very common (helo->hello, клас->класс)
                val delCost = if (i > 1 && ca == a[i - 2]) 0.45 else 0.95
                val insCost = if (j > 1 && cb == b[j - 2]) 0.45 else 0.95
                var best = min(
                    min(dp[i - 1][j] + delCost, dp[i][j - 1] + insCost),
                    dp[i - 1][j - 1] + subCost,
                )
                if (i > 1 && j > 1 && ca == b[j - 2] && a[i - 2] == cb) {
                    best = min(best, dp[i - 2][j - 2] + 0.6) // Adjacent transposition
                }
                dp[i][j] = best
            }
        }
        return dp[m][n]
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
        val isExactOrYo: Boolean,
    )
}
