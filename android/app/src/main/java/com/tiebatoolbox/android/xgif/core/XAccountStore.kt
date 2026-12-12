package com.tiebatoolbox.android.xgif.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private object XLocalVault {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "tieba_toolbox_xgif_aes_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val ENC_PREFIX = "enc_v1:"

    @Synchronized private fun getOrCreateKey(): SecretKey? {
        return try {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            gen.init(spec)
            gen.generateKey()
        } catch (_: Exception) {
            null
        }
    }

    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        val key = getOrCreateKey() ?: error("无法访问本机密钥，未保存 X 凭证。")
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + cipherBytes.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(cipherBytes, 0, combined, 1 + iv.size, cipherBytes.size)
            ENC_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (_: Exception) {
            error("本机加密失败，未保存 X 凭证。")
        }
    }

    fun decrypt(stored: String): String {
        if (stored.isEmpty() || !stored.startsWith(ENC_PREFIX)) return stored
        val key = getOrCreateKey() ?: return ""
        return try {
            val combined = Base64.decode(stored.removePrefix(ENC_PREFIX), Base64.NO_WRAP)
            if (combined.size < 14) return ""
            val ivLen = combined[0].toInt() and 0xFF
            if (ivLen < 12 || combined.size <= 1 + ivLen) return ""
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val data = combined.copyOfRange(1 + ivLen, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }
}

class XAccountStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadAccount(): XAccount? {
        val raw = prefs.getString(KEY_ACCOUNT, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val authToken = XLocalVault.decrypt(o.optString("authToken", "")).trim()
            val ct0 = XLocalVault.decrypt(o.optString("ct0", "")).trim()
            if (authToken.isEmpty() || ct0.isEmpty()) return null
            val result = XAccount(
                authToken = authToken,
                ct0 = ct0,
                screenName = o.optString("screenName", ""),
                updatedAt = o.optString("updatedAt", "")
            )
            if (listOf("authToken", "ct0").any { !o.optString(it).startsWith("enc_v1:") }) saveAccount(result)
            result
        }.getOrNull()
    }

    fun saveAccount(account: XAccount?) {
        if (account == null) {
            prefs.edit().remove(KEY_ACCOUNT).apply()
            return
        }
        require(!account.temporary) { "临时会话不能写入本地。" }
        val json = JSONObject()
            .put("authToken", XLocalVault.encrypt(account.authToken))
            .put("ct0", XLocalVault.encrypt(account.ct0))
            .put("screenName", account.screenName)
            .put("updatedAt", account.updatedAt)
        prefs.edit().putString(KEY_ACCOUNT, json.toString()).apply()
    }

    fun loadMode(): XAccessMode = XAccessMode.fromId(prefs.getString(KEY_MODE, XAccessMode.GUEST.id))

    fun saveMode(mode: XAccessMode) {
        prefs.edit().putString(KEY_MODE, mode.id).apply()
    }

    fun loadQuality(): XGifQuality = XGifQuality.fromId(prefs.getInt(KEY_QUALITY, XGifQuality.BALANCED.id))

    fun saveQuality(quality: XGifQuality) {
        prefs.edit().putInt(KEY_QUALITY, quality.id).apply()
    }

    fun loadKeepMp4(): Boolean = prefs.getBoolean(KEY_KEEP_MP4, false)

    fun saveKeepMp4(keep: Boolean) {
        prefs.edit().putBoolean(KEY_KEEP_MP4, keep).apply()
    }

    fun loadIncludeQuoted(): Boolean = prefs.getBoolean(KEY_INCLUDE_QUOTED, false)

    fun saveIncludeQuoted(quoted: Boolean) {
        prefs.edit().putBoolean(KEY_INCLUDE_QUOTED, quoted).apply()
    }

    companion object {
        private const val PREFS_NAME = "xgif_downloader_prefs_v1"
        private const val KEY_ACCOUNT = "x_account_enc"
        private const val KEY_MODE = "x_access_mode"
        private const val KEY_QUALITY = "x_gif_quality"
        private const val KEY_KEEP_MP4 = "x_keep_mp4"
        private const val KEY_INCLUDE_QUOTED = "x_include_quoted"
    }
}
