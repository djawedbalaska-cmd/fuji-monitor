package com.fujimonitor.app.session

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.fujimonitor.app.MainActivity
import com.fujimonitor.app.MonitorApp

/**
 * Hosts the ongoing notification for a monitoring session and delegates the screen-on flag
 * to the application-scoped [MonitorService]. The service itself does not own camera sources.
 */
class MonitorForegroundService : Service() {

    private lateinit var monitorService: MonitorService

    override fun onCreate() {
        super.onCreate()
        monitorService = (application as? MonitorApp)?.monitorService
            ?: MonitorService(applicationContext)
        createChannel()
        startAsForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // Clear the notification first: on Android 14/15 removal deferred to onDestroy()
            // can leave a stale ongoing notification behind after the service is gone.
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startAsForeground()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        monitorService.releaseScreenOn()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Monitoring session",
            NotificationManager.IMPORTANCE_LOW,
        )
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun notification(): Notification {
        val content = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Fuji Monitor")
            .setContentText("Monitoring session active")
            .setContentIntent(content)
            .setOngoing(true)
            .build()
    }

    /** Android 14+ requires the type declared in the manifest at runtime as well. */
    private fun startAsForeground() {
        val notification = notification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                foregroundServiceType(Build.VERSION.SDK_INT),
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    internal companion object {
        const val ACTION_STOP = "com.fujimonitor.app.session.STOP_MONITORING"
        const val CHANNEL_ID = "monitoring_session"
        const val NOTIFICATION_ID = 1001

        fun foregroundServiceType(sdk: Int): Int = if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
    }
}
