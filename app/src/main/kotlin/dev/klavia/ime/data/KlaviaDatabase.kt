package dev.klavia.ime.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import dev.klavia.core.model.KeyboardLanguage

data class ClipboardItemModel(
    val id: Long,
    val text: String,
    val createdAtMs: Long,
    val isPinned: Boolean,
)

data class UserWordRecord(
    val id: Long,
    val word: String,
    val language: KeyboardLanguage,
    val frequency: Int,
)

interface PersonalStore {
    suspend fun upsertUserWord(word: String, language: KeyboardLanguage, explicitConfirm: Boolean)
    suspend fun upsertUserBigram(prevWord: String, nextWord: String, language: KeyboardLanguage)
    fun queryConfirmedPrefix(prefix: String, language: KeyboardLanguage, limit: Int): List<Pair<String, Int>>
    fun queryConfirmedExact(word: String, language: KeyboardLanguage): Pair<String, Int>?
    fun queryNextWords(prevWord: String, language: KeyboardLanguage, limit: Int): List<String>
    suspend fun getAllUserWords(): List<UserWordRecord>
    suspend fun deleteUserWord(word: String, language: KeyboardLanguage)
    suspend fun clearUserDictionary()

    suspend fun insertClipboardItem(text: String, nowMs: Long, maxItems: Int, retentionHours: Int)
    suspend fun pruneExpiredClipboard(nowMs: Long, retentionHours: Int)
    suspend fun getClipboardItems(includeUnpinned: Boolean): List<ClipboardItemModel>
    suspend fun togglePinClipboardItem(id: Long)
    suspend fun deleteClipboardItem(id: Long)
    suspend fun clearUnpinnedClipboard()

    suspend fun recordRecentEmoji(emoji: String)
    suspend fun getRecentEmojis(limit: Int): List<String>
}

@Entity(
    tableName = "user_words",
    indices = [Index(value = ["lowerWord", "language"], unique = true)],
)
data class UserWordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val word: String,
    val lowerWord: String,
    val language: String,
    val frequency: Int,
    val confirmCount: Int,
    val updatedAtMs: Long,
)

@Entity(
    tableName = "user_bigrams",
    indices = [Index(value = ["prevLower", "nextLower", "language"], unique = true)],
)
data class UserBigramEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val prevLower: String,
    val nextWord: String,
    val nextLower: String,
    val language: String,
    val count: Int,
    val updatedAtMs: Long,
)

@Entity(tableName = "clipboard_items")
data class ClipboardItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val createdAtMs: Long,
    val isPinned: Boolean,
)

@Entity(tableName = "recent_emojis")
data class RecentEmojiEntity(
    @PrimaryKey val emoji: String,
    val lastUsedMs: Long,
)

@Dao
interface UserWordDao {
    @Query("SELECT * FROM user_words WHERE lowerWord = :lower AND language = :lang LIMIT 1")
    suspend fun findExact(lower: String, lang: String): UserWordEntity?

    @Query("SELECT * FROM user_words WHERE lowerWord = :lower AND language = :lang AND confirmCount >= 2 LIMIT 1")
    fun findConfirmedExactBlocking(lower: String, lang: String): UserWordEntity?

    @Query("SELECT * FROM user_words WHERE language = :lang AND confirmCount >= 2 AND lowerWord LIKE :prefix || '%' ORDER BY frequency DESC, updatedAtMs DESC LIMIT :limit")
    fun findConfirmedPrefixBlocking(prefix: String, lang: String, limit: Int): List<UserWordEntity>

    @Query("SELECT * FROM user_words WHERE confirmCount >= 2 ORDER BY frequency DESC, word ASC")
    suspend fun getAllConfirmed(): List<UserWordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: UserWordEntity)

    @Query("DELETE FROM user_words WHERE lowerWord = :lower AND language = :lang")
    suspend fun deleteByWord(lower: String, lang: String)

    @Query("DELETE FROM user_words")
    suspend fun clearAll()
}

@Dao
interface UserBigramDao {
    @Query("SELECT * FROM user_bigrams WHERE prevLower = :prev AND nextLower = :next AND language = :lang LIMIT 1")
    suspend fun find(prev: String, next: String, lang: String): UserBigramEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: UserBigramEntity)

    @Query("SELECT nextWord FROM user_bigrams WHERE prevLower = :prev AND language = :lang ORDER BY count DESC, updatedAtMs DESC LIMIT :limit")
    fun nextWordsBlocking(prev: String, lang: String, limit: Int): List<String>

    @Query("DELETE FROM user_bigrams")
    suspend fun clearAll()
}

@Dao
interface ClipboardDao {
    @Query("DELETE FROM clipboard_items WHERE text = :text AND isPinned = 0")
    suspend fun deleteUnpinnedDuplicates(text: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ClipboardItemEntity)

    @Query("DELETE FROM clipboard_items WHERE isPinned = 0 AND createdAtMs < :cutoffMs")
    suspend fun pruneExpired(cutoffMs: Long)

    @Query("DELETE FROM clipboard_items WHERE isPinned = 0 AND id NOT IN (SELECT id FROM clipboard_items WHERE isPinned = 0 ORDER BY createdAtMs DESC LIMIT :maxItems)")
    suspend fun trimUnpinned(maxItems: Int)

    @Query("SELECT * FROM clipboard_items ORDER BY isPinned DESC, createdAtMs DESC")
    suspend fun getAll(): List<ClipboardItemEntity>

    @Query("SELECT * FROM clipboard_items WHERE isPinned = 1 ORDER BY createdAtMs DESC")
    suspend fun getPinnedOnly(): List<ClipboardItemEntity>

    @Query("UPDATE clipboard_items SET isPinned = NOT isPinned WHERE id = :id")
    suspend fun togglePin(id: Long)

    @Query("DELETE FROM clipboard_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM clipboard_items WHERE isPinned = 0")
    suspend fun clearUnpinned()
}

@Dao
interface RecentEmojiDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RecentEmojiEntity)

    @Query("SELECT emoji FROM recent_emojis ORDER BY lastUsedMs DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<String>
}

@Database(
    entities = [
        UserWordEntity::class,
        UserBigramEntity::class,
        ClipboardItemEntity::class,
        RecentEmojiEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class KlaviaDatabase : RoomDatabase() {
    abstract fun userWordDao(): UserWordDao
    abstract fun userBigramDao(): UserBigramDao
    abstract fun clipboardDao(): ClipboardDao
    abstract fun recentEmojiDao(): RecentEmojiDao

    companion object {
        fun create(credentialEncryptedContext: Context): KlaviaDatabase {
            return Room.databaseBuilder(
                credentialEncryptedContext.applicationContext,
                KlaviaDatabase::class.java,
                "klavia_personal.db",
            )
                .allowMainThreadQueries() // Fast indexed SQLite lookups for synchronous suggestion fallback
                .build()
        }
    }
}

class RoomPersonalStore(
    private val db: KlaviaDatabase,
) : PersonalStore {

    override suspend fun upsertUserWord(word: String, language: KeyboardLanguage, explicitConfirm: Boolean) {
        val clean = word.trim()
        if (clean.length < 2) return
        val lower = clean.lowercase()
        val now = System.currentTimeMillis()
        val existing = db.userWordDao().findExact(lower, language.code)
        val nextCount = if (existing == null) {
            if (explicitConfirm) 2 else 1
        } else {
            if (explicitConfirm) maxOf(existing.confirmCount + 1, 2) else existing.confirmCount + 1
        }
        val nextFreq = minOf(255, (existing?.frequency ?: 125) + 12)
        db.userWordDao().upsert(
            UserWordEntity(
                id = existing?.id ?: 0,
                word = existing?.word ?: clean,
                lowerWord = lower,
                language = language.code,
                frequency = nextFreq,
                confirmCount = nextCount,
                updatedAtMs = now,
            ),
        )
    }

    override suspend fun upsertUserBigram(prevWord: String, nextWord: String, language: KeyboardLanguage) {
        val prevLower = prevWord.trim().lowercase()
        val nextClean = nextWord.trim()
        val nextLower = nextClean.lowercase()
        if (prevLower.isEmpty() || nextLower.isEmpty() || prevLower == nextLower) return
        val existing = db.userBigramDao().find(prevLower, nextLower, language.code)
        db.userBigramDao().upsert(
            UserBigramEntity(
                id = existing?.id ?: 0,
                prevLower = prevLower,
                nextWord = nextClean,
                nextLower = nextLower,
                language = language.code,
                count = (existing?.count ?: 0) + 1,
                updatedAtMs = System.currentTimeMillis(),
            ),
        )
    }

    override fun queryConfirmedPrefix(prefix: String, language: KeyboardLanguage, limit: Int): List<Pair<String, Int>> {
        if (prefix.isBlank()) return emptyList()
        return db.userWordDao()
            .findConfirmedPrefixBlocking(prefix.lowercase(), language.code, limit)
            .map { it.word to it.frequency }
    }

    override fun queryConfirmedExact(word: String, language: KeyboardLanguage): Pair<String, Int>? {
        val found = db.userWordDao().findConfirmedExactBlocking(word.lowercase(), language.code) ?: return null
        return found.word to found.frequency
    }

    override fun queryNextWords(prevWord: String, language: KeyboardLanguage, limit: Int): List<String> {
        if (prevWord.isBlank()) return emptyList()
        return db.userBigramDao().nextWordsBlocking(prevWord.lowercase(), language.code, limit)
    }

    override suspend fun getAllUserWords(): List<UserWordRecord> =
        db.userWordDao().getAllConfirmed().mapNotNull { e ->
            val lang = KeyboardLanguage.entries.firstOrNull { it.code == e.language } ?: return@mapNotNull null
            UserWordRecord(id = e.id, word = e.word, language = lang, frequency = e.frequency)
        }

    override suspend fun deleteUserWord(word: String, language: KeyboardLanguage) {
        db.userWordDao().deleteByWord(word.lowercase(), language.code)
    }

    override suspend fun clearUserDictionary() {
        db.userWordDao().clearAll()
        db.userBigramDao().clearAll()
    }

    override suspend fun insertClipboardItem(text: String, nowMs: Long, maxItems: Int, retentionHours: Int) {
        val trimmed = text.take(4000)
        if (trimmed.isBlank()) return
        db.clipboardDao().deleteUnpinnedDuplicates(trimmed)
        db.clipboardDao().insert(ClipboardItemEntity(text = trimmed, createdAtMs = nowMs, isPinned = false))
        pruneExpiredClipboard(nowMs, retentionHours)
        db.clipboardDao().trimUnpinned(maxItems)
    }

    override suspend fun pruneExpiredClipboard(nowMs: Long, retentionHours: Int) {
        val cutoff = nowMs - retentionHours.coerceAtLeast(1) * 3_600_000L
        db.clipboardDao().pruneExpired(cutoff)
    }

    override suspend fun getClipboardItems(includeUnpinned: Boolean): List<ClipboardItemModel> {
        val list = if (includeUnpinned) db.clipboardDao().getAll() else db.clipboardDao().getPinnedOnly()
        return list.map { ClipboardItemModel(it.id, it.text, it.createdAtMs, it.isPinned) }
    }

    override suspend fun togglePinClipboardItem(id: Long) {
        db.clipboardDao().togglePin(id)
    }

    override suspend fun deleteClipboardItem(id: Long) {
        db.clipboardDao().deleteById(id)
    }

    override suspend fun clearUnpinnedClipboard() {
        db.clipboardDao().clearUnpinned()
    }

    override suspend fun recordRecentEmoji(emoji: String) {
        db.recentEmojiDao().upsert(RecentEmojiEntity(emoji = emoji, lastUsedMs = System.currentTimeMillis()))
    }

    override suspend fun getRecentEmojis(limit: Int): List<String> =
        db.recentEmojiDao().getRecent(limit)
}
