package com.monitum.app

import com.monitum.app.data.backup.BackupCrypto
import com.monitum.app.data.backup.BackupDecryptionException
import com.monitum.app.data.backup.BackupEnvelopeMetadata
import com.monitum.app.data.backup.EncryptedBackupEnvelope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.fail
import org.junit.Test
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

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

    @Test
    fun encrypt_usesFormatVersion2_andDetectsTamperingAcrossAllEnvelopeFields() {
        val password = "V2EnvelopePassword!".toCharArray()
        val fullMetadata = metadata.copy(
            dataRevision = 42L,
            backupTrigger = "MANUAL",
            workflowTemplateCount = 7
        )
        val envelope = BackupCrypto.encrypt(
            plaintextJson = """{"secret":"v2-aad-protected"}""",
            password = password,
            metadata = fullMetadata,
            iterations = 10_000
        )
        assertEquals(BackupCrypto.FORMAT_VERSION, envelope.formatVersion)
        assertEquals(7, envelope.workflowTemplateCount)

        val tamperedCases: List<Pair<String, EncryptedBackupEnvelope>> = listOf(
            "appVersion" to envelope.copy(appVersion = "9.9.9"),
            "schemaVersion" to envelope.copy(schemaVersion = fullMetadata.schemaVersion + 1),
            "groupCount" to envelope.copy(groupCount = fullMetadata.groupCount + 1),
            "listCount" to envelope.copy(listCount = fullMetadata.listCount + 1),
            "taskCount" to envelope.copy(taskCount = fullMetadata.taskCount + 1),
            "subtaskCount" to envelope.copy(subtaskCount = fullMetadata.subtaskCount + 1),
            "workflowTemplateCount" to envelope.copy(workflowTemplateCount = fullMetadata.workflowTemplateCount + 1),
            "dataRevision" to envelope.copy(dataRevision = fullMetadata.dataRevision + 1),
            "backupTrigger" to envelope.copy(backupTrigger = "AUTO"),
            "iterations" to envelope.copy(iterations = 10_001),
            "cipher" to envelope.copy(cipher = "AES/CBC/PKCS5Padding")
        )

        tamperedCases.forEach { (field, tampered) ->
            try {
                BackupCrypto.decrypt(tampered, password)
                fail("Expected tampering on '$field' to be rejected by V2 AAD")
            } catch (_: BackupDecryptionException) {
                // Expected
            }
        }
    }

    @Test
    fun decrypt_legacyV1Envelope_remainsBackwardCompatible() {
        val plaintext = """{"legacy":"兼容 V1 备份"}"""
        val password = "LegacyV1Password!".toCharArray()
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val spec = PBEKeySpec(password, salt, 10_000, 256)
        val keyBytes = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD("monitum-backup-v1|${metadata.schemaVersion}|${metadata.createdAt}".toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        val encoder = Base64.getEncoder()
        val v1Envelope = EncryptedBackupEnvelope(
            formatVersion = BackupCrypto.LEGACY_FORMAT_VERSION,
            iterations = 10_000,
            saltBase64 = encoder.encodeToString(salt),
            ivBase64 = encoder.encodeToString(iv),
            ciphertextBase64 = encoder.encodeToString(ciphertext),
            appVersion = metadata.appVersion,
            createdAt = metadata.createdAt,
            schemaVersion = metadata.schemaVersion,
            groupCount = metadata.groupCount,
            listCount = metadata.listCount,
            taskCount = metadata.taskCount,
            subtaskCount = metadata.subtaskCount
        )

        val decoded = BackupCrypto.decodeEnvelope(BackupCrypto.encodeEnvelope(v1Envelope))
        assertEquals(1, decoded.formatVersion)
        assertEquals(plaintext, BackupCrypto.decrypt(decoded, password))
    }

    @Test
    fun decrypt_rejectsKdfIterationsOutsideSupportedRangeBeforeDerivation() {
        val password = "BoundedKdfPassword!".toCharArray()
        val envelope = BackupCrypto.encrypt(
            plaintextJson = "{\"secret\":\"bounded\"}",
            password = password,
            metadata = metadata,
            iterations = BackupCrypto.MIN_ITERATIONS
        )

        try {
            BackupCrypto.decrypt(envelope.copy(iterations = BackupCrypto.MAX_ITERATIONS + 1), password)
            fail("Expected oversized KDF iteration count to be rejected")
        } catch (_: BackupDecryptionException) {
            // Rejected before PBKDF2 work begins.
        }
    }
}
