package com.example.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface CredentialVault {
    val configuredProviders: StateFlow<Set<String>>
    fun saveApiKey(providerId: String, rawApiKey: String)
    fun getApiKey(providerId: String): String?
    fun hasApiKey(providerId: String): Boolean
    fun getMaskedKeyHint(providerId: String): String?
    fun deleteApiKey(providerId: String)
    fun clearAll()
}

/**
 * Encrypts user-supplied API keys with a hardware/TEE-backed Android Keystore AES-256-GCM key.
 * Keys are never stored in Room, DataStore, or plaintext SharedPreferences, and never logged.
 */
class EncryptedKeystoreVault(context: Context) : CredentialVault {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _configuredProviders = MutableStateFlow(loadConfiguredProviderIds())
    override val configuredProviders: StateFlow<Set<String>> = _configuredProviders.asStateFlow()

    override fun saveApiKey(providerId: String, rawApiKey: String) {
        val trimmed = rawApiKey.trim()
        if (trimmed.isEmpty()) {
            deleteApiKey(providerId)
            return
        }
        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))

        val payload = ByteBuffer.allocate(4 + iv.size + ciphertext.size)
            .putInt(iv.size)
            .put(iv)
            .put(ciphertext)
            .array()

        val encoded = Base64.encodeToString(payload, Base64.NO_WRAP)
        prefs.edit().putString(keyFor(providerId), encoded).commit()
        _configuredProviders.value = loadConfiguredProviderIds()
    }

    override fun getApiKey(providerId: String): String? {
        val encoded = prefs.getString(keyFor(providerId), null) ?: return null
        return runCatching {
            val payload = Base64.decode(encoded, Base64.NO_WRAP)
            val buffer = ByteBuffer.wrap(payload)
            val ivSize = buffer.int
            if (ivSize <= 0 || ivSize > 32) return null
            val iv = ByteArray(ivSize)
            buffer.get(iv)
            val ciphertext = ByteArray(buffer.remaining())
            buffer.get(ciphertext)

            val secretKey = getOrCreateSecretKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    override fun hasApiKey(providerId: String): Boolean = !getApiKey(providerId).isNullOrBlank()

    override fun getMaskedKeyHint(providerId: String): String? {
        val key = getApiKey(providerId) ?: return null
        if (key.length <= 8) return "••••••••"
        return "${key.take(4)}••••••••${key.takeLast(4)}"
    }

    override fun deleteApiKey(providerId: String) {
        prefs.edit().remove(keyFor(providerId)).commit()
        _configuredProviders.value = loadConfiguredProviderIds()
    }

    override fun clearAll() {
        prefs.edit().clear().commit()
        _configuredProviders.value = emptySet()
    }

    private fun loadConfiguredProviderIds(): Set<String> =
        prefs.all.keys
            .filter { it.startsWith(KEY_PREFIX) }
            .map { it.removePrefix(KEY_PREFIX) }
            .toSet()

    private fun keyFor(providerId: String): String = "$KEY_PREFIX${providerId.lowercase()}"

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "astra_api_credential_aes_gcm_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFS_NAME = "astra_encrypted_vault_prefs"
        private const val KEY_PREFIX = "enc_key_"
    }
}
