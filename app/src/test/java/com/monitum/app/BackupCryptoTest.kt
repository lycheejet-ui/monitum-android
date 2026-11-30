package com.monitum.app

import com.monitum.app.data.backup.BackupCrypto
import com.monitum.app.data.backup.BackupDecryptionException
import com.monitum.app.data.backup.BackupEnvelopeMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

class BackupCryptoTest {

    private val metadata = BackupEnvelopeMetadata(
        appVersion = "1.1.0",
        createdAt = 1_796_000_000_000L,
        schemaVersion = 2,
        groupCount = 5,
        listCount = 3,
        taskCount = 12,
        subtaskCount = 20
    )

    @Test
    fun encryptDecrypt_roundTripPreservesChineseCaseContent() {
        val plaintext = """{"case":"张某诉李某合同纠纷","notes":"标的额 48 万元，2026 年 12 月开庭"}"""
        val password = "MonitumStrongPassword!2026".toCharArray()

        val envelope = BackupCrypto.encrypt(
            plaintextJson = plaintext,
            password = password,
            metadata = metadata,
            iterations = 10_000
        )

        val encodedBytes = BackupCrypto.encodeEnvelope(envelope)
        val rawEnvelopeStr = String(encodedBytes, Charsets.UTF_8)
        // Ensure zero plaintext leakage inside the uploaded JSON envelope
        assertFalse(rawEnvelopeStr.contains("张某诉李某"))
        assertFalse(rawEnvelopeStr.contains("48 万元"))

        val decodedEnvelope = BackupCrypto.decodeEnvelope(encodedBytes)
        val restored = BackupCrypto.decrypt(decodedEnvelope, password)
        assertEquals(plaintext, restored)
    }

    @Test
    fun encrypt_generatesUniqueSaltAndIvEveryTime() {
        val plaintext = """{"data":"sensitive"}"""
        val password = "AnotherPassword123".toCharArray()

        val e1 = BackupCrypto.encrypt(plaintext, password, metadata, iterations = 10_000)
        val e2 = BackupCrypto.encrypt(plaintext, password, metadata, iterations = 10_000)

        assertNotEquals(e1.saltBase64, e2.saltBase64)
        assertNotEquals(e1.ivBase64, e2.ivBase64)
        assertNotEquals(e1.ciphertextBase64, e2.ciphertextBase64)
    }

    @Test(expected = BackupDecryptionException::class)
    fun decrypt_withWrongPassword_throwsDecryptionException() {
        val envelope = BackupCrypto.encrypt(
            plaintextJson = """{"secret":"confidential"}""",
            password = "CorrectPassword!".toCharArray(),
            metadata = metadata,
            iterations = 10_000
        )
        BackupCrypto.decrypt(envelope, "WrongPassword!".toCharArray())
    }

    @Test(expected = BackupDecryptionException::class)
    fun decrypt_withTamperedMetadataAad_throwsDecryptionException() {
        val password = "CorrectPassword!".toCharArray()
        val envelope = BackupCrypto.encrypt(
            plaintextJson = """{"secret":"confidential"}""",
            password = password,
            metadata = metadata,
            iterations = 10_000
        )
        // Tamper createdAt (part of AES-GCM AAD)
        BackupCrypto.decrypt(envelope.copy(createdAt = metadata.createdAt + 1), password)
    }
}
