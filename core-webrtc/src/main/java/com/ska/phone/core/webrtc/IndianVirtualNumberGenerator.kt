package com.ska.phone.core.webrtc

import java.security.SecureRandom

object IndianVirtualNumberGenerator {
    private val random = SecureRandom()
    private val startingDigits = charArrayOf('9', '8', '7', '6')

    fun generateE164(): String {
        val first = startingDigits[random.nextInt(startingDigits.size)]
        val rest = buildString {
            repeat(9) {
                append(random.nextInt(10))
            }
        }
        return "+91$first$rest"
    }

    fun formatDisplay(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        val tenDigits = when {
            digits.length == 12 && digits.startsWith("91") -> digits.substring(2)
            digits.length == 10 -> digits
            else -> return raw
        }
        return "+91 ${tenDigits.substring(0, 5)} ${tenDigits.substring(5)}"
    }

    fun normalizeToE164(raw: String): String {
        val trimmed = raw.trim()
        val digits = trimmed.filter { it.isDigit() }
        return when {
            digits.length == 11 && digits.startsWith("0") -> "+91${digits.substring(1)}"
            digits.length == 10 -> "+91$digits"
            digits.length == 12 && digits.startsWith("91") -> "+$digits"
            trimmed.startsWith("+") && digits.isNotEmpty() -> "+$digits"
            else -> digits
        }
    }

    fun isValidIndianNumber(raw: String): Boolean {
        val e164 = normalizeToE164(raw)
        return e164.startsWith("+91") && e164.length == 13 && e164.substring(3).all { it.isDigit() }
    }
}
