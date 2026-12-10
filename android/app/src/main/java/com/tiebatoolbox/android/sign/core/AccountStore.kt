package com.tiebatoolbox.android.sign.core

import android.content.Context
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

private object LocalVault {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "tieba_toolbox_cred_aes_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val ENC_PREFIX = "enc_v1:"

    private fun getOrCreateKey(): SecretKey? {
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
        val key = getOrCreateKey() ?: return plain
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
            plain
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

    fun isEncrypted(stored: String): Boolean = stored.startsWith(ENC_PREFIX)
}

class AccountStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadAccounts(): List<TiebaAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<TiebaAccount>(arr.length())
            var needsMigration = false
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "").trim()
                val rawBduss = o.optString("bduss", "").trim()
                val rawStoken = o.optString("stoken", "").trim()
                if (rawBduss.isNotEmpty() && !LocalVault.isEncrypted(rawBduss)) needsMigration = true
                if (rawStoken.isNotEmpty() && !LocalVault.isEncrypted(rawStoken)) needsMigration = true
                val bduss = LocalVault.decrypt(rawBduss).trim()
                val stoken = LocalVault.decrypt(rawStoken).trim()
                if (id.isEmpty() || bduss.isEmpty()) continue
                list.add(
                    TiebaAccount(
                        id = id,
                        displayName = o.optString("displayName", "贴吧账号"),
                        bduss = bduss,
                        stoken = stoken,
                        lastSignTime = o.optString("lastSignTime", ""),
                        lastSignSummary = o.optString("lastSignSummary", "")
                    )
                )
            }
            if (needsMigration && list.isNotEmpty()) {
                saveAccounts(list)
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveAccounts(accounts: List<TiebaAccount>) {
        val arr = JSONArray()
        for (a in accounts) {
            arr.put(
                JSONObject().apply {
                    put("id", a.id)
                    put("displayName", a.displayName)
                    put("bduss", LocalVault.encrypt(a.bduss))
                    put("stoken", LocalVault.encrypt(a.stoken))
                    put("lastSignTime", a.lastSignTime)
                    put("lastSignSummary", a.lastSignSummary)
                }
            )
        }
        prefs.edit().putString(KEY_ACCOUNTS, arr.toString()).apply()
    }

    fun loadActiveAccountId(): String? = prefs.getString(KEY_ACTIVE_ID, null)

    fun saveActiveAccountId(id: String?) {
        prefs.edit().putString(KEY_ACTIVE_ID, id).apply()
    }

    fun loadLogs(): List<SignRunRecord> {
        val raw = prefs.getString(KEY_LOGS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<SignRunRecord>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(
                    SignRunRecord(
                        timestamp = o.optString("timestamp", ""),
                        accountName = o.optString("accountName", ""),
                        total = o.optInt("total", 0),
                        signedNow = o.optInt("signedNow", 0),
                        alreadySigned = o.optInt("alreadySigned", 0),
                        skipped = o.optInt("skipped", 0),
                        failed = o.optInt("failed", 0),
                        totalBonusExp = o.optInt("totalBonusExp", 0),
                        source = o.optString("source", "手动签到")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun appendLog(record: SignRunRecord): List<SignRunRecord> {
        val updated = (listOf(record) + loadLogs()).take(30)
        val arr = JSONArray()
        for (r in updated) {
            arr.put(
                JSONObject().apply {
                    put("timestamp", r.timestamp)
                    put("accountName", r.accountName)
                    put("total", r.total)
                    put("signedNow", r.signedNow)
                    put("alreadySigned", r.alreadySigned)
                    put("skipped", r.skipped)
                    put("failed", r.failed)
                    put("totalBonusExp", r.totalBonusExp)
                    put("source", r.source)
                }
            )
        }
        prefs.edit().putString(KEY_LOGS, arr.toString()).apply()
        return updated
    }

    fun isScheduleEnabled(): Boolean = prefs.getBoolean(KEY_SCHED_ENABLED, false)
    fun scheduleHour(): Int = prefs.getInt(KEY_SCHED_HOUR, 7).coerceIn(0, 23)
    fun scheduleMinute(): Int = prefs.getInt(KEY_SCHED_MINUTE, 30).coerceIn(0, 59)

    fun saveSchedule(enabled: Boolean, hour: Int, minute: Int) {
        prefs.edit()
            .putBoolean(KEY_SCHED_ENABLED, enabled)
            .putInt(KEY_SCHED_HOUR, hour.coerceIn(0, 23))
            .putInt(KEY_SCHED_MINUTE, minute.coerceIn(0, 59))
            .apply()
    }

    fun isNoticeSeen(): Boolean = prefs.getBoolean(KEY_NOTICE_SEEN, false)
    fun markNoticeSeen() {
        prefs.edit().putBoolean(KEY_NOTICE_SEEN, true).apply()
    }

    companion object {
        private const val PREFS_NAME = "tieba_auto_sign_prefs"
        private const val KEY_ACCOUNTS = "accounts_v1"
        private const val KEY_ACTIVE_ID = "active_account_id"
        private const val KEY_LOGS = "sign_logs_v1"
        private const val KEY_SCHED_ENABLED = "sched_enabled"
        private const val KEY_SCHED_HOUR = "sched_hour"
        private const val KEY_SCHED_MINUTE = "sched_minute"
        private const val KEY_NOTICE_SEEN = "notice_seen_v1"
    }
}
