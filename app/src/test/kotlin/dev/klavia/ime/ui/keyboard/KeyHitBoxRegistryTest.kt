package dev.klavia.ime.ui.keyboard

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import dev.klavia.core.layout.KeyboardLayoutBuilder
import dev.klavia.core.model.FieldContext
import dev.klavia.core.model.ImeActionType
import dev.klavia.core.model.KeyAction
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.core.model.KeyboardLayer
import dev.klavia.core.model.ShiftState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class KeyHitBoxRegistryTest {

    @Test
    fun pruningOnLayoutSwitchRemovesStaleKeysAndResolvesLiveShiftSpec() {
        val registry = KeyHitBoxRegistry()
        val ruLower = KeyboardLayoutBuilder.build(
            KeyboardLanguage.RU, KeyboardLayer.LETTERS, ShiftState.OFF,
            showNumberRow = false, ImeActionType.ENTER, FieldContext.NORMAL,
        )
        val ruUpper = KeyboardLayoutBuilder.build(
            KeyboardLanguage.RU, KeyboardLayer.LETTERS, ShiftState.ONCE,
            showNumberRow = false, ImeActionType.ENTER, FieldContext.NORMAL,
        )
        val enLower = KeyboardLayoutBuilder.build(
            KeyboardLanguage.EN, KeyboardLayer.LETTERS, ShiftState.OFF,
            showNumberRow = false, ImeActionType.ENTER, FieldContext.NORMAL,
        )

        // Register RU top-left key ('й')
        val ruFirstKey = ruLower.rows[0][0]
        registry.syncLayout(ruLower)
        registry.updateBounds(ruFirstKey.id, Rect(0f, 0f, 100f, 100f))

        // Switch to Shift=ONCE without re-updating bounds: must resolve uppercase 'Й'
        registry.syncLayout(ruUpper)
        val shiftedHit = registry.hitTest(Offset(50f, 50f), maxGapPx = 10f)
        assertNotNull(shiftedHit)
        assertEquals(KeyAction.Character("Й"), shiftedHit!!.key.action)

        // Switch language RU -> EN and register EN top-left key ('q') at same rect
        val enFirstKey = enLower.rows[0][0]
        registry.syncLayout(enLower)
        registry.updateBounds(enFirstKey.id, Rect(0f, 0f, 100f, 100f))

        val enHit = registry.hitTest(Offset(50f, 50f), maxGapPx = 10f)
        assertNotNull(enHit)
        assertEquals("Old RU key must be pruned after language switch", KeyAction.Character("q"), enHit!!.key.action)
    }
}
