package com.tiebatoolbox.android.experience

import android.content.Context
import com.tiebatoolbox.android.sign.core.TiebaAccount
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

internal enum class Step { READY, REPLY_PENDING, REPLIED, LIKE_PENDING, FINISHED }

internal data class Record(
    val day: String,
    val step: Step = Step.READY,
    val baseline: Long? = null,
    val pid: Long = 0,
    val floor: Long = 0,
    val sentAt: Long = 0,
    val parentPid: Long = 0,
    val completed: Int = 0
)

internal const val REPLY_COUNT = 4
private const val RECOVERY_CLOCK_SKEW_BEFORE_SEC = 15L
private const val RECOVERY_WINDOW_AFTER_SEC = 180L

internal fun reconcileRecord(r: Record, observed: Boolean): Record = when (r.step) {
    Step.REPLY_PENDING -> {
        check(!observed || r.parentPid > 0) { "请先核实首条评论的楼层编号。" }
        val count = r.completed + if (observed) 1 else 0
        r.copy(completed = count, step = if (count == REPLY_COUNT) Step.REPLIED else Step.READY)
    }
    Step.LIKE_PENDING -> r.copy(step = if (observed) Step.FINISHED else Step.REPLIED)
    else -> error("当前无需手动核对。")
}

internal fun checkRecovery(r: Record, t: Target, uid: Long, c: OwnComment) {
    val sentSecond = r.sentAt / 1000
    val lowerBound = (sentSecond - RECOVERY_CLOCK_SKEW_BEFORE_SEC).coerceAtLeast(0L)
    val upperBound = sentSecond + RECOVERY_WINDOW_AFTER_SEC
    check(
        r.step == Step.REPLY_PENDING &&
            r.completed == 0 &&
            r.parentPid == 0L &&
            c.uid == uid &&
            c.tid == t.tid &&
            c.fid == t.fid &&
            c.floor > 1 &&
            c.pid > 0 &&
            c.pid != r.pid &&
            c.content.trim() == "3" &&
            c.createdAt in lowerBound..upperBound
    ) {
        "该楼层与本次首条评论的账号、内容或发送时间不匹配。"
    }
}

internal interface Actions {
    suspend fun createComment(): Long
    suspend fun score(): Long?
    suspend fun verifyParent(pid: Long): OwnComment
    suspend fun reply(parent: OwnComment)
    suspend fun like(pid: Long)
}

internal suspend fun execute(
    initial: Record,
    preview: Target,
    uid: Long,
    interval: Int,
    actions: Actions,
    onStatus: (String) -> Unit = {},
    save: (Record) -> Unit
): String {
    var record = initial
    fun checkpoint(next: Record) {
        save(next)
        record = next
    }
    check(record.step != Step.REPLY_PENDING && record.step != Step.LIKE_PENDING) { "上次操作结果待核对。" }
    require(interval in 1..3600 && initial.completed in 0..REPLY_COUNT)
    require(uid > 0)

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
                    onStatus("防频控等待中：${sec} 秒后发送第 $nextIndex / $REPLY_COUNT 条回复…")
                    val slice = minOf(leftMs, 1000L)
                    delay(slice)
                    leftMs -= slice
                }
            }
        }
        if (record.completed == 0) {
            check(record.parentPid == 0L)
            onStatus("正在读取目标吧初始经验…")
            val before = actions.score()
            onStatus("正在发表第 1 / $REPLY_COUNT 条评论「3」…")
            checkpoint(
                record.copy(
                    step = Step.REPLY_PENDING,
                    baseline = before,
                    pid = preview.firstPid,
                    floor = preview.floor,
                    sentAt = System.currentTimeMillis()
                )
            )
            val newPid = actions.createComment()
            check(newPid > 0 && newPid != preview.firstPid) { "首条评论的回执无效，请到原帖核对。" }
            checkpoint(reconcileRecord(record.copy(parentPid = newPid), true))
        } else {
            check(record.parentPid > 0) { "缺少本轮新评论编号，已暂停。" }
            val nextIndex = record.completed + 1
            onStatus("正在核实本人楼层并发送第 $nextIndex / $REPLY_COUNT 条楼中楼「3」…")
            val parent = actions.verifyParent(record.parentPid)
            check(
                parent.uid == uid &&
                    parent.pid == record.parentPid &&
                    parent.tid == preview.tid &&
                    parent.fid == preview.fid &&
                    parent.floor > 1
            ) { "无法确认本轮新评论的作者或位置。" }
            checkpoint(record.copy(step = Step.REPLY_PENDING, sentAt = System.currentTimeMillis()))
            actions.reply(parent)
            checkpoint(reconcileRecord(record, true))
        }
    }

    if (record.step == Step.REPLIED) {
        check(record.parentPid > 0) { "缺少本轮本人新评论编号，已暂停。" }
        onStatus("4 条回复已完成，正在核实本人新楼层准备点赞…")
        val ownFloor = actions.verifyParent(record.parentPid)
        check(
            ownFloor.uid == uid &&
                ownFloor.pid == record.parentPid &&
                ownFloor.tid == preview.tid &&
                ownFloor.fid == preview.fid &&
                ownFloor.floor > 1
        ) { "无法确认本人新评论的楼层状态，任务已暂停。" }
        onStatus("正在给本人第 ${ownFloor.floor} 楼新评论点赞…")
        checkpoint(
            record.copy(
                step = Step.LIKE_PENDING,
                pid = ownFloor.pid,
                floor = ownFloor.floor,
                sentAt = System.currentTimeMillis()
            )
        )
        actions.like(ownFloor.pid)
        checkpoint(record.copy(step = Step.FINISHED))
    }

    onStatus("正在复核目标吧经验变化…")
    val after = actions.score()
    val before = record.baseline
    return if (before != null && after != null && after > before) {
        "已完成。本吧经验从 $before 增至 $after（+${after - before}）。"
    } else {
        "已完成回复与点赞。" + when {
            after == null || before == null -> "贴吧未提供可比的经验值（可能未关注该吧或同步延迟），到账待核对。"
            else -> "当前本吧经验为 $after，暂未观察到增加（贴吧经验结算可能存在延迟）。"
        }
    }
}

internal class ExperienceTask(context: Context) {
    private val prefs = context.getSharedPreferences("thread_experience_one_plus_three_v3", Context.MODE_PRIVATE)
    private val previous = context.getSharedPreferences("thread_experience_nested_v2", Context.MODE_PRIVATE)

    fun today(): String = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()

    private fun parseRecord(raw: String): Record? = runCatching {
        val json = JSONObject(raw)
        val day = json.optString("day", "").ifBlank { today() }
        val step = Step.valueOf(json.optString("step", Step.READY.name))
        val baseline = json.optString("baseline", "").toLongOrNull()
        Record(
            day = day,
            step = step,
            baseline = baseline,
            pid = json.optLong("pid", 0L),
            floor = json.optLong("floor", 0L),
            sentAt = json.optLong("sentAt", 0L),
            parentPid = json.optLong("parentPid", 0L),
            completed = json.optInt("completed", 0).coerceIn(0, REPLY_COUNT)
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
        check(prefs.edit().putString(key, json.toString()).commit()) { "本地进度保存失败，已暂停。" }
    }

    fun progress(uid: Long, t: Target): Record = read("$uid/${t.tid}")

    suspend fun reset(uid: Long, tid: Long): Record = lock.withLock {
        val key = "$uid/$tid"
        prefs.edit().remove(key).commit()
        previous.edit().remove(key).commit()
        Record(today())
    }

    suspend fun reconcile(
        uid: Long,
        t: Target,
        expected: Step,
        observed: Boolean,
        recoveryLink: String
    ): Record = lock.withLock {
        val key = "$uid/${t.tid}"
        val r = read(key)
        check(r.step == expected) { "进度已变化，请重新查看。" }
        val recovered = if (r.step == Step.REPLY_PENDING && r.completed == 0 && observed) {
            check(threadId(recoveryLink) == t.tid) { "请粘贴本次新评论的完整楼层链接。" }
            val pid = linkedCommentId(recoveryLink) ?: error("链接中没有评论编号。")
            val comment = ThreadApi.verifyOwn(t, uid, pid)
            checkRecovery(r, t, uid, comment)
            r.copy(parentPid = pid)
        } else {
            r
        }
        val next = reconcileRecord(recovered, observed)
        save(key, next)
        next
    }

    suspend fun run(
        a: TiebaAccount,
        expectedUid: Long,
        t: Target,
        expectedStep: Step,
        interval: Int,
        onStatus: (String) -> Unit,
        onProgress: (Record) -> Unit
    ): String = lock.withLock {
        onStatus("正在校验贴吧账号会话…")
        val session = ThreadApi.session(a)
        val uid = session.uid
        check(uid == expectedUid) { "绑定账号已变化，请重新预览帖子。" }
        val key = "$uid/${t.tid}"
        val r = read(key)
        check(r.step == expectedStep) { "任务进度或日期已变化，请核对后重新手动启动。" }
        if (r.step == Step.READY) {
            onStatus("正在复核目标帖子状态…")
            val fresh = ThreadApi.inspect(t.tid)
            check(fresh.fid == t.fid) { "帖子状态已变化，请重新预览并确认。" }
        }
        execute(
            initial = r,
            preview = t,
            uid = uid,
            interval = interval,
            actions = object : Actions {
                override suspend fun createComment() = ThreadApi.createComment(a, t, session.tbs)
                override suspend fun score() = ThreadApi.score(a, uid, t.fid)
                override suspend fun verifyParent(pid: Long) = ThreadApi.verifyOwn(t, uid, pid)
                override suspend fun reply(parent: OwnComment) = ThreadApi.reply(a, t, session.tbs, parent, uid)
                override suspend fun like(pid: Long) = ThreadApi.like(a, t.tid, pid, session.tbs)
            },
            onStatus = onStatus
        ) { next ->
            save(key, next)
            onProgress(next)
        }
    }

    companion object {
        private val lock = Mutex()
    }
}
