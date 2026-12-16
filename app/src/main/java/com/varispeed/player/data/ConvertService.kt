package com.varispeed.player.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.varispeed.player.app
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Keeps the process alive and shows progress while files are being converted, so it can run with the app in the background. */
class ConvertService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "File conversion", NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(
            this, ID, build("Starting…", 0, true),
            if (android.os.Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
        val c = application.app.converter
        scope.launch {
            delay(500)
            while (isActive && c.active) {
                nm.notify(ID, build("${(c.done + 1).coerceAtMost(c.total)} of ${c.total}: ${c.current}", if (c.total == 0) 0 else c.done * 100 / c.total, c.done == 0))
                delay(800)
            }
            c.summary?.let { sum ->
                nm.notify(ID + 1, NotificationCompat.Builder(this@ConvertService, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("Conversion finished")
                    .setContentText(sum.lines().first())
                    .setStyle(NotificationCompat.BigTextStyle().bigText(sum))
                    .setAutoCancel(true)
                    .build())
            }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun build(text: String, percent: Int, indeterminate: Boolean): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Converting music")
            .setContentText(text)
            .setProgress(100, percent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "convert"
        const val ID = 4202
    }
}
