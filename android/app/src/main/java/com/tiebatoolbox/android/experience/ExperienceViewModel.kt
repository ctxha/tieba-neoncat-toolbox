package com.tiebatoolbox.android.experience

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tiebatoolbox.android.sign.core.TiebaAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ExpStatusTone { READY, BUSY, SUCCESS, WARN, ERROR }

internal data class ExpThreadItem(
    val tid: Long,
    val forum: String = "",
    val title: String = "",
    val record: Record,
    val lastMessage: String = "",
    val isRunning: Boolean = false
) {
    val step: Step get() = record.step
    val completed: Int get() = record.completed
}

internal data class ExperienceUiState(
    val input: String = "",
    val interval: String = "15",
    val uid: Long = 0L,
    val verifiedName: String = "",
    val threads: List<ExpThreadItem> = emptyList(),
    val isBusy: Boolean = false,
    val isRunningTask: Boolean = false,
    val activeTid: Long? = null,
    val statusText: String = "粘贴 1 条或多条帖子链接即可自动保存并一键完成。",
    val statusTone: ExpStatusTone = ExpStatusTone.READY
) {
    val parsedInputTids: List<Long> get() = extractThreadIds(input)
    val parsedInterval: Int? get() = interval.toIntOrNull()?.takeIf { it in 1..3600 }
    val finishedCount: Int get() = threads.count { it.step == Step.FINISHED }
    val totalRunnableCount: Int get() = (threads.map { it.tid } + parsedInputTids).distinct().size
}

class ExperienceViewModel(app: Application) : AndroidViewModel(app) {
    private val task = ExperienceTask(app.applicationContext)
    private val _state = MutableStateFlow(
        ExperienceUiState(
            interval = task.loadInterval().toString()
        )
    )
    internal val state: StateFlow<ExperienceUiState> = _state.asStateFlow()

    private var boundAccountKey: String? = null
    private var activeJob: Job? = null

    init {
        reloadThreadRecords(0L)
    }

    fun syncAccount(account: TiebaAccount?) {
        val nextKey = account?.let { "${it.id}:${it.bduss}" }
        if (boundAccountKey == nextKey) return
        boundAccountKey = nextKey
        if (_state.value.isBusy) return
        val cachedUid = account?.let { task.loadCachedUid(it.id) } ?: 0L
        reloadThreadRecords(cachedUid)
        _state.update {
            it.copy(
                uid = cachedUid,
                verifiedName = account?.displayName.orEmpty(),
                statusText = when {
                    account == null -> "请先到「贴吧签到」绑定百度账号。"
                    it.threads.isEmpty() -> "粘贴 1 条或多条帖子链接即可自动保存并一键完成。"
                    else -> "已保存 ${it.threads.size} 个帖子（今日已完成 ${it.finishedCount} / ${it.threads.size}），点「一键完成」即可执行。"
                },
                statusTone = ExpStatusTone.READY
            )
        }
    }

    private fun reloadThreadRecords(uid: Long) {
        val saved = task.loadSavedThreads()
        val items = saved.map { item ->
            ExpThreadItem(
                tid = item.tid,
                forum = item.forum,
                title = item.title,
                record = task.progress(uid, item.tid),
                lastMessage = item.lastMessage
            )
        }
        _state.update { it.copy(threads = items) }
    }

    private fun persistCurrentThreads(items: List<ExpThreadItem>) {
        task.saveThreads(
            items.map {
                SavedExpThread(
                    tid = it.tid,
                    forum = it.forum,
                    title = it.title,
                    lastMessage = it.lastMessage
                )
            }
        )
    }

    fun updateInput(value: String) {
        if (_state.value.isBusy) return
        _state.update { it.copy(input = value) }
    }

    fun updateInterval(value: String) {
        if (_state.value.isBusy) return
        val filtered = value.filter { it.isDigit() }.take(4)
        filtered.toIntOrNull()?.takeIf { it in 1..3600 }?.let { task.saveInterval(it) }
        _state.update { it.copy(interval = filtered) }
    }

    fun addLinksFromInput(): Int {
        val current = _state.value
        if (current.isBusy) return 0
        val newTids = extractThreadIds(current.input)
        if (newTids.isEmpty()) {
            _state.update {
                it.copy(
                    statusText = "未识别到有效的贴吧帖子链接，请检查链接格式（支持一次粘贴多条）。",
                    statusTone = ExpStatusTone.WARN
                )
            }
            return 0
        }
        val existingIds = current.threads.map { it.tid }.toSet()
        val addedItems = newTids.filter { it !in existingIds }.map { tid ->
            ExpThreadItem(
                tid = tid,
                record = task.progress(current.uid, tid)
            )
        }
        val merged = current.threads + addedItems
        persistCurrentThreads(merged)
        _state.update {
            it.copy(
                input = "",
                threads = merged,
                statusText = if (addedItems.isNotEmpty()) {
                    "已保存 ${addedItems.size} 个新帖子（共 ${merged.size} 帖，下次打开可直接使用）。"
                } else {
                    "输入的帖子链接已在保存列表中（共 ${merged.size} 帖）。"
                },
                statusTone = ExpStatusTone.READY
            )
        }
        return addedItems.size
    }

    fun removeThread(tid: Long) {
        val current = _state.value
        if (current.isBusy) return
        val next = current.threads.filterNot { it.tid == tid }
        persistCurrentThreads(next)
        _state.update {
            it.copy(
                threads = next,
                statusText = if (next.isEmpty()) "已清空帖子列表，粘贴链接即可重新添加。" else "已移除帖子 $tid，剩余 ${next.size} 帖。",
                statusTone = ExpStatusTone.READY
            )
        }
    }

    fun clearAllThreads() {
        val current = _state.value
        if (current.isBusy) return
        persistCurrentThreads(emptyList())
        _state.update {
            it.copy(
                threads = emptyList(),
                statusText = "已清空全部已保存帖子。",
                statusTone = ExpStatusTone.READY
            )
        }
    }

    fun runAll(account: TiebaAccount?) {
        val current = _state.value
        if (current.isBusy) return
        if (account == null) {
            _state.update {
                it.copy(statusText = "请先到「贴吧签到」绑定百度账号。", statusTone = ExpStatusTone.WARN)
            }
            return
        }
        val interval = current.parsedInterval
        if (interval == null) {
            _state.update {
                it.copy(statusText = "回复间隔需在 1 至 3600 秒之间。", statusTone = ExpStatusTone.WARN)
            }
            return
        }

        // Automatically save any pasted link(s) from the input box before running
        if (current.input.isNotBlank()) {
            val extracted = extractThreadIds(current.input)
            if (extracted.isEmpty() && current.threads.isEmpty()) {
                _state.update {
                    it.copy(
                        statusText = "未识别到有效的贴吧帖子链接，请粘贴如 https://tieba.baidu.com/p/123456。",
                        statusTone = ExpStatusTone.WARN
                    )
                }
                return
            }
            if (extracted.isNotEmpty()) {
                addLinksFromInput()
            }
        }

        val tids = _state.value.threads.map { it.tid }
        if (tids.isEmpty()) {
            _state.update {
                it.copy(statusText = "请先粘贴至少一个贴吧帖子链接。", statusTone = ExpStatusTone.WARN)
            }
            return
        }
        launchExecution(account, tids, interval)
    }

    fun runSingleThread(account: TiebaAccount?, tid: Long) {
        val current = _state.value
        if (current.isBusy) return
        if (account == null) {
            _state.update {
                it.copy(statusText = "请先到「贴吧签到」绑定百度账号。", statusTone = ExpStatusTone.WARN)
            }
            return
        }
        val interval = current.parsedInterval ?: 15
        launchExecution(account, listOf(tid), interval)
    }

    private fun launchExecution(account: TiebaAccount, tids: List<Long>, interval: Int) {
        activeJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    isRunningTask = true,
                    activeTid = null,
                    statusText = "正在校验贴吧账号会话…",
                    statusTone = ExpStatusTone.BUSY
                )
            }
            var resolvedUid = _state.value.uid
            try {
                val session = ThreadApi.session(account)
                resolvedUid = session.uid
                task.saveCachedUid(account.id, session.uid)
                _state.update {
                    it.copy(
                        uid = session.uid,
                        verifiedName = session.displayName,
                        threads = it.threads.map { item ->
                            item.copy(record = task.progress(session.uid, item.tid), isRunning = false)
                        }
                    )
                }

                // If running a single already-finished thread, refresh its forum EXP directly.
                if (tids.size == 1 && task.progress(session.uid, tids.first()).step == Step.FINISHED) {
                    val tid = tids.first()
                    updateItem(tid) { it.copy(isRunning = true) }
                    val summary = task.runForThread(
                        a = account,
                        session = session,
                        tid = tid,
                        interval = interval,
                        onTargetLoaded = { target ->
                            updateItem(tid) { it.copy(forum = target.forum, title = target.title) }
                        },
                        onStatus = { msg ->
                            _state.update { it.copy(statusText = "帖子 $tid · $msg", statusTone = ExpStatusTone.BUSY) }
                        },
                        onProgress = { rec ->
                            updateItem(tid) { it.copy(record = rec) }
                        }
                    )
                    val latest = task.progress(session.uid, tid)
                    updateItem(tid) { it.copy(record = latest, lastMessage = summary, isRunning = false) }
                    persistCurrentThreads(_state.value.threads)
                    _state.update { it.copy(statusText = summary, statusTone = ExpStatusTone.SUCCESS) }
                    return@launch
                }

                val summary = executeBatch(
                    tids = tids,
                    interval = interval,
                    readRecord = { tid -> task.progress(session.uid, tid) },
                    onThreadStart = { index, total, tid ->
                        _state.update {
                            it.copy(
                                activeTid = tid,
                                statusText = if (total > 1) "正在执行第 $index / $total 帖（$tid）…" else "正在执行帖子 $tid…",
                                statusTone = ExpStatusTone.BUSY,
                                threads = it.threads.map { item -> item.copy(isRunning = item.tid == tid) }
                            )
                        }
                    },
                    onWaitBetweenThreads = { index, total, tid, sec ->
                        _state.update {
                            it.copy(
                                activeTid = tid,
                                statusText = "防频控等待 ${sec}s 后处理第 $index / $total 帖（$tid）…",
                                statusTone = ExpStatusTone.BUSY
                            )
                        }
                    },
                    runSingle = { tid ->
                        task.runForThread(
                            a = account,
                            session = session,
                            tid = tid,
                            interval = interval,
                            onTargetLoaded = { target ->
                                updateItem(tid) { it.copy(forum = target.forum, title = target.title) }
                                persistCurrentThreads(_state.value.threads)
                            },
                            onStatus = { msg ->
                                val prefix = if (tids.size > 1) {
                                    val pos = tids.indexOf(tid) + 1
                                    "第 $pos / ${tids.size} 帖 · "
                                } else ""
                                _state.update { it.copy(statusText = "$prefix$msg", statusTone = ExpStatusTone.BUSY) }
                            },
                            onProgress = { rec ->
                                updateItem(tid) { it.copy(record = rec) }
                            }
                        )
                    },
                    onThreadResult = { tid, _, message ->
                        val latest = task.progress(session.uid, tid)
                        updateItem(tid) { it.copy(record = latest, lastMessage = message, isRunning = false) }
                        persistCurrentThreads(_state.value.threads)
                    }
                )

                val finalTone = when {
                    summary.stoppedEarlyReason != null -> ExpStatusTone.ERROR
                    summary.failed > 0 -> ExpStatusTone.WARN
                    else -> ExpStatusTone.SUCCESS
                }
                _state.update {
                    it.copy(
                        activeTid = null,
                        statusText = summary.formatText(),
                        statusTone = finalTone
                    )
                }
            } catch (cancel: CancellationException) {
                refreshAllRecords(resolvedUid)
                _state.update {
                    it.copy(
                        activeTid = null,
                        statusText = "已停止执行，当前已完成进度已自动保存。",
                        statusTone = ExpStatusTone.WARN
                    )
                }
                throw cancel
            } catch (e: Exception) {
                refreshAllRecords(resolvedUid)
                _state.update {
                    it.copy(
                        activeTid = null,
                        statusText = "已暂停 · " + (e.message ?: "请检查网络后再试。"),
                        statusTone = ExpStatusTone.ERROR
                    )
                }
            } finally {
                _state.update {
                    it.copy(
                        isBusy = false,
                        isRunningTask = false,
                        activeTid = null,
                        threads = it.threads.map { item -> item.copy(isRunning = false) }
                    )
                }
            }
        }
    }

    fun stopRunning() {
        if (!_state.value.isRunningTask) return
        activeJob?.cancel()
    }

    fun resetThread(account: TiebaAccount?, tid: Long) {
        val current = _state.value
        if (current.isBusy) return
        activeJob = viewModelScope.launch {
            _state.update { it.copy(isBusy = true) }
            try {
                val uid = current.uid.takeIf { it > 0L }
                    ?: account?.let { task.loadCachedUid(it.id) }
                    ?: 0L
                val fresh = task.reset(uid, tid)
                updateItem(tid) { it.copy(record = fresh, lastMessage = "已重置，点「一键完成」可重新执行") }
                persistCurrentThreads(_state.value.threads)
                _state.update {
                    it.copy(
                        statusText = "已重置帖子 $tid 的今日进度。",
                        statusTone = ExpStatusTone.READY
                    )
                }
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    private fun updateItem(tid: Long, transform: (ExpThreadItem) -> ExpThreadItem) {
        _state.update { st ->
            st.copy(threads = st.threads.map { if (it.tid == tid) transform(it) else it })
        }
    }

    private fun refreshAllRecords(uid: Long) {
        if (uid <= 0L) return
        _state.update { st ->
            st.copy(threads = st.threads.map { it.copy(record = task.progress(uid, it.tid), isRunning = false) })
        }
    }
}
