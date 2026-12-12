package com.tiebatoolbox.android.bili.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tiebatoolbox.android.bili.core.BiliAccount
import com.tiebatoolbox.android.bili.core.BiliAccountStatus
import com.tiebatoolbox.android.bili.core.BiliAccountStore
import com.tiebatoolbox.android.bili.core.BiliCookieParser
import com.tiebatoolbox.android.bili.core.BiliExpClient
import com.tiebatoolbox.android.bili.core.BiliExpConfig
import com.tiebatoolbox.android.bili.core.BiliRunRecord
import com.tiebatoolbox.android.bili.core.BiliStepLog
import com.tiebatoolbox.android.bili.core.BiliTime
import com.tiebatoolbox.android.bili.worker.BiliDailyExpScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class BiliStatusTone { READY, BUSY, SUCCESS, WARN, ERROR }

data class BiliUiState(
    val accounts: List<BiliAccount> = emptyList(),
    val activeAccountId: String? = null,
    val accountStatus: BiliAccountStatus? = null,
    val config: BiliExpConfig = BiliExpConfig(),
    val isBusy: Boolean = false,
    val statusText: String = "请先登录 B 站账号，支持网页登录或粘贴 Cookie",
    val statusTone: BiliStatusTone = BiliStatusTone.READY,
    val liveLogs: List<BiliStepLog> = emptyList(),
    val historyLogs: List<BiliRunRecord> = emptyList(),
    val scheduleEnabled: Boolean = false,
    val scheduleHour: Int = 8,
    val scheduleMinute: Int = 0
) {
    val activeAccount: BiliAccount?
        get() = accounts.firstOrNull { it.id == activeAccountId } ?: accounts.firstOrNull()
}

class BiliViewModel(app: Application) : AndroidViewModel(app) {
    private val store = BiliAccountStore(app)
    private val _state = MutableStateFlow(BiliUiState())
    val state: StateFlow<BiliUiState> = _state.asStateFlow()

    private var activeJob: Job? = null
    @Volatile
    private var cancelRequested = false

    init {
        val accounts = store.loadAccounts()
        val activeId = store.loadActiveAccountId()?.takeIf { id -> accounts.any { it.id == id } }
            ?: accounts.firstOrNull()?.id
        val cfg = store.loadConfig()
        val (schedEn, schedH, schedM) = store.loadSchedule()
        val logs = store.loadLogs()

        _state.value = BiliUiState(
            accounts = accounts,
            activeAccountId = activeId,
            config = cfg,
            historyLogs = logs,
            scheduleEnabled = schedEn,
            scheduleHour = schedH,
            scheduleMinute = schedM,
            statusText = if (accounts.isEmpty()) {
                "请先登录 B 站账号，支持网页登录自动提取或粘贴 Cookie"
            } else {
                "已加载 ${accounts.size} 个 B 站账号 · 可自由调节每日投币数（0~5 枚）"
            }
        )
        if (accounts.isNotEmpty()) {
            refreshStatus()
        }
    }

    fun selectAccount(accountId: String) {
        if (_state.value.isBusy) return
        store.saveActiveAccountId(accountId)
        _state.update { it.copy(activeAccountId = accountId, accountStatus = null, liveLogs = emptyList()) }
        refreshStatus()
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
                accountStatus = null,
                liveLogs = emptyList(),
                statusText = if (next.isEmpty()) "已移除本地 B 站账号" else "已移除账号，当前剩余 ${next.size} 个账号",
                statusTone = BiliStatusTone.READY
            )
        }
        if (next.isNotEmpty()) refreshStatus()
    }

    fun updateConfig(transform: (BiliExpConfig) -> BiliExpConfig) {
        val next = transform(_state.value.config).clamped()
        store.saveConfig(next)
        _state.update { it.copy(config = next) }
    }

    fun addOrUpdateAccountFromRaw(rawCookie: String, onDone: (Boolean, String) -> Unit) {
        val parsed = try {
            BiliCookieParser.parseRawCookie(rawCookie)
        } catch (e: Exception) {
            onDone(false, e.message ?: "Cookie 格式无效")
            return
        }
        addOrUpdateAccount(parsed.first, parsed.second, onDone)
    }

    fun addOrUpdateAccount(cookie: String, csrf: String, onDone: (Boolean, String) -> Unit) {
        if (_state.value.isBusy) {
            onDone(false, "正在执行任务，请稍候")
            return
        }
        activeJob = viewModelScope.launch {
            _state.update {
                it.copy(isBusy = true, statusText = "正在验证 B 站账号登录状态…", statusTone = BiliStatusTone.BUSY)
            }
            try {
                val status = BiliExpClient.fetchStatus(cookie)
                if (!status.isLogin) {
                    throw IllegalStateException("登录校验失败（${status.navMessage}），请重新获取 Cookie。")
                }
                val id = if (status.mid > 0L) "bili_${status.mid}" else "bili_${System.currentTimeMillis()}"
                val existing = _state.value.accounts.firstOrNull { it.id == id }
                val acc = BiliAccount(
                    id = id,
                    mid = status.mid,
                    uname = status.uname,
                    cookie = cookie,
                    csrf = csrf,
                    lastRunTime = existing?.lastRunTime.orEmpty(),
                    lastRunSummary = existing?.lastRunSummary.orEmpty()
                )
                val next = _state.value.accounts.filterNot { it.id == id } + acc
                store.upsert(acc)
                store.saveActiveAccountId(id)
                _state.update {
                    it.copy(
                        isBusy = false,
                        accounts = next,
                        activeAccountId = id,
                        accountStatus = status,
                        statusText = "已登录「${status.uname}」(Lv.${status.stats.currentLevel}) · 今日 ${status.stats.todayExp}/65 EXP",
                        statusTone = BiliStatusTone.SUCCESS
                    )
                }
                onDone(true, "账号「${status.uname}」已加密保存至本机")
            } catch (e: Exception) {
                val msg = e.message ?: "验证失败"
                _state.update { it.copy(isBusy = false, statusText = "验证失败：$msg", statusTone = BiliStatusTone.ERROR) }
                onDone(false, msg)
            }
        }
    }

    fun refreshStatus() {
        val acc = _state.value.activeAccount ?: return
        if (_state.value.isBusy) return
        activeJob = viewModelScope.launch {
            _state.update {
                it.copy(isBusy = true, statusText = "正在查询「${acc.uname}」今日经验进度…", statusTone = BiliStatusTone.BUSY)
            }
            try {
                val st = BiliExpClient.fetchStatus(acc.cookie)
                if (!st.isLogin) {
                    _state.update {
                        it.copy(
                            isBusy = false,
                            accountStatus = st,
                            statusText = "B站登录已失效（${st.navMessage}），请重新登录",
                            statusTone = BiliStatusTone.ERROR
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            isBusy = false,
                            accountStatus = st,
                            statusText = "Lv.${st.stats.currentLevel} · 硬币 ${"%.1f".format(st.money)} · 今日已获 ${st.stats.todayExp}/65 EXP",
                            statusTone = BiliStatusTone.SUCCESS
                        )
                    }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isBusy = false,
                        statusText = "查询失败：${e.message ?: "网络异常"}",
                        statusTone = BiliStatusTone.ERROR
                    )
                }
            }
        }
    }

    fun runCurrentAccount() {
        val acc = _state.value.activeAccount ?: return
        if (_state.value.isBusy) return
        cancelRequested = false
        val cfg = _state.value.config
        activeJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    liveLogs = emptyList(),
                    statusText = "正在为「${acc.uname}」执行 B 站每日经验任务（投币目标 ${cfg.targetCoins} 枚）…",
                    statusTone = BiliStatusTone.BUSY
                )
            }
            try {
                val res = BiliExpClient.runDailyTasks(
                    account = acc,
                    config = cfg,
                    onLogStep = { step ->
                        _state.update { s ->
                            s.copy(
                                liveLogs = s.liveLogs + step,
                                statusText = step.message
                            )
                        }
                    },
                    isCancelled = { cancelRequested }
                )
                val now = BiliTime.nowBeijing()
                val updatedAcc = acc.copy(
                    mid = res.status.mid,
                    uname = res.status.uname,
                    lastRunTime = now,
                    lastRunSummary = res.summary
                )
                val nextAccounts = _state.value.accounts.map { if (it.id == acc.id) updatedAcc else it }
                store.updateResult(updatedAcc)
                store.appendLog(
                    BiliRunRecord(
                        timestamp = now,
                        accountName = res.status.uname,
                        level = res.status.stats.currentLevel,
                        todayExp = res.status.stats.todayExp,
                        coinsTossed = res.coinsTossed,
                        remainingCoins = res.status.money,
                        loginDone = res.status.reward.login,
                        watchDone = res.status.reward.watch,
                        shareDone = res.status.reward.share,
                        summary = res.summary,
                        source = "手动执行"
                    )
                )
                _state.update {
                    it.copy(
                        isBusy = false,
                        accounts = nextAccounts,
                        accountStatus = res.status,
                        historyLogs = store.loadLogs(),
                        statusText = if (cancelRequested) "已手动停止 · ${res.summary}" else "完成！${res.summary}",
                        statusTone = if (cancelRequested || res.needsReview) BiliStatusTone.WARN else BiliStatusTone.SUCCESS
                    )
                }
            } catch (_: CancellationException) {
                _state.update { it.copy(isBusy = false, statusText = "任务已取消", statusTone = BiliStatusTone.WARN) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isBusy = false,
                        statusText = "执行失败：${e.message ?: "未知错误"}",
                        statusTone = BiliStatusTone.ERROR
                    )
                }
            }
        }
    }

    fun runAllAccounts() {
        val all = _state.value.accounts
        if (all.isEmpty() || _state.value.isBusy) return
        cancelRequested = false
        val cfg = _state.value.config
        activeJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    liveLogs = emptyList(),
                    statusText = "正在为全部 ${all.size} 个 B 站账号执行每日经验…",
                    statusTone = BiliStatusTone.BUSY
                )
            }
            val updated = all.toMutableList()
            var ok = 0
            var totalCoins = 0
            var activeStatus: BiliAccountStatus? = _state.value.accountStatus

            for (i in updated.indices) {
                if (cancelRequested) break
                val acc = updated[i]
                _state.update { it.copy(statusText = "账号 ${i + 1}/${updated.size}：${acc.uname}…") }
                try {
                    val res = BiliExpClient.runDailyTasks(
                        account = acc,
                        config = cfg,
                        onLogStep = { step ->
                            _state.update { s -> s.copy(liveLogs = s.liveLogs + step.copy(message = "[${acc.uname}] ${step.message}")) }
                        },
                        isCancelled = { cancelRequested }
                    )
                    val now = BiliTime.nowBeijing()
                    updated[i] = acc.copy(
                        mid = res.status.mid,
                        uname = res.status.uname,
                        lastRunTime = now,
                        lastRunSummary = res.summary
                    )
                    store.updateResult(updated[i])
                    if (acc.id == _state.value.activeAccount?.id) activeStatus = res.status
                    store.appendLog(
                        BiliRunRecord(
                            timestamp = now,
                            accountName = res.status.uname,
                            level = res.status.stats.currentLevel,
                            todayExp = res.status.stats.todayExp,
                            coinsTossed = res.coinsTossed,
                            remainingCoins = res.status.money,
                            loginDone = res.status.reward.login,
                            watchDone = res.status.reward.watch,
                            shareDone = res.status.reward.share,
                            summary = res.summary,
                            source = "全账号一键"
                        )
                    )
                    if (!res.needsReview) ok++
                    totalCoins += res.coinsTossed
                } catch (_: CancellationException) {
                    cancelRequested = true
                    break
                } catch (e: Exception) {
                    val err = BiliStepLog("error", "[${acc.uname}] 执行失败：${e.message}")
                    _state.update { s -> s.copy(liveLogs = s.liveLogs + err) }
                }
            }
            _state.update {
                it.copy(
                    isBusy = false,
                    accounts = updated,
                    accountStatus = activeStatus,
                    historyLogs = store.loadLogs(),
                    statusText = (if (cancelRequested) "已停止" else "执行结束") + " · 成功 $ok/${updated.size}，共投币 $totalCoins 枚",
                    statusTone = if (cancelRequested || ok < updated.size) BiliStatusTone.WARN else BiliStatusTone.SUCCESS
                )
            }
        }
    }

    fun stopTask() {
        cancelRequested = true
        activeJob?.cancel()
    }

    fun updateSchedule(enabled: Boolean, hour: Int, minute: Int) {
        store.saveSchedule(enabled, hour, minute)
        BiliDailyExpScheduler.applySchedule(getApplication(), enabled, hour, minute)
        _state.update {
            it.copy(scheduleEnabled = enabled, scheduleHour = hour, scheduleMinute = minute)
        }
    }
}
