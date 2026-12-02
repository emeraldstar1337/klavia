package dev.klavia.core.calc

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Pure-Kotlin exact decimal evaluator for Klavia's built-in M3E Calculator panel.
 * Supports +, -, ×, ÷, parentheses, unary signs, decimals, and percentage (e.g. 200+10% = 220, 50% = 0.5).
 */
object CalculatorEvaluator {

    private val MC = MathContext(12, RoundingMode.HALF_UP)
    private val HUNDRED = BigDecimal(100)

    fun evaluate(raw: String): String? {
        val expr = raw
            .replace(" ", "")
            .replace("×", "*")
            .replace("÷", "/")
            .replace("−", "-")
            .replace(",", ".")
        if (expr.isEmpty()) return null

        return runCatching {
            val parser = Parser(expr)
            val result = parser.parseExpression()
            if (!parser.isAtEnd()) return null
            formatResult(result)
        }.getOrNull()
    }

    fun nextParenthesis(expr: String): String {
        val openCount = expr.count { it == '(' }
        val closeCount = expr.count { it == ')' }
        val last = expr.lastOrNull()
        return when {
            last == null || last in setOf('+', '-', '−', '×', '*', '÷', '/', '(') -> "("
            openCount > closeCount -> ")"
            else -> "×("
        }
    }

    private fun formatResult(value: BigDecimal): String {
        val rounded = value.round(MathContext(10, RoundingMode.HALF_UP))
        val stripped = if (rounded.compareTo(BigDecimal.ZERO) == 0) {
            BigDecimal.ZERO
        } else {
            rounded.stripTrailingZeros()
        }
        return if (stripped.scale() <= 0) {
            stripped.toPlainString()
        } else {
            stripped.toPlainString()
        }
    }

    private class Parser(private val s: String) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= s.length

        private fun peek(): Char? = if (pos < s.length) s[pos] else null

        fun parseExpression(): BigDecimal {
            var left = parseTerm()
            while (true) {
                val op = peek()
                if (op == '+' || op == '-') {
                    pos++
                    val rightInfo = parseTermWithPercentFlag()
                    val right = if (rightInfo.isPercent) {
                        left.multiply(rightInfo.value, MC)
                    } else {
                        rightInfo.value
                    }
                    left = if (op == '+') left.add(right, MC) else left.subtract(right, MC)
                } else {
                    break
                }
            }
            return left
        }

        private data class TermResult(val value: BigDecimal, val isPercent: Boolean)

        private fun parseTerm(): BigDecimal = parseTermWithPercentFlag().value

        private fun parseTermWithPercentFlag(): TermResult {
            var factorInfo = parseUnaryWithPercentFlag()
            var value = factorInfo.value
            var isSinglePercent = factorInfo.isPercent
            while (true) {
                val op = peek()
                if (op == '*' || op == '/') {
                    isSinglePercent = false
                    pos++
                    val rhs = parseUnaryWithPercentFlag().value
                    value = if (op == '*') {
                        value.multiply(rhs, MC)
                    } else {
                        if (rhs.compareTo(BigDecimal.ZERO) == 0) throw ArithmeticException("Division by zero")
                        value.divide(rhs, MC)
                    }
                } else {
                    break
                }
            }
            return TermResult(value, isSinglePercent)
        }

        private fun parseUnaryWithPercentFlag(): TermResult {
            if (peek() == '+') {
                pos++
                return parseUnaryWithPercentFlag()
            }
            if (peek() == '-') {
                pos++
                val inner = parseUnaryWithPercentFlag()
                return TermResult(inner.value.negate(), inner.isPercent)
            }
            return parsePrimaryWithPercentFlag()
        }

        private fun parsePrimaryWithPercentFlag(): TermResult {
            val ch = peek() ?: throw IllegalArgumentException("Unexpected end")
            var value = if (ch == '(') {
                pos++
                val inner = parseExpression()
                if (peek() != ')') throw IllegalArgumentException("Unclosed parenthesis")
                pos++
                inner
            } else {
                parseNumber()
            }
            var isPct = false
            while (peek() == '%') {
                pos++
                value = value.divide(HUNDRED, MC)
                isPct = true
            }
            return TermResult(value, isPct)
        }

        private fun parseNumber(): BigDecimal {
            val start = pos
            var hasDot = false
            while (pos < s.length) {
                val c = s[pos]
                if (c in '0'..'9') {
                    pos++
                } else if (c == '.' && !hasDot) {
                    hasDot = true
                    pos++
                } else {
                    break
                }
            }
            if (pos == start || (pos == start + 1 && s[start] == '.')) {
                throw IllegalArgumentException("Expected number at $start")
            }
            return BigDecimal(s.substring(start, pos))
        }
    }
}
