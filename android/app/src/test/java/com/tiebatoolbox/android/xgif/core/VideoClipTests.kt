package com.tiebatoolbox.android.xgif.core

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VideoClipTests {
    private val best = "https://video.twimg.com/ext_tw_video/1/vid/hd.mp4?tag=1"
    private val gif = "https://video.twimg.com/tweet_video/gif.mp4"
    private val variants = """{"variants":[{"url":"https://video.twimg.com/lo.mp4","bitrate":5},
        {"url":"$best","bitrate":9},{"url":"https://video.twimg.com/list.m3u8","bitrate":100}]}"""
    private val video = """{"type":"video","video_info":$variants}"""
    private val animation = """{"type":"animated_gif","video_info":{"variants":[{"url":"$gif"}]}}"""

    @Test fun guestKeepsModesSeparateAndDeduplicatesQuotes() {
        val root = JSONObject("""{"mediaDetails":[$animation],"quoted_tweet":{"mediaDetails":[$video,$video]}}""")
        assertEquals(listOf(gif), XClient.extractGifUrlsFromSyndication(root, true))
        assertTrue(XClient.extractGifUrlsFromSyndication(root, false, true).isEmpty())
        assertEquals(listOf(best), XClient.extractGifUrlsFromSyndication(root, true, true))
    }

    @Test fun guestVideoObjectAndPlaylistOnly() {
        val root = JSONObject().put("video", JSONObject(variants).put("contentType", "video"))
        assertEquals(listOf(best), XClient.extractGifUrlsFromSyndication(root, false, true))
        root.getJSONObject("video").put("isGif", true)
        assertTrue(XClient.extractGifUrlsFromSyndication(root, true, true).isEmpty())
        val hls = JSONObject("""{"mediaDetails":[{"type":"video","video_info":{
            "variants":[{"url":"https://video.twimg.com/a.m3u8"}]}}]}""")
        assertTrue(XClient.extractGifUrlsFromSyndication(hls, false, true).isEmpty())
    }

    @Test fun signedInSelectsOnlyTheRequestedMedia() {
        val obj = JSONObject("""{"data":{"tweetResult":{"result":{"rest_id":"123456",
            "legacy":{"extended_entities":{"media":[$video,$animation]}}}}}}""")
        assertEquals(listOf(best), XClient.readTweet(obj, "123456", false, true))
        assertEquals(listOf(gif), XClient.readTweet(obj, "123456", false))
        assertNull(XClient.readTweet(obj, "222222", false, true))
    }

    @Test fun decimalsAndClipBoundaries() {
        assertEquals(VideoClip(1020, 100), VideoClip.parse("1.02", "0,1"))
        for (length in listOf("", "0", "0.09", "30.01", "-1", "1.023", "NaN")) {
            assertNull(VideoClip.parse("0", length))
        }
        assertNull(VideoClip.parse("144000", "2"))
        val timing = clipTiming(1550, 20, VideoClip(1000, 30000))
        assertEquals(1000000L, timing.sampleUs(0))
        assertEquals(1500000L, timing.sampleUs(timing.count - 1))
        assertEquals(55, (0 until timing.count).sumOf { timing.delay(it) })
        assertEquals(220, clipTiming(60000, 20, VideoClip(0, 30000)).count)
    }

    @Test(expected = ClipRangeException::class)
    fun rejectEmptyTail() {
        clipTiming(1000, 15, VideoClip(950, 1000))
    }
}
