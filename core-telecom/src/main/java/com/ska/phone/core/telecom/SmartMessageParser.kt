package com.ska.phone.core.telecom

data class TextMatchSpan(
    val value: String,
    val start: Int,
    val end: Int
)

object SmartMessageParser {
    private val OTP_KEYWORD_BEFORE_REGEX = Regex(
        """(?i)\b(?:otp|one[\s-]?time[\s-]?password|verification\s+code|verify(?:ing)?\s+(?:code|with)|security\s+code|login\s+code|auth(?:entication)?\s+code|passcode|pin|secret\s+code|confirmation\s+code|confirm(?:ation)?\s+with|code)\b[^0-9A-Za-z]{0,20}(?:is\s+|:\s*|-\s*|=\s*)?(?:G-)?(\d{4,8})\b"""
    )
    private val OTP_KEYWORD_AFTER_REGEX = Regex(
        """(?i)\b(\d{4,8})\b\s+(?:is\s+(?:your|the)\s+)?(?:otp|one[\s-]?time[\s-]?password|verification\s+code|security\s+code|login\s+code|passcode|secret\s+code|confirmation\s+code|code)\b"""
    )
    private val OTP_FALLBACK_CONTEXT = Regex(
        """(?i)\b(?:otp|one[\s-]?time|verification|verify|passcode|do\s+not\s+share|don't\s+share|valid\s+for\s+\d+\s*(?:min|sec))\b"""
    )
    private val STANDALONE_DIGITS_REGEX = Regex("""\b(\d{4,8})\b""")

    private val PHONE_NUMBER_REGEX = Regex(
        """(?<![A-Za-z0-9/])(?:\+?\d{1,3}[\s-]?)?(?:\(\d{2,5}\)[\s-]?|\d{2,5}[\s-]+)\d{3,5}[\s-]?\d{3,5}\b|(?<![A-Za-z0-9/])(?:\+91[\s-]?)?[6-9]\d{9}\b|(?<![A-Za-z0-9/])1800[\s-]?\d{3}[\s-]?\d{3,4}\b|(?<![A-Za-z0-9/])1860[\s-]?\d{3}[\s-]?\d{4}\b"""
    )

    private val URL_REGEX = Regex(
        """(?i)\bhttps?://[^\s<>"{}|\\^`\[\]]+"""
    )

    private val TRAILING_URL_PUNCTUATION = charArrayOf('.', ',', ')', ']', ';', ':', '!', '?', '\'', '"')

    fun extractOtp(text: String): String? {
        if (text.isBlank()) return null

        OTP_KEYWORD_BEFORE_REGEX.find(text)?.let { match ->
            val candidate = match.groupValues[1]
            if (isPlausibleOtp(candidate, text)) return candidate
        }
        OTP_KEYWORD_AFTER_REGEX.find(text)?.let { match ->
            val candidate = match.groupValues[1]
            if (isPlausibleOtp(candidate, text)) return candidate
        }
        if (OTP_FALLBACK_CONTEXT.containsMatchIn(text)) {
            val candidates = STANDALONE_DIGITS_REGEX.findAll(text)
                .map { it.groupValues[1] }
                .filter { isPlausibleOtp(it, text) }
                .toList()
            if (candidates.size == 1) {
                return candidates.first()
            }
            return candidates.firstOrNull { it.length in 4..6 }
        }
        return null
    }

    private fun isPlausibleOtp(candidate: String, fullText: String): Boolean {
        if (candidate.length !in 4..8) return false
        if (!candidate.all { it.isDigit() }) return false
        if (candidate.length == 4 && (candidate.startsWith("19") || candidate.startsWith("20"))) {
            // Avoid accidentally treating a year like "2026" as an OTP unless preceded by explicit OTP/PIN phrasing
            val idx = fullText.indexOf(candidate)
            val windowStart = (idx - 16).coerceAtLeast(0)
            val prefix = fullText.substring(windowStart, idx.coerceAtLeast(0)).lowercase()
            if (!prefix.contains("otp") && !prefix.contains("pin") && !prefix.contains("code")) {
                return false
            }
        }
        return true
    }

    fun findOtpSpan(text: String, otp: String): TextMatchSpan? {
        if (text.isBlank() || otp.isBlank()) return null
        val exact = Regex("""(?<!\d)${Regex.escape(otp)}(?!\d)""").find(text) ?: return null
        return TextMatchSpan(value = otp, start = exact.range.first, end = exact.range.last + 1)
    }

    fun extractUrls(text: String): List<TextMatchSpan> {
        if (text.isBlank()) return emptyList()
        return URL_REGEX.findAll(text).mapNotNull { match ->
            var end = match.range.last + 1
            while (end > match.range.first && text[end - 1] in TRAILING_URL_PUNCTUATION) {
                end--
            }
            val cleaned = text.substring(match.range.first, end)
            if (cleaned.startsWith("http://", ignoreCase = true) || cleaned.startsWith("https://", ignoreCase = true)) {
                TextMatchSpan(value = cleaned, start = match.range.first, end = end)
            } else {
                null
            }
        }.toList()
    }

    fun extractPhoneNumbers(text: String, ignoreOtp: String? = null, urlSpans: List<TextMatchSpan> = emptyList()): List<TextMatchSpan> {
        if (text.isBlank()) return emptyList()
        val urls = if (urlSpans.isEmpty()) extractUrls(text) else urlSpans
        return PHONE_NUMBER_REGEX.findAll(text).mapNotNull { match ->
            val start = match.range.first
            val end = match.range.last + 1
            if (urls.any { start < it.end && end > it.start }) return@mapNotNull null
            val raw = match.value.trim()
            val digitsOnly = raw.filter { it.isDigit() }
            if (digitsOnly.length !in 7..15) return@mapNotNull null
            if (!ignoreOtp.isNullOrBlank() && digitsOnly == ignoreOtp) return@mapNotNull null
            // Avoid matching plain currency amounts with spaces/decimals
            if (raw.contains('.')) return@mapNotNull null
            TextMatchSpan(value = raw, start = start, end = end)
        }.toList()
    }

    fun isReadOnlySender(address: String): Boolean {
        val trimmed = address.trim()
        if (trimmed.isBlank()) return false
        // Alphanumeric DLT/company headers like VK-HDFCBK, AD-AMAZON, JIOINF
        if (trimmed.any { it.isLetter() }) return true
        // Transactional numeric short codes (3-6 digits, no '+' country code)
        if (!trimmed.startsWith("+") && trimmed.all { it.isDigit() } && trimmed.length in 3..6) {
            return true
        }
        return false
    }

    fun isCallableSender(address: String): Boolean {
        val trimmed = address.trim()
        if (trimmed.isBlank()) return false
        if (trimmed.any { it.isLetter() }) return false
        return trimmed.any { it.isDigit() }
    }

    fun extractDialableText(raw: String): String {
        val sb = StringBuilder()
        for (ch in raw.trim()) {
            when {
                ch.isDigit() || ch == '*' || ch == '#' -> sb.append(ch)
                ch == '+' && sb.isEmpty() -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
