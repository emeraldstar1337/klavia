package dev.klavia.engine.dict

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream

data class BigramEdge(
    val nextWordId: Int,
    val weight: Int,
)

class StaticDictionary(
    val languageCode: String,
    val words: Array<String>,
    val frequencies: ByteArray,
    val flags: ByteArray,
    val bigrams: Map<Int, List<BigramEdge>>,
) {
    val size: Int get() = words.size

    val lowerWords: Array<String> = Array(words.size) { words[it].lowercase() }
    val foldedWords: Array<String> = Array(words.size) { foldText(lowerWords[it]) }

    private val exactIndex: HashMap<String, Int> = HashMap<String, Int>(words.size * 2).apply {
        for (i in lowerWords.indices) {
            putIfAbsent(lowerWords[i], i)
        }
    }

    private val foldedIndex: HashMap<String, IntArray> = run {
        val temp = HashMap<String, MutableList<Int>>(words.size)
        for (i in foldedWords.indices) {
            temp.getOrPut(foldedWords[i]) { ArrayList(1) }.add(i)
        }
        val result = HashMap<String, IntArray>(temp.size * 2)
        for ((k, list) in temp) {
            result[k] = list.toIntArray()
        }
        result
    }

    // Sorted word IDs ordered lexicographically by foldedWord for O(log N) prefix search
    private val sortedIdsByFolded: IntArray = words.indices
        .sortedBy { foldedWords[it] }
        .toIntArray()

    // Lazy SymSpell delete-1 index over top 45,000 most frequent words
    private val delete1Index: Map<String, IntArray> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val limit = minOf(words.size, 45_000)
        val buckets = HashMap<String, MutableList<Int>>(limit * 4)
        for (id in 0 until limit) {
            val w = foldedWords[id]
            val len = w.length
            if (len < 2 || len > 18) continue
            val sb = StringBuilder(len - 1)
            for (skip in 0 until len) {
                sb.setLength(0)
                sb.append(w, 0, skip)
                sb.append(w, skip + 1, len)
                val del = sb.toString()
                val list = buckets.getOrPut(del) { ArrayList(2) }
                if (list.size < 12 && (list.isEmpty() || list.last() != id)) {
                    list.add(id)
                }
            }
        }
        val compact = HashMap<String, IntArray>(buckets.size * 2)
        for ((k, v) in buckets) {
            compact[k] = v.toIntArray()
        }
        compact
    }

    fun frequency(id: Int): Int = frequencies[id].toInt() and 0xFF

    fun isOffensive(id: Int): Boolean = (flags[id].toInt() and KdictReader.FLAG_OFFENSIVE) != 0

    fun exactId(word: String): Int = exactIndex[word.lowercase()] ?: -1

    fun foldedIds(word: String): IntArray = foldedIndex[foldText(word.lowercase())] ?: IntArray(0)

    fun delete1Matches(deletedKey: String): IntArray = delete1Index[deletedKey] ?: IntArray(0)

    fun bigramsAfter(prevWord: String): List<BigramEdge> {
        val id = exactIndex[prevWord.lowercase()]
            ?: foldedIndex[foldText(prevWord.lowercase())]?.firstOrNull()
            ?: return emptyList()
        return bigrams[id].orEmpty()
    }

    fun prefixMatches(prefix: String, maxCandidates: Int = 24): IntArray {
        val norm = foldText(prefix.lowercase())
        if (norm.isEmpty()) return IntArray(0)

        var lo = 0
        var hi = sortedIdsByFolded.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (foldedWords[sortedIdsByFolded[mid]] < norm) lo = mid + 1 else hi = mid
        }

        val matches = ArrayList<Int>(maxCandidates)
        var i = lo
        val scanCap = 400
        var scanned = 0
        while (i < sortedIdsByFolded.size && scanned < scanCap) {
            val id = sortedIdsByFolded[i]
            if (!foldedWords[id].startsWith(norm)) break
            matches.add(id)
            i++
            scanned++
        }
        matches.sortByDescending { frequency(it) }
        val count = minOf(matches.size, maxCandidates)
        return IntArray(count) { matches[it] }
    }

    companion object {
        fun foldText(s: String): String =
            if (s.indexOf('ё') >= 0) s.replace('ё', 'е') else s
    }
}

object KdictReader {
    private const val MAGIC = 0x4B444354 // "KDCT"
    private const val SUPPORTED_VERSION = 1
    const val FLAG_OFFENSIVE = 1

    fun read(input: InputStream): StaticDictionary {
        DataInputStream(BufferedInputStream(input)).use { dis ->
            val magic = dis.readInt()
            require(magic == MAGIC) { "Invalid .kdict magic: 0x${magic.toString(16)}" }
            val version = dis.readShort().toInt()
            require(version == SUPPORTED_VERSION) { "Unsupported .kdict version: $version" }
            val lang = dis.readUTF()
            val wordCount = dis.readInt()
            require(wordCount in 0..1_000_000) { "Unreasonable word count: $wordCount" }

            val words = Array(wordCount) { "" }
            val freqs = ByteArray(wordCount)
            val flags = ByteArray(wordCount)
            for (i in 0 until wordCount) {
                words[i] = dis.readUTF()
                freqs[i] = dis.readByte()
                flags[i] = dis.readByte()
            }

            val bigramCount = dis.readInt()
            val bigramMap = HashMap<Int, MutableList<BigramEdge>>()
            for (i in 0 until bigramCount) {
                val prevId = dis.readInt()
                val nextId = dis.readInt()
                val weight = dis.readUnsignedByte()
                if (prevId in 0 until wordCount && nextId in 0 until wordCount) {
                    bigramMap.getOrPut(prevId) { ArrayList(3) }.add(BigramEdge(nextId, weight))
                }
            }

            return StaticDictionary(
                languageCode = lang,
                words = words,
                frequencies = freqs,
                flags = flags,
                bigrams = bigramMap,
            )
        }
    }
}
