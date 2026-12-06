package dev.klavia.ime.ui.panels

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Memory-mapped reader for Klavia's bundled Android 17 Noto 3D Emoji pack (`assets/emojis/noto3d.kemo`).
 * Renders all 1,721 Unicode 18.0 emojis in Google's Android 17 3D style on every Android version (API 26+),
 * independent of the host device's system emoji font, with zero HarfBuzz shaping overhead and O(1) LRU cache hits.
 */
class Noto3dEmojiPack(context: Context) {

    private val appContext = context.applicationContext
    private val cache = LruCache<String, ImageBitmap>(180)

    private val _allEmojis = MutableStateFlow(EmojiData.fallbackEmojis)
    val allEmojis: StateFlow<List<String>> = _allEmojis.asStateFlow()

    @Volatile
    private var entries: List<EmojiEntry> = emptyList()

    @Volatile
    private var indexByEmoji: Map<String, EmojiEntry> = emptyMap()

    @Volatile
    private var mappedBuffer: ByteBuffer? = null

    @Volatile
    private var fallbackBytes: ByteArray? = null

    private var assetFd: AssetFileDescriptor? = null
    private val initialized = AtomicBoolean(false)

    private data class EmojiEntry(
        val emoji: String,
        val offset: Int,
        val length: Int,
    )

    fun startPreload(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            ensureInitialized()
            // Pre-decode the first 64 visible emojis (8 rows of 8) so opening EmojiPanel has 0ms Frame-1 pop-in
            val initialBatch = entries.take(64)
            for (entry in initialBatch) {
                if (cache.get(entry.emoji) == null) {
                    decodeEntry(entry)?.let { cache.put(entry.emoji, it) }
                }
            }
        }
    }

    fun getCachedBitmap(emoji: String): ImageBitmap? = cache.get(emoji)

    fun hasGlyph(emoji: String): Boolean = indexByEmoji.containsKey(emoji)

    suspend fun loadBitmap(emoji: String): ImageBitmap? {
        cache.get(emoji)?.let { return it }
        return withContext(Dispatchers.Default) {
            cache.get(emoji)?.let { return@withContext it }
            ensureInitialized()
            val entry = indexByEmoji[emoji] ?: return@withContext null
            decodeEntry(entry)?.also { cache.put(emoji, it) }
        }
    }

    fun trimCache() {
        runCatching { cache.evictAll() }
    }

    fun close() {
        runCatching { cache.evictAll() }
        runCatching { assetFd?.close() }
        assetFd = null
        mappedBuffer = null
        fallbackBytes = null
    }

    private fun ensureInitialized() {
        if (initialized.get()) return
        synchronized(this) {
            if (initialized.get()) return
            runCatching {
                val (buf, bytes) = openPayload()
                mappedBuffer = buf
                fallbackBytes = bytes

                val headerStream = if (buf != null) {
                    val headerBuf = buf.duplicate()
                    headerBuf.position(0)
                    ByteArrayInputStream(readSlice(headerBuf, 0, minOf(buf.capacity(), 256 * 1024)))
                } else {
                    ByteArrayInputStream(bytes!!)
                }

                DataInputStream(headerStream).use { dis ->
                    val magic = dis.readInt()
                    require(magic == MAGIC) { "Invalid .kemo magic: 0x${magic.toString(16)}" }
                    val version = dis.readUnsignedShort()
                    require(version == VERSION) { "Unsupported .kemo version: $version" }
                    val count = dis.readUnsignedShort()

                    val list = ArrayList<EmojiEntry>(count)
                    val map = HashMap<String, EmojiEntry>(count * 2)
                    val strings = ArrayList<String>(count)
                    for (i in 0 until count) {
                        val utf8Len = dis.readUnsignedShort()
                        val strBytes = ByteArray(utf8Len)
                        dis.readFully(strBytes)
                        val emoji = String(strBytes, Charsets.UTF_8)
                        val offset = dis.readInt()
                        val length = dis.readInt()
                        val entry = EmojiEntry(emoji, offset, length)
                        list.add(entry)
                        map[emoji] = entry
                        strings.add(emoji)
                    }
                    entries = list
                    indexByEmoji = map
                    _allEmojis.value = strings
                }
            }
            initialized.set(true)
        }
    }

    private fun openPayload(): Pair<ByteBuffer?, ByteArray?> {
        return try {
            appContext.assets.openFd(ASSET_PATH).use { afd ->
                java.io.FileInputStream(afd.fileDescriptor).use { fis ->
                    val mapped = fis.channel.map(
                        FileChannel.MapMode.READ_ONLY,
                        afd.startOffset,
                        afd.declaredLength,
                    )
                    mapped to null
                }
            }
        } catch (_: Exception) {
            val all = appContext.assets.open(ASSET_PATH).use { it.readBytes() }
            null to all
        }
    }

    private fun decodeEntry(entry: EmojiEntry): ImageBitmap? {
        val raw = readBlob(entry.offset, entry.length) ?: return null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, opts) ?: return null
        return bmp.asImageBitmap()
    }

    private fun readBlob(offset: Int, length: Int): ByteArray? {
        if (length <= 0) return null
        val buf = mappedBuffer
        if (buf != null) {
            return readSlice(buf.duplicate(), offset, length)
        }
        val arr = fallbackBytes ?: return null
        if (offset < 0 || offset + length > arr.size) return null
        return arr.copyOfRange(offset, offset + length)
    }

    private fun readSlice(dup: ByteBuffer, offset: Int, length: Int): ByteArray {
        val out = ByteArray(length)
        dup.position(offset)
        dup.get(out, 0, length)
        return out
    }

    companion object {
        private const val ASSET_PATH = "emojis/noto3d.kemo"
        private const val MAGIC = 0x4B454D4F // "KEMO"
        private const val VERSION = 1
    }
}
