package com.tiebatoolbox.android.xgif.core

enum class XAccessMode(val id: String, val label: String) {
    GUEST("guest", "免登录（公开）"),
    LOGIN("login", "账号模式");

    companion object {
        fun fromId(id: String?): XAccessMode = entries.firstOrNull { it.id == id } ?: GUEST
    }
}

enum class XGifQuality(
    val id: Int,
    val label: String,
    val detail: String,
    val maxWidth: Int,
    val targetFps: Int,
    val fileSuffix: String
) {
    ORIGINAL(0, "高清", "宽 ≤960 · 高 ≤1920 · ≤20 fps", 960, 20, "_original"),
    BALANCED(1, "均衡", "宽 ≤720 · ≤15 fps", 720, 15, ""),
    SMALL(2, "小文件", "宽 ≤480 · ≤12 fps", 480, 12, "_small");

    companion object {
        fun fromId(id: Int): XGifQuality = entries.firstOrNull { it.id == id } ?: BALANCED
    }
}

data class XAccount(
    val authToken: String,
    val ct0: String,
    val screenName: String = "",
    val updatedAt: String = "",
    val temporary: Boolean = false
) {
    val displayLabel: String
        get() = if (screenName.isNotBlank()) "@$screenName" else "X 账号"

    override fun toString() = "XAccount(temporary=$temporary)"
}

internal fun skipExisting(hasGif: Boolean, keepMp4: Boolean, hasMp4: Boolean) =
    hasGif && (!keepMp4 || hasMp4)

data class XGifSavedItem(
    val id: String,
    val tweetId: String,
    val fileName: String,
    val contentUri: String,
    val sizeBytes: Long,
    val hasMp4: Boolean,
    val modeLabel: String
)

data class XGifLogEntry(
    val time: String,
    val text: String,
    val isError: Boolean = false
)

object XCookieParser {
    private val AUTH_TOKEN_REGEX = Regex("(?:^|[;\\s,])auth_token\\s*=\\s*([^;\\s\"']+)", RegexOption.IGNORE_CASE)
    private val CT0_REGEX = Regex("(?:^|[;\\s,])ct0\\s*=\\s*([^;\\s\"']+)", RegexOption.IGNORE_CASE)

    fun mergeCookies(vararg rawCookies: String): String {
        val merged = LinkedHashMap<String, String>()
        for (raw in rawCookies) {
            if (raw.isBlank()) continue
            for (part in raw.split(';')) {
                val trimmed = part.trim()
                val eq = trimmed.indexOf('=')
                if (eq <= 0) continue
                val key = trimmed.substring(0, eq).trim()
                val value = trimmed.substring(eq + 1).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    merged[key] = value
                }
            }
        }
        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    /**
     * Parses either a full Cookie string containing auth_token/ct0 or a raw auth_token string.
     * Returns Pair(authToken, ct0) where ct0 may be empty if the caller only pasted auth_token.
     */
    fun parseCredentials(rawInput: String): Pair<String, String> {
        val cleaned = rawInput.trim().removePrefix("Cookie:").removePrefix("cookie:").trim()
        if (cleaned.isEmpty()) {
            throw IllegalArgumentException("请粘贴 X 的 Cookie（包含 auth_token 与 ct0），或点击「网页登录」。")
        }
        val authMatch = AUTH_TOKEN_REGEX.find(cleaned)
        val ct0Match = CT0_REGEX.find(cleaned)
        val authToken = when {
            authMatch != null -> authMatch.groupValues[1].trim()
            !cleaned.contains('=') && !cleaned.contains(';') -> cleaned.replace(Regex("\\s+"), "")
            else -> ""
        }
        val ct0 = ct0Match?.groupValues?.get(1)?.trim().orEmpty()
        if (authToken.length < 16 || authToken.any { it.isISOControl() || it.isWhitespace() }) {
            throw IllegalArgumentException("未识别到有效的 auth_token，请确认复制完整或使用内置网页登录。")
        }
        if (ct0.any { it.isISOControl() || it.isWhitespace() }) {
            throw IllegalArgumentException("ct0 格式无效，请检查粘贴的 Cookie。")
        }
        return authToken to ct0
    }
}
