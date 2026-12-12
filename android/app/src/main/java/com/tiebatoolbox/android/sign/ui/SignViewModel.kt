package com.tiebatoolbox.android.sign.ui

import com.tiebatoolbox.android.TaskGate
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tiebatoolbox.android.sign.core.AccountStore
import com.tiebatoolbox.android.sign.core.AuthExpiredException
import com.tiebatoolbox.android.sign.core.CookieParser
import com.tiebatoolbox.android.sign.core.FollowedForum
import com.tiebatoolbox.android.sign.core.ForumSignStatus
import com.tiebatoolbox.android.sign.core.SignRunRecord
import com.tiebatoolbox.android.sign.core.TiebaAccount
import com.tiebatoolbox.android.sign.core.TiebaSignClient
import com.tiebatoolbox.android.sign.core.TimeFmt
import com.tiebatoolbox.android.sign.worker.DailySignScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.coroutines.coroutineContext

enum class StatusTone { READY, BUSY, SUCCESS, WARN, ERROR }
enum class ForumFilter { ALL, PENDING, DONE, FAILED }

data class SignUiState(
    val accounts: List<TiebaAccount> = emptyList(),
    val activeAccountId: String? = null,
    val forums: List<FollowedForum> = emptyList(),
    val logs: List<SignRunRecord> = emptyList(),
    val filter: ForumFilter = ForumFilter.ALL,
    val searchQuery: String = "",
    val isBusy: Boolean = false,
    val progressDone: Int = 0,
    val progressTotal: Int = 0,
    val statusText: String = "就绪 — 先登录或添加百度贴吧账号即可一键签到",
    val statusTone: StatusTone = StatusTone.READY,
    val scheduleEnabled: Boolean = false,
    val scheduleHour: Int = 7,
    val scheduleMinute: Int = 30
) {
    val activeAccount: TiebaAccount?
        get() = accounts.firstOrNull { it.id == activeAccountId } ?: accounts.firstOrNull()

    val totalCount: Int get() = forums.size
    val doneCount: Int get() = forums.count { it.isDone }
    val pendingCount: Int get() = forums.count { it.status == ForumSignStatus.PENDING || it.status == ForumSignStatus.SIGNING }
    val failedOrSkippedCount: Int get() = forums.count { it.status == ForumSignStatus.FAILED || it.status == ForumSignStatus.SKIPPED }
    val failedCount: Int get() = forums.count { it.status == ForumSignStatus.FAILED }
    val todayBonusExp: Int get() = forums.sumOf { it.bonusExp }

    val progressFraction: Float
        get() = if (progressTotal > 0) (progressDone.toFloat() / progressTotal.toFloat()).coerceIn(0f, 1f) else 0f

    val doneRateText: String
        get() = if (totalCount > 0) "${(doneCount * 100 / totalCount)}%" else ""

    val visibleForums: List<FollowedForum>
        get() {
            val term = searchQuery.trim()
            return forums.filter { f ->
                val filterOk = when (filter) {
                    ForumFilter.ALL -> true
                    ForumFilter.PENDING -> f.status == ForumSignStatus.PENDING || f.status == ForumSignStatus.SIGNING
                    ForumFilter.DONE -> f.isDone
                    ForumFilter.FAILED -> f.status == ForumSignStatus.FAILED || f.status == ForumSignStatus.SKIPPED
                }
                filterOk && (term.isEmpty() || f.name.contains(term, ignoreCase = true))
            }
        }
}

class SignViewModel(application: Application) : AndroidViewModel(application) {
    private val store = AccountStore(application)
    private val _state = MutableStateFlow(SignUiState())
    val state: StateFlow<SignUiState> = _state.asStateFlow()

    private var activeJob: Job? = null

    init {
        val accounts = store.loadAccounts()
        val activeId = store.loadActiveAccountId()?.takeIf { id -> accounts.any { it.id == id } }
            ?: accounts.firstOrNull()?.id
        val logs = store.loadLogs()
        val schedEnabled = store.isScheduleEnabled()
        val schedHour = store.scheduleHour()
        val schedMinute = store.scheduleMinute()
        _state.value = SignUiState(
            accounts = accounts,
            activeAccountId = activeId,
            logs = logs,
            scheduleEnabled = schedEnabled,
            scheduleHour = schedHour,
            scheduleMinute = schedMinute,
            statusText = if (accounts.isEmpty()) {
                "就绪 — 请先通过网页登录或粘贴 BDUSS 添加账号"
            } else {
                "已加载 ${accounts.size} 个本地账号，点击「一键签到」立即开始"
            }
        )
    }

    fun isNoticeSeen(): Boolean = store.isNoticeSeen()
    fun markNoticeSeen() = store.markNoticeSeen()

    fun setFilter(filter: ForumFilter) {
        _state.update { it.copy(filter = filter) }
    }

    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun selectAccount(accountId: String) {
        if (_state.value.isBusy) return
        if (_state.value.activeAccountId == accountId) return
        store.saveActiveAccountId(accountId)
        _state.update {
            it.copy(
                activeAccountId = accountId,
                forums = emptyList(),
                filter = ForumFilter.ALL,
                searchQuery = "",
                statusText = "已切换账号，点击「刷新关注吧」或直接「一键签到」",
                statusTone = StatusTone.READY
            )
        }
    }

    fun removeAccount(accountId: String) {
        if (_state.value.isBusy) return
        val next = _state.value.accounts.filterNot { it.id == accountId }
        val nextActive = if (_state.value.activeAccountId == accountId) next.firstOrNull()?.id else _state.value.activeAccountId
        store.remove(accountId)
        store.saveActiveAccountId(nextActive)
        _state.update {
            it.copy(
                accounts = next,
                activeAccountId = nextActive,
                forums = if (it.activeAccountId == accountId) emptyList() else it.forums,
                statusText = "已移除本地账号凭证",
                statusTone = StatusTone.READY
            )
        }
    }

    fun stopTask() {
        val job = activeJob
        if (job != null && job.isActive) {
            _state.update { it.copy(statusText = "正在停止当前签到任务…", statusTone = StatusTone.WARN) }
            job.cancel()
        }
    }

    fun updateSchedule(enabled: Boolean, hour: Int, minute: Int) {
        store.saveSchedule(enabled, hour, minute)
        DailySignScheduler.applySchedule(getApplication(), enabled, hour, minute)
        val hhmm = String.format("%02d:%02d", hour, minute)
        _state.update {
            it.copy(
                scheduleEnabled = enabled,
                scheduleHour = hour,
                scheduleMinute = minute,
                statusText = if (enabled) "已开启每日 $hhmm 后台自动签到" else "已关闭每日定时自动签到",
                statusTone = StatusTone.SUCCESS
            )
        }
    }

    fun addOrUpdateAccountFromRaw(rawCredential: String, onComplete: (Boolean, String) -> Unit = { _, _ -> }) {
        if (activeJob?.isActive == true) return
        val parsed = try {
            CookieParser.parseCredentials(rawCredential)
        } catch (e: Exception) {
            val msg = e.message ?: "凭证格式不正确"
            _state.update { it.copy(statusText = msg, statusTone = StatusTone.WARN) }
            onComplete(false, msg)
            return
        }
        addOrUpdateAccount(parsed.first, parsed.second, onComplete)
    }

    fun addOrUpdateAccount(bduss: String, stoken: String = "", onComplete: (Boolean, String) -> Unit = { _, _ -> }) {
        if (activeJob?.isActive == true) return
        activeJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    progressDone = 0,
                    progressTotal = 0,
                    statusText = "正在验证百度账号凭证并拉取关注贴吧…",
                    statusTone = StatusTone.BUSY
                )
            }
            try {
                val verified = TiebaSignClient.verifyAccount(bduss, stoken)
                val forums = TiebaSignClient.fetchFollowedForums(bduss, stoken, verified.uid)
                val existingList = _state.value.accounts.toMutableList()
                val sameIdx = existingList.indexOfFirst {
                    it.matchesLogin(bduss, verified.uid)
                }
                val savedAccount = if (sameIdx >= 0) {
                    val updated = existingList[sameIdx].copy(
                        uid = verified.uid.takeIf { it > 0 } ?: existingList[sameIdx].uid,
                        displayName = verified.displayName,
                        bduss = bduss,
                        stoken = stoken.ifBlank { if (existingList[sameIdx].bduss == bduss) existingList[sameIdx].stoken else "" }
                    )
                    existingList[sameIdx] = updated
                    updated
                } else {
                    val created = TiebaAccount(
                        id = UUID.randomUUID().toString(),
                        uid = verified.uid,
                        displayName = verified.displayName,
                        bduss = bduss,
                        stoken = stoken
                    )
                    existingList.add(created)
                    created
                }
                store.upsert(savedAccount)
                store.saveActiveAccountId(savedAccount.id)

                val msg = "已登录「${savedAccount.displayName}」，共找到 ${forums.size} 个关注贴吧"
                _state.update {
                    it.copy(
                        isBusy = false,
                        accounts = existingList,
                        activeAccountId = savedAccount.id,
                        forums = forums,
                        filter = ForumFilter.ALL,
                        searchQuery = "",
                        statusText = msg,
                        statusTone = StatusTone.SUCCESS
                    )
                }
                onComplete(true, msg)
            } catch (_: CancellationException) {
                _state.update { it.copy(isBusy = false, statusText = "已取消登录验证", statusTone = StatusTone.WARN) }
                onComplete(false, "已取消")
            } catch (e: Exception) {
                val msg = e.message ?: "验证失败"
                _state.update { it.copy(isBusy = false, statusText = "验证失败：$msg", statusTone = StatusTone.ERROR) }
                onComplete(false, msg)
            }
        }
    }

    fun refreshForums() {
        if (activeJob?.isActive == true) return
        val acc = _state.value.activeAccount ?: run {
            _state.update { it.copy(statusText = "请先登录或添加百度贴吧账号", statusTone = StatusTone.WARN) }
            return
        }
        activeJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    progressDone = 0,
                    progressTotal = 0,
                    statusText = "正在刷新「${acc.displayName}」的关注贴吧列表…",
                    statusTone = StatusTone.BUSY
                )
            }
            try {
                val verified = TiebaSignClient.verifyAccount(acc.bduss, acc.stoken)
                val forums = TiebaSignClient.fetchFollowedForums(acc.bduss, acc.stoken, verified.uid)
                updateAccountMeta(acc.id, displayName = verified.displayName)
                val unsigned = forums.count { !it.isDone }
                _state.update {
                    it.copy(
                        isBusy = false,
                        forums = forums,
                        statusText = "刷新完成：共 ${forums.size} 个关注吧，今日待签 $unsigned 个",
                        statusTone = StatusTone.SUCCESS
                    )
                }
            } catch (_: CancellationException) {
                _state.update { it.copy(isBusy = false, statusText = "已取消刷新", statusTone = StatusTone.WARN) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isBusy = false,
                        statusText = "刷新失败：${e.message ?: "网络异常"}",
                        statusTone = StatusTone.ERROR
                    )
                }
            }
        }
    }

    fun signCurrentAccount(onlyFailed: Boolean = false) {
        if (activeJob?.isActive == true) return
        val acc = _state.value.activeAccount ?: run {
            _state.update { it.copy(statusText = "请先登录或添加百度贴吧账号", statusTone = StatusTone.WARN) }
            return
        }
        activeJob = viewModelScope.launch {
            runSignForAccount(acc, onlyFailed = onlyFailed, showInUi = true)
        }
    }

    fun signAllAccounts() {
        if (activeJob?.isActive == true) return
        val all = _state.value.accounts
        if (all.isEmpty()) {
            _state.update { it.copy(statusText = "请先登录或添加百度贴吧账号", statusTone = StatusTone.WARN) }
            return
        }
        activeJob = viewModelScope.launch {
            var incomplete = 0
            var grandSigned = 0
            var grandAlready = 0
            var grandFailed = 0
            var grandExp = 0
            try {
                for ((idx, acc) in all.withIndex()) {
                    coroutineContext.ensureActive()
                    store.saveActiveAccountId(acc.id)
                    _state.update {
                        it.copy(
                            activeAccountId = acc.id,
                            statusText = "正在签到第 ${idx + 1}/${all.size} 个账号：${acc.displayName}…",
                            statusTone = StatusTone.BUSY
                        )
                    }
                    val rec = runSignForAccount(acc, onlyFailed = false, showInUi = true, keepBusy = idx < all.lastIndex)
                    if (rec == null) incomplete++ else {
                        grandSigned += rec.signedNow
                        grandAlready += rec.alreadySigned
                        grandFailed += rec.failed
                        grandExp += rec.totalBonusExp
                    }
                }
                _state.update {
                    it.copy(
                        isBusy = false,
                        statusText = "签到结束，未完成 $incomplete 个账号：新签 $grandSigned、原已签 $grandAlready、失败 $grandFailed（+$grandExp 经验）",
                        statusTone = if (grandFailed == 0 && incomplete == 0) StatusTone.SUCCESS else StatusTone.WARN
                    )
                }
            } catch (_: CancellationException) {
                _state.update { it.copy(isBusy = false, statusText = "已停止多账号签到，已完成部分已保存", statusTone = StatusTone.WARN) }
            }
        }
    }

    fun signSingleForum(forumName: String) {
        if (activeJob?.isActive == true) return
        val acc = _state.value.activeAccount ?: return
        val currentList = _state.value.forums.toMutableList()
        val idx = currentList.indexOfFirst { it.name == forumName }
        if (idx < 0) return
        val target = currentList[idx]
        if (target.isDone) return

        activeJob = viewModelScope.launch {
            currentList[idx] = target.copy(status = ForumSignStatus.SIGNING, message = "正在签到…")
            _state.update {
                it.copy(
                    isBusy = true,
                    forums = currentList.toList(),
                    statusText = "正在签到「${target.name}吧」…",
                    statusTone = StatusTone.BUSY
                )
            }
            try {
                val updated = TaskGate.once(acc.taskKey) {
                    val verified = TiebaSignClient.verifyAccount(acc.bduss, acc.stoken)
                    TiebaSignClient.signForum(target, acc.bduss, acc.stoken, verified.tbs)
                }
                currentList[idx] = updated
                _state.update {
                    it.copy(
                        isBusy = false,
                        forums = currentList.toList(),
                        statusText = "${updated.name}吧：${updated.message}",
                        statusTone = if (updated.isDone) StatusTone.SUCCESS else StatusTone.WARN
                    )
                }
            } catch (_: CancellationException) {
                currentList[idx] = target
                _state.update { it.copy(isBusy = false, forums = currentList.toList(), statusText = "已取消签到", statusTone = StatusTone.WARN) }
            } catch (e: Exception) {
                currentList[idx] = target.copy(status = ForumSignStatus.FAILED, message = e.message ?: "签到失败")
                _state.update {
                    it.copy(
                        isBusy = false,
                        forums = currentList.toList(),
                        statusText = "${target.name}吧签到失败：${e.message ?: "未知错误"}",
                        statusTone = StatusTone.ERROR
                    )
                }
            }
        }
    }

    private suspend fun runSignForAccount(
        acc: TiebaAccount,
        onlyFailed: Boolean,
        showInUi: Boolean,
        keepBusy: Boolean = false
    ): SignRunRecord? {
        _state.update {
            it.copy(
                isBusy = true,
                progressDone = 0,
                progressTotal = 0,
                statusText = "正在校验「${acc.displayName}」登录状态…",
                statusTone = StatusTone.BUSY
            )
        }
        if (!TaskGate.enter(acc.taskKey)) {
            _state.update { it.copy(isBusy = keepBusy, statusText = "此账号正在签到，未重复启动。", statusTone = StatusTone.WARN) }
            return null
        }
        val working = ArrayList<FollowedForum>()
        var signedNow = 0
        var alreadySigned = 0
        var skipped = 0
        var failed = 0
        var totalBonus = 0

        try {
            val verified = TiebaSignClient.verifyAccount(acc.bduss, acc.stoken)
            val initialForums = if (onlyFailed && _state.value.forums.isNotEmpty()) {
                _state.value.forums
            } else {
                _state.update { it.copy(statusText = "正在获取「${verified.displayName}」关注贴吧列表…") }
                TiebaSignClient.fetchFollowedForums(acc.bduss, acc.stoken, verified.uid)
            }
            working.addAll(initialForums)

            if (working.isEmpty()) {
                val msg = "未获取到关注的贴吧，请确认账号已关注贴吧或尝试重新登录"
                _state.update { it.copy(isBusy = keepBusy, forums = emptyList(), statusText = msg, statusTone = StatusTone.WARN) }
                return null
            }

            val targetIndices = working.indices.filter { idx ->
                val f = working[idx]
                if (onlyFailed) f.status == ForumSignStatus.FAILED else !f.isDone
            }
            alreadySigned = working.count { it.status == ForumSignStatus.ALREADY_SIGNED }
            signedNow = working.count { it.status == ForumSignStatus.SIGNED }
            skipped = working.count { it.status == ForumSignStatus.SKIPPED }
            totalBonus = working.sumOf { it.bonusExp }

            if (showInUi) {
                _state.update {
                    it.copy(
                        forums = working.toList(),
                        progressDone = 0,
                        progressTotal = targetIndices.size
                    )
                }
            }

            var processed = 0
            for (idx in targetIndices) {
                coroutineContext.ensureActive()
                val current = working[idx]
                working[idx] = current.copy(status = ForumSignStatus.SIGNING, message = "签到中…")
                if (showInUi) {
                    _state.update {
                        it.copy(
                            forums = working.toList(),
                            progressDone = processed,
                            progressTotal = targetIndices.size,
                            statusText = "正在签到（${processed + 1}/${targetIndices.size}）：${current.name}吧"
                        )
                    }
                }
                val startMs = System.currentTimeMillis()
                val res = TiebaSignClient.signForum(current, acc.bduss, acc.stoken, verified.tbs)
                working[idx] = res
                processed++

                when (res.status) {
                    ForumSignStatus.SIGNED -> {
                        signedNow++
                        totalBonus += res.bonusExp
                    }
                    ForumSignStatus.ALREADY_SIGNED -> alreadySigned++
                    ForumSignStatus.SKIPPED -> skipped++
                    else -> failed++
                }

                if (showInUi) {
                    _state.update {
                        it.copy(
                            forums = working.toList(),
                            progressDone = processed,
                            progressTotal = targetIndices.size,
                            statusText = "已处理 $processed/${targetIndices.size} · ${res.name}吧：${res.message}"
                        )
                    }
                }

                if (processed < targetIndices.size) {
                    val waitMs = 600L - (System.currentTimeMillis() - startMs)
                    if (waitMs > 0L) delay(waitMs)
                }
            }

            val now = TimeFmt.nowBeijing()
            val summary = "新签 $signedNow / 已签 $alreadySigned / 失败 $failed（+$totalBonus 经验）"
            val record = SignRunRecord(
                timestamp = now,
                accountName = verified.displayName,
                total = working.size,
                signedNow = signedNow,
                alreadySigned = alreadySigned,
                skipped = skipped,
                failed = failed,
                totalBonusExp = totalBonus,
                source = if (onlyFailed) "失败重试" else "手动一键签到"
            )
            val newLogs = store.appendLog(record)
            updateAccountMeta(acc.id, displayName = verified.displayName, lastSignTime = now, lastSignSummary = summary)

            _state.update {
                it.copy(
                    isBusy = keepBusy,
                    forums = working.toList(),
                    logs = newLogs,
                    progressDone = targetIndices.size,
                    progressTotal = targetIndices.size,
                    statusText = "签到完成：$summary",
                    statusTone = if (failed == 0) StatusTone.SUCCESS else StatusTone.WARN
                )
            }
            return record
        } catch (e: CancellationException) {
            for (i in working.indices) {
                if (working[i].status == ForumSignStatus.SIGNING) {
                    working[i] = working[i].copy(status = ForumSignStatus.PENDING, message = "已暂停")
                }
            }
            _state.update {
                it.copy(
                    isBusy = false,
                    forums = working.toList(),
                    statusText = "已停止签到，本次已新签 $signedNow 个吧（+$totalBonus 经验）",
                    statusTone = StatusTone.WARN
                )
            }
            throw e
        } catch (e: AuthExpiredException) {
            _state.update {
                it.copy(
                    isBusy = keepBusy,
                    forums = working.toList(),
                    statusText = e.message ?: "登录凭证已过期，请重新登录",
                    statusTone = StatusTone.ERROR
                )
            }
            return null
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    isBusy = keepBusy,
                    forums = working.toList(),
                    statusText = "签到中断：${e.message ?: "未知错误"}",
                    statusTone = StatusTone.ERROR
                )
            }
            return null
        } finally { TaskGate.leave(acc.taskKey) }
    }

    private fun updateAccountMeta(
        accountId: String,
        displayName: String? = null,
        lastSignTime: String? = null,
        lastSignSummary: String? = null
    ) {
        val updatedList = _state.value.accounts.map { acc ->
            if (acc.id == accountId) {
                acc.copy(
                    displayName = displayName ?: acc.displayName,
                    lastSignTime = lastSignTime ?: acc.lastSignTime,
                    lastSignSummary = lastSignSummary ?: acc.lastSignSummary
                )
            } else acc
        }
        updatedList.firstOrNull { it.id == accountId }?.let(store::updateResult)
        _state.update { it.copy(accounts = updatedList) }
    }
}
