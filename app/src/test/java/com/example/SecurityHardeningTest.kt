package com.example

import com.example.security.AppCryptoVault
import com.example.security.SecuritySanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class SecurityHardeningTest {

    @Test
    fun pinHashingUsesRandomSaltAndVerifiesCorrectly() {
        val hash1 = AppCryptoVault.hashPin("4829")
        val hash2 = AppCryptoVault.hashPin("4829")

        assertTrue(hash1.startsWith("KBPIN1:"))
        assertFalse("Hash must never contain plaintext PIN", hash1.contains("4829"))
        assertNotEquals("Each PIN hash must use a unique random salt", hash1, hash2)

        assertTrue(AppCryptoVault.verifyPin("4829", hash1))
        assertTrue(AppCryptoVault.verifyPin("4829", hash2))
        assertFalse(AppCryptoVault.verifyPin("4820", hash1))
        assertFalse(AppCryptoVault.verifyPin("0000", hash1))
        assertFalse(AppCryptoVault.verifyPin("", hash1))
        assertFalse(AppCryptoVault.verifyPin("abcd", hash1))
    }

    @Test(expected = IllegalArgumentException::class)
    fun pinHashingRejectsTooShortPin() {
        AppCryptoVault.hashPin("123")
    }

    @Test(expected = IllegalArgumentException::class)
    fun pinHashingRejectsNonDigitPin() {
        AppCryptoVault.hashPin("12a4")
    }

    @Test
    fun decryptLocalPayloadPassesThroughLegacyJsonAndRejectsCorruptEnvelope() {
        val legacyJson = """{"format":"khatabill_backup_v1","invoices":[]}"""
        val legacyRes = AppCryptoVault.decryptLocalPayload(legacyJson)
        assertFalse(legacyRes.wasEncrypted)
        assertFalse(legacyRes.decryptionFailed)
        assertEquals(legacyJson, legacyRes.plaintext)

        val corrupt = AppCryptoVault.decryptLocalPayload("KBENC1:not_valid_envelope")
        assertTrue(corrupt.wasEncrypted)
        assertTrue(corrupt.decryptionFailed)
        assertEquals("", corrupt.plaintext)
    }

    @Test
    fun csvFormulaInjectionIsNeutralizedWhileNumbersRemainIntact() {
        assertEquals("'=CMD|' /C calc'!A0", SecuritySanitizer.neutralizeCsvFormula("=CMD|' /C calc'!A0"))
        assertEquals("'+SUM(A1:A10)", SecuritySanitizer.neutralizeCsvFormula("+SUM(A1:A10)"))
        assertEquals("'-2+3+cmd|' /C calc'!A0", SecuritySanitizer.neutralizeCsvFormula("-2+3+cmd|' /C calc'!A0"))
        assertEquals("'@HYPERLINK(\"https://evil.test\")", SecuritySanitizer.neutralizeCsvFormula("@HYPERLINK(\"https://evil.test\")"))

        // Legitimate numeric values must NOT be altered so accounting spreadsheets stay numeric
        assertEquals("-1250.75", SecuritySanitizer.neutralizeCsvFormula("-1250.75"))
        assertEquals("+45.00", SecuritySanitizer.neutralizeCsvFormula("+45.00"))
        assertEquals("-12.5%", SecuritySanitizer.neutralizeCsvFormula("-12.5%"))
        assertEquals("Shree Balaji Transport", SecuritySanitizer.neutralizeCsvFormula("Shree Balaji Transport"))
    }

    @Test
    fun csvFieldEscapingQuotesCommasAndNeutralizesFormulas() {
        assertEquals("\"'=1+1,test\"", SecuritySanitizer.escapeSafeCsvField("=1+1,test"))
        assertEquals("\"A \"\"Quoted\"\" Corp\"", SecuritySanitizer.escapeSafeCsvField("A \"Quoted\" Corp"))
    }

    @Test
    fun boundedFileReadAllowsValidSizeAndRejectsOversizedPayload() {
        val small = ByteArray(1024) { 0x41 }
        val result = SecuritySanitizer.readBoundedBytes(ByteArrayInputStream(small), maxBytes = 2048)
        assertEquals(1024, result.size)

        val oversized = ByteArray(4096) { 0x42 }
        var threw = false
        try {
            SecuritySanitizer.readBoundedBytes(ByteArrayInputStream(oversized), maxBytes = 2048)
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertTrue("Expected oversized stream to be rejected", threw)
    }
}
