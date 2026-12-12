package com.tiebatoolbox.android.xgif.core

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class XLoginTests {
    private val candidate = XAccount("test-session-value", "csrf-placeholder")
    private val home = "https://x.com/home"
    private fun page() = JSONObject().put("page", home).put("login", false)

    @Test fun webSessionNeedsFirstPartyPageAndAuthenticatedNavigation() {
        val nav = page().put("profile", "/demo_user").toString()
        val proof = XWebProof.fromPage(home, nav)!!
        val account = XClient.webAccount(candidate.authToken, candidate.ct0, proof)
        assertFalse(account.temporary)
        assertEquals("@demo_user", account.displayLabel)
        assertTrue(account.updatedAt.isNotEmpty())
        assertNotNull(XWebProof.fromPage(home, page().put("privateNav", true).toString()))
        assertNotNull(XWebProof.fromPage(home, page().put("menu", true).toString()))
    }

    @Test fun rejectLoginScreenEmptyPageAndStaleCallbacks() {
        assertNull(XWebProof.fromPage(home, page().toString()))
        assertNull(XWebProof.fromPage(home, "null"))
        assertNull(XWebProof.fromPage(home, page().put("menu", true).put("login", true).toString()))
        assertNull(XWebProof.fromPage(home, page().put("profile", "/login").toString()))
        assertNull(XWebProof.fromPage("https://x.com/notifications", page().put("menu", true).toString()))
    }

    @Test fun rejectExternalOrUnfinishedLoginPages() {
        listOf("http://x.com/home","https://x.com.evil.example/home","https://x.com@evil.example/home",
            "https://x.com/i/flow/login","https://x.com/account/access","https://x.com:1234/home",
            "https://accounts.google.com/home", "about:blank", null).forEach {
            assertFalse(XWebProof.isAccountPage(it))
        }
    }

    @Test fun settings404IsNotProofOfLogin() {
        val pending = XClient.accountResponse(candidate, 404, "")
        assertTrue(pending.temporary)
        assertEquals("", pending.screenName)
        assertEquals("", pending.updatedAt)
        assertFalse(pending.displayLabel.contains("test-s"))
        assertFalse(pending.toString().contains("csrf-placeholder"))
    }

    @Test fun rejectOtherHttpErrorsAndRedirects() {
        for (code in listOf(302,400,401,403,429,500,503)) {
            val ex = assertThrows(IOException::class.java) {
                XClient.accountResponse(candidate, code, """{"screen_name":"demo"}""")
            }
            assertTrue(ex.message!!.contains(code.toString()))
        }
    }

    @Test fun rejectSuccessfulStatusWithoutAccount() {
        for (body in listOf("", "{}", "<html>", """{"screen_name":null}""",
            """{"errors":[{}],"screen_name":"demo"}""", """{"screen_name":"example.com"}""")) {
            assertThrows(IOException::class.java) { XClient.accountResponse(candidate, 200, body) }
        }
        assertEquals("demo", XClient.accountResponse(candidate, 200, """{"screen_name":"demo"}""").screenName)
    }
}
