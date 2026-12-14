package com.example.data

import kotlin.math.round

/**
 * Deterministic cent-precision financial math & calculator expression evaluator.
 * Prevents binary floating-point drift (e.g. 0.1 + 0.2 = 0.30000000000000004) across balances and splits.
 */
object MoneyMath {
    private const val MAX_FINANCE_CENTS: Long = 99_999_999_999L // ¥999,999,999.99 safe ceiling

    fun toCents(value: Double): Long {
        if (!value.isFinite()) return 0L
        val scaled = value * 100.0
        return when {
            scaled >= MAX_FINANCE_CENTS.toDouble() -> MAX_FINANCE_CENTS
            scaled <= -MAX_FINANCE_CENTS.toDouble() -> -MAX_FINANCE_CENTS
            else -> round(scaled).toLong()
        }
    }

    fun fromCents(cents: Long): Double {
        if (cents == 0L) return 0.0
        val clamped = cents.coerceIn(-MAX_FINANCE_CENTS, MAX_FINANCE_CENTS)
        return clamped / 100.0
    }

    fun roundCents(value: Double): Double {
        if (!value.isFinite()) return 0.0
        val cents = toCents(value)
        // Strictly normalize -0.0 to +0.0 so UI never formats "-¥0.00"
        return if (cents == 0L) 0.0 else cents / 100.0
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
     * Evaluates a simple +/- financial expression and returns a non-negative cent-rounded Double
     * immune to IEEE-754 drift, -0.0, and Long overflow on pasted huge numbers.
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
                        val termCents = toCents(v)
                        val signedTerm = sign * termCents
                        totalCents = (totalCents + signedTerm).coerceIn(-MAX_FINANCE_CENTS, MAX_FINANCE_CENTS)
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
            fromCents(totalCents.coerceAtLeast(0L))
        } catch (_: Exception) {
            0.0
        }
    }
}
