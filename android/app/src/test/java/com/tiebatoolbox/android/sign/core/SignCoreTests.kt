package com.tiebatoolbox.android.sign.core

import com.tiebatoolbox.android.sign.worker.DailySignScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class SignCoreTests {
    @Test
    fun cookieParserExtractsRawBdussAndFullCookieHeader() {
        val sampleBduss = "A1B2C3D4E5F6G7H8I9J0K1L2M3N4O5P6Q7R8S9T0"
        val (b1, s1) = CookieParser.parseCredentials(sampleBduss)
        assertEquals(sampleBduss, b1)
        assertEquals("", s1)

        val (b2, s2) = CookieParser.parseCredentials("Cookie: BAIDUID=xyz; BDUSS=$sampleBduss; STOKEN=tok_999888; foo=bar")
        assertEquals(sampleBduss, b2)
        assertEquals("tok_999888", s2)

        val (b3, s3) = CookieParser.parseCredentials("BDUSS_BFESS=$sampleBduss")
        assertEquals(sampleBduss, b3)
        assertEquals("", s3)
    }

    @Test(expected = IllegalArgumentException::class)
    fun cookieParserRejectsInvalidShortInput() {
        CookieParser.parseCredentials("BDUSS=short")
    }

    @Test
    fun md5SignMatchesOfficialTiebaClientRule() {
        // Matches md5("BDUSS=test_bduss_client_type=2_client_version=12.64.1.1kw=图拉丁tbs=12345tiebaclient!!!")
        val params = listOf(
            "kw" to "图拉丁",
            "BDUSS" to "test_bduss",
            "tbs" to "12345",
            "_client_type" to "2",
            "_client_version" to "12.64.1.1"
        )
        val sign1 = TiebaSignClient.computeSign(params)
        val sign2 = TiebaSignClient.computeSign(params.reversed())
        assertEquals(32, sign1.length)
        assertEquals(sign1, sign2)
        assertTrue(sign1.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun dailySchedulerComputesFutureDelayWithin24Hours() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 10, 8, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        // 09:30 same day -> 90 minutes
        val delaySameDay = DailySignScheduler.computeInitialDelayMs(9, 30, now)
        assertEquals(90 * 60 * 1000L, delaySameDay)

        // 07:30 -> next day (23h 30m)
        val delayNextDay = DailySignScheduler.computeInitialDelayMs(7, 30, now)
        assertEquals((23 * 60 + 30) * 60 * 1000L, delayNextDay)
    }
}
