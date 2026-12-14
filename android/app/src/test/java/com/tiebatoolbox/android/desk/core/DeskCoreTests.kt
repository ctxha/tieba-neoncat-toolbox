package com.tiebatoolbox.android.desk.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

class CoreTests {
    @Test
    fun protoFieldsEncodesAndDecodesRequests() {
        val req = ProtoFields.userPostRequest(6342494698L, 2, 50)
        val parsed = ProtoFields(req).child(1)
        assertEquals(6342494698L, parsed.number(1))
        assertEquals(50L, parsed.number(2))
        assertEquals(1L, parsed.number(5))
        assertEquals(2L, parsed.number(26))
        assertEquals("8", parsed.child(27).text(2))

        val prof = ProtoFields(ProtoFields.profileRequest("tb.1.abc")).child(1)
        assertEquals("tb.1.abc", prof.text(16))

        val floor = ProtoFields(ProtoFields.floorRequest(12345L, 67890L, true)).child(1)
        assertEquals(12345L, floor.number(1))
        assertEquals(67890L, floor.number(3))

        val tuid = ProtoFields(ProtoFields.tiebaUidRequest("3852603603")).child(1)
        assertEquals("3852603603", tuid.text(2))
        assertEquals(2L, tuid.child(1).number(1))
    }

    @Test
    fun parseTargetHandlesUrlsPortraitsTiebaUidAndUsernames() {
        assertEquals("id" to "tb.1.abc", TiebaClient.parseTarget("https://tieba.baidu.com/home/main?id=tb.1.abc"))
        assertEquals("id" to "tb.1.abc", TiebaClient.parseTarget("tb.1.abc"))
        assertEquals("un" to "贴吧小管家", TiebaClient.parseTarget("贴吧小管家"))
        assertEquals("tieba_uid" to "3852603603", TiebaClient.parseTarget("3852603603"))
        assertEquals("tieba_uid" to "3852603603", TiebaClient.parseTarget("贴吧ID：3852603603"))
        assertEquals("tieba_uid" to "3852603603", TiebaClient.parseTarget("ID: 3852603603"))
        assertEquals("tieba_uid" to "3852603603", TiebaClient.parseTarget("tieba_uid=3852603603"))
        assertEquals("un" to "idv9th", TiebaClient.parseTarget("idv9th"))
        assertEquals("un" to "id123456", TiebaClient.parseTarget("id123456"))

        // Explicit separated channels
        assertEquals("3852603603", TiebaClient.extractTiebaIdDigits("Lv.12 贴吧ID：3852603603 (点击复制)"))
        assertEquals("3852603603", TiebaClient.extractTiebaIdDigits("3852 6036 03"))
        assertEquals("3852603603", TiebaClient.extractTiebaIdDigits("关注88 粉丝12 3852603603"))
        assertEquals(
            "tieba_uid_strict" to "3852603603",
            TiebaClient.parseTarget("贴吧ID：3852603603 点击复制", SearchChannel.TIEBA_ID)
        )
        assertEquals(
            "id" to "tb.1.abc",
            TiebaClient.parseTarget("分享主页 https://tieba.baidu.com/home/main?id=tb.1.abc 看看", SearchChannel.HOME_LINK)
        )
        assertEquals(
            "id" to "tb.1.abc",
            TiebaClient.parseTarget("portrait是 tb.1.abc 哈", SearchChannel.HOME_LINK)
        )
        assertEquals(
            "un" to "12345678",
            TiebaClient.parseTarget("12345678", SearchChannel.USERNAME)
        )
    }

    @Test
    fun csvRoundTripPreservesFormulaProtectedFieldsAndMultiline() {
        val records = listOf(
            ReplyRecord("101", "楼中楼", "2026-12-05 10:00:00", "@用户A", " +测试吧 ", "标题", "@张三\n+1 \"引号\"", "https://tieba.baidu.com/p/12345?pid=101#101", "9", "测试", "2026-12-05 11:00:00"),
            ReplyRecord("102", "楼层回复", "2026-12-05 10:01:00", "'普通用户", "", "标题2", "=1+1", "https://tieba.baidu.com/p/12345?pid=102#102", "", "缺失", "2026-12-05 11:00:00")
        )
        val out = ByteArrayOutputStream()
        Reports.writeDetailCsv(records, out, includeLevel = true)
        val rawCsv = String(out.toByteArray(), Charsets.UTF_8)
        assertTrue(rawCsv.contains("'@用户A"))
        assertTrue(rawCsv.contains("'=1+1"))

        val readBack = Reports.readCsv(ByteArrayInputStream(out.toByteArray()))
        assertEquals(2, readBack.size)
        assertEquals("@用户A", readBack[0].author)
        assertEquals("@张三\n+1 \"引号\"", readBack[0].content)
        assertEquals("'普通用户", readBack[1].author)
        assertEquals("=1+1", readBack[1].content)
        assertEquals(2, Reports.groups(readBack).size)
    }

    @Test
    fun forumGroupsSortByMaxLevelDescendingThenReplyCount() {
        val records = listOf(
            ReplyRecord("1", "楼层回复", "2026-12-01 10:00:00", "作者", "无等级多贴吧", "t", "c", "https://tieba.baidu.com/p/1?pid=1#1", "", "缺失", "2026-12-01 11:00:00"),
            ReplyRecord("2", "楼层回复", "2026-12-02 10:00:00", "作者", "无等级多贴吧", "t", "c", "https://tieba.baidu.com/p/1?pid=2#2", "", "缺失", "2026-12-02 11:00:00"),
            ReplyRecord("3", "楼层回复", "2026-12-03 10:00:00", "作者", "无等级多贴吧", "t", "c", "https://tieba.baidu.com/p/1?pid=3#3", "", "缺失", "2026-12-03 11:00:00"),
            ReplyRecord("4", "楼层回复", "2026-12-01 10:00:00", "作者", "九级贴吧B", "t", "c", "https://tieba.baidu.com/p/2?pid=4#4", "9", "ok", "2026-12-01 11:00:00"),
            ReplyRecord("5", "楼层回复", "2026-12-02 10:00:00", "作者", "九级贴吧A", "t", "c", "https://tieba.baidu.com/p/3?pid=5#5", "9", "ok", "2026-12-02 11:00:00"),
            ReplyRecord("6", "楼层回复", "2026-12-03 10:00:00", "作者", "九级贴吧A", "t", "c", "https://tieba.baidu.com/p/3?pid=6#6", "8", "ok", "2026-12-03 11:00:00"),
            ReplyRecord("7", "楼层回复", "2026-12-01 10:00:00", "作者", "十四级贴吧", "t", "c", "https://tieba.baidu.com/p/4?pid=7#7", "14", "ok", "2026-12-01 11:00:00"),
            ReplyRecord("8", "楼层回复", "2026-12-04 10:00:00", "作者", "无等级单贴吧", "t", "c", "https://tieba.baidu.com/p/5?pid=8#8", "", "缺失", "2026-12-04 11:00:00")
        )
        val groups = Reports.groups(records, ForumSortMode.BY_LEVEL)
        assertEquals(
            listOf("十四级贴吧", "九级贴吧A", "九级贴吧B", "无等级多贴吧", "无等级单贴吧"),
            groups.map { it.name }
        )
        assertEquals(14, groups[0].maxLevel)
        assertEquals(9, groups[1].maxLevel)
        assertEquals(0, groups[3].maxLevel)

        val byCount = Reports.groups(records, ForumSortMode.BY_COUNT)
        assertEquals(
            listOf("无等级多贴吧", "九级贴吧A", "十四级贴吧", "九级贴吧B", "无等级单贴吧"),
            byCount.map { it.name }
        )
    }

    @Test
    fun publicLinkWhitelistAndDeepLinkBuildersWork() {
        assertTrue(Reports.isPublicTiebaLink("https://tieba.baidu.com/p/9982228354?pid=123&cid=0#123"))
        assertFalse(Reports.isPublicTiebaLink("http://tieba.baidu.com/p/9982228354"))
        assertFalse(Reports.isPublicTiebaLink("https://evil.example/p/9982228354"))
        assertFalse(Reports.isPublicTiebaLink("javascript:alert(1)"))

        assertEquals(
            "https://tieba.baidu.com/p/9982228354",
            Reports.cleanThreadUrl("https://tieba.baidu.com/p/9982228354?pid=152548746931&cid=0#152548746931")
        )
        val floorReply = ReplyRecord(
            "152548746931", "楼层回复", "2026-12-05 10:00:00", "贴吧小管家", "小草", "标题", "正文",
            "https://tieba.baidu.com/p/9982228354?pid=152548746931&cid=0#152548746931", "11", "ok", "2026-12-05 11:00:00"
        )
        assertEquals(
            "com.baidu.tieba://unidispatch/pb?tid=9982228354&kz=9982228354&pid=152548746931",
            Reports.buildTiebaAppDeepLink(floorReply)
        )
        val subReplyKnownParent = floorReply.copy(
            pid = "222", type = "楼中楼",
            url = "https://tieba.baidu.com/p/9982228354?pid=111&cid=222#222"
        )
        assertEquals(
            "com.baidu.tieba://unidispatch/pb?tid=9982228354&kz=9982228354&pid=111&cid=222",
            Reports.buildTiebaAppDeepLink(subReplyKnownParent)
        )
        val subReplyUnknownParent = floorReply.copy(
            pid = "222", type = "楼中楼",
            url = "https://tieba.baidu.com/p/9982228354?pid=222&cid=222#222"
        )
        assertEquals(
            "com.baidu.tieba://unidispatch/pb?tid=9982228354&kz=9982228354",
            Reports.buildTiebaAppDeepLink(subReplyUnknownParent)
        )
    }

    @Test
    fun workbookReportProducesValidXlsxZip() {
        val template = File("src/main/assets/desk-template.xlsx")
        assertTrue("Template must exist", template.exists())
        val records = listOf(
            ReplyRecord("101", "楼层回复", "2026-12-05 10:00:00", "作者1", "多贴低级吧", "标题1", "测试正文1", "https://tieba.baidu.com/p/9982228354?pid=101#101", "4", "公开原帖作者等级", "2026-12-05 11:00:00"),
            ReplyRecord("102", "楼层回复", "2026-12-05 10:01:00", "作者1", "多贴低级吧", "标题2", "测试正文2", "https://tieba.baidu.com/p/9982228354?pid=102#102", "4", "公开原帖作者等级", "2026-12-05 11:00:00"),
            ReplyRecord("103", "楼层回复", "2026-12-05 10:02:00", "作者1", "高级单贴吧", "标题3", "测试正文3", "https://tieba.baidu.com/p/9982228354?pid=103#103", "13", "公开原帖作者等级", "2026-12-05 11:00:00")
        )
        fun readSheet1(mode: ForumSortMode): Pair<Set<String>, String> {
            val out = ByteArrayOutputStream()
            template.inputStream().use { WorkbookReport.save(it, records, out, mode) }
            val names = HashSet<String>()
            var sheet1 = ""
            ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    names.add(e.name)
                    if (e.name == "xl/worksheets/sheet1.xml") {
                        sheet1 = String(zis.readBytes(), Charsets.UTF_8)
                    }
                    zis.closeEntry()
                }
            }
            return names to sheet1
        }
        val (names, byLevelXml) = readSheet1(ForumSortMode.BY_LEVEL)
        assertTrue(names.contains("xl/worksheets/sheet1.xml"))
        assertTrue(names.contains("xl/worksheets/sheet2.xml"))
        assertTrue(names.contains("xl/worksheets/_rels/sheet2.xml.rels"))
        assertTrue(byLevelXml.indexOf("高级单贴吧") < byLevelXml.indexOf("多贴低级吧"))

        val (_, byCountXml) = readSheet1(ForumSortMode.BY_COUNT)
        assertTrue(byCountXml.indexOf("多贴低级吧") < byCountXml.indexOf("高级单贴吧"))
    }

    @Test
    fun livePublicThreadsAndAvatarWhenEnabled() {
        if (System.getenv("TIEBA_LIVE_TEST") != "1") return
        runBlocking {
            val account = TiebaClient.resolveAccount("贴吧活动", SearchChannel.USERNAME)
            val threads = TiebaClient.fetchUserPostPage(account, 1, kind = PostKind.THREADS).rows
            val more = TiebaClient.fetchUserPostPage(account, 2, kind = PostKind.THREADS).rows
            assertTrue("expected another page", more.any { row -> threads.none { it.url == row.url } })
            assertTrue("missing public threads", threads.isNotEmpty())
            assertTrue(threads.all { it.isThread && it.url == Reports.cleanThreadUrl(it.url) })
            assertTrue(threads.any { it.title.isNotBlank() })
            assertTrue(threads.any { it.content.isNotBlank() })
            assertTrue(account.displayName.isNotBlank())
            val bytes = TiebaClient.fetchAvatar(account)
            assertTrue("expected avatar image", bytes != null && bytes.size > 64)
        }
    }

    @Test
    fun liveResolveAndFetchWorksWhenEnabled() {
        if (System.getenv("TIEBA_LIVE_TEST") != "1") return
        runBlocking {
            val acc = TiebaClient.resolveAccount("贴吧小管家")
            assertTrue("uid must be > 0", acc.uid > 0L)
            assertTrue("portrait must start with tb.", acc.portrait.startsWith("tb."))
            val byUid = TiebaClient.resolveAccount("3852603603")
            assertEquals("tieba_uid must resolve same uid", acc.uid, byUid.uid)
            assertEquals("tieba_uid must resolve same portrait", acc.portrait, byUid.portrait)
            val byPrefix = TiebaClient.resolveAccount("贴吧ID：3852603603")
            assertEquals("prefixed tieba_uid must resolve same uid", acc.uid, byPrefix.uid)
            val page1 = TiebaClient.fetchUserPostPage(byUid, 1, 20)
            assertTrue("page1 must have replies", page1.rows.isNotEmpty())
            val graded = PublicGrades(3).fill(page1.rows.take(5), byUid.portrait)
            println("LIVE ANDROID CORE OK: uid=${byUid.uid}, rows=${page1.rows.size}, graded=${graded.count { it.hasGrade }}/${graded.size}")
            assertTrue("at least one grade verified", graded.any { it.hasGrade })
        }
    }
}
