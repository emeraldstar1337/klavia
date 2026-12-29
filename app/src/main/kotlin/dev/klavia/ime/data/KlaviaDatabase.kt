package dev.klavia.ime.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

data class ClipboardItemModel(
    val id: Long,
    val text: String,
    val createdAtMs: Long,
    val isPinned: Boolean,
)

data class StoredUserWord(
    val wordLower: String,
    val languageCode: String,
    val displayWord: String,
    val count: Int,
    val trusted: Boolean,
    val lastUsedMs: Long,
)

data class StoredUserBigram(
    val prevLower: String,
    val nextLower: String,
    val languageCode: String,
    val count: Int,
    val lastUsedMs: Long,
)

data class StoredRejectedCorrection(
    val typedLower: String,
    val rejectedTargetLower: String,
    val languageCode: String,
    val count: Int,
    val lastRejectedMs: Long,
)

data class PersonalDictionarySnapshot(
    val words: List<StoredUserWord> = emptyList(),
    val bigrams: List<StoredUserBigram> = emptyList(),
    val rejections: List<StoredRejectedCorrection> = emptyList(),
)

interface PersonalStore {
    suspend fun insertClipboardItem(text: String, nowMs: Long, maxItems: Int, retentionHours: Int)
    suspend fun pruneExpiredClipboard(nowMs: Long, retentionHours: Int)
    suspend fun getClipboardItems(includeUnpinned: Boolean): List<ClipboardItemModel>
    suspend fun togglePinClipboardItem(id: Long)
    suspend fun deleteClipboardItem(id: Long)
    suspend fun clearUnpinnedClipboard()

    suspend fun recordRecentEmoji(emoji: String)
    suspend fun getRecentEmojis(limit: Int): List<String>

    suspend fun loadPersonalDictionary(): PersonalDictionarySnapshot = PersonalDictionarySnapshot()
    suspend fun upsertUserWord(entry: StoredUserWord) {}
    suspend fun upsertUserBigram(entry: StoredUserBigram) {}
    suspend fun upsertRejectedCorrection(entry: StoredRejectedCorrection) {}
    suspend fun clearPersonalDictionary() {}
}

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

@Entity(
    tableName = "user_words",
    primaryKeys = ["wordLower", "languageCode"],
)
data class UserWordEntity(
    val wordLower: String,
    val languageCode: String,
    val displayWord: String,
    val count: Int,
    val trusted: Boolean,
    val lastUsedMs: Long,
)

@Entity(
    tableName = "user_bigrams",
    primaryKeys = ["prevLower", "nextLower", "languageCode"],
)
data class UserBigramEntity(
    val prevLower: String,
    val nextLower: String,
    val languageCode: String,
    val count: Int,
    val lastUsedMs: Long,
)

@Entity(
    tableName = "rejected_corrections",
    primaryKeys = ["typedLower", "rejectedTargetLower", "languageCode"],
)
data class RejectedCorrectionEntity(
    val typedLower: String,
    val rejectedTargetLower: String,
    val languageCode: String,
    val count: Int,
    val lastRejectedMs: Long,
)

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

@Dao
interface PersonalDictionaryDao {
    @Query("SELECT * FROM user_words ORDER BY lastUsedMs DESC LIMIT :limit")
    suspend fun getAllWords(limit: Int = 5000): List<UserWordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWord(entity: UserWordEntity)

    @Query("DELETE FROM user_words WHERE rowid NOT IN (SELECT rowid FROM user_words ORDER BY trusted DESC, count DESC, lastUsedMs DESC LIMIT :maxWords)")
    suspend fun trimWords(maxWords: Int = 5000)

    @Query("SELECT * FROM user_bigrams ORDER BY lastUsedMs DESC LIMIT :limit")
    suspend fun getAllBigrams(limit: Int = 8000): List<UserBigramEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBigram(entity: UserBigramEntity)

    @Query("DELETE FROM user_bigrams WHERE rowid NOT IN (SELECT rowid FROM user_bigrams ORDER BY count DESC, lastUsedMs DESC LIMIT :maxBigrams)")
    suspend fun trimBigrams(maxBigrams: Int = 8000)

    @Query("SELECT * FROM rejected_corrections ORDER BY lastRejectedMs DESC LIMIT :limit")
    suspend fun getAllRejections(limit: Int = 2000): List<RejectedCorrectionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRejection(entity: RejectedCorrectionEntity)

    @Query("DELETE FROM user_words")
    suspend fun clearWords()

    @Query("DELETE FROM user_bigrams")
    suspend fun clearBigrams()

    @Query("DELETE FROM rejected_corrections")
    suspend fun clearRejections()
}

@Database(
    entities = [
        ClipboardItemEntity::class,
        RecentEmojiEntity::class,
        UserWordEntity::class,
        UserBigramEntity::class,
        RejectedCorrectionEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class KlaviaDatabase : RoomDatabase() {
    abstract fun clipboardDao(): ClipboardDao
    abstract fun recentEmojiDao(): RecentEmojiDao
    abstract fun personalDictionaryDao(): PersonalDictionaryDao

    companion object {
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `user_words` (
                        `wordLower` TEXT NOT NULL,
                        `languageCode` TEXT NOT NULL,
                        `displayWord` TEXT NOT NULL,
                        `count` INTEGER NOT NULL,
                        `trusted` INTEGER NOT NULL,
                        `lastUsedMs` INTEGER NOT NULL,
                        PRIMARY KEY(`wordLower`, `languageCode`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `user_bigrams` (
                        `prevLower` TEXT NOT NULL,
                        `nextLower` TEXT NOT NULL,
                        `languageCode` TEXT NOT NULL,
                        `count` INTEGER NOT NULL,
                        `lastUsedMs` INTEGER NOT NULL,
                        PRIMARY KEY(`prevLower`, `nextLower`, `languageCode`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `rejected_corrections` (
                        `typedLower` TEXT NOT NULL,
                        `rejectedTargetLower` TEXT NOT NULL,
                        `languageCode` TEXT NOT NULL,
                        `count` INTEGER NOT NULL,
                        `lastRejectedMs` INTEGER NOT NULL,
                        PRIMARY KEY(`typedLower`, `rejectedTargetLower`, `languageCode`)
                    )
                    """.trimIndent(),
                )
            }
        }

        fun create(credentialEncryptedContext: Context): KlaviaDatabase {
            return Room.databaseBuilder(
                credentialEncryptedContext.applicationContext,
                KlaviaDatabase::class.java,
                "klavia_personal.db",
            )
                .addMigrations(MIGRATION_2_3)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}

class RoomPersonalStore(
    private val db: KlaviaDatabase,
) : PersonalStore {

    override suspend fun insertClipboardItem(text: String, nowMs: Long, maxItems: Int, retentionHours: Int) {
        val trimmed = if (text.length > MAX_STORED_CLIP_CHARS) {
            text.substring(0, MAX_STORED_CLIP_CHARS)
        } else {
            text
        }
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

    override suspend fun loadPersonalDictionary(): PersonalDictionarySnapshot {
        val dao = db.personalDictionaryDao()
        return PersonalDictionarySnapshot(
            words = dao.getAllWords().map {
                StoredUserWord(it.wordLower, it.languageCode, it.displayWord, it.count, it.trusted, it.lastUsedMs)
            },
            bigrams = dao.getAllBigrams().map {
                StoredUserBigram(it.prevLower, it.nextLower, it.languageCode, it.count, it.lastUsedMs)
            },
            rejections = dao.getAllRejections().map {
                StoredRejectedCorrection(it.typedLower, it.rejectedTargetLower, it.languageCode, it.count, it.lastRejectedMs)
            },
        )
    }

    override suspend fun upsertUserWord(entry: StoredUserWord) {
        val dao = db.personalDictionaryDao()
        dao.upsertWord(
            UserWordEntity(
                wordLower = entry.wordLower,
                languageCode = entry.languageCode,
                displayWord = entry.displayWord,
                count = entry.count,
                trusted = entry.trusted,
                lastUsedMs = entry.lastUsedMs,
            ),
        )
        if (entry.count % 25 == 0) {
            dao.trimWords()
        }
    }

    override suspend fun upsertUserBigram(entry: StoredUserBigram) {
        val dao = db.personalDictionaryDao()
        dao.upsertBigram(
            UserBigramEntity(
                prevLower = entry.prevLower,
                nextLower = entry.nextLower,
                languageCode = entry.languageCode,
                count = entry.count,
                lastUsedMs = entry.lastUsedMs,
            ),
        )
        if (entry.count % 25 == 0) {
            dao.trimBigrams()
        }
    }

    override suspend fun upsertRejectedCorrection(entry: StoredRejectedCorrection) {
        db.personalDictionaryDao().upsertRejection(
            RejectedCorrectionEntity(
                typedLower = entry.typedLower,
                rejectedTargetLower = entry.rejectedTargetLower,
                languageCode = entry.languageCode,
                count = entry.count,
                lastRejectedMs = entry.lastRejectedMs,
            ),
        )
    }

    override suspend fun clearPersonalDictionary() {
        val dao = db.personalDictionaryDao()
        dao.clearWords()
        dao.clearBigrams()
        dao.clearRejections()
    }

    companion object {
        // 200k chars (~200-400 KB UTF-8): 50x bigger than the old 4k limit while safely below SQLite's 2 MB CursorWindow
        internal const val MAX_STORED_CLIP_CHARS = 200_000
    }
}
