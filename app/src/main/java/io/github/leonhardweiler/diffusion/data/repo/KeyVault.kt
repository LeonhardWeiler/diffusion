package io.github.leonhardweiler.diffusion.data.repo

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val TAG = "KeyVault"

private const val KEYSTORE = "AndroidKeyStore"
private const val ALIAS = "ssh_keys"
private const val IV_BYTES = 12
private const val TAG_BITS = 128

class KeyVault(private val key: () -> SecretKey = ::keystoreKey) {
    private fun cipher() = Cipher.getInstance("AES/GCM/NoPadding")

    fun seal(text: String): String {
        if (text.isEmpty()) return ""

        val cipher = cipher().apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.doFinal(text.toByteArray())
        return Base64.getEncoder().encodeToString(cipher.iv + sealed)
    }

    /** Empty when it cannot be opened: the user then generates a new ssh key. */
    fun open(sealed: String): String {
        if (sealed.isEmpty()) return ""

        return runCatching {
            val bytes = Base64.getDecoder().decode(sealed)
            val iv = GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES)
            val cipher = cipher().apply { init(Cipher.DECRYPT_MODE, key(), iv) }
            cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
        }.getOrElse {
            Log.e(TAG, "cannot open a stored key: ${it.javaClass.simpleName}")
            ""
        }
    }
}

private val creating = Any()

private fun keystoreKey(): SecretKey = synchronized(creating) {
    val keystore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    keystore.getKey(ALIAS, null) as SecretKey? ?: KeyGenerator
        .getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        .apply {
            init(
                KeyGenParameterSpec.Builder(
                    ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
        }
        .generateKey()
}
