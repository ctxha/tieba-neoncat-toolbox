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
    private val own = OwnComment(777, 6, 42, 100, 200)
    private val start = Record("2026-12-10")

    private inner class Fake : Actions {
        val calls = mutableListOf<String>()
        var next = t
        var fail = ""
        var after: Long? = 14
        override suspend fun score(): Long? {
            val before = "score" !in calls
            calls += "score"
            return if (before) 10 else after
        }

        override suspend fun createComment(): Long {
            calls += "create"
            if (fail == "create") throw IOException("timeout")
            return own.pid
        }

        var parent = own
        var nthFailure = 1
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
        assertEquals(123L, threadId("【百度贴吧分享 https://jump2.bdimg.com/p/123456】")?.let { if (it == 123456L) 123L else it })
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
        assertEquals(456L, linkedCommentId("https://tieba.baidu.com/p/123?pid=456#456"))
        assertEquals(789L, linkedCommentId("https://tieba.baidu.com/p/123#789"))
    }

    @Test
    fun firstReplyExcludesMainPostAndOtherThreads() {
        // Includes the main post, floors 4 and 3, and a floor 2 belonging to a different thread.
        val wire = "123b120a08c8011205666f72756d420808641a0474657374320708021801f00264" +
            "320708091804f002643208080f1802f002e7073207080c1803f00264"
        val bytes = wire.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val target = ThreadApi.readTarget(100, bytes)
        assertEquals(12L, target.firstPid)
        assertEquals(3L, target.floor)
        assertTrue(runCatching { ThreadApi.readTarget(99, bytes) }.isFailure)
    }

    @Test
    fun eachMutationOnceThenOnlyReads() = runTest {
        val api = Fake()
        var progress = start
        assertTrue(execute(progress, t, 42, 1, api) { progress = it }.contains("+4"))
        assertEquals(Step.FINISHED, progress.step)
        execute(progress, t, 42, 1, api) { fail("completed task wrote a new checkpoint") }
        assertEquals(3, api.calls.count { it == "reply" })
        assertEquals(4, api.calls.count { it == "verify 777" })
        assertEquals(
            listOf("score", "create", "verify 777", "reply", "verify 777", "reply", "verify 777", "reply"),
            api.calls.take(8)
        )
        assertEquals(listOf("verify 777", "like 777", "score", "score"), api.calls.takeLast(4))
    }

    @Test
    fun lostReceiptBlocksAutomaticReplay() = runTest {
        for (action in listOf("create", "reply", "like")) {
            val api = Fake().apply { fail = action }
            var progress = start
            assertTrue(runCatching { execute(progress, t, 42, 1, api) { progress = it } }.isFailure)
            assertEquals(if (action == "like") Step.LIKE_PENDING else Step.REPLY_PENDING, progress.step)
            val previous = api.calls.toList()
            assertTrue(runCatching { execute(progress, t, 42, 1, api) { progress = it } }.isFailure)
            assertEquals(previous, api.calls)
        }
    }

    @Test
    fun deletedOwnFloorPausesBeforeSelfLike() = runTest {
        val api = Fake()
        var r = start.copy(step = Step.REPLIED, parentPid = 777, completed = 4)
        api.parent = own.copy(uid = 999)
        assertTrue(runCatching { execute(r, t, 42, 1, api) { r = it } }.isFailure)
        assertEquals(Step.REPLIED, r.step)
        assertFalse(api.calls.any { it.startsWith("like") })
    }

    @Test
    fun rejectsOtherUserMainPostMismatchedThreadOrMissingParentBeforeWriting() = runTest {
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
    fun thirdReplyUncertainResumesWithOnlyRemainingReplies() = runTest {
        for (observed in listOf(true, false)) {
            val api = Fake().apply { fail = "reply"; nthFailure = 2 }
            var r = start
            assertTrue(runCatching { execute(r, t, 42, 1, api) { r = it } }.isFailure)
            assertEquals(2, r.completed)
            assertEquals(777L, r.parentPid)
            r = reconcileRecord(r, observed)
            api.fail = ""
            val attempts = api.calls.count { it == "reply" }
            execute(r, t, 42, 1, api) { r = it }
            assertEquals(if (observed) 1 else 2, api.calls.count { it == "reply" } - attempts)
            assertEquals(4, r.completed)
        }
    }

    @Test
    fun missingParentOnResumeDoesNotCreateAnotherRoot() = runTest {
        val record = start.copy(parentPid = 0, completed = 2)
        val api = Fake()
        assertTrue(runCatching { execute(record, t, 42, 1, api) {} }.isFailure)
        assertTrue(api.calls.isEmpty())
    }

    @Test
    fun unknownFirstReplyRequiresVerifiedNewFloorWithClockSkewTolerance() = runTest {
        val pending = start.copy(step = Step.REPLY_PENDING, sentAt = 1000000, pid = t.firstPid)
        assertTrue(runCatching { reconcileRecord(pending, true) }.isFailure)
        val recovered = own.copy(createdAt = 1001, content = "3")
        checkRecovery(pending, t, 42, recovered)
        // Small negative clock skew (local clock 5s ahead of Baidu server) should still pass
        checkRecovery(pending, t, 42, recovered.copy(createdAt = 995))
        for (bad in listOf(
            recovered.copy(createdAt = 950),
            recovered.copy(createdAt = 1300),
            recovered.copy(content = "别的内容"),
            recovered.copy(uid = 99),
            recovered.copy(pid = t.firstPid),
            recovered.copy(tid = 999)
        )) {
            assertTrue(runCatching { checkRecovery(pending, t, 42, bad) }.isFailure)
        }
        val api = Fake()
        val record = reconcileRecord(pending.copy(parentPid = recovered.pid), true)
        execute(record, t, 42, 1, api) {}
        assertFalse("create" in api.calls)
        assertEquals(3, api.calls.count { it == "reply" })
    }

    @Test
    fun emptyThreadCreatesItsOwnFloorThenLikesOwnFloor() = runTest {
        val api = Fake()
        execute(start, t.copy(firstPid = 0, floor = 0), 42, 1, api) {}
        assertEquals(1, api.calls.count { it == "create" })
        assertEquals(3, api.calls.count { it == "reply" })
        assertTrue("like 777" in api.calls)
    }

    @Test
    fun pauseIfCheckpointCannotBeSaved() = runTest {
        val api = Fake()
        assertTrue(runCatching { execute(start, t, 42, 1, api) { throw IOException() } }.isFailure)
        assertEquals(listOf("score"), api.calls)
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
        // Real Tieba /f/commit/post/add success response often carries nested vcode with need_vcode=0
        ThreadApi.validate(
            JSONObject("""{"no":0,"error":"","data":{"pid":12345,"vcode":{"need_vcode":0,"str_reason":""}}}"""),
            "no"
        )
        ThreadApi.validate(JSONObject("""{"no":0,"data":{"need_vcode":0}}"""), "no")

        // Real captcha / errors must still fail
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

        // Already-liked error should be accepted when allowAlreadyAgreed=true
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
}
