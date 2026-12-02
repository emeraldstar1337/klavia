package dev.klavia.core.calc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalculatorEvaluatorTest {

    @Test
    fun evaluatesPrecedenceParenthesesDecimalsAndUnaryMinus() {
        assertEquals("14", CalculatorEvaluator.evaluate("2+3×4"))
        assertEquals("20", CalculatorEvaluator.evaluate("(2+3)×4"))
        assertEquals("0.3", CalculatorEvaluator.evaluate("0.1+0.2"))
        assertEquals("3", CalculatorEvaluator.evaluate("12÷4"))
        assertEquals("7", CalculatorEvaluator.evaluate("-5+12"))
        assertEquals("220", CalculatorEvaluator.evaluate("200+10%"))
        assertEquals("0.5", CalculatorEvaluator.evaluate("50%"))
        assertEquals("15000", CalculatorEvaluator.evaluate("1250 × 12"))
    }

    @Test
    fun handlesDivisionByZeroAndIncompleteExpressionsSafely() {
        assertNull(CalculatorEvaluator.evaluate("10÷0"))
        assertNull(CalculatorEvaluator.evaluate("12+"))
        assertNull(CalculatorEvaluator.evaluate(""))
        assertNull(CalculatorEvaluator.evaluate("((1+2)"))
    }

    @Test
    fun nextSmartParenBalancesOpeningAndClosingParentheses() {
        assertEquals("(", CalculatorEvaluator.nextParenthesis(""))
        assertEquals("(", CalculatorEvaluator.nextParenthesis("5×"))
        assertEquals(")", CalculatorEvaluator.nextParenthesis("(2+3"))
        assertEquals("×(", CalculatorEvaluator.nextParenthesis("(2+3)"))
    }
}
