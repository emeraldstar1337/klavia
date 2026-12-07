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

    @Test
    fun detectsInlineTrailingMathExpressionsAccurately() {
        assertEquals(InlineMathMatch("50*50", "2500", false), CalculatorEvaluator.detectTrailingExpression("50*50"))
        assertEquals(InlineMathMatch("50/50", "1", false), CalculatorEvaluator.detectTrailingExpression("50/50"))
        assertEquals(InlineMathMatch("50-50", "0", false), CalculatorEvaluator.detectTrailingExpression("50-50"))
        assertEquals(InlineMathMatch("50+50", "100", false), CalculatorEvaluator.detectTrailingExpression("50+50"))
        assertEquals(InlineMathMatch("50*50", "2500", false), CalculatorEvaluator.detectTrailingExpression("итого 50*50"))
        assertEquals(InlineMathMatch("50 * 50", "2500", false), CalculatorEvaluator.detectTrailingExpression("купи 50 * 50"))
        assertEquals(InlineMathMatch("50x50", "2500", false), CalculatorEvaluator.detectTrailingExpression("50x50"))
        assertEquals(InlineMathMatch("50х50", "2500", false), CalculatorEvaluator.detectTrailingExpression("50х50"))
        assertEquals(InlineMathMatch("2,5*4", "10", false), CalculatorEvaluator.detectTrailingExpression("2,5*4"))
        assertEquals(InlineMathMatch("(12+8)*3", "60", false), CalculatorEvaluator.detectTrailingExpression("цена (12+8)*3"))
        assertEquals(InlineMathMatch("50*50=", "2500", true), CalculatorEvaluator.detectTrailingExpression("50*50="))
        assertEquals(InlineMathMatch("200-15%", "170", false), CalculatorEvaluator.detectTrailingExpression("200-15%"))
        assertEquals(InlineMathMatch("50+50", "100", false), CalculatorEvaluator.detectTrailingExpression("12 50+50"))

        // Must NOT trigger on plain numbers, unary-only signs, words, or invalid expressions
        assertNull(CalculatorEvaluator.detectTrailingExpression("50"))
        assertNull(CalculatorEvaluator.detectTrailingExpression("-5"))
        assertNull(CalculatorEvaluator.detectTrailingExpression("abc50+50"))
        assertNull(CalculatorEvaluator.detectTrailingExpression("50/0"))
        assertNull(CalculatorEvaluator.detectTrailingExpression("50*"))
        assertNull(CalculatorEvaluator.detectTrailingExpression("привет"))

        // Must NOT false-positive on dates, phone numbers, or zero-padded codes
        assertNull(CalculatorEvaluator.detectTrailingExpression("2026-12-07"))
        assertNull(CalculatorEvaluator.detectTrailingExpression("07/12/2026"))
        assertNull(CalculatorEvaluator.detectTrailingExpression("8-999-123-45-67"))
        assertNull(CalculatorEvaluator.detectTrailingExpression("+7-916-555-35-35"))
        assertNull(CalculatorEvaluator.detectTrailingExpression("04-05"))

        // Explicit trailing '=' or decimal numbers starting with 0. / 0, STILL evaluate normally
        assertEquals(InlineMathMatch("100-20-30=", "50", true), CalculatorEvaluator.detectTrailingExpression("100-20-30="))
        assertEquals(InlineMathMatch("0.5+0.5", "1", false), CalculatorEvaluator.detectTrailingExpression("0.5+0.5"))
        assertEquals(InlineMathMatch("0,5+0,5", "1", false), CalculatorEvaluator.detectTrailingExpression("0,5+0,5"))
    }
}
