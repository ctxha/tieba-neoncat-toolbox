package com.tiebatoolbox.android.desk.core

import com.tiebatoolbox.android.desk.ui.DeskUiState
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class ThreadQueryTests {
    private val account = ResolvedAccount(12, "tb.1.test", "测试账号")

    // Minimal protobuf fixtures, deliberately independent of the production request builder.
    private fun message(vararg fields: Pair<Int, Any>): ByteArray {
        val out = ByteArrayOutputStream()
        fun put(value: Int) {
            var n = value
            while (n >= 128) {
                out.write(n or 128)
                n = n ushr 7
            }
            out.write(n)
        }
        for ((key, value) in fields) {
            if (value is Int) {
                put(key * 8)
                put(value)
            } else {
                val bytes = if (value is String) value.toByteArray() else value as ByteArray
                put(key * 8 + 2)
                put(bytes.size)
                out.write(bytes)
            }
        }
        return out.toByteArray()
    }

    private fun page(vararg items: ByteArray, kind: PostKind = PostKind.THREADS): PageBatch {
        val raw = message(2 to message(*items.map { 1 to it }.toTypedArray()))
        return TiebaClient.parseUserPostPage(raw, account, kind)
    }

    private val reply = message(4 to 77, 3 to 1, 1 to message(2 to "楼中楼"))
    private val thread = message(
        2 to 12345, 3 to 51, 5 to 100, 6 to "示例", 7 to "回复：原始标题",
        18 to 12, 19 to "tb.1.test?t=1", 8 to reply,
        49 to message(2 to "首楼正文"), 49 to message(1 to 3, 4 to "image")
    )

    @Test fun requestSeparatesFirstFloorsAndReplies() {
        val threads = ProtoFields(ProtoFields.userPostRequest(12, 2, 50, PostKind.THREADS)).child(1)
        assertEquals(1L, threads.number(4))
        assertEquals(1L, threads.number(5))
        assertEquals(2L, threads.number(26))
        assertEquals(0L, ProtoFields(ProtoFields.userPostRequest(12, 1, 50)).child(1).number(4))
    }

    @Test fun threadAndReplyHaveSeparateBodiesTitlesAndLinks() {
        val top = page(thread).rows.single()
        assertEquals("51", top.pid)
        assertEquals("回复：原始标题", top.title)
        assertEquals("首楼正文[图片]", top.content)
        assertEquals("https://tieba.baidu.com/p/12345", top.url)
        assertEquals("com.baidu.tieba://unidispatch/pb?tid=12345&kz=12345", Reports.buildTiebaAppDeepLink(top))
        val nested = page(thread, kind = PostKind.REPLIES).rows.single()
        assertEquals("楼中楼", nested.content)
        assertEquals("原始标题", nested.title)
        assertEquals("77", nested.pid)
        assertEquals("楼中楼", nested.type)
        assertFalse(nested.isThread)
    }

    @Test fun rejectsOtherAuthorsAndReplyOnlyEntries() {
        val rows = page(
            message(2 to 1, 18 to 99, 19 to account.portrait, 49 to message(2 to "其他人")),
            message(2 to 2, 18 to 12, 19 to "tb.1.other"),
            message(2 to 3, 18 to 12, 8 to reply),
            message(2 to 4, 7 to "未知作者")
        )
        assertTrue(rows.rows.isEmpty())
        assertFalse(rows.hasMore)
    }

    @Test fun mediaOnlyThreadUsesThreadIdForDedupWhenFirstFloorIdIsMissing() {
        val media = message(2 to 456, 18 to 12, 16 to message(1 to 1))
        val row = page(media).rows.single()
        assertEquals("[图片]", row.content)
        assertEquals("tid:456", row.pid)
        assertEquals(row.recordKey, page(message(2 to 456, 18 to 12, 3 to 99)).rows.single().recordKey)
    }

    @Test fun titleSearchAndCsvRoundTrip() {
        val row = page(thread).rows.single()
        val state = DeskUiState(groups = Reports.groups(listOf(row), ForumSortMode.BY_COUNT), searchQuery = "原始")
        assertEquals(1, state.visibleGroups.size)
        assertEquals(row, state.visibleReplies.single())
        val bytes = ByteArrayOutputStream()
        Reports.writeDetailCsv(listOf(row, row), bytes)
        assertEquals(listOf(row), Reports.readCsv(bytes.toByteArray().inputStream()))
    }

    @Test fun avatarStaysOnImageHost() {
        assertEquals("https://himg.bdimg.com/sys/portrait/item/tb.1.test", account.avatarUrl)
        assertNull(account.copy(portrait = "tb.1./../bad").avatarUrl)
        assertNull(account.copy(portrait = "").avatarUrl)
    }

    @Test fun threadSearchFollowsEmptyPagesChecksAuthorsAndExpandsFloors() = kotlinx.coroutines.runBlocking {
        val first = message(1 to 31, 3 to 1, 19 to 12)
        val other = message(1 to 32, 3 to 2, 19 to 99, 23 to message(2 to 12))
        val direct = message(1 to 33, 3 to 3, 19 to 12, 5 to message(2 to "楼层"))
        fun child(id: Int) = message(1 to id, 4 to 12, 2 to message(2 to "子回复"))
        val parent = message(1 to 34, 3 to 4, 19 to 77, 13 to 3, 15 to message(2 to child(51)))
        val replies = mutableListOf<ReplyRecord>()
        val source = ThreadReplySource(101, account) { _, cmd, raw ->
            val req = ProtoFields(raw).child(1)
            if (cmd == 302001) {
                assertEquals(1L, req.number(8))
                val pn = req.number(18).toInt()
                message(2 to message(
                    8 to message(1 to 101, 3 to "原帖"),
                    3 to message(3 to pn, 5 to 2),
                    6 to if (pn == 1) first else direct,
                    6 to if (pn == 1) other else parent
                ))
            } else {
                assertEquals(302002, cmd)
                assertEquals(34L, req.number(2))
                val pn = req.number(4).toInt()
                message(2 to message(
                    5 to message(1 to 101), 3 to message(1 to 34),
                    1 to message(3 to pn, 5 to 2),
                    4 to child(51), 4 to child(51 + pn)
                ))
            }
        }
        repeat(4) { step ->
            val page = source.next()
            assertEquals(step < 3, page.hasMore)
            replies.addAll(page.rows)
        }
        assertEquals(listOf("33", "51", "52", "53"), replies.map { it.pid })
        assertEquals("子回复", replies.last().content)
        assertEquals("com.baidu.tieba://unidispatch/pb?tid=101&kz=101&pid=34&cid=53",
            Reports.buildTiebaAppDeepLink(replies.last()))
        assertFalse(source.incomplete)
    }

    @Test fun hiddenRepliesDifferFromAnEmptyPageAndDoNotHidePublicThreads() {
        val hiddenData = message(2 to message(2 to 1, 6 to 3))
        val hidden = TiebaClient.parseUserPostPage(hiddenData, account, PostKind.REPLIES)
        assertTrue(hidden.listHidden)
        assertFalse(hidden.hasMore)
        assertTrue(hidden.rows.isEmpty())
        val empty = page(kind = PostKind.REPLIES)
        assertFalse(empty.listHidden)
        assertTrue(empty.rows.isEmpty())
        val visibleData = message(2 to message(6 to 3, 1 to thread))
        val visible = TiebaClient.parseUserPostPage(visibleData, account, PostKind.THREADS)
        assertFalse(visible.listHidden)
        assertEquals(1, visible.rows.size)
    }

    @Test(expected = IOException::class)
    fun mismatchedThreadCannotSupplyResults() {
        kotlinx.coroutines.runBlocking {
            ThreadReplySource(101, account) { _, _, _ ->
                message(2 to message(8 to message(1 to 102)))
            }.next()
        }
    }

    @Test fun defaultThreadPageRequestUnchanged() {
        val req = ProtoFields(ProtoFields.threadPageRequest(101)).child(1)
        assertEquals(0L, req.number(8))
        assertEquals(0L, req.number(9))
    }

    @Test(expected = IOException::class)
    fun hiddenFeedCannotBeReportedAsEmptySuccess() {
        val error = message(1 to message(1 to 1, 2 to "未公开"))
        TiebaClient.parseUserPostPage(error, account, PostKind.THREADS)
    }
}
