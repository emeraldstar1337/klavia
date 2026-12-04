package dev.klavia.core.layout

import dev.klavia.core.model.FieldContext
import dev.klavia.core.model.ImeActionType
import dev.klavia.core.model.KeyAction
import dev.klavia.core.model.KeyVisualRole
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.core.model.KeyboardLayer
import dev.klavia.core.model.ShiftState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutBuilderTest {

    @Test
    fun russianLettersLayoutHas11KeyTopRowsAndSixKeyBottomRow() {
        val layout = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.RU,
            layer = KeyboardLayer.LETTERS,
            shiftState = ShiftState.OFF,
            showNumberRow = false,
            imeAction = ImeActionType.ENTER,
            fieldContext = FieldContext.NORMAL,
        )

        assertEquals(4, layout.rows.size)
        assertEquals(
            listOf("й", "ц", "у", "к", "е", "н", "г", "ш", "щ", "з", "х"),
            layout.rows[0].map { it.label },
        )
        assertEquals(
            listOf("ф", "ы", "в", "а", "п", "р", "о", "л", "д", "ж", "э"),
            layout.rows[1].map { it.label },
        )
        assertEquals(11, layout.rows[2].size)
        assertEquals(KeyAction.Shift, layout.rows[2].first().action)
        assertEquals(KeyAction.Backspace, layout.rows[2].last().action)
        assertEquals(
            listOf("я", "ч", "с", "м", "и", "т", "ь", "б", "ю"),
            layout.rows[2].subList(1, 10).map { it.label },
        )

        val bottom = layout.rows[3]
        assertEquals(6, bottom.size)
        assertEquals(KeyAction.SwitchLayer(KeyboardLayer.SYMBOLS_PRIMARY), bottom[0].action)
        assertEquals(KeyAction.Character(","), bottom[1].action)
        assertEquals(KeyAction.Globe, bottom[2].action)
        assertEquals(KeyAction.Space, bottom[3].action)
        assertEquals("Русский", bottom[3].label)
        assertEquals(KeyAction.Character("."), bottom[4].action)
        assertEquals(KeyAction.ImeAction(ImeActionType.ENTER), bottom[5].action)
        assertEquals(KeyVisualRole.PRIMARY_ACTION, bottom[5].role)
    }

    @Test
    fun russianAlternatesIncludeYoHardSignAndTopRowDigitsWhenNumberRowHidden() {
        val layout = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.RU,
            layer = KeyboardLayer.LETTERS,
            shiftState = ShiftState.OFF,
            showNumberRow = false,
            imeAction = ImeActionType.SEND,
            fieldContext = FieldContext.NORMAL,
        )

        val keyE = layout.rows[0].first { it.label == "е" }
        assertTrue("Expected 'ё' in alternates of 'е'", "ё" in keyE.alternates)
        assertEquals("ё", keyE.secondaryLabel)

        val softSign = layout.rows[2].first { it.label == "ь" }
        assertTrue("Expected 'ъ' in alternates of 'ь'", "ъ" in softSign.alternates)
        assertEquals("ъ", softSign.secondaryLabel)

        assertEquals("1", layout.rows[0][0].secondaryLabel)
        assertEquals("0", layout.rows[0][9].secondaryLabel)
    }

    @Test
    fun englishLettersLayoutHasStandardQwertyAndSixKeyBottomRow() {
        val layout = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.EN,
            layer = KeyboardLayer.LETTERS,
            shiftState = ShiftState.ONCE,
            showNumberRow = true,
            imeAction = ImeActionType.SEARCH,
            fieldContext = FieldContext.NORMAL,
        )

        assertEquals(5, layout.rows.size)
        assertEquals(
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
            layout.rows[0].map { it.label },
        )
        assertEquals(
            listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"),
            layout.rows[1].map { it.label },
        )
        assertEquals(9, layout.rows[2].size)
        assertEquals(9, layout.rows[3].size) // Shift + 7 + Backspace
        assertEquals(6, layout.rows[4].size)
        assertEquals("English", layout.rows[4][3].label)
        assertEquals(KeyAction.ImeAction(ImeActionType.SEARCH), layout.rows[4][5].action)
    }

    @Test
    fun emailAndUriContextsOverrideCommaKeyAndDotAlternates() {
        val emailLayout = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.EN,
            layer = KeyboardLayer.LETTERS,
            shiftState = ShiftState.OFF,
            showNumberRow = false,
            imeAction = ImeActionType.NEXT,
            fieldContext = FieldContext.EMAIL,
        )
        val emailBottom = emailLayout.rows.last()
        assertEquals(KeyAction.Character("@"), emailBottom[1].action)
        assertTrue(".com" in emailBottom[4].alternates)
        assertTrue(".ru" in emailBottom[4].alternates)

        val uriLayout = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.EN,
            layer = KeyboardLayer.LETTERS,
            shiftState = ShiftState.OFF,
            showNumberRow = false,
            imeAction = ImeActionType.GO,
            fieldContext = FieldContext.URI,
        )
        val uriBottom = uriLayout.rows.last()
        assertEquals(KeyAction.Character("/"), uriBottom[1].action)
        assertTrue("https://" in uriBottom[4].alternates)
    }

    @Test
    fun numpadAndPhoneLayoutsBuildFourRowGrids() {
        val numpad = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.RU,
            layer = KeyboardLayer.NUMPAD,
            shiftState = ShiftState.OFF,
            showNumberRow = false,
            imeAction = ImeActionType.DONE,
            fieldContext = FieldContext.NORMAL,
        )
        assertEquals(4, numpad.rows.size)
        assertEquals(listOf("1", "2", "3", "-"), numpad.rows[0].map { it.label })
        assertTrue(numpad.rows[3].any { it.action == KeyAction.ImeAction(ImeActionType.DONE) })

        val phone = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.RU,
            layer = KeyboardLayer.PHONE,
            shiftState = ShiftState.OFF,
            showNumberRow = false,
            imeAction = ImeActionType.DONE,
            fieldContext = FieldContext.NORMAL,
        )
        assertEquals(4, phone.rows.size)
        assertTrue(phone.rows.flatten().any { it.label == "*" })
        assertTrue(phone.rows.flatten().any { it.label == "#" })
        assertTrue(phone.rows.flatten().any { it.label == "+" })
    }

    @Test
    fun ukDeFrEsLayoutsHaveExpectedKeysAndAlternates() {
        val uk = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.UK,
            layer = KeyboardLayer.LETTERS,
            shiftState = ShiftState.OFF,
            showNumberRow = false,
            imeAction = ImeActionType.ENTER,
            fieldContext = FieldContext.NORMAL,
        )
        assertTrue(uk.rows[1].any { it.label == "і" && "ї" in it.alternates })
        assertTrue(uk.rows[1].any { it.label == "є" })
        assertTrue(uk.rows[0].any { it.label == "г" && "ґ" in it.alternates })

        val de = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.DE,
            layer = KeyboardLayer.LETTERS,
            shiftState = ShiftState.OFF,
            showNumberRow = false,
            imeAction = ImeActionType.ENTER,
            fieldContext = FieldContext.NORMAL,
        )
        assertEquals("z", de.rows[0][5].label)
        assertEquals("y", de.rows[2][1].label)
        assertTrue(de.rows[1].any { it.label == "s" && "ß" in it.alternates })
        assertTrue(de.rows[0].any { it.label == "u" && "ü" in it.alternates })

        val fr = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.FR,
            layer = KeyboardLayer.LETTERS,
            shiftState = ShiftState.OFF,
            showNumberRow = false,
            imeAction = ImeActionType.ENTER,
            fieldContext = FieldContext.NORMAL,
        )
        assertEquals(listOf("a", "z", "e", "r", "t", "y"), fr.rows[0].take(6).map { it.label })
        assertEquals("q", fr.rows[1].first().label)
        assertEquals("m", fr.rows[1].last().label)
        assertTrue(fr.rows[2].any { it.label == "c" && "ç" in it.alternates })

        val es = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.ES,
            layer = KeyboardLayer.LETTERS,
            shiftState = ShiftState.OFF,
            showNumberRow = false,
            imeAction = ImeActionType.ENTER,
            fieldContext = FieldContext.NORMAL,
        )
        assertEquals("ñ", es.rows[1].last().label)
        assertTrue(es.rows[2].any { it.label == "n" && "¡" in it.alternates })
        assertTrue(es.rows[2].any { it.label == "m" && "¿" in it.alternates })
    }

    @Test
    fun splitModeInsertsCenterSpacersAndDualSpacebars() {
        val split = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.RU,
            layer = KeyboardLayer.LETTERS,
            shiftState = ShiftState.OFF,
            showNumberRow = true,
            imeAction = ImeActionType.SEND,
            fieldContext = FieldContext.NORMAL,
            splitMode = true,
        )
        assertEquals(5, split.rows.size)
        for ((index, row) in split.rows.withIndex()) {
            val spacers = row.filter { it.action == KeyAction.Spacer && it.role == KeyVisualRole.SPACER }
            assertEquals("Row $index must have exactly one center spacer", 1, spacers.size)
        }
        val bottomSpaces = split.rows.last().filter { it.action == KeyAction.Space }
        assertEquals("Split bottom row must have two Spacebar halves", 2, bottomSpaces.size)
    }

    @Test
    fun digitsAcrossNumberRowSymbolsAndNumpadExposeSuperscriptsSubscriptsAndFractions() {
        val numberRow = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.RU,
            layer = KeyboardLayer.LETTERS,
            shiftState = ShiftState.OFF,
            showNumberRow = true,
            imeAction = ImeActionType.ENTER,
            fieldContext = FieldContext.NORMAL,
        ).rows[0].associateBy { it.label }

        val symbolsPrimaryDigits = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.RU,
            layer = KeyboardLayer.SYMBOLS_PRIMARY,
            shiftState = ShiftState.OFF,
            showNumberRow = false,
            imeAction = ImeActionType.ENTER,
            fieldContext = FieldContext.NORMAL,
        ).rows[0].associateBy { it.label }

        val numpadDigits = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.RU,
            layer = KeyboardLayer.NUMPAD,
            shiftState = ShiftState.OFF,
            showNumberRow = false,
            imeAction = ImeActionType.DONE,
            fieldContext = FieldContext.NORMAL,
        ).rows.flatten().filter { it.role == KeyVisualRole.NUMPAD_DIGIT }.associateBy { it.label }

        val expectedSuperscripts = mapOf(
            "0" to "⁰", "1" to "¹", "2" to "²", "3" to "³", "4" to "⁴",
            "5" to "⁵", "6" to "⁶", "7" to "⁷", "8" to "⁸", "9" to "⁹",
        )
        val expectedSubscripts = mapOf(
            "0" to "₀", "1" to "₁", "2" to "₂", "3" to "₃", "4" to "₄",
            "5" to "₅", "6" to "₆", "7" to "₇", "8" to "₈", "9" to "₉",
        )

        for ((name, digitMap) in listOf("numberRow" to numberRow, "symbolsPrimary" to symbolsPrimaryDigits, "numpad" to numpadDigits)) {
            for (d in "0123456789".map { it.toString() }) {
                val key = digitMap[d] ?: error("Missing digit $d in $name")
                val sup = expectedSuperscripts.getValue(d)
                val sub = expectedSubscripts.getValue(d)
                assertEquals("$name digit $d should not duplicate digit as secondaryLabel", null, key.secondaryLabel)
                assertTrue("$name digit $d missing superscript $sup", sup in key.alternates)
                assertTrue("$name digit $d missing subscript $sub", sub in key.alternates)
            }
            assertTrue("$name '1' missing core fractions", listOf("½", "⅓", "¼", "⅕", "⅙", "⅛", "⅐", "⅑", "⅒").all { it in digitMap.getValue("1").alternates })
            assertTrue("$name '2' missing ⅔", "⅔" in digitMap.getValue("2").alternates)
            assertTrue("$name '3' missing ¾ & ⅜", listOf("¾", "⅜").all { it in digitMap.getValue("3").alternates })
            assertTrue("$name '4' missing ⅘", "⅘" in digitMap.getValue("4").alternates)
            assertTrue("$name '5' missing ⅚ & ⅝", listOf("⅚", "⅝").all { it in digitMap.getValue("5").alternates })
            assertTrue("$name '7' missing ⅞", "⅞" in digitMap.getValue("7").alternates)
            assertTrue("$name '8' missing ∞", "∞" in digitMap.getValue("8").alternates)
            assertTrue("$name '0' missing °, ∅, ‰", listOf("°", "∅", "‰").all { it in digitMap.getValue("0").alternates })
        }
    }

    @Test
    fun symbolLayersExposeMathLogicArrowsGreekCurrencyAndTypographyAlternates() {
        val primary = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.RU,
            layer = KeyboardLayer.SYMBOLS_PRIMARY,
            shiftState = ShiftState.OFF,
            showNumberRow = false,
            imeAction = ImeActionType.ENTER,
            fieldContext = FieldContext.NORMAL,
        ).rows.flatten().associateBy { it.label }

        val secondary = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.RU,
            layer = KeyboardLayer.SYMBOLS_SECONDARY,
            shiftState = ShiftState.OFF,
            showNumberRow = false,
            imeAction = ImeActionType.ENTER,
            fieldContext = FieldContext.NORMAL,
        ).rows.flatten().associateBy { it.label }

        assertTrue("±" in primary.getValue("+").alternates)
        assertTrue("⁺" in primary.getValue("+").alternates)
        assertTrue("₊" in primary.getValue("+").alternates)
        assertTrue(listOf("—", "–", "−", "⁻", "₋", "→", "←", "↔").all { it in primary.getValue("-").alternates })
        assertTrue("⁄" in primary.getValue("/").alternates)
        assertTrue(listOf("$", "€", "£", "₴", "₸", "₿").all { it in primary.getValue("₽").alternates })
        assertTrue(listOf("«", "»", "„", "“", "”").all { it in primary.getValue("\"").alternates })

        assertTrue(listOf("≠", "≈", "≡", "≤", "≥", "⁼", "₌").all { it in secondary.getValue("=").alternates })
        assertTrue(listOf("↑", "↓", "←", "→", "⇒", "⇔", "ⁿ", "ₙ").all { it in secondary.getValue("^").alternates })
        assertTrue(listOf("∛", "∜", "∫", "∑", "∏", "∂", "∇").all { it in secondary.getValue("√").alternates })
        assertTrue(listOf("α", "β", "γ", "λ", "μ", "σ", "ω", "Ω").all { it in secondary.getValue("π").alternates })
        assertTrue(listOf("℃", "℉", "∠", "⊥", "∥", "⌀").all { it in secondary.getValue("°").alternates })
        assertTrue(listOf("✔", "✗", "★", "☆", "♥").all { it in secondary.getValue("✓").alternates })
    }

    @Test
    fun russianTopRowKeepsYoHintWhenNumberRowIsVisible() {
        val layout = KeyboardLayoutBuilder.build(
            language = KeyboardLanguage.RU,
            layer = KeyboardLayer.LETTERS,
            shiftState = ShiftState.OFF,
            showNumberRow = true,
            imeAction = ImeActionType.ENTER,
            fieldContext = FieldContext.NORMAL,
        )

        val topLetterRow = layout.rows[1]
        val keyE = topLetterRow.first { it.label == "е" }
        assertEquals("ё", keyE.secondaryLabel)
        assertEquals("ё", keyE.alternates.first())

        // Digits already appear in row 0, so non-diacritic top-row letters should not clutter hints with ¹/1
        val keyYi = topLetterRow.first { it.label == "й" }
        assertEquals(null, keyYi.secondaryLabel)
        assertTrue("½" in keyYi.alternates)
    }
}
