package dev.codacom.data

import android.content.Context
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small wrapper that keeps SSH/OpenCode secrets encrypted with an AES-256-GCM key
 * held by the Android Keystore. Nothing sensitive is written in clear text.
 */
class SecretStore(context: Context) {

    private val prefs = context.getSharedPreferences("codacom-secrets", Context.MODE_PRIVATE)
    private val keyAlias = "codacom.secrets.v1"

    fun get(profileId: String): ProfileSecrets {
        return ProfileSecrets(
            sshPassword = read("$profileId.ssh-password"),
            keyFileName = read("$profileId.key-file").ifBlank { null },
            keyPassphrase = read("$profileId.key-passphrase"),
            opencodePassword = read("$profileId.opencode-password"),
        )
    }

    fun put(profileId: String, secrets: ProfileSecrets) {
        write("$profileId.ssh-password", secrets.sshPassword)
        write("$profileId.key-file", secrets.keyFileName.orEmpty())
        write("$profileId.key-passphrase", secrets.keyPassphrase)
        write("$profileId.opencode-password", secrets.opencodePassword)
    }

    fun delete(profileId: String) {
        val editor = prefs.edit()
        listOf("ssh-password", "key-file", "key-passphrase", "opencode-password").forEach {
            editor.remove("$profileId.$it")
        }
        editor.apply()
    }

    fun read(key: String): String {
        val stored = prefs.getString(key, null) ?: return ""
        return try {
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            if (raw.size <= IV_BYTES) return ""
            val iv = raw.copyOfRange(0, IV_BYTES)
            val payload = raw.copyOfRange(IV_BYTES, raw.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(payload), Charsets.UTF_8)
        } catch (e: Exception) {
            // A rotated or removed keystore key makes old values unreadable: treat as empty.
            ""
        }
    }

    fun write(key: String, value: String) {
        if (value.isEmpty()) {
            prefs.edit().remove(key).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val payload = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val blob = cipher.iv + payload
        prefs.edit().putString(key, Base64.encodeToString(blob, Base64.NO_WRAP)).apply()
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        generator.init(
            android.security.keystore.KeyGenParameterSpec.Builder(
                keyAlias,
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
                    android.security.keystore.KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
