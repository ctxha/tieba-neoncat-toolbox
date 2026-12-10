package com.tiebatoolbox.android.bili.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliCoreTests {

    @Test
    fun parseRawCookieExtractsSessdataAndCsrf() {
        val (cookie, csrf) = BiliCookieParser.parseRawCookie(
            "DedeUserID=123456; SESSDATA=abcdef1234567890; bili_jct=csrf987654321; buvid3=xyz"
        )
        assertEquals("csrf987654321", csrf)
        assertEquals("abcdef1234567890", BiliCookieParser.extractValue(cookie, "SESSDATA"))
        assertEquals("123456", BiliCookieParser.extractValue(cookie, "DedeUserID"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRawCookieRejectsMissingCsrf() {
        BiliCookieParser.parseRawCookie("SESSDATA=abcdef1234567890")
    }

    @Test
    fun parseBvidsExtractsUniqueOrder() {
        val list = BiliHelpers.parseBvids("推荐 BV1xx411c7mD, BV1ab4y1c7De 和重复 BV1xx411c7mD")
        assertEquals(listOf("BV1xx411c7mD", "BV1ab4y1c7De"), list)
    }

    @Test
    fun computeLevelStatsCalculatesTodayExpAndDays() {
        val reward = BiliRewardStatus(login = true, watch = true, share = false, coinExp = 30)
        val stats = BiliHelpers.computeLevelStats(
            currentLevel = 5,
            currentExp = 15000,
            rawNextExp = "28800",
            reward = reward
        )
        assertEquals(40, stats.todayExp)
        assertEquals(13800, stats.remainingExp)
        assertEquals(213, stats.estimatedDaysMax)
        assertFalse(stats.isMaxLevel)
    }

    @Test
    fun computeLevelStatsHandlesMaxLevel() {
        val reward = BiliRewardStatus(login = true, watch = true, share = true, coinExp = 50)
        val stats = BiliHelpers.computeLevelStats(
            currentLevel = 6,
            currentExp = 30000,
            rawNextExp = "--",
            reward = reward
        )
        assertTrue(stats.isMaxLevel)
        assertEquals(65, stats.todayExp)
        assertEquals(0, stats.remainingExp)
    }

    @Test
    fun summarizeTodayExpLogFiltersByBeijingDate() {
        val entries = listOf(
            Triple("2026-12-10 08:00:01", "每日登录奖励", 5),
            Triple("2026-12-10 08:00:05", "观看视频", 5),
            Triple("2026-12-10 08:00:10", "视频投币", 10),
            Triple("2026-12-10 08:00:12", "视频投币", 10),
            Triple("2026-12-09 23:59:59", "视频投币", 30)
        )
        val summary = BiliHelpers.summarizeTodayExpLog(entries, "2026-12-10")
        assertTrue(summary.login)
        assertTrue(summary.watch)
        assertFalse(summary.share)
        assertEquals(20, summary.coinExp)
        assertEquals(2, summary.coinsTossedToday)
    }

    @Test
    fun configClampsTargetCoinsBetweenZeroAndFive() {
        assertEquals(0, BiliExpConfig(targetCoins = -3).clamped().targetCoins)
        assertEquals(5, BiliExpConfig(targetCoins = 99).clamped().targetCoins)
        assertEquals(3, BiliExpConfig(targetCoins = 3).clamped().targetCoins)
    }
}
