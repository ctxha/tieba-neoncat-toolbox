package com.tiebatoolbox.android.experience

import com.tiebatoolbox.android.desk.core.ProtoFields
import com.tiebatoolbox.android.desk.core.TiebaClient
import com.tiebatoolbox.android.sign.core.AccountVerifyResult
import com.tiebatoolbox.android.sign.core.TiebaAccount
import com.tiebatoolbox.android.sign.core.TiebaSignClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.IOException
import java.net.URI

private val ALLOWED_HOSTS = setOf(
    "tieba.baidu.com",
    "tieba.baidu.cn",
    "c.tieba.baidu.com",
    "tiebac.baidu.com",
    "jump2.bdimg.com",
    "m.tieba.com"
)

private val TRAILING_URL_PUNCT = charArrayOf(
    '】', '）', ')', ']', '}', '。', '，', '！', '？', '；', '、', '"', '\'', '>', '》', '」', '』', ','
)

private val URL_EXTRACT_REGEX = Regex("""https?://[^\s<>，。；、！？】）》」』"']+""", RegexOption.IGNORE_CASE)

private fun threadUri(input: String): URI? {
    val matched = URL_EXTRACT_REGEX.find(input.trim())?.value ?: return null
    val cleaned = matched.trimEnd(*TRAILING_URL_PUNCT)
    val uri = runCatching { URI(cleaned) }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (host !in ALLOWED_HOSTS) return null
    if (uri.userInfo != null || uri.port != -1) return null
    return uri
}

internal fun extractThreadIds(input: String): List<Long> {
    if (input.isBlank()) return emptyList()
    return URL_EXTRACT_REGEX.findAll(input)
        .mapNotNull { m -> threadId(m.value) }
        .distinct()
        .toList()
}

internal fun threadId(input: String): Long? {
    val uri = threadUri(input) ?: return null
    val path = uri.rawPath.orEmpty()
    val pathId = Regex("""/p/([0-9]+)(?:\.html)?/?""").matchEntire(path)?.groupValues?.get(1)
    val id = pathId ?: if (path in setOf("/mo/q/m", "/mo/q/pb/page", "/h5/share/topic")) {
        uri.rawQuery.orEmpty().split('&').mapNotNull {
            Regex("""(?:kz|tid)=([0-9]+)""").matchEntire(it)?.groupValues?.get(1)
        }.distinct().singleOrNull()
    } else {
        null
    }
    return id?.toLongOrNull()?.takeIf { it > 0 }
}

internal data class Target(
    val tid: Long,
    val fid: Long,
    val forum: String,
    val title: String,
    val firstPid: Long,
    val floor: Long
)

internal data class OwnComment(
    val pid: Long,
    val floor: Long,
    val uid: Long,
    val tid: Long,
    val fid: Long,
    val createdAt: Long = 0,
    val content: String = ""
)

internal object ThreadApi {
    private const val WEB = "https://tieba.baidu.com"
    private const val APP = "https://tiebac.baidu.com"
    private const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private fun cookie(a: TiebaAccount): String =
        if (a.stoken.isBlank()) "BDUSS=${a.bduss}" else "BDUSS=${a.bduss}; STOKEN=${a.stoken}"

    private fun JSONObject.safeText(key: String): String {
        if (!has(key) || isNull(key)) return ""
        val value = optString(key, "").trim()
        return if (value.equals("null", ignoreCase = true)) "" else value
    }

    suspend fun inspect(tid: Long): Target {
        val raw = page(tid, 1, reverse = false)
        return readTarget(tid, raw)
    }

    suspend fun inspectWithRaw(tid: Long): Pair<Target, ByteArray> {
        val raw = page(tid, 1, reverse = false)
        return readTarget(tid, raw) to raw
    }

    private suspend fun page(tid: Long, number: Int, reverse: Boolean = false) = TiebaClient.postProto(
        "/c/f/pb/page",
        302001,
        ProtoFields.threadPageRequest(tid, number, reverse)
    )

    private fun isAuthor(post: ProtoFields, uid: Long): Boolean {
        val ids = listOf(post.number(19), post.child(23).number(2)).filter { it != 0L }
        return uid > 0 && ids.isNotEmpty() && ids.all { it == uid }
    }

    internal fun ownComment(post: ProtoFields, t: Target, uid: Long): OwnComment? {
        if (!isAuthor(post, uid) || post.number(1) <= 0 || post.number(3) <= 1 ||
            post.number(46) !in listOf(0L, t.tid)
        ) return null
        return OwnComment(
            pid = post.number(1),
            floor = post.number(3),
            uid = uid,
            tid = t.tid,
            fid = t.fid,
            createdAt = post.number(4),
            content = post.children(5).joinToString("") { it.text(2) }
        )
    }

    internal fun extractLatestOwnFromPage(raw: ByteArray, t: Target, uid: Long, minTimeSec: Long): OwnComment? {
        val response = ProtoFields(raw)
        if (response.child(1).number(1) != 0L) return null
        val posts = response.child(2).children(6).mapNotNull { ownComment(it, t, uid) }
        if (posts.isEmpty()) return null
        val recent = posts.filter { it.createdAt >= minTimeSec - 60L }
        val pool = recent.ifEmpty { posts }
        return pool.maxWithOrNull(compareBy<OwnComment> { it.floor }.thenBy { it.pid })
    }

    internal fun findOwnPostSinceFromPage(raw: ByteArray, t: Target, uid: Long, sinceEpochSec: Long): OwnComment? {
        val response = ProtoFields(raw)
        if (response.child(1).number(1) != 0L) return null
        val posts = response.child(2).children(6).mapNotNull { ownComment(it, t, uid) }
        return posts
            .filter { it.createdAt >= sinceEpochSec }
            .maxWithOrNull(compareBy<OwnComment> { it.createdAt }.thenBy { it.floor })
    }

    internal fun extractPostedTidsSinceFromUserPost(raw: ByteArray, sinceEpochSec: Long): Set<Long> {
        val root = ProtoFields(raw)
        if (root.child(1).number(1) != 0L) return emptySet()
        val posted = LinkedHashSet<Long>()
        for (item in root.child(2).children(1)) {
            val tid = item.number(2)
            if (tid <= 0L) continue
            val itemTime = item.number(5)
            for (sub in item.children(8)) {
                val subTime = sub.number(2).takeIf { it > 0L } ?: itemTime
                val pid = sub.number(4)
                if (pid > 0L && subTime >= sinceEpochSec) {
                    posted.add(tid)
                    break
                }
            }
        }
        return posted
    }

    suspend fun fetchTodayPostedTids(uid: Long, todayStartSec: Long): Set<Long> {
        if (uid <= 0L) return emptySet()
        return try {
            val raw = TiebaClient.postProto("/c/u/feed/userpost", 303002, ProtoFields.userPostRequest(uid, 1, 50))
            extractPostedTidsSinceFromUserPost(raw, todayStartSec)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            emptySet()
        }
    }

    suspend fun checkAlreadyPostedToday(
        t: Target,
        firstPageRaw: ByteArray,
        uid: Long,
        todayStartSec: Long,
        todayUserPostTids: Set<Long>
    ): String? {
        if (t.tid in todayUserPostTids) {
            return "今日已发过（检测到今日发言记录），已自动跳过"
        }
        findOwnPostSinceFromPage(firstPageRaw, t, uid, todayStartSec)?.let { own ->
            return "今日已发过（第 ${own.floor} 楼），已自动跳过"
        }
        val descOwn = try {
            findOwnPostSinceFromPage(page(t.tid, 1, reverse = true), t, uid, todayStartSec)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
        if (descOwn != null) {
            return "今日已发过（第 ${descOwn.floor} 楼），已自动跳过"
        }
        return null
    }

    suspend fun verifyOwn(t: Target, uid: Long, pid: Long): OwnComment {
        require(pid > 0)
        val raw = TiebaClient.postProto("/c/f/pb/floor", 302002, ProtoFields.floorRequest(t.tid, pid, false))
        val root = ProtoFields(raw)
        check(root.child(1).number(1) == 0L) { root.child(1).text(2).ifBlank { "无法读取本人楼层。" } }
        val data = root.child(2)
        check(data.child(5).number(1) == t.tid && data.child(6).number(1) == t.fid) { "评论与指定帖子不符。" }
        return data.children(3).mapNotNull { ownComment(it, t, uid) }.singleOrNull { it.pid == pid }
            ?: error("本人楼层已不存在或已被系统删除。")
    }

    internal fun readTarget(tid: Long, raw: ByteArray): Target {
        val response = ProtoFields(raw)
        val error = response.child(1)
        check(error.number(1) == 0L) { error.text(2).ifBlank { "贴吧无法打开该帖。" } }
        val data = response.child(2)
        val thread = data.child(8)
        val forum = data.child(2)
        check(thread.number(1) == tid && thread.number(181) == 0L && forum.number(1) > 0 && forum.text(2).isNotBlank()) {
            "帖子不存在、已删除或返回的目标不匹配。"
        }
        val posts = data.children(6)
        val first = posts.filter {
            it.number(3) > 1 && it.number(1) > 0 && (it.number(46) == 0L || it.number(46) == tid)
        }.minByOrNull { it.number(3) }
        return Target(
            tid = tid,
            fid = forum.number(1),
            forum = forum.text(2),
            title = thread.text(3),
            firstPid = first?.number(1) ?: 0L,
            floor = first?.number(3) ?: 0L
        )
    }

    suspend fun session(a: TiebaAccount): AccountVerifyResult {
        val params = listOf("_client_version" to "12.64.1.1", "bdusstoken" to a.bduss)
        val res = TiebaSignClient.requestJson(
            url = "$APP/c/s/login",
            method = "POST",
            formParams = params + ("sign" to TiebaSignClient.computeSign(params)),
            singleAttempt = true
        )
        validate(res, "error_code")
        val user = res.optJSONObject("user")
        val uid = user?.optLong("id") ?: 0L
        val tbs = res.optJSONObject("anti")?.safeText("tbs").orEmpty()
        check(uid > 0 && tbs.isNotBlank()) { "绑定账号已失效，请在「贴吧签到」页重新登录。" }
        val name = user?.safeText("name_show").orEmpty().ifBlank { user?.safeText("name").orEmpty() }
        return AccountVerifyResult(tbs, name.ifBlank { a.displayName }, uid)
    }

    private fun hasActiveCaptchaFlag(obj: JSONObject): Boolean {
        val flagKeys = listOf("need_vcode", "vcode_pic_url", "vcode_url", "captcha_url")
        if (flagKeys.any { key -> isTruthyCaptchaValue(obj, key) }) return true

        if (obj.has("vcode") && !obj.isNull("vcode")) {
            val vcodeVal = obj.opt("vcode")
            if (vcodeVal is JSONObject) {
                if (hasActiveCaptchaFlag(vcodeVal)) return true
                val captchaStr = vcodeVal.safeText("captcha_vcode_str")
                if (captchaStr.isNotEmpty() && isTruthyCaptchaValue(vcodeVal, "need_vcode")) return true
            } else if (isTruthyCaptchaValue(obj, "vcode")) {
                return true
            }
        }
        return false
    }

    private fun isTruthyCaptchaValue(obj: JSONObject, key: String): Boolean {
        if (!obj.has(key) || obj.isNull(key)) return false
        val raw = obj.opt(key) ?: return false
        if (raw is JSONObject) return hasActiveCaptchaFlag(raw)
        val text = raw.toString().trim().lowercase()
        return text !in setOf("", "0", "false", "null", "{}", "[]")
    }

    internal fun validate(res: JSONObject, codeKey: String, allowAlreadyAgreed: Boolean = false) {
        val data = res.optJSONObject("data")
        val containers = listOfNotNull(
            res,
            data,
            res.optJSONObject("anti"),
            data?.optJSONObject("anti")
        )
        if (containers.any { hasActiveCaptchaFlag(it) }) {
            throw IOException("贴吧要求安全验证，请先在贴吧官方 App 处理。")
        }
        val codeStr = res.safeText(codeKey)
        if (codeStr != "0") {
            val errMsg = sequenceOf("error_msg", "error", "errmsg")
                .map { res.safeText(it) }
                .firstOrNull { it.isNotBlank() }
                ?.take(180)
                .orEmpty()
            if (allowAlreadyAgreed && isAlreadyAgreedResponse(codeStr, errMsg)) {
                return
            }
            throw IOException(errMsg.ifBlank { "贴吧未明确确认成功（返回码 ${codeStr.ifBlank { "空" }}）。" })
        }
    }

    internal fun isAlreadyAgreedResponse(code: String, message: String): Boolean {
        if (code in setOf("3280001", "3280002")) return true
        return listOf("已赞", "已点过赞", "已经赞过", "已经点过赞", "重复点赞").any { message.contains(it) }
    }

    private suspend fun submit(
        a: TiebaAccount,
        t: Target,
        tbs: String,
        placement: List<Pair<String, String>>
    ): JSONObject {
        val common = listOf(
            "ie" to "utf-8",
            "kw" to t.forum,
            "fid" to t.fid.toString(),
            "tid" to t.tid.toString(),
            "tbs" to tbs,
            "content" to "3",
            "rich_text" to "1",
            "anonymous" to "0",
            "__type__" to "reply"
        )
        val res = TiebaSignClient.requestJson(
            url = "$WEB/f/commit/post/add",
            method = "POST",
            formParams = common + placement,
            cookie = cookie(a),
            extraHeaders = mapOf(
                "Referer" to "$WEB/p/${t.tid}",
                "Origin" to WEB,
                "X-Requested-With" to "XMLHttpRequest"
            ),
            singleAttempt = true,
            userAgent = DESKTOP_USER_AGENT
        )
        validate(res, "no")
        return res.optJSONObject("data") ?: JSONObject()
    }

    private suspend fun findLatestOwnViaUserPost(t: Target, uid: Long): OwnComment? {
        return try {
            val raw = TiebaClient.postProto("/c/u/feed/userpost", 303002, ProtoFields.userPostRequest(uid, 1, 20))
            val root = ProtoFields(raw)
            if (root.child(1).number(1) != 0L) return null
            val candidatePids = ArrayList<Long>()
            for (item in root.child(2).children(1)) {
                if (item.number(2) != t.tid) continue
                for (sub in item.children(8)) {
                    val nested = sub.number(3) == 1L
                    val pid = sub.number(4)
                    if (!nested && pid > 0L) candidatePids.add(pid)
                }
            }
            for (pid in candidatePids.distinct()) {
                val verified = runCatching { verifyOwn(t, uid, pid) }.getOrNull()
                if (verified != null) return verified
            }
            null
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
    }

    suspend fun findLatestOwnFloor(t: Target, uid: Long, minTimeSec: Long): OwnComment? {
        val delaysMs = longArrayOf(700L, 1400L, 2400L, 3500L)
        for (waitMs in delaysMs) {
            delay(waitMs)
            // 1. Descending page 1 (newest floors first) — works even if user's profile posts are hidden
            val descFound = try {
                extractLatestOwnFromPage(page(t.tid, 1, reverse = true), t, uid, minTimeSec)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
            if (descFound != null) return descFound

            // 2. Ascending page 1 (handles tiny threads or servers ignoring r=1)
            val ascFound = try {
                extractLatestOwnFromPage(page(t.tid, 1, reverse = false), t, uid, minTimeSec)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
            if (ascFound != null) return ascFound

            // 3. Fallback to user's recent post feed (cmd=303002)
            val feedFound = findLatestOwnViaUserPost(t, uid)
            if (feedFound != null) return feedFound
        }
        return null
    }

    suspend fun createComment(a: TiebaAccount, t: Target, tbs: String, uid: Long): OwnComment {
        val sentSec = System.currentTimeMillis() / 1000L
        val data = submit(a, t, tbs, listOf("floor_num" to "0"))
        val directPid = listOf(data.optLong("pid"), data.optLong("post_id")).firstOrNull { it > 0L }
        if (directPid != null) {
            delay(450L)
            val verified = runCatching { verifyOwn(t, uid, directPid) }.getOrNull()
            if (verified != null) return verified
            val directFloor = data.optLong("floor", 0L).takeIf { it > 1L }
                ?: data.optLong("floor_num", 0L).takeIf { it > 1L }
            if (directFloor != null) {
                return OwnComment(pid = directPid, floor = directFloor, uid = uid, tid = t.tid, fid = t.fid, createdAt = sentSec, content = "3")
            }
        }
        // Tieba web /f/commit/post/add commonly returns no=0 without pid; auto-locate our new floor.
        return findLatestOwnFloor(t, uid, sentSec)
            ?: error("首条评论已提交，但暂未在帖内读取到本人楼层（可能被系统吞楼或延迟），稍后点「一键完成」可重试。")
    }

    suspend fun reply(a: TiebaAccount, t: Target, tbs: String, parent: OwnComment, uid: Long) {
        require(parent.uid == uid && uid > 0 && parent.tid == t.tid && parent.fid == t.fid && parent.pid > 0 && parent.floor > 1)
        submit(
            a,
            t,
            tbs,
            listOf(
                "floor_num" to parent.floor.toString(),
                "quote_id" to parent.pid.toString(),
                "repostid" to parent.pid.toString(),
                "tag" to "11"
            )
        )
    }

    internal fun buildLikeParams(a: TiebaAccount, tid: Long, pid: Long, tbs: String): List<Pair<String, String>> {
        val base = listOf(
            "BDUSS" to a.bduss,
            "_client_type" to "2",
            "_client_version" to "22.5.1.0",
            "agree_type" to "2",
            "obj_type" to "1",
            "op_type" to "0",
            "post_id" to pid.toString(),
            "tbs" to tbs,
            "thread_id" to tid.toString()
        )
        return base + ("sign" to TiebaSignClient.computeSign(base))
    }

    suspend fun like(a: TiebaAccount, tid: Long, pid: Long, tbs: String) {
        check(pid > 0) { "缺少本人新评论的楼层编号，无法点赞。" }
        val signed = buildLikeParams(a, tid, pid, tbs)
        val res = TiebaSignClient.requestJson(
            url = "$APP/c/c/agree/opAgree",
            method = "POST",
            formParams = signed,
            cookie = cookie(a),
            singleAttempt = true
        )
        validate(res, "error_code", allowAlreadyAgreed = true)
    }

    suspend fun score(a: TiebaAccount, uid: Long, fid: Long): Long? {
        for (page in 1..5) {
            if (page > 1) delay(120L)
            val params = listOf(
                "BDUSS" to a.bduss,
                "_client_type" to "2",
                "_client_version" to "12.64.1.1",
                "friend_uid" to uid.toString(),
                "page_no" to page.toString(),
                "page_size" to "200"
            )
            val res = TiebaSignClient.requestJson(
                url = "$APP/c/f/forum/like",
                method = "POST",
                formParams = params + ("sign" to TiebaSignClient.computeSign(params)),
                singleAttempt = true
            )
            validate(res, "error_code")
            val lists = res.optJSONObject("forum_list") ?: return null
            for (key in listOf("non-gconforum", "gconforum")) {
                val forums = lists.optJSONArray(key) ?: continue
                for (i in 0 until forums.length()) {
                    val item = forums.optJSONObject(i) ?: continue
                    if (item.optLong("id") == fid) {
                        return item.optString("cur_score").toLongOrNull()?.takeIf { it >= 0 }
                    }
                }
            }
            if (res.optInt("has_more") != 1) break
        }
        return null
    }
}
