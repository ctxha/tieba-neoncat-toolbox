package com.tiebatoolbox.android.sign.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream
import kotlin.coroutines.coroutineContext

object TiebaSignClient {
    private const val WEB_SITE = "https://tieba.baidu.com"
    private const val APP_SITE = "https://tiebac.baidu.com"
    private const val CLIENT_VERSION = "12.64.1.1"
    private const val APP_SALT = "tiebaclient!!!"
    private const val PC_SALT = "36770b1f34c9bbf2e7d1a99d2b82fa9e"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    internal fun computeSign(params: List<Pair<String, String>>, salt: String = APP_SALT): String {
        val md = MessageDigest.getInstance("MD5")
        val sorted = params.sortedWith(compareBy<Pair<String, String>> { it.first }.thenBy { it.second })
        for ((k, v) in sorted) {
            md.update("$k=$v".toByteArray(Charsets.UTF_8))
        }
        md.update(salt.toByteArray(Charsets.UTF_8))
        val digest = md.digest()
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append(HEX_CHARS[v ushr 4]).append(HEX_CHARS[v and 0x0F])
        }
        return sb.toString()
    }

    private val HEX_CHARS = "0123456789abcdef".toCharArray()

    private fun buildCookieHeader(bduss: String, stoken: String): String {
        return if (stoken.isNotBlank()) "BDUSS=$bduss; STOKEN=$stoken" else "BDUSS=$bduss"
    }

    private fun encodeForm(params: List<Pair<String, String>>): ByteArray {
        return params.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }.toByteArray(Charsets.UTF_8)
    }

    private fun readStream(stream: InputStream, encoding: String?): ByteArray {
        val wrapped = when {
            encoding.equals("gzip", ignoreCase = true) -> GZIPInputStream(stream)
            encoding.equals("deflate", ignoreCase = true) -> InflaterInputStream(stream)
            else -> stream
        }
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        wrapped.use { s ->
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > 8 * 1024 * 1024) throw IOException("响应体积超出限制。")
            }
        }
        return out.toByteArray()
    }

    internal suspend fun requestJson(
        url: String,
        method: String = "GET",
        formParams: List<Pair<String, String>>? = null,
        cookie: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
        timeoutMs: Int = 15000,
        singleAttempt: Boolean = false,
        userAgent: String = USER_AGENT
    ): JSONObject = withContext(Dispatchers.IO) {
        val retries = if (singleAttempt) intArrayOf() else intArrayOf(1200, 2600)
        var attempt = 0
        while (true) {
            coroutineContext.ensureActive()
            var delayMs = 0
            try {
                var currentUrl = url
                var hops = 0
                while (true) {
                    val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = method
                        connectTimeout = timeoutMs
                        readTimeout = timeoutMs
                        instanceFollowRedirects = false
                        setRequestProperty("User-Agent", userAgent)
                        setRequestProperty("Accept", "application/json, text/plain, */*")
                        setRequestProperty("Accept-Encoding", "gzip, deflate")
                        setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
                        if (!cookie.isNullOrBlank()) {
                            setRequestProperty("Cookie", cookie)
                        }
                        for ((hk, hv) in extraHeaders) {
                            setRequestProperty(hk, hv)
                        }
                        if (formParams != null) {
                            doOutput = true
                            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                        }
                    }
                    try {
                        if (formParams != null) {
                            val payload = encodeForm(formParams)
                            if (singleAttempt) conn.setFixedLengthStreamingMode(payload.size)
                            conn.outputStream.use { it.write(payload) }
                        }
                        val code = conn.responseCode
                        if (!singleAttempt && code in setOf(301, 302, 303, 307, 308) && hops < 3) {
                            val loc = conn.getHeaderField("Location")?.trim().orEmpty()
                            if (loc.isNotEmpty()) {
                                val nextUrl = if (loc.startsWith("http://", ignoreCase = true)) {
                                    "https://" + loc.substring(7)
                                } else if (loc.startsWith("/")) {
                                    val cur = URL(currentUrl)
                                    "https://${cur.host}$loc"
                                } else {
                                    loc
                                }
                                if (nextUrl != currentUrl && nextUrl.startsWith("https://")) {
                                    currentUrl = nextUrl
                                    hops++
                                    continue
                                }
                            }
                        }
                        if (code == 429 || code >= 500) {
                            if (attempt < retries.size) {
                                delayMs = retries[attempt]
                                break
                            } else {
                                throw IOException("服务器繁忙或限流（HTTP $code），请稍后重试。")
                            }
                        }
                        if (code == 403 || code == 401) {
                            throw IOException("访问受限（HTTP $code），请检查凭证或稍后重试。")
                        }
                        if (code !in 200..299) {
                            throw IOException("请求失败（HTTP $code）。")
                        }
                        val bytes = readStream(conn.inputStream, conn.contentEncoding)
                        val text = String(bytes, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
                        if (!text.startsWith("{")) {
                            throw IOException("贴吧返回了非数据页面，可能触发安全验证。")
                        }
                        return@withContext JSONObject(text)
                    } finally {
                        conn.disconnect()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (attempt >= retries.size ||
                    e.message?.contains("非数据页面") == true ||
                    e.message?.contains("HTTP 403") == true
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

    suspend fun verifyAccount(bduss: String, stoken: String = ""): AccountVerifyResult {
        // Primary: Tieba client POST https://tiebac.baidu.com/c/s/login (pure HTTPS 200, no 301 redirect)
        val loginBase = listOf(
            "_client_version" to CLIENT_VERSION,
            "bdusstoken" to bduss
        )
        val loginParams = loginBase + ("sign" to computeSign(loginBase, APP_SALT))
        val loginJson = requestJson(
            url = "$APP_SITE/c/s/login",
            method = "POST",
            formParams = loginParams
        )
        val errCode = loginJson.optString("error_code", "0").toIntOrNull()
            ?: loginJson.optInt("error_code", -1)
        if (errCode != 0) {
            val errMsg = loginJson.optString("error_msg", "").trim()
            if (errCode == 1 || errCode == 1990006 || errCode == 1990055) {
                throw AuthExpiredException("BDUSS 无效或已失效，请重新登录获取凭证。")
            }
            throw IOException(errMsg.ifBlank { "账号验证失败（代码 $errCode）。" })
        }

        val userObj = loginJson.optJSONObject("user")
        val antiObj = loginJson.optJSONObject("anti")
        val tbs = antiObj?.optString("tbs", "")?.trim().orEmpty()
        val uid = userObj?.optString("id", "0")?.toLongOrNull() ?: userObj?.optLong("id", 0L) ?: 0L
        var displayName = userObj?.optString("name_show", "")?.takeIf { it.isNotBlank() && it != "null" }
            ?: userObj?.optString("name", "")?.takeIf { it.isNotBlank() && it != "null" }
            ?: ""

        if (tbs.isEmpty()) {
            throw AuthExpiredException("未能获取签到令牌（tbs），请重新登录获取 BDUSS。")
        }

        if (displayName.isBlank()) {
            val cookie = buildCookieHeader(bduss, stoken)
            try {
                val info = requestJson("$WEB_SITE/f/user/json_userinfo", cookie = cookie)
                val data = info.optJSONObject("data")
                if (data != null) {
                    displayName = data.optString("user_nickname", "").takeIf { it.isNotBlank() && it != "null" }
                        ?: data.optString("user_name_show", "").takeIf { it.isNotBlank() && it != "null" }
                        ?: data.optString("user_name_weak", "").takeIf { it.isNotBlank() && it != "null" }
                        ?: ""
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }

        if (displayName.isBlank()) {
            displayName = if (uid > 0L) "贴吧用户_$uid" else "贴吧账号_${bduss.takeLast(6)}"
        }
        return AccountVerifyResult(tbs = tbs, displayName = displayName, uid = uid)
    }

    suspend fun fetchFollowedForums(bduss: String, stoken: String = "", uid: Long = 0L): List<FollowedForum> {
        val cookie = buildCookieHeader(bduss, stoken)
        val merged = LinkedHashMap<String, FollowedForum>()

        // Source 1: forumGuide returns current-day is_sign status directly.
        try {
            val guide = requestJson(
                url = "$WEB_SITE/c/f/forum/forumGuide",
                method = "POST",
                formParams = listOf("sort_type" to "3", "call_from" to "3"),
                cookie = cookie,
                extraHeaders = mapOf("Subapp-Type" to "hybrid")
            )
            if (guide.optInt("error_code", -1) == 0) {
                val arr = guide.optJSONArray("like_forum")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val name = obj.optString("forum_name", "").trim()
                        if (name.isEmpty()) continue
                        val fid = obj.optLong("forum_id", 0L)
                        val level = obj.optInt("level_id", 0)
                        val signed = obj.optInt("is_sign", 0) == 1
                        merged[name] = FollowedForum(
                            fid = fid,
                            name = name,
                            level = level,
                            status = if (signed) ForumSignStatus.ALREADY_SIGNED else ForumSignStatus.PENDING,
                            message = if (signed) "今日已签到" else "待签到"
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        // Source 2: App c/f/forum/like paginates all followed forums using BDUSS alone (even without STOKEN).
        try {
            var page = 1
            while (page <= 20) {
                coroutineContext.ensureActive()
                val base = ArrayList<Pair<String, String>>().apply {
                    add("BDUSS" to bduss)
                    add("_client_type" to "2")
                    add("_client_version" to CLIENT_VERSION)
                    if (uid > 0L) add("friend_uid" to uid.toString())
                    add("page_no" to page.toString())
                    add("page_size" to "200")
                }
                val signedParams = base + ("sign" to computeSign(base, APP_SALT))
                val res = requestJson(
                    url = "$APP_SITE/c/f/forum/like",
                    method = "POST",
                    formParams = signedParams
                )
                val errCode = res.optString("error_code", "0").toIntOrNull() ?: 0
                if (errCode == 1) {
                    throw AuthExpiredException("BDUSS 已失效，请重新登录获取。")
                }
                if (errCode != 0) break

                val forumList = res.optJSONObject("forum_list") ?: break
                var addedOnPage = 0
                for (bucketKey in listOf("non-gconforum", "gconforum")) {
                    val arr = forumList.optJSONArray(bucketKey) ?: continue
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val name = obj.optString("name", "").trim()
                        if (name.isEmpty()) continue
                        addedOnPage++
                        val fid = obj.optString("id", "0").toLongOrNull() ?: obj.optLong("id", 0L)
                        val level = obj.optString("level_id", "0").toIntOrNull() ?: obj.optInt("level_id", 0)
                        val exp = obj.optString("cur_score", "0").toIntOrNull() ?: obj.optInt("cur_score", 0)
                        val existing = merged[name]
                        if (existing != null) {
                            merged[name] = existing.copy(
                                fid = if (existing.fid > 0L) existing.fid else fid,
                                level = maxOf(existing.level, level),
                                exp = maxOf(existing.exp, exp)
                            )
                        } else {
                            merged[name] = FollowedForum(
                                fid = fid,
                                name = name,
                                level = level,
                                exp = exp,
                                status = ForumSignStatus.PENDING,
                                message = "待签到"
                            )
                        }
                    }
                }
                val hasMore = res.optString("has_more", "0") == "1" || res.optInt("has_more", 0) == 1
                if (!hasMore || addedOnPage == 0) break
                page++
                delay(250L)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AuthExpiredException) {
            throw e
        } catch (_: Exception) {
        }

        return merged.values.sortedWith(
            compareByDescending<FollowedForum> { it.level }
                .thenByDescending { it.exp }
                .thenBy { it.name }
        )
    }

    suspend fun signForum(
        forum: FollowedForum,
        bduss: String,
        stoken: String,
        tbs: String
    ): FollowedForum {
        val retryDelays = longArrayOf(1500L, 3000L)
        for (attempt in 0..retryDelays.size) {
            coroutineContext.ensureActive()
            var res = try {
                val base = listOf(
                    "BDUSS" to bduss,
                    "_client_type" to "2",
                    "_client_version" to CLIENT_VERSION,
                    "kw" to forum.name,
                    "tbs" to tbs
                )
                val signedParams = base + ("sign" to computeSign(base, APP_SALT))
                requestJson(
                    url = "$APP_SITE/c/c/forum/sign",
                    method = "POST",
                    formParams = signedParams,
                    timeoutMs = 12000
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

            var errCode = res?.optString("error_code", "0")?.toIntOrNull()
                ?: res?.optInt("error_code", -1) ?: -1

            // Fallback to PC-signed hybrid endpoint if primary failed or returned signature/unknown error
            if (res == null || (errCode != 0 && errCode != 160002 && errCode != 1 && errCode !in setOf(340006, 340008, 300003))) {
                try {
                    val pcBase = listOf(
                        "_client_type" to "20",
                        "_client_version" to CLIENT_VERSION,
                        "kw" to forum.name
                    )
                    val pcParams = pcBase + ("sign" to computeSign(pcBase, PC_SALT))
                    val fallbackRes = requestJson(
                        url = "$APP_SITE/c/c/forum/sign",
                        method = "POST",
                        formParams = pcParams,
                        cookie = buildCookieHeader(bduss, stoken),
                        timeoutMs = 12000
                    )
                    val fbCode = fallbackRes.optString("error_code", "0").toIntOrNull()
                        ?: fallbackRes.optInt("error_code", -1)
                    if (res == null || fbCode == 0 || fbCode == 160002) {
                        res = fallbackRes
                        errCode = fbCode
                    }
                } catch (e2: CancellationException) {
                    throw e2
                } catch (_: Exception) {
                }
            }

            if (res == null) {
                if (attempt < retryDelays.size) {
                    delay(retryDelays[attempt])
                    continue
                }
                return forum.copy(
                    status = ForumSignStatus.FAILED,
                    message = "网络请求失败"
                )
            }

            val errMsg = res.optString("error_msg", "").trim()

            when (errCode) {
                0 -> {
                    val ui = res.optJSONObject("user_info")
                    val bonus = ui?.optString("sign_bonus_point", "0")?.toIntOrNull()
                        ?: ui?.optInt("sign_bonus_point", 0) ?: 0
                    val cont = ui?.optString("cont_sign_num", "0")?.toIntOrNull()
                        ?: ui?.optInt("cont_sign_num", 0) ?: 0
                    val rank = ui?.optString("user_sign_rank", "0")?.toIntOrNull()
                        ?: ui?.optInt("user_sign_rank", 0) ?: 0
                    val msg = buildString {
                        if (bonus > 0) append("+$bonus 经验") else append("签到成功")
                        if (cont > 0) append(" · 连签 $cont 天")
                        if (rank > 0) append(" · 第 $rank 名")
                    }
                    return forum.copy(
                        status = ForumSignStatus.SIGNED,
                        bonusExp = bonus,
                        contSignNum = cont,
                        signRank = rank,
                        message = msg
                    )
                }
                160002 -> {
                    return forum.copy(
                        status = ForumSignStatus.ALREADY_SIGNED,
                        message = "今日已签到"
                    )
                }
                1 -> {
                    throw AuthExpiredException("登录凭证已过期，请重新登录获取 BDUSS。")
                }
                340006, 340008, 300003 -> {
                    return forum.copy(
                        status = ForumSignStatus.SKIPPED,
                        message = errMsg.ifBlank { "该吧当前无法签到（代码 $errCode）" }
                    )
                }
                340011, 110001, 220034, 160004, 160008 -> {
                    if (attempt < retryDelays.size) {
                        delay(retryDelays[attempt])
                        continue
                    }
                    return forum.copy(
                        status = ForumSignStatus.FAILED,
                        message = errMsg.ifBlank { "签到频率受限（代码 $errCode）" }
                    )
                }
                else -> {
                    return forum.copy(
                        status = ForumSignStatus.FAILED,
                        message = errMsg.ifBlank { "签到失败（代码 $errCode）" }
                    )
                }
            }
        }
        return forum.copy(status = ForumSignStatus.FAILED, message = "重试后仍失败")
    }
}
