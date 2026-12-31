package com.signalbox.app.data.xuexitong

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import android.webkit.CookieManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.charset.StandardCharsets
import java.security.InvalidKeyException
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.ProviderException
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class XuexitongSessionState(
    val isConnected: Boolean = false,
    val lastSyncMillis: Long? = null,
    val sessionVersion: Long = 0L
)

data class XuexitongSessionSnapshot(
    val sessionVersion: Long,
    val cookie: String?
)

/**
 * 本地超星学习通会话 Cookie 安全存储：
 * 使用 Android Keystore AES/GCM/NoPadding 加密后存入 MODE_PRIVATE SharedPreferences。
 */
class XuexitongCookieStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private var cachedCookieLoaded: Boolean = false
    private var cachedCookie: String? = null

    private val _sessionState = MutableStateFlow(loadInitialSessionState())
    val sessionState: StateFlow<XuexitongSessionState> = _sessionState.asStateFlow()

    fun mergeCookieStrings(vararg rawCookies: String?): String =
        Companion.mergeCookieStrings(*rawCookies)

    fun hasAuthCookies(cookieHeader: String?): Boolean =
        Companion.hasAuthCookies(cookieHeader)

    fun hasStoredEncryptedCookie(): Boolean =
        !prefs.getString(KEY_ENCRYPTED_COOKIE, null).isNullOrBlank()

    @Synchronized
    fun readSessionSnapshot(): XuexitongSessionSnapshot {
        val cookie = getCookieLocked(syncStateOnFailure = true)
        return XuexitongSessionSnapshot(
            sessionVersion = currentVersionLocked(),
            cookie = cookie
        )
    }

    @Synchronized
    fun saveCookie(rawCookie: String) {
        val nextVersion = currentVersionLocked() + 1L
        val merged = mergeCookieStrings(rawCookie)
        if (merged.isBlank()) {
            prefs.edit()
                .remove(KEY_ENCRYPTED_COOKIE)
                .putLong(KEY_SESSION_VERSION, nextVersion)
                .apply()
            cachedCookieLoaded = true
            cachedCookie = null
            _sessionState.value = XuexitongSessionState(
                isConnected = false,
                lastSyncMillis = null,
                sessionVersion = nextVersion
            )
            return
        }
        val encrypted = runCatching { encrypt(merged) }.getOrNull()
        if (encrypted == null) {
            prefs.edit()
                .remove(KEY_ENCRYPTED_COOKIE)
                .putLong(KEY_SESSION_VERSION, nextVersion)
                .apply()
            cachedCookieLoaded = true
            cachedCookie = null
            _sessionState.value = XuexitongSessionState(
                isConnected = false,
                lastSyncMillis = null,
                sessionVersion = nextVersion
            )
            return
        }
        prefs.edit()
            .putString(KEY_ENCRYPTED_COOKIE, encrypted)
            .putLong(KEY_SESSION_VERSION, nextVersion)
            .apply()
        cachedCookieLoaded = true
        cachedCookie = merged
        val connected = hasAuthCookies(merged)
        _sessionState.value = XuexitongSessionState(
            isConnected = connected,
            lastSyncMillis = if (connected) getLastSyncTimeMillisLocked() else null,
            sessionVersion = nextVersion
        )
    }

    @Synchronized
    fun getCookie(): String? = getCookieLocked(syncStateOnFailure = true)

    fun hasValidSession(): Boolean = hasAuthCookies(getCookie())

    @Synchronized
    fun clearSession() {
        clearSessionLocked()
    }

    @Synchronized
    fun clearSessionIfVersionMatches(expectedVersion: Long): Boolean {
        if (currentVersionLocked() != expectedVersion) return false
        clearSessionLocked()
        return true
    }

    @Synchronized
    fun getLastSyncTimeMillis(): Long? = getLastSyncTimeMillisLocked()

    @Synchronized
    fun setLastSyncTimeMillis(epochMillis: Long) {
        writeLastSyncTimeMillisLocked(epochMillis)
    }

    @Synchronized
    fun setLastSyncTimeMillisIfVersionMatches(expectedVersion: Long, epochMillis: Long): Boolean {
        if (currentVersionLocked() != expectedVersion) return false
        writeLastSyncTimeMillisLocked(epochMillis)
        return true
    }

    private fun loadInitialSessionState(): XuexitongSessionState {
        val connected = hasAuthCookies(getCookieLocked(syncStateOnFailure = false))
        return XuexitongSessionState(
            isConnected = connected,
            lastSyncMillis = if (connected) getLastSyncTimeMillisLocked() else null,
            sessionVersion = currentVersionLocked()
        )
    }

    private fun currentVersionLocked(): Long = prefs.getLong(KEY_SESSION_VERSION, 0L)

    private fun getLastSyncTimeMillisLocked(): Long? {
        val value = prefs.getLong(KEY_LAST_SYNC_MILLIS, 0L)
        return value.takeIf { it > 0L }
    }

    private fun getCookieLocked(syncStateOnFailure: Boolean): String? {
        if (cachedCookieLoaded) {
            return cachedCookie
        }
        val encoded = prefs.getString(KEY_ENCRYPTED_COOKIE, null)
        if (encoded.isNullOrBlank()) {
            cachedCookieLoaded = true
            cachedCookie = null
            return null
        }
        return try {
            val decrypted = decrypt(encoded)
            cachedCookieLoaded = true
            cachedCookie = decrypted
            decrypted
        } catch (e: Exception) {
            when (e) {
                is AEADBadTagException,
                is BadPaddingException,
                is KeyPermanentlyInvalidatedException,
                is InvalidKeyException,
                is IllegalArgumentException,
                is IllegalStateException -> {
                    // 仅对永久性密钥失效或密文损坏清空会话
                    clearSessionLocked(syncState = syncStateOnFailure)
                }
                is KeyStoreException,
                is ProviderException -> {
                    // 瞬态 Keystore 异常仅返回 null，保留密文且不缓存以便后续恢复
                }
            }
            null
        }
    }

    private fun clearSessionLocked(syncState: Boolean = true) {
        val nextVersion = currentVersionLocked() + 1L
        prefs.edit()
            .remove(KEY_ENCRYPTED_COOKIE)
            .remove(KEY_LAST_SYNC_MILLIS)
            .putLong(KEY_SESSION_VERSION, nextVersion)
            .apply()
        cachedCookieLoaded = true
        cachedCookie = null
        clearWebViewChaoxingCookies()
        if (syncState) {
            _sessionState.value = XuexitongSessionState(
                isConnected = false,
                lastSyncMillis = null,
                sessionVersion = nextVersion
            )
        }
    }

    private fun writeLastSyncTimeMillisLocked(epochMillis: Long) {
        val normalized = epochMillis.takeIf { it > 0L }
        if (normalized != null) {
            prefs.edit().putLong(KEY_LAST_SYNC_MILLIS, normalized).apply()
        } else {
            prefs.edit().remove(KEY_LAST_SYNC_MILLIS).apply()
        }
        _sessionState.value = _sessionState.value.copy(
            lastSyncMillis = normalized,
            sessionVersion = currentVersionLocked()
        )
    }

    private fun clearWebViewChaoxingCookies() {
        runCatching {
            val cookieManager = CookieManager.getInstance()
            for (domainUrl in CHAOXING_COOKIE_URLS) {
                val existing = cookieManager.getCookie(domainUrl).orEmpty()
                if (existing.isBlank()) continue
                for (pair in existing.split(';')) {
                    val name = pair.substringBefore('=').trim()
                    if (name.isNotBlank()) {
                        cookieManager.setCookie(
                            domainUrl,
                            "$name=; Max-Age=0; Path=/; Domain=.chaoxing.com; Secure"
                        )
                        cookieManager.setCookie(
                            domainUrl,
                            "$name=; Max-Age=0; Path=/; Secure"
                        )
                    }
                }
            }
            cookieManager.removeAllCookies(null)
            cookieManager.flush()
        }
    }

    private fun encrypt(plaintext: String): String {
        return try {
            encryptWithKey(plaintext, getOrCreateSecretKey())
        } catch (_: Exception) {
            // Keystore 密钥损坏时安全删除旧 alias，重建密钥并重试一次
            deleteSecretKey()
            encryptWithKey(plaintext, createSecretKey())
        }
    }

    private fun encryptWithKey(plaintext: String, key: SecretKey): String {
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
        require(payload.size > 1 + GCM_IV_LENGTH) { "Invalid encrypted payload" }
        val ivLength = payload[0].toInt() and 0xFF
        require(ivLength in 12..16 && payload.size > 1 + ivLength + 16) { "Invalid IV length" }
        val iv = payload.copyOfRange(1, 1 + ivLength)
        val ciphertext = payload.copyOfRange(1 + ivLength, payload.size)

        val key = getExistingSecretKey() ?: throw IllegalStateException("Keystore key missing")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val plainBytes = cipher.doFinal(ciphertext)
        return String(plainBytes, StandardCharsets.UTF_8)
    }

    private fun getExistingSecretKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun deleteSecretKey() {
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(KEY_ALIAS)) {
                keyStore.deleteEntry(KEY_ALIAS)
            }
        }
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

    private fun getOrCreateSecretKey(): SecretKey {
        return getExistingSecretKey() ?: createSecretKey()
    }

    companion object {
        private const val PREFS_NAME = "signalbox_xuexitong_session"
        private const val KEY_ENCRYPTED_COOKIE = "encrypted_cookie"
        private const val KEY_LAST_SYNC_MILLIS = "last_sync_epoch_millis"
        private const val KEY_SESSION_VERSION = "session_version"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "signalbox_xuexitong_cookie_aes_gcm"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_LENGTH_BITS = 128

        val CHAOXING_COOKIE_URLS: List<String> = listOf(
            "https://passport2.chaoxing.com",
            "https://i.chaoxing.com",
            "https://mooc1.chaoxing.com",
            "https://mooc1-api.chaoxing.com",
            "https://mooc2-ans.chaoxing.com"
        )

        private val ignoredCookieAttributes = setOf(
            "path", "domain", "expires", "max-age", "secure", "httponly", "samesite", "priority"
        )

        fun mergeCookieStrings(vararg rawCookies: String?): String {
            val merged = LinkedHashMap<String, String>()
            for (raw in rawCookies) {
                if (raw.isNullOrBlank()) continue
                for (part in raw.split(';')) {
                    val trimmed = part.trim()
                    val eqIdx = trimmed.indexOf('=')
                    if (eqIdx <= 0) continue
                    val name = trimmed.substring(0, eqIdx).trim()
                    val value = trimmed.substring(eqIdx + 1).trim()
                    if (name.isBlank() || name.lowercase() in ignoredCookieAttributes) continue
                    if (value.isBlank() && !merged[name].isNullOrBlank()) continue
                    merged[name] = value
                }
            }
            return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }

        fun hasAuthCookies(cookieHeader: String?): Boolean {
            if (cookieHeader.isNullOrBlank()) return false
            val pairs = mutableMapOf<String, String>()
            for (part in cookieHeader.split(';')) {
                val eqIdx = part.indexOf('=')
                if (eqIdx <= 0) continue
                val key = part.substring(0, eqIdx).trim()
                val value = part.substring(eqIdx + 1).trim()
                if (key.isNotBlank() && value.isNotBlank()) {
                    pairs[key] = value
                }
            }
            val hasUid = !pairs["UID"].isNullOrBlank() || !pairs["_uid"].isNullOrBlank()
            val hasToken = !pairs["vc3"].isNullOrBlank() || !pairs["uf"].isNullOrBlank()
            return hasUid && hasToken
        }
    }
}
