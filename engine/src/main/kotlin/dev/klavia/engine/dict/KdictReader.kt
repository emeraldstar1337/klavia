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

    // Precomputed top-24 highest-frequency word IDs for 1-char & 2-char prefixes (O(1) lookup, ~100 KB)
    private val shortPrefixTopIds: Map<String, IntArray> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val buckets = HashMap<String, MutableList<Int>>(1024)
        // Words in .kdict are already ordered by descending frequency, so first 24 per prefix are the top-24
        for (id in foldedWords.indices) {
            val w = foldedWords[id]
            if (w.isEmpty()) continue
            val p1 = w.substring(0, 1)
            val list1 = buckets.getOrPut(p1) { ArrayList(24) }
            if (list1.size < 24) list1.add(id)
            if (w.length >= 2) {
                val p2 = w.substring(0, 2)
                val list2 = buckets.getOrPut(p2) { ArrayList(24) }
                if (list2.size < 24) list2.add(id)
            }
        }
        val compact = HashMap<String, IntArray>(buckets.size * 2)
        for ((k, v) in buckets) compact[k] = v.toIntArray()
        compact
    }

    // Lazy SymSpell delete-1 index over top 20,000 most frequent words (lean RAM, pre-warmed on Dispatchers.IO)
    private val delete1Index: Map<String, IntArray> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val limit = minOf(words.size, 20_000)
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
                val list = buckets.getOrPut(del) { ArrayList(4) }
                val cap = when {
                    del.length <= 2 -> 40
                    del.length == 3 -> 24
                    else -> 12
                }
                if (list.size < cap && (list.isEmpty() || list.last() != id)) {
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

    /** Pre-warms lazy indexes on a background thread to avoid Main-thread latency on first keystroke. */
    fun warmUp() {
        shortPrefixTopIds.size
        delete1Index.size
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

        if (norm.length <= 2) {
            val cached = shortPrefixTopIds[norm] ?: return IntArray(0)
            return if (cached.size <= maxCandidates) cached else cached.copyOf(maxCandidates)
        }

        // Binary-search full [lo, hi) range of foldedWords starting with norm
        var lo = 0
        var hi = sortedIdsByFolded.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (foldedWords[sortedIdsByFolded[mid]] < norm) lo = mid + 1 else hi = mid
        }

        val upperBound = norm + '\uFFFF'
        var endLo = lo
        var endHi = sortedIdsByFolded.size
        while (endLo < endHi) {
            val mid = (endLo + endHi) ushr 1
            if (foldedWords[sortedIdsByFolded[mid]] <= upperBound) endLo = mid + 1 else endHi = mid
        }

        // Words in .kdict are sorted by descending frequency -> smallest word ID = highest frequency
        val best = IntArray(maxCandidates) { Int.MAX_VALUE }
        var filled = 0
        var maxInBest = Int.MAX_VALUE
        var maxIdx = 0

        for (i in lo until endLo) {
            val id = sortedIdsByFolded[i]
            if (!foldedWords[id].startsWith(norm)) continue
            if (filled < maxCandidates) {
                best[filled++] = id
                if (filled == maxCandidates) {
                    maxIdx = 0
                    maxInBest = best[0]
                    for (k in 1 until maxCandidates) {
                        if (best[k] > maxInBest) {
                            maxInBest = best[k]
                            maxIdx = k
                        }
                    }
                }
            } else if (id < maxInBest) {
                best[maxIdx] = id
                maxIdx = 0
                maxInBest = best[0]
                for (k in 1 until maxCandidates) {
                    if (best[k] > maxInBest) {
                        maxInBest = best[k]
                        maxIdx = k
                    }
                }
            }
        }

        val result = best.copyOf(filled)
        result.sort() // ascending ID == descending frequency
        return result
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
