package com.tiebatoolbox.android.desk.core

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.net.URI
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

enum class PostKind(val label: String) {
    REPLIES("回复"), THREADS("主题帖"), IN_THREAD("帖内回复")
}

data class ReplyRecord(
    val pid: String,
    val type: String,
    val time: String,
    val author: String,
    val forum: String,
    val title: String,
    val content: String,
    val url: String,
    val level: String,
    val levelSource: String,
    val observedAt: String
) {
    val isThread: Boolean get() = type == PostKind.THREADS.label
    val recordKey: String get() = if (isThread) "thread:$url" else "reply:$pid"

    val gradeInt: Int?
        get() = level.toIntOrNull()?.takeIf { it > 0 }

    val hasGrade: Boolean
        get() = gradeInt != null

    val displayForum: String
        get() = forum.trim().ifEmpty { Reports.MISSING_FORUM_LABEL }
}

enum class ForumSortMode(val label: String, val shortLabel: String) {
    BY_LEVEL("按吧等级排序", "按吧等级"),
    BY_COUNT("按发言数排序", "按发言数")
}

data class ForumGroup(
    val name: String,
    val replies: List<ReplyRecord>,
    val gradedCount: Int,
    val maxLevel: Int = 0,
    val levelsText: String,
    val latestTime: String
) {
    val missingCount: Int get() = replies.size - gradedCount
    val displayName: String get() = name.ifEmpty { Reports.MISSING_FORUM_LABEL }
}

object Reports {
    const val MISSING_FORUM_LABEL = "（吧名缺失）"
    private val BEIJING_OFFSET = ZoneOffset.ofHours(8)
    private val TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun nowBeijing(): String = Instant.now().atOffset(BEIJING_OFFSET).format(TIME_FMT)

    fun formatEpochBeijing(seconds: Long): String {
        if (seconds <= 0L) return ""
        return Instant.ofEpochSecond(seconds).atOffset(BEIJING_OFFSET).format(TIME_FMT)
    }

    fun groups(records: List<ReplyRecord>, sortMode: ForumSortMode = ForumSortMode.BY_LEVEL): List<ForumGroup> {
        val mapped = records
            .groupBy { it.forum.trim() }
            .map { (forumName, list) ->
                val sorted = list.sortedWith(
                    compareByDescending<ReplyRecord> { it.time }.thenBy { it.pid }
                )
                val grades = sorted.mapNotNull { it.gradeInt }.distinct().sorted()
                ForumGroup(
                    name = forumName,
                    replies = sorted,
                    gradedCount = sorted.count { it.hasGrade },
                    maxLevel = grades.lastOrNull() ?: 0,
                    levelsText = grades.joinToString("、"),
                    latestTime = sorted.maxOfOrNull { it.time } ?: ""
                )
            }
        return when (sortMode) {
            ForumSortMode.BY_COUNT -> mapped.sortedWith(
                compareByDescending<ForumGroup> { it.replies.size }
                    .thenByDescending { it.maxLevel }
                    .thenByDescending { it.latestTime }
                    .thenBy { it.name }
            )
            ForumSortMode.BY_LEVEL -> mapped.sortedWith(
                compareByDescending<ForumGroup> { it.maxLevel }
                    .thenByDescending { it.replies.size }
                    .thenByDescending { it.latestTime }
                    .thenBy { it.name }
            )
        }
    }

    fun isPublicTiebaLink(url: String): Boolean {
        return extractThreadId(url) > 0L
    }

    fun extractThreadId(url: String): Long {
        return try {
            val u = URI(url)
            if (u.scheme == "https" &&
                u.host == "tieba.baidu.com" &&
                u.port == -1 &&
                u.userInfo == null &&
                u.path != null &&
                u.path.startsWith("/p/")
            ) {
                u.path.substring(3).toLongOrNull()?.takeIf { it > 0L } ?: 0L
            } else {
                0L
            }
        } catch (_: Exception) {
            0L
        }
    }

    fun cleanThreadUrl(url: String): String? {
        val tid = extractThreadId(url)
        return if (tid > 0L) "https://tieba.baidu.com/p/$tid" else null
    }

    fun buildTiebaAppDeepLink(reply: ReplyRecord): String? {
        val tid = extractThreadId(reply.url)
        if (tid <= 0L) return null
        if (reply.isThread) return "com.baidu.tieba://unidispatch/pb?tid=$tid&kz=$tid"
        val query = try { URI(reply.url).rawQuery ?: "" } catch (_: Exception) { "" }
        val params = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            if (idx > 0) params[pair.substring(0, idx)] = pair.substring(idx + 1)
        }
        val pidParam = params["pid"]?.toLongOrNull()?.takeIf { it > 0L } ?: 0L
        val cidParam = params["cid"]?.toLongOrNull()?.takeIf { it > 0L } ?: 0L
        val replyPid = reply.pid.toLongOrNull()?.takeIf { it > 0L } ?: 0L
        val nested = reply.type == "楼中楼" || cidParam > 0L

        return when {
            !nested -> {
                val targetPid = if (pidParam > 0L) pidParam else replyPid
                if (targetPid > 0L) {
                    "com.baidu.tieba://unidispatch/pb?tid=$tid&kz=$tid&pid=$targetPid"
                } else {
                    "com.baidu.tieba://unidispatch/pb?tid=$tid&kz=$tid"
                }
            }
            pidParam > 0L && cidParam > 0L && pidParam != cidParam ->
                "com.baidu.tieba://unidispatch/pb?tid=$tid&kz=$tid&pid=$pidParam&cid=$cidParam"
            else ->
                "com.baidu.tieba://unidispatch/pb?tid=$tid&kz=$tid"
        }
    }

    fun escapeCsvField(raw: String?): String {
        var s = raw ?: ""
        val trimmed = s.trimStart()
        if (trimmed.isNotEmpty() && "=+-@".indexOf(trimmed[0]) >= 0) {
            s = "'$s"
        }
        return "\"" + s.replace("\"", "\"\"") + "\""
    }

    fun unescapeCsvField(raw: String?): String {
        val s = raw ?: ""
        if (s.isNotEmpty() && s[0] == '\'') {
            val rest = s.substring(1).trimStart()
            if (rest.isNotEmpty() && "=+-@".indexOf(rest[0]) >= 0) {
                return s.substring(1)
            }
        }
        return s
    }

    fun csvLine(values: List<String>): String = values.joinToString(",") { escapeCsvField(it) }

    fun writeDetailCsv(records: List<ReplyRecord>, output: OutputStream, includeLevel: Boolean = true) {
        output.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
        val writer = BufferedWriter(OutputStreamWriter(output, Charsets.UTF_8))
        val hasThreads = records.any { it.isThread }
        val headers = ArrayList<String>().apply {
            add(if (hasThreads) "发言ID" else "回复ID")
            add("类型")
            add(if (includeLevel) "发言时间（北京时间）" else "时间（北京时间）")
            add("作者")
            add("贴吧")
            add("帖子标题")
            add(if (hasThreads) "发言内容" else "回复内容")
            add("原帖链接")
            if (includeLevel) {
                add(if (hasThreads) "公开作者等级" else "公开回复中的作者等级")
                add("等级来源或缺失原因")
                add("采集时间（北京时间）")
            }
        }
        writer.write(csvLine(headers))
        writer.write("\r\n")
        for (r in records) {
            val cols = ArrayList<String>().apply {
                add(r.pid)
                add(r.type)
                add(r.time)
                add(r.author)
                add(r.forum)
                add(r.title)
                add(r.content)
                add(r.url)
                if (includeLevel) {
                    add(r.level)
                    add(r.levelSource)
                    add(r.observedAt)
                }
            }
            writer.write(csvLine(cols))
            writer.write("\r\n")
        }
        writer.flush()
    }

    fun readCsv(input: InputStream): List<ReplyRecord> {
        val rawText = BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readText()
            .removePrefix("\uFEFF")
        val rows = parseCsvRows(rawText)
        if (rows.isEmpty()) throw IOException("文件没有表头。")
        val header = rows[0]
        val grouped = header.contains("发言内容") && header.contains("发言涉及的吧")
        if (!header.contains("发言内容") && !header.contains("回复内容")) {
            throw IOException("请打开含有发言正文的明细或按吧统计 CSV。")
        }
        val keys = listOf(
            if (header.contains("发言ID")) "发言ID" else "回复ID",
            "类型",
            if (header.contains("发言时间（北京时间）")) "发言时间（北京时间）" else "时间（北京时间）",
            "作者",
            if (grouped) "发言涉及的吧" else "贴吧",
            "帖子标题",
            if (header.contains("发言内容")) "发言内容" else "回复内容",
            "原帖链接",
            if (header.contains("公开作者等级")) "公开作者等级" else "公开回复中的作者等级",
            if (grouped) "等级说明" else "等级来源或缺失原因",
            "采集时间（北京时间）"
        )
        val idx = keys.map { header.indexOf(it) }
        if (listOf(0, 2, 4, 6, 7).any { idx[it] < 0 }) {
            throw IOException("明细缺少发言 ID、吧名、正文、发言时间或原帖链接。")
        }
        val seen = HashSet<String>()
        val result = ArrayList<ReplyRecord>()
        for (rowIndex in 1 until rows.size) {
            val fields = rows[rowIndex]
            if (fields.size == 1 && fields[0].isEmpty()) continue
            if (fields.size != header.size) throw IOException("CSV 第 ${rowIndex + 1} 行列数与表头不一致。")
            fun get(col: Int): String {
                val i = idx[col]
                return if (i < 0) "" else unescapeCsvField(fields[i])
            }
            val pid = get(0)
            if (pid.isBlank()) throw IOException("存在缺少发言 ID 的记录。")
            val key = if (get(1) == PostKind.THREADS.label) "thread:${get(7)}" else "reply:$pid"
            if (!seen.add(key)) continue
            var forumName = get(4)
            if (grouped && forumName == MISSING_FORUM_LABEL) forumName = ""
            result.add(
                ReplyRecord(
                    pid = pid,
                    type = get(1).ifEmpty { "楼层回复" },
                    time = get(2),
                    author = get(3),
                    forum = forumName,
                    title = get(5),
                    content = get(6),
                    url = get(7),
                    level = get(8),
                    levelSource = get(9),
                    observedAt = get(10)
                )
            )
        }
        return result
    }

    internal fun parseCsvRows(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var currentRow = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        val n = text.length
        while (i < n) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < n && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                    }
                    '\r' -> {
                        if (i + 1 < n && text[i + 1] == '\n') i++
                        currentRow.add(field.toString())
                        field.setLength(0)
                        rows.add(currentRow)
                        currentRow = ArrayList()
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        rows.add(currentRow)
                        currentRow = ArrayList()
                    }
                    else -> field.append(ch)
                }
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            rows.add(currentRow)
        }
        return rows
    }
}
