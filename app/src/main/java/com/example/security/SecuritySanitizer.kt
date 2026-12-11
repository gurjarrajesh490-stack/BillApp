package com.example.security

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Security sanitization helpers for spreadsheet exports (CSV formula neutralization)
 * and bounded file reads (protection against oversized/malformed import files).
 */
object SecuritySanitizer {

    private val NUMERIC_VALUE_REGEX = Regex("^[+-]?\\d+(\\.\\d+)?%?$")
    private const val MAX_DEFAULT_IMPORT_BYTES = 15 * 1024 * 1024 // 15 MB

    /**
     * Neutralizes spreadsheet formula injection in CSV cells.
     * Any non-numeric text beginning with `=`, `+`, `-`, `@`, `\t`, or `\r` is prefixed with a
     * single quote so Excel / LibreOffice / Google Sheets treat it strictly as literal text.
     */
    fun neutralizeCsvFormula(raw: String): String {
        val cleaned = raw
            .replace("\r\n", " ")
            .replace("\n", " ")
            .replace("\r", " ")
            .replace("\u0000", "")
        if (cleaned.isEmpty()) return cleaned
        val trimmedStart = cleaned.trimStart()
        if (trimmedStart.isEmpty()) return cleaned

        val firstChar = trimmedStart[0]
        val isDangerousPrefix = firstChar == '=' ||
            firstChar == '+' ||
            firstChar == '-' ||
            firstChar == '@' ||
            cleaned[0] == '\t'

        if (!isDangerousPrefix) return cleaned

        // Preserve legitimate pure numbers (e.g. "-120.50", "+0.35", "-12.5%")
        if (NUMERIC_VALUE_REGEX.matches(trimmedStart)) {
            return cleaned
        }
        return "'$cleaned"
    }

    /**
     * Escapes a single CSV field after neutralizing potential formula prefixes.
     */
    fun escapeSafeCsvField(raw: String): String {
        val safe = neutralizeCsvFormula(raw)
        return if (
            safe.contains(',') ||
            safe.contains('"') ||
            safe.startsWith(' ') ||
            safe.endsWith(' ')
        ) {
            "\"${safe.replace("\"", "\"\"")}\""
        } else {
            safe
        }
    }

    /**
     * Reads an InputStream up to [maxBytes], throwing an IllegalArgumentException if the file
     * exceeds the allowed limit (prevents OutOfMemory / oversized-file denial of service).
     */
    fun readBoundedBytes(
        inputStream: InputStream,
        maxBytes: Int = MAX_DEFAULT_IMPORT_BYTES,
    ): ByteArray {
        val buffer = ByteArray(8 * 1024)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = inputStream.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                val maxMb = (maxBytes / (1024 * 1024)).coerceAtLeast(1)
                throw IllegalArgumentException(
                    "Selected file is too large (maximum allowed size is ${maxMb} MB).",
                )
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
