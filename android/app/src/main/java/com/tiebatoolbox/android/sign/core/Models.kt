package com.tiebatoolbox.android.sign.core

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class TiebaAccount(
    val id: String,
    val displayName: String,
    val bduss: String,
    val stoken: String = "",
    val lastSignTime: String = "",
    val lastSignSummary: String = "",
    val uid: Long = 0L
) {
    val taskKey get() = "sign:$id"
    fun matchesLogin(token: String, verifiedUid: Long) =
        if (uid > 0 && verifiedUid > 0) uid == verifiedUid else bduss == token

    override fun toString() = "TiebaAccount(id=$id)"
    val maskedBduss: String
        get() = if (bduss.length > 14) "${bduss.take(6)}…${bduss.takeLast(6)}" else "******"
}

enum class ForumSignStatus {
    PENDING,
    SIGNING,
    SIGNED,
    ALREADY_SIGNED,
    SKIPPED,
    FAILED
}

data class FollowedForum(
    val fid: Long,
    val name: String,
    val level: Int,
    val exp: Int = 0,
    val status: ForumSignStatus = ForumSignStatus.PENDING,
    val bonusExp: Int = 0,
    val contSignNum: Int = 0,
    val signRank: Int = 0,
    val message: String = ""
) {
    val isDone: Boolean
        get() = status == ForumSignStatus.SIGNED || status == ForumSignStatus.ALREADY_SIGNED
}

data class SignRunRecord(
    val timestamp: String,
    val accountName: String,
    val total: Int,
    val signedNow: Int,
    val alreadySigned: Int,
    val skipped: Int,
    val failed: Int,
    val totalBonusExp: Int,
    val source: String = "手动签到"
)

data class AccountVerifyResult(
    val tbs: String,
    val displayName: String,
    val uid: Long = 0L
)

class AuthExpiredException(message: String) : Exception(message)

object TimeFmt {
    private val BEIJING = ZoneOffset.ofHours(8)
    private val FULL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun nowBeijing(): String = Instant.now().atOffset(BEIJING).format(FULL)
}

object CookieParser {
    private val BDUSS_REGEX = Regex("(?:^|[;\\s,])BDUSS(?:_BFESS)?\\s*=\\s*([^;\\s\"']+)", RegexOption.IGNORE_CASE)
    private val STOKEN_REGEX = Regex("(?:^|[;\\s,])STOKEN\\s*=\\s*([^;\\s\"']+)", RegexOption.IGNORE_CASE)

    /**
     * Accepts either a raw BDUSS value or a full Cookie header string and extracts (bduss, stoken).
     */
    fun parseCredentials(rawInput: String): Pair<String, String> {
        val cleaned = rawInput.trim().removePrefix("Cookie:").removePrefix("cookie:").trim()
        if (cleaned.isEmpty()) {
            throw IllegalArgumentException("请粘贴 BDUSS 或完整 Cookie，或点击「网页登录获取」。")
        }

        val bdussMatch = BDUSS_REGEX.find(cleaned)
        val stokenMatch = STOKEN_REGEX.find(cleaned)

        val bduss = if (bdussMatch != null) {
            bdussMatch.groupValues[1].trim()
        } else if (!cleaned.contains('=') && !cleaned.contains(';')) {
            cleaned.replace(Regex("\\s+"), "")
        } else {
            ""
        }

        val stoken = stokenMatch?.groupValues?.get(1)?.trim().orEmpty()

        if (bduss.length < 20 || bduss.any { it.isISOControl() || it.isWhitespace() }) {
            throw IllegalArgumentException("未识别到有效的 BDUSS，请确认复制完整或使用网页登录。")
        }
        return bduss to stoken
    }
}
