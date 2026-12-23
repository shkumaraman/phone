package com.ska.phone.core.telecom

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets

data class ParsedVCardContact(
    val firstName: String,
    val lastName: String,
    val displayName: String,
    val numbers: List<LabeledPhoneNumber>,
    val email: String = "",
    val note: String = ""
)

object VCardHelper {

    fun parseVCardStream(inputStream: InputStream): List<ParsedVCardContact> {
        val rawText = inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        val unfolded = unfoldLines(rawText)
        val results = mutableListOf<ParsedVCardContact>()

        var inCard = false
        var fn = ""
        var firstName = ""
        var lastName = ""
        var email = ""
        var note = ""
        val numbers = mutableListOf<LabeledPhoneNumber>()

        fun reset() {
            fn = ""
            firstName = ""
            lastName = ""
            email = ""
            note = ""
            numbers.clear()
        }

        unfolded.forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.equals("BEGIN:VCARD", ignoreCase = true) -> {
                    inCard = true
                    reset()
                }
                line.equals("END:VCARD", ignoreCase = true) -> {
                    if (inCard && numbers.isNotEmpty()) {
                        val combinedName = listOf(firstName, lastName)
                            .filter { it.isNotBlank() }
                            .joinToString(" ")
                        val resolvedDisplay = fn.ifBlank { combinedName }.ifBlank { numbers.first().number }
                        val resolvedFirst = firstName.ifBlank { resolvedDisplay.split(" ", limit = 2).firstOrNull().orEmpty() }
                        val resolvedLast = lastName.ifBlank {
                            val parts = resolvedDisplay.split(" ", limit = 2)
                            if (parts.size > 1) parts[1] else ""
                        }
                        val deduped = numbers.distinctBy { normalizePhoneNumber(it.number).ifBlank { it.number } }
                        results.add(
                            ParsedVCardContact(
                                firstName = resolvedFirst,
                                lastName = resolvedLast,
                                displayName = resolvedDisplay,
                                numbers = deduped,
                                email = email,
                                note = note
                            )
                        )
                    }
                    inCard = false
                    reset()
                }
                inCard -> {
                    val colonIndex = line.indexOf(':')
                    if (colonIndex <= 0) return@forEach
                    val header = line.substring(0, colonIndex).uppercase()
                    val valueRaw = line.substring(colonIndex + 1)
                    val isQp = header.contains("ENCODING=QUOTED-PRINTABLE")
                    val value = if (isQp) decodeQuotedPrintable(valueRaw) else unescapeValue(valueRaw)
                    val key = header.substringBefore(';')

                    when (key) {
                        "FN" -> if (value.isNotBlank()) fn = value.trim()
                        "N" -> {
                            val parts = value.split(';')
                            lastName = parts.getOrNull(0).orEmpty().trim()
                            firstName = parts.getOrNull(1).orEmpty().trim()
                        }
                        "TEL" -> {
                            val cleanedNumber = value.trim()
                            if (cleanedNumber.isNotBlank()) {
                                val label = when {
                                    header.contains("WORK") -> "Work"
                                    header.contains("HOME") -> "Home"
                                    header.contains("OTHER") -> "Other"
                                    else -> "Mobile"
                                }
                                numbers.add(LabeledPhoneNumber(number = cleanedNumber, label = label))
                            }
                        }
                        "EMAIL" -> if (email.isBlank() && value.isNotBlank()) email = value.trim()
                        "NOTE" -> if (note.isBlank() && value.isNotBlank()) note = value.trim()
                    }
                }
            }
        }
        return results
    }

    fun buildVCard(contact: DeviceContact): String {
        val sb = StringBuilder()
        sb.appendLine("BEGIN:VCARD")
        sb.appendLine("VERSION:3.0")
        sb.appendLine("N:${escapeValue(contact.lastName)};${escapeValue(contact.firstName)};;;")
        sb.appendLine("FN:${escapeValue(contact.displayName)}")
        contact.numbers.forEach { num ->
            val typeToken = when (num.label.lowercase()) {
                "home" -> "HOME"
                "work" -> "WORK"
                "other" -> "OTHER"
                else -> "CELL"
            }
            sb.appendLine("TEL;TYPE=$typeToken:${num.number.trim()}")
        }
        if (contact.email.isNotBlank()) {
            sb.appendLine("EMAIL;TYPE=INTERNET:${escapeValue(contact.email)}")
        }
        if (contact.note.isNotBlank()) {
            sb.appendLine("NOTE:${escapeValue(contact.note)}")
        }
        sb.appendLine("END:VCARD")
        return sb.toString()
    }

    fun buildVCardList(contacts: List<DeviceContact>): String {
        return contacts.joinToString("\n") { buildVCard(it) }
    }

    fun formatContactAsText(contact: DeviceContact): String {
        val lines = mutableListOf(contact.displayName)
        contact.numbers.forEach { num ->
            lines.add("${num.label}: ${num.number}")
        }
        if (contact.email.isNotBlank()) {
            lines.add("Email: ${contact.email}")
        }
        if (contact.note.isNotBlank()) {
            lines.add("Note: ${contact.note}")
        }
        return lines.joinToString("\n")
    }

    fun createShareVCardIntent(context: Context, contact: DeviceContact): Intent? {
        return runCatching {
            val safeName = contact.displayName
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "contact" }
            val dir = File(context.cacheDir, "shared_vcards").apply { mkdirs() }
            val file = File(dir, "$safeName.vcf")
            file.writeText(buildVCard(contact), StandardCharsets.UTF_8)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            Intent(Intent.ACTION_SEND).apply {
                type = "text/x-vcard"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, contact.displayName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }.getOrNull()
    }

    fun createShareTextIntent(title: String, body: String): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, body)
        }
    }

    private fun unfoldLines(raw: String): List<String> {
        val normalized = raw.replace("\r\n", "\n").replace("\r", "\n")
        val sourceLines = normalized.split('\n')
        val out = mutableListOf<String>()
        for (line in sourceLines) {
            if (line.isEmpty()) continue
            if ((line.startsWith(" ") || line.startsWith("\t")) && out.isNotEmpty()) {
                out[out.lastIndex] = out.last() + line.substring(1)
            } else if (out.isNotEmpty() && out.last().endsWith("=") && out.last().contains("QUOTED-PRINTABLE", ignoreCase = true)) {
                out[out.lastIndex] = out.last().dropLast(1) + line
            } else {
                out.add(line)
            }
        }
        return out
    }

    private fun decodeQuotedPrintable(input: String): String {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '=' && i + 2 < input.length) {
                val hex = input.substring(i + 1, i + 3)
                val parsed = hex.toIntOrNull(16)
                if (parsed != null) {
                    out.write(parsed)
                    i += 3
                    continue
                }
            }
            out.write(ch.code)
            i++
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
    }

    private fun escapeValue(value: String): String {
        return value
            .replace("\\", "\\\\")
            .replace("\n", "\\n")
            .replace(";", "\\;")
            .replace(",", "\\,")
    }

    private fun unescapeValue(value: String): String {
        return value
            .replace("\\n", "\n")
            .replace("\\N", "\n")
            .replace("\\;", ";")
            .replace("\\,", ",")
            .replace("\\\\", "\\")
    }
}
