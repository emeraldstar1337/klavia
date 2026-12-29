package dev.klavia.engine.suggest

import dev.klavia.core.layout.KeyboardLayoutBuilder
import dev.klavia.core.model.FieldContext
import dev.klavia.core.model.ImeActionType
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.core.model.KeyboardLayer
import dev.klavia.core.model.ShiftState
import dev.klavia.dictcompiler.CorpusParser
import dev.klavia.dictcompiler.KdictCompiler
import dev.klavia.engine.dict.DictionaryRepository
import dev.klavia.engine.dict.KdictReader
import dev.klavia.engine.dict.StaticDictionary
import dev.klavia.engine.dict.TypedTouchPoint
import dev.klavia.engine.dict.UserDictionarySource
import dev.klavia.engine.dict.UserWordEntry
import dev.klavia.engine.geometry.LayoutGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class KlaviaSuggestionEngineTest {

    companion object {
        private lateinit var ruDict: StaticDictionary
        private lateinit var enDict: StaticDictionary
        private lateinit var ruGeo: LayoutGeometry
        private lateinit var enGeo: LayoutGeometry

        @JvmStatic
        @BeforeClass
        fun setUpDictionaries() {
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

    private class FakeUserDict(
        private val words: List<UserWordEntry> = emptyList(),
        private val bigrams: Map<String, List<String>> = emptyMap(),
        private val rejections: Set<Pair<String, String>> = emptySet(),
    ) : UserDictionarySource {
        override fun lookupPrefix(prefix: String, language: KeyboardLanguage, limit: Int): List<UserWordEntry> =
            words.filter { it.language == language && it.word.lowercase().startsWith(prefix.lowercase()) }.take(limit)

        override fun lookupExact(word: String, language: KeyboardLanguage): UserWordEntry? =
            words.firstOrNull { it.language == language && it.word.equals(word, ignoreCase = true) }

        override fun nextWords(previousWord: String, language: KeyboardLanguage, limit: Int): List<String> =
            bigrams[previousWord.lowercase()].orEmpty().take(limit)

        override fun isAutoCorrectRejected(typedWord: String, candidateWord: String, language: KeyboardLanguage): Boolean =
            (typedWord.lowercase() to candidateWord.lowercase()) in rejections
    }

    private fun buildEngine(userDict: UserDictionarySource = FakeUserDict()): KlaviaSuggestionEngine {
        val repo = object : DictionaryRepository {
            override fun dictionaryFor(language: KeyboardLanguage): StaticDictionary =
                if (language == KeyboardLanguage.RU) ruDict else enDict

            override fun geometryFor(language: KeyboardLanguage): LayoutGeometry =
                if (language == KeyboardLanguage.RU) ruGeo else enGeo
        }
        return KlaviaSuggestionEngine(repo, userDict)
    }

    @Test
    fun correctsRussianProximityTranspositionAndYoTypos() {
        val engine = buildEngine()

        // Adjacent key substitution on ЙЦУКЕН: н is next to е
        val privnt = engine.suggest("привнт", null, KeyboardLanguage.RU, allowUserHistory = true, hideOffensive = true)
        assertEquals("привет", privnt.candidates.first().word)
        assertTrue(privnt.shouldAutoCorrect)
        assertTrue("Verbatim typed text must stay available", privnt.candidates.any { it.word == "привнт" })

        // Transposition: сегодян -> сегодня
        val segodyan = engine.suggest("сегодян", null, KeyboardLanguage.RU, allowUserHistory = true, hideOffensive = true)
        assertEquals("сегодня", segodyan.candidates.first().word)

        // Cyrillic е/ё equivalence: елка -> ёлка
        val elka = engine.suggest("елка", null, KeyboardLanguage.RU, allowUserHistory = true, hideOffensive = true)
        assertTrue("Expected ёлка in suggestions: ${elka.candidates}", elka.candidates.any { it.word == "ёлка" })
    }

    @Test
    fun correctsEnglishTyposAndPreservesCapitalization() {
        val engine = buildEngine()

        val teh = engine.suggest("teh", null, KeyboardLanguage.EN, allowUserHistory = true, hideOffensive = true)
        assertEquals("the", teh.candidates.first().word)
        assertTrue(teh.shouldAutoCorrect)

        val helo = engine.suggest("Helo", null, KeyboardLanguage.EN, allowUserHistory = true, hideOffensive = true)
        assertEquals("Hello", helo.candidates.first().word)
    }

    @Test
    fun predictsNextWordFromBigramsInRuAndEn() {
        val engine = buildEngine()

        val afterKak = engine.suggest("", previousWord = "как", KeyboardLanguage.RU, allowUserHistory = true, hideOffensive = true)
        assertTrue("Expected 'дела' after 'как', got ${afterKak.candidates}", afterKak.candidates.any { it.word == "дела" })

        val afterThank = engine.suggest("", previousWord = "thank", KeyboardLanguage.EN, allowUserHistory = true, hideOffensive = true)
        assertEquals("you", afterThank.candidates.first().word)
    }

    @Test
    fun incognitoModeStrictlyIsolatesPersonalDictionaryReads() {
        val personal = FakeUserDict(
            words = listOf(UserWordEntry(word = "клавиатурщик", frequency = 250, language = KeyboardLanguage.RU)),
            bigrams = mapOf("секрет" to listOf("парольчик")),
        )
        val engine = buildEngine(personal)

        val normal = engine.suggest("клавиатурщ", null, KeyboardLanguage.RU, allowUserHistory = true, hideOffensive = true)
        assertTrue(normal.candidates.any { it.word == "клавиатурщик" })

        val incognito = engine.suggest("клавиатурщ", null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertFalse("Personal word leaked in incognito!", incognito.candidates.any { it.word == "клавиатурщик" })

        val incogNext = engine.suggest("", previousWord = "секрет", KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertFalse("Personal bigram leaked in incognito!", incogNext.candidates.any { it.word == "парольчик" })
    }

    @Test
    fun offensiveWordFilterHidesFlaggedWordsWhenEnabled() {
        val engine = buildEngine()
        val offensiveWord = enDict.words.indices.first { enDict.isOffensive(it) }.let { enDict.words[it] }
        val prefix = offensiveWord.take((offensiveWord.length - 1).coerceAtLeast(2))

        val filtered = engine.suggest(prefix, null, KeyboardLanguage.EN, allowUserHistory = true, hideOffensive = true)
        assertFalse(
            "Offensive word '$offensiveWord' must be hidden when hideOffensive=true",
            filtered.candidates.any { it.word.equals(offensiveWord, ignoreCase = true) },
        )
    }

    @Test
    fun shortPrefixCompletionsReturnTopFrequencyWordsAcrossFullRange() {
        val engine = buildEngine()

        val ruPriv = engine.suggest("прив", null, KeyboardLanguage.RU, allowUserHistory = true, hideOffensive = true)
        assertTrue(
            "Expected 'привет' for 'прив', got ${ruPriv.candidates.map { it.word }}",
            ruPriv.candidates.any { it.word == "привет" },
        )
        assertFalse("Prefix completion 'прив' -> 'привет' must be tap-only, not Space autocorrect", ruPriv.shouldAutoCorrect)

        val ruPro = engine.suggest("про", null, KeyboardLanguage.RU, allowUserHistory = true, hideOffensive = true)
        assertTrue(
            "Expected 'просто' for 'про', got ${ruPro.candidates.map { it.word }}",
            ruPro.candidates.any { it.word == "просто" },
        )

        val enT = engine.suggest("t", null, KeyboardLanguage.EN, allowUserHistory = true, hideOffensive = true)
        assertTrue(
            "Expected 'the' for 't', got ${enT.candidates.map { it.word }}",
            enT.candidates.any { it.word == "the" },
        )
    }

    @Test
    fun emptyComposingWithoutPreviousWordReturnsEmptySoIdleToolbarAndAutofillShow() {
        val engine = buildEngine()

        val ruIdle = engine.suggest("", previousWord = null, KeyboardLanguage.RU, allowUserHistory = true, hideOffensive = true)
        assertTrue("Idle field with no previous word must return empty suggestions", ruIdle.candidates.isEmpty())

        val enIdle = engine.suggest("", previousWord = null, KeyboardLanguage.EN, allowUserHistory = true, hideOffensive = true)
        assertTrue("Idle field with no previous word must return empty suggestions", enIdle.candidates.isEmpty())
    }

    @Test
    fun shortRussianAndEnglishTyposPreferAdjacentHighFreqWordsAndNeverHijackPrefixCompletions() {
        val engine = buildEngine()

        // User's exact Russian cases: "иы" -> "ты" (NOT "иван"), "тв" -> "ты" (NOT "творчество")
        val iy = engine.suggest("иы", null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertEquals("Expected 'ты' for 'иы', got ${iy.candidates}", "ты", iy.candidates.first().word)
        assertTrue(iy.shouldAutoCorrect)
        assertFalse("Must never suggest 'иван' for 'иы'", iy.candidates.any { it.word.equals("иван", ignoreCase = true) })

        val tv = engine.suggest("тв", null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertEquals("Expected 'ты' for 'тв', got ${tv.candidates}", "ты", tv.candidates.first().word)
        assertTrue(tv.shouldAutoCorrect)
        assertFalse("Must never autocorrect 'тв' to 'творчество'", tv.candidates.first().word.startsWith("творч"))

        // Prefix completions MUST NOT trigger automatic Space replacement
        val iv = engine.suggest("ив", null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertFalse("Prefix 'ив' must NOT auto-correct to 'иван': ${iv.candidates}", iv.shouldAutoCorrect)

        val tvorche = engine.suggest("творче", null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertTrue("Expected 'творчество' completion for 'творче', got ${tvorche.candidates}", tvorche.candidates.any { it.word.startsWith("творчеств") })
        assertFalse("Prefix 'творче' must NOT auto-correct on Space: ${tvorche.candidates}", tvorche.shouldAutoCorrect)

        // 'пр' (abbreviation in corpus) stays verbatim without hijacking and suggests 'при'/'про'
        val pr = engine.suggest("пр", null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertFalse("Abbreviation 'пр' must NOT auto-correct on Space: ${pr.candidates}", pr.shouldAutoCorrect)
        assertTrue("Expected 'при' or 'про' for 'пр', got ${pr.candidates}", pr.candidates.any { it.word == "при" || it.word == "про" })

        // Adjacent horizontal 2-char typo 'пл' (л next to о on ЙЦУКЕН) auto-corrects to 'по'
        val pl = engine.suggest("пл", null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertEquals("Expected adjacent typo 'по' for 'пл', got ${pl.candidates}", "по", pl.candidates.first().word)
        assertTrue(pl.shouldAutoCorrect)

        // English adjacent/transposition typos & prefix non-hijacking
        val tge = engine.suggest("tge", null, KeyboardLanguage.EN, allowUserHistory = false, hideOffensive = true)
        assertEquals("Expected 'the' for 'tge', got ${tge.candidates}", "the", tge.candidates.first().word)
        assertTrue(tge.shouldAutoCorrect)

        val yiu = engine.suggest("yiu", null, KeyboardLanguage.EN, allowUserHistory = false, hideOffensive = true)
        assertEquals("Expected 'you' for 'yiu', got ${yiu.candidates}", "you", yiu.candidates.first().word)
        assertTrue(yiu.shouldAutoCorrect)

        val adn = engine.suggest("adn", null, KeyboardLanguage.EN, allowUserHistory = false, hideOffensive = true)
        assertEquals("Expected 'and' for 'adn', got ${adn.candidates}", "and", adn.candidates.first().word)
        assertTrue(adn.shouldAutoCorrect)

        val th = engine.suggest("th", null, KeyboardLanguage.EN, allowUserHistory = false, hideOffensive = true)
        assertFalse("Prefix 'th' must NOT auto-correct on Space: ${th.candidates}", th.shouldAutoCorrect)

        val tvEn = engine.suggest("tv", null, KeyboardLanguage.EN, allowUserHistory = false, hideOffensive = true)
        assertFalse("Known English word 'tv' must NOT auto-correct: ${tvEn.candidates}", tvEn.shouldAutoCorrect)

        val caps = engine.suggest("API", null, KeyboardLanguage.EN, allowUserHistory = false, hideOffensive = true)
        assertFalse("Short ALL-CAPS acronym must NOT auto-correct", caps.shouldAutoCorrect)
    }

    @Test
    fun protectsRussianAndEnglishSlangAbbreviationsLaughterAndStretchedWordsFromOvercorrection() {
        val engine = buildEngine()

        // Modern Russian slang, chat shorthands, expressive stretches, laughter, and unknown informal words
        val ruProtected = listOf(
            "ща", "щас", "че", "чё", "хз", "спс", "пж", "пон", "норм", "имба", "кринж", "вайб",
            "кст", "мб", "тг", "вк", "сорян", "го", "изи", "прив", "лан", "чот", "ваще", "ток",
            "ахахах", "хахаха", "даааа", "орууу", "неетт", "ебалда", "шя", "жп",
        )
        for (word in ruProtected) {
            val res = engine.suggest(word, null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
            assertFalse(
                "Russian slang/expressive word '$word' must NOT auto-correct, got ${res.candidates}",
                res.shouldAutoCorrect,
            )
        }

        // Modern English slang, chat shorthands, laughter, and stretched words
        val enProtected = listOf(
            "btw", "idk", "tbh", "ngl", "omg", "wtf", "brb", "nvm", "rn", "fr", "pls", "thx",
            "ty", "np", "bro", "bruh", "lol", "lmao", "hahaha", "yessss", "soooo", "apk",
        )
        for (word in enProtected) {
            val res = engine.suggest(word, null, KeyboardLanguage.EN, allowUserHistory = false, hideOffensive = true)
            assertFalse(
                "English slang/expressive word '$word' must NOT auto-correct, got ${res.candidates}",
                res.shouldAutoCorrect,
            )
        }
    }

    @Test
    fun spatialTouchCoordinatesDisambiguateEdgeSlipsAndSplitsMissedSpacesAndRealTypos() {
        val engine = buildEngine()

        // Real user phone typos: днлай -> делай, оптимизщированно -> оптимизированно
        val dnlay = engine.suggest("днлай", null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertEquals("Expected 'делай' for 'днлай', got ${dnlay.candidates}", "делай", dnlay.candidates.first().word)
        assertTrue(dnlay.shouldAutoCorrect)

        val opti = engine.suggest("оптимизщированно", null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertEquals("Expected 'оптимизированно', got ${opti.candidates}", "оптимизированно", opti.candidates.first().word)
        assertTrue(opti.shouldAutoCorrect)

        // True 2D finger touch-coordinate spatial disambiguation on "иы":
        // 'и' sits between 'м' (left) and 'т' (right) on ЙЦУКЕН.
        val iCenter = ruGeo.keyCenter('и')!!
        val mCenter = ruGeo.keyCenter('м')!!
        val tCenter = ruGeo.keyCenter('т')!!
        val yCenter = ruGeo.keyCenter('ы')!!

        // Thumb lands on LEFT edge of 'и' (leaning 45% toward 'м') -> predicts "мы"!
        val leftEdgeOfI = TypedTouchPoint(
            x = iCenter.x + (mCenter.x - iCenter.x) * 0.45f,
            y = iCenter.y,
        )
        val yTouch = TypedTouchPoint(yCenter.x, yCenter.y)
        val iyTowardM = engine.suggest(
            composing = "иы",
            previousWord = null,
            language = KeyboardLanguage.RU,
            allowUserHistory = false,
            hideOffensive = true,
            touchPoints = listOf(leftEdgeOfI, yTouch),
        )
        assertEquals("Left-edge tap on 'и' should resolve 'иы' to 'мы', got ${iyTowardM.candidates}", "мы", iyTowardM.candidates.first().word)
        assertTrue(iyTowardM.shouldAutoCorrect)

        // Thumb lands on RIGHT edge of 'и' (leaning 45% toward 'т') -> predicts "ты"!
        val rightEdgeOfI = TypedTouchPoint(
            x = iCenter.x + (tCenter.x - iCenter.x) * 0.45f,
            y = iCenter.y,
        )
        val iyTowardT = engine.suggest(
            composing = "иы",
            previousWord = null,
            language = KeyboardLanguage.RU,
            allowUserHistory = false,
            hideOffensive = true,
            touchPoints = listOf(rightEdgeOfI, yTouch),
        )
        assertEquals("Right-edge tap on 'и' should resolve 'иы' to 'ты', got ${iyTowardT.candidates}", "ты", iyTowardT.candidates.first().word)
        assertTrue(iyTowardT.shouldAutoCorrect)

        // AOSP-style missed-space word splitting (RU + EN)
        val privetKak = engine.suggest("приветкак", null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertEquals("Expected 'привет как', got ${privetKak.candidates}", "привет как", privetKak.candidates.first().word)
        assertTrue(privetKak.shouldAutoCorrect)

        val chtoTy = engine.suggest("чтоты", null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertEquals("Expected 'что ты', got ${chtoTy.candidates}", "что ты", chtoTy.candidates.first().word)
        assertTrue(chtoTy.shouldAutoCorrect)

        val howAre = engine.suggest("howare", null, KeyboardLanguage.EN, allowUserHistory = false, hideOffensive = true)
        assertEquals("Expected 'how are', got ${howAre.candidates}", "how are", howAre.candidates.first().word)
        assertTrue(howAre.shouldAutoCorrect)

        // Large CSR bigram graph works across 40,000+ RU/EN pairs
        assertTrue("Expected rich RU bigram graph (>30k), got ${ruDict.bigramCount}", ruDict.bigramCount >= 30_000)
        assertTrue("Expected rich EN bigram graph (>30k), got ${enDict.bigramCount}", enDict.bigramCount >= 30_000)
    }

    @Test
    fun v2ContextSeededBigramsAndStandaloneEnglishICapitalization() {
        val engine = buildEngine()

        // Context-seeded bigram completion: "доброе" + "у" -> surfaces "утро"
        val afterDobroeU = engine.suggest(
            composing = "у",
            previousWord = "доброе",
            language = KeyboardLanguage.RU,
            allowUserHistory = false,
            hideOffensive = true,
        )
        assertTrue(
            "Expected 'утро' when typing 'у' after 'доброе', got ${afterDobroeU.candidates}",
            afterDobroeU.candidates.any { it.word == "утро" },
        )

        // Context-seeded bigram completion in EN: "thank" + "y" -> "you"
        val afterThankY = engine.suggest(
            composing = "y",
            previousWord = "thank",
            language = KeyboardLanguage.EN,
            allowUserHistory = false,
            hideOffensive = true,
        )
        assertEquals(
            "Expected 'you' first when typing 'y' after 'thank', got ${afterThankY.candidates}",
            "you",
            afterThankY.candidates.first().word,
        )

        // Standalone lowercase English "i" auto-capitalizes to "I"
        val standaloneI = engine.suggest(
            composing = "i",
            previousWord = "and",
            language = KeyboardLanguage.EN,
            allowUserHistory = false,
            hideOffensive = true,
        )
        assertEquals("Expected 'I' for standalone English 'i', got ${standaloneI.candidates}", "I", standaloneI.candidates.first().word)
        assertTrue("Standalone English 'i' should auto-capitalize to 'I'", standaloneI.shouldAutoCorrect)
        assertTrue("Verbatim 'i' remains tappable", standaloneI.candidates.any { it.word == "i" })
    }

    @Test
    fun neverOvercorrectsValidRussianWordsInflectionsMinimalPairsOrExplicitYo() {
        val engine = buildEngine()

        // Valid everyday Russian words & inflections that must NEVER be hijacked into another valid word
        val validRussianWords = listOf(
            "рисуешь", "жестами", "клаве", "клавы", "скинул", "залил", "буфере",
            "копируешь", "вставляешь", "печатаешь", "крашит", "лагает",
            "понимаю", "позвоню", "попробую", "думаешь", "удалил", "скачал",
            "исправляет", "похожее", "правильное", "беды", "набором", "ресерч",
            "все", "всё", "еще", "ещё", "берет", "берёт", "небо", "нёбо",
            "узнаем", "узнаём", "пойдем", "пойдём", "причем", "причём",
        )
        for (word in validRussianWords) {
            val res = engine.suggest(word, previousWord = null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
            assertFalse(
                "Valid Russian word '$word' must NEVER auto-correct, got ${res.candidates}",
                res.shouldAutoCorrect,
            )
            assertEquals(
                "Valid Russian word '$word' must stay verbatim in slot #0, got ${res.candidates}",
                word,
                res.candidates.first().word,
            )
        }

        // Ambiguous е/ё minimal pair: typing "все" keeps "все" verbatim AND offers "всё" in slot #2
        val vse = engine.suggest("все", previousWord = "это", KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertFalse("Ambiguous 'все' must NOT auto-replace to 'всё'", vse.shouldAutoCorrect)
        assertEquals("все", vse.candidates.first().word)
        assertTrue("Expected 'всё' offered as tappable option, got ${vse.candidates}", vse.candidates.any { it.word == "всё" })

        // Explicit user-typed 'ё' on an OOV word must NEVER be downgraded back to 'е'
        val explicitYoOov = engine.suggest("пройдёшься", previousWord = null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertFalse(
            "Explicit 'ё' word must never auto-downgrade to 'е', got ${explicitYoOov.candidates}",
            explicitYoOov.shouldAutoCorrect && explicitYoOov.candidates.first().word.none { it == 'ё' },
        )

        // OOV valid-looking Russian inflections must NOT be overwritten into a different verb person/tense
        val oovInflections = listOf("рефакторишь", "переустанавливаешь", "задеплоил", "отскриншотил")
        for (word in oovInflections) {
            val res = engine.suggest(word, previousWord = null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
            assertFalse(
                "OOV Russian inflection '$word' must NOT be auto-replaced, got ${res.candidates}",
                res.shouldAutoCorrect,
            )
        }

        // Mid-sentence proper noun shield: capitalized unknown name after a previous word must stay intact
        val properNoun = engine.suggest("Костян", previousWord = "привет", KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertFalse("Mid-sentence proper noun 'Костян' must NOT auto-correct, got ${properNoun.candidates}", properNoun.shouldAutoCorrect)
    }

    @Test
    fun correctsTwoAdjacentSpatialSlipsAndRespectsPersistentRejectionMemory() {
        val engine = buildEngine()

        // 2 nearby horizontal proximity slips in one word: ы<->в and н<->е -> "привет"
        val twoSlips = engine.suggest("приынт", null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertEquals("Expected 'привет' for 2-slip 'приынт', got ${twoSlips.candidates}", "привет", twoSlips.candidates.first().word)
        assertTrue("2 adjacent horizontal proximity slips should auto-correct", twoSlips.shouldAutoCorrect)

        // Missing middle letter: "привт" -> "привет"
        val missingLetter = engine.suggest("привт", null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertEquals("Expected 'привет' for 'привт', got ${missingLetter.candidates}", "привет", missingLetter.candidates.first().word)
        assertTrue(missingLetter.shouldAutoCorrect)

        // Persistent rejection memory blocks previously reverted correction ONLY when allowUserHistory=true
        val rejectingUser = FakeUserDict(rejections = setOf("привнт" to "привет"))
        val engineWithRej = buildEngine(rejectingUser)
        val normalRej = engineWithRej.suggest("привнт", null, KeyboardLanguage.RU, allowUserHistory = true, hideOffensive = true)
        assertFalse("Rejected correction must stay suppressed in normal mode", normalRej.shouldAutoCorrect)

        val incogRej = engineWithRej.suggest("привнт", null, KeyboardLanguage.RU, allowUserHistory = false, hideOffensive = true)
        assertTrue("Incognito must ignore personal rejection table", incogRej.shouldAutoCorrect)
    }
}
