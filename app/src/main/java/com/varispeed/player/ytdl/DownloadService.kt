package com.varispeed.player.ytdl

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

/** Keeps the process alive and shows progress while downloads run. Stops itself when the queue is empty. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(
            this, ID, build("Starting…", 0, true),
            if (android.os.Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
        val mgr = application.app.downloads
        scope.launch {
            delay(1500) // let the worker pick up the first item before judging "idle"
            while (isActive) {
                if (mgr.activeCount == 0) break
                val job = mgr.runningJob()
                val total = mgr.jobs.size
                val doneCount = mgr.jobs.count { it.status == DlStatus.Done }
                val text = (job?.title ?: "Waiting") + if (total > 1) "  ($doneCount/$total)" else ""
                nm.notify(ID, build(text, ((job?.progress ?: 0f) * 100).toInt(), job == null || job.progress <= 0f))
                delay(800)
            }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun build(text: String, percent: Int, indeterminate: Boolean): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading music")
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
        const val CHANNEL = "downloads"
        const val ID = 4201
    }
}
