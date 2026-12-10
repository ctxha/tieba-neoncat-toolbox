package com.tiebatoolbox.android.bili.core

import kotlinx.coroutines.Dispatchers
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
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private fun httpRequest(
        url: String,
        cookie: String,
        method: String = "GET",
        form: Map<String, String>? = null,
        referer: String = "https://www.bilibili.com/"
    ): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Referer", referer)
            setRequestProperty("Origin", "https://www.bilibili.com")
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
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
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
                        out.write(buf, 0, n)
                    }
                    out.toString("UTF-8")
                }
            } else ""
            return code to text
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
        val (status, text) = httpRequest(url, cookie, method, form, referer)
        if (status !in 200..299) {
            throw IOException("HTTP $status 请求失败")
        }
        return JSONObject(text)
    }

    private fun ensureDeviceCookies(cookie: String): String {
        val hasB3 = BiliCookieParser.extractValue(cookie, "buvid3").isNotEmpty()
        val hasB4 = BiliCookieParser.extractValue(cookie, "buvid4").isNotEmpty()
        if (hasB3 && hasB4) return cookie
        return try {
            val res = requestJson("$API_BASE/x/frontend/finger/spi", cookie)
            if (res.optInt("code", -1) == 0) {
                val data = res.optJSONObject("data")
                val b3 = data?.optString("b_3", "").orEmpty()
                val b4 = data?.optString("b_4", "").orEmpty()
                val extra = buildList {
                    if (!hasB3 && b3.isNotEmpty()) add("buvid3=$b3")
                    if (!hasB4 && b4.isNotEmpty()) add("buvid4=$b4")
                }.joinToString("; ")
                if (extra.isNotEmpty()) BiliCookieParser.mergeCookies(cookie, extra) else cookie
            } else {
                cookie
            }
        } catch (_: Exception) {
            cookie
        }
    }

    suspend fun fetchStatus(cookie: String): BiliAccountStatus = withContext(Dispatchers.IO) {
        val navRes = requestJson("$API_BASE/x/web-interface/nav", cookie)
        val navCode = navRes.optInt("code", -1)
        val navData = navRes.optJSONObject("data")
        if (navCode != 0 || navData == null || !navData.optBoolean("isLogin", false)) {
            return@withContext BiliAccountStatus(
                isLogin = false,
                navCode = navCode,
                navMessage = navRes.optString("message", "未登录或 Cookie 已失效")
            )
        }

        val rewardRes = runCatching { requestJson("$API_BASE/x/member/web/exp/reward", cookie) }.getOrNull()
        val todayCoinRes = runCatching { requestJson("$API_BASE/x/web-interface/coin/today/exp", cookie) }.getOrNull()
        val logRes = runCatching { requestJson("$API_BASE/x/member/web/exp/log", cookie) }.getOrNull()

        val rewardData = if (rewardRes != null && rewardRes.optInt("code", -1) == 0) {
            rewardRes.optJSONObject("data")
        } else null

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
            rewardData == null -> 0
            rewardData.has("coins") -> rewardData.optInt("coins", 0)
            else -> rewardData.optInt("coin", 0)
        }
        val coinExp = maxOf(rewardCoin, todayCoinExp, logSummary.coinExp).coerceIn(0, 50)

        val reward = BiliRewardStatus(
            login = (rewardData?.optBoolean("login", false) == true) || logSummary.login,
            watch = (rewardData?.optBoolean("watch", false) == true) || logSummary.watch,
            share = (rewardData?.optBoolean("share", false) == true) || logSummary.share,
            coinExp = coinExp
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
            navMessage = "OK"
        )
    }

    private fun triggerDailyLogin(cookie: String): Boolean {
        val homeOk = runCatching {
            val (code, _) = httpRequest("https://www.bilibili.com/", cookie)
            code in 200..299
        }.getOrDefault(false)
        val statOk = runCatching {
            requestJson("$API_BASE/x/web-interface/nav/stat", cookie).optInt("code", -1) == 0
        }.getOrDefault(false)
        val accOk = runCatching {
            requestJson("$API_BASE/x/member/web/account", cookie).optInt("code", -1) == 0
        }.getOrDefault(false)
        return homeOk || statOk || accOk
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

    suspend fun runDailyTasks(
        account: BiliAccount,
        config: BiliExpConfig,
        onLogStep: (BiliStepLog) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): BiliRunResult = withContext(Dispatchers.IO) {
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

        var reward = initial.reward
        var didWrite = false
        var coinsTossed = 0

        // 1. Daily login (+5)
        if (!isCancelled()) {
            if (reward.login) {
                log("success", "每日登录任务 (+5 经验) 已完成。")
            } else {
                log("info", "每日登录尚未入账，正在主动触发…")
                if (triggerDailyLogin(effectiveCookie)) didWrite = true
                delay(900L)
                val afterLogin = runCatching { fetchStatus(effectiveCookie) }.getOrNull()
                if (afterLogin?.reward?.login == true) {
                    reward = afterLogin.reward
                    log("success", "每日登录任务 (+5 经验) 已确认到账。")
                } else {
                    log("warn", "每日登录经验暂未实时入账，可能存在延迟。")
                }
            }
        }

        val alreadyCoined = reward.coinsTossedToday
        val needWatch = cfg.enableWatch && !reward.watch
        val needShare = cfg.enableShare && !reward.share
        val needCoins = (cfg.targetCoins - alreadyCoined).coerceAtLeast(0)

        var candidates = emptyList<BiliVideoCandidate>()
        if (!isCancelled() && (needWatch || needShare || needCoins > 0)) {
            candidates = getCandidateVideos(effectiveCookie, initial.mid, cfg.customBvids, ::log)
            if (candidates.isEmpty()) {
                log("error", "未能获取到可用视频列表，请检查网络或填写自定义 BV 号。")
            }
        }

        // 2. Watch video (+5)
        if (!isCancelled()) {
            when {
                !cfg.enableWatch -> log("info", "已跳过观看视频任务（开关关闭）。")
                reward.watch -> log("success", "每日观看视频任务 (+5 经验) 已完成。")
                candidates.isNotEmpty() -> {
                    val v = candidates[0]
                    val videoRef = "https://www.bilibili.com/video/${v.bvid}/"
                    log("info", "正在上报观看心跳：${v.bvid}")
                    try {
                        val nowSec = System.currentTimeMillis() / 1000L
                        val hb = requestJson(
                            "$API_BASE/x/click-interface/web/heartbeat",
                            effectiveCookie,
                            method = "POST",
                            form = mapOf(
                                "aid" to v.aid.toString(),
                                "cid" to v.cid.toString(),
                                "bvid" to v.bvid,
                                "mid" to initial.mid.toString(),
                                "played_time" to "15",
                                "real_played_time" to "15",
                                "realtime" to "15",
                                "start_ts" to (nowSec - 15).toString(),
                                "type" to "3",
                                "dt" to "2",
                                "play_type" to "0",
                                "csrf" to account.csrf
                            ),
                            referer = videoRef
                        )
                        if (hb.optInt("code", -1) == 0) {
                            didWrite = true
                            log("success", "观看心跳上报成功 (${v.bvid})，+5 经验。")
                        } else {
                            log("warn", "心跳返回 ${hb.optInt("code")}，尝试观看历史接口回退…")
                            val hist = requestJson(
                                "$API_BASE/x/v2/history/report",
                                effectiveCookie,
                                method = "POST",
                                form = mapOf(
                                    "aid" to v.aid.toString(),
                                    "cid" to v.cid.toString(),
                                    "progress" to "15",
                                    "csrf" to account.csrf
                                ),
                                referer = videoRef
                            )
                            if (hist.optInt("code", -1) == 0) {
                                didWrite = true
                                log("success", "观看进度回退上报成功 (${v.bvid})，+5 经验。")
                            } else {
                                log("error", "观看任务失败 (${hist.optInt("code")}): ${hist.optString("message")}")
                            }
                        }
                    } catch (e: Exception) {
                        log("error", "观看任务请求异常：${e.message}")
                    }
                    delay(900L)
                }
            }
        }

        // 3. Share video (+5)
        if (!isCancelled()) {
            when {
                !cfg.enableShare -> log("info", "已跳过分享视频任务（开关关闭）。")
                reward.share -> log("success", "每日分享视频任务 (+5 经验) 已完成。")
                candidates.isNotEmpty() -> {
                    val sharePool = candidates.take(3)
                    var shareCode0 = false
                    var usedIdx = -1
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
                                break
                            }
                            if (c == 71000) {
                                log("warn", "${v.bvid} 今日已分享过，换下一个视频…")
                                delay(700L)
                                continue
                            }
                            log("error", "分享失败 ($c): ${res.optString("message")}")
                            break
                        } catch (e: Exception) {
                            log("error", "分享请求异常：${e.message}")
                            break
                        }
                    }
                    if (shareCode0 && !isCancelled()) {
                        delay(900L)
                        var credited = runCatching { fetchStatus(effectiveCookie).reward.share }.getOrDefault(false)
                        if (credited) {
                            log("success", "分享视频成功并确认到账 (+5 经验)。")
                        } else {
                            val fb = sharePool.getOrElse(usedIdx + 1) { sharePool[0] }
                            log("info", "Web 分享未立即入账，使用 pc_client_normal 重试 (${fb.bvid})…")
                            try {
                                val r2 = requestJson(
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
                                if (r2.optInt("code", -1) == 0) {
                                    delay(900L)
                                    credited = runCatching { fetchStatus(effectiveCookie).reward.share }.getOrDefault(false)
                                }
                            } catch (_: Exception) {
                            }
                            if (credited) {
                                log("success", "分享视频成功并确认到账 (+5 经验)。")
                            } else {
                                log("warn", "分享接口返回成功，但 B 站 Web 风控暂未发放 +5 经验（属常见限制）。")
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
                            var existing = 0
                            runCatching {
                                val check = requestJson(
                                    "$API_BASE/x/web-interface/archive/coins?aid=${v.aid}",
                                    effectiveCookie,
                                    referer = videoRef
                                )
                                if (check.optInt("code", -1) == 0) {
                                    existing = check.optJSONObject("data")?.optInt("multiply", 0) ?: 0
                                }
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
                                    } catch (e: Exception) {
                                        log("error", "投币请求异常 (${v.bvid}): ${e.message}")
                                        skipThisVideo = true
                                        delay(1000L)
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
            delay(900L)
        }
        val finalStatus = runCatching { fetchStatus(effectiveCookie) }.getOrDefault(initial)
        val summary = "今日 ${finalStatus.stats.todayExp}/65 EXP · 本次投币 $coinsTossed 枚 · 余币 ${"%.1f".format(finalStatus.money)}"
        log("info", "执行完成：$summary")

        BiliRunResult(
            status = finalStatus,
            coinsTossed = coinsTossed,
            summary = summary,
            logs = logs
        )
    }
}
