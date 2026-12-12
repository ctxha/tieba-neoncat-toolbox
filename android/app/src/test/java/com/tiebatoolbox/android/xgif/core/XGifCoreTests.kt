package com.tiebatoolbox.android.xgif.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XGifCoreTests {

    @Test
    fun parseTweetIdsSupportsMultipleFormatsAndDeduplicates() {
        val text = """
            https://x.com/elonmusk/status/1845678901234567890?s=20
            https://twitter.com/user_1/statuses/1234567890123456789/photo/1
            https://mobile.x.com/i/web/status/1845678901234567890
            m.twitter.com/statuses/9876543210
            fake https://notx.com/user/status/5555555
        """.trimIndent()
        assertEquals(
            listOf("1845678901234567890", "1234567890123456789", "9876543210"),
            XClient.parseTweetIds(text)
        )
    }

    @Test
    fun syndicationTokenMatchesBase36Rule() {
        val token = XClient.computeSyndicationToken("1845678901234567890")
        assertTrue(token.isNotEmpty())
        assertFalse(token.contains('0'))
        assertFalse(token.contains('.'))
        assertTrue(token.all { it in '1'..'9' || it in 'a'..'z' })
    }

    @Test
    fun extractGifUrlsFromSyndicationRespectsQuotedFlagAndHighestBitrate() {
        val json = JSONObject(
            """
            {
              "__typename": "Tweet",
              "id_str": "1001",
              "mediaDetails": [
                {
                  "type": "animated_gif",
                  "video_info": {
                    "variants": [
                      {"bitrate": 0, "url": "https://video.twimg.com/tweet_video/low.mp4"},
                      {"bitrate": 832000, "url": "https://video.twimg.com/tweet_video/high.mp4?tag=1"}
                    ]
                  }
                },
                {
                  "type": "video",
                  "video_info": {
                    "variants": [{"bitrate": 900000, "url": "https://video.twimg.com/ext_tw_video/normal.mp4"}]
                  }
                }
              ],
              "quoted_tweet": {
                "mediaDetails": [
                  {
                    "type": "animated_gif",
                    "video_info": {
                      "variants": [{"bitrate": 0, "url": "https://video.twimg.com/tweet_video/quoted.mp4"}]
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )
        assertEquals(
            listOf("https://video.twimg.com/tweet_video/high.mp4?tag=1"),
            XClient.extractGifUrlsFromSyndication(json, includeQuoted = false)
        )
        assertEquals(
            listOf(
                "https://video.twimg.com/tweet_video/high.mp4?tag=1",
                "https://video.twimg.com/tweet_video/quoted.mp4"
            ),
            XClient.extractGifUrlsFromSyndication(json, includeQuoted = true)
        )
    }

    @Test
    fun extractGifUrlsFromGraphqlHandlesVisibilityWrapperAndQuoted() {
        val gql = JSONObject(
            """
            {
              "data": {
                "tweetResult": {
                  "result": {
                    "__typename": "TweetWithVisibilityResults",
                    "tweet": {
                      "rest_id": "2002",
                      "legacy": {
                        "extended_entities": {
                          "media": [
                            {
                              "type": "animated_gif",
                              "video_info": {
                                "variants": [{"bitrate": 0, "url": "https://video.twimg.com/tweet_video/main.mp4"}]
                              }
                            }
                          ]
                        }
                      },
                      "quoted_status_result": {
                        "result": {
                          "legacy": {
                            "extended_entities": {
                              "media": [
                                {
                                  "type": "animated_gif",
                                  "video_info": {
                                    "variants": [{"bitrate": 0, "url": "https://video.twimg.com/tweet_video/q2.mp4"}]
                                  }
                                }
                              ]
                            }
                          }
                        }
                      }
                    }
                  }
                }
              }
            }
            """.trimIndent()
        )
        assertEquals(
            listOf("https://video.twimg.com/tweet_video/main.mp4"),
            XClient.extractGifUrlsFromGraphql(gql, "2002", includeQuoted = false)
        )
        assertEquals(
            listOf(
                "https://video.twimg.com/tweet_video/main.mp4",
                "https://video.twimg.com/tweet_video/q2.mp4"
            ),
            XClient.extractGifUrlsFromGraphql(gql, "2002", includeQuoted = true)
        )
    }

    @Test
    fun cookieParserExtractsAndMergesAuthTokenAndCt0() {
        val merged = XCookieParser.mergeCookies(
            "guest_id=123; auth_token=abcdef0123456789abcdef0123456789",
            "ct0=99887766554433221100aabbccddeeff; lang=zh-cn"
        )
        val (auth, ct0) = XCookieParser.parseCredentials(merged)
        assertEquals("abcdef0123456789abcdef0123456789", auth)
        assertEquals("99887766554433221100aabbccddeeff", ct0)
        assertTrue(runCatching { XCookieParser.parseCredentials("guest_id=123") }.isFailure)
    }
}
