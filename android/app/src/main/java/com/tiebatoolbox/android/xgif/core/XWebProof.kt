package com.tiebatoolbox.android.xgif.core

import java.net.URI
import org.json.JSONObject

/** A signed-in navigation bar on the top-level X page, not a cookie-presence check. */
class XWebProof private constructor(val handle: String) {
    companion object {
        fun isAccountPage(url: String?): Boolean {
            val uri = runCatching { URI(url ?: return false) }.getOrNull() ?: return false
            return uri.scheme == "https" && uri.host == "x.com" && uri.rawUserInfo == null &&
                uri.port in listOf(-1, 443) && uri.rawPath.trimEnd('/') in
                setOf("/home", "/notifications", "/messages", "/settings/account", "/i/bookmarks")
        }

        fun fromPage(url: String?, result: String?): XWebProof? {
            if (!isAccountPage(url) || result == null) return null
            val obj = runCatching { JSONObject(result) }.getOrNull() ?: return null
            if (obj.optString("page") != url || obj.opt("login") != false) return null
            val handle = obj.optString("profile", "").removePrefix("/")
                .takeIf { Regex("[a-zA-Z0-9_]{1,15}").matches(it) && it !in setOf("login", "home", "i") }.orEmpty()
            if (obj.opt("menu") != true && handle.isEmpty() && obj.opt("privateNav") != true) return null
            return XWebProof(handle)
        }
    }
}
