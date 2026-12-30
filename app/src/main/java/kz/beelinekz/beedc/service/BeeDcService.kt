package kz.beelinekz.beedc.service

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
import androidx.core.app.NotificationCompat
import kz.beelinekz.beedc.BeeDcApplication
import kz.beelinekz.beedc.MainActivity
import kz.beelinekz.beedc.R
import kz.beelinekz.beedc.protocol.HubAlert
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class BeeDcService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
        val app = application as BeeDcApplication

        startForegroundCompat(buildStatusNotification(app.sessionManager.activeConnectedCount.value))

        serviceScope.launch {
            app.sessionManager.activeConnectedCount.collectLatest { count ->
                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(STATUS_NOTIFICATION_ID, buildStatusNotification(count))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT_ALL) {
            val app = application as BeeDcApplication
            app.sessionManager.disconnectAll()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                STATUS_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(STATUS_NOTIFICATION_ID, notification)
        }
    }

    private fun buildStatusNotification(connectedCount: Int): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, BeeDcService::class.java).apply { action = ACTION_DISCONNECT_ALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = when {
            connectedCount <= 0 -> "Фоновая служба готова к подключению"
            connectedCount == 1 -> "Активен 1 хаб • связь поддерживается"
            else -> "Активно хабов: $connectedCount • связь поддерживается"
        }

        return NotificationCompat.Builder(this, CHANNEL_STATUS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("BeeDC")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "Отключить всё", stopIntent)
            .build()
    }

    companion object {
        const val CHANNEL_STATUS = "beedc_status"
        const val CHANNEL_ALERTS = "beedc_alerts"
        private const val STATUS_NOTIFICATION_ID = 4110
        private const val ACTION_DISCONNECT_ALL = "kz.beelinekz.beedc.action.DISCONNECT_ALL"

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_STATUS,
                    "Активное подключение BeeDC",
                    NotificationManager.IMPORTANCE_LOW
                ).apply { description = "Удерживает сессию хабов в фоновом режиме" }
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ALERTS,
                    "Личные сообщения и упоминания",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply { description = "Уведомления о ЛС и упоминаниях ника в чате" }
            )
        }

        fun start(context: Context) {
            ensureChannels(context)
            val intent = Intent(context, BeeDcService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { err ->
                kz.beelinekz.beedc.util.AppDebugLog.warn(
                    "Service",
                    "Система временно ограничила запуск фоновой службы: ${err.message}"
                )
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BeeDcService::class.java))
        }

        fun postAlertNotification(context: Context, alert: HubAlert) {
            ensureChannels(context)
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val openIntent = PendingIntent.getActivity(
                context,
                alert.hashCode(),
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val title = if (alert.isPrivate) {
                "ЛС от ${alert.sender} • ${alert.hubName}"
            } else {
                "Упоминание от ${alert.sender} • ${alert.hubName}"
            }
            val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(alert.text)
                .setAutoCancel(true)
                .setContentIntent(openIntent)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            runCatching {
                nm.notify((System.currentTimeMillis() and 0x7FFF).toInt() + 5000, notification)
            }
        }
    }
}
