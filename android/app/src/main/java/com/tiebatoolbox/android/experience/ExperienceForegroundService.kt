package com.tiebatoolbox.android.experience

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.tiebatoolbox.android.MainActivity
import com.tiebatoolbox.android.R
import kotlinx.coroutines.CompletableDeferred

class ExperienceForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var lastNotifyAtMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        runningInstance = this
        ensureChannel()
    }

    override fun onDestroy() {
        releaseLocks()
        if (runningInstance === this) {
            runningInstance = null
        }
        serviceActive = false
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        when (intent?.action) {
            ACTION_STOP_TASK -> {
                ExperienceRunner.stopRunning()
                finishAndStop("")
                return START_NOT_STICKY
            }
            ACTION_FINISH -> {
                val summary = intent.getStringExtra(EXTRA_TEXT).orEmpty()
                finishAndStop(summary)
                return START_NOT_STICKY
            }
            else -> {
                val title = latestTitle.ifBlank {
                    intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { DEFAULT_TITLE }
                }
                val text = latestText.ifBlank {
                    intent?.getStringExtra(EXTRA_TEXT).orEmpty().ifBlank { DEFAULT_TEXT }
                }
                runningInstance = this
                serviceActive = true
                acquireLocks()
                startAsForeground(title, text)
                readyDeferred?.complete(Unit)
                return START_NOT_STICKY
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        ExperienceRunner.stopRunning()
        finishAndStop("")
    }

    private fun acquireLocks() {
        runCatching {
            val existingWake = wakeLock
            if (existingWake == null || !existingWake.isHeld) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TiebaToolbox:ExpRunner")?.apply {
                    setReferenceCounted(false)
                    acquire(30L * 60L * 1000L)
                }
            }
        }
        runCatching {
            val existingWifi = wifiLock
            if (existingWifi == null || !existingWifi.isHeld) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(mode, "TiebaToolbox:ExpWifi")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    private fun releaseLocks() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
        }
        runCatching {
            wifiLock?.let { if (it.isHeld) it.release() }
            wifiLock = null
        }
    }

    private fun startAsForeground(title: String, text: String) {
        val notification = buildOngoingNotification(title, text)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIF_ID_ONGOING, notification, type)
            lastNotifyAtMs = SystemClock.elapsedRealtime()
        }
    }

    internal fun updateNotification(title: String, text: String, force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastNotifyAtMs < 1800L) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            nm.notify(NOTIF_ID_ONGOING, buildOngoingNotification(title, text))
            lastNotifyAtMs = now
        }
    }

    internal fun finishAndStop(summary: String) {
        serviceActive = false
        if (runningInstance === this) {
            runningInstance = null
        }
        readyDeferred?.complete(Unit)
        readyDeferred = null
        releaseLocks()
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        if (summary.isNotBlank()) {
            postCompletionNotification(summary)
        }
        stopSelf()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "贴吧水帖经验后台任务",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "切后台或锁屏时保持贴吧水帖经验任务继续运行并显示进度"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun openAppPendingIntent(): PendingIntent {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildOngoingNotification(title: String, text: String): Notification {
        val stopIntent = Intent(this, ExperienceForegroundService::class.java).apply {
            action = ACTION_STOP_TASK
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppPendingIntent())
            .addAction(0, "停止执行", stopPending)
            .build()
    }

    private fun postCompletionNotification(summary: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("贴吧水帖经验已完成")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppPendingIntent())
            .build()
        runCatching { nm.notify(NOTIF_ID_DONE, notif) }
    }

    companion object {
        private const val CHANNEL_ID = "tieba_exp_bg_runner"
        private const val NOTIF_ID_ONGOING = 30510
        private const val NOTIF_ID_DONE = 30511
        private const val DEFAULT_TITLE = "贴吧水帖经验运行中"
        private const val DEFAULT_TEXT = "正在后台执行回帖与点赞…"

        private const val ACTION_START = "com.tiebatoolbox.android.experience.ACTION_START"
        private const val ACTION_STOP_TASK = "com.tiebatoolbox.android.experience.ACTION_STOP_TASK"
        private const val ACTION_FINISH = "com.tiebatoolbox.android.experience.ACTION_FINISH"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_TEXT = "extra_text"

        @Volatile
        private var serviceActive = false

        @Volatile
        private var runningInstance: ExperienceForegroundService? = null

        @Volatile
        private var readyDeferred: CompletableDeferred<Unit>? = null

        @Volatile
        private var latestTitle: String = DEFAULT_TITLE

        @Volatile
        private var latestText: String = DEFAULT_TEXT

        fun isRunning(): Boolean = serviceActive && runningInstance != null

        fun start(context: Context, title: String = DEFAULT_TITLE, text: String = DEFAULT_TEXT): CompletableDeferred<Unit> {
            serviceActive = true
            latestTitle = title
            latestText = text
            val existing = runningInstance
            if (existing != null) {
                existing.updateNotification(title, text, force = true)
                return CompletableDeferred(Unit)
            }
            val deferred = CompletableDeferred<Unit>()
            readyDeferred = deferred
            val intent = Intent(context.applicationContext, ExperienceForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TEXT, text)
            }
            val started = runCatching {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }.isSuccess
            if (!started) {
                deferred.complete(Unit)
            }
            return deferred
        }

        fun update(context: Context, title: String, text: String, force: Boolean = false) {
            latestTitle = title
            latestText = text
            if (!serviceActive) return
            runningInstance?.updateNotification(title, text, force = force)
        }

        fun finish(context: Context, summary: String = "") {
            if (!serviceActive && runningInstance == null) return
            serviceActive = false
            val existing = runningInstance
            if (existing != null) {
                existing.finishAndStop(summary)
                return
            }
            readyDeferred?.complete(Unit)
            readyDeferred = null
            runCatching {
                context.applicationContext.stopService(
                    Intent(context.applicationContext, ExperienceForegroundService::class.java)
                )
            }
        }
    }
}
