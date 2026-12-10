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

    @Test
    fun extractSetCookiePairsStripsAttributesAndDeleted() {
        val headers = listOf(
            "buvid3=AAA-BBB; Expires=Fri, 01 Jan 2027 00:00:00 GMT; Path=/; Domain=.bilibili.com",
            "b_nut=1730000000; Path=/; Domain=.bilibili.com",
            "expired_key=deleted; Path=/",
            "empty_val=; Path=/"
        )
        val merged = BiliCookieParser.extractSetCookiePairs(headers)
        assertEquals("AAA-BBB", BiliCookieParser.extractValue(merged, "buvid3"))
        assertEquals("1730000000", BiliCookieParser.extractValue(merged, "b_nut"))
        assertEquals("", BiliCookieParser.extractValue(merged, "expired_key"))
        assertEquals("", BiliCookieParser.extractValue(merged, "empty_val"))
    }

    @Test
    fun selectShareCandidatesAvoidsJustWatchedVideoFirst() {
        val list = listOf(
            BiliVideoCandidate(101L, "BV1aaaa111111", 1L, "v1", 1, false),
            BiliVideoCandidate(102L, "BV1bbbb222222", 2L, "v2", 1, false),
            BiliVideoCandidate(103L, "BV1cccc333333", 3L, "v3", 1, false)
        )
        val picked = BiliHelpers.selectShareCandidates(list, excludeFirstAid = 101L, limit = 3)
        assertEquals(listOf(102L, 103L, 101L), picked.map { it.aid })
    }

    @Test
    fun isRetryableShareCodeAllows403AndAlreadyShared() {
        assertTrue(BiliHelpers.isRetryableShareCode(-403))
        assertTrue(BiliHelpers.isRetryableShareCode(71000))
        assertTrue(BiliHelpers.isRetryableShareCode(-404))
        assertFalse(BiliHelpers.isRetryableShareCode(-101))
    }

    @Test
    fun summarizeTodayExpLogRecognizesWatchWordingVariants() {
        val entries = listOf(
            Triple("2026-12-11 00:49:10", "每日看视频", 5)
        )
        val summary = BiliHelpers.summarizeTodayExpLog(entries, "2026-12-11")
        assertTrue(summary.watch)
    }
}
