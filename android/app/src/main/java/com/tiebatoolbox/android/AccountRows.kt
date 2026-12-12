package com.tiebatoolbox.android

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Serialize writes from ViewModels and workers. A task result may only patch an existing row. */
internal object AccountRows {
    fun patch(rows: JSONArray, id: String, item: JSONObject?, metadataOnly: Boolean) {
        val index = (0 until rows.length()).firstOrNull { rows.optJSONObject(it)?.optString("id") == id }
        if (metadataOnly) {
            if (index == null || item == null) return
            val row = rows.getJSONObject(index)
            for (key in item.keys()) {
                require(key in setOf("displayName", "lastSignTime", "lastSignSummary", "uname", "lastRunTime", "lastRunSummary"))
                row.put(key, item.get(key))
            }
        } else if (item == null) {
            if (index != null) rows.remove(index)
        } else {
            require(item.getString("id") == id)
            if (index != null) rows.put(index, item) else rows.put(item)
        }
    }

    @Synchronized fun write(prefs: SharedPreferences, key: String, id: String, item: JSONObject?, metadataOnly: Boolean = false) {
        val rows = JSONArray(prefs.getString(key, "[]") ?: "[]")
        patch(rows, id, item, metadataOnly)
        prefs.edit().putString(key, rows.toString()).apply()
    }

    // Migrate old plaintext fields atomically. Never discard rows that could not be decrypted.
    @Synchronized fun read(prefs: SharedPreferences, key: String, fields: List<String>, encrypt: (String) -> String): JSONArray {
        val rows = JSONArray(prefs.getString(key, "[]") ?: "[]")
        var changed = false
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            for (field in fields) {
                val value = row.optString(field, "")
                if (value.isNotEmpty() && !value.startsWith("enc_v1:")) {
                    row.put(field, encrypt(value))
                    changed = true
                }
            }
        }
        if (changed) prefs.edit().putString(key, rows.toString()).apply()
        return rows
    }
}
