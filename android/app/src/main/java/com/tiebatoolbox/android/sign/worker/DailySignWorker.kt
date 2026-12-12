package com.tiebatoolbox.android.sign.worker

import com.tiebatoolbox.android.TaskGate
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
import com.tiebatoolbox.android.sign.core.AccountStore
import com.tiebatoolbox.android.sign.core.ForumSignStatus
import com.tiebatoolbox.android.sign.core.SignRunRecord
import com.tiebatoolbox.android.sign.core.TiebaSignClient
import com.tiebatoolbox.android.sign.core.TimeFmt
import kotlinx.coroutines.delay
import java.util.Calendar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import java.util.concurrent.TimeUnit

class DailySignWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val store = AccountStore(applicationContext)
        if (!store.isScheduleEnabled()) return Result.success()
        val accounts = store.loadAccounts().toMutableList()
        if (accounts.isEmpty()) return Result.success()

        var totalSignedAll = 0
        var totalAlreadyAll = 0
        var totalFailedAll = 0
        var totalExpAll = 0

        for (i in accounts.indices) {
            currentCoroutineContext().ensureActive()
            val acc = accounts[i]
            if (store.loadAccounts().none { it == acc }) continue
            if (!TaskGate.enter(acc.taskKey)) continue
            try {
                val verified = TiebaSignClient.verifyAccount(acc.bduss, acc.stoken)
                val forums = TiebaSignClient.fetchFollowedForums(acc.bduss, acc.stoken, verified.uid)
                var signedNow = 0
                var alreadySigned = 0
                var skipped = 0
                var failed = 0
                var bonusExp = 0

                for (forum in forums) {
                    currentCoroutineContext().ensureActive()
                    if (forum.status == ForumSignStatus.ALREADY_SIGNED) {
                        alreadySigned++
                        continue
                    }
                    val res = TiebaSignClient.signForum(forum, acc.bduss, acc.stoken, verified.tbs)
                    when (res.status) {
                        ForumSignStatus.SIGNED -> {
                            signedNow++
                            bonusExp += res.bonusExp
                        }
                        ForumSignStatus.ALREADY_SIGNED -> alreadySigned++
                        ForumSignStatus.SKIPPED -> skipped++
                        else -> failed++
                    }
                    delay(650L)
                }

                val now = TimeFmt.nowBeijing()
                val summary = "新签 $signedNow / 已签 $alreadySigned / 失败 $failed（+$bonusExp 经验）"
                accounts[i] = acc.copy(
                    displayName = verified.displayName,
                    lastSignTime = now,
                    lastSignSummary = summary
                )
                store.appendLog(
                    SignRunRecord(
                        timestamp = now,
                        accountName = verified.displayName,
                        total = forums.size,
                        signedNow = signedNow,
                        alreadySigned = alreadySigned,
                        skipped = skipped,
                        failed = failed,
                        totalBonusExp = bonusExp,
                        source = "每日定时"
                    )
                )
                totalSignedAll += signedNow
                totalAlreadyAll += alreadySigned
                totalFailedAll += failed
                totalExpAll += bonusExp
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                val now = TimeFmt.nowBeijing()
                accounts[i] = acc.copy(
                    lastSignTime = now,
                    lastSignSummary = "定时签到异常：${e.message ?: "未知错误"}"
                )
                totalFailedAll++
            } finally { TaskGate.leave(acc.taskKey) }
            currentCoroutineContext().ensureActive()
            store.updateResult(accounts[i])
        }

        postSummaryNotification(
            "贴吧每日签到完成",
            "本次新签 $totalSignedAll 个吧，原已签 $totalAlreadyAll 个，失败 $totalFailedAll 个，共获 +$totalExpAll 经验"
        )
        return Result.success()
    }

    private fun postSummaryNotification(title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "每日定时签到结果",
            NotificationManager.IMPORTANCE_DEFAULT
        )
        nm.createNotificationChannel(channel)

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.checkbox_on_background)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(applicationContext).notify(NOTIFY_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    companion object {
        private const val CHANNEL_ID = "tieba_daily_sign"
        private const val NOTIFY_ID = 20261
    }
}

object DailySignScheduler {
    private const val WORK_NAME = "tieba_daily_auto_sign"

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
        val initialDelay = computeInitialDelayMs(hour, minute)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<DailySignWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(initialDelay, TimeUnit.MILLISECONDS)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
