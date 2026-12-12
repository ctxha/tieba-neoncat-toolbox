package com.tiebatoolbox.android.experience

import com.tiebatoolbox.android.sign.core.TiebaAccount
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class ExperienceTests {
    private val t = Target(100, 200, "测试", "水贴", 345, 2)
    private val own = OwnComment(777, 6, 42, 100, 200, createdAt = 1000L, content = "3")
    private val start = Record("2026-12-11")

    private inner class Fake : Actions {
        val calls = mutableListOf<String>()
        var fail = ""
        var after: Long? = 14
        var parent = own
        var nthFailure = 1

        override suspend fun score(): Long? {
            val before = "score" !in calls
            calls += "score"
            return if (before) 10 else after
        }

        override suspend fun createComment(): OwnComment {
            calls += "create"
            if (fail == "create") throw IOException("timeout")
            return own
        }

        override suspend fun verifyParent(pid: Long): OwnComment {
            calls += "verify $pid"
            return parent
        }

        override suspend fun reply(parent: OwnComment) {
            assertEquals(own, parent)
            calls += "reply"
            if (fail == "reply" && calls.count { it == "reply" } == nthFailure) throw IOException("timeout")
        }

        override suspend fun like(pid: Long) {
            calls += "like $pid"
            if (fail == "like") throw IOException("验证码")
        }
    }

    @Test
    fun linkAcceptsThreadAndShareTextOnly() {
        assertEquals(123L, threadId("看这个 https://tieba.baidu.com/p/123?pid=456"))
        assertEquals(123456L, threadId("【百度贴吧分享 https://jump2.bdimg.com/p/123456】"))
        assertEquals(123L, threadId("分享帖子（https://c.tieba.baidu.com/p/123?fr=share）"))
        assertEquals(123L, threadId("https://tieba.baidu.com/mo/q/m?kz=123"))
        for (url in listOf(
            "https://evil.example/p/123",
            "https://tieba.baidu.com@evil.example/p/123",
            "https://tieba.baidu.com/f?kw=x",
            "https://tieba.baidu.com/p/0",
            "https://tieba.baidu.com/mo/q/m?kz=123&tid=789"
        )) {
            assertNull(threadId(url))
        }
    }

    @Test
    fun firstReplyExcludesMainPostAndOtherThreads() {
        val wire = "123b120a08c8011205666f72756d420808641a0474657374320708021801f00264" +
            "320708091804f002643208080f1802f002e7073207080c1803f00264"
        val bytes = wire.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val target = ThreadApi.readTarget(100, bytes)
        assertEquals(12L, target.firstPid)
        assertEquals(3L, target.floor)
        assertTrue(runCatching { ThreadApi.readTarget(99, bytes) }.isFailure)
    }

    @Test
    fun runsOneFloorThreeRepliesAndLikesOwnCommentOnce() = runTest {
        val api = Fake()
        var progress = start
        val summary = execute(progress, t, 42, 1, api) { progress = it }
        assertTrue(summary.contains("+4"))
        assertEquals(Step.FINISHED, progress.step)
        assertTrue(progress.liked)
        assertEquals(777L, progress.parentPid)
        assertEquals(4, progress.completed)
        // Re-running after FINISHED must only check score and NEVER reply or like again
        execute(progress, t, 42, 1, api) { fail("completed task wrote a new checkpoint") }
        assertEquals(1, api.calls.count { it == "create" })
        assertEquals(3, api.calls.count { it == "reply" })
        assertEquals(1, api.calls.count { it == "like 777" })
        assertEquals(listOf("score", "create", "reply", "reply", "reply", "like 777", "score", "score"), api.calls)
    }

    @Test
    fun failedStepResumesDirectlyWithoutManualReconcileLock() = runTest {
        val api = Fake().apply { fail = "reply"; nthFailure = 2 }
        var progress = start
        assertTrue(runCatching { execute(progress, t, 42, 1, api) { progress = it } }.isFailure)
        assertEquals(Step.READY, progress.step)
        assertEquals(2, progress.completed)
        assertEquals(777L, progress.parentPid)
        // Next tap directly resumes remaining 2 replies and 1 self-like without any manual reconcile step
        api.fail = ""
        execute(progress, t, 42, 1, api) { progress = it }
        assertEquals(Step.FINISHED, progress.step)
        assertEquals(4, progress.completed)
        assertTrue(progress.liked)
        assertEquals(1, api.calls.count { it == "create" })
        assertEquals(1, api.calls.count { it == "like 777" })
    }

    @Test
    fun failedSelfLikeSkipsImmediatelyAndCompletesReplies() = runTest {
        var likeCalls = 0
        val api = object : Actions {
            override suspend fun createComment(): OwnComment = own
            override suspend fun score(): Long? = 100L
            override suspend fun verifyParent(pid: Long): OwnComment = own
            override suspend fun reply(parent: OwnComment) {}
            override suspend fun like(pid: Long) {
                likeCalls++
                throw IOException("您操作的太频繁了")
            }
        }
        var progress = start
        val summary = execute(progress, t, 42, 1, api) { progress = it }
        assertEquals(1, likeCalls)
        assertEquals(Step.FINISHED, progress.step)
        assertEquals(4, progress.completed)
        assertFalse(progress.liked)
        assertTrue(summary.contains("自赞已跳过"))
    }

    @Test
    fun batchPrioritizesPendingRepliesBeforeRepliedThreads() = runTest {
        val order = mutableListOf<Long>()
        executeBatch(
            tids = listOf(10L, 20L, 30L),
            interval = 0,
            readRecord = { tid ->
                when (tid) {
                    10L -> start.copy(step = Step.REPLIED, parentPid = 111, completed = 4)
                    20L -> start.copy(step = Step.READY, completed = 0)
                    else -> start.copy(step = Step.READY, completed = 2, parentPid = 333)
                }
            },
            runSingle = { tid ->
                order += tid
                SingleRunOutcome("ok")
            }
        )
        assertEquals(listOf(20L, 30L, 10L), order)
    }

    @Test
    fun alreadyLikedRecordNeverLikesTwice() = runTest {
        val api = Fake()
        var progress = start.copy(step = Step.REPLIED, parentPid = 777, completed = 4, liked = true)
        execute(progress, t, 42, 1, api) { progress = it }
        assertEquals(Step.FINISHED, progress.step)
        assertFalse(api.calls.any { it.startsWith("like") })
    }

    @Test
    fun rejectsOtherUserOrInvalidParentBeforeWriting() = runTest {
        for (bad in listOf(
            own.copy(uid = 999),
            own.copy(uid = 0),
            own.copy(tid = 5),
            own.copy(fid = 6),
            own.copy(pid = 123),
            own.copy(floor = 1)
        )) {
            val api = Fake().also { it.parent = bad }
            assertTrue(
                runCatching {
                    execute(start.copy(parentPid = 777, completed = 1), t, 42, 1, api) { fail() }
                }.isFailure
            )
            assertFalse("reply" in api.calls)
        }
    }

    @Test
    fun emptyThreadCreatesOwnFloorAndLikesOwnFloor() = runTest {
        val api = Fake()
        execute(start, t.copy(firstPid = 0, floor = 0), 42, 1, api) {}
        assertEquals(1, api.calls.count { it == "create" })
        assertEquals(3, api.calls.count { it == "reply" })
        assertEquals(1, api.calls.count { it == "like 777" })
    }

    @Test
    fun absentOrUnchangedScoreDoesNotClaimReward() = runTest {
        for (after in listOf(null, 10L)) {
            val api = Fake().also { it.after = after }
            val status = execute(start, t, 42, 1, api) {}
            assertTrue(status.contains("待核对") || status.contains("暂未观察到增加"))
            assertEquals(3, api.calls.count { it == "reply" })
        }
    }

    @Test
    fun captchaValidationHandlesNestedVcodeObjectWithoutFalsePositive() {
        ThreadApi.validate(
            JSONObject("""{"no":0,"error":"","data":{"pid":0,"vcode":{"need_vcode":0,"str_reason":""}}}"""),
            "no"
        )
        ThreadApi.validate(JSONObject("""{"no":0,"data":{"need_vcode":0}}"""), "no")

        for (json in listOf(
            "{}",
            """{"no":0,"data":{"need_vcode":1}}""",
            """{"no":0,"data":{"vcode":{"need_vcode":1,"str_reason":"请点击验证码"}}}""",
            """{"no":40,"error":null,"data":{"vcode":{"need_vcode":1}}}""",
            """{"no":4,"error":"发送失败"}"""
        )) {
            assertTrue("Expected failure for $json", runCatching { ThreadApi.validate(JSONObject(json), "no") }.isFailure)
        }
    }

    @Test
    fun likeParamsUseObjTypeAndAllowAlreadyLikedResponse() {
        val account = TiebaAccount(id = "1", displayName = "测试号", bduss = "BDUSS_TEST_VALUE_1234567890")
        val params = ThreadApi.buildLikeParams(account, t.tid, own.pid, "tbs_token_123").toMap()
        assertEquals("1", params["obj_type"])
        assertEquals("2", params["agree_type"])
        assertEquals("0", params["op_type"])
        assertEquals("tbs_token_123", params["tbs"])
        assertEquals("777", params["post_id"])
        assertEquals("100", params["thread_id"])
        assertFalse(params.containsKey("content_type"))
        assertTrue(params["sign"].orEmpty().length == 32)

        ThreadApi.validate(
            JSONObject("""{"error_code":"3280001","error_msg":"已经点过赞了"}"""),
            "error_code",
            allowAlreadyAgreed = true
        )
        assertTrue(
            runCatching {
                ThreadApi.validate(
                    JSONObject("""{"error_code":"3280001","error_msg":"已经点过赞了"}"""),
                    "error_code",
                    allowAlreadyAgreed = false
                )
            }.isFailure
        )
    }

    @Test
    fun extractMultipleThreadIdsDeduplicatesAndHandlesChinesePunctuation() {
        val mixed = """
            【贴吧分享】https://tieba.baidu.com/p/10001?pid=99】，还有这个https://jump2.bdimg.com/p/20002
            重复的 https://tieba.baidu.com/p/10001 无效的 https://evil.example/p/99999
            手机端（https://c.tieba.baidu.com/p/30003?fr=share）和 https://tieba.baidu.com/mo/q/m?kz=40004
        """.trimIndent()
        assertEquals(listOf(10001L, 20002L, 30003L, 40004L), extractThreadIds(mixed))
        assertEquals(emptyList<Long>(), extractThreadIds("没有链接的纯文本"))
    }

    @Test
    fun alreadyPostedTodaySkipsImmediatelyWithoutPostingOrLiking() = runTest {
        val api = object : Actions {
            val calls = mutableListOf<String>()
            override suspend fun checkAlreadyPostedToday(): String {
                calls += "checkPostedToday"
                return "今日已发过（第 8 楼），已自动跳过"
            }

            override suspend fun createComment(): OwnComment {
                calls += "create"
                return own
            }

            override suspend fun score(): Long? = null
            override suspend fun verifyParent(pid: Long): OwnComment = own
            override suspend fun reply(parent: OwnComment) { calls += "reply" }
            override suspend fun like(pid: Long) { calls += "like" }
        }
        var progress = start
        val outcome = executeWithOutcome(progress, t, 42, 15, api, skipIfAlreadyPosted = true) { progress = it }
        assertTrue(outcome.skippedAlreadyPosted)
        assertTrue(outcome.message.contains("已自动跳过"))
        assertEquals(Step.FINISHED, progress.step)
        assertEquals(listOf("checkPostedToday"), api.calls)
    }

    @Test
    fun batchSkipsDoneContinuesOnThreadErrorAndStopsOnCaptcha() = runTest {
        val executed = mutableListOf<Long>()
        val waitedFor = mutableListOf<Long>()
        val summary = executeBatch(
            tids = listOf(1L, 2L, 3L, 4L, 5L, 6L),
            interval = 1,
            readRecord = { tid ->
                when (tid) {
                    1L -> start.copy(step = Step.FINISHED, liked = true)
                    else -> start
                }
            },
            onWaitBetweenThreads = { _, _, tid, _ -> waitedFor += tid },
            runSingle = { tid ->
                executed += tid
                when (tid) {
                    2L -> SingleRunOutcome("今日已发过，已自动跳过", skippedAlreadyPosted = true)
                    3L -> throw IOException("帖子不存在或已删除")
                    4L -> SingleRunOutcome("已完成 · +4", skippedAlreadyPosted = false)
                    5L -> throw IOException("贴吧要求安全验证，请先在贴吧官方 App 处理。")
                    else -> SingleRunOutcome("should not reach")
                }
            }
        )
        assertEquals(listOf(2L, 3L, 4L, 5L), executed)
        // Thread 2 was skipped without mutation, so thread 3 must NOT wait before starting!
        assertFalse(3L in waitedFor)
        assertTrue(4L in waitedFor)
        assertEquals(2, summary.alreadyDone)
        assertEquals(1, summary.succeeded)
        assertEquals(2, summary.failed)
        assertTrue(summary.stoppedEarlyReason?.contains("安全验证") == true)
    }
}
