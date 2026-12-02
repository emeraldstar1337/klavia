package dev.klavia.dictcompiler

import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.OutputStream

object KdictCompiler {

    fun compile(
        languageCode: String,
        corpus: ParsedCorpus,
        output: OutputStream,
    ) {
        val wordIndex = HashMap<String, Int>(corpus.words.size * 2)
        corpus.words.forEachIndexed { idx, entry ->
            wordIndex[entry.word.lowercase()] = idx
        }

        val resolvedBigrams = corpus.bigrams.mapNotNull { bi ->
            val pId = wordIndex[bi.prevWord.lowercase()] ?: return@mapNotNull null
            val nId = wordIndex[bi.nextWord.lowercase()] ?: return@mapNotNull null
            Triple(pId, nId, bi.weight)
        }.sortedWith(compareBy<Triple<Int, Int, Int>> { it.first }.thenByDescending { it.third }.thenBy { it.second })

        DataOutputStream(BufferedOutputStream(output)).use { dos ->
            dos.writeInt(KdictFormat.MAGIC)
            dos.writeShort(KdictFormat.VERSION)
            dos.writeUTF(languageCode)
            dos.writeInt(corpus.words.size)

            for (entry in corpus.words) {
                dos.writeUTF(entry.word)
                dos.writeByte(entry.frequency.coerceIn(1, 255))
                val flags = if (entry.isOffensive) KdictFormat.FLAG_OFFENSIVE else 0
                dos.writeByte(flags)
            }

            dos.writeInt(resolvedBigrams.size)
            for ((prevId, nextId, weight) in resolvedBigrams) {
                dos.writeInt(prevId)
                dos.writeInt(nextId)
                dos.writeByte(weight.coerceIn(1, 255))
            }
            dos.flush()
        }
    }
}
