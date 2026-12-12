package com.tiebatoolbox.android.experience

import android.content.Context
import com.tiebatoolbox.android.sign.core.AccountVerifyResult
import com.tiebatoolbox.android.sign.core.TiebaAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.coroutineContext

internal enum class Step { READY, REPLIED, FINISHED }

internal data class Record(
    val day: String,
    val step: Step = Step.READY,
    val baseline: Long? = null,
    val pid: Long = 0,
    val floor: Long = 0,
    val sentAt: Long = 0,
    val parentPid: Long = 0,
    val completed: Int = 0,
    val liked: Boolean = false
)

internal data class SavedExpThread(
    val tid: Long,
    val forum: String = "",
    val title: String = "",
    val lastMessage: String = "",
    val lastMessageDay: String = ""
)

internal data class SingleRunOutcome(
    val message: String,
    val skippedAlreadyPosted: Boolean = false
)

internal data class BatchSummary(
    val total: Int,
    val succeeded: Int,
    val alreadyDone: Int,
    val failed: Int,
    val stoppedEarlyReason: String? = null
) {
    fun formatText(): String = buildString {
        if (!stoppedEarlyReason.isNullOrBlank()) {
            append("批量任务已提前暂停：").append(stoppedEarlyReason).append("（")
        } else {
            append("一键任务结束（")
        }
        append("本次完成 ").append(succeeded).append(" 帖")
        if (alreadyDone > 0) append("，已发过跳过 ").append(alreadyDone).append(" 帖")
        if (failed > 0) append("，失败 ").append(failed).append(" 帖")
        append("）。")
    }
}

internal const val REPLY_COUNT = 4

internal fun isBlockingBatchError(message: String?): Boolean {
    val m = message.orEmpty()
    return listOf("安全验证", "验证码", "已失效", "重新登录", "HTTP 401", "HTTP 403").any { m.contains(it) }
}

internal fun isRateLimitError(message: String?): Boolean {
    val m = message.orEmpty()
    return listOf("太频繁", "过于频繁", "操作频繁", "稍后再试", "限流", "HTTP 429").any { m.contains(it) }
}

internal interface Actions {
    suspend fun checkAlreadyPostedToday(): String? = null
    suspend fun createComment(): OwnComment
    suspend fun score(): Long?
    suspend fun verifyParent(pid: Long): OwnComment
    suspend fun reply(parent: OwnComment)
    suspend fun like(pid: Long)
}

internal suspend fun executeWithOutcome(
    initial: Record,
    preview: Target,
    uid: Long,
    interval: Int,
    actions: Actions,
    skipIfAlreadyPosted: Boolean = true,
    onStatus: (String) -> Unit = {},
    save: (Record) -> Unit
): SingleRunOutcome {
    var record = initial
    fun checkpoint(next: Record) {
        save(next)
        record = next
    }
    require(interval in 1..3600 && initial.completed in 0..REPLY_COUNT)
    require(uid > 0)

    if (skipIfAlreadyPosted && record.step == Step.READY && record.completed == 0) {
        onStatus("正在检查今日是否已在该帖发言…")
        val alreadyReason = actions.checkAlreadyPostedToday()
        if (!alreadyReason.isNullOrBlank()) {
            checkpoint(
                record.copy(
                    step = Step.FINISHED,
                    completed = REPLY_COUNT,
                    liked = true,
                    sentAt = System.currentTimeMillis()
                )
            )
            return SingleRunOutcome(message = alreadyReason, skippedAlreadyPosted = true)
        }
    }

    var cachedParent: OwnComment? = null

    while (record.step == Step.READY) {
        check(record.completed < REPLY_COUNT)
        if (record.sentAt > 0) {
            val intervalMs = interval * 1000L
            val remainMs = (intervalMs - (System.currentTimeMillis() - record.sentAt)).coerceIn(0L, intervalMs)
            if (remainMs > 0L) {
                val nextIndex = record.completed + 1
                var leftMs = remainMs
                while (leftMs > 0L) {
                    val sec = ((leftMs + 999L) / 1000L).coerceAtLeast(1L)
                    onStatus("等待 ${sec}s 后发送第 $nextIndex / $REPLY_COUNT 条回复…")
                    val slice = minOf(leftMs, 1000L)
                    delay(slice)
                    leftMs -= slice
                }
            }
        }
        if (record.completed == 0) {
            onStatus("正在读取目标吧初始经验…")
            val before = runCatching { withTimeoutOrNull(4500L) { actions.score() } }.getOrNull()
            onStatus("正在发表第 1 / $REPLY_COUNT 条评论「3」并自动定位本人楼层…")
            val created = actions.createComment()
            check(
                created.uid == uid &&
                    created.pid > 0 &&
                    created.tid == preview.tid &&
                    created.fid == preview.fid &&
                    created.floor > 1
            ) { "未能定位本人新发楼层，请稍后重试。" }
            cachedParent = created
            checkpoint(
                record.copy(
                    step = Step.READY,
                    baseline = before,
                    pid = created.pid,
                    floor = created.floor,
                    parentPid = created.pid,
                    completed = 1,
                    sentAt = System.currentTimeMillis()
                )
            )
        } else {
            check(record.parentPid > 0) { "缺少本轮新评论编号，请重置后重试。" }
            val nextIndex = record.completed + 1
            onStatus("正在发送第 $nextIndex / $REPLY_COUNT 条楼中楼「3」…")
            val parent = cachedParent?.takeIf { it.pid == record.parentPid }
                ?: actions.verifyParent(record.parentPid).also { cachedParent = it }
            check(
                parent.uid == uid &&
                    parent.pid == record.parentPid &&
                    parent.tid == preview.tid &&
                    parent.fid == preview.fid &&
                    parent.floor > 1
            ) { "无法确认本轮新评论的作者或位置。" }
            actions.reply(parent)
            val nextCompleted = record.completed + 1
            checkpoint(
                record.copy(
                    completed = nextCompleted,
                    step = if (nextCompleted >= REPLY_COUNT) Step.REPLIED else Step.READY,
                    sentAt = System.currentTimeMillis()
                )
            )
        }
    }

    var likeSkippedReason: String? = null
    if (record.step == Step.REPLIED) {
        if (!record.liked && record.parentPid > 0L) {
            try {
                val ownFloor = cachedParent?.takeIf { it.pid == record.parentPid }
                    ?: actions.verifyParent(record.parentPid).also { cachedParent = it }
                check(
                    ownFloor.uid == uid &&
                        ownFloor.pid == record.parentPid &&
                        ownFloor.tid == preview.tid &&
                        ownFloor.fid == preview.fid &&
                        ownFloor.floor > 1
                ) { "本人新评论楼层状态异常" }
                onStatus("正在给自己第 ${ownFloor.floor} 楼的评论点赞（失败自动跳过）…")
                actions.like(ownFloor.pid)
                checkpoint(
                    record.copy(
                        step = Step.FINISHED,
                        pid = ownFloor.pid,
                        floor = ownFloor.floor,
                        liked = true,
                        sentAt = System.currentTimeMillis()
                    )
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                likeSkippedReason = (e.message ?: "点赞受限").take(40)
                onStatus("自赞未成功（$likeSkippedReason），已直接跳过并继续后续回复…")
                checkpoint(
                    record.copy(
                        step = Step.FINISHED,
                        liked = false,
                        sentAt = System.currentTimeMillis()
                    )
                )
            }
        } else {
            checkpoint(record.copy(step = Step.FINISHED))
        }
    }

    onStatus("正在复核目标吧经验变化…")
    val after = runCatching { withTimeoutOrNull(4500L) { actions.score() } }.getOrNull()
    val before = record.baseline
    val skipSuffix = if (likeSkippedReason != null) "，自赞未成功已跳过（$likeSkippedReason）" else ""
    val text = if (before != null && after != null && after > before) {
        "已完成 · 本吧经验 $before → $after（+${after - before}$skipSuffix）"
    } else if (likeSkippedReason != null) {
        "已完成回复（自赞已跳过：$likeSkippedReason）" + when {
            after == null || before == null -> " · 经验待核对"
            else -> " · 当前经验 $after"
        }
    } else {
        "已完成回复与点赞" + when {
            after == null || before == null -> "（经验暂不可读，到账待核对）"
            else -> "（当前经验 $after，暂未观察到增加）"
        }
    }
    return SingleRunOutcome(message = text, skippedAlreadyPosted = false)
}

internal suspend fun execute(
    initial: Record,
    preview: Target,
    uid: Long,
    interval: Int,
    actions: Actions,
    skipIfAlreadyPosted: Boolean = true,
    onStatus: (String) -> Unit = {},
    save: (Record) -> Unit
): String = executeWithOutcome(initial, preview, uid, interval, actions, skipIfAlreadyPosted, onStatus, save).message

internal suspend fun executeBatch(
    tids: List<Long>,
    interval: Int,
    readRecord: (Long) -> Record,
    onThreadStart: (index: Int, total: Int, tid: Long) -> Unit = { _, _, _ -> },
    onWaitBetweenThreads: (index: Int, total: Int, tid: Long, remainSec: Long) -> Unit = { _, _, _, _ -> },
    runSingle: suspend (tid: Long) -> SingleRunOutcome,
    onThreadResult: (tid: Long, ok: Boolean, message: String) -> Unit = { _, _, _ -> }
): BatchSummary {
    var succeeded = 0
    var alreadyDone = 0
    var failed = 0
    var stoppedReason: String? = null
    var performedMutation = false

    val total = tids.size
    val (finishedTids, runnableTids) = tids.partition { readRecord(it).step == Step.FINISHED }
    alreadyDone = finishedTids.size
    // Prioritize threads that still need replies (READY) before already-replied threads (REPLIED)
    val orderedTids = runnableTids.sortedBy { tid ->
        if (readRecord(tid).step == Step.READY) 0 else 1
    }
    for ((idx, tid) in orderedTids.withIndex()) {
        coroutineContext.ensureActive()

        if (performedMutation && interval > 0) {
            var leftMs = interval * 1000L
            while (leftMs > 0L) {
                coroutineContext.ensureActive()
                val sec = ((leftMs + 999L) / 1000L).coerceAtLeast(1L)
                onWaitBetweenThreads(idx + 1, total, tid, sec)
                val slice = minOf(leftMs, 1000L)
                delay(slice)
                leftMs -= slice
            }
        }

        onThreadStart(idx + 1, total, tid)
        try {
            val outcome = runSingle(tid)
            if (outcome.skippedAlreadyPosted) {
                alreadyDone++
                onThreadResult(tid, true, outcome.message)
            } else {
                performedMutation = true
                succeeded++
                onThreadResult(tid, true, outcome.message)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            performedMutation = true
            failed++
            val msg = e.message ?: "执行失败，请检查网络后再试。"
            onThreadResult(tid, false, msg)
            if (isBlockingBatchError(msg)) {
                stoppedReason = msg
                break
            }
        }
    }

    return BatchSummary(
        total = total,
        succeeded = succeeded,
        alreadyDone = alreadyDone,
        failed = failed,
        stoppedEarlyReason = stoppedReason
    )
}

internal class ExperienceTask(context: Context) {
    private val prefs = context.getSharedPreferences("thread_experience_one_plus_three_v3", Context.MODE_PRIVATE)
    private val previous = context.getSharedPreferences("thread_experience_nested_v2", Context.MODE_PRIVATE)
    private val configPrefs = context.getSharedPreferences("thread_experience_saved_list_v1", Context.MODE_PRIVATE)

    private val beijingZone = ZoneId.of("Asia/Shanghai")

    fun today(): String = LocalDate.now(beijingZone).toString()

    fun todayStartEpochSec(): Long = LocalDate.now(beijingZone).atStartOfDay(beijingZone).toEpochSecond()

    fun loadSavedThreads(): List<SavedExpThread> {
        val raw = configPrefs.getString(KEY_THREADS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<SavedExpThread>(arr.length())
            val seen = LinkedHashSet<Long>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val tid = obj.optLong("tid", 0L)
                if (tid <= 0L || !seen.add(tid)) continue
                val savedDay = obj.optString("lastMessageDay", "")
                list.add(
                    SavedExpThread(
                        tid = tid,
                        forum = obj.optString("forum", ""),
                        title = obj.optString("title", ""),
                        lastMessage = if (savedDay.isEmpty() || savedDay == today()) obj.optString("lastMessage", "") else "",
                        lastMessageDay = savedDay
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }

    fun saveThreads(threads: List<SavedExpThread>) {
        val arr = JSONArray()
        for (item in threads) {
            arr.put(
                JSONObject()
                    .put("tid", item.tid)
                    .put("forum", item.forum)
                    .put("title", item.title)
                    .put("lastMessage", item.lastMessage)
                    .put("lastMessageDay", item.lastMessageDay.ifBlank { today() })
            )
        }
        configPrefs.edit().putString(KEY_THREADS, arr.toString()).apply()
    }

    fun loadInterval(): Int = configPrefs.getInt(KEY_INTERVAL, 15).coerceIn(1, 3600)

    fun saveInterval(seconds: Int) {
        configPrefs.edit().putInt(KEY_INTERVAL, seconds.coerceIn(1, 3600)).apply()
    }

    fun loadBackgroundEnabled(): Boolean = configPrefs.getBoolean(KEY_BACKGROUND_ENABLED, true)

    fun saveBackgroundEnabled(enabled: Boolean) {
        configPrefs.edit().putBoolean(KEY_BACKGROUND_ENABLED, enabled).apply()
    }

    fun loadSkipPostedEnabled(): Boolean = configPrefs.getBoolean(KEY_SKIP_POSTED_ENABLED, true)

    fun saveSkipPostedEnabled(enabled: Boolean) {
        configPrefs.edit().putBoolean(KEY_SKIP_POSTED_ENABLED, enabled).apply()
    }

    fun loadCachedUid(accountId: String): Long = configPrefs.getLong("uid_$accountId", 0L)

    fun saveCachedUid(accountId: String, uid: Long) {
        if (uid > 0L) configPrefs.edit().putLong("uid_$accountId", uid).apply()
    }

    private fun parseRecord(raw: String): Record? = runCatching {
        val json = JSONObject(raw)
        val day = json.optString("day", "").ifBlank { today() }
        val rawStep = json.optString("step", Step.READY.name)
        val parentPid = json.optLong("parentPid", 0L)
        val completed = json.optInt("completed", 0).coerceIn(0, REPLY_COUNT)
        val step = when (rawStep) {
            Step.FINISHED.name -> Step.FINISHED
            Step.REPLIED.name, "LIKE_PENDING" -> if (parentPid > 0L) Step.REPLIED else Step.READY
            else -> Step.READY
        }
        val safeCompleted = if (step == Step.READY && parentPid == 0L) 0 else completed
        val liked = json.optBoolean("liked", step == Step.FINISHED)
        val baseline = json.optString("baseline", "").toLongOrNull()
        Record(
            day = day,
            step = step,
            baseline = baseline,
            pid = json.optLong("pid", 0L),
            floor = json.optLong("floor", 0L),
            sentAt = json.optLong("sentAt", 0L),
            parentPid = parentPid,
            completed = safeCompleted,
            liked = liked
        )
    }.getOrNull()

    private fun read(key: String): Record {
        val todayStr = today()
        val current = prefs.getString(key, null)?.let { parseRecord(it) }
        val legacy = if (current == null) {
            previous.getString(key, null)?.let { parseRecord(it) }
                ?.takeIf { it.step == Step.FINISHED && it.day == todayStr }
        } else null
        val record = current ?: legacy ?: return Record(todayStr)
        return if (record.day != todayStr) Record(todayStr) else record
    }

    private fun save(key: String, r: Record) {
        val json = JSONObject()
            .put("day", if (r.step == Step.FINISHED) today() else r.day)
            .put("step", r.step.name)
            .put("baseline", r.baseline)
            .put("pid", r.pid)
            .put("floor", r.floor)
            .put("sentAt", r.sentAt)
            .put("parentPid", r.parentPid)
            .put("completed", r.completed)
            .put("liked", r.liked)
        check(prefs.edit().putString(key, json.toString()).commit()) { "本地进度保存失败，已暂停。" }
    }

    fun progress(uid: Long, tid: Long): Record = if (uid > 0L && tid > 0L) read("$uid/$tid") else Record(today())

    suspend fun reset(uid: Long, tid: Long): Record = lock.withLock {
        if (uid > 0L && tid > 0L) {
            val key = "$uid/$tid"
            prefs.edit().remove(key).commit()
            previous.edit().remove(key).commit()
        }
        Record(today())
    }

    suspend fun runForThread(
        a: TiebaAccount,
        session: AccountVerifyResult,
        tid: Long,
        interval: Int,
        skipIfAlreadyPosted: Boolean,
        todayUserPostTids: Set<Long>,
        onTargetLoaded: (Target) -> Unit,
        onStatus: (String) -> Unit,
        onProgress: (Record) -> Unit
    ): SingleRunOutcome = lock.withLock {
        val uid = session.uid
        val key = "$uid/$tid"
        val r = read(key)
        val todayStart = todayStartEpochSec()
        onStatus("正在读取帖子 $tid 信息…")
        val (target, firstPageRaw) = ThreadApi.inspectWithRaw(tid)
        onTargetLoaded(target)
        executeWithOutcome(
            initial = r,
            preview = target,
            uid = uid,
            interval = interval,
            skipIfAlreadyPosted = skipIfAlreadyPosted,
            actions = object : Actions {
                override suspend fun checkAlreadyPostedToday(): String? =
                    ThreadApi.checkAlreadyPostedToday(target, firstPageRaw, uid, todayStart, todayUserPostTids)

                override suspend fun createComment() = ThreadApi.createComment(a, target, session.tbs, uid)
                override suspend fun score() = ThreadApi.score(a, uid, target.fid)
                override suspend fun verifyParent(pid: Long) = ThreadApi.verifyOwn(target, uid, pid)
                override suspend fun reply(parent: OwnComment) = ThreadApi.reply(a, target, session.tbs, parent, uid)
                override suspend fun like(pid: Long) = ThreadApi.like(a, target.tid, pid, session.tbs)
            },
            onStatus = onStatus
        ) { next ->
            save(key, next)
            onProgress(next)
        }
    }

    companion object {
        private const val KEY_THREADS = "saved_threads_json"
        private const val KEY_INTERVAL = "interval_seconds"
        private const val KEY_BACKGROUND_ENABLED = "background_keep_alive"
        private const val KEY_SKIP_POSTED_ENABLED = "skip_already_posted_today"
        private val lock = Mutex()
    }
}
