package com.tiebatoolbox.android.desk.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream
import kotlin.coroutines.coroutineContext

enum class SearchChannel(val label: String) {
    TIEBA_ID("贴吧 ID"),
    HOME_LINK("主页链接"),
    USERNAME("用户名")
}

data class ResolvedAccount(
    val uid: Long,
    val portrait: String,
    val displayName: String,
    val tiebaId: String = ""
) {
    val avatarUrl: String?
        get() = portrait.takeIf { it.matches(Regex("""tb\.[A-Za-z0-9._-]{1,180}""")) }
            ?.let { "https://himg.bdimg.com/sys/portrait/item/$it" }
}

data class PageBatch(
    val hasMore: Boolean,
    val rows: List<ReplyRecord>,
    val pageKeys: List<String>,
    val listHidden: Boolean = false
)

object TiebaClient {
    private const val WEB_SITE = "https://tieba.baidu.com"
    private const val APP_SITE = "https://tiebac.baidu.com"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val BOUNDARY = "-*endfield-"
    private val TIEBA_UID_PREFIX_REGEX =
        Regex("^(?:(?:贴吧\\s*id|tieba_?u?id)\\s*[:：=]?\\s*|id\\s*[:：=\\s]\\s*)(\\d{4,15})$", RegexOption.IGNORE_CASE)
    private val PURE_DIGITS_REGEX = Regex("^\\d{4,15}$")
    private val DIGITS_AND_SPACES_REGEX = Regex("^[\\d\\s\\-]+$")
    private val LABELED_TIEBA_ID_REGEX =
        Regex("(?:贴吧\\s*id|tieba_?u?id|\\bid)\\s*[:：=#]?\\s*([0-9][0-9\\s\\-]{3,22})", RegexOption.IGNORE_CASE)
    private val DIGIT_RUNS_REGEX = Regex("\\d+")
    private val NON_DIGITS_REGEX = Regex("\\D+")
    private val EMBEDDED_HOME_URL_REGEX =
        Regex("(?:https?://)?tieba\\.baidu\\.com/home/main[^\\s\"'<>，。；、]*", RegexOption.IGNORE_CASE)
    private val EMBEDDED_PORTRAIT_REGEX = Regex("tb\\.1\\.[A-Za-z0-9._-]+")

    const val TIEBA_ID_MAX_CHARS = 50

    fun extractTiebaIdDigits(input: String): String {
        val trimmed = input.trim().take(TIEBA_ID_MAX_CHARS)
        if (trimmed.isEmpty()) return ""
        if (DIGITS_AND_SPACES_REGEX.matches(trimmed)) {
            val joined = NON_DIGITS_REGEX.replace(trimmed, "")
            if (joined.length in 4..15) return joined
        }
        val labeled = LABELED_TIEBA_ID_REGEX.find(trimmed)
        if (labeled != null) {
            val d = NON_DIGITS_REGEX.replace(labeled.groupValues[1], "")
            if (d.length in 4..15) return d
        }
        var best = ""
        for (m in DIGIT_RUNS_REGEX.findAll(trimmed)) {
            val run = m.value
            if (run.length in 4..15 && run.length > best.length) {
                best = run
            }
        }
        if (best.isNotEmpty()) return best
        val allDigits = NON_DIGITS_REGEX.replace(trimmed, "")
        if (allDigits.length in 4..15) return allDigits
        return ""
    }

    fun parseTarget(input: String, channel: SearchChannel): Pair<String, String> {
        val raw = input.trim()
        return when (channel) {
            SearchChannel.TIEBA_ID -> {
                val digits = extractTiebaIdDigits(raw)
                if (digits.isEmpty()) {
                    throw IllegalArgumentException("未能从输入内容中提取到有效的数字贴吧 ID（4～15 位数字）。")
                }
                "tieba_uid_strict" to digits
            }
            SearchChannel.USERNAME -> {
                if (raw.isBlank() || raw.length > 250 || raw.any { it.isISOControl() }) {
                    throw IllegalArgumentException("请输入有效的百度用户名。")
                }
                "un" to raw
            }
            SearchChannel.HOME_LINK -> {
                if (raw.isBlank()) {
                    throw IllegalArgumentException("请粘贴贴吧个人主页链接或 tb. 开头 portrait。")
                }
                val urlMatch = EMBEDDED_HOME_URL_REGEX.find(raw)
                if (urlMatch != null) {
                    val found = urlMatch.value
                    parseTarget(if (found.contains("://")) found else "https://$found")
                } else {
                    val pMatch = EMBEDDED_PORTRAIT_REGEX.find(raw)
                    if (pMatch != null) {
                        "id" to cleanPortrait(pMatch.value)
                    } else {
                        throw IllegalArgumentException("未识别到贴吧个人主页链接（tieba.baidu.com/home/main...）或 tb. 开头 portrait。")
                    }
                }
            }
        }
    }

    fun parseTarget(input: String): Pair<String, String> {
        var value = input.trim()
        var key = "un"
        if (value.startsWith("tieba.baidu.com/", ignoreCase = true)) {
            value = "https://$value"
        }
        if (value.contains("://")) {
            val uri = try {
                URI(value)
            } catch (_: Exception) {
                throw IllegalArgumentException("请粘贴贴吧网页版个人主页链接，或输入贴吧 ID、百度用户名。")
            }
            val host = uri.host ?: ""
            val path = (uri.path ?: "").trimEnd('/')
            if (host != "tieba.baidu.com" || (uri.scheme != "https" && uri.scheme != "http") || path != "/home/main") {
                throw IllegalArgumentException("请粘贴贴吧网页版个人主页链接，或输入贴吧 ID、百度用户名。")
            }
            val queryParams = parseQuery(uri.rawQuery ?: "")
            val idVal = queryParams["id"]
            if (!idVal.isNullOrBlank()) {
                key = "id"
                value = idVal
            } else {
                key = "un"
                value = queryParams["un"] ?: ""
            }
        } else if (value.startsWith("tb.")) {
            key = "id"
        } else {
            val prefixed = TIEBA_UID_PREFIX_REGEX.matchEntire(value)
            if (prefixed != null) {
                key = "tieba_uid"
                value = prefixed.groupValues[1]
            } else if (PURE_DIGITS_REGEX.matches(value)) {
                key = "tieba_uid"
            }
        }
        if (value.isBlank() || value.length > 250 || value.any { it.isISOControl() }) {
            throw IllegalArgumentException("请输入个人主页链接、贴吧 ID 或百度用户名。")
        }
        return key to value
    }

    private fun parseQuery(rawQuery: String): Map<String, String> {
        if (rawQuery.isBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            val k = if (idx >= 0) pair.substring(0, idx) else pair
            val v = if (idx >= 0) pair.substring(idx + 1) else ""
            map[URLDecoder.decode(k, "UTF-8")] = URLDecoder.decode(v, "UTF-8")
        }
        return map
    }

    private fun cleanPortrait(raw: String): String {
        val cleaned = raw.trim().substringBefore('?')
        return if (cleaned.startsWith("tb.")) cleaned else ""
    }

    private fun JSONObject.safeString(key: String): String {
        if (isNull(key)) return ""
        val v = optString(key, "")
        return if (v == "null") "" else v
    }

    private fun readStreamBytes(stream: InputStream, encoding: String?): ByteArray {
        val wrapped = when {
            encoding.equals("gzip", ignoreCase = true) -> GZIPInputStream(stream)
            encoding.equals("deflate", ignoreCase = true) -> InflaterInputStream(stream)
            else -> stream
        }
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        wrapped.use { s ->
            while (true) {
                val r = s.read(buf)
                if (r < 0) break
                out.write(buf, 0, r)
                if (out.size() > 8 * 1024 * 1024) throw IOException("响应体积超出限制。")
            }
        }
        return out.toByteArray()
    }

    private suspend fun getJson(url: String): JSONObject = withContext(Dispatchers.IO) {
        val retries = intArrayOf(1500, 3500)
        var attempt = 0
        while (true) {
            coroutineContext.ensureActive()
            var delayMs = 0
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15000
                    readTimeout = 20000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "application/json, text/plain, */*")
                    setRequestProperty("Accept-Encoding", "gzip, deflate")
                    setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
                }
                try {
                    val code = conn.responseCode
                    if (code == 429 || code >= 500) {
                        if (attempt < retries.size) {
                            delayMs = retries[attempt]
                        } else if (code == 429) {
                            throw IOException("贴吧限制了访问（HTTP 429），请稍后再试。")
                        }
                    }
                    if (delayMs == 0) {
                        if (code == 403) throw IOException("贴吧限制了访问（HTTP 403），请稍后再试。")
                        if (code !in 200..299) throw IOException("请求失败（HTTP $code）。")
                        val bytes = readStreamBytes(conn.inputStream, conn.contentEncoding)
                        val text = String(bytes, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
                        if (!text.startsWith("{")) throw IOException("贴吧返回了验证页面或其他非数据页面。")
                        return@withContext JSONObject(text)
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (attempt >= retries.size || e.message?.contains("验证页面") == true || e.message?.contains("HTTP 403") == true) {
                    throw e
                }
                delayMs = retries[attempt]
            }
            if (delayMs > 0) delay(delayMs.toLong())
            attempt++
        }
        @Suppress("UNREACHABLE_CODE")
        throw IOException("请求失败。")
    }

    internal suspend fun postProto(path: String, cmd: Int, payload: ByteArray, timeoutMs: Int = 18000): ByteArray =
        withContext(Dispatchers.IO) {
            val prefix = "--$BOUNDARY\r\nContent-Disposition: form-data; name=\"data\"; filename=\"file\"\r\n\r\n"
                .toByteArray(Charsets.US_ASCII)
            val suffix = "\r\n--$BOUNDARY--\r\n".toByteArray(Charsets.US_ASCII)
            val body = ByteArray(prefix.size + payload.size + suffix.size)
            System.arraycopy(prefix, 0, body, 0, prefix.size)
            System.arraycopy(payload, 0, body, prefix.size, payload.size)
            System.arraycopy(suffix, 0, body, prefix.size + payload.size, suffix.size)

            val retries = intArrayOf(1200, 3000)
            var attempt = 0
            while (true) {
                coroutineContext.ensureActive()
                var delayMs = 0
                try {
                    val conn = (URL("$APP_SITE$path?cmd=$cmd").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        doOutput = true
                        connectTimeout = timeoutMs
                        readTimeout = timeoutMs
                        instanceFollowRedirects = false
                        setRequestProperty("User-Agent", USER_AGENT)
                        setRequestProperty("Content-Type", "multipart/form-data; boundary=$BOUNDARY")
                        setRequestProperty("x_bd_data_type", "protobuf")
                        setRequestProperty("Accept-Encoding", "gzip, deflate")
                    }
                    try {
                        conn.outputStream.use { it.write(body) }
                        val code = conn.responseCode
                        if (code == 429 || code >= 500) {
                            if (attempt < retries.size) {
                                delayMs = retries[attempt]
                            } else if (code == 429) {
                                throw IOException("贴吧限制了访问（HTTP 429），请稍后再试。")
                            }
                        }
                        if (delayMs == 0) {
                            if (code == 403 || code == 401 || code in 300..399) {
                                throw IOException("贴吧限制了访问（HTTP $code），请稍后再试。")
                            }
                            if (code !in 200..299) throw IOException("请求失败（HTTP $code）。")
                            val raw = readStreamBytes(conn.inputStream, conn.contentEncoding)
                            if (raw.isEmpty()) throw IOException("贴吧未返回数据，请稍后再试。")
                            val ct = conn.contentType ?: ""
                            if (raw[0] == '<'.code.toByte() || ct.contains("text/html", ignoreCase = true)) {
                                throw IOException("贴吧返回了验证页面或其他非数据页面。")
                            }
                            return@withContext raw
                        }
                    } finally {
                        conn.disconnect()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    if (attempt >= retries.size ||
                        e.message?.contains("限制了访问") == true ||
                        e.message?.contains("验证页面") == true
                    ) {
                        throw e
                    }
                    delayMs = retries[attempt]
                }
                if (delayMs > 0) delay(delayMs.toLong())
                attempt++
            }
            @Suppress("UNREACHABLE_CODE")
            throw IOException("请求失败。")
        }

    suspend fun resolveAccount(input: String, channel: SearchChannel? = null, profileOnly: Boolean = false): ResolvedAccount {
        val (parsedKey, value) = if (channel != null) parseTarget(input, channel) else parseTarget(input)
        var lookupKey = parsedKey
        var portrait = if (lookupKey == "id" && value.startsWith("tb.")) cleanPortrait(value) else ""
        var uidHint = 0L

        if (portrait.isEmpty() && (lookupKey == "tieba_uid" || lookupKey == "tieba_uid_strict")) {
            val strictTiebaId = lookupKey == "tieba_uid_strict"
            try {
                val rawUid = postProto("/c/u/user/getUserByTiebaUid", 309702, ProtoFields.tiebaUidRequest(value))
                val uidRoot = ProtoFields(rawUid)
                if (uidRoot.child(1).number(1) == 0L) {
                    val u = uidRoot.child(2).child(1)
                    val p = cleanPortrait(u.text(5))
                    if (p.isNotBlank()) {
                        portrait = p
                        uidHint = u.number(2)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            if (portrait.isEmpty()) {
                if (strictTiebaId) {
                    throw IOException("未找到贴吧 ID「$value」对应的账号，请核对数字是否正确（如查询纯数字用户名请切换到「用户名」渠道）。")
                }
                // Fall back to Baidu username lookup if the digits were actually a numeric username.
                lookupKey = "un"
            }
        }

        if (portrait.isEmpty()) {
            try {
                val panel = getJson("$WEB_SITE/home/get/panel?$lookupKey=${URLEncoder.encode(value, "UTF-8")}")
                val data = panel.optJSONObject("data")
                if (panel.optInt("no", -1) == 0 && data != null) {
                    val p = cleanPortrait(data.safeString("portrait"))
                    if (p.isNotBlank()) portrait = p
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }

        if (portrait.isEmpty() && lookupKey == "un") {
            val uj = getJson("$WEB_SITE/i/sys/user_json?un=${URLEncoder.encode(value, "UTF-8")}&ie=utf-8")
            val creator = uj.optJSONObject("creator")
            val p = cleanPortrait(
                creator?.safeString("portrait").orEmpty()
                    .ifBlank { creator?.safeString("itieba_portrait").orEmpty() }
            )
            if (p.isNotBlank()) {
                portrait = p
                uidHint = uj.optLong("id", 0L).takeIf { it > 0L } ?: (creator?.optLong("id", 0L) ?: 0L)
            }
        }

        if (portrait.isBlank()) {
            throw IOException("未能识别账号，请确认主页链接、贴吧 ID 或百度用户名是否正确。")
        }

        val rawProf = postProto("/c/u/user/profile", 303012, ProtoFields.profileRequest(portrait))
        val root = ProtoFields(rawProf)
        val err = root.child(1)
        if (err.number(1) != 0L) {
            throw IOException("贴吧返回错误 ${err.number(1)} ${err.text(2)}")
        }
        val user = root.child(2).child(1)
        val privPost = user.child(45).number(4)
        if (!profileOnly && privPost != 0L && privPost != 1L) {
            throw IOException("该账号的发言列表未公开。")
        }
        val uid = user.number(2).takeIf { it > 0L } ?: uidHint
        if (uid <= 0L) {
            throw IOException("未能识别账号编号，请确认主页链接、贴吧 ID 或用户名是否正确。")
        }
        val displayName = user.text(4).trim().ifEmpty { user.text(3).trim() }
            .ifEmpty { if (lookupKey == "un") value else "未提供昵称" }
        val tiebaId = user.text(120).takeIf { PURE_DIGITS_REGEX.matches(it) }
            ?: if (channel == SearchChannel.TIEBA_ID) extractTiebaIdDigits(input) else ""
        return ResolvedAccount(uid, cleanPortrait(user.text(5)).ifBlank { portrait }, displayName, tiebaId)
    }

    internal suspend fun fetchAvatar(account: ResolvedAccount): ByteArray? {
        val url = account.avatarUrl ?: return null
        return withContext(Dispatchers.IO) {
            try {
                readAvatar(url)
            } catch (_: java.net.SocketTimeoutException) {
                // A slow image host should not invalidate a resolved account.
                delay(350)
                readAvatar(url)
            }
        }
    }

    private fun readAvatar(url: String): ByteArray? {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.useCaches = false
            val limit = 1024 * 1024
            if (conn.responseCode != 200 || conn.contentLength > limit ||
                conn.contentType?.startsWith("image/", ignoreCase = true) != true) return null
            return conn.inputStream.use { input ->
                val bytes = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val count = input.read(buf)
                    if (count < 0) break
                    if (bytes.size() + count > limit) return null
                    bytes.write(buf, 0, count)
                }
                bytes.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchUserPostPage(
        account: ResolvedAccount, page: Int, rn: Int = 50, kind: PostKind = PostKind.REPLIES
    ): PageBatch {
        val raw = postProto("/c/u/feed/userpost", 303002, ProtoFields.userPostRequest(account.uid, page, rn, kind))
        return parseUserPostPage(raw, account, kind)
    }

    internal fun parseUserPostPage(raw: ByteArray, account: ResolvedAccount, kind: PostKind): PageBatch {
        val root = ProtoFields(raw)
        val err = root.child(1)
        val errNo = err.number(1)
        if (errNo != 0L) {
            val errMsg = err.text(2)
            if (listOf("隐藏", "隐私", "未公开", "无权限").any { errMsg.contains(it) }) {
                throw IOException("该账号的发言列表未公开。")
            }
            throw IOException("贴吧返回错误 $errNo $errMsg")
        }
        val observed = Reports.nowBeijing()
        val dataNode = root.child(2)
        // UserPost.DataRes.hide_post applies to the requested list only.
        // mask_type can also be present on a fully readable page.
        if (dataNode.number(2) == 1L) {
            return PageBatch(false, emptyList(), emptyList(), listHidden = true)
        }
        val rows = ArrayList<ReplyRecord>()
        val keys = ArrayList<String>()

        for (item in dataNode.children(1)) {
            val tid = item.number(2)
            val topPid = item.number(3)
            val fname = item.text(6)
            if (tid <= 0L) continue
            val authorId = item.number(18)
            val portrait = cleanPortrait(item.text(19))
            if (authorId > 0 && authorId != account.uid) continue
            if (portrait.isNotEmpty() && portrait != account.portrait) continue
            val nameShow = item.text(35).ifBlank { item.text(10).ifBlank { account.displayName } }
            if (kind == PostKind.THREADS) {
                // Field 49 is the first floor. Field 8 groups replies and must never supply the thread body.
                if (authorId != account.uid && portrait.isEmpty()) continue
                val first = item.children(49)
                if (first.isEmpty() && item.children(8).isNotEmpty()) continue
                val text = formatContent(first, richText = true)
                val body = buildString {
                    append(text)
                    if (!text.contains("[图片]") && item.children(16).any { it.number(1) != 5L }) append("[图片]")
                    if (!text.contains("[视频]") && item.children(29).isNotEmpty()) append("[视频]")
                    if (!text.contains("[语音]") && item.children(23).isNotEmpty()) append("[语音]")
                }
                keys.add("1/$tid")
                rows.add(
                    ReplyRecord(
                        pid = if (topPid > 0L) topPid.toString() else "tid:$tid",
                        type = kind.label,
                        time = Reports.formatEpochBeijing(item.number(5)),
                        author = nameShow,
                        forum = fname,
                        title = item.text(7),
                        content = body,
                        url = "$WEB_SITE/p/$tid",
                        level = "",
                        levelSource = "主页未提供有效吧等级",
                        observedAt = observed
                    )
                )
                continue
            }
            val title = item.text(7).removePrefix("回复：")
            for (sub in item.children(8)) {
                val pid = sub.number(4)
                val nested = sub.number(3) == 1L
                val typeCode = if (nested) "3" else "2"
                keys.add("$typeCode/$tid/$pid")
                if (pid <= 0L) continue

                val subTime = sub.number(2).takeIf { it > 0L } ?: item.number(5)
                val url = if (nested) {
                    "$WEB_SITE/p/$tid?pid=$pid&cid=$pid#$pid"
                } else {
                    "$WEB_SITE/p/$tid?pid=$pid&cid=0#$pid"
                }
                rows.add(
                    ReplyRecord(
                        pid = pid.toString(),
                        type = if (nested) "楼中楼" else "楼层回复",
                        time = Reports.formatEpochBeijing(subTime),
                        author = nameShow,
                        forum = fname,
                        title = title,
                        content = formatContent(sub.children(1)),
                        url = url,
                        level = "",
                        levelSource = "主页未提供有效吧等级",
                        observedAt = observed
                    )
                )
            }
        }
        return PageBatch(hasMore = rows.isNotEmpty(), rows = rows, pageKeys = keys)
    }

    internal fun formatContent(fragments: List<ProtoFields>, richText: Boolean = false): String {
        val body = StringBuilder()
        for (ab in fragments) {
            val abType = ab.number(1)
            val abText = ab.text(2)
            val abLink = ab.text(3)
            val abSrc = ab.text(4)
            val abUn = if (richText && abType != 4L) "" else ab.text(5)
            when {
                richText && abType == 3L -> body.append("[图片]")
                !richText && abSrc.isNotEmpty() -> body.append("[图片]").append(abSrc)
                abType == 1L -> {
                    body.append(abText)
                    if (abLink.isNotEmpty() && abLink != abText) body.append(' ').append(abLink)
                }
                richText && abType == 4L -> body.append(abText.ifEmpty { "@$abUn" })
                abType == 2L || abType == 11L -> body.append(abText.ifEmpty { "[表情]" })
                abType == 5L -> body.append("[视频]").append(abLink.ifEmpty { abText })
                abType == 10L -> body.append("[语音]")
                else -> {
                    val s = abText.ifEmpty { abUn }
                    if (!richText || s.isNotEmpty()) body.append(s.ifEmpty { "[内容片段 $abType]" })
                }
            }
        }
        return body.toString()
    }
}

class PublicGrades(
    private val concurrency: Int = 3,
    private val onProgress: (checked: Int, found: Int) -> Unit = { _, _ -> }
) {
    private data class CachedGrade(val grade: String, val verifiedAt: String)

    private val mutex = Mutex()
    private val forumCache = HashMap<String, CachedGrade>()
    private val forumMisses = HashMap<String, Int>()
    private val forumMissReason = HashMap<String, String>()
    private var nextSlotMs = 0L
    private var pausedReason: String? = null
    private var checkedRows = 0
    private var foundRows = 0
    private var networkFailures = 0

    companion object {
        private const val MAX_PROBES_PER_FORUM = 6
        private const val DISPATCH_SPACING_MS = 180L
    }

    private fun cacheKey(row: ReplyRecord, portrait: String?): String? {
        val forum = row.forum.trim()
        if (forum.isEmpty()) return null
        val authorKey = if (!portrait.isNullOrBlank()) portrait else row.author.trim()
        if (authorKey.isEmpty()) return null
        return "$authorKey\u0000$forum"
    }

    private suspend fun waitDispatchSlot() {
        val waitMs = mutex.withLock {
            val now = System.currentTimeMillis()
            val delayNeed = (nextSlotMs - now).coerceAtLeast(0L)
            nextSlotMs = maxOf(now, nextSlotMs) + DISPATCH_SPACING_MS
            delayNeed
        }
        if (waitMs > 0L) delay(waitMs)
    }

    private data class LookupOutcome(
        val grade: String,
        val reason: String,
        val fixedUrl: String? = null
    )

    private fun matchProto(
        body: ByteArray,
        tid: Long,
        pid: Long,
        nested: Boolean,
        row: ReplyRecord,
        portrait: String?
    ): LookupOutcome {
        val root = ProtoFields(body)
        val err = root.child(1)
        if (err.number(1) != 0L) {
            val msg = err.text(2)
            if (listOf("验证", "登录", "访问频繁", "请求过于频繁", "权限").any { msg.contains(it) }) {
                throw SecurityException("原帖访问受限（服务代码 ${err.number(1)}），本次已停止查询等级")
            }
            return LookupOutcome("", "原帖未提供回复（服务代码 ${err.number(1)}）")
        }
        val data = root.child(2)
        if (data.child(5).number(1) != tid || data.child(6).text(2) != row.forum.trim()) {
            return LookupOutcome("", "未核实到相同的原帖和贴吧")
        }
        val fixedUrl = if (nested) {
            val parentFloorPid = data.child(3).number(1)
            if (parentFloorPid > 0L && parentFloorPid != pid) {
                "https://tieba.baidu.com/p/$tid?pid=$parentFloorPid&cid=$pid#$pid"
            } else null
        } else null
        for (item in data.children(if (nested) 4 else 3)) {
            if (item.number(1) != pid) continue
            val author = item.child(if (nested) 7 else 23)
            val authorId = item.number(if (nested) 4 else 19)
            if (authorId != 0L && author.number(2) != 0L && author.number(2) != authorId) {
                return LookupOutcome("", "原帖作者编号不一致", fixedUrl)
            }
            val same = if (!portrait.isNullOrBlank()) {
                author.text(5).substringBefore('?') == portrait
            } else {
                row.author.isNotEmpty() && (row.author == author.text(4) || row.author == author.text(3))
            }
            if (!same) return LookupOutcome("", "未核实到同一作者", fixedUrl)
            val grade = author.number(23)
            if (grade <= 0L || grade > Int.MAX_VALUE) return LookupOutcome("", "原帖未提供有效的吧等级", fixedUrl)
            val now = Reports.nowBeijing()
            return LookupOutcome(grade.toString(), "公开原帖作者等级，复核于 $now（北京时间）", fixedUrl)
        }
        return LookupOutcome("", "原帖中未找到该回复 ID", fixedUrl)
    }

    private suspend fun lookupRow(row: ReplyRecord, portrait: String?): LookupOutcome {
        val tid = try {
            val u = URI(row.url)
            if (u.host != "tieba.baidu.com" || u.path == null || !u.path.startsWith("/p/")) 0L
            else u.path.substring(3).toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        }
        val pid = row.pid.toLongOrNull() ?: 0L
        if (tid <= 0L || pid <= 0L) return LookupOutcome("", "缺少可核实的帖子或回复编号")
        val nested = row.type == "楼中楼"
        val raw = TiebaClient.postProto("/c/f/pb/floor", 302002, ProtoFields.floorRequest(tid, pid, nested), 12000)
        return matchProto(raw, tid, pid, nested, row, portrait)
    }

    suspend fun fill(records: List<ReplyRecord>, portrait: String?): List<ReplyRecord> = coroutineScope {
        val result = records.toMutableList()
        val pendingByGroup = LinkedHashMap<String?, MutableList<Int>>()
        var ungroupedIdx = 0

        for (i in result.indices) {
            if (result[i].hasGrade) continue
            val key = cacheKey(result[i], portrait)
            val mapKey = key ?: "\u0001${ungroupedIdx++}"
            pendingByGroup.getOrPut(mapKey) { ArrayList() }.add(i)
        }
        if (pendingByGroup.isEmpty()) return@coroutineScope result

        val gate = Semaphore(concurrency.coerceIn(1, 6))
        val jobs = pendingByGroup.entries.map { (mapKey, indices) ->
            val realKey = if (mapKey != null && !mapKey.startsWith("\u0001")) mapKey else null
            // Prefer floor replies over nested subposts for higher single-probe hit rate
            val ordered = if (indices.size > 1) {
                indices.sortedBy { if (result[it].type == "楼中楼") 1 else 0 }
            } else {
                indices
            }
            async(Dispatchers.IO) {
                gate.withPermit {
                    for (idx in ordered) {
                        val row = result[idx]
                        try {
                            coroutineContext.ensureActive()
                        } catch (_: CancellationException) {
                            result[idx] = row.copy(levelSource = "已停止，尚未核验原帖")
                            continue
                        }

                        var hit: CachedGrade? = null
                        var currentPaused: String? = null
                        var skippedReason: String? = null
                        mutex.withLock {
                            currentPaused = pausedReason
                            if (realKey != null) {
                                hit = forumCache[realKey]
                                if (hit == null && (forumMisses[realKey] ?: 0) >= MAX_PROBES_PER_FORUM) {
                                    skippedReason = forumMissReason[realKey]
                                }
                            }
                        }

                        if (hit != null) {
                            val h = hit!!
                            result[idx] = row.copy(
                                level = h.grade,
                                levelSource = "公开原帖作者等级（同吧复用，复核于 ${h.verifiedAt} 北京时间）"
                            )
                            val (c, f) = mutex.withLock { checkedRows++; foundRows++; checkedRows to foundRows }
                            onProgress(c, f)
                            continue
                        }
                        if (currentPaused != null) {
                            result[idx] = row.copy(levelSource = currentPaused!!)
                            continue
                        }
                        if (skippedReason != null) {
                            result[idx] = row.copy(levelSource = "${skippedReason}（同吧已跳过重复核验）")
                            val (c, f) = mutex.withLock { checkedRows++; checkedRows to foundRows }
                            onProgress(c, f)
                            continue
                        }

                        var newGrade = ""
                        var newReason = row.levelSource
                        var newUrl = row.url
                        var countMiss = false
                        try {
                            waitDispatchSlot()
                            val pausedNow = mutex.withLock { pausedReason }
                            if (pausedNow != null) {
                                result[idx] = row.copy(levelSource = pausedNow)
                                continue
                            }
                            val verifiedAt = Reports.nowBeijing()
                            val outcome = lookupRow(row, portrait)
                            newGrade = outcome.grade
                            newReason = outcome.reason
                            if (outcome.fixedUrl != null) newUrl = outcome.fixedUrl
                            mutex.withLock {
                                networkFailures = 0
                                if (newGrade.isNotEmpty()) {
                                    if (realKey != null) forumCache[realKey] = CachedGrade(newGrade, verifiedAt)
                                } else if (pausedReason == null) {
                                    countMiss = true
                                }
                            }
                        } catch (e: CancellationException) {
                            result[idx] = row.copy(levelSource = "已停止，尚未核验原帖")
                            continue
                        } catch (e: SecurityException) {
                            val msg = e.message ?: "原帖访问受限，本次已停止查询等级"
                            newReason = mutex.withLock { if (pausedReason == null) pausedReason = msg; pausedReason!! }
                        } catch (e: IOException) {
                            val msg = e.message ?: "访问原帖时发生网络错误"
                            if (msg.contains("限制了访问") || msg.contains("验证页面")) {
                                newReason = mutex.withLock {
                                    if (pausedReason == null) pausedReason = "${msg}，本次已停止查询等级"
                                    pausedReason!!
                                }
                            } else {
                                newReason = msg
                                mutex.withLock { networkFailures++ }
                            }
                        } catch (_: Exception) {
                            newReason = "原帖未返回可识别的回复数据"
                            mutex.withLock { networkFailures++ }
                        }

                        result[idx] = row.copy(url = newUrl, level = newGrade, levelSource = newReason)
                        val (c, f) = mutex.withLock {
                            if (networkFailures >= 4 && pausedReason == null) {
                                pausedReason = "原帖查询连续失败，本次已暂停核验"
                            }
                            if (countMiss && realKey != null) {
                                forumMisses[realKey] = (forumMisses[realKey] ?: 0) + 1
                                forumMissReason[realKey] = newReason
                            }
                            checkedRows++
                            if (newGrade.isNotEmpty()) foundRows++
                            checkedRows to foundRows
                        }
                        onProgress(c, f)
                    }
                }
            }
        }
        jobs.awaitAll()
        result
    }
}
