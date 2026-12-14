package com.tiebatoolbox.android.xgif.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream
import kotlin.coroutines.coroutineContext

object XClient {
    private const val WEB_BEARER =
        "AAAAAAAAAAAAAAAAAAAAANRILgAAAAAAnNwIzUejRCOuH5E6I8xnZz4puTs%3D1Zv7ttfk8LF81IUq16cHjhLTvJu4FA33AGWWjCpTnA"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz"

    private val TWEET_URL_REGEX = Regex(
        """(?<![a-zA-Z0-9_./@-])(?:https?://)?(?:(?:www|mobile|m)\.)?(?:x|twitter)\.com/(?:[a-z0-9_]{1,20}/status(?:es)?|i/web/status|statuses)/([1-9][0-9]{0,19})(?![a-z0-9_])""",
        RegexOption.IGNORE_CASE
    )
    private val VALID_MP4_REGEX = Regex(
        """\Ahttps://video\.twimg\.com/[a-zA-Z0-9_/-]+\.mp4(?:\?[^#\s\\]*)?\z"""
    )
    private val MAIN_JS_REGEX = Regex("""https://abs\.twimg\.com/responsive-web/client-web/main\.[A-Za-z0-9_.-]+\.js""")
    private val GRAPHQL_OP_REGEX = Regex("""queryId:"([A-Za-z0-9_-]+)",operationName:"(TweetResultByRestId|TweetDetail)"""")

    private val GRAPHQL_FEATURES = """{"creator_subscriptions_tweet_preview_api_enabled":true,"communities_web_enable_tweet_community_results_fetch":true,"c9s_tweet_anatomy_moderator_badge_enabled":true,"articles_preview_enabled":true,"responsive_web_edit_tweet_api_enabled":true,"graphql_is_translatable_rweb_tweet_is_translatable_enabled":true,"view_counts_everywhere_api_enabled":true,"longform_notetweets_consumption_enabled":true,"responsive_web_twitter_article_tweet_consumption_enabled":true,"tweet_awards_web_tipping_enabled":false,"creator_subscriptions_quote_tweet_preview_enabled":false,"freedom_of_speech_not_reach_fetch_enabled":true,"standardized_nudges_misinfo":true,"tweet_with_visibility_results_prefer_gql_limited_actions_policy_enabled":true,"rweb_video_timestamps_enabled":true,"longform_notetweets_rich_text_read_enabled":true,"longform_notetweets_inline_media_enabled":true,"responsive_web_enhance_cards_enabled":false,"responsive_web_graphql_exclude_directive_enabled":true,"verified_phone_label_enabled":false,"responsive_web_graphql_skip_user_profile_image_extensions_enabled":false,"responsive_web_graphql_timeline_navigation_enabled":true}"""

    private val FALLBACK_QUERY_IDS = mapOf(
        "TweetResultByRestId" to listOf("Xl5pTA_uao_T6J0W538yAA", "zAz9764BcLZOJ0JU2wrd1A", "7xflPy3-k9a8L5n9X8x4Jg"),
        "TweetDetail" to listOf("nBS-WpgA6ZG0CyNHD517Sg", "xOhkmRac04YFZmOzU9PJHg")
    )

    @Volatile
    private var cachedQueryIds: Map<String, String> = emptyMap()

    @Volatile
    private var cachedQueryIdsAtMs: Long = 0L

    fun parseTweetIds(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        return TWEET_URL_REGEX.findAll(text)
            .map { it.groupValues[1] }
            .filter { it.toLongOrNull() != null }
            .distinct()
            .toList()
    }

    /**
     * Exact JS-equivalent embed token: ((Number(id) / 1e15) * Math.PI).toString(36).replace(/(0+|\.)/g, '')
     */
    fun computeSyndicationToken(id: String): String {
        val x = id.toLong().toDouble() / 1e15 * Math.PI
        val eps = (java.lang.Double.longBitsToDouble(java.lang.Double.doubleToRawLongBits(x) + 1L) - x) / 2.0
        var whole = x.toInt()
        var rem = x - whole
        var currentEps = eps
        val digits = ArrayList<Int>()
        do {
            digits.add(0, whole % 36)
            whole /= 36
        } while (whole > 0)
        while (rem >= currentEps) {
            rem *= 36.0
            currentEps *= 36.0
            val d = rem.toInt()
            digits.add(d)
            rem -= d
            if ((rem > 0.5 || (rem == 0.5 && d % 2 == 1)) && rem + currentEps > 1.0) {
                var i = digits.size - 1
                while (i >= 0 && digits[i] == 35) {
                    digits[i--] = 0
                }
                if (i < 0) digits.add(0, 1) else digits[i]++
                break
            }
        }
        val sb = StringBuilder(digits.size)
        for (d in digits) {
            if (d != 0) sb.append(ALPHABET[d])
        }
        return sb.toString()
    }

    internal fun bestMp4Variant(videoInfo: JSONObject?): String? {
        if (videoInfo == null) return null
        val variants = videoInfo.optJSONArray("variants") ?: return null
        var bestUrl: String? = null
        var bestBitrate = Int.MIN_VALUE
        for (i in 0 until variants.length()) {
            val v = variants.optJSONObject(i) ?: continue
            val url = v.optString("url", "").ifBlank { v.optString("src", "") }
            if (!VALID_MP4_REGEX.matches(url)) continue
            val bitrate = v.optInt("bitrate", 0)
            if (bestUrl == null || bitrate > bestBitrate) {
                bestUrl = url
                bestBitrate = bitrate
            }
        }
        return bestUrl
    }

    internal fun extractGifUrlsFromSyndication(obj: JSONObject, includeQuoted: Boolean, videoMode: Boolean = false): List<String> {
        val mediaType = if (videoMode) "video" else "animated_gif"
        val result = ArrayList<String>()
        val posts = buildList {
            add(obj)
            if (includeQuoted) obj.optJSONObject("quoted_tweet")?.let { add(it) }
        }
        for (post in posts) {
            val links = ArrayList<String?>()
            val details = post.optJSONArray("mediaDetails")
            if (details != null) {
                for (i in 0 until details.length()) {
                    val media = details.optJSONObject(i) ?: continue
                    if (media.optString("type") == mediaType) {
                        links.add(bestMp4Variant(media.optJSONObject("video_info")))
                    }
                }
            }
            val video = post.optJSONObject("video")
            val altType = video?.optString("contentType").orEmpty()
            val useAlt = if (videoMode) {
                altType in setOf("video", "video/mp4", "media") && video?.optBoolean("isGif") != true
            } else altType == "gif"
            if (useAlt && (details == null || details.length() == 0 || links.isNotEmpty())) {
                val alt = bestMp4Variant(video)
                if (links.isEmpty()) links.add(alt)
                else if (links.size == 1 && links[0] == null) links[0] = alt
            }
            for (link in links) {
                if (link == null) {
                    if (videoMode) continue
                    throw IOException("已检测到动图，但预览缺少可下载的 MP4。")
                }
                if (link !in result) result.add(link)
            }
        }
        return result
    }

    internal fun extractGifUrlsFromGraphql(root: JSONObject, targetTweetId: String, includeQuoted: Boolean, videoMode: Boolean = false): List<String> {
        return readTweet(root, targetTweetId, includeQuoted, videoMode) ?: throw IOException("未取得目标帖，无法确认媒体。")
    }

    // Null means no matching post. An empty list means a real post with no selected media.
    internal fun readTweet(root: JSONObject, targetTweetId: String, includeQuoted: Boolean, videoMode: Boolean = false): List<String>? {
        val result = LinkedHashSet<String>()
        fun matchesTarget(item: JSONObject): Boolean {
            val obj = item.optJSONObject("tweet") ?: item
            val kind = obj.optString("__typename")
            if (kind == "TweetUnavailable" || kind == "TweetTombstone") {
                throw IOException("X 返回帖子不可用或不可见，请在 X 网页确认访问权限。")
            }
            val legacy = obj.optJSONObject("legacy") ?: obj
            val id = obj.optString("rest_id").ifBlank { legacy.optString("id_str") }
            return id == targetTweetId && (obj.optJSONObject("legacy") != null ||
                legacy.has("extended_entities") || legacy.has("full_text") || legacy.has("text"))
        }

        fun extractFromTweetObject(tweetObj: JSONObject?, allowQuoted: Boolean) {
            if (tweetObj == null) return
            val unwrapped = if (tweetObj.optString("__typename") == "TweetWithVisibilityResults") {
                tweetObj.optJSONObject("tweet") ?: tweetObj
            } else {
                tweetObj
            }
            val legacy = unwrapped.optJSONObject("legacy") ?: unwrapped
            val extMedia = legacy.optJSONObject("extended_entities")?.optJSONArray("media")
                ?: legacy.optJSONObject("entities")?.optJSONArray("media")
            if (extMedia != null) {
                for (i in 0 until extMedia.length()) {
                    val m = extMedia.optJSONObject(i) ?: continue
                    if (videoMode && m.optString("type") == "video") {
                        bestMp4Variant(m.optJSONObject("video_info"))?.let { result.add(it) }
                    } else if (!videoMode && m.optString("type") == "animated_gif") {
                        result.add(bestMp4Variant(m.optJSONObject("video_info"))
                            ?: throw IOException("X 返回了动图，但没有可用的 MP4 地址。"))
                    }
                }
            }
            if (allowQuoted) {
                val quoted = unwrapped.optJSONObject("quoted_status_result")?.optJSONObject("result")
                    ?: legacy.optJSONObject("quoted_status")
                extractFromTweetObject(quoted, allowQuoted = false)
            }
        }

        // Case 1: TweetResultByRestId -> data.tweetResult.result
        val directResult = root.optJSONObject("data")?.optJSONObject("tweetResult")?.optJSONObject("result")
        if (directResult != null) {
            if (!matchesTarget(directResult)) return null
            extractFromTweetObject(directResult, includeQuoted)
            return result.toList()
        }

        // Case 2: v1.1 statuses/show.json
        if (root.has("extended_entities") || root.has("id_str")) {
            if (!matchesTarget(root)) return null
            extractFromTweetObject(root, includeQuoted)
            return result.toList()
        }

        // Case 3: TweetDetail timeline instructions
        val instructions = root.optJSONObject("data")
            ?.optJSONObject("threaded_conversation_with_injections_v2")
            ?.optJSONArray("instructions")
        if (instructions != null) {
            for (i in 0 until instructions.length()) {
                val entries = instructions.optJSONObject(i)?.optJSONArray("entries") ?: continue
                for (j in 0 until entries.length()) {
                    val itemContent = entries.optJSONObject(j)
                        ?.optJSONObject("content")
                        ?.optJSONObject("itemContent") ?: continue
                    val tweetRes = itemContent.optJSONObject("tweet_results")?.optJSONObject("result") ?: continue
                    val unwrapped = if (tweetRes.optString("__typename") == "TweetWithVisibilityResults") {
                        tweetRes.optJSONObject("tweet") ?: tweetRes
                    } else tweetRes
                    val restId = unwrapped.optString("rest_id", "")
                        .ifBlank { unwrapped.optJSONObject("legacy")?.optString("id_str", "").orEmpty() }
                    if (restId == targetTweetId && matchesTarget(unwrapped)) {
                        extractFromTweetObject(unwrapped, includeQuoted)
                        return result.toList()
                    }
                }
            }
        }
        return null
    }

    private fun readStreamBytes(stream: InputStream, encoding: String?, maxBytes: Long): ByteArray {
        val wrapped = when {
            encoding.equals("gzip", ignoreCase = true) -> GZIPInputStream(stream)
            encoding.equals("deflate", ignoreCase = true) -> InflaterInputStream(stream)
            else -> stream
        }
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        wrapped.use { s ->
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > maxBytes) throw IOException("响应体积超出限制。")
            }
        }
        return out.toByteArray()
    }

    private data class HttpResponseData(val code: Int, val body: String, val setCookies: List<String>)

    private suspend fun httpGet(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Long = 4L * 1024L * 1024L,
        timeoutMs: Int = 20000
    ): HttpResponseData = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json, text/plain, */*")
            setRequestProperty("Accept-Encoding", "gzip, deflate")
            setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            for ((k, v) in headers) setRequestProperty(k, v)
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val bytes = if (stream != null) readStreamBytes(stream, conn.contentEncoding, maxBytes) else ByteArray(0)
            val cookies = conn.headerFields
                .filterKeys { it.equals("Set-Cookie", ignoreCase = true) }
                .values
                .flatten()
            HttpResponseData(code, String(bytes, Charsets.UTF_8), cookies)
        } finally {
            conn.disconnect()
        }
    }

    private fun authHeaders(account: XAccount): Map<String, String> = mapOf(
        "Authorization" to "Bearer $WEB_BEARER",
        "Cookie" to "auth_token=${account.authToken}; ct0=${account.ct0}",
        "x-csrf-token" to account.ct0,
        "x-twitter-auth-type" to "OAuth2Session",
        "x-twitter-active-user" to "yes",
        "x-twitter-client-language" to "zh-cn",
        "Origin" to "https://x.com",
        "Referer" to "https://x.com/"
    )

    // Only called after the first-party X web page shows signed-in navigation.
    internal fun webAccount(auth: String, csrf: String, proof: XWebProof): XAccount {
        require(auth.isNotBlank() && csrf.isNotBlank())
        return XAccount(auth, csrf, proof.handle, accountTime())
    }

    private fun accountTime() = Instant.now().atOffset(ZoneOffset.ofHours(8))
        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))

    internal fun accountResponse(candidate: XAccount, code: Int, body: String): XAccount {
        when (code) {
            401 -> throw IOException("X 未接受当前会话（HTTP 401），请重新网页登录。")
            403 -> throw IOException("X 拒绝校验（HTTP 403），请在 X 网页确认账号状态。")
            404 -> return candidate.copy(temporary = true, screenName = "", updatedAt = "")
            429 -> throw IOException("X 暂时限制请求（HTTP 429），请稍后再试。")
            !in 200..299 -> throw IOException("账号校验服务异常（HTTP $code），请稍后再试。")
        }
        val obj = runCatching { JSONObject(body) }.getOrNull()
        val name = obj?.opt("screen_name") as? String
        if (name == null || !Regex("[a-zA-Z0-9_]{1,15}").matches(name) ||
            obj.has("errors") || obj.has("error")) {
            throw IOException("X 未返回有效账号信息，请使用网页登录。")
        }
        return candidate.copy(screenName = name, updatedAt = accountTime(), temporary = false)
    }

    suspend fun verifyAccount(rawAuthToken: String, rawCt0: String): XAccount {
        var ct0 = rawCt0.trim()
        if (ct0.isEmpty()) {
            // Try to obtain ct0 cookie automatically from x.com using auth_token
            val resp = runCatching {
                httpGet(
                    url = "https://x.com/home",
                    headers = mapOf("Cookie" to "auth_token=$rawAuthToken"),
                    maxBytes = 2L * 1024L * 1024L
                )
            }.getOrNull()
            val setCookieJoined = resp?.setCookies?.joinToString("; ").orEmpty()
            val extracted = Regex("(?:^|[;\\s,])ct0=([^;\\s]+)").find(setCookieJoined)?.groupValues?.get(1).orEmpty()
            ct0 = extracted
        }
        if (ct0.isEmpty()) {
            throw IOException("缺少 ct0 令牌，请粘贴完整 Cookie（含 auth_token 和 ct0）或使用「网页登录」。")
        }
        val candidate = XAccount(authToken = rawAuthToken.trim(), ct0 = ct0)
        val resp = httpGet(
            url = "https://api.x.com/1.1/account/settings.json",
            headers = authHeaders(candidate)
        )
        return accountResponse(candidate, resp.code, resp.body)
    }

    private suspend fun discoverQueryIds(forceRefresh: Boolean = false): Map<String, String> {
        val now = System.currentTimeMillis()
        if (!forceRefresh && cachedQueryIds.isNotEmpty() && now - cachedQueryIdsAtMs < 12L * 3600L * 1000L) {
            return cachedQueryIds
        }
        return try {
            val htmlResp = httpGet("https://x.com/home", maxBytes = 2L * 1024L * 1024L, timeoutMs = 15000)
            val jsUrl = MAIN_JS_REGEX.find(htmlResp.body)?.value ?: return cachedQueryIds
            val jsResp = httpGet(jsUrl, maxBytes = 12L * 1024L * 1024L, timeoutMs = 20000)
            val found = LinkedHashMap<String, String>()
            for (m in GRAPHQL_OP_REGEX.findAll(jsResp.body)) {
                found[m.groupValues[2]] = m.groupValues[1]
            }
            if (found.isNotEmpty()) {
                cachedQueryIds = found
                cachedQueryIdsAtMs = now
            }
            found
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            cachedQueryIds
        }
    }

    suspend fun fetchGifUrlsGuest(tweetId: String, includeQuoted: Boolean, videoMode: Boolean = false): List<String> {
        val url = "https://cdn.syndication.twimg.com/tweet-result?id=$tweetId&token=${computeSyndicationToken(tweetId)}"
        var lastError: Exception? = null
        for (attempt in 0..1) {
            coroutineContext.ensureActive()
            try {
                val resp = httpGet(url, maxBytes = 2L * 1024L * 1024L)
                if (resp.code == 429) throw IOException("X 接口请求过于频繁（HTTP 429），请稍后再试。")
                if (resp.code in 400..499) {
                    throw IOException("公开预览不可访问（HTTP ${resp.code}），帖子可能已删除或需登录查看。")
                }
                if (resp.code !in 200..299) {
                    throw IOException("公开预览响应异常（HTTP ${resp.code}）。")
                }
                val obj = JSONObject(resp.body)
                if (obj.optString("id_str") != tweetId || obj.optString("__typename") != "Tweet") {
                    throw IOException("公开预览不可用（帖子可能受限或需要登录，可切换至账号模式）。")
                }
                return extractGifUrlsFromSyndication(obj, includeQuoted, videoMode)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: IOException) {
                lastError = e
                if (attempt == 0 && e.message?.contains("HTTP 4") != true && e.message?.contains("需要登录") != true) {
                    delay(1000L)
                    continue
                }
                throw e
            }
        }
        throw lastError ?: IOException("读取公开推文失败。")
    }

    suspend fun fetchGifUrlsAuthenticated(
        tweetId: String,
        account: XAccount,
        includeQuoted: Boolean,
        videoMode: Boolean = false,
        onPublicFallback: () -> Unit = {}
    ): List<String> {
        val headers = authHeaders(account)
        val discovered = discoverQueryIds()
        val featuresEnc = URLEncoder.encode(GRAPHQL_FEATURES, "UTF-8")

        // 1. Try TweetResultByRestId GraphQL (dynamic queryId first, then fallbacks)
        val restIds = buildList {
            discovered["TweetResultByRestId"]?.let { add(it) }
            addAll(FALLBACK_QUERY_IDS["TweetResultByRestId"].orEmpty())
        }.distinct()
        val restVars = URLEncoder.encode(
            """{"tweetId":"$tweetId","withCommunity":false,"includePromotedContent":false,"withVoice":false}""",
            "UTF-8"
        )
        suspend fun read(url: String): List<String>? {
            coroutineContext.ensureActive()
            val reply = try { httpGet(url, headers = headers) } catch (e: IOException) {
                coroutineContext.ensureActive()
                throw IOException("连接 X 失败，请检查网络后重试。", e)
            }
            when (reply.code) {
                401, 403 -> throw IOException("X 拒绝账号请求（HTTP ${reply.code}），请检查网页登录。")
                429 -> throw IOException("X 接口限流（HTTP 429），请稍后再试。")
                !in 200..299 -> return null
            }
            val body = runCatching { JSONObject(reply.body) }.getOrNull() ?: return null
            return readTweet(body, tweetId, includeQuoted, videoMode)
        }

        for (qid in restIds) {
            read("https://x.com/i/api/graphql/$qid/TweetResultByRestId?variables=$restVars&features=$featuresEnc")?.let { return it }
        }

        // 2. Try TweetDetail GraphQL if TweetResultByRestId returned empty/404
        val detailIds = buildList {
            discovered["TweetDetail"]?.let { add(it) }
            addAll(FALLBACK_QUERY_IDS["TweetDetail"].orEmpty())
        }.distinct()
        val detailVars = URLEncoder.encode(
            """{"focalTweetId":"$tweetId","with_rux_injections":false,"includePromotedContent":false,"withCommunity":true,"withQuickPromoteEligibilityTweetFields":false,"withBirdwatchNotes":false,"withVoice":false}""",
            "UTF-8"
        )
        for (qid in detailIds) {
            read("https://x.com/i/api/graphql/$qid/TweetDetail?variables=$detailVars&features=$featuresEnc")?.let { return it }
        }
        read("https://api.x.com/1.1/statuses/show.json?id=$tweetId&tweet_mode=extended&include_ext_alt_text=true")?.let { return it }
        val guest = fetchGifUrlsGuest(tweetId, includeQuoted, videoMode)
        onPublicFallback()
        return guest
    }

    suspend fun downloadMp4(
        url: String,
        destFile: File,
        maxBytes: Long = 128L * 1024L * 1024L
    ) = withContext(Dispatchers.IO) {
        if (!VALID_MP4_REGEX.matches(url)) {
            throw IOException("不支持的媒体下载地址。")
        }
        for (attempt in 0..1) {
            coroutineContext.ensureActive()
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20000
                readTimeout = 25000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "*/*")
            }
            try {
                val code = conn.responseCode
                if (code == 429) throw IOException("媒体服务器限流（HTTP 429），请稍后再试。")
                if (code !in 200..299) throw IOException("下载 MP4 失败（HTTP $code）。")
                val expectedLen = conn.contentLengthLong
                if (expectedLen > maxBytes) throw IOException("媒体文件超过 128 MB 上限。")
                var total = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(destFile).use { output ->
                        val buf = ByteArray(32768)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > maxBytes) throw IOException("媒体文件超过 128 MB 上限，已停止。")
                            output.write(buf, 0, n)
                        }
                    }
                }
                if (total < 12L || (expectedLen >= 0L && expectedLen != total)) {
                    throw IOException("下载不完整，请重试。")
                }
                // Validate MP4 'ftyp' box signature at byte offset 4
                val header = ByteArray(8)
                destFile.inputStream().use { it.read(header) }
                if (String(header, 4, 4, Charsets.US_ASCII) != "ftyp") {
                    throw IOException("下载的文件不是有效的 MP4 文件。")
                }
                return@withContext
            } catch (cancel: CancellationException) {
                destFile.delete()
                throw cancel
            } catch (e: IOException) {
                destFile.delete()
                if (attempt == 0 && e.message?.contains("HTTP 4") != true && e.message?.contains("128 MB") != true && e.message?.contains("限流") != true) {
                    delay(1200L)
                    continue
                }
                throw e
            } finally {
                conn.disconnect()
            }
        }
    }
}
