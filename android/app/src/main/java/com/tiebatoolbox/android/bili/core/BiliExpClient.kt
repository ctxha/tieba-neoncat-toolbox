package com.tiebatoolbox.android.bili.core

import com.tiebatoolbox.android.TaskGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.GZIPInputStream

object BiliExpClient {
    private const val API_BASE = "https://api.bilibili.com"
    private const val ACCOUNT_REFERER = "https://account.bilibili.com/account/home"
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private data class HttpResponse(
        val status: Int,
        val body: String,
        val setCookies: List<String>
    )

    private fun originFromReferer(referer: String): String {
        return try {
            val u = URL(referer)
            val portPart = if (u.port > 0 && u.port != u.defaultPort) ":${u.port}" else ""
            "${u.protocol}://${u.host}$portPart"
        } catch (_: Exception) {
            "https://www.bilibili.com"
        }
    }

    private fun httpRequest(
        url: String,
        cookie: String,
        method: String = "GET",
        form: Map<String, String>? = null,
        referer: String = "https://www.bilibili.com/",
        accept: String = "application/json, text/plain, */*"
    ): HttpResponse {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Referer", referer)
            if (method.equals("POST", ignoreCase = true)) {
                setRequestProperty("Origin", originFromReferer(referer))
            }
            setRequestProperty("Accept", accept)
            setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
            setRequestProperty("Accept-Encoding", "gzip")
            setRequestProperty("Cookie", cookie)
        }
        try {
            if (form != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                val body = form.entries.joinToString("&") { (k, v) ->
                    "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
                }.toByteArray(Charsets.UTF_8)
                conn.setFixedLengthStreamingMode(body.size)
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val setCookies = conn.headerFields.entries
                .filter { (k, _) -> k != null && k.equals("Set-Cookie", ignoreCase = true) }
                .flatMap { it.value.orEmpty() }
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream != null) {
                val enc = conn.contentEncoding.orEmpty().lowercase()
                val input = if (enc.contains("gzip")) GZIPInputStream(stream) else stream
                input.use { s ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = s.read(buf)
                        if (n <= 0) break
                        if (out.size() + n > 8 * 1024 * 1024) throw IOException("B 站响应过大。")
                        out.write(buf, 0, n)
                    }
                    out.toString("UTF-8")
                }
            } else ""
            return HttpResponse(code, text, setCookies)
        } finally {
            conn.disconnect()
        }
    }

    private fun requestJson(
        url: String,
        cookie: String,
        method: String = "GET",
        form: Map<String, String>? = null,
        referer: String = "https://www.bilibili.com/"
    ): JSONObject {
        val resp = httpRequest(url, cookie, method, form, referer)
        if (resp.status !in 200..299) {
            throw IOException("HTTP ${resp.status} 请求失败")
        }
        return JSONObject(resp.body)
    }

    private fun ensureDeviceCookies(cookie: String): String {
        var current = cookie
        val needHomeCookies = BiliCookieParser.extractValue(current, "buvid3").isEmpty() ||
            BiliCookieParser.extractValue(current, "b_nut").isEmpty()
        if (needHomeCookies) {
            runCatching {
                val resp = httpRequest(
                    "https://www.bilibili.com/",
                    current,
                    accept = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
                )
                val harvested = BiliCookieParser.extractSetCookiePairs(resp.setCookies)
                if (harvested.isNotEmpty()) {
                    // Keep user's auth cookies authoritative while adding missing device cookies
                    current = BiliCookieParser.mergeCookies(harvested, current)
                }
            }
        }

        val hasB3 = BiliCookieParser.extractValue(current, "buvid3").isNotEmpty()
        val hasB4 = BiliCookieParser.extractValue(current, "buvid4").isNotEmpty()
        if (!hasB3 || !hasB4) {
            runCatching {
                val res = requestJson("$API_BASE/x/frontend/finger/spi", current)
                if (res.optInt("code", -1) == 0) {
                    val data = res.optJSONObject("data")
                    val b3 = data?.optString("b_3", "").orEmpty()
                    val b4 = data?.optString("b_4", "").orEmpty()
                    val extra = buildList {
                        if (!hasB3 && b3.isNotEmpty()) add("buvid3=$b3")
                        if (!hasB4 && b4.isNotEmpty()) add("buvid4=$b4")
                    }.joinToString("; ")
                    if (extra.isNotEmpty()) {
                        current = BiliCookieParser.mergeCookies(current, extra)
                    }
                }
            }
        }

        if (BiliCookieParser.extractValue(current, "b_nut").isEmpty()) {
            val nowSec = System.currentTimeMillis() / 1000L
            current = BiliCookieParser.mergeCookies(current, "b_nut=$nowSec")
        }
        return current
    }

    suspend fun fetchStatus(cookie: String): BiliAccountStatus = withContext(Dispatchers.IO) {
        val effectiveCookie = ensureDeviceCookies(cookie)
        val navRes = requestJson("$API_BASE/x/web-interface/nav", effectiveCookie)
        val navCode = navRes.optInt("code", -1)
        val navData = navRes.optJSONObject("data")
        if (navCode != 0 || navData == null || !navData.optBoolean("isLogin", false)) {
            return@withContext BiliAccountStatus(
                isLogin = false,
                navCode = navCode,
                navMessage = navRes.optString("message", "未登录或 Cookie 已失效")
            )
        }

        val rewardRes = runCatching {
            requestJson("$API_BASE/x/member/web/exp/reward", effectiveCookie, referer = ACCOUNT_REFERER)
        }.getOrNull()
        val rewardCode = rewardRes?.optInt("code", -1) ?: -1
        val rewardMessage = rewardRes?.optString("message", "").orEmpty()
        var rewardData = if (rewardRes != null && rewardCode == 0) {
            rewardRes.optJSONObject("data")
        } else null

        // Fallback to legacy account reward endpoint if primary endpoint returned non-zero
        var legacyRewardData: JSONObject? = null
        if (rewardData == null) {
            val legacyRes = runCatching {
                requestJson("https://account.bilibili.com/home/reward", effectiveCookie, referer = ACCOUNT_REFERER)
            }.getOrNull()
            if (legacyRes != null && legacyRes.optInt("code", -1) == 0) {
                legacyRewardData = legacyRes.optJSONObject("data")
            }
        }

        val todayCoinRes = runCatching {
            requestJson("$API_BASE/x/web-interface/coin/today/exp", effectiveCookie, referer = ACCOUNT_REFERER)
        }.getOrNull()
        val logRes = runCatching {
            requestJson("$API_BASE/x/member/web/exp/log", effectiveCookie, referer = ACCOUNT_REFERER)
        }.getOrNull()

        val todayCoinExp = if (todayCoinRes != null && todayCoinRes.optInt("code", -1) == 0) {
            todayCoinRes.optInt("data", 0)
        } else 0

        val logEntries = ArrayList<Triple<String, String, Int>>()
        if (logRes != null && logRes.optInt("code", -1) == 0) {
            val arr = logRes.optJSONObject("data")?.optJSONArray("list")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    logEntries.add(
                        Triple(
                            o.optString("time", ""),
                            o.optString("reason", ""),
                            o.optInt("delta", 0)
                        )
                    )
                }
            }
        }
        val logSummary = BiliHelpers.summarizeTodayExpLog(logEntries, BiliTime.todayBeijingDate())

        val rewardCoin = when {
            rewardData != null && rewardData.has("coins") -> rewardData.optInt("coins", 0)
            rewardData != null -> rewardData.optInt("coin", 0)
            legacyRewardData != null -> legacyRewardData.optInt("coins_av", 0)
            else -> 0
        }
        val coinExp = maxOf(rewardCoin, todayCoinExp, logSummary.coinExp).coerceIn(0, 50)

        val reward = BiliRewardStatus(
            login = (rewardData?.optBoolean("login", false) == true) ||
                (legacyRewardData?.optBoolean("login", false) == true) ||
                logSummary.login,
            watch = (rewardData?.optBoolean("watch", false) == true) ||
                (legacyRewardData?.optBoolean("watch_av", false) == true) ||
                logSummary.watch,
            share = (rewardData?.optBoolean("share", false) == true) ||
                (legacyRewardData?.optBoolean("share_av", false) == true) ||
                logSummary.share,
            coinExp = coinExp,
            coinHistoryKnown = knownCoinExp(todayCoinRes) != null
        )

        val levelObj = navData.optJSONObject("level_info")
        val currentLevel = levelObj?.optInt("current_level", 0) ?: 0
        val currentExp = levelObj?.optInt("current_exp", 0) ?: 0
        val nextExpRaw = levelObj?.opt("next_exp")?.toString()
        val stats = BiliHelpers.computeLevelStats(currentLevel, currentExp, nextExpRaw, reward)

        BiliAccountStatus(
            isLogin = true,
            mid = navData.optLong("mid", 0L),
            uname = navData.optString("uname", "B站用户").ifBlank { "B站用户" },
            money = navData.optDouble("money", 0.0),
            reward = reward,
            stats = stats,
            navCode = 0,
            navMessage = "OK",
            rewardCode = if (rewardData != null || legacyRewardData != null) 0 else rewardCode,
            rewardMessage = if (rewardData != null || legacyRewardData != null) "OK" else rewardMessage
        )
    }

    private fun triggerDailyLogin(cookie: String): Boolean {
        val htmlAccept = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        val homeOk = runCatching {
            httpRequest("https://www.bilibili.com/", cookie, accept = htmlAccept).status in 200..299
        }.getOrDefault(false)
        val mobileOk = runCatching {
            httpRequest("https://m.bilibili.com/", cookie, referer = "https://m.bilibili.com/", accept = htmlAccept).status in 200..299
        }.getOrDefault(false)
        val navOk = runCatching {
            requestJson("$API_BASE/x/web-interface/nav", cookie).optInt("code", -1) == 0
        }.getOrDefault(false)
        val statOk = runCatching {
            requestJson("$API_BASE/x/web-interface/nav/stat", cookie).optInt("code", -1) == 0
        }.getOrDefault(false)
        val accOk = runCatching {
            requestJson("$API_BASE/x/member/web/account", cookie, referer = ACCOUNT_REFERER).optInt("code", -1) == 0
        }.getOrDefault(false)
        val myInfoOk = runCatching {
            requestJson("$API_BASE/x/space/myinfo", cookie, referer = "https://space.bilibili.com/").optInt("code", -1) == 0
        }.getOrDefault(false)
        val dynamicOk = runCatching {
            requestJson(
                "$API_BASE/x/polymer/web-dynamic/v1/feed/all?type=all",
                cookie,
                referer = "https://t.bilibili.com/"
            ).optInt("code", -1) == 0
        }.getOrDefault(false)
        return homeOk || mobileOk || navOk || statOk || accOk || myInfoOk || dynamicOk
    }

    private fun reportWatchVideo(
        v: BiliVideoCandidate,
        mid: Long,
        cookie: String,
        csrf: String,
        playedSeconds: Int
    ): Pair<Boolean, String> {
        val videoRef = "https://www.bilibili.com/video/${v.bvid}/"
        val nowSec = System.currentTimeMillis() / 1000L

        // Best-effort initial play click event (mirrors Bilibili Web player start)
        runCatching {
            requestJson(
                "$API_BASE/x/click-interface/click/web/h5",
                cookie,
                method = "POST",
                form = mapOf(
                    "aid" to v.aid.toString(),
                    "cid" to v.cid.toString(),
                    "bvid" to v.bvid,
                    "part" to "1",
                    "mid" to mid.toString(),
                    "ftime" to (nowSec - playedSeconds - 2).toString(),
                    "stime" to (nowSec - playedSeconds).toString(),
                    "type" to "3",
                    "sub_type" to "0",
                    "csrf" to csrf
                ),
                referer = videoRef
            )
        }

        // 1. Report watch history (primary trigger for Bilibili daily +5 watch EXP)
        val histResult = runCatching {
            requestJson(
                "$API_BASE/x/v2/history/report",
                cookie,
                method = "POST",
                form = mapOf(
                    "aid" to v.aid.toString(),
                    "cid" to v.cid.toString(),
                    "progress" to playedSeconds.toString(),
                    "type" to "3",
                    "platform" to "pc",
                    "csrf" to csrf
                ),
                referer = videoRef
            )
        }
        val histCode = histResult.getOrNull()?.optInt("code", -1) ?: -1
        val histOk = histCode == 0

        // 2. Also send web playback heartbeat so both server pipelines receive the watch signal
        val hbResult = runCatching {
            requestJson(
                "$API_BASE/x/click-interface/web/heartbeat",
                cookie,
                method = "POST",
                form = mapOf(
                    "aid" to v.aid.toString(),
                    "cid" to v.cid.toString(),
                    "bvid" to v.bvid,
                    "mid" to mid.toString(),
                    "played_time" to playedSeconds.toString(),
                    "real_played_time" to playedSeconds.toString(),
                    "realtime" to playedSeconds.toString(),
                    "start_ts" to (nowSec - playedSeconds).toString(),
                    "type" to "3",
                    "dt" to "2",
                    "play_type" to "0",
                    "csrf" to csrf
                ),
                referer = videoRef
            )
        }
        val hbCode = hbResult.getOrNull()?.optInt("code", -1) ?: -1
        val hbOk = hbCode == 0

        val detail = buildString {
            append("history:")
            append(if (histOk) "OK" else histResult.exceptionOrNull()?.message ?: "code=$histCode")
            append(", heartbeat:")
            append(if (hbOk) "OK" else hbResult.exceptionOrNull()?.message ?: "code=$hbCode")
        }
        return (histOk || hbOk) to detail
    }

    private fun getCandidateVideos(
        cookie: String,
        currentMid: Long,
        customBvids: String,
        onLog: (String, String) -> Unit
    ): List<BiliVideoCandidate> {
        val customList = ArrayList<BiliVideoCandidate>()
        val popularList = ArrayList<BiliVideoCandidate>()
        val seenAids = HashSet<Long>()

        fun addTo(target: MutableList<BiliVideoCandidate>, o: JSONObject?) {
            if (o == null) return
            val aid = o.optLong("aid", 0L)
            val bvid = o.optString("bvid", "")
            val cid = o.optLong("cid", 0L)
            if (aid <= 0L || bvid.isBlank() || cid <= 0L) return
            if (!seenAids.add(aid)) return
            val ownerMid = o.optJSONObject("owner")?.optLong("mid", -1L) ?: -1L
            target.add(
                BiliVideoCandidate(
                    aid = aid,
                    bvid = bvid,
                    cid = cid,
                    title = o.optString("title", bvid).ifBlank { bvid },
                    copyright = o.optInt("copyright", 1),
                    isSelf = currentMid > 0L && ownerMid == currentMid
                )
            )
        }

        for (bvid in BiliHelpers.parseBvids(customBvids)) {
            try {
                val res = requestJson(
                    "$API_BASE/x/web-interface/view?bvid=${URLEncoder.encode(bvid, "UTF-8")}",
                    cookie
                )
                if (res.optInt("code", -1) == 0) {
                    addTo(customList, res.optJSONObject("data"))
                } else {
                    onLog("warn", "自定义视频 $bvid 获取失败：${res.optString("message")}")
                }
            } catch (e: Exception) {
                onLog("warn", "自定义视频 $bvid 请求异常：${e.message}")
            }
        }

        try {
            val pop = requestJson("$API_BASE/x/web-interface/popular?ps=30&pn=1", cookie)
            if (pop.optInt("code", -1) == 0) {
                val list = pop.optJSONObject("data")?.optJSONArray("list")
                if (list != null) {
                    for (i in 0 until list.length()) {
                        addTo(popularList, list.optJSONObject(i))
                    }
                }
            } else {
                onLog("warn", "获取热门视频失败：${pop.optString("message")}")
            }
        } catch (e: Exception) {
            onLog("warn", "获取热门视频异常：${e.message}")
        }

        // Avoid hammering the top 3 mega-viral popular videos first (most prone to -403 anti-bot risk control)
        val reorderedPopular = if (popularList.size > 5) {
            val rest = popularList.drop(3).shuffled()
            rest + popularList.take(3)
        } else {
            popularList.shuffled()
        }

        return customList + reorderedPopular
    }

    internal fun knownCoinExp(response: JSONObject?): Int? {
        if (response == null || response.optInt("code", -1) != 0) return null
        return response.opt("data")?.toString()?.toIntOrNull()?.takeIf { it in 0..50 && it % 10 == 0 }
    }

    suspend fun runDailyTasks(
        account: BiliAccount,
        config: BiliExpConfig,
        onLogStep: (BiliStepLog) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): BiliRunResult = TaskGate.once("bili:${account.id}") {
        runOnce(account, config, onLogStep, isCancelled)
    }

    private suspend fun runOnce(
        account: BiliAccount, config: BiliExpConfig, onLogStep: (BiliStepLog) -> Unit,
        stopped: () -> Boolean
    ): BiliRunResult = withContext(Dispatchers.IO) {
        val taskContext = coroutineContext
        fun isCancelled(): Boolean {
            taskContext.ensureActive()
            return stopped()
        }
        val cfg = config.clamped()
        val logs = ArrayList<BiliStepLog>()
        fun log(level: String, msg: String) {
            val item = BiliStepLog(level = level, message = msg)
            logs.add(item)
            onLogStep(item)
        }

        val effectiveCookie = ensureDeviceCookies(account.cookie)
        val initial = fetchStatus(effectiveCookie)
        if (!initial.isLogin) {
            throw IOException("B站 Cookie 已失效或未登录（${initial.navMessage}），请重新登录。")
        }

        log(
            "info",
            "账号 ${initial.uname} (Lv.${initial.stats.currentLevel}) · 硬币 ${"%.1f".format(initial.money)} · 今日已获 ${initial.stats.todayExp}/65 EXP"
        )
        if (initial.rewardCode != 0) {
            log("warn", "每日奖励状态接口返回异常 (${initial.rewardCode}: ${initial.rewardMessage})，已回退使用经验明细核验。")
        }

        var reward = initial.reward
        var loginConfirmed = reward.login
        var didWrite = false
        var coinsTossed = 0
        var watchedAid: Long? = null

        // 1. Daily login (+5)
        if (!isCancelled()) {
            if (reward.login) {
                log("success", "每日登录任务 (+5 经验) 已完成。")
            } else {
                log("info", "每日登录尚未入账，正在主动触发主页/空间/动态接口…")
                if (triggerDailyLogin(effectiveCookie)) didWrite = true
                delay(1400L)
                val afterLogin = runCatching { fetchStatus(effectiveCookie) }.getOrNull()
                if (afterLogin?.reward?.login == true) {
                    reward = afterLogin.reward
                    loginConfirmed = true
                    log("success", "每日登录任务 (+5 经验) 已确认到账。")
                } else {
                    log("warn", "每日登录经验暂未实时入账，零点前后 B 站常有数秒至数分钟结算延迟。")
                }
            }
        }

        val alreadyCoined = maxOf(initial.reward.coinsTossedToday, reward.coinsTossedToday)
        val needWatch = cfg.enableWatch && !reward.watch
        val needShare = cfg.enableShare && !reward.share
        val canConfirm = initial.reward.coinHistoryKnown || reward.coinHistoryKnown
        val needCoins = if (canConfirm) (cfg.targetCoins - alreadyCoined).coerceAtLeast(0) else 0

        var candidates = emptyList<BiliVideoCandidate>()
        if (!isCancelled() && (needWatch || needShare || needCoins > 0)) {
            candidates = getCandidateVideos(effectiveCookie, initial.mid, cfg.customBvids, ::log)
            if (candidates.isEmpty()) {
                log("error", "未能获取到可用视频列表，请检查网络或填写自定义 BV 号。")
            }
        }

        // 2. Watch video (+5): report both watch history + web heartbeat, verify credit, retry 2nd video if needed
        if (!isCancelled()) {
            when {
                !cfg.enableWatch -> log("info", "已跳过观看视频任务（开关关闭）。")
                reward.watch -> log("success", "每日观看视频任务 (+5 经验) 已完成。")
                candidates.isNotEmpty() -> {
                    val watchPool = candidates.take(2)
                    var watchCredited = false
                    var watchApiAccepted = false
                    for ((idx, v) in watchPool.withIndex()) {
                        if (isCancelled()) break
                        val playedSec = if (idx == 0) 30 else 45
                        watchedAid = v.aid
                        log(
                            "info",
                            if (idx == 0) "正在上报观看历史与播放心跳：${v.bvid}"
                            else "首次观看暂未实时入账，切换视频重试观看：${v.bvid}"
                        )
                        val (ok, detail) = reportWatchVideo(v, initial.mid, effectiveCookie, account.csrf, playedSec)
                        if (ok) {
                            didWrite = true
                            watchApiAccepted = true
                            delay(1200L)
                            val afterWatch = runCatching { fetchStatus(effectiveCookie) }.getOrNull()
                            if (afterWatch?.reward?.watch == true) {
                                reward = afterWatch.reward
                                if (!loginConfirmed && reward.login) {
                                    loginConfirmed = true
                                    log("success", "每日登录任务 (+5 经验) 已确认到账。")
                                }
                                watchCredited = true
                                log("success", "观看视频成功并确认到账 (${v.bvid})，+5 经验。")
                                break
                            }
                            if (idx + 1 < watchPool.size) {
                                delay(1000L)
                            }
                        } else {
                            log("warn", "观看上报失败 (${v.bvid}, $detail)")
                            if (idx + 1 < watchPool.size) {
                                delay(1000L)
                            }
                        }
                    }
                    if (!watchCredited && !isCancelled()) {
                        if (watchApiAccepted) {
                            log("warn", "观看历史与心跳均已上报，但 B 站暂未实时发放 +5 经验（可能处于零点延迟或账号已暂停观看历史，请稍后刷新查看）。")
                        } else {
                            log("error", "观看视频上报均未成功，请检查网络或重新登录 B 站。")
                        }
                    }
                    if (!isCancelled() && (needShare || needCoins > 0)) {
                        delay(1200L)
                    }
                }
            }
        }

        // 3. Share video (+5): prefer a different video than the one just watched; skip & cool down on -403
        if (!isCancelled()) {
            when {
                !cfg.enableShare -> log("info", "已跳过分享视频任务（开关关闭）。")
                reward.share -> log("success", "每日分享视频任务 (+5 经验) 已完成。")
                candidates.isNotEmpty() -> {
                    val sharePool = BiliHelpers.selectShareCandidates(candidates, watchedAid, limit = 6)
                    var shareCode0 = false
                    var usedIdx = -1
                    var consecutive403 = 0
                    for ((idx, v) in sharePool.withIndex()) {
                        if (isCancelled()) break
                        val videoRef = "https://www.bilibili.com/video/${v.bvid}/"
                        log("info", "正在执行分享任务：${v.bvid}")
                        try {
                            val res = requestJson(
                                "$API_BASE/x/web-interface/share/add",
                                effectiveCookie,
                                method = "POST",
                                form = mapOf(
                                    "aid" to v.aid.toString(),
                                    "bvid" to v.bvid,
                                    "eab_x" to "2",
                                    "ramval" to "0",
                                    "source" to "web_normal",
                                    "ga" to "1",
                                    "csrf" to account.csrf
                                ),
                                referer = videoRef
                            )
                            val c = res.optInt("code", -1)
                            if (c == 0) {
                                didWrite = true
                                shareCode0 = true
                                usedIdx = idx
                                consecutive403 = 0
                                break
                            }
                            if (c == 71000) {
                                log("warn", "${v.bvid} 今日已分享过，换下一个视频…")
                                delay(800L)
                                continue
                            }
                            if (c == -403) {
                                consecutive403++
                                if (consecutive403 >= 4) {
                                    log("warn", "连续 4 个稿件分享均触发 B 站风控 (-403)，暂停分享以避免频繁请求（可在 B 站 App 手动分享任意视频完成）。")
                                    break
                                }
                                log("warn", "${v.bvid} 分享触发单稿件风控 (-403)，冷却 1.5 秒后换下一个视频…")
                                delay(1500L)
                                continue
                            }
                            if (BiliHelpers.isRetryableShareCode(c)) {
                                log("warn", "${v.bvid} 分享返回 ($c: ${res.optString("message")})，换下一个视频…")
                                delay(900L)
                                continue
                            }
                            log("error", "分享失败 ($c): ${res.optString("message")}")
                            break
                        } catch (e: Exception) {
                            log("error", "分享请求异常 (${v.bvid})：${e.message}")
                            delay(900L)
                            continue
                        }
                    }
                    if (shareCode0 && !isCancelled()) {
                        delay(1200L)
                        var afterShare = runCatching { fetchStatus(effectiveCookie) }.getOrNull()
                        var credited = afterShare?.reward?.share == true
                        if (credited) {
                            reward = afterShare!!.reward
                            log("success", "分享视频成功并确认到账 (+5 经验)。")
                        } else {
                            val fallbackPool = sharePool.filterIndexed { i, _ -> i != usedIdx }.take(2)
                            for (fb in fallbackPool) {
                                if (isCancelled() || credited) break
                                log("info", "Web 分享未立即入账，使用 pc_client_normal 重试 (${fb.bvid})…")
                                val r2 = runCatching {
                                    requestJson(
                                        "$API_BASE/x/web-interface/share/add",
                                        effectiveCookie,
                                        method = "POST",
                                        form = mapOf(
                                            "aid" to fb.aid.toString(),
                                            "bvid" to fb.bvid,
                                            "eab_x" to "2",
                                            "ramval" to "0",
                                            "source" to "pc_client_normal",
                                            "ga" to "1",
                                            "csrf" to account.csrf
                                        ),
                                        referer = "https://www.bilibili.com/video/${fb.bvid}/"
                                    )
                                }.getOrNull()
                                val c2 = r2?.optInt("code", -1) ?: -1
                                if (c2 == 0) {
                                    delay(1200L)
                                    afterShare = runCatching { fetchStatus(effectiveCookie) }.getOrNull()
                                    if (afterShare?.reward?.share == true) {
                                        reward = afterShare.reward
                                        credited = true
                                        break
                                    }
                                } else if (c2 == -403) {
                                    log("warn", "${fb.bvid} 备用分享也触发风控 (-403)，冷却 1.5 秒…")
                                    delay(1500L)
                                }
                            }
                            if (credited) {
                                log("success", "分享视频成功并确认到账 (+5 经验)。")
                            } else {
                                log("warn", "分享接口返回成功，但 B 站 Web 风控暂未发放 +5 经验（属常见限制，可在 B 站 App 分享一次）。")
                            }
                        }
                    }
                    // Cooldown before starting coin tosses to avoid burst write risk control
                    if (!isCancelled() && needCoins > 0) {
                        delay(1200L)
                    }
                }
            }
        }

        // 4. Coin toss (+10/coin, adjustable 0..5)
        if (!isCancelled()) {
            when {
                cfg.targetCoins <= 0 -> log("info", "投币目标设为 0 枚，已跳过投币任务。")
                !canConfirm -> log("error", "未能确认今日投币记录，已暂停本次投币。")
                needCoins <= 0 -> log("success", "今日已投 $alreadyCoined 枚（目标 ${cfg.targetCoins} 枚），无需继续投币。")
                candidates.isNotEmpty() -> {
                    val available = (initial.money.toInt() - cfg.reserveCoins).coerceAtLeast(0)
                    var remaining = minOf(needCoins, available)
                    if (remaining <= 0) {
                        log("warn", "可用硬币不足（当前 ${"%.1f".format(initial.money)}，保留底线 ${cfg.reserveCoins}），跳过投币。")
                    } else {
                        log("info", "准备投币 $remaining 枚（目标 ${cfg.targetCoins} 枚，今日已投 $alreadyCoined 枚）…")
                        val coinPool = candidates.filter { !it.isSelf }
                        if (coinPool.isEmpty()) {
                            log("warn", "候选视频均为本人投稿，无法向自己投币。")
                        }
                        var stopAll = false
                        var consecutive403 = 0
                        for (v in coinPool) {
                            if (remaining <= 0 || stopAll || isCancelled()) break
                            val videoRef = "https://www.bilibili.com/video/${v.bvid}/"
                            val existing = runCatching {
                                val check = requestJson(
                                    "$API_BASE/x/web-interface/archive/coins?aid=${v.aid}", effectiveCookie, referer = videoRef
                                )
                                if (check.optInt("code", -1) == 0)
                                    check.optJSONObject("data")?.optInt("multiply", -1)?.takeIf { it >= 0 }
                                else null
                            }.getOrNull()
                            taskContext.ensureActive()
                            if (existing == null) {
                                log("error", "无法确认该视频已有投币数，暂停投币。")
                                break
                            }
                            val maxPerVideo = if (v.copyright == 2) 1 else 2
                            val canGive = minOf(maxPerVideo - existing, remaining)
                            if (canGive <= 0) continue

                            var skipThisVideo = false
                            for (step in 0 until canGive) {
                                if (remaining <= 0 || stopAll || skipThisVideo || isCancelled()) break
                                var retried = false
                                while (!isCancelled()) {
                                    try {
                                        val res = requestJson(
                                            "$API_BASE/x/web-interface/coin/add",
                                            effectiveCookie,
                                            method = "POST",
                                            form = mapOf(
                                                "aid" to v.aid.toString(),
                                                "multiply" to "1",
                                                "select_like" to if (cfg.coinWithLike) "1" else "0",
                                                "cross_domain" to "true",
                                                "csrf" to account.csrf
                                            ),
                                            referer = videoRef
                                        )
                                        val code = res.optInt("code", -1)
                                        when {
                                            res.opt("code")?.toString()?.toIntOrNull() == null -> {
                                                log("error", "投币结果缺少状态，已暂停投币。")
                                                stopAll = true
                                                break
                                            }
                                            code == 0 -> {
                                                didWrite = true
                                                coinsTossed++
                                                remaining--
                                                consecutive403 = 0
                                                log("success", "向 ${v.bvid} 投币 1 枚成功 (+10 经验)。")
                                                if (remaining > 0) delay((1350L..1850L).random())
                                                break
                                            }
                                            code == 34004 && !retried -> {
                                                retried = true
                                                log("warn", "投币触发频率限制 (34004)，等待 1.8 秒后重试…")
                                                delay(1800L)
                                            }
                                            code == 34005 -> {
                                                log("warn", "${v.bvid} 已达投币上限，切换下一个视频。")
                                                skipThisVideo = true
                                                delay(800L)
                                                break
                                            }
                                            code == -104 -> {
                                                log("error", "硬币余额不足 (-104)，终止投币。")
                                                stopAll = true
                                                break
                                            }
                                            code == -403 -> {
                                                consecutive403++
                                                skipThisVideo = true
                                                if (consecutive403 >= 5) {
                                                    log("warn", "连续 5 个稿件触发 B 站风控 (-403)，暂停投币以避免频繁请求，稍后再试。")
                                                    stopAll = true
                                                } else {
                                                    log("warn", "${v.bvid} 触发单稿件风控 (-403)，冷却 1.5 秒后换下一个视频…")
                                                    delay(1500L)
                                                }
                                                break
                                            }
                                            else -> {
                                                log("warn", "向 ${v.bvid} 投币失败 ($code): ${res.optString("message")}，切换下一个。")
                                                skipThisVideo = true
                                                delay(1000L)
                                                break
                                            }
                                        }
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (e: Exception) {
                                        log("error", "${v.bvid} 投币结果不明，已停止投币，请核对记录。")
                                        stopAll = true
                                        break
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (didWrite && !isCancelled()) {
            delay(1000L)
        }
        taskContext.ensureActive()
        val refreshed = runCatching { fetchStatus(effectiveCookie) }.getOrNull()?.takeIf { it.isLogin && it.mid == initial.mid }
        taskContext.ensureActive()
        if (refreshed == null) log("error", "无法核实最终状态，显示执行前的余额和经验。")
        val finalStatus = refreshed ?: initial
        if (!loginConfirmed && finalStatus.reward.login) {
            log("success", "每日登录任务 (+5 经验) 已确认到账。")
        }
        val needsReview = logs.any { it.level == "error" } || !finalStatus.reward.login ||
            (cfg.enableWatch && !finalStatus.reward.watch) || (cfg.enableShare && !finalStatus.reward.share) ||
            (cfg.targetCoins > 0 && (!finalStatus.reward.coinHistoryKnown || finalStatus.reward.coinsTossedToday < cfg.targetCoins))
        val prefix = if (refreshed == null) "状态未核实，执行前 " else if (needsReview) "待核对 · 今日 " else "今日 "
        val summary = "${prefix}${finalStatus.stats.todayExp}/65 EXP · 本次投币 $coinsTossed 枚 · 余币 ${"%.1f".format(finalStatus.money)}"
        log("info", "执行完成：$summary")

        BiliRunResult(
            status = finalStatus,
            coinsTossed = coinsTossed,
            summary = summary,
            logs = logs,
            needsReview = needsReview
        )
    }
}
