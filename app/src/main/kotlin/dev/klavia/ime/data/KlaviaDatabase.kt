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

data class ClipboardItemModel(
    val id: Long,
    val text: String,
    val createdAtMs: Long,
    val isPinned: Boolean,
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
        ClipboardItemEntity::class,
        RecentEmojiEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class KlaviaDatabase : RoomDatabase() {
    abstract fun clipboardDao(): ClipboardDao
    abstract fun recentEmojiDao(): RecentEmojiDao

    companion object {
        fun create(credentialEncryptedContext: Context): KlaviaDatabase {
            return Room.databaseBuilder(
                credentialEncryptedContext.applicationContext,
                KlaviaDatabase::class.java,
                "klavia_personal.db",
            )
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

    companion object {
        // 200k chars (~200-400 KB UTF-8): 50x bigger than the old 4k limit while safely below SQLite's 2 MB CursorWindow
        internal const val MAX_STORED_CLIP_CHARS = 200_000
    }
}
