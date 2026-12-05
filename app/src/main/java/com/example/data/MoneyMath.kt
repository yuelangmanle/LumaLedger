package com.example.data

import kotlin.math.round

/**
 * Deterministic cent-precision financial math & calculator expression evaluator.
 * Prevents binary floating-point drift (e.g. 0.1 + 0.2 = 0.30000000000000004) across balances and splits.
 */
object MoneyMath {

    fun roundCents(value: Double): Double {
        if (!value.isFinite()) return 0.0
        return round(value * 100.0) / 100.0
    }

    /**
     * Safely appends a keypad token ('0'-'9', '.', '+', '-') to a calculator expression,
     * rejecting duplicate decimals in the same operand or consecutive operators.
     */
    fun appendKeypadToken(current: String, token: String, maxLength: Int = 20): String {
        if (current.length >= maxLength) return current
        return when (token) {
            "+", "-" -> {
                if (current.isEmpty()) return current
                val last = current.last()
                if (last == '+' || last == '-') {
                    current.dropLast(1) + token
                } else if (last == '.') {
                    current + "0" + token
                } else {
                    current + token
                }
            }
            "." -> {
                val lastOpIdx = maxOf(current.lastIndexOf('+'), current.lastIndexOf('-'))
                val currentSegment = if (lastOpIdx >= 0) current.substring(lastOpIdx + 1) else current
                if (currentSegment.contains('.')) {
                    current
                } else if (currentSegment.isEmpty()) {
                    current + "0."
                } else {
                    current + "."
                }
            }
            in "0".."9" -> {
                val lastOpIdx = maxOf(current.lastIndexOf('+'), current.lastIndexOf('-'))
                val currentSegment = if (lastOpIdx >= 0) current.substring(lastOpIdx + 1) else current
                val dotIdx = currentSegment.indexOf('.')
                // Limit fractional digits to 2 decimal places
                if (dotIdx >= 0 && currentSegment.length - dotIdx > 2) {
                    current
                } else if (currentSegment == "0") {
                    current.dropLast(1) + token
                } else {
                    current + token
                }
            }
            else -> current
        }
    }

    /**
     * Evaluates a simple +/- financial expression and returns a non-negative cent-rounded Double.
     */
    fun evaluateExpression(expr: String): Double {
        val clean = expr.trim()
        if (clean.isEmpty()) return 0.0
        return try {
            var totalCents = 0L
            var sign = 1L
            val num = StringBuilder()

            fun flush() {
                if (num.isNotEmpty()) {
                    val v = num.toString().toDoubleOrNull()
                    if (v != null && v.isFinite()) {
                        totalCents += sign * round(v * 100.0).toLong()
                    }
                    num.clear()
                }
            }

            for (ch in clean) {
                when (ch) {
                    '+' -> {
                        flush()
                        sign = 1L
                    }
                    '-' -> {
                        flush()
                        sign = -1L
                    }
                    in '0'..'9', '.' -> num.append(ch)
                }
            }
            flush()
            (totalCents.coerceAtLeast(0L)) / 100.0
        } catch (_: Exception) {
            0.0
        }
    }
}
