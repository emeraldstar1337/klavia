package dev.klavia.ime.data

import dev.klavia.core.model.InputPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Direct-Boot-safe gateway around Credential-Encrypted storage (Room) for clipboard,
 * recent emojis, and offline personal dictionary learning.
 * Guarantees [storeFactory] is NEVER invoked before UserManager.isUserUnlocked,
 * and enforces [InputPolicy] read & write isolation for Incognito and Password fields.
 */
class DirectBootStorageGateway(
    private val isUserUnlockedProvider: () -> Boolean,
    private val storeFactory: () -> PersonalStore,
) {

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

    suspend fun getClipboardItems(
        policy: InputPolicy,
        nowMs: Long = System.currentTimeMillis(),
        retentionHours: Int = 24,
    ): List<ClipboardItemModel> {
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

    suspend fun getRecentEmojis(policy: InputPolicy, limit: Int = 32): List<String> {
        if (!policy.allowPersonalRead) return emptyList()
        return storeOrNull()?.getRecentEmojis(limit) ?: emptyList()
    }

    suspend fun loadPersonalDictionary(): PersonalDictionarySnapshot {
        val store = storeOrNull() ?: return PersonalDictionarySnapshot()
        return store.loadPersonalDictionary()
    }

    suspend fun persistUserWord(entry: StoredUserWord, policy: InputPolicy) {
        if (!policy.allowLearning) return
        storeOrNull()?.upsertUserWord(entry)
    }

    suspend fun persistUserBigram(entry: StoredUserBigram, policy: InputPolicy) {
        if (!policy.allowLearning) return
        storeOrNull()?.upsertUserBigram(entry)
    }

    suspend fun persistRejectedCorrection(entry: StoredRejectedCorrection, policy: InputPolicy) {
        if (!policy.allowLearning) return
        storeOrNull()?.upsertRejectedCorrection(entry)
    }

    suspend fun clearPersonalDictionary() {
        storeOrNull()?.clearPersonalDictionary()
    }
}
