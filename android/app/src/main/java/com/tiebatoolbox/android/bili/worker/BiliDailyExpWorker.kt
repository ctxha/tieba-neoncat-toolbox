package com.tiebatoolbox.android.bili.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tiebatoolbox.android.bili.core.BiliAccountStore
import com.tiebatoolbox.android.bili.core.BiliExpClient
import com.tiebatoolbox.android.bili.core.BiliRunRecord
import com.tiebatoolbox.android.bili.core.BiliTime
import java.util.Calendar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import java.util.concurrent.TimeUnit

class BiliDailyExpWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val store = BiliAccountStore(applicationContext)
        if (!store.loadSchedule().first) return Result.success()
        val accounts = store.loadAccounts().toMutableList()
        if (accounts.isEmpty()) return Result.success()
        val config = store.loadConfig()

        var okCount = 0
        var failCount = 0
        var totalCoins = 0

        for (i in accounts.indices) {
            currentCoroutineContext().ensureActive()
            val acc = accounts[i]
            if (store.loadAccounts().none { it == acc }) continue
            try {
                val res = BiliExpClient.runDailyTasks(acc, config)
                val now = BiliTime.nowBeijing()
                accounts[i] = acc.copy(
                    mid = res.status.mid,
                    uname = res.status.uname,
                    lastRunTime = now,
                    lastRunSummary = res.summary
                )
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
                        source = "每日定时"
                    )
                )
                if (res.needsReview) failCount++ else okCount++
                totalCoins += res.coinsTossed
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                val now = BiliTime.nowBeijing()
                accounts[i] = acc.copy(
                    lastRunTime = now,
                    lastRunSummary = "定时异常：${e.message ?: "未知错误"}"
                )
                failCount++
            }
            currentCoroutineContext().ensureActive()
            store.updateResult(accounts[i])
        }

        postNotification(
            "B站每日经验任务完成",
            "成功 $okCount 个账号，待检查 $failCount 个，本次共投币 $totalCoins 枚"
        )
        return Result.success()
    }

    private fun postNotification(title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "B站每日经验结果", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val n = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.checkbox_on_background)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(applicationContext).notify(NOTIFY_ID, n)
        } catch (_: SecurityException) {
        }
    }

    companion object {
        private const val CHANNEL_ID = "bili_daily_exp"
        private const val NOTIFY_ID = 20262
    }
}

object BiliDailyExpScheduler {
    private const val WORK_NAME = "bili_daily_auto_exp"

    fun computeInitialDelayMs(hour: Int, minute: Int, nowMs: Long = System.currentTimeMillis()): Long {
        val target = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= nowMs + 15_000L) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return (target.timeInMillis - nowMs).coerceAtLeast(15_000L)
    }

    fun applySchedule(context: Context, enabled: Boolean, hour: Int, minute: Int) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (!enabled) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = PeriodicWorkRequestBuilder<BiliDailyExpWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(computeInitialDelayMs(hour, minute), TimeUnit.MILLISECONDS)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
    }
}
