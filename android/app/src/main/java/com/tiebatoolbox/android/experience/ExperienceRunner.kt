package com.tiebatoolbox.android.experience

import android.content.Context
import com.tiebatoolbox.android.sign.core.TiebaAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal object ExperienceRunner {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var initialized = false
    private lateinit var appContext: Context
    private lateinit var task: ExperienceTask

    private val _state = MutableStateFlow(ExperienceUiState())
    val state: StateFlow<ExperienceUiState> = _state.asStateFlow()

    private var boundAccountKey: String? = null
    private var activeJob: Job? = null

    fun ensureInit(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appContext = context.applicationContext
            task = ExperienceTask(appContext)
            _state.update {
                it.copy(
                    interval = task.loadInterval().toString(),
                    backgroundEnabled = task.loadBackgroundEnabled(),
                    skipPostedEnabled = task.loadSkipPostedEnabled()
                )
            }
            reloadThreadRecords(0L)
            initialized = true
        }
    }

    fun syncAccount(account: TiebaAccount?) {
        if (!initialized) return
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
        val todayStr = task.today()
        task.saveThreads(
            items.map {
                SavedExpThread(
                    tid = it.tid,
                    forum = it.forum,
                    title = it.title,
                    lastMessage = it.lastMessage,
                    lastMessageDay = todayStr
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

    fun setBackgroundEnabled(enabled: Boolean) {
        task.saveBackgroundEnabled(enabled)
        _state.update { it.copy(backgroundEnabled = enabled) }
    }

    fun setSkipPostedEnabled(enabled: Boolean) {
        if (_state.value.isBusy) return
        task.saveSkipPostedEnabled(enabled)
        _state.update { it.copy(skipPostedEnabled = enabled) }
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
        val keepBackground = _state.value.backgroundEnabled
        val skipPosted = _state.value.skipPostedEnabled
        // Mark busy synchronously before launching coroutine to prevent double-tap duplicate runs
        _state.update {
            it.copy(
                isBusy = true,
                isRunningTask = true,
                activeTid = null,
                statusText = "正在启动任务…",
                statusTone = ExpStatusTone.BUSY
            )
        }
        val fgsReady = if (keepBackground) {
            ExperienceForegroundService.start(
                appContext,
                title = "贴吧水帖经验运行中（共 ${tids.size} 帖）",
                text = "正在启动后台服务，可随时切后台或锁屏…"
            )
        } else {
            null
        }

        activeJob = scope.launch {
            // Wait briefly for ForegroundService promotion + WakeLock/WifiLock before first network call
            if (fgsReady != null) {
                withTimeoutOrNull(800L) { fgsReady.await() }
            }
            var finishNotice = ""
            _state.update {
                it.copy(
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

                // Fetch today's user post feed once per batch to quickly skip already-posted threads
                val todayUserPostTids = if (skipPosted) {
                    val msg = "正在核查今日已发过的帖子…"
                    _state.update { it.copy(statusText = msg, statusTone = ExpStatusTone.BUSY) }
                    if (keepBackground) ExperienceForegroundService.update(appContext, "贴吧水帖经验运行中", msg, force = true)
                    ThreadApi.fetchTodayPostedTids(session.uid, task.todayStartEpochSec())
                } else {
                    emptySet()
                }

                // If running a single already-finished thread, refresh its forum EXP directly.
                if (tids.size == 1 && task.progress(session.uid, tids.first()).step == Step.FINISHED) {
                    val tid = tids.first()
                    updateItem(tid) { it.copy(isRunning = true) }
                    val outcome = task.runForThread(
                        a = account,
                        session = session,
                        tid = tid,
                        interval = interval,
                        skipIfAlreadyPosted = false,
                        todayUserPostTids = emptySet(),
                        onTargetLoaded = { target ->
                            updateItem(tid) { it.copy(forum = target.forum, title = target.title) }
                        },
                        onStatus = { msg ->
                            val line = "帖子 $tid · $msg"
                            _state.update { it.copy(statusText = line, statusTone = ExpStatusTone.BUSY) }
                            if (keepBackground) ExperienceForegroundService.update(appContext, "贴吧水帖经验运行中", line)
                        },
                        onProgress = { rec ->
                            updateItem(tid) { it.copy(record = rec) }
                        }
                    )
                    val latest = task.progress(session.uid, tid)
                    updateItem(tid) { it.copy(record = latest, lastMessage = outcome.message, isRunning = false) }
                    persistCurrentThreads(_state.value.threads)
                    finishNotice = outcome.message
                    _state.update { it.copy(statusText = outcome.message, statusTone = ExpStatusTone.SUCCESS) }
                    return@launch
                }

                val summary = executeBatch(
                    tids = tids,
                    interval = interval,
                    readRecord = { tid -> task.progress(session.uid, tid) },
                    onThreadStart = { index, total, tid ->
                        val title = if (total > 1) "贴吧水帖经验（第 $index/$total 帖）" else "贴吧水帖经验运行中"
                        val line = if (total > 1) "正在执行第 $index / $total 帖（$tid）…" else "正在执行帖子 $tid…"
                        _state.update {
                            it.copy(
                                activeTid = tid,
                                statusText = line,
                                statusTone = ExpStatusTone.BUSY,
                                threads = it.threads.map { item -> item.copy(isRunning = item.tid == tid) }
                            )
                        }
                        if (keepBackground) ExperienceForegroundService.update(appContext, title, line, force = true)
                    },
                    onWaitBetweenThreads = { index, total, tid, sec ->
                        val title = "贴吧水帖经验（第 $index/$total 帖）"
                        val line = "防频控等待 ${sec}s 后处理第 $index / $total 帖（$tid）…"
                        _state.update {
                            it.copy(
                                activeTid = tid,
                                statusText = line,
                                statusTone = ExpStatusTone.BUSY
                            )
                        }
                        if (keepBackground) ExperienceForegroundService.update(appContext, title, line, force = false)
                    },
                    runSingle = { tid ->
                        task.runForThread(
                            a = account,
                            session = session,
                            tid = tid,
                            interval = interval,
                            skipIfAlreadyPosted = skipPosted,
                            todayUserPostTids = todayUserPostTids,
                            onTargetLoaded = { target ->
                                updateItem(tid) { it.copy(forum = target.forum, title = target.title) }
                                persistCurrentThreads(_state.value.threads)
                            },
                            onStatus = { msg ->
                                val pos = tids.indexOf(tid) + 1
                                val prefix = if (tids.size > 1) "第 $pos / ${tids.size} 帖 · " else ""
                                val line = "$prefix$msg"
                                _state.update { it.copy(statusText = line, statusTone = ExpStatusTone.BUSY) }
                                if (keepBackground) {
                                    val title = if (tids.size > 1) "贴吧水帖经验（第 $pos/${tids.size} 帖）" else "贴吧水帖经验运行中"
                                    val isStepChange = !msg.startsWith("等待 ")
                                    ExperienceForegroundService.update(appContext, title, line, force = isStepChange)
                                }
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

                val summaryText = summary.formatText()
                finishNotice = summaryText
                val finalTone = when {
                    summary.stoppedEarlyReason != null -> ExpStatusTone.ERROR
                    summary.failed > 0 -> ExpStatusTone.WARN
                    else -> ExpStatusTone.SUCCESS
                }
                _state.update {
                    it.copy(
                        activeTid = null,
                        statusText = summaryText,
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
                val errText = "已暂停 · " + (e.message ?: "请检查网络后再试。")
                finishNotice = errText
                _state.update {
                    it.copy(
                        activeTid = null,
                        statusText = errText,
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
                if (keepBackground) {
                    ExperienceForegroundService.finish(appContext, finishNotice)
                }
            }
        }
    }

    fun stopRunning() {
        if (!_state.value.isRunningTask) return
        activeJob?.cancel()
        if (initialized) {
            ExperienceForegroundService.finish(appContext, "")
        }
    }

    fun resetThread(account: TiebaAccount?, tid: Long) {
        val current = _state.value
        if (current.isBusy) return
        scope.launch {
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
