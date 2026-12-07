package dev.klavia.engine.glide

import dev.klavia.core.layout.KeyboardLayoutBuilder
import dev.klavia.core.model.FieldContext
import dev.klavia.core.model.ImeActionType
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.core.model.KeyboardLayer
import dev.klavia.core.model.ShiftState
import dev.klavia.dictcompiler.CorpusParser
import dev.klavia.dictcompiler.KdictCompiler
import dev.klavia.engine.dict.DictionaryRepository
import dev.klavia.engine.dict.GlidePoint
import dev.klavia.engine.dict.KdictReader
import dev.klavia.engine.dict.StaticDictionary
import dev.klavia.engine.dict.UserDictionarySource
import dev.klavia.engine.dict.UserWordEntry
import dev.klavia.engine.geometry.LayoutGeometry
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class Shark2GlideDecoderTest {

    companion object {
        private lateinit var ruDict: StaticDictionary
        private lateinit var enDict: StaticDictionary
        private lateinit var ruGeo: LayoutGeometry
        private lateinit var enGeo: LayoutGeometry

        @JvmStatic
        @BeforeClass
        fun setUp() {
            val root = findRepoRoot()
            ruDict = compileAndRead("ru", File(root, "dict-compiler/corpora/ru_corpus.txt"))
            enDict = compileAndRead("en", File(root, "dict-compiler/corpora/en_corpus.txt"))
            ruGeo = LayoutGeometry.fromLayout(
                KeyboardLayoutBuilder.build(
                    KeyboardLanguage.RU, KeyboardLayer.LETTERS, ShiftState.OFF,
                    showNumberRow = false, ImeActionType.ENTER, FieldContext.NORMAL,
                ),
            )
            enGeo = LayoutGeometry.fromLayout(
                KeyboardLayoutBuilder.build(
                    KeyboardLanguage.EN, KeyboardLayer.LETTERS, ShiftState.OFF,
                    showNumberRow = false, ImeActionType.ENTER, FieldContext.NORMAL,
                ),
            )
        }

        private fun compileAndRead(lang: String, corpusFile: File): StaticDictionary {
            val corpus = corpusFile.bufferedReader(Charsets.UTF_8).use { CorpusParser.parse(it) }
            val baos = ByteArrayOutputStream()
            KdictCompiler.compile(lang, corpus, baos)
            return KdictReader.read(ByteArrayInputStream(baos.toByteArray()))
        }

        private fun findRepoRoot(): File {
            var cur = File(System.getProperty("user.dir") ?: ".")
            while (!File(cur, "dict-compiler/corpora").exists() && cur.parentFile != null) {
                cur = cur.parentFile
            }
            return cur
        }
    }

    private val emptyUser = object : UserDictionarySource {
        override fun lookupPrefix(prefix: String, language: KeyboardLanguage, limit: Int): List<UserWordEntry> = emptyList()
        override fun lookupExact(word: String, language: KeyboardLanguage): UserWordEntry? = null
        override fun nextWords(previousWord: String, language: KeyboardLanguage, limit: Int): List<String> = emptyList()
    }

    private fun buildDecoder(): Shark2GlideDecoder {
        val repo = object : DictionaryRepository {
            override fun dictionaryFor(language: KeyboardLanguage): StaticDictionary =
                if (language == KeyboardLanguage.RU) ruDict else enDict

            override fun geometryFor(language: KeyboardLanguage): LayoutGeometry =
                if (language == KeyboardLanguage.RU) ruGeo else enGeo
        }
        return Shark2GlideDecoder(repo, emptyUser)
    }

    /**
     * Simulates a human swipe across a word with slight jitter between keys.
     */
    private fun simulateSwipe(word: String, geo: LayoutGeometry): List<GlidePoint> {
        val centers = word.lowercase().mapNotNull { ch ->
            geo.keyCenter(if (ch == 'ё') 'е' else ch)
        }
        val pts = mutableListOf<GlidePoint>()
        for (i in 0 until centers.size - 1) {
            val a = centers[i]
            val b = centers[i + 1]
            for (step in 0 until 6) {
                val t = step / 6f
                pts += GlidePoint(
                    x = a.x + (b.x - a.x) * t + 0.008f * ((i + step) % 3 - 1),
                    y = a.y + (b.y - a.y) * t + 0.008f * ((i * 2 + step) % 3 - 1),
                )
            }
        }
        pts += centers.last()
        return pts
    }

    @Test
    fun decodesRussianAndEnglishSwipesAccuratelyWithinLatencyBudget() {
        val decoder = buildDecoder()

        val ruTargets = listOf("привет", "спасибо", "сегодня", "хорошо", "работа")
        // Warm up template index once
        decoder.decode(simulateSwipe("привет", ruGeo), null, KeyboardLanguage.RU, ruGeo, true, true)

        for (target in ruTargets) {
            val path = simulateSwipe(target, ruGeo)
            val startNs = System.nanoTime()
            val results = decoder.decode(path, null, KeyboardLanguage.RU, ruGeo, true, true)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
            assertTrue(
                "Expected '$target' in top-3 RU glide results, got ${results.map { it.word }}",
                results.any { it.word.equals(target, ignoreCase = true) },
            )
            assertTrue("RU glide decode for '$target' took ${elapsedMs}ms (> 50ms budget in JVM)", elapsedMs < 50.0)
        }

        val enTargets = listOf("hello", "morning", "keyboard", "thanks", "tomorrow")
        decoder.decode(simulateSwipe("hello", enGeo), null, KeyboardLanguage.EN, enGeo, true, true)
        for (target in enTargets) {
            val path = simulateSwipe(target, enGeo)
            val startNs = System.nanoTime()
            val results = decoder.decode(path, null, KeyboardLanguage.EN, enGeo, true, true)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
            assertTrue(
                "Expected '$target' in top-3 EN glide results, got ${results.map { it.word }}",
                results.any { it.word.equals(target, ignoreCase = true) },
            )
            assertTrue("EN glide decode for '$target' took ${elapsedMs}ms (> 50ms budget in JVM)", elapsedMs < 50.0)
        }
    }

    @Test
    fun hotSwappingToSmallerDictionaryRebuildsTemplateIndexWithoutOutOfBoundsCrash() {
        var activeDict: StaticDictionary = ruDict
        val swappableRepo = object : DictionaryRepository {
            override fun dictionaryFor(language: KeyboardLanguage): StaticDictionary = activeDict
            override fun geometryFor(language: KeyboardLanguage): LayoutGeometry = ruGeo
        }
        val decoder = Shark2GlideDecoder(swappableRepo, emptyUser)

        // Warm up with full 75k Russian dictionary (wordIds up to 14,999)
        val before = decoder.decode(simulateSwipe("привет", ruGeo), null, KeyboardLanguage.RU, ruGeo, false, false)
        assertTrue(before.any { it.word.equals("привет", ignoreCase = true) })

        // Swap to a tiny 2-word custom dictionary (simulates importing a small wordlist)
        activeDict = StaticDictionary(
            languageCode = "ru",
            words = arrayOf("привет", "пока"),
            frequencies = byteArrayOf(200.toByte(), 180.toByte()),
            flags = byteArrayOf(0, 0),
            bigramOffsets = intArrayOf(0, 0, 0),
            bigramTargets = IntArray(0),
            bigramWeights = ByteArray(0),
        )
        val after = decoder.decode(simulateSwipe("пока", ruGeo), null, KeyboardLanguage.RU, ruGeo, false, false)
        assertTrue(
            "Expected 'пока' after hot-swapping dictionary, got ${after.map { it.word }}",
            after.any { it.word.equals("пока", ignoreCase = true) },
        )
    }
}
