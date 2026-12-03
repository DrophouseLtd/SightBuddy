package com.example.sightbuddy.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class CloudProvider(val displayName: String, val chatUrl: String, val keyPreference: String) {
    OPENAI("OpenAI", "https://api.openai.com/v1/chat/completions", "openai_api_key_enc"),
    DEEPSEEK("DeepSeek", "https://api.deepseek.com/chat/completions", "deepseek_api_key_enc"),
}

/** Encrypted credentials are kept separately for each provider. */
class ApiKeyStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val provider = CloudProvider.entries.firstOrNull { it.name == prefs.getString("provider", null) }
        ?: CloudProvider.OPENAI

    fun selectProvider(value: CloudProvider) {
        prefs.edit().putString("provider", value.name).apply()
    }

    private val _keyPresent = MutableStateFlow(false)
    val keyPresent = _keyPresent.asStateFlow()

    /** The saved key shortened by [preview], or blank when none is saved. */
    private val _keyPreview = MutableStateFlow("")
    val keyPreview = _keyPreview.asStateFlow()

    init {
        val key = getKey()
        _keyPresent.value = key.isNotBlank()
        _keyPreview.value = preview(key)
    }

    fun getKey(): String {
        val stored = prefs.getString(provider.keyPreference, null) ?: return ""
        return try {
            val blob = Base64.decode(stored, Base64.NO_WRAP)
            val iv = blob.copyOfRange(0, GCM_IV_BYTES)
            val cipherText = blob.copyOfRange(GCM_IV_BYTES, blob.size)
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Could not decrypt stored API key", e)
            ""
        }
    }

    /** Blank input clears the key. */
    fun setKey(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(provider.keyPreference).apply()
            _keyPresent.value = false
            _keyPreview.value = ""
            return
        }
        try {
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val blob = cipher.iv + cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
            prefs.edit()
                .putString(provider.keyPreference, Base64.encodeToString(blob, Base64.NO_WRAP))
                .apply()
            _keyPresent.value = true
            _keyPreview.value = preview(trimmed)
        } catch (e: Exception) {
            Log.e(TAG, "Could not encrypt API key", e)
        }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE,
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        /** Characters kept from each end of a key when it is shown shortened. */
        const val PREVIEW_HEAD = 12
        const val PREVIEW_TAIL = 4

        /**
         * Enough of a key to recognise it, never enough to use it: the start,
         * which for OpenAI keys is mostly the fixed "sk-proj-" prefix, and the
         * last four, as OpenAI's own dashboard shows them.
         */
        fun preview(key: String): String = when {
            key.isBlank() -> ""
            key.length <= PREVIEW_HEAD + PREVIEW_TAIL -> "…" + key.takeLast(PREVIEW_TAIL)
            else -> key.take(PREVIEW_HEAD) + "…" + key.takeLast(PREVIEW_TAIL)
        }

        private const val TAG = "ApiKeyStore"
        private const val PREFS = "sight_buddy_api"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "sightbuddy_api_key"
        private const val TRANSFORM = "AES/GCM/NoPadding"
        private const val GCM_IV_BYTES = 12
    }
}
