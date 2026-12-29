package dev.klavia.ime.data

import dev.klavia.core.model.InputPolicy
import dev.klavia.core.model.PrivacyMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectBootStorageGatewayTest {

    private class InMemoryPersonalStore : PersonalStore {
        val clips = mutableListOf<ClipboardItemModel>()
        val emojis = mutableListOf<String>()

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

        assertFalse(gateway.isUnlocked.value)
        gateway.recordClipboardItem("copied", isSensitive = false, policy = normalPolicy, nowMs = 1000L)
        assertEquals(emptyList<ClipboardItemModel>(), gateway.getClipboardItems(normalPolicy, nowMs = 2000L))
        assertEquals(0, factoryCalls)

        unlocked = true
        gateway.onUserUnlocked()
        assertTrue(gateway.isUnlocked.value)
        gateway.recordRecentEmoji("😀", policy = normalPolicy)
        assertEquals(1, factoryCalls)
        assertEquals(listOf("😀"), gateway.getRecentEmojis(normalPolicy))
    }

    @Test
    fun incognitoAndSensitiveFlagsBlockClipboardAndRecentEmojiWritesAndMaskUnpinnedReads() = runTest {
        val store = InMemoryPersonalStore()
        val gateway = DirectBootStorageGateway(
            isUserUnlockedProvider = { true },
            storeFactory = { store },
        )

        gateway.recordClipboardItem("regular clip", isSensitive = false, policy = normalPolicy, nowMs = 1000L)
        gateway.recordClipboardItem("otp 948201", isSensitive = true, policy = normalPolicy, nowMs = 2000L)
        gateway.recordClipboardItem("secret incog", isSensitive = false, policy = incognitoPolicy, nowMs = 3000L)
        gateway.recordRecentEmoji("🔥", policy = incognitoPolicy)

        val visibleNormal = gateway.getClipboardItems(normalPolicy, nowMs = 4000L)
        assertEquals(listOf("regular clip"), visibleNormal.map { it.text })

        val visibleIncog = gateway.getClipboardItems(incognitoPolicy, nowMs = 4000L)
        assertTrue("Unpinned clipboard items must not surface in Incognito", visibleIncog.isEmpty())
        assertTrue("Recent emojis must not record in Incognito", gateway.getRecentEmojis(normalPolicy).isEmpty())
    }

    @Test
    fun personalUserDictionaryQuarantinesOneOffWordsPromotesRevertsAndIsolatesIncognito() = runTest {
        val store = InMemoryPersonalStore()
        val gateway = DirectBootStorageGateway(
            isUserUnlockedProvider = { true },
            storeFactory = { store },
        )
        val userDict = PersonalUserDictionary(gateway, backgroundScope)

        // Normal first commit enters quarantine (count=1, untrusted -> not returned as known word yet)
        userDict.recordCommittedWord("клавишник", previousWord = "привет", dev.klavia.core.model.KeyboardLanguage.RU, trustedImmediately = false, normalPolicy)
        assertEquals(null, userDict.lookupExact("клавишник", dev.klavia.core.model.KeyboardLanguage.RU))

        // Second intentional commit promotes to trusted!
        userDict.recordCommittedWord("клавишник", previousWord = "привет", dev.klavia.core.model.KeyboardLanguage.RU, trustedImmediately = false, normalPolicy)
        assertEquals("клавишник", userDict.lookupExact("клавишник", dev.klavia.core.model.KeyboardLanguage.RU)?.word)
        assertTrue("Expected user bigram 'привет -> клавишник'", "клавишник" in userDict.nextWords("привет", dev.klavia.core.model.KeyboardLanguage.RU))

        // Backspace autocorrect revert immediately trusts typed word AND remembers rejected correction
        userDict.recordAutoCorrectRejection("мегафича", "мегафона", dev.klavia.core.model.KeyboardLanguage.RU, normalPolicy)
        assertEquals("мегафича", userDict.lookupExact("мегафича", dev.klavia.core.model.KeyboardLanguage.RU)?.word)
        assertTrue(userDict.isAutoCorrectRejected("мегафича", "мегафона", dev.klavia.core.model.KeyboardLanguage.RU))

        // Incognito NEVER records words or rejections
        userDict.recordCommittedWord("секретик", previousWord = null, dev.klavia.core.model.KeyboardLanguage.RU, trustedImmediately = true, incognitoPolicy)
        userDict.recordAutoCorrectRejection("инкогслово", "инкогцель", dev.klavia.core.model.KeyboardLanguage.RU, incognitoPolicy)
        assertEquals(null, userDict.lookupExact("секретик", dev.klavia.core.model.KeyboardLanguage.RU))
        assertFalse(userDict.isAutoCorrectRejected("инкогслово", "инкогцель", dev.klavia.core.model.KeyboardLanguage.RU))

        // Clear wipes RAM mirror immediately
        userDict.clearAll()
        assertEquals(null, userDict.lookupExact("клавишник", dev.klavia.core.model.KeyboardLanguage.RU))
        assertFalse(userDict.isAutoCorrectRejected("мегафича", "мегафона", dev.klavia.core.model.KeyboardLanguage.RU))
    }
}
