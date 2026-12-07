package dev.klavia.core.calc

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Detected trailing math expression in the user's text field for inline suggestion bar calculation.
 */
data class InlineMathMatch(
    val expression: String,
    val result: String,
    val endsWithEquals: Boolean,
)

/**
 * Pure-Kotlin exact decimal evaluator for inline suggestion math (e.g. `50*50` -> `2500`)
 * and Klavia's built-in M3E Calculator panel.
 * Supports +, -, *, ×, /, ÷, parentheses, unary signs, decimals (`.` or `,`), and `%`.
 */
object CalculatorEvaluator {

    private val MC = MathContext(12, RoundingMode.HALF_UP)
    private val HUNDRED = BigDecimal(100)
    private val OPERATOR_CHARS = setOf('+', '-', '−', '*', '×', '/', '÷', '%')
    private val EXPR_ALLOWED_CHARS = setOf(
        '0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
        '+', '-', '−', '*', '×', '/', '÷', '(', ')', '%', '.', ',', ' ',
    )

    /**
     * Scans backwards from the cursor to find a valid trailing arithmetic expression
     * such as `50*50`, `50/50`, `(12+8)*3`, `200-15%`, `2,5*4`, or `50*50=`.
     * Returns null for plain single numbers, unary-only numbers like `-5`, or invalid expressions.
     */
    fun detectTrailingExpression(textBeforeCursor: String): InlineMathMatch? {
        if (textBeforeCursor.length < 2) return null

        var end = textBeforeCursor.length
        var endsWithEquals = false
        if (textBeforeCursor[end - 1] == '=') {
            endsWithEquals = true
            end--
            while (end > 0 && textBeforeCursor[end - 1] == ' ') end--
        }
        if (end < 2) return null

        // Trailing char of the math expression itself must be a digit, ')', or '%'
        val lastExprChar = textBeforeCursor[end - 1]
        if (lastExprChar !in '0'..'9' && lastExprChar != ')' && lastExprChar != '%') return null

        // Scan backwards over math characters (also permitting 'x'/'х' strictly between digits, e.g. 50x50)
        var start = end
        while (start > 0) {
            val c = textBeforeCursor[start - 1]
            val isMultiplyX = (c == 'x' || c == 'X' || c == 'х' || c == 'Х') &&
                start - 2 >= 0 && textBeforeCursor[start - 2] in '0'..'9' &&
                start < end && textBeforeCursor[start] in '0'..'9'
            if (c in EXPR_ALLOWED_CHARS || isMultiplyX) {
                start--
            } else {
                break
            }
        }

        // Trim leading spaces and leading commas/dots that are sentence punctuation, not part of math
        while (start < end && (textBeforeCursor[start] == ' ' || textBeforeCursor[start] == ',' || textBeforeCursor[start] == '.')) {
            start++
        }
        if (end - start < 2) return null

        // If preceded directly by a letter (e.g., "abc50+50"), don't treat as standalone math
        if (start > 0 && textBeforeCursor[start - 1].isLetter()) return null

        val rawExprSlice = textBeforeCursor.substring(start, end)
        val fullMatchedSlice = textBeforeCursor.substring(start, textBeforeCursor.length)

        // Normalize digit-bounded x/х to '*'
        val normalized = buildString(rawExprSlice.length) {
            for (i in rawExprSlice.indices) {
                val c = rawExprSlice[i]
                if ((c == 'x' || c == 'X' || c == 'х' || c == 'Х') &&
                    i > 0 && rawExprSlice[i - 1] in '0'..'9' &&
                    i + 1 < rawExprSlice.length && rawExprSlice[i + 1] in '0'..'9'
                ) {
                    append('*')
                } else {
                    append(c)
                }
            }
        }

        val compact = normalized.replace(" ", "")
        // Must contain at least one binary operator after index 0 OR a percent sign (skip plain "-5" or "50")
        val hasBinaryOrPercent = compact.indexOf('%') >= 0 ||
            (1 until compact.length).any { idx ->
                val ch = compact[idx]
                ch in OPERATOR_CHARS && ch != '%' && compact[idx - 1] != '('
            }
        if (!hasBinaryOrPercent) return null

        // Reject expressions with standalone space-separated numbers lacking operators like "12 34+5"
        // (If whitespace separates two digits directly, slice from after that space!)
        val trimmedAfterBrokenSpace = trimBeforeSpaceSeparatedNumber(normalized)
        val finalStartOffset = normalized.length - trimmedAfterBrokenSpace.length
        val finalExprToEval = trimmedAfterBrokenSpace
        val finalMatchedSlice = fullMatchedSlice.substring(finalStartOffset)

        val compactFinal = finalExprToEval.replace(" ", "")
        val stillHasOp = compactFinal.indexOf('%') >= 0 ||
            (1 until compactFinal.length).any { idx ->
                val ch = compactFinal[idx]
                ch in OPERATOR_CHARS && ch != '%' && compactFinal[idx - 1] != '('
            }
        if (!stillHasOp) return null
        if (!endsWithEquals && looksLikeDateOrPhoneOrCode(finalExprToEval)) return null

        val result = evaluate(finalExprToEval) ?: return null
        if (result == compactFinal) return null

        return InlineMathMatch(
            expression = finalMatchedSlice,
            result = result,
            endsWithEquals = endsWithEquals,
        )
    }

    /**
     * Avoids firing inline calculator chips on dates (`2026-12-07`, `07/12/2026`),
     * phone numbers (`8-999-123-45-67`, `+7-999-123-45-67`), and zero-padded codes (`04-05`).
     * Explicit trailing `=` (e.g. `100-20-30=`) still evaluates normally.
     */
    private fun looksLikeDateOrPhoneOrCode(expr: String): Boolean {
        // 1. Multi-digit integer token with a leading zero (e.g. "07", "01", "004" — NOT "0", "0.5", "0,5")
        var i = 0
        while (i < expr.length) {
            if (expr[i] in '0'..'9') {
                val start = i
                while (i < expr.length && expr[i] in '0'..'9') i++
                val isDecimalFraction = start > 0 && (expr[start - 1] == '.' || expr[start - 1] == ',')
                if (!isDecimalFraction && (i - start) >= 2 && expr[start] == '0') {
                    return true
                }
            } else {
                i++
            }
        }
        // 2. Unspaced chains of 2+ hyphens or 2+ slashes (dates like 2026-12-7, 12/4/2026, phones like 8-916-555-35-35)
        if (' ' !in expr) {
            val hyphenCount = expr.count { it == '-' }
            val slashCount = expr.count { it == '/' }
            val hasOnlyHyphensAndLeadingPlus = hyphenCount >= 2 &&
                expr.all { it in '0'..'9' || it == '-' || it == '+' } &&
                expr.indexOf('+') <= 0
            val hasOnlySlashes = slashCount >= 2 && expr.all { it in '0'..'9' || it == '/' }
            if (hasOnlyHyphensAndLeadingPlus || hasOnlySlashes) {
                return true
            }
        }
        return false
    }

    private fun trimBeforeSpaceSeparatedNumber(expr: String): String {
        // Walk backwards; if we see `<digit/closeParen> <spaces> <digit/openParen>` with no operator between, stop there
        var i = expr.length - 1
        while (i > 0) {
            if (expr[i] == ' ') {
                var right = i + 1
                while (right < expr.length && expr[right] == ' ') right++
                var left = i - 1
                while (left >= 0 && expr[left] == ' ') left--
                if (left >= 0 && right < expr.length) {
                    val lc = expr[left]
                    val rc = expr[right]
                    val leftIsValueEnd = lc in '0'..'9' || lc == ')' || lc == '%'
                    val rightIsValueStart = rc in '0'..'9' || rc == '('
                    if (leftIsValueEnd && rightIsValueStart) {
                        return expr.substring(right)
                    }
                }
            }
            i--
        }
        return expr
    }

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
