package com.tiebatoolbox.android.bili.core

import android.content.Context
import com.tiebatoolbox.android.AccountRows
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private object BiliLocalVault {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "tieba_toolbox_bili_aes_v1"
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
        val key = getOrCreateKey() ?: error("本机密钥不可用，未保存凭证。")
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
            error("本机加密失败，未保存凭证。")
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

class BiliAccountStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadAccounts(): List<BiliAccount> {
        return try {
            val arr = AccountRows.read(prefs, KEY_ACCOUNTS, listOf("cookie", "csrf"), BiliLocalVault::encrypt)
            val list = ArrayList<BiliAccount>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "").trim()
                val cookie = BiliLocalVault.decrypt(o.optString("cookie", "")).trim()
                val csrf = BiliLocalVault.decrypt(o.optString("csrf", "")).trim()
                if (id.isEmpty() || cookie.isEmpty() || csrf.isEmpty()) continue
                list.add(
                    BiliAccount(
                        id = id,
                        mid = o.optLong("mid", 0L),
                        uname = o.optString("uname", "B站用户"),
                        cookie = cookie,
                        csrf = csrf,
                        lastRunTime = o.optString("lastRunTime", ""),
                        lastRunSummary = o.optString("lastRunSummary", "")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun metadata(a: BiliAccount) = JSONObject()
        .put("uname", a.uname)
        .put("lastRunTime", a.lastRunTime)
        .put("lastRunSummary", a.lastRunSummary)

    fun upsert(a: BiliAccount) {
        val row = metadata(a).put("id", a.id)
            .put("mid", a.mid)
            .put("cookie", BiliLocalVault.encrypt(a.cookie))
            .put("csrf", BiliLocalVault.encrypt(a.csrf))
        AccountRows.write(prefs, KEY_ACCOUNTS, a.id, row)
    }

    fun remove(id: String) = AccountRows.write(prefs, KEY_ACCOUNTS, id, null)

    fun updateResult(a: BiliAccount) = AccountRows.write(prefs, KEY_ACCOUNTS, a.id, metadata(a), metadataOnly = true)

    fun loadActiveAccountId(): String? = prefs.getString(KEY_ACTIVE_ID, null)

    fun saveActiveAccountId(id: String?) {
        prefs.edit().putString(KEY_ACTIVE_ID, id).apply()
    }

    fun loadConfig(): BiliExpConfig {
        return BiliExpConfig(
            enableWatch = prefs.getBoolean(KEY_ENABLE_WATCH, true),
            enableShare = prefs.getBoolean(KEY_ENABLE_SHARE, true),
            targetCoins = prefs.getInt(KEY_TARGET_COINS, 5),
            reserveCoins = prefs.getInt(KEY_RESERVE_COINS, 0),
            coinWithLike = prefs.getBoolean(KEY_COIN_WITH_LIKE, false),
            customBvids = prefs.getString(KEY_CUSTOM_BVIDS, "").orEmpty()
        ).clamped()
    }

    fun saveConfig(cfg: BiliExpConfig) {
        val c = cfg.clamped()
        prefs.edit()
            .putBoolean(KEY_ENABLE_WATCH, c.enableWatch)
            .putBoolean(KEY_ENABLE_SHARE, c.enableShare)
            .putInt(KEY_TARGET_COINS, c.targetCoins)
            .putInt(KEY_RESERVE_COINS, c.reserveCoins)
            .putBoolean(KEY_COIN_WITH_LIKE, c.coinWithLike)
            .putString(KEY_CUSTOM_BVIDS, c.customBvids.trim())
            .apply()
    }

    fun loadSchedule(): Triple<Boolean, Int, Int> {
        val enabled = prefs.getBoolean(KEY_SCHED_ENABLED, false)
        val hour = prefs.getInt(KEY_SCHED_HOUR, 8).coerceIn(0, 23)
        val minute = prefs.getInt(KEY_SCHED_MINUTE, 0).coerceIn(0, 59)
        return Triple(enabled, hour, minute)
    }

    fun saveSchedule(enabled: Boolean, hour: Int, minute: Int) {
        prefs.edit()
            .putBoolean(KEY_SCHED_ENABLED, enabled)
            .putInt(KEY_SCHED_HOUR, hour.coerceIn(0, 23))
            .putInt(KEY_SCHED_MINUTE, minute.coerceIn(0, 59))
            .apply()
    }

    fun loadLogs(): List<BiliRunRecord> {
        val raw = prefs.getString(KEY_LOGS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<BiliRunRecord>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(
                    BiliRunRecord(
                        timestamp = o.optString("timestamp", ""),
                        accountName = o.optString("accountName", ""),
                        level = o.optInt("level", 0),
                        todayExp = o.optInt("todayExp", 0),
                        coinsTossed = o.optInt("coinsTossed", 0),
                        remainingCoins = o.optDouble("remainingCoins", 0.0),
                        loginDone = o.optBoolean("loginDone", false),
                        watchDone = o.optBoolean("watchDone", false),
                        shareDone = o.optBoolean("shareDone", false),
                        summary = o.optString("summary", ""),
                        source = o.optString("source", "手动执行")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun appendLog(record: BiliRunRecord) = synchronized(AccountRows) {
        val next = listOf(record) + loadLogs().take(39)
        val arr = JSONArray()
        for (r in next) {
            arr.put(
                JSONObject().apply {
                    put("timestamp", r.timestamp)
                    put("accountName", r.accountName)
                    put("level", r.level)
                    put("todayExp", r.todayExp)
                    put("coinsTossed", r.coinsTossed)
                    put("remainingCoins", r.remainingCoins)
                    put("loginDone", r.loginDone)
                    put("watchDone", r.watchDone)
                    put("shareDone", r.shareDone)
                    put("summary", r.summary)
                    put("source", r.source)
                }
            )
        }
        prefs.edit().putString(KEY_LOGS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "tieba_toolbox_bili_v1"
        private const val KEY_ACCOUNTS = "accounts_json"
        private const val KEY_ACTIVE_ID = "active_account_id"
        private const val KEY_ENABLE_WATCH = "enable_watch"
        private const val KEY_ENABLE_SHARE = "enable_share"
        private const val KEY_TARGET_COINS = "target_coins"
        private const val KEY_RESERVE_COINS = "reserve_coins"
        private const val KEY_COIN_WITH_LIKE = "coin_with_like"
        private const val KEY_CUSTOM_BVIDS = "custom_bvids"
        private const val KEY_SCHED_ENABLED = "sched_enabled"
        private const val KEY_SCHED_HOUR = "sched_hour"
        private const val KEY_SCHED_MINUTE = "sched_minute"
        private const val KEY_LOGS = "logs_json"
    }
}
