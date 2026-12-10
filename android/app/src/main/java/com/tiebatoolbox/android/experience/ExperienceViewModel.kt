package com.tiebatoolbox.android.experience

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.tiebatoolbox.android.sign.core.TiebaAccount
import kotlinx.coroutines.flow.StateFlow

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
    val backgroundEnabled: Boolean = true,
    val skipPostedEnabled: Boolean = true,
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
    init {
        ExperienceRunner.ensureInit(app.applicationContext)
    }

    internal val state: StateFlow<ExperienceUiState> = ExperienceRunner.state

    fun syncAccount(account: TiebaAccount?) = ExperienceRunner.syncAccount(account)

    fun updateInput(value: String) = ExperienceRunner.updateInput(value)

    fun updateInterval(value: String) = ExperienceRunner.updateInterval(value)

    fun setBackgroundEnabled(enabled: Boolean) = ExperienceRunner.setBackgroundEnabled(enabled)

    fun setSkipPostedEnabled(enabled: Boolean) = ExperienceRunner.setSkipPostedEnabled(enabled)

    fun addLinksFromInput(): Int = ExperienceRunner.addLinksFromInput()

    fun removeThread(tid: Long) = ExperienceRunner.removeThread(tid)

    fun clearAllThreads() = ExperienceRunner.clearAllThreads()

    fun runAll(account: TiebaAccount?) = ExperienceRunner.runAll(account)

    fun runSingleThread(account: TiebaAccount?, tid: Long) = ExperienceRunner.runSingleThread(account, tid)

    fun stopRunning() = ExperienceRunner.stopRunning()

    fun resetThread(account: TiebaAccount?, tid: Long) = ExperienceRunner.resetThread(account, tid)
}
