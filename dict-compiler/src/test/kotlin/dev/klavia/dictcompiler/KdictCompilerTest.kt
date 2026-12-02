package dev.klavia.dictcompiler

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream

class KdictCompilerTest {

    @Test
    fun parsesWordsFlagsCyrillicYoAndBigrams() {
        val sample = """
            # Comment line
            W	привет	240	0
            W	как	250	0
            W	ёлка	180	0
            W	ругань	120	1
            B	привет	как	240
            B	привет	неизвестное	200
        """.trimIndent()

        val corpus = CorpusParser.parse(sample.reader())

        assertEquals(4, corpus.words.size)
        assertEquals("ёлка", corpus.words.first { it.word == "ёлка" }.word)
        assertTrue(corpus.words.first { it.word == "ругань" }.isOffensive)
        assertFalse(corpus.words.first { it.word == "привет" }.isOffensive)
        assertEquals(1, corpus.bigrams.size)
        assertEquals("привет", corpus.bigrams[0].prevWord)
        assertEquals("как", corpus.bigrams[0].nextWord)
        assertEquals(240, corpus.bigrams[0].weight)
    }

    @Test
    fun compilesDeterministicBinaryKdictV1WithHeaderWordsAndBigrams() {
        val sample = """
            W	привет	240	0
            W	как	250	0
            W	дела	235	0
            W	мат	90	1
            B	привет	как	240
            B	как	дела	250
        """.trimIndent()

        val corpus = CorpusParser.parse(sample.reader())
        val out1 = ByteArrayOutputStream()
        val out2 = ByteArrayOutputStream()
        KdictCompiler.compile("ru", corpus, out1)
        KdictCompiler.compile("ru", corpus, out2)

        val bytes = out1.toByteArray()
        assertArrayEquals("Compiler output must be deterministic", bytes, out2.toByteArray())

        val input = DataInputStream(ByteArrayInputStream(bytes))
        assertEquals(KdictFormat.MAGIC, input.readInt())
        assertEquals(KdictFormat.VERSION, input.readShort().toInt())
        assertEquals("ru", input.readUTF())
        assertEquals(4, input.readInt())

        val decodedWords = mutableListOf<Triple<String, Int, Int>>()
        repeat(4) {
            val w = input.readUTF()
            val freq = input.readUnsignedByte()
            val flags = input.readUnsignedByte()
            decodedWords += Triple(w, freq, flags)
        }
        assertEquals(4, decodedWords.size)
        val offensiveEntry = decodedWords.first { it.first == "мат" }
        assertEquals(KdictFormat.FLAG_OFFENSIVE, offensiveEntry.third and KdictFormat.FLAG_OFFENSIVE)

        val bigramCount = input.readInt()
        assertEquals(2, bigramCount)
    }
}
