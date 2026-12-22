package com.signalbox.app.data.local

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class StudyAssistantSettings(
    val enabled: Boolean = false,
    val accessToken: String = ""
) {
    val isReady: Boolean
        get() = enabled && accessToken.isNotBlank()
}

/**
 * 学习解析助手本地配置存储：
 * - 默认关闭（纯信标箱 DDL 模式）；
 * - 代理访问口令使用 Android Keystore AES/GCM/NoPadding 加密保存，不上传、不写死在 APK。
 */
class StudyAssistantStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _settingsState = MutableStateFlow(loadSettings())
    val settingsState: StateFlow<StudyAssistantSettings> = _settingsState.asStateFlow()

    @Synchronized
    fun saveSettings(enabled: Boolean, accessToken: String): Boolean {
        val cleanToken = accessToken.trim()
        val editor = prefs.edit().putBoolean(KEY_ENABLED, enabled)
        if (cleanToken.isBlank()) {
            editor.remove(KEY_ENCRYPTED_TOKEN).apply()
            _settingsState.value = StudyAssistantSettings(enabled = enabled, accessToken = "")
            return true
        }
        val encrypted = runCatching { encrypt(cleanToken) }.getOrNull() ?: return false
        editor.putString(KEY_ENCRYPTED_TOKEN, encrypted).apply()
        _settingsState.value = StudyAssistantSettings(enabled = enabled, accessToken = cleanToken)
        return true
    }

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        _settingsState.value = _settingsState.value.copy(enabled = enabled)
    }

    private fun loadSettings(): StudyAssistantSettings {
        val enabled = prefs.getBoolean(KEY_ENABLED, false)
        val encoded = prefs.getString(KEY_ENCRYPTED_TOKEN, null)
        val token = if (encoded.isNullOrBlank()) {
            ""
        } else {
            runCatching { decrypt(encoded) }.getOrDefault("")
        }
        return StudyAssistantSettings(enabled = enabled, accessToken = token)
    }

    private fun encrypt(plaintext: String): String {
        val key = getExistingSecretKey() ?: createSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val payload = ByteArray(1 + iv.size + ciphertext.size)
        payload[0] = iv.size.toByte()
        System.arraycopy(iv, 0, payload, 1, iv.size)
        System.arraycopy(ciphertext, 0, payload, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val payload = Base64.decode(encoded, Base64.NO_WRAP)
        require(payload.size > 1 + 12) { "Invalid payload" }
        val ivLength = payload[0].toInt() and 0xFF
        require(ivLength in 12..16 && payload.size > 1 + ivLength + 16) { "Invalid IV" }
        val iv = payload.copyOfRange(1, 1 + ivLength)
        val ciphertext = payload.copyOfRange(1 + ivLength, payload.size)
        val key = getExistingSecretKey() ?: throw IllegalStateException("Key missing")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }

    private fun getExistingSecretKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun createSecretKey(): SecretKey {
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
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
        private const val PREFS_NAME = "signalbox_study_assistant"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_ENCRYPTED_TOKEN = "encrypted_access_token"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "signalbox_study_proxy_token_aes_gcm"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
