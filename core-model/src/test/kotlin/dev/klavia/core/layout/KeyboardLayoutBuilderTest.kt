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
}
