package com.clipvault.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds a random 32-byte database passphrase, wrapped by a non-auth-bound Android Keystore AES key.
 * Not auth-bound on purpose: capture must write while the app UI is locked.
 */
@Singleton
class DbKeyManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** True if the key/passphrase was lost and the database was wiped and recreated. */
    @Volatile
    var keyResetHappened: Boolean = false
        private set

    private val keyFile: File get() = File(context.noBackupFilesDir, KEY_FILE)

    @Synchronized
    fun getOrCreatePassphrase(): ByteArray {
        val file = keyFile
        if (file.exists()) {
            try {
                return decrypt(file.readBytes())
            } catch (e: Exception) {
                resetKeyAndDatabase()
            }
        } else if (context.getDatabasePath(DB_NAME).exists()) {
            // Database without a key file: unreadable, start fresh.
            resetKeyAndDatabase()
        }
        return createPassphrase()
    }

    private fun createPassphrase(): ByteArray {
        val passphrase = ByteArray(PASSPHRASE_BYTES).also { SecureRandom().nextBytes(it) }
        val blob = encrypt(passphrase)
        val dir = context.noBackupFilesDir
        dir.mkdirs()
        val tmp = File(dir, "$KEY_FILE.tmp")
        tmp.writeBytes(blob)
        val target = keyFile
        if (!tmp.renameTo(target)) {
            target.writeBytes(blob)
            tmp.delete()
        }
        return passphrase
    }

    private fun resetKeyAndDatabase() {
        keyFile.delete()
        try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS)
        } catch (e: Exception) {
            // Best effort; a fresh key is generated below if needed.
        }
        context.deleteDatabase(DB_NAME)
        keyResetHappened = true
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(false)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain)
        val out = ByteArray(1 + iv.size + ct.size)
        out[0] = iv.size.toByte()
        System.arraycopy(iv, 0, out, 1, iv.size)
        System.arraycopy(ct, 0, out, 1 + iv.size, ct.size)
        return out
    }

    private fun decrypt(blob: ByteArray): ByteArray {
        require(blob.isNotEmpty()) { "empty key file" }
        val ivLen = blob[0].toInt() and 0xFF
        require(ivLen > 0 && blob.size > 1 + ivLen) { "corrupt key file" }
        val iv = blob.copyOfRange(1, 1 + ivLen)
        val ct = blob.copyOfRange(1 + ivLen, blob.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        val plain = cipher.doFinal(ct)
        require(plain.size == PASSPHRASE_BYTES) { "bad passphrase length" }
        return plain
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "clipvault_db_kek"
        const val KEY_FILE = "db_key.enc"
        const val DB_NAME = "clipvault.db"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val PASSPHRASE_BYTES = 32
    }
}
