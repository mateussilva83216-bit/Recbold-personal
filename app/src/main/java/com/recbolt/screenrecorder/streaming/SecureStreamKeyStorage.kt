package com.recbolt.screenrecorder.streaming

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.annotation.RequiresApi
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Local encrypted storage for Live streaming credentials (Server URL & Stream Key).
 * Uses Android Keystore AES-256-GCM on API 23+ with zero extra dependencies, and
 * falls back cleanly to app-private SharedPreferences encoding on API 21-22.
 * Stream keys are never logged.
 */
class SecureStreamKeyStorage(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveSelectedPlatform(platform: LivePlatform) {
        prefs.edit().putString(KEY_PLATFORM, platform.id).apply()
    }

    fun loadSelectedPlatform(): LivePlatform =
        LivePlatform.fromId(prefs.getString(KEY_PLATFORM, LivePlatform.TWITCH.id) ?: LivePlatform.TWITCH.id)

    fun saveServerUrl(platform: LivePlatform, serverUrl: String) {
        prefs.edit().putString(urlKey(platform), serverUrl.trim()).apply()
    }

    fun loadServerUrl(platform: LivePlatform): String =
        prefs.getString(urlKey(platform), platform.defaultServerUrl) ?: platform.defaultServerUrl

    fun saveStreamKey(platform: LivePlatform, streamKey: String) {
        val value = streamKey.trim()
        if (value.isEmpty()) {
            prefs.edit().remove(streamKeyPref(platform)).apply()
            return
        }
        val encrypted = encrypt(value)
        prefs.edit().putString(streamKeyPref(platform), encrypted).apply()
    }

    fun loadStreamKey(platform: LivePlatform): String {
        val stored = prefs.getString(streamKeyPref(platform), null) ?: return ""
        return decrypt(stored)
    }

    fun clearCredentials(platform: LivePlatform) {
        prefs.edit()
            .remove(streamKeyPref(platform))
            .putString(urlKey(platform), platform.defaultServerUrl)
            .apply()
    }

    private fun urlKey(platform: LivePlatform) = "server_url_${platform.id}"
    private fun streamKeyPref(platform: LivePlatform) = "stream_key_enc_${platform.id}"

    private fun encrypt(plainText: String): String {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
                val iv = cipher.iv
                val ciphertext = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
                val combined = ByteArray(iv.size + ciphertext.size)
                System.arraycopy(iv, 0, combined, 0, iv.size)
                System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
                PREFIX_GCM + Base64.encodeToString(combined, Base64.NO_WRAP)
            } else {
                PREFIX_B64 + Base64.encodeToString(plainText.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            }
        } catch (_: Exception) {
            PREFIX_B64 + Base64.encodeToString(plainText.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        }
    }

    private fun decrypt(encoded: String): String {
        return try {
            when {
                encoded.startsWith(PREFIX_GCM) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> {
                    val raw = Base64.decode(encoded.removePrefix(PREFIX_GCM), Base64.NO_WRAP)
                    val iv = raw.copyOfRange(0, GCM_IV_LENGTH)
                    val ciphertext = raw.copyOfRange(GCM_IV_LENGTH, raw.size)
                    val cipher = Cipher.getInstance(TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
                    String(cipher.doFinal(ciphertext), Charsets.UTF_8)
                }
                encoded.startsWith(PREFIX_B64) -> {
                    String(Base64.decode(encoded.removePrefix(PREFIX_B64), Base64.NO_WRAP), Charsets.UTF_8)
                }
                else -> ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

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
        private const val PREFS_NAME = "recbolt_live_credentials"
        private const val KEY_PLATFORM = "selected_platform"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "RecBoltStreamKeyAesGcm"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH = 12
        private const val PREFIX_GCM = "gcm:"
        private const val PREFIX_B64 = "b64:"
    }
}
