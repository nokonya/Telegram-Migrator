package app.telegrammigrator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/** Foreground service: keeps the process alive while a copy job runs in the background. */
class CopyService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Копирование", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = build(this, "Запуск копирования…")
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "telegrammigrator:copy")
            .apply { acquire() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            AppRuntime.control?.cancel()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "copy"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "app.telegrammigrator.STOP"

        @Volatile private var lastUpdate = 0L

        fun start(context: Context) {
            context.startForegroundService(Intent(context, CopyService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CopyService::class.java))
        }

        fun update(context: Context, text: String) {
            val now = System.currentTimeMillis()
            if (now - lastUpdate < 3_000L) return
            lastUpdate = now
            context.getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, build(context, text))
        }

        @Suppress("DEPRECATION")
        private fun build(context: Context, text: String): Notification {
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            val stop = PendingIntent.getService(
                context, 1,
                Intent(context, CopyService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE
            )
            val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL)
            else Notification.Builder(context)
            return builder
                .setContentTitle("Telegram Migrator")
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentIntent(open)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Остановить", stop)
                .setOngoing(true)
                .build()
        }
    }
}
