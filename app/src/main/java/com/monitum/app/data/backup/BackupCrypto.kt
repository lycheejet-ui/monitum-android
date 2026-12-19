package com.monitum.app.data.backup

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class EncryptedBackupEnvelope(
    val formatVersion: Int = BackupCrypto.FORMAT_VERSION,
    val kdf: String = "PBKDF2WithHmacSHA256",
    val iterations: Int = BackupCrypto.DEFAULT_ITERATIONS,
    val cipher: String = "AES/GCM/NoPadding",
    val saltBase64: String,
    val ivBase64: String,
    val ciphertextBase64: String,
    val appVersion: String,
    val createdAt: Long,
    val schemaVersion: Int,
    val groupCount: Int,
    val listCount: Int,
    val taskCount: Int,
    val subtaskCount: Int,
    val dataRevision: Long = 0L,
    val backupTrigger: String = "AUTO",
    val workflowTemplateCount: Int = 0
)

data class BackupEnvelopeMetadata(
    val appVersion: String,
    val createdAt: Long,
    val schemaVersion: Int,
    val groupCount: Int,
    val listCount: Int,
    val taskCount: Int,
    val subtaskCount: Int,
    val dataRevision: Long = 0L,
    val backupTrigger: String = "AUTO",
    val workflowTemplateCount: Int = 0
)

@Serializable
private data class CanonicalEnvelopeAad(
    val formatVersion: Int,
    val kdf: String,
    val iterations: Int,
    val cipher: String,
    val saltBase64: String,
    val appVersion: String,
    val createdAt: Long,
    val schemaVersion: Int,
    val groupCount: Int,
    val listCount: Int,
    val taskCount: Int,
    val subtaskCount: Int,
    val dataRevision: Long,
    val backupTrigger: String,
    val workflowTemplateCount: Int
)

class BackupDecryptionException(message: String, cause: Throwable? = null) : Exception(message, cause)

object BackupCrypto {
    const val LEGACY_FORMAT_VERSION = 1
    const val FORMAT_VERSION = 2
    const val MIN_ITERATIONS = 10_000
    const val MAX_ITERATIONS = 2_000_000
    const val DEFAULT_ITERATIONS = 600_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"

    private val secureRandom = SecureRandom()
    private val json = Json {
        prettyPrint = false
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun encrypt(
        plaintextJson: String,
        password: CharArray,
        metadata: BackupEnvelopeMetadata,
        iterations: Int = DEFAULT_ITERATIONS
    ): EncryptedBackupEnvelope {
        require(password.isNotEmpty()) { "Backup password must not be empty" }
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) {
            "KDF iteration count must be between $MIN_ITERATIONS and $MAX_ITERATIONS"
        }

        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val keyBytes = deriveKey(password, salt, iterations)
        try {
            val encoder = Base64.getEncoder()
            val saltBase64 = encoder.encodeToString(salt)
            val ivBase64 = encoder.encodeToString(iv)
            val aadBytes = buildAadV2(
                CanonicalEnvelopeAad(
                    formatVersion = FORMAT_VERSION,
                    kdf = KDF_ALGORITHM,
                    iterations = iterations,
                    cipher = CIPHER_TRANSFORMATION,
                    saltBase64 = saltBase64,
                    appVersion = metadata.appVersion,
                    createdAt = metadata.createdAt,
                    schemaVersion = metadata.schemaVersion,
                    groupCount = metadata.groupCount,
                    listCount = metadata.listCount,
                    taskCount = metadata.taskCount,
                    subtaskCount = metadata.subtaskCount,
                    dataRevision = metadata.dataRevision,
                    backupTrigger = metadata.backupTrigger,
                    workflowTemplateCount = metadata.workflowTemplateCount
                )
            )
            val secretKey = SecretKeySpec(keyBytes, "AES")
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(aadBytes)
            val ciphertext = cipher.doFinal(plaintextJson.toByteArray(Charsets.UTF_8))

            return EncryptedBackupEnvelope(
                formatVersion = FORMAT_VERSION,
                kdf = KDF_ALGORITHM,
                iterations = iterations,
                cipher = CIPHER_TRANSFORMATION,
                saltBase64 = saltBase64,
                ivBase64 = ivBase64,
                ciphertextBase64 = encoder.encodeToString(ciphertext),
                appVersion = metadata.appVersion,
                createdAt = metadata.createdAt,
                schemaVersion = metadata.schemaVersion,
                groupCount = metadata.groupCount,
                listCount = metadata.listCount,
                taskCount = metadata.taskCount,
                subtaskCount = metadata.subtaskCount,
                dataRevision = metadata.dataRevision,
                backupTrigger = metadata.backupTrigger,
                workflowTemplateCount = metadata.workflowTemplateCount
            )
        } finally {
            keyBytes.fill(0)
        }
    }

    fun decrypt(
        envelope: EncryptedBackupEnvelope,
        password: CharArray
    ): String {
        if (password.isEmpty()) {
            throw BackupDecryptionException("请输入备份加密密码。")
        }
        if ((envelope.formatVersion != FORMAT_VERSION && envelope.formatVersion != LEGACY_FORMAT_VERSION) ||
            envelope.kdf != KDF_ALGORITHM
        ) {
            throw BackupDecryptionException("不支持的加密备份格式版本。")
        }
        validateKdfIterations(envelope.iterations)
        val decoder = Base64.getDecoder()
        val salt = runCatching { decoder.decode(envelope.saltBase64) }
            .getOrElse { throw BackupDecryptionException("备份加密参数损坏。", it) }
        val iv = runCatching { decoder.decode(envelope.ivBase64) }
            .getOrElse { throw BackupDecryptionException("备份初始化向量损坏。", it) }
        val ciphertext = runCatching { decoder.decode(envelope.ciphertextBase64) }
            .getOrElse { throw BackupDecryptionException("备份密文格式损坏。", it) }

        val keyBytes = deriveKey(password, salt, envelope.iterations)
        return try {
            val aadBytes = if (envelope.formatVersion == LEGACY_FORMAT_VERSION) {
                buildAadV1(envelope.formatVersion, envelope.schemaVersion, envelope.createdAt)
            } else {
                buildAadV2(
                    CanonicalEnvelopeAad(
                        formatVersion = envelope.formatVersion,
                        kdf = envelope.kdf,
                        iterations = envelope.iterations,
                        cipher = envelope.cipher,
                        saltBase64 = envelope.saltBase64,
                        appVersion = envelope.appVersion,
                        createdAt = envelope.createdAt,
                        schemaVersion = envelope.schemaVersion,
                        groupCount = envelope.groupCount,
                        listCount = envelope.listCount,
                        taskCount = envelope.taskCount,
                        subtaskCount = envelope.subtaskCount,
                        dataRevision = envelope.dataRevision,
                        backupTrigger = envelope.backupTrigger,
                        workflowTemplateCount = envelope.workflowTemplateCount
                    )
                )
            }
            val secretKey = SecretKeySpec(keyBytes, "AES")
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(aadBytes)
            val plaintextBytes = cipher.doFinal(ciphertext)
            String(plaintextBytes, Charsets.UTF_8)
        } catch (e: AEADBadTagException) {
            throw BackupDecryptionException("备份密码不正确或文件已被篡改。", e)
        } catch (e: Exception) {
            throw BackupDecryptionException("解密失败：${e.localizedMessage ?: "数据格式异常"}", e)
        } finally {
            keyBytes.fill(0)
        }
    }

    fun encodeEnvelope(envelope: EncryptedBackupEnvelope): ByteArray =
        json.encodeToString(envelope).toByteArray(Charsets.UTF_8)

    fun decodeEnvelope(bytes: ByteArray): EncryptedBackupEnvelope {
        val envelope = runCatching {
            json.decodeFromString<EncryptedBackupEnvelope>(String(bytes, Charsets.UTF_8))
        }.getOrElse {
            throw BackupDecryptionException("云端备份文件结构无效，无法解析加密信封。", it)
        }
        validateKdfIterations(envelope.iterations)
        return envelope
    }

    private fun validateKdfIterations(iterations: Int) {
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) {
            throw BackupDecryptionException("备份 KDF 参数无效，迭代次数超出允许范围。")
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val factory = SecretKeyFactory.getInstance(KDF_ALGORITHM)
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        return try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun buildAadV1(formatVersion: Int, schemaVersion: Int, createdAt: Long): ByteArray =
        "monitum-backup-v$formatVersion|$schemaVersion|$createdAt".toByteArray(Charsets.UTF_8)

    private fun buildAadV2(aadModel: CanonicalEnvelopeAad): ByteArray {
        val canonical = json.encodeToString(aadModel).toByteArray(Charsets.UTF_8)
        return MessageDigest.getInstance("SHA-256").digest(canonical)
    }
}

/**
 * Caches the user's cloud backup password encrypted inside Android Keystore so WorkManager
 * automatic backups can encrypt snapshots unattended without storing plaintext secrets.
 */
class BackupPasswordStore(
    context: Context,
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
    prefsName: String = DEFAULT_PREFS_NAME
) {
    private val prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    companion object {
        private const val DEFAULT_KEY_ALIAS = "monitum_drive_backup_pwd_key"
        private const val DEFAULT_PREFS_NAME = "monitum_drive_pwd_store"
        private const val KEY_WRAPPED_PWD = "wrapped_password"
        private const val KEY_WRAPPED_IV = "wrapped_iv"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val GCM_MODE = "AES/GCM/NoPadding"
    }

    fun hasCachedPassword(): Boolean =
        !prefs.getString(KEY_WRAPPED_PWD, null).isNullOrBlank() &&
            !prefs.getString(KEY_WRAPPED_IV, null).isNullOrBlank()

    fun savePassword(password: CharArray) {
        require(password.isNotEmpty()) { "Password must not be empty" }
        val key = getOrCreateKey()
        val cipher = Cipher.getInstance(GCM_MODE)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encodedBuffer = Charsets.UTF_8.encode(CharBuffer.wrap(password))
        val rawBytes = ByteArray(encodedBuffer.remaining())
        try {
            encodedBuffer.get(rawBytes)
            val encrypted = cipher.doFinal(rawBytes)
            val encoder = Base64.getEncoder()
            check(
                prefs.edit()
                    .putString(KEY_WRAPPED_PWD, encoder.encodeToString(encrypted))
                    .putString(KEY_WRAPPED_IV, encoder.encodeToString(cipher.iv))
                    .commit()
            ) { "Failed to persist wrapped backup password" }
        } finally {
            rawBytes.fill(0)
            if (encodedBuffer.hasArray()) {
                encodedBuffer.array().fill(0)
            }
        }
    }

    fun getCachedPassword(): CharArray? {
        val cipherText = prefs.getString(KEY_WRAPPED_PWD, null) ?: return null
        val ivText = prefs.getString(KEY_WRAPPED_IV, null) ?: return null
        return runCatching {
            val decoder = Base64.getDecoder()
            val key = getOrCreateKey()
            val cipher = Cipher.getInstance(GCM_MODE)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, decoder.decode(ivText)))
            val decrypted = cipher.doFinal(decoder.decode(cipherText))
            var decodedChars: CharBuffer? = null
            try {
                decodedChars = Charsets.UTF_8.decode(ByteBuffer.wrap(decrypted))
                CharArray(decodedChars.remaining()).also { chars ->
                    decodedChars.get(chars)
                }
            } finally {
                decrypted.fill(0)
                decodedChars?.let { cb ->
                    if (cb.hasArray()) {
                        cb.array().fill('\u0000')
                    }
                }
            }
        }.getOrNull()
    }

    fun clearPassword() {
        prefs.edit().remove(KEY_WRAPPED_PWD).remove(KEY_WRAPPED_IV).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = (keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }
}
