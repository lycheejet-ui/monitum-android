package com.monitum.app.data.backup

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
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
    val formatVersion: Int = 1,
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
    val backupTrigger: String = "AUTO"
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
    val backupTrigger: String = "AUTO"
)

class BackupDecryptionException(message: String, cause: Throwable? = null) : Exception(message, cause)

object BackupCrypto {
    const val FORMAT_VERSION = 1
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
        require(iterations >= 10_000) { "KDF iteration count too low" }

        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val keyBytes = deriveKey(password, salt, iterations)
        try {
            val secretKey = SecretKeySpec(keyBytes, "AES")
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(buildAad(FORMAT_VERSION, metadata.schemaVersion, metadata.createdAt))
            val ciphertext = cipher.doFinal(plaintextJson.toByteArray(Charsets.UTF_8))

            val encoder = Base64.getEncoder()
            return EncryptedBackupEnvelope(
                formatVersion = FORMAT_VERSION,
                kdf = KDF_ALGORITHM,
                iterations = iterations,
                cipher = CIPHER_TRANSFORMATION,
                saltBase64 = encoder.encodeToString(salt),
                ivBase64 = encoder.encodeToString(iv),
                ciphertextBase64 = encoder.encodeToString(ciphertext),
                appVersion = metadata.appVersion,
                createdAt = metadata.createdAt,
                schemaVersion = metadata.schemaVersion,
                groupCount = metadata.groupCount,
                listCount = metadata.listCount,
                taskCount = metadata.taskCount,
                subtaskCount = metadata.subtaskCount,
                dataRevision = metadata.dataRevision,
                backupTrigger = metadata.backupTrigger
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
        if (envelope.formatVersion != FORMAT_VERSION || envelope.kdf != KDF_ALGORITHM) {
            throw BackupDecryptionException("不支持的加密备份格式版本。")
        }
        val decoder = Base64.getDecoder()
        val salt = runCatching { decoder.decode(envelope.saltBase64) }
            .getOrElse { throw BackupDecryptionException("备份加密参数损坏。", it) }
        val iv = runCatching { decoder.decode(envelope.ivBase64) }
            .getOrElse { throw BackupDecryptionException("备份初始化向量损坏。", it) }
        val ciphertext = runCatching { decoder.decode(envelope.ciphertextBase64) }
            .getOrElse { throw BackupDecryptionException("备份密文格式损坏。", it) }

        val keyBytes = deriveKey(password, salt, envelope.iterations)
        return try {
            val secretKey = SecretKeySpec(keyBytes, "AES")
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(buildAad(envelope.formatVersion, envelope.schemaVersion, envelope.createdAt))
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

    fun decodeEnvelope(bytes: ByteArray): EncryptedBackupEnvelope =
        runCatching {
            json.decodeFromString<EncryptedBackupEnvelope>(String(bytes, Charsets.UTF_8))
        }.getOrElse {
            throw BackupDecryptionException("云端备份文件结构无效，无法解析加密信封。", it)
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

    private fun buildAad(formatVersion: Int, schemaVersion: Int, createdAt: Long): ByteArray =
        "monitum-backup-v$formatVersion|$schemaVersion|$createdAt".toByteArray(Charsets.UTF_8)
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
        val rawBytes = String(password).toByteArray(Charsets.UTF_8)
        val encrypted = cipher.doFinal(rawBytes)
        rawBytes.fill(0)
        val encoder = Base64.getEncoder()
        prefs.edit()
            .putString(KEY_WRAPPED_PWD, encoder.encodeToString(encrypted))
            .putString(KEY_WRAPPED_IV, encoder.encodeToString(cipher.iv))
            .apply()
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
            val chars = String(decrypted, Charsets.UTF_8).toCharArray()
            decrypted.fill(0)
            chars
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
