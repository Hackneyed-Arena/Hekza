package com.hackneyed.hekza.downloader

import android.app.Service
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.hackneyed.hekza.data.DownloadStatus
import com.hackneyed.hekza.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps the segmented engine alive and mirrors its
 * aggregate progress into an ongoing notification.
 */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var notifier: DownloadNotifier
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        ServiceLocator.init(applicationContext)
        notifier = DownloadNotifier(this)
        startForeground(DownloadNotifier.NOTIFICATION_ID, notifier.build(emptyList(), 0L))

        scope.launch {
            combine(
                ServiceLocator.repository.observeAll(),
                ServiceLocator.engine.aggregateSpeed,
            ) { downloads, speed -> downloads to speed }
                .collect { (downloads, speed) ->
                    val running = downloads.filter {
                        it.statusEnum == DownloadStatus.ACTIVE ||
                            it.statusEnum == DownloadStatus.QUEUED
                    }
                    updateWakeLock(running.isNotEmpty())
                    notifier.update(running, speed)
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when {
            // Sticky restart after the process was killed: resume whatever the
            // database still marks as running.
            intent == null -> ServiceLocator.engine.resumeInterrupted()
            intent.action == ACTION_PAUSE_ALL -> ServiceLocator.engine.pauseAll()
            intent.action == ACTION_RESUME_ALL -> ServiceLocator.engine.resumeAll()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** A partial wake lock keeps the CPU (and sockets) alive with the screen off. */
    private fun updateWakeLock(needed: Boolean) {
        if (needed) {
            if (wakeLock?.isHeld != true) {
                wakeLock = getSystemService(PowerManager::class.java)
                    ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Hekza:downloads")
                    ?.apply {
                        setReferenceCounted(false)
                        acquire()
                    }
            }
        } else {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
        }
    }

    override fun onDestroy() {
        updateWakeLock(false)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_PAUSE_ALL = "com.hackneyed.hekza.action.PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.hackneyed.hekza.action.RESUME_ALL"

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, DownloadService::class.java),
                )
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, DownloadService::class.java)) }
        }

        fun pauseAllIntent(context: Context): PendingIntent = PendingIntent.getService(
            context,
            1,
            Intent(context, DownloadService::class.java).setAction(ACTION_PAUSE_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        fun resumeAllIntent(context: Context): PendingIntent = PendingIntent.getService(
            context,
            2,
            Intent(context, DownloadService::class.java).setAction(ACTION_RESUME_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
