package dev.klavia.ime.data

import dev.klavia.core.model.InputPolicy
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.engine.dict.UserDictionarySource
import dev.klavia.engine.dict.UserWordEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Privacy-respecting, zero-blocking on-device personal dictionary & rejection memory:
 * - Implements AOSP ForgettingCurveUtils-style quarantine: new OOV words enter at count=1 (untrusted,
 *   never suggested on a 1-time typo) and promote to trusted on count >= 2 OR immediately when the user
 *   explicitly taps the verbatim chip or reverts an autocorrection via Backspace.
 * - Remembers rejected auto-corrections `(typed -> rejectedTarget)` so Klavia stops fighting user vocabulary.
 * - Reads synchronously from lock-free RAM maps (0ms keystroke latency) and persists asynchronously to
 *   Credential-Encrypted Room via [DirectBootStorageGateway].
 * - Strictly blocked in Direct Boot lock, Incognito, Password fields, and `IME_FLAG_NO_PERSONALIZED_LEARNING`.
 */
class PersonalUserDictionary(
    private val storageGateway: DirectBootStorageGateway,
    private val scope: CoroutineScope,
) : UserDictionarySource {

    private data class WordRecord(
        val displayWord: String,
        val count: Int,
        val trusted: Boolean,
        val lastUsedMs: Long,
    )

    private val wordsByLang = ConcurrentHashMap<KeyboardLanguage, ConcurrentHashMap<String, WordRecord>>()
    private val bigramsByLang = ConcurrentHashMap<KeyboardLanguage, ConcurrentHashMap<String, ConcurrentHashMap<String, Int>>>()
    private val rejectionsByLang = ConcurrentHashMap<KeyboardLanguage, ConcurrentHashMap<String, MutableSet<String>>>()
    private val loaded = AtomicBoolean(false)

    fun loadAsyncIfUnlocked() {
        if (!storageGateway.isUnlocked.value) return
        if (!loaded.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                val snap = storageGateway.loadPersonalDictionary()
                for (w in snap.words) {
                    val lang = languageFromCode(w.languageCode) ?: continue
                    wordsMap(lang).putIfAbsent(
                        w.wordLower,
                        WordRecord(w.displayWord, w.count, w.trusted, w.lastUsedMs),
                    )
                }
                for (b in snap.bigrams) {
                    val lang = languageFromCode(b.languageCode) ?: continue
                    val nextMap = bigramsMap(lang).computeIfAbsent(b.prevLower) { ConcurrentHashMap() }
                    nextMap.merge(b.nextLower, b.count) { a, c -> maxOf(a, c) }
                }
                for (r in snap.rejections) {
                    val lang = languageFromCode(r.languageCode) ?: continue
                    rejectionsMap(lang)
                        .computeIfAbsent(r.typedLower) { ConcurrentHashMap.newKeySet() }
                        .add(r.rejectedTargetLower)
                }
            }.onFailure {
                loaded.set(false)
            }
        }
    }

    fun recordCommittedWord(
        word: String,
        previousWord: String?,
        language: KeyboardLanguage,
        trustedImmediately: Boolean,
        policy: InputPolicy,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (!policy.allowLearning || !storageGateway.isUnlocked.value) return
        val trimmed = word.trim()
        if (!isLearnableWord(trimmed)) return
        val lower = trimmed.lowercase()

        val map = wordsMap(language)
        val updated = map.compute(lower) { _, existing ->
            val nextCount = ((existing?.count ?: 0) + 1).coerceAtMost(10_000)
            val isTrusted = trustedImmediately || existing?.trusted == true || nextCount >= 2
            val display = existing?.displayWord?.takeIf { it.isNotEmpty() } ?: trimmed
            WordRecord(displayWord = display, count = nextCount, trusted = isTrusted, lastUsedMs = nowMs)
        }!!

        val storedWord = StoredUserWord(
            wordLower = lower,
            languageCode = language.code,
            displayWord = updated.displayWord,
            count = updated.count,
            trusted = updated.trusted,
            lastUsedMs = nowMs,
        )

        var storedBigram: StoredUserBigram? = null
        val prevClean = previousWord?.trim()?.takeIf { isLearnableWord(it) }?.lowercase()
        if (prevClean != null && prevClean != lower) {
            val nextMap = bigramsMap(language).computeIfAbsent(prevClean) { ConcurrentHashMap() }
            val nextBiCount = nextMap.merge(lower, 1) { a, b -> (a + b).coerceAtMost(10_000) } ?: 1
            storedBigram = StoredUserBigram(
                prevLower = prevClean,
                nextLower = lower,
                languageCode = language.code,
                count = nextBiCount,
                lastUsedMs = nowMs,
            )
        }

        scope.launch(Dispatchers.IO) {
            runCatching {
                storageGateway.persistUserWord(storedWord, policy)
                storedBigram?.let { storageGateway.persistUserBigram(it, policy) }
            }
        }
    }

    fun recordAutoCorrectRejection(
        typedWord: String,
        rejectedCandidate: String,
        language: KeyboardLanguage,
        policy: InputPolicy,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (!policy.allowLearning || !storageGateway.isUnlocked.value) return
        val typedLower = typedWord.trim().lowercase()
        val targetLower = rejectedCandidate.trim().lowercase()
        if (typedLower.isEmpty() || targetLower.isEmpty() || typedLower == targetLower) return

        rejectionsMap(language)
            .computeIfAbsent(typedLower) { ConcurrentHashMap.newKeySet() }
            .add(targetLower)

        // Immediately promote the user's intended word to trusted so future typos never clobber it
        recordCommittedWord(
            word = typedWord,
            previousWord = null,
            language = language,
            trustedImmediately = true,
            policy = policy,
            nowMs = nowMs,
        )

        val storedRej = StoredRejectedCorrection(
            typedLower = typedLower,
            rejectedTargetLower = targetLower,
            languageCode = language.code,
            count = 1,
            lastRejectedMs = nowMs,
        )
        scope.launch(Dispatchers.IO) {
            runCatching { storageGateway.persistRejectedCorrection(storedRej, policy) }
        }
    }

    fun clearAll() {
        wordsByLang.clear()
        bigramsByLang.clear()
        rejectionsByLang.clear()
        scope.launch(Dispatchers.IO) {
            runCatching { storageGateway.clearPersonalDictionary() }
        }
    }

    override fun lookupPrefix(prefix: String, language: KeyboardLanguage, limit: Int): List<UserWordEntry> {
        if (prefix.isEmpty() || limit <= 0) return emptyList()
        val map = wordsByLang[language] ?: return emptyList()
        val norm = prefix.lowercase()
        val results = ArrayList<UserWordEntry>(limit)
        for ((k, rec) in map) {
            if (!rec.trusted) continue
            if (k.startsWith(norm)) {
                results.add(UserWordEntry(word = rec.displayWord, frequency = countToFreq(rec.count), language = language))
            }
        }
        return results.sortedByDescending { it.frequency }.take(limit)
    }

    override fun lookupExact(word: String, language: KeyboardLanguage): UserWordEntry? {
        val rec = wordsByLang[language]?.get(word.lowercase()) ?: return null
        if (!rec.trusted) return null
        return UserWordEntry(word = rec.displayWord, frequency = countToFreq(rec.count), language = language)
    }

    override fun nextWords(previousWord: String, language: KeyboardLanguage, limit: Int): List<String> {
        if (previousWord.isBlank() || limit <= 0) return emptyList()
        val nextMap = bigramsByLang[language]?.get(previousWord.lowercase()) ?: return emptyList()
        val wordRecords = wordsByLang[language]
        return nextMap.entries
            .asSequence()
            .filter { it.value >= 2 || wordRecords?.get(it.key)?.trusted == true }
            .sortedByDescending { it.value }
            .take(limit)
            .map { wordRecords?.get(it.key)?.displayWord ?: it.key }
            .toList()
    }

    override fun isAutoCorrectRejected(
        typedWord: String,
        candidateWord: String,
        language: KeyboardLanguage,
    ): Boolean {
        return rejectionsByLang[language]?.get(typedWord.lowercase())?.contains(candidateWord.lowercase()) == true
    }

    private fun countToFreq(count: Int): Int = when {
        count >= 30 -> 225
        count >= 12 -> 205
        count >= 5 -> 185
        count >= 2 -> 165
        else -> 145
    }

    private fun isLearnableWord(word: String): Boolean {
        if (word.length !in 2..32) return false
        var hasLetter = false
        for (c in word) {
            if (c.isLetter()) {
                hasLetter = true
            } else if (c != '\'' && c != '-') {
                return false
            }
        }
        return hasLetter
    }

    private fun wordsMap(lang: KeyboardLanguage) =
        wordsByLang.computeIfAbsent(lang) { ConcurrentHashMap() }

    private fun bigramsMap(lang: KeyboardLanguage) =
        bigramsByLang.computeIfAbsent(lang) { ConcurrentHashMap() }

    private fun rejectionsMap(lang: KeyboardLanguage) =
        rejectionsByLang.computeIfAbsent(lang) { ConcurrentHashMap() }

    private fun languageFromCode(code: String): KeyboardLanguage? =
        KeyboardLanguage.entries.firstOrNull { it.code == code }
}
