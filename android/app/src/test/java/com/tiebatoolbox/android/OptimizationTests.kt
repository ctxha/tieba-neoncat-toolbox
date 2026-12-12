package com.tiebatoolbox.android

import com.tiebatoolbox.android.bili.core.BiliExpClient
import com.tiebatoolbox.android.sign.core.TiebaAccount
import com.tiebatoolbox.android.xgif.core.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.File

class OptimizationTests {
    @Test fun durationDoesNotDrift() {
        for (ms in listOf(100L, 134L, 1038L, 5200L, 15010L, 60000L)) {
            for (fps in listOf(12, 15, 20)) {
                val t = GifTiming(ms, fps)
                assertTrue(t.count in 1..220)
                assertEquals((ms + 5) / 10, (0 until t.count).sumOf { t.delay(it).toLong() })
                assertTrue(t.sampleUs(t.count - 1) < ms * 1000)
            }
        }
    }

    @Test fun gifBlocksHaveCorrectFrameCountAndTiming() {
        val out = ByteArrayOutputStream()
        val enc = PureGif89aEncoder(out, 48, 48)
        val t = GifTiming(5200, 15)
        enc.start()
        for (i in 0 until t.count) {
            enc.addFrame(IntArray(48 * 48) { if (i % 2 == 0) 0xff0000 else 0x0000ff }, t.delay(i))
        }
        enc.finish()
        val bytes = out.toByteArray()
        assertTrue(bytes.toString(Charsets.ISO_8859_1).contains("NETSCAPE2.0"))
        var index = 13 + 768 + 19 // Header, global palette and loop extension
        var total = 0
        repeat(78) {
            assertEquals(0x21, bytes[index].toInt())
            assertEquals(0xf9, bytes[index + 1].toInt() and 255)
            total += (bytes[index + 4].toInt() and 255) + ((bytes[index + 5].toInt() and 255) shl 8)
            index += 8
            assertEquals(0x2c, bytes[index].toInt())
            val localPalette = bytes[index + 9].toInt() and 128 != 0
            index += 10 + (if (localPalette) 768 else 0)
            assertEquals(8, bytes[index++].toInt())
            while (bytes[index].toInt() != 0) index += (bytes[index].toInt() and 255) + 1
            index++
        }
        assertEquals(520, total)
        assertEquals(0x3b, bytes[index].toInt())
        assertEquals(bytes.size - 1, index)
        File("build/gif-tests/timing.gif").apply { parentFile.mkdirs(); writeBytes(bytes) }
    }

    @Test fun noisyFrameExercisesLzwDictionaryReset() {
        val out = ByteArrayOutputStream()
        val enc = PureGif89aEncoder(out, 320, 180)
        val rand = java.util.Random(42L)
        enc.start()
        enc.addFrame(IntArray(320 * 180) { rand.nextInt(16777216) }, 10)
        enc.finish()
        val bytes = out.toByteArray()
        assertTrue(bytes.size > 32768)
        assertEquals(0x3b, bytes.last().toInt())
        File("build/gif-tests/noisy.gif").apply { parentFile.mkdirs(); writeBytes(bytes) }
    }

    @Test fun duplicateDecisionUsesBothFiles() {
        assertTrue(skipExisting(true, true, true))
        assertTrue(skipExisting(true, false, false))
        assertFalse(skipExisting(true, true, false))
        assertFalse(skipExisting(false, true, true))
        assertFalse(skipExisting(false, false, false))
    }

    @Test fun missingOrWrongTweetIsNotAnEmptySuccess() {
        fun payload(result: String) = JSONObject("""{"data":{"tweetResult":{"result":$result}}}""")
        assertNull(XClient.readTweet(JSONObject("""{"data":{}}"""), "42", false))
        assertNull(XClient.readTweet(payload("""{"rest_id":"99","legacy":{}}"""), "42", false))
        assertEquals(emptyList<String>(), XClient.readTweet(payload("""{"rest_id":"42","legacy":{"full_text":"hello"}}"""), "42", false))
        assertThrows(IOException::class.java) {
            XClient.readTweet(payload("""{"__typename":"TweetUnavailable"}"""), "42", false)
        }
    }

    @Test fun brokenMediaAndInvalidIdsDoNotPassSilently() {
        assertTrue(XClient.parseTweetIds("https://x.com/i/status/99999999999999999999").isEmpty())
        assertThrows(IOException::class.java) {
            XClient.extractGifUrlsFromSyndication(JSONObject("""{"mediaDetails":[{"type":"animated_gif"}]}"""), false)
        }
    }

    @Test fun unknownCoinHistoryDiffersFromZero() {
        assertNull(BiliExpClient.knownCoinExp(null))
        assertNull(BiliExpClient.knownCoinExp(JSONObject("""{"code":-1,"data":0}""")))
        assertNull(BiliExpClient.knownCoinExp(JSONObject("""{"code":0}""")))
        assertNull(BiliExpClient.knownCoinExp(JSONObject("""{"code":0,"data":-1}""")))
        assertEquals(0, BiliExpClient.knownCoinExp(JSONObject("""{"code":0,"data":0}""")))
        assertEquals(30, BiliExpClient.knownCoinExp(JSONObject("""{"code":0,"data":30}""")))
    }

    @Test fun taskLocksAreIndependentAndReleasedOnCancellation() = runBlocking {
        val ready = CompletableDeferred<Unit>()
        val job = launch { TaskGate.once("A") { ready.complete(Unit); awaitCancellation() } }
        ready.await()
        assertFalse(TaskGate.enter("A"))
        assertEquals(2, TaskGate.once("B") { 2 })
        job.cancelAndJoin()
        assertEquals(3, TaskGate.once("A") { 3 })
    }

    @Test fun aWorkerCannotRestoreDeletedAccountsOrReplaceNewCredentials() {
        val rows = JSONArray("""[{"id":"1","cookie":"new"},{"id":"2","cookie":"untouched"}]""")
        val result = JSONObject().put("lastRunSummary", "done")
        AccountRows.patch(rows, "1", result, true)
        assertEquals("new", rows.getJSONObject(0).getString("cookie"))
        assertEquals("done", rows.getJSONObject(0).getString("lastRunSummary"))
        AccountRows.patch(rows, "1", null, false)
        AccountRows.patch(rows, "1", result, true)
        assertEquals(1, rows.length())
        assertEquals("untouched", rows.getJSONObject(0).getString("cookie"))
        assertThrows(IllegalArgumentException::class.java) {
            AccountRows.patch(rows, "2", JSONObject().put("cookie", "old"), true)
        }
    }

    @Test fun tiebaIdentityIsNotTheDisplayName() {
        val account = TiebaAccount("local", "same name", "old", uid = 111L)
        assertFalse(account.matchesLogin("new", 222L))
        assertTrue(account.matchesLogin("new", 111L))
        assertFalse(account.matchesLogin("new", 0L))
        assertTrue(account.matchesLogin("old", 0L))
        assertFalse(account.toString().contains("old"))
    }
}
