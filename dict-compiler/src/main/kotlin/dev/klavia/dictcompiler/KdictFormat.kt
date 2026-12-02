package dev.klavia.dictcompiler

object KdictFormat {
    const val MAGIC: Int = 0x4B444354 // "KDCT"
    const val VERSION: Int = 1
    const val FLAG_OFFENSIVE: Int = 1
}

data class CorpusWord(
    val word: String,
    val frequency: Int,
    val isOffensive: Boolean,
)

data class CorpusBigram(
    val prevWord: String,
    val nextWord: String,
    val weight: Int,
)

data class ParsedCorpus(
    val words: List<CorpusWord>,
    val bigrams: List<CorpusBigram>,
)
