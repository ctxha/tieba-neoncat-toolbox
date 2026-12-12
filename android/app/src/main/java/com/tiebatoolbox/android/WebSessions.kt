package com.tiebatoolbox.android

import android.webkit.CookieManager

/** Clear sign-in cookies for this service only. Other tabs share this WebView cookie jar. */
internal fun clearLoginCookies(domain: String, hosts: List<String>, names: List<String>) {
    val manager = CookieManager.getInstance()
    for (host in hosts + domain) {
        val origin = "https://$host/"
        val present = manager.getCookie(origin).orEmpty().split(';').map { it.substringBefore('=').trim() }
        for (name in names) {
            if (name !in present) continue
            val expired = "$name=; Path=/; Max-Age=0; Secure; HttpOnly"
            manager.setCookie(origin, expired)
            manager.setCookie(origin, "$expired; Domain=$domain")
        }
    }
    manager.flush()
}
