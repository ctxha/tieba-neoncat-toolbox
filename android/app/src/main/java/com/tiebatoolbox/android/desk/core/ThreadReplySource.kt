package com.tiebatoolbox.android.desk.core

import java.io.IOException

/** One user-selected public thread. Read all previews before expanding truncated floors. */
internal class ThreadReplySource(
    private val tid: Long,
    private val account: ResolvedAccount,
    private val request: suspend (String, Int, ByteArray) -> ByteArray = { path, cmd, bytes ->
        TiebaClient.postProto(path, cmd, bytes)
    }
) {
    private var page = 1
    private var pages = 1
    private var floorPage = 1
    private val pending = linkedMapOf<Long, Long>()
    private val floorIds = HashSet<Long>()
    private val seen = HashSet<Long>()
    private var forum = ""
    private var title = ""
    private var lastPageIds = emptyList<Long>()
    var incomplete = false
        private set

    val progress: String get() = if (page <= pages) "原帖第 $page 页"
        else "展开楼中楼 · 剩 ${pending.size} 层 · 第 $floorPage 页"

    suspend fun next(): PageBatch {
        val rows = ArrayList<ReplyRecord>()
        if (page <= pages) {
            val raw = request("/c/f/pb/page", 302001, ProtoFields.threadPageRequest(tid, page, includeComments = true))
            val data = checkedData(raw)
            if (data.child(8).number(1) != tid) throw IOException("未能核对原帖编号")
            val items = data.children(6)
            pages = checkPage(data.child(3), page, items)
            if (page == 1) {
                forum = data.child(2).text(2)
                title = data.child(8).text(3)
            }
            for (post in items) {
                val parent = post.number(1)
                if (parent <= 0) continue
                if (post.number(3) > 1) addIfAuthor(post, null, rows)
                val preview = post.child(15).children(2)
                for (comment in preview) addIfAuthor(comment, parent, rows)
                if (post.number(13) > preview.size) pending[parent] = post.number(13)
            }
            page++
        } else {
            val parent = pending.keys.first()
            val raw = request("/c/f/pb/floor", 302002, ProtoFields.floorRequest(tid, parent, false, floorPage))
            val data = checkedData(raw)
            if (data.child(5).number(1) != tid || data.child(3).number(1) != parent) {
                throw IOException("楼中楼与原帖不匹配")
            }
            val items = data.children(4)
            val count = checkPage(data.child(1), floorPage, items)
            for (comment in items) {
                if (comment.number(1) > 0) floorIds.add(comment.number(1))
                addIfAuthor(comment, parent, rows)
            }
            if (floorPage >= count) {
                if (floorIds.size < pending.getValue(parent)) incomplete = true
                pending.remove(parent)
                floorPage = 1
                floorIds.clear()
            } else floorPage++
        }
        return PageBatch(page <= pages || pending.isNotEmpty(), rows, emptyList())
    }

    private fun checkedData(raw: ByteArray): ProtoFields {
        val root = ProtoFields(raw)
        val code = root.child(1).number(1)
        if (code != 0L) throw IOException("原帖暂时无法读取（贴吧返回 $code）")
        return root.child(2)
    }

    private fun checkPage(info: ProtoFields, expected: Int, items: List<ProtoFields>): Int {
        val current = info.number(3)
        val total = info.number(5)
        val ids = items.map { it.number(1) }.sorted()
        if (current != expected.toLong() || total !in current..Int.MAX_VALUE.toLong() ||
            (expected > 1 && ids == lastPageIds) || (ids.isEmpty() && current < total)) {
            throw IOException("原帖分页异常，已保留查到的回复")
        }
        lastPageIds = ids
        return total.toInt()
    }

    private fun addIfAuthor(item: ProtoFields, parent: Long?, rows: MutableList<ReplyRecord>) {
        val nested = parent != null
        val uid = item.number(if (nested) 4 else 19)
        val author = item.child(if (nested) 7 else 23)
        val embedded = author.number(2)
        if (uid != account.uid && embedded != account.uid) return
        if (uid != 0L && embedded != 0L && uid != embedded) return
        val pid = item.number(1)
        if (pid <= 0L || !seen.add(pid)) return
        val content = TiebaClient.formatContent(item.children(if (nested) 2 else 5), richText = true)
        rows.add(ReplyRecord(
            pid = pid.toString(),
            type = if (nested) "楼中楼" else "楼层回复",
            time = Reports.formatEpochBeijing(item.number(if (nested) 3 else 4)),
            author = account.displayName,
            forum = forum,
            title = title,
            content = content,
            url = "https://tieba.baidu.com/p/$tid?pid=${parent ?: pid}&cid=${if (nested) pid else 0L}#$pid",
            level = "",
            levelSource = "来自指定原帖",
            observedAt = Reports.nowBeijing()
        ))
    }
}
