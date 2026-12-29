package dev.klavia.engine.dict

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.util.Arrays

data class BigramEdge(
    val nextWordId: Int,
    val weight: Int,
)

/**
 * Compact zero-object flat-array Prefix Trie storing lowercase words with `ё` preserved distinctly.
 * Each node stores `maxSubtreeFreq` (0..255) for AOSP-style admissible branch-and-bound pruning
 * during both prefix completion and spatial beam search across 100% of the dictionary.
 */
class WordTrie private constructor(
    val nodeCount: Int,
    val nodeChar: CharArray,
    val firstChild: IntArray,
    val nextSibling: IntArray,
    val wordId: IntArray,
    val maxSubtreeFreq: ByteArray,
) {
    fun findChild(parent: Int, ch: Char): Int {
        var cur = firstChild[parent]
        while (cur >= 0) {
            if (nodeChar[cur] == ch) return cur
            cur = nextSibling[cur]
        }
        return -1
    }

    fun maxFreq(node: Int): Int = maxSubtreeFreq[node].toInt() and 0xFF

    /**
     * Collects top [maxCandidates] highest-frequency word IDs matching [prefixLower].
     * Asymmetric Cyrillic `е`/`ё`: typing `е` explores both `е` and `ё` subtrees;
     * explicitly typing `ё` pins strictly to `ё` subtrees.
     */
    fun topPrefixMatches(prefixLower: String, maxCandidates: Int): IntArray {
        if (prefixLower.isEmpty() || maxCandidates <= 0 || nodeCount <= 1) return IntArray(0)

        // Walk prefix allowing е -> {е, ё} branching (typically 1..4 active nodes)
        var frontier = IntArray(4)
        var frontierSize = 1
        frontier[0] = 0
        var nextFrontier = IntArray(8)

        for (pos in prefixLower.indices) {
            val ch = prefixLower[pos]
            var nextSize = 0
            for (i in 0 until frontierSize) {
                val u = frontier[i]
                var child = firstChild[u]
                while (child >= 0) {
                    val cc = nodeChar[child]
                    if (cc == ch || (ch == 'е' && cc == 'ё')) {
                        if (nextSize >= nextFrontier.size) {
                            nextFrontier = nextFrontier.copyOf(nextFrontier.size * 2)
                        }
                        nextFrontier[nextSize++] = child
                    }
                    child = nextSibling[child]
                }
            }
            if (nextSize == 0) return IntArray(0)
            val tmp = frontier
            frontier = nextFrontier
            nextFrontier = tmp
            frontierSize = nextSize
        }

        // Max-heap best-first traversal ordered by maxSubtreeFreq (high frequency first)
        var hNodes = IntArray(64)
        var hKeys = IntArray(64)
        var heapSize = 0

        fun pushGrowable(node: Int, freq: Int) {
            if (heapSize >= hNodes.size) {
                val newCap = hNodes.size * 2
                hNodes = hNodes.copyOf(newCap)
                hKeys = hKeys.copyOf(newCap)
            }
            val key = freq
            var idx = heapSize++
            hNodes[idx] = node
            hKeys[idx] = key
            while (idx > 0) {
                val parent = (idx - 1) ushr 1
                if (hKeys[parent] >= hKeys[idx]) break
                val tn = hNodes[parent]; hNodes[parent] = hNodes[idx]; hNodes[idx] = tn
                val tk = hKeys[parent]; hKeys[parent] = hKeys[idx]; hKeys[idx] = tk
                idx = parent
            }
        }

        fun popNode(): Int {
            val top = hNodes[0]
            heapSize--
            if (heapSize > 0) {
                hNodes[0] = hNodes[heapSize]
                hKeys[0] = hKeys[heapSize]
                var idx = 0
                while (true) {
                    val left = (idx shl 1) + 1
                    if (left >= heapSize) break
                    val right = left + 1
                    val best = if (right < heapSize && hKeys[right] > hKeys[left]) right else left
                    if (hKeys[idx] >= hKeys[best]) break
                    val tn = hNodes[idx]; hNodes[idx] = hNodes[best]; hNodes[best] = tn
                    val tk = hKeys[idx]; hKeys[idx] = hKeys[best]; hKeys[best] = tk
                    idx = best
                }
            }
            return top
        }

        for (i in 0 until frontierSize) {
            val u = frontier[i]
            pushGrowable(u, maxFreq(u))
        }

        val out = IntArray(maxCandidates)
        var outCount = 0
        var expanded = 0
        val maxExpansions = maxCandidates * 24

        while (heapSize > 0 && outCount < maxCandidates && expanded < maxExpansions) {
            val u = popNode()
            expanded++
            val wid = wordId[u]
            if (wid >= 0) {
                out[outCount++] = wid
                if (outCount >= maxCandidates) break
            }
            var child = firstChild[u]
            while (child >= 0) {
                pushGrowable(child, maxFreq(child))
                child = nextSibling[child]
            }
        }
        return if (outCount == out.size) out else out.copyOf(outCount)
    }

    companion object {
        fun build(lowerWords: Array<String>, frequencies: ByteArray): WordTrie {
            val initialCap = (lowerWords.size * 3).coerceAtLeast(128)
            var nodeChar = CharArray(initialCap)
            var firstChild = IntArray(initialCap) { -1 }
            var nextSibling = IntArray(initialCap) { -1 }
            var wordId = IntArray(initialCap) { -1 }
            var maxSubtreeFreq = ByteArray(initialCap)
            var count = 1 // node 0 = root

            fun ensureCapacity(needed: Int) {
                if (needed <= nodeChar.size) return
                val newCap = maxOf(needed, nodeChar.size + (nodeChar.size ushr 1))
                val oldSize = nodeChar.size
                nodeChar = nodeChar.copyOf(newCap)
                firstChild = firstChild.copyOf(newCap).also { Arrays.fill(it, oldSize, newCap, -1) }
                nextSibling = nextSibling.copyOf(newCap).also { Arrays.fill(it, oldSize, newCap, -1) }
                wordId = wordId.copyOf(newCap).also { Arrays.fill(it, oldSize, newCap, -1) }
                maxSubtreeFreq = maxSubtreeFreq.copyOf(newCap)
            }

            for (id in lowerWords.indices) {
                val w = lowerWords[id]
                if (w.isEmpty()) continue
                val freq = frequencies[id].toInt() and 0xFF
                if (freq > (maxSubtreeFreq[0].toInt() and 0xFF)) {
                    maxSubtreeFreq[0] = freq.toByte()
                }
                var u = 0
                for (i in w.indices) {
                    val c = w[i]
                    var prev = -1
                    var cur = firstChild[u]
                    while (cur >= 0) {
                        if (nodeChar[cur] == c) break
                        prev = cur
                        cur = nextSibling[cur]
                    }
                    if (cur < 0) {
                        ensureCapacity(count + 1)
                        val created = count++
                        nodeChar[created] = c
                        maxSubtreeFreq[created] = freq.toByte()
                        if (prev < 0) {
                            firstChild[u] = created
                        } else {
                            nextSibling[prev] = created
                        }
                        cur = created
                    } else if (freq > (maxSubtreeFreq[cur].toInt() and 0xFF)) {
                        maxSubtreeFreq[cur] = freq.toByte()
                    }
                    u = cur
                }
                if (wordId[u] < 0) {
                    wordId[u] = id
                }
            }

            return WordTrie(
                nodeCount = count,
                nodeChar = nodeChar.copyOf(count),
                firstChild = firstChild.copyOf(count),
                nextSibling = nextSibling.copyOf(count),
                wordId = wordId.copyOf(count),
                maxSubtreeFreq = maxSubtreeFreq.copyOf(count),
            )
        }
    }
}

class StaticDictionary(
    val languageCode: String,
    val words: Array<String>,
    val frequencies: ByteArray,
    val flags: ByteArray,
    @PublishedApi internal val bigramOffsets: IntArray,
    @PublishedApi internal val bigramTargets: IntArray,
    @PublishedApi internal val bigramWeights: ByteArray,
) {
    val size: Int get() = words.size
    val bigramCount: Int get() = bigramTargets.size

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

    /**
     * Compact flat-array prefix Trie over 100% of dictionary words (pre-warmed on Dispatchers.IO).
     * Replaces the memory-heavy 36k-capped delete1Index HashMap and powers both O(L) prefix completions
     * and full-vocabulary spatial beam search.
     */
    val trie: WordTrie by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        WordTrie.build(lowerWords, frequencies)
    }

    /** Pre-warms lazy indexes on a background thread to avoid Main-thread latency on first keystroke. */
    fun warmUp() {
        trie.nodeCount
    }

    fun frequency(id: Int): Int = frequencies[id].toInt() and 0xFF

    fun isOffensive(id: Int): Boolean = (flags[id].toInt() and KdictReader.FLAG_OFFENSIVE) != 0

    fun exactId(word: String): Int = exactIndex[word.lowercase()] ?: -1

    fun foldedIds(word: String): IntArray = foldedIndex[foldText(word.lowercase())] ?: IntArray(0)

    /** Zero-allocation CSR lookup of bigram weight (0 if absent, 1..255 if present). */
    fun bigramWeight(prevWordId: Int, nextWordId: Int): Int {
        if (prevWordId < 0 || prevWordId >= words.size) return 0
        val start = bigramOffsets[prevWordId]
        val end = bigramOffsets[prevWordId + 1]
        for (i in start until end) {
            if (bigramTargets[i] == nextWordId) {
                return bigramWeights[i].toInt() and 0xFF
            }
        }
        return 0
    }

    /** Zero-allocation CSR iteration over outgoing bigrams sorted by descending weight. */
    inline fun forEachBigramAfter(prevWord: String, action: (nextWordId: Int, weight: Int) -> Unit) {
        val prevId = resolveWordId(prevWord)
        if (prevId < 0) return
        val start = bigramOffsets[prevId]
        val end = bigramOffsets[prevId + 1]
        for (i in start until end) {
            action(bigramTargets[i], bigramWeights[i].toInt() and 0xFF)
        }
    }

    fun resolveWordId(word: String): Int {
        val low = word.lowercase()
        exactIndex[low]?.let { return it }
        return foldedIndex[foldText(low)]?.firstOrNull() ?: -1
    }

    fun bigramsAfter(prevWord: String): List<BigramEdge> {
        val prevId = resolveWordId(prevWord)
        if (prevId < 0) return emptyList()
        val start = bigramOffsets[prevId]
        val end = bigramOffsets[prevId + 1]
        if (start >= end) return emptyList()
        val list = ArrayList<BigramEdge>(end - start)
        for (i in start until end) {
            list.add(BigramEdge(bigramTargets[i], bigramWeights[i].toInt() and 0xFF))
        }
        return list
    }

    fun prefixMatches(prefix: String, maxCandidates: Int = 24): IntArray {
        val lower = prefix.lowercase()
        if (lower.isEmpty()) return IntArray(0)
        return trie.topPrefixMatches(lower, maxCandidates)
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
        DataInputStream(BufferedInputStream(input, 32 * 1024)).use { dis ->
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
            require(bigramCount in 0..2_000_000) { "Unreasonable bigram count: $bigramCount" }

            // Read into flat CSR primitive arrays (zero boxed HashMap/BigramEdge allocations!)
            val rawPrev = IntArray(bigramCount)
            val rawNext = IntArray(bigramCount)
            val rawWeight = ByteArray(bigramCount)
            val counts = IntArray(wordCount)
            var validCount = 0

            for (i in 0 until bigramCount) {
                val p = dis.readInt()
                val n = dis.readInt()
                val w = dis.readByte()
                if (p in 0 until wordCount && n in 0 until wordCount) {
                    rawPrev[validCount] = p
                    rawNext[validCount] = n
                    rawWeight[validCount] = w
                    counts[p]++
                    validCount++
                }
            }

            val offsets = IntArray(wordCount + 1)
            var running = 0
            for (i in 0 until wordCount) {
                offsets[i] = running
                running += counts[i]
            }
            offsets[wordCount] = running

            val writePos = offsets.copyOf(wordCount)
            val targets = IntArray(validCount)
            val weights = ByteArray(validCount)
            for (i in 0 until validCount) {
                val p = rawPrev[i]
                val idx = writePos[p]++
                targets[idx] = rawNext[i]
                weights[idx] = rawWeight[i]
            }

            return StaticDictionary(
                languageCode = lang,
                words = words,
                frequencies = freqs,
                flags = flags,
                bigramOffsets = offsets,
                bigramTargets = targets,
                bigramWeights = weights,
            )
        }
    }
}
