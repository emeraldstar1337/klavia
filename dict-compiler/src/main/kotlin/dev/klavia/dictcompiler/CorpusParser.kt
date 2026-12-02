package dev.klavia.dictcompiler

import java.io.BufferedReader
import java.io.Reader

object CorpusParser {

    fun parse(reader: Reader): ParsedCorpus {
        val wordMap = LinkedHashMap<String, CorpusWord>()
        val rawBigrams = mutableListOf<CorpusBigram>()

        BufferedReader(reader).useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val parts = line.split('\t')
                when (parts[0]) {
                    "W" -> if (parts.size >= 4) {
                        val w = parts[1].trim()
                        val freq = parts[2].toIntOrNull()?.coerceIn(1, 255) ?: continue
                        val flags = parts[3].toIntOrNull() ?: 0
                        if (w.isNotEmpty()) {
                            val key = w.lowercase()
                            val existing = wordMap[key]
                            if (existing == null || freq > existing.frequency) {
                                wordMap[key] = CorpusWord(
                                    word = w,
                                    frequency = freq,
                                    isOffensive = (flags and KdictFormat.FLAG_OFFENSIVE) != 0,
                                )
                            }
                        }
                    }
                    "B" -> if (parts.size >= 4) {
                        val prev = parts[1].trim()
                        val next = parts[2].trim()
                        val weight = parts[3].toIntOrNull()?.coerceIn(1, 255) ?: continue
                        if (prev.isNotEmpty() && next.isNotEmpty()) {
                            rawBigrams += CorpusBigram(prevWord = prev, nextWord = next, weight = weight)
                        }
                    }
                }
            }
        }

        // Canonical deterministic ordering: highest frequency first, tie-break alphabetically
        val sortedWords = wordMap.values.sortedWith(
            compareByDescending<CorpusWord> { it.frequency }.thenBy { it.word },
        )

        val validKeys = sortedWords.associate { it.word.lowercase() to it.word }
        val bigramBest = LinkedHashMap<Pair<String, String>, Int>()
        for (bi in rawBigrams) {
            val prevCanon = validKeys[bi.prevWord.lowercase()] ?: continue
            val nextCanon = validKeys[bi.nextWord.lowercase()] ?: continue
            val pair = prevCanon to nextCanon
            val prevWeight = bigramBest[pair]
            if (prevWeight == null || bi.weight > prevWeight) {
                bigramBest[pair] = bi.weight
            }
        }

        val sortedBigrams = bigramBest.entries
            .map { (pair, weight) -> CorpusBigram(pair.first, pair.second, weight) }
            .sortedWith(
                compareBy<CorpusBigram> { it.prevWord }
                    .thenByDescending { it.weight }
                    .thenBy { it.nextWord },
            )

        return ParsedCorpus(words = sortedWords, bigrams = sortedBigrams)
    }
}
