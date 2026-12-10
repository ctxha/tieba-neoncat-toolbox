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

internal data class ExperienceUiState(
    val input: String = "",
    val interval: String = "15",
    val target: Target? = null,
    val uid: Long = 0L,
    val verifiedName: String = "",
    val record: Record? = null,
    val isStaleDay: Boolean = false,
    val allowed: Boolean = false,
    val recoveryLink: String = "",
    val isBusy: Boolean = false,
    val isRunningTask: Boolean = false,
    val statusText: String = "粘贴吧务指定的经验帖链接，先预览核对后再手动开始。",
    val statusTone: ExpStatusTone = ExpStatusTone.READY
) {
    val step: Step get() = record?.step ?: Step.READY
    val completed: Int get() = record?.completed ?: 0
    val parsedTid: Long? get() = threadId(input)
    val parsedInterval: Int? get() = interval.toIntOrNull()?.takeIf { it in 1..3600 }
}

class ExperienceViewModel(app: Application) : AndroidViewModel(app) {
    private val task = ExperienceTask(app.applicationContext)
    private val _state = MutableStateFlow(ExperienceUiState())
    internal val state: StateFlow<ExperienceUiState> = _state.asStateFlow()

    private var boundAccountKey: String? = null
    private var activeJob: Job? = null

    fun syncAccount(account: TiebaAccount?) {
        val nextKey = account?.let { "${it.id}:${it.bduss}" }
        if (boundAccountKey == nextKey) return
        boundAccountKey = nextKey
        if (_state.value.isBusy) return
        _state.update {
            it.copy(
                target = null,
                uid = 0L,
                verifiedName = "",
                record = null,
                isStaleDay = false,
                allowed = false,
                recoveryLink = "",
                statusText = if (account == null) {
                    "请先到「贴吧签到」绑定百度账号。"
                } else {
                    "已切换至「${account.displayName}」，请粘贴帖子链接并预览核对。"
                },
                statusTone = ExpStatusTone.READY
            )
        }
    }

    fun updateInput(value: String) {
        if (_state.value.isBusy) return
        _state.update {
            it.copy(
                input = value,
                target = null,
                record = null,
                isStaleDay = false,
                allowed = false,
                recoveryLink = "",
                statusText = if (value.isBlank()) "粘贴吧务指定的经验帖链接，先预览核对后再手动开始。" else "",
                statusTone = ExpStatusTone.READY
            )
        }
    }

    fun updateInterval(value: String) {
        if (_state.value.isBusy) return
        val filtered = value.filter { it.isDigit() }.take(4)
        _state.update { it.copy(interval = filtered) }
    }

    fun setAllowed(checked: Boolean) {
        if (_state.value.isBusy) return
        _state.update { it.copy(allowed = checked) }
    }

    fun updateRecoveryLink(value: String) {
        if (_state.value.isBusy) return
        _state.update { it.copy(recoveryLink = value) }
    }

    fun loadTarget(account: TiebaAccount?) {
        val current = _state.value
        if (current.isBusy) return
        if (account == null) {
            _state.update {
                it.copy(statusText = "请先到「贴吧签到」绑定贴吧账号。", statusTone = ExpStatusTone.WARN)
            }
            return
        }
        val tid = threadId(current.input)
        if (tid == null) {
            _state.update {
                it.copy(statusText = "未能识别贴吧帖子链接，请粘贴完整链接（如 https://tieba.baidu.com/p/123456）。", statusTone = ExpStatusTone.WARN)
            }
            return
        }
        activeJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    isRunningTask = false,
                    target = null,
                    record = null,
                    isStaleDay = false,
                    allowed = false,
                    recoveryLink = "",
                    statusText = "正在读取帖子信息并校验绑定账号…",
                    statusTone = ExpStatusTone.BUSY
                )
            }
            try {
                val target = ThreadApi.inspect(tid)
                val session = ThreadApi.session(account)
                val saved = task.progress(session.uid, target)
                val stale = isStaleUnfinished(saved)
                val hint = when {
                    saved.step == Step.FINISHED -> "今日该帖经验任务已完成，可点击「只刷新经验」复核。"
                    saved.step == Step.REPLY_PENDING || saved.step == Step.LIKE_PENDING ->
                        "检测到上次操作结果待核对，请先打开原帖查看后选择实际结果。"
                    stale -> "检测到此前未完成进度（${saved.day}），可继续执行或点「重置进度」重新开始。"
                    else -> "帖子信息已核验。可点「打开原帖」查看吧务规则，确认勾选后手动开始。"
                }
                val tone = when {
                    saved.step == Step.FINISHED -> ExpStatusTone.SUCCESS
                    saved.step == Step.REPLY_PENDING || saved.step == Step.LIKE_PENDING || stale -> ExpStatusTone.WARN
                    else -> ExpStatusTone.READY
                }
                _state.update {
                    it.copy(
                        target = target,
                        uid = session.uid,
                        verifiedName = session.displayName,
                        record = saved,
                        isStaleDay = stale,
                        statusText = hint,
                        statusTone = tone
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        statusText = "读取失败 · " + (e.message ?: "请检查网络后再试。"),
                        statusTone = ExpStatusTone.ERROR
                    )
                }
            } finally {
                _state.update { it.copy(isBusy = false, isRunningTask = false) }
            }
        }
    }

    fun startOrContinue(account: TiebaAccount?) {
        val current = _state.value
        val target = current.target ?: return
        if (current.isBusy || account == null || current.uid <= 0L) return
        val interval = current.parsedInterval ?: 15
        if (current.step != Step.FINISHED && !current.allowed) return

        activeJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    isRunningTask = true,
                    statusText = "正在启动任务…",
                    statusTone = ExpStatusTone.BUSY
                )
            }
            try {
                val summary = task.run(
                    a = account,
                    expectedUid = current.uid,
                    t = target,
                    expectedStep = current.step,
                    interval = interval,
                    onStatus = { msg ->
                        _state.update { it.copy(statusText = msg, statusTone = ExpStatusTone.BUSY) }
                    },
                    onProgress = { rec ->
                        _state.update { it.copy(record = rec, isStaleDay = isStaleUnfinished(rec)) }
                    }
                )
                val finalRec = task.progress(current.uid, target)
                _state.update {
                    it.copy(
                        record = finalRec,
                        isStaleDay = isStaleUnfinished(finalRec),
                        statusText = summary,
                        statusTone = if (finalRec.step == Step.FINISHED) ExpStatusTone.SUCCESS else ExpStatusTone.READY
                    )
                }
            } catch (cancel: CancellationException) {
                val latest = task.progress(current.uid, target)
                _state.update {
                    it.copy(
                        record = latest,
                        isStaleDay = isStaleUnfinished(latest),
                        statusText = "已手动暂停任务，当前进度已安全保存（${latest.completed} / $REPLY_COUNT）。",
                        statusTone = ExpStatusTone.WARN
                    )
                }
                throw cancel
            } catch (e: Exception) {
                val latest = task.progress(current.uid, target)
                _state.update {
                    it.copy(
                        record = latest,
                        isStaleDay = isStaleUnfinished(latest),
                        statusText = "已暂停 · " + (e.message ?: "请检查网络后再试。"),
                        statusTone = ExpStatusTone.ERROR
                    )
                }
            } finally {
                _state.update { it.copy(isBusy = false, isRunningTask = false) }
            }
        }
    }

    fun stopRunning() {
        if (!_state.value.isRunningTask) return
        activeJob?.cancel()
    }

    fun reconcile(observed: Boolean) {
        val current = _state.value
        val target = current.target ?: return
        if (current.isBusy || current.uid <= 0L) return
        activeJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    statusText = "正在核实并保存人工核对结果…",
                    statusTone = ExpStatusTone.BUSY
                )
            }
            try {
                val updated = task.reconcile(
                    uid = current.uid,
                    t = target,
                    expected = current.step,
                    observed = observed,
                    recoveryLink = current.recoveryLink
                )
                _state.update {
                    it.copy(
                        record = updated,
                        isStaleDay = isStaleUnfinished(updated),
                        recoveryLink = "",
                        statusText = "核对结果已保存，可点击下方按钮继续。",
                        statusTone = ExpStatusTone.SUCCESS
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                val latest = task.progress(current.uid, target)
                _state.update {
                    it.copy(
                        record = latest,
                        isStaleDay = isStaleUnfinished(latest),
                        statusText = "核对未通过 · " + (e.message ?: "请检查输入的楼层链接。"),
                        statusTone = ExpStatusTone.ERROR
                    )
                }
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    fun resetProgress() {
        val current = _state.value
        val target = current.target ?: return
        if (current.isBusy || current.uid <= 0L) return
        activeJob = viewModelScope.launch {
            _state.update { it.copy(isBusy = true) }
            try {
                val fresh = task.reset(current.uid, target.tid)
                _state.update {
                    it.copy(
                        record = fresh,
                        isStaleDay = false,
                        recoveryLink = "",
                        statusText = "已重置本帖本地进度，核对规则后可重新开始。",
                        statusTone = ExpStatusTone.READY
                    )
                }
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    private fun isStaleUnfinished(r: Record): Boolean {
        return r.day != task.today() && (r.completed > 0 || r.step != Step.READY)
    }
}
