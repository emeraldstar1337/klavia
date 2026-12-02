package dev.klavia.ime.data

import dev.klavia.core.model.InputPolicy
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.engine.dict.UserDictionarySource
import dev.klavia.engine.dict.UserWordEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Direct-Boot-safe gateway around Credential-Encrypted storage (Room).
 * Guarantees [storeFactory] is NEVER invoked before UserManager.isUserUnlocked,
 * and enforces [InputPolicy] read & write isolation for Incognito and Password fields.
 */
class DirectBootStorageGateway(
    private val isUserUnlockedProvider: () -> Boolean,
    private val storeFactory: () -> PersonalStore,
) : UserDictionarySource {

    private val _isUnlocked = MutableStateFlow(isUserUnlockedProvider())
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    @Volatile
    private var cachedStore: PersonalStore? = null

    fun onUserUnlocked() {
        if (isUserUnlockedProvider()) {
            _isUnlocked.value = true
        }
    }

    private fun storeOrNull(): PersonalStore? {
        if (!isUserUnlockedProvider()) return null
        if (!_isUnlocked.value) _isUnlocked.value = true
        return cachedStore ?: synchronized(this) {
            cachedStore ?: storeFactory().also { cachedStore = it }
        }
    }

    override fun lookupPrefix(prefix: String, language: KeyboardLanguage, limit: Int): List<UserWordEntry> {
        val store = storeOrNull() ?: return emptyList()
        return store.queryConfirmedPrefix(prefix, language, limit).map { (w, f) ->
            UserWordEntry(word = w, frequency = f, language = language)
        }
    }

    override fun lookupExact(word: String, language: KeyboardLanguage): UserWordEntry? {
        val store = storeOrNull() ?: return null
        val (w, f) = store.queryConfirmedExact(word, language) ?: return null
        return UserWordEntry(word = w, frequency = f, language = language)
    }

    override fun nextWords(previousWord: String, language: KeyboardLanguage, limit: Int): List<String> {
        val store = storeOrNull() ?: return emptyList()
        return store.queryNextWords(previousWord, language, limit)
    }

    suspend fun recordCommittedWord(
        word: String,
        previousWord: String?,
        language: KeyboardLanguage,
        explicitConfirm: Boolean,
        policy: InputPolicy,
    ) {
        if (!policy.allowLearning) return
        val store = storeOrNull() ?: return
        val clean = word.trim()
        if (clean.length < 2 || !clean.any { it.isLetter() }) return
        store.upsertUserWord(clean, language, explicitConfirm)
        if (!previousWord.isNullOrBlank()) {
            store.upsertUserBigram(previousWord, clean, language)
        }
    }

    suspend fun recordClipboardItem(
        text: String,
        isSensitive: Boolean,
        policy: InputPolicy,
        nowMs: Long = System.currentTimeMillis(),
        maxItems: Int = 30,
        retentionHours: Int = 24,
    ) {
        if (isSensitive || !policy.allowClipboardCapture) return
        val store = storeOrNull() ?: return
        store.insertClipboardItem(text, nowMs, maxItems, retentionHours)
    }

    suspend fun getClipboardItems(policy: InputPolicy, nowMs: Long = System.currentTimeMillis(), retentionHours: Int = 24): List<ClipboardItemModel> {
        val store = storeOrNull() ?: return emptyList()
        store.pruneExpiredClipboard(nowMs, retentionHours)
        return store.getClipboardItems(includeUnpinned = policy.allowPersonalRead)
    }

    suspend fun togglePinClipboardItem(id: Long) {
        storeOrNull()?.togglePinClipboardItem(id)
    }

    suspend fun deleteClipboardItem(id: Long) {
        storeOrNull()?.deleteClipboardItem(id)
    }

    suspend fun clearUnpinnedClipboard() {
        storeOrNull()?.clearUnpinnedClipboard()
    }

    suspend fun recordRecentEmoji(emoji: String, policy: InputPolicy) {
        if (!policy.allowLearning) return
        storeOrNull()?.recordRecentEmoji(emoji)
    }

    suspend fun getRecentEmojis(policy: InputPolicy, limit: Int = 24): List<String> {
        if (!policy.allowPersonalRead) return emptyList()
        return storeOrNull()?.getRecentEmojis(limit) ?: emptyList()
    }

    suspend fun getAllUserWords(): List<UserWordRecord> =
        storeOrNull()?.getAllUserWords() ?: emptyList()

    suspend fun deleteUserWord(word: String, language: KeyboardLanguage) {
        storeOrNull()?.deleteUserWord(word, language)
    }

    suspend fun clearUserDictionary() {
        storeOrNull()?.clearUserDictionary()
    }
}
