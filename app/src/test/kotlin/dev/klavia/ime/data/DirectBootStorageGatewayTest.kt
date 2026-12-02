package dev.klavia.ime.data

import dev.klavia.core.model.InputPolicy
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.core.model.PrivacyMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectBootStorageGatewayTest {

    private class InMemoryPersonalStore : PersonalStore {
        val words = mutableMapOf<Pair<String, KeyboardLanguage>, Pair<Int, Int>>() // (word, lang) -> (freq, confirmCount)
        val bigrams = mutableMapOf<Pair<String, KeyboardLanguage>, MutableList<String>>()
        val clips = mutableListOf<ClipboardItemModel>()
        val emojis = mutableListOf<String>()

        override suspend fun upsertUserWord(word: String, language: KeyboardLanguage, explicitConfirm: Boolean) {
            val key = word.lowercase() to language
            val (freq, count) = words[key] ?: (120 to 0)
            val nextCount = if (explicitConfirm) maxOf(count + 1, 2) else count + 1
            words[key] = (minOf(255, freq + 10)) to nextCount
        }

        override suspend fun upsertUserBigram(prevWord: String, nextWord: String, language: KeyboardLanguage) {
            val list = bigrams.getOrPut(prevWord.lowercase() to language) { mutableListOf() }
            list.remove(nextWord)
            list.add(0, nextWord)
        }

        override fun queryConfirmedPrefix(prefix: String, language: KeyboardLanguage, limit: Int): List<Pair<String, Int>> =
            words.entries
                .filter { (k, v) -> k.second == language && v.second >= 2 && k.first.startsWith(prefix.lowercase()) }
                .sortedByDescending { it.value.first }
                .take(limit)
                .map { it.key.first to it.value.first }

        override fun queryConfirmedExact(word: String, language: KeyboardLanguage): Pair<String, Int>? {
            val entry = words[word.lowercase() to language] ?: return null
            return if (entry.second >= 2) word.lowercase() to entry.first else null
        }

        override fun queryNextWords(prevWord: String, language: KeyboardLanguage, limit: Int): List<String> =
            bigrams[prevWord.lowercase() to language].orEmpty().take(limit)

        override suspend fun getAllUserWords(): List<UserWordRecord> =
            words.entries.filter { it.value.second >= 2 }.map {
                UserWordRecord(id = 0, word = it.key.first, language = it.key.second, frequency = it.value.first)
            }

        override suspend fun deleteUserWord(word: String, language: KeyboardLanguage) {
            words.remove(word.lowercase() to language)
        }

        override suspend fun clearUserDictionary() {
            words.clear()
            bigrams.clear()
        }

        override suspend fun insertClipboardItem(text: String, nowMs: Long, maxItems: Int, retentionHours: Int) {
            clips.removeAll { it.text == text && !it.isPinned }
            clips.add(0, ClipboardItemModel(id = nowMs, text = text, createdAtMs = nowMs, isPinned = false))
            pruneExpiredClipboard(nowMs, retentionHours)
            while (clips.count { !it.isPinned } > maxItems) {
                val idx = clips.indexOfLast { !it.isPinned }
                if (idx >= 0) clips.removeAt(idx) else break
            }
        }

        override suspend fun pruneExpiredClipboard(nowMs: Long, retentionHours: Int) {
            val cutoff = nowMs - retentionHours * 3_600_000L
            clips.removeAll { !it.isPinned && it.createdAtMs < cutoff }
        }

        override suspend fun getClipboardItems(includeUnpinned: Boolean): List<ClipboardItemModel> =
            if (includeUnpinned) clips.toList() else clips.filter { it.isPinned }

        override suspend fun togglePinClipboardItem(id: Long) {
            val idx = clips.indexOfFirst { it.id == id }
            if (idx >= 0) clips[idx] = clips[idx].copy(isPinned = !clips[idx].isPinned)
        }

        override suspend fun deleteClipboardItem(id: Long) {
            clips.removeAll { it.id == id }
        }

        override suspend fun clearUnpinnedClipboard() {
            clips.removeAll { !it.isPinned }
        }

        override suspend fun recordRecentEmoji(emoji: String) {
            emojis.remove(emoji)
            emojis.add(0, emoji)
        }

        override suspend fun getRecentEmojis(limit: Int): List<String> = emojis.take(limit)
    }

    private val normalPolicy = InputPolicy(
        mode = PrivacyMode.NORMAL,
        allowLearning = true,
        allowPersonalRead = true,
        allowSuggestions = true,
        allowGlide = true,
        allowClipboardCapture = true,
        useIncognitoTheme = false,
    )

    private val incognitoPolicy = InputPolicy(
        mode = PrivacyMode.INCOGNITO,
        allowLearning = false,
        allowPersonalRead = false,
        allowSuggestions = true,
        allowGlide = true,
        allowClipboardCapture = false,
        useIncognitoTheme = true,
    )

    @Test
    fun directBootLockedDeviceNeverConstructsCredentialEncryptedStore() = runTest {
        var unlocked = false
        var factoryCalls = 0
        val store = InMemoryPersonalStore()

        val gateway = DirectBootStorageGateway(
            isUserUnlockedProvider = { unlocked },
            storeFactory = {
                factoryCalls++
                store
            },
        )

        // While device is in Direct Boot (BFU), storeFactory must NEVER be called
        assertFalse(gateway.isUnlocked.value)
        gateway.recordCommittedWord("секрет", null, KeyboardLanguage.RU, explicitConfirm = true, policy = normalPolicy)
        gateway.recordClipboardItem("copied", isSensitive = false, policy = normalPolicy, nowMs = 1000L)
        assertEquals(emptyList<ClipboardItemModel>(), gateway.getClipboardItems(normalPolicy))
        assertEquals(0, factoryCalls)

        // Once user unlocks, store becomes active
        unlocked = true
        gateway.onUserUnlocked()
        assertTrue(gateway.isUnlocked.value)
        gateway.recordCommittedWord("привет", null, KeyboardLanguage.RU, explicitConfirm = true, policy = normalPolicy)
        assertEquals(1, factoryCalls)
        assertTrue(gateway.lookupPrefix("прив", KeyboardLanguage.RU).any { it.word == "привет" })
    }

    @Test
    fun incognitoAndSensitiveFlagsBlockClipboardAndLearningWritesAndMaskUnpinnedReads() = runTest {
        val store = InMemoryPersonalStore()
        val gateway = DirectBootStorageGateway(
            isUserUnlockedProvider = { true },
            storeFactory = { store },
        )

        gateway.recordClipboardItem("regular clip", isSensitive = false, policy = normalPolicy, nowMs = 1000L)
        gateway.recordClipboardItem("otp 948201", isSensitive = true, policy = normalPolicy, nowMs = 2000L)
        gateway.recordClipboardItem("secret incog", isSensitive = false, policy = incognitoPolicy, nowMs = 3000L)

        val visibleNormal = gateway.getClipboardItems(normalPolicy, nowMs = 4000L)
        assertEquals(listOf("regular clip"), visibleNormal.map { it.text })

        // In incognito, unpinned history is masked
        val visibleIncog = gateway.getClipboardItems(incognitoPolicy, nowMs = 4000L)
        assertTrue("Unpinned clipboard items must not surface in Incognito", visibleIncog.isEmpty())

        // Learning blocked in incognito
        gateway.recordCommittedWord("тайноеслово", null, KeyboardLanguage.RU, explicitConfirm = true, policy = incognitoPolicy)
        assertTrue(gateway.lookupPrefix("тайн", KeyboardLanguage.RU).isEmpty())
    }
}
