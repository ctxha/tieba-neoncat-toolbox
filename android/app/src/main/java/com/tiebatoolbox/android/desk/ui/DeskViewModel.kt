package com.tiebatoolbox.android.desk.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tiebatoolbox.android.desk.core.ForumGroup
import com.tiebatoolbox.android.desk.core.ForumSortMode
import com.tiebatoolbox.android.desk.core.PostKind
import com.tiebatoolbox.android.desk.core.PublicGrades
import com.tiebatoolbox.android.desk.core.ResolvedAccount
import com.tiebatoolbox.android.desk.core.ReplyRecord
import com.tiebatoolbox.android.desk.core.Reports
import com.tiebatoolbox.android.desk.core.SearchChannel
import com.tiebatoolbox.android.desk.core.ThreadReplySource
import com.tiebatoolbox.android.desk.core.TiebaClient
import com.tiebatoolbox.android.experience.extractThreadIds
import com.tiebatoolbox.android.desk.core.WorkbookReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

enum class StatusTone { READY, BUSY, SUCCESS, WARN, ERROR }
enum class ViewTab { FORUMS, POSTS }

data class DeskUiState(
    val targetInput: String = "",
    val searchChannel: SearchChannel = SearchChannel.TIEBA_ID,
    val verifyGrades: Boolean = true,
    val isBusy: Boolean = false,
    val statusText: String = "就绪 — 输入主页链接、贴吧 ID 或用户名开始采集",
    val statusTone: StatusTone = StatusTone.READY,
    val records: List<ReplyRecord> = emptyList(),
    val groups: List<ForumGroup> = emptyList(),
    val tab: ViewTab = ViewTab.FORUMS,
    val sortMode: ForumSortMode = ForumSortMode.BY_LEVEL,
    val searchQuery: String = "",
    val selectedForum: String? = null, // null = all, "" = missing forum
    val onlyMissing: Boolean = false,
    val fileLabel: String = "贴吧公开发言",
    val threadInput: String = "",
    val queryKind: PostKind = PostKind.REPLIES,
    val currentAccount: ResolvedAccount? = null,
    val resolvedInput: String = "",
    val resolvedChannel: SearchChannel? = null,
    val resultKind: PostKind? = null,
    val listHidden: Boolean = false,
    val datasetGeneration: Int = 0
) {
    // Keep the original account for level checks on existing results.
    val displayedAccount: ResolvedAccount?
        get() = currentAccount?.takeIf { resolvedChannel == searchChannel && resolvedInput == targetInput.trim() }

    val totalCount: Int get() = records.size
    val forumCount: Int get() = groups.count { it.name.isNotEmpty() }
    val gradedCount: Int get() = groups.sumOf { it.gradedCount }
    val missingCount: Int get() = totalCount - gradedCount
    val gradeRateText: String
        get() = if (totalCount > 0) String.format("%.1f%%", gradedCount * 100.0 / totalCount) else ""

    val visibleGroups: List<ForumGroup>
        get() {
            val term = searchQuery.trim()
            return groups.filter { g ->
                (selectedForum == null || g.name == selectedForum) &&
                    (term.isEmpty() ||
                        g.displayName.contains(term, ignoreCase = true) ||
                        g.replies.any { it.content.contains(term, true) || it.title.contains(term, true) })
            }
        }

    val visibleReplies: List<ReplyRecord>
        get() {
            val term = searchQuery.trim()
            return groups
                .asSequence()
                .filter { selectedForum == null || it.name == selectedForum }
                .flatMap { it.replies.asSequence() }
                .filter { r ->
                    (!onlyMissing || !r.hasGrade) &&
                        (term.isEmpty() ||
                            r.displayForum.contains(term, ignoreCase = true) ||
                            r.content.contains(term, ignoreCase = true) ||
                            r.title.contains(term, ignoreCase = true))
                }
                .toList()
        }
}

class DeskViewModel : ViewModel() {
    private val _state = MutableStateFlow(DeskUiState())
    val state: StateFlow<DeskUiState> = _state.asStateFlow()

    private var activeJob: Job? = null

    fun setTargetInput(value: String) {
        _state.update {
            val capped = when (it.searchChannel) {
                SearchChannel.TIEBA_ID -> value.take(TiebaClient.TIEBA_ID_MAX_CHARS)
                SearchChannel.USERNAME -> value.take(60)
                SearchChannel.HOME_LINK -> value.take(300)
            }
            it.copy(targetInput = capped)
        }
    }

    fun setSearchChannel(channel: SearchChannel) {
        _state.update {
            val capped = when (channel) {
                SearchChannel.TIEBA_ID -> it.targetInput.take(TiebaClient.TIEBA_ID_MAX_CHARS)
                SearchChannel.USERNAME -> it.targetInput.take(60)
                SearchChannel.HOME_LINK -> it.targetInput.take(300)
            }
            it.copy(searchChannel = channel, targetInput = capped)
        }
    }

    fun setThreadInput(input: String) {
        _state.update { it.copy(threadInput = input.take(2048)) }
    }

    fun setQueryKind(kind: PostKind) {
        _state.update { if (it.isBusy) it else it.copy(queryKind = kind) }
    }

    fun setVerifyGrades(enabled: Boolean) {
        _state.update { it.copy(verifyGrades = enabled) }
    }

    fun setTab(tab: ViewTab) {
        _state.update { it.copy(tab = tab) }
    }

    fun setSortMode(mode: ForumSortMode) {
        _state.update {
            if (it.sortMode == mode) it
            else it.copy(
                sortMode = mode,
                groups = Reports.groups(it.records, mode),
                statusText = "已切换为「${mode.label}」（导出 Excel 同步按此排序）"
            )
        }
    }

    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun setSelectedForum(forumName: String?) {
        _state.update { it.copy(selectedForum = forumName) }
    }

    fun setOnlyMissing(only: Boolean) {
        _state.update { it.copy(onlyMissing = only) }
    }

    fun openForumDetail(forumName: String) {
        _state.update {
            it.copy(
                tab = ViewTab.POSTS,
                selectedForum = forumName,
                searchQuery = "",
                onlyMissing = false
            )
        }
    }

    fun returnToAllForums() {
        _state.update {
            it.copy(
                tab = ViewTab.FORUMS,
                selectedForum = null,
                searchQuery = "",
                onlyMissing = false
            )
        }
    }

    fun stopTask() {
        val job = activeJob
        if (job != null && job.isActive) {
            _state.update { it.copy(statusText = "正在停止并保留已采集记录…", statusTone = StatusTone.WARN) }
            job.cancel()
        }
    }

    fun startCollect() {
        if (activeJob?.isActive == true) return
        val input = _state.value.targetInput.trim()
        val channel = _state.value.searchChannel
        val kind = _state.value.queryKind
        val tid = if (kind == PostKind.IN_THREAD) {
            extractThreadIds(_state.value.threadInput).singleOrNull() ?: run {
                _state.update { it.copy(statusText = "请粘贴一个贴吧原帖链接", statusTone = StatusTone.WARN) }
                return
            }
        } else null
        val doGrades = _state.value.verifyGrades
        if (input.isEmpty()) {
            val msg = when (channel) {
                SearchChannel.TIEBA_ID -> "请输入或粘贴包含数字贴吧 ID 的内容（限 50 字）"
                SearchChannel.HOME_LINK -> "请粘贴贴吧个人主页链接或 tb. 开头 portrait"
                SearchChannel.USERNAME -> "请输入百度用户名"
            }
            _state.update { it.copy(statusText = msg, statusTone = StatusTone.WARN) }
            return
        }

        activeJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    currentAccount = null,
                    resultKind = kind,
                    listHidden = false,
                    statusText = "正在识别账号…",
                    statusTone = StatusTone.BUSY,
                    records = emptyList(),
                    groups = emptyList(),
                    searchQuery = "",
                    selectedForum = null,
                    onlyMissing = false,
                    tab = if (kind == PostKind.REPLIES) ViewTab.FORUMS else ViewTab.POSTS,
                    datasetGeneration = it.datasetGeneration + 1
                )
            }
            val collected = ArrayList<ReplyRecord>()
            val seenIds = HashSet<String>()
            val pageSignatures = HashSet<String>()
            var currentPage = 1

            try {
                val account = TiebaClient.resolveAccount(input, channel)
                val thread = tid?.let { ThreadReplySource(it, account) }
                val safeLabel = account.displayName
                    .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
                    .take(24)
                    .ifBlank { "贴吧公开发言" }
                _state.update {
                    it.copy(
                        currentAccount = account,
                        resolvedInput = input,
                        resolvedChannel = channel,
                        fileLabel = "${safeLabel}_公开${kind.label}",
                        statusText = "已识别账号：${account.displayName}，正在读取第 1 页…"
                    )
                }

                val grades = if (doGrades) {
                    PublicGrades(concurrency = 3) { checked, found ->
                        _state.update {
                            it.copy(statusText = "第 $currentPage 页 · 已核验 $checked 条，补到等级 $found 条")
                        }
                    }
                } else null

                while (true) {
                    coroutineContext.ensureActive()
                    val progress = thread?.progress ?: "第 $currentPage 页"
                    _state.update {
                        it.copy(statusText = "正在读取$progress，已取得 ${collected.size} 条${kind.label}…")
                    }
                    val fetchStart = System.currentTimeMillis()
                    val batch = thread?.next() ?: TiebaClient.fetchUserPostPage(account, currentPage, rn = 50, kind = kind)
                    if (batch.listHidden) {
                        _state.update {
                            it.copy(
                                isBusy = false,
                                listHidden = true,
                                statusTone = StatusTone.WARN,
                                statusText = if (collected.isEmpty()) "贴吧未开放该账号的${kind.label}列表"
                                    else "后续${kind.label}列表受限，保留已读取的 ${collected.size} 条"
                            )
                        }
                        return@launch
                    }
                    if (batch.pageKeys.isNotEmpty()) {
                        val sig = batch.pageKeys.sorted().joinToString(",")
                        if (!pageSignatures.add(sig) && batch.hasMore) {
                            break
                        }
                    }
                    val added = batch.rows.filter { seenIds.add(it.recordKey) }
                    val finalBatch = if (doGrades && grades != null && added.isNotEmpty()) {
                        grades.fill(added, account.portrait)
                    } else {
                        added
                    }
                    if (finalBatch.isNotEmpty()) {
                        collected.addAll(finalBatch)
                        val snapshot = collected.toList()
                        val grouped = Reports.groups(snapshot, _state.value.sortMode)
                        _state.update {
                            it.copy(
                                records = snapshot,
                                groups = grouped,
                                statusText = "第 $currentPage 页完成，累计 ${snapshot.size} 条${kind.label}（${grouped.count { g -> g.name.isNotEmpty() }} 个吧）"
                            )
                        }
                    }
                    if (!batch.hasMore) break
                    currentPage++
                    val elapsed = System.currentTimeMillis() - fetchStart
                    val waitMs = 550L - elapsed
                    if (waitMs > 0L) delay(waitMs)
                }

                val finalList = collected.toList()
                _state.update {
                    it.copy(
                        isBusy = false,
                        records = finalList,
                        groups = Reports.groups(finalList, it.sortMode),
                        statusText = when {
                            thread?.incomplete == true -> "部分楼中楼未完整返回，已查到 ${finalList.size} 条"
                            thread != null -> "已核对指定原帖，查到该账号 ${finalList.size} 条公开回复"
                            finalList.isEmpty() && kind == PostKind.REPLIES -> "主页未查到公开回复，可用「按原帖查」核对"
                            finalList.isEmpty() -> "未查到公开${kind.label}"
                            else -> "采集完成，共 ${finalList.size} 条${kind.label}，可从右上角导出 Excel 或 CSV"
                        },
                        statusTone = if (thread?.incomplete == true) StatusTone.WARN else StatusTone.SUCCESS
                    )
                }
            } catch (_: CancellationException) {
                val partial = collected.toList()
                _state.update {
                    it.copy(
                        isBusy = false,
                        records = partial,
                        groups = Reports.groups(partial, it.sortMode),
                        statusText = "已停止采集，保留 ${partial.size} 条记录可供查看和导出",
                        statusTone = StatusTone.WARN
                    )
                }
            } catch (e: Exception) {
                val partial = collected.toList()
                _state.update {
                    it.copy(
                        isBusy = false,
                        records = partial,
                        groups = Reports.groups(partial, it.sortMode),
                        statusText = "采集未完成：${e.message ?: "未知错误"}",
                        statusTone = StatusTone.ERROR
                    )
                }
            }
        }
    }

    fun recheckGrades() {
        if (activeJob?.isActive == true) return
        val current = _state.value.records
        if (current.isEmpty()) {
            _state.update { it.copy(statusText = "当前没有可补查等级的记录，请先采集或打开 CSV", statusTone = StatusTone.WARN) }
            return
        }
        val portrait = _state.value.currentAccount?.portrait
        activeJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    statusText = "正在从公开原帖补查缺失等级…",
                    statusTone = StatusTone.BUSY
                )
            }
            val working = current.toMutableList()
            try {
                val checker = PublicGrades(concurrency = 3) { checked, found ->
                    _state.update { it.copy(statusText = "已核验 $checked 条原帖，补到等级 $found 条") }
                }
                var start = 0
                while (start < working.size) {
                    coroutineContext.ensureActive()
                    val end = minOf(start + 50, working.size)
                    val updatedSlice = checker.fill(working.subList(start, end).toList(), portrait)
                    for (i in updatedSlice.indices) {
                        working[start + i] = updatedSlice[i]
                    }
                    val snap = working.toList()
                    _state.update { it.copy(records = snap, groups = Reports.groups(snap, it.sortMode)) }
                    start = end
                }
                val doneList = working.toList()
                _state.update {
                    it.copy(
                        isBusy = false,
                        records = doneList,
                        groups = Reports.groups(doneList, it.sortMode),
                        statusText = "补查完成，现有 ${doneList.count { r -> r.hasGrade }}/${doneList.size} 条包含有效吧等级",
                        statusTone = StatusTone.SUCCESS
                    )
                }
            } catch (_: CancellationException) {
                val snap = working.toList()
                _state.update {
                    it.copy(
                        isBusy = false,
                        records = snap,
                        groups = Reports.groups(snap, it.sortMode),
                        statusText = "已停止补查，已核验结果已保留",
                        statusTone = StatusTone.WARN
                    )
                }
            } catch (e: Exception) {
                val snap = working.toList()
                _state.update {
                    it.copy(
                        isBusy = false,
                        records = snap,
                        groups = Reports.groups(snap, it.sortMode),
                        statusText = "补查未完成：${e.message ?: "未知错误"}",
                        statusTone = StatusTone.ERROR
                    )
                }
            }
        }
    }

    fun importCsv(inputProvider: () -> InputStream?, displayName: String) {
        if (activeJob?.isActive == true) return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, statusText = "正在读取 CSV…", statusTone = StatusTone.BUSY) }
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val stream = inputProvider() ?: throw IllegalStateException("无法打开所选文件。")
                    stream.use { Reports.readCsv(it) }
                }
                val baseName = displayName.substringBeforeLast('.').ifBlank { "贴吧公开发言" }
                _state.update {
                    it.copy(
                        isBusy = false,
                        records = loaded,
                        groups = Reports.groups(loaded, it.sortMode),
                        fileLabel = baseName,
                        currentAccount = null,
                        resultKind = null,
                        listHidden = false,
                        searchQuery = "",
                        selectedForum = null,
                        onlyMissing = false,
                        tab = ViewTab.FORUMS,
                        datasetGeneration = it.datasetGeneration + 1,
                        statusText = "已打开 $displayName（${loaded.size} 条发言）",
                        statusTone = StatusTone.SUCCESS
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isBusy = false,
                        statusText = "打开失败：${e.message ?: "文件格式无法识别"}",
                        statusTone = StatusTone.ERROR
                    )
                }
            }
        }
    }

    fun exportCsv(outputProvider: () -> OutputStream?, onDone: (String) -> Unit = {}) {
        val snapshot = _state.value.records
        if (snapshot.isEmpty()) return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val out = outputProvider() ?: throw IllegalStateException("无法写入目标文件。")
                    out.use { Reports.writeDetailCsv(snapshot, it, includeLevel = true) }
                }
                val msg = "已导出 ${snapshot.size} 条发言为 CSV"
                _state.update { it.copy(statusText = msg, statusTone = StatusTone.SUCCESS) }
                onDone(msg)
            } catch (e: Exception) {
                _state.update { it.copy(statusText = "导出 CSV 失败：${e.message}", statusTone = StatusTone.ERROR) }
            }
        }
    }

    fun exportExcel(
        templateProvider: () -> InputStream,
        outputProvider: () -> OutputStream?,
        onDone: (String) -> Unit = {}
    ) {
        val snapshot = _state.value.records
        val sortMode = _state.value.sortMode
        if (snapshot.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(statusText = "正在生成 Excel 工作簿（${sortMode.shortLabel}）…", statusTone = StatusTone.BUSY) }
            try {
                withContext(Dispatchers.IO) {
                    val out = outputProvider() ?: throw IllegalStateException("无法写入目标文件。")
                    templateProvider().use { tpl ->
                        out.use { WorkbookReport.save(tpl, snapshot, it, sortMode) }
                    }
                }
                val msg = "已导出 ${snapshot.size} 条发言至 Excel（${sortMode.label}）"
                _state.update { it.copy(statusText = msg, statusTone = StatusTone.SUCCESS) }
                onDone(msg)
            } catch (e: Exception) {
                _state.update { it.copy(statusText = "导出 Excel 失败：${e.message}", statusTone = StatusTone.ERROR) }
            }
        }
    }
}
