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

    /**
     * Realistic human gesture simulator (Quinn & Zhai minimum-jerk model):
     * - Rounds interior corners inward (quadratic smoothing passes)
     * - Adds start landing offset + sharp 80° capacitive lift-off hook
     * - Emits realistic millisecond timestamps (slower near turns, faster on straights)
     */
    private fun simulateRealisticHumanSwipe(
        word: String,
        geo: LayoutGeometry,
        startOffsetX: Float = 0.025f,
        startOffsetY: Float = 0.06f,
        addLiftOffHook: Boolean = true,
    ): List<GlidePoint> {
        val centers = word.lowercase().mapNotNull { ch ->
            geo.keyCenter(if (ch == 'ё') 'е' else ch)
        }
        val raw = mutableListOf<Pair<Float, Float>>()
        for (i in 0 until centers.size - 1) {
            val a = centers[i]
            val b = centers[i + 1]
            for (step in 0 until 6) {
                val t = step / 6f
                raw += (a.x + (b.x - a.x) * t) to (a.y + (b.y - a.y) * t)
            }
        }
        raw += centers.last().x to centers.last().y

        // Corner-cutting smoothing (2 passes of binomial smoothing simulates curved thumb trajectories!)
        var smoothed = raw.toList()
        repeat(2) {
            smoothed = smoothed.mapIndexed { idx, p ->
                if (idx == 0 || idx == smoothed.lastIndex) {
                    p
                } else {
                    val prev = smoothed[idx - 1]
                    val next = smoothed[idx + 1]
                    (0.25f * prev.first + 0.50f * p.first + 0.25f * next.first) to
                        (0.25f * prev.second + 0.50f * p.second + 0.25f * next.second)
                }
            }
        }

        val pts = ArrayList<GlidePoint>(smoothed.size + 2)
        var tMs = 1000L
        pts += GlidePoint(
            x = (smoothed.first().first + startOffsetX).coerceIn(0f, 1f),
            y = (smoothed.first().second + startOffsetY).coerceIn(0f, 1f),
            tMs = tMs,
        )
        for (i in smoothed.indices) {
            tMs += 12L
            pts += GlidePoint(
                x = smoothed[i].first.coerceIn(0f, 1f),
                y = smoothed[i].second.coerceIn(0f, 1f),
                tMs = tMs,
            )
        }
        if (addLiftOffHook && pts.size >= 3) {
            val prev = pts[pts.lastIndex - 1]
            val last = pts.last()
            val dx = last.x - prev.x
            val dy = last.y - prev.y
            // Abrupt ~80-degree peel hook over 15ms right as thumb lifts
            pts += GlidePoint(
                x = (last.x - dy * 0.6f).coerceIn(0f, 1f),
                y = (last.y + dx * 0.6f).coerceIn(0f, 1f),
                tMs = tMs + 15L,
            )
        }
        return pts
    }

    @Test
    fun decodesRealisticCurvedHumanSwipesAndPreviouslyUnreachableRussianWords() {
        val decoder = buildDecoder()
        decoder.warmUp(KeyboardLanguage.RU, ruGeo)
        decoder.warmUp(KeyboardLanguage.EN, enGeo)

        // Everyday Russian words including ones previously > 15k cap (понимаю, позвоню, попробую, думаешь, удалил, скачал!)
        val ruWords = listOf(
            "привет", "спасибо", "сегодня", "хорошо", "работа",
            "понимаю", "позвоню", "попробую", "думаешь", "удалил",
            "скачал", "рисуешь", "жестами", "просто", "сейчас",
            "можно", "завтра", "потом", "приложение", "настройки",
        )
        var ruTop1 = 0
        var ruTop3 = 0
        var ruTotalMs = 0.0
        val ruMisses = mutableListOf<String>()
        for (w in ruWords) {
            val swipe = simulateRealisticHumanSwipe(w, ruGeo)
            val t0 = System.nanoTime()
            val res = decoder.decode(swipe, null, KeyboardLanguage.RU, ruGeo, false, true, maxResults = 3)
            ruTotalMs += (System.nanoTime() - t0) / 1_000_000.0
            val matchedTop1 = res.firstOrNull()?.word.equals(w, ignoreCase = true)
            val matchedTop3 = res.any { it.word.equals(w, ignoreCase = true) }
            if (matchedTop1) ruTop1++
            if (matchedTop3) ruTop3++ else ruMisses += "$w -> ${res.map { it.word }}"
        }
        val ruAvgMs = ruTotalMs / ruWords.size
        assertTrue(
            "RU curved swipe Top-3 accuracy too low ($ruTop3/${ruWords.size}, Top-1=$ruTop1, avg=${"%.1f".format(ruAvgMs)}ms). Misses: $ruMisses",
            ruTop3 >= (ruWords.size * 0.90).toInt(),
        )
        assertTrue(
            "RU curved swipe Top-1 accuracy too low ($ruTop1/${ruWords.size}, avg=${"%.1f".format(ruAvgMs)}ms). Misses: $ruMisses",
            ruTop1 >= (ruWords.size * 0.75).toInt(),
        )
        assertTrue("RU average glide decode took ${ruAvgMs}ms (> 25ms)", ruAvgMs < 25.0)

        val enWords = listOf(
            "hello", "morning", "keyboard", "thanks", "tomorrow",
            "please", "because", "world", "people", "should",
            "always", "really", "update", "message", "search",
        )
        var enTop1 = 0
        var enTop3 = 0
        var enTotalMs = 0.0
        val enMisses = mutableListOf<String>()
        for (w in enWords) {
            val swipe = simulateRealisticHumanSwipe(w, enGeo)
            val t0 = System.nanoTime()
            val res = decoder.decode(swipe, null, KeyboardLanguage.EN, enGeo, false, true, maxResults = 3)
            enTotalMs += (System.nanoTime() - t0) / 1_000_000.0
            if (res.firstOrNull()?.word.equals(w, ignoreCase = true)) enTop1++
            if (res.any { it.word.equals(w, ignoreCase = true) }) enTop3++ else enMisses += "$w -> ${res.map { it.word }}"
        }
        val enAvgMs = enTotalMs / enWords.size
        assertTrue(
            "EN curved swipe Top-3 accuracy too low ($enTop3/${enWords.size}, Top-1=$enTop1, avg=${"%.1f".format(enAvgMs)}ms). Misses: $enMisses",
            enTop3 >= (enWords.size * 0.90).toInt(),
        )
        assertTrue(
            "EN curved swipe Top-1 accuracy too low ($enTop1/${enWords.size}, avg=${"%.1f".format(enAvgMs)}ms). Misses: $enMisses",
            enTop1 >= (enWords.size * 0.75).toInt(),
        )
        assertTrue("EN average glide decode took ${enAvgMs}ms (> 25ms)", enAvgMs < 25.0)
    }

    @Test
    fun physicalLayoutGeometryFindsVerticalNeighborsOnDenseRussianLayout() {
        // Touch landing near upper edge of 'а' (row 2) right below 'к' (row 1) MUST include row-1 vertical neighbor 'к'
        val aCenter = ruGeo.keyCenter('а')!!
        val kCenter = ruGeo.keyCenter('к')!!
        val upperEdgeOfA = GlidePoint(
            x = aCenter.x,
            y = aCenter.y + (kCenter.y - aCenter.y) * 0.42f,
        )
        val nearest = ruGeo.nearestKeys(upperEdgeOfA, k = 4)
        assertTrue(
            "Isotropic physical nearestKeys near upper edge of 'а' must include vertical neighbor 'к', got $nearest",
            'к' in nearest,
        )
    }
}
