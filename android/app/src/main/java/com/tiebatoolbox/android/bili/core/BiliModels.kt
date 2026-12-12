package com.tiebatoolbox.android.bili.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil

data class BiliAccount(
    val id: String,
    val mid: Long,
    val uname: String,
    val cookie: String,
    val csrf: String,
    val lastRunTime: String = "",
    val lastRunSummary: String = ""
) {
    override fun toString() = "BiliAccount(id=$id)"
    val maskedSessdata: String
        get() {
            val s = BiliCookieParser.extractValue(cookie, "SESSDATA")
            return when {
                s.isEmpty() -> "未设置"
                s.length <= 10 -> "****"
                else -> "${s.take(6)}…${s.takeLast(4)}"
            }
        }
}

data class BiliExpConfig(
    val enableWatch: Boolean = true,
    val enableShare: Boolean = true,
    val targetCoins: Int = 5,
    val reserveCoins: Int = 0,
    val coinWithLike: Boolean = false,
    val customBvids: String = ""
) {
    fun clamped(): BiliExpConfig = copy(
        targetCoins = targetCoins.coerceIn(0, 5),
        reserveCoins = reserveCoins.coerceAtLeast(0)
    )
}

data class BiliRewardStatus(
    val login: Boolean = false,
    val watch: Boolean = false,
    val share: Boolean = false,
    val coinExp: Int = 0,
    val coinHistoryKnown: Boolean = false
) {
    val coinsTossedToday: Int get() = (coinExp.coerceIn(0, 50)) / 10
}

data class BiliLevelStats(
    val currentLevel: Int = 0,
    val currentExp: Int = 0,
    val nextExp: Int? = null,
    val isMaxLevel: Boolean = false,
    val todayExp: Int = 0,
    val todayMaxExp: Int = 65,
    val remainingExp: Int = 0,
    val estimatedDaysMax: Int = 0
)

data class BiliAccountStatus(
    val isLogin: Boolean,
    val mid: Long = 0L,
    val uname: String = "",
    val money: Double = 0.0,
    val reward: BiliRewardStatus = BiliRewardStatus(),
    val stats: BiliLevelStats = BiliLevelStats(),
    val navCode: Int = 0,
    val navMessage: String = "",
    val rewardCode: Int = 0,
    val rewardMessage: String = ""
)

data class BiliVideoCandidate(
    val aid: Long,
    val bvid: String,
    val cid: Long,
    val title: String,
    val copyright: Int,
    val isSelf: Boolean
)

data class BiliStepLog(
    val level: String, // info, success, warn, error
    val message: String,
    val time: String = BiliTime.nowHms()
)

data class BiliRunResult(
    val status: BiliAccountStatus,
    val coinsTossed: Int,
    val summary: String,
    val logs: List<BiliStepLog>,
    val needsReview: Boolean = false
)

data class BiliRunRecord(
    val timestamp: String,
    val accountName: String,
    val level: Int,
    val todayExp: Int,
    val coinsTossed: Int,
    val remainingCoins: Double,
    val loginDone: Boolean,
    val watchDone: Boolean,
    val shareDone: Boolean,
    val summary: String,
    val source: String
)

object BiliCookieParser {
    fun extractValue(cookieHeader: String, name: String): String {
        if (cookieHeader.isBlank()) return ""
        for (part in cookieHeader.split(';', '\n', '\r')) {
            val piece = part.trim()
            val eq = piece.indexOf('=')
            if (eq <= 0) continue
            val k = piece.substring(0, eq).trim()
            if (k == name) {
                return piece.substring(eq + 1).trim()
            }
        }
        return ""
    }

    fun parseRawCookie(rawInput: String): Pair<String, String> {
        val trimmed = rawInput.trim()
        require(trimmed.isNotEmpty()) { "请输入 B 站 Cookie（需包含 SESSDATA 与 bili_jct）。" }

        val map = LinkedHashMap<String, String>()
        for (part in trimmed.split(';', '\n', '\r')) {
            val piece = part.trim()
            val eq = piece.indexOf('=')
            if (eq <= 0) continue
            val k = piece.substring(0, eq).trim()
            val v = piece.substring(eq + 1).trim()
            if (k.isNotEmpty() && v.isNotEmpty()) {
                map[k] = v
            }
        }

        val sessdata = map["SESSDATA"].orEmpty()
        val csrf = map["bili_jct"].orEmpty()
        require(sessdata.length >= 12) { "未检测到有效 SESSDATA，请粘贴包含 SESSDATA 和 bili_jct 的完整 Cookie。" }
        require(csrf.length >= 8) { "未检测到有效 bili_jct（CSRF 令牌），请粘贴完整 Cookie 或使用内置网页登录。" }

        val normalized = map.entries.joinToString("; ") { "${it.key}=${it.value}" }
        return normalized to csrf
    }

    fun mergeCookies(vararg cookieStrings: String): String {
        val map = LinkedHashMap<String, String>()
        for (raw in cookieStrings) {
            for (part in raw.split(';', '\n', '\r')) {
                val piece = part.trim()
                val eq = piece.indexOf('=')
                if (eq <= 0) continue
                val k = piece.substring(0, eq).trim()
                val v = piece.substring(eq + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) {
                    map[k] = v
                }
            }
        }
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun extractSetCookiePairs(setCookieHeaders: List<String>): String {
        val map = LinkedHashMap<String, String>()
        for (raw in setCookieHeaders) {
            val pair = raw.substringBefore(';').trim()
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val k = pair.substring(0, eq).trim()
            val v = pair.substring(eq + 1).trim()
            if (k.isNotEmpty() && v.isNotEmpty() && !v.equals("deleted", ignoreCase = true)) {
                map[k] = v
            }
        }
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }
}

object BiliHelpers {
    private val bvidRegex = Regex("BV[0-9A-Za-z]{10}")

    fun parseBvids(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        for (m in bvidRegex.findAll(text)) {
            seen.add(m.value)
        }
        return seen.toList()
    }

    fun computeLevelStats(
        currentLevel: Int,
        currentExp: Int,
        rawNextExp: String?,
        reward: BiliRewardStatus
    ): BiliLevelStats {
        var isMax = currentLevel >= 6 || rawNextExp == "--" || rawNextExp.isNullOrBlank()
        var nextExp: Int? = null
        if (!isMax) {
            val parsed = rawNextExp?.toIntOrNull()
            if (parsed != null && parsed > 0) {
                nextExp = parsed
            } else {
                isMax = true
            }
        }
        val coinExp = reward.coinExp.coerceIn(0, 50)
        val todayExp = (if (reward.login) 5 else 0) +
            (if (reward.watch) 5 else 0) +
            (if (reward.share) 5 else 0) +
            coinExp
        val todayMax = 65
        val remaining = if (isMax || nextExp == null) 0 else (nextExp - currentExp).coerceAtLeast(0)
        val days = if (isMax || remaining <= 0) 0 else ceil(remaining.toDouble() / todayMax).toInt()
        return BiliLevelStats(
            currentLevel = currentLevel,
            currentExp = currentExp,
            nextExp = nextExp,
            isMaxLevel = isMax,
            todayExp = todayExp,
            todayMaxExp = todayMax,
            remainingExp = remaining,
            estimatedDaysMax = days
        )
    }

    fun summarizeTodayExpLog(entries: List<Triple<String, String, Int>>, todayPrefix: String): BiliRewardStatus {
        var login = false
        var watch = false
        var share = false
        var coin = 0
        for ((timeStr, reason, delta) in entries) {
            if (!timeStr.startsWith(todayPrefix)) continue
            when {
                reason.contains("登录") -> login = true
                reason.contains("观看") || reason.contains("播放") || reason.contains("看视频") -> watch = true
                reason.contains("分享") -> share = true
                reason.contains("投币") -> coin += delta.coerceAtLeast(0)
            }
        }
        return BiliRewardStatus(login = login, watch = watch, share = share, coinExp = coin.coerceAtMost(50))
    }

    fun selectShareCandidates(
        candidates: List<BiliVideoCandidate>,
        excludeFirstAid: Long?,
        limit: Int = 6
    ): List<BiliVideoCandidate> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()
        if (excludeFirstAid == null) return candidates.take(limit)
        val primary = candidates.filter { it.aid != excludeFirstAid }
        val fallback = candidates.filter { it.aid == excludeFirstAid }
        return (primary + fallback).take(limit)
    }

    fun isRetryableShareCode(code: Int): Boolean {
        return code == 71000 || code == -403 || code == -404 || code == 10003 || code == 62002
    }
}

object BiliTime {
    private val tz = TimeZone.getTimeZone("Asia/Shanghai")

    fun todayBeijingDate(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fmt.timeZone = tz
        return fmt.format(Date())
    }

    fun nowBeijing(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        fmt.timeZone = tz
        return fmt.format(Date())
    }

    fun nowHms(): String {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        fmt.timeZone = tz
        return fmt.format(Date())
    }
}
