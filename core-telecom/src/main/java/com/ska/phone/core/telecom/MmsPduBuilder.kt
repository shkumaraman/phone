package com.ska.phone.core.telecom

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

object MmsPduBuilder {
    private const val HEADER_MESSAGE_TYPE = 0x8C
    private const val HEADER_TRANSACTION_ID = 0x98
    private const val HEADER_MMS_VERSION = 0x8D
    private const val HEADER_FROM = 0x89
    private const val HEADER_TO = 0x97
    private const val HEADER_CONTENT_TYPE = 0x84

    private const val VALUE_SEND_REQ = 0x80
    private const val VALUE_MMS_VERSION_1_2 = 0x92
    private const val VALUE_INSERT_ADDRESS_TOKEN = 0x81
    private const val VALUE_MULTIPART_MIXED = 0xA3

    fun buildSendReq(
        toAddress: String,
        imageBytes: ByteArray,
        imageMimeType: String = "image/jpeg",
        caption: String = ""
    ): ByteArray {
        val out = ByteArrayOutputStream()

        out.write(HEADER_MESSAGE_TYPE)
        out.write(VALUE_SEND_REQ)

        out.write(HEADER_TRANSACTION_ID)
        writeTextString(out, "T${System.currentTimeMillis()}")

        out.write(HEADER_MMS_VERSION)
        out.write(VALUE_MMS_VERSION_1_2)

        out.write(HEADER_FROM)
        out.write(1)
        out.write(VALUE_INSERT_ADDRESS_TOKEN)

        val formattedTo = formatMmsAddress(toAddress)
        out.write(HEADER_TO)
        writeTextString(out, formattedTo)

        out.write(HEADER_CONTENT_TYPE)
        out.write(VALUE_MULTIPART_MIXED)

        val hasCaption = caption.isNotBlank()
        val partCount = if (hasCaption) 2 else 1
        writeUintVar(out, partCount)

        writePart(
            out = out,
            contentType = imageMimeType,
            contentId = "image.jpg",
            data = imageBytes
        )

        if (hasCaption) {
            writePart(
                out = out,
                contentType = "text/plain",
                contentId = "caption.txt",
                data = caption.trim().toByteArray(StandardCharsets.UTF_8),
                isTextUtf8 = true
            )
        }

        return out.toByteArray()
    }

    private fun writePart(
        out: ByteArrayOutputStream,
        contentType: String,
        contentId: String,
        data: ByteArray,
        isTextUtf8: Boolean = false
    ) {
        val headerStream = ByteArrayOutputStream()
        if (isTextUtf8) {
            val ctBytes = contentType.toByteArray(StandardCharsets.US_ASCII)
            val paramStream = ByteArrayOutputStream()
            paramStream.write(ctBytes)
            paramStream.write(0x00)
            paramStream.write(0x81)
            paramStream.write(0xEA)
            writeValueLength(headerStream, paramStream.size())
            headerStream.write(paramStream.toByteArray())
        } else {
            writeTextString(headerStream, contentType)
        }
        headerStream.write(0xC0)
        headerStream.write(0x22)
        writeTextString(headerStream, contentId)
        val headerBytes = headerStream.toByteArray()

        writeUintVar(out, headerBytes.size)
        writeUintVar(out, data.size)
        out.write(headerBytes)
        out.write(data)
    }

    private fun writeTextString(out: ByteArrayOutputStream, text: String) {
        val bytes = text.toByteArray(StandardCharsets.US_ASCII)
        if (bytes.isNotEmpty() && (bytes[0].toInt() and 0xFF) >= 0x80) {
            out.write(0x7F)
        }
        out.write(bytes)
        out.write(0x00)
    }

    private fun writeUintVar(out: ByteArrayOutputStream, value: Int) {
        var v = value
        val buffer = ByteArray(5)
        var count = 0
        buffer[count++] = (v and 0x7F).toByte()
        v = v ushr 7
        while (v > 0) {
            buffer[count++] = ((v and 0x7F) or 0x80).toByte()
            v = v ushr 7
        }
        for (i in count - 1 downTo 0) {
            out.write(buffer[i].toInt())
        }
    }

    private fun writeValueLength(out: ByteArrayOutputStream, length: Int) {
        if (length < 31) {
            out.write(length)
        } else {
            out.write(31)
            writeUintVar(out, length)
        }
    }

    private fun formatMmsAddress(address: String): String {
        val trimmed = address.trim()
        return if (trimmed.contains("@")) {
            trimmed
        } else {
            "${normalizePhoneNumber(trimmed)}/TYPE=PLMN"
        }
    }
}
