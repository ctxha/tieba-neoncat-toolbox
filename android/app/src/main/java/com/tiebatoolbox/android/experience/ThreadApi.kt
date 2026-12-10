package com.tiebatoolbox.android.experience

import com.tiebatoolbox.android.desk.core.ProtoFields
import com.tiebatoolbox.android.desk.core.TiebaClient
import com.tiebatoolbox.android.sign.core.AccountVerifyResult
import com.tiebatoolbox.android.sign.core.TiebaAccount
import com.tiebatoolbox.android.sign.core.TiebaSignClient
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

private fun threadUri(input: String): URI? {
    val matched = Regex("""https?://[^\s<>]+""", RegexOption.IGNORE_CASE)
        .find(input.trim())?.value ?: return null
    val cleaned = matched.trimEnd(*TRAILING_URL_PUNCT)
    val uri = runCatching { URI(cleaned) }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (host !in ALLOWED_HOSTS) return null
    if (uri.userInfo != null || uri.port != -1) return null
    return uri
}

internal fun linkedCommentId(input: String): Long? {
    val uri = threadUri(input) ?: return null
    val ids = uri.rawQuery.orEmpty().split('&')
        .filter { it.substringBefore('=') in setOf("pid", "post_id") }
    if (ids.isEmpty()) return uri.rawFragment?.toLongOrNull()?.takeIf { it > 0 }
    val values = ids.mapNotNull { it.substringAfter('=', "").toLongOrNull()?.takeIf { id -> id > 0 } }.distinct()
    return values.singleOrNull() ?: error("评论链接里的楼层编号无效或不唯一。")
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
        val raw = page(tid, 1)
        return readTarget(tid, raw)
    }

    private suspend fun page(tid: Long, number: Int) = TiebaClient.postProto(
        "/c/f/pb/page",
        302001,
        ProtoFields.threadPageRequest(tid, number)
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

    suspend fun verifyOwn(t: Target, uid: Long, pid: Long): OwnComment {
        require(pid > 0)
        val raw = TiebaClient.postProto("/c/f/pb/floor", 302002, ProtoFields.floorRequest(t.tid, pid, false))
        val root = ProtoFields(raw)
        check(root.child(1).number(1) == 0L) { root.child(1).text(2).ifBlank { "无法核实评论。" } }
        val data = root.child(2)
        check(data.child(5).number(1) == t.tid && data.child(6).number(1) == t.fid) { "评论与指定帖子不符。" }
        return data.children(3).mapNotNull { ownComment(it, t, uid) }.singleOrNull { it.pid == pid }
            ?: error("该楼层已删除、属于他人或无法核实作者。已停止。")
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
        return res.optJSONObject("data") ?: error("未收到评论回执，请打开帖子核对。")
    }

    suspend fun createComment(a: TiebaAccount, t: Target, tbs: String): Long {
        val data = submit(a, t, tbs, listOf("floor_num" to "0"))
        val ids = listOf(data.optLong("pid"), data.optLong("post_id")).filter { it > 0 }.distinct()
        return ids.singleOrNull() ?: error("未收到唯一的新楼层编号，请打开帖子核对首条评论。")
    }

    suspend fun reply(a: TiebaAccount, t: Target, tbs: String, parent: OwnComment, uid: Long) {
        require(parent.uid == uid && uid > 0 && parent.tid == t.tid && parent.fid == t.fid && parent.pid > 0 && parent.floor > 1)
        val data = submit(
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
        val childId = listOf("spid", "sub_post_id", "pid", "post_id").mapNotNull {
            data.optLong(it).takeIf { id -> id > 0 && id != parent.pid }
        }.firstOrNull()
        check(childId != null) {
            "贴吧未返回新回复的编号，请回到帖子核对。"
        }

        // Tieba write-to-read replication can lag briefly; retry read-only verification before failing.
        val verifyDelaysMs = longArrayOf(450L, 1000L, 1800L)
        for (waitMs in verifyDelaysMs) {
            delay(waitMs)
            val confirmed = runCatching {
                val raw = TiebaClient.postProto("/c/f/pb/floor", 302002, ProtoFields.floorRequest(t.tid, childId, true))
                val root = ProtoFields(raw)
                val result = root.child(2)
                root.child(1).number(1) == 0L &&
                    result.child(5).number(1) == t.tid &&
                    result.child(6).number(1) == t.fid &&
                    result.child(3).number(1) == parent.pid &&
                    result.children(4).any { child ->
                        val ids = listOf(child.number(4), child.child(7).number(2)).filter { it != 0L }
                        child.number(1) == childId && ids.isNotEmpty() && ids.all { it == uid }
                    }
            }.getOrDefault(false)
            if (confirmed) return
        }
        error("已提交，尚未在本人楼层下核实这条回复，请打开原评论确认。")
    }

    internal fun buildLikeParams(a: TiebaAccount, tid: Long, pid: Long, tbs: String): List<Pair<String, String>> {
        val base = listOf(
            "BDUSS" to a.bduss,
            "_client_type" to "2",
            "_client_version" to "12.64.1.1",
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
        for (page in 1..20) {
            if (page > 1) delay(180L)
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
