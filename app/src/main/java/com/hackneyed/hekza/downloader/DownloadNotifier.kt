package com.hackneyed.hekza.downloader

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hackneyed.hekza.MainActivity
import com.hackneyed.hekza.R
import com.hackneyed.hekza.data.DownloadEntity
import com.hackneyed.hekza.data.DownloadStatus
import com.hackneyed.hekza.util.Format

class DownloadNotifier(private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    init {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Downloads",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Progress of active downloads"
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java)
            ?.createNotificationChannel(channel)
    }

    fun build(running: List<DownloadEntity>, speed: Long): Notification {
        val done = running.sumOf { it.downloadedBytes }
        val total = running.sumOf { it.totalBytes }
        val title = when {
            running.isEmpty() -> "Preparing download…"
            running.size == 1 -> running.first().fileName
            else -> "${running.size} downloads"
        }
        val text = when {
            speed > 0 -> buildString {
                append(Format.speed(speed))
                append(" · ")
                append(Format.bytes(done))
                if (total > 0) append(" of ").append(Format.bytes(total))
            }

            running.any { it.statusEnum == DownloadStatus.ACTIVE } -> "Starting…"
            else -> "Queued"
        }
        val indeterminate = total <= 0L
        val max = 1000
        val progress = if (indeterminate) 0 else ((done * max) / total).toInt().coerceIn(0, max)
        val hasActive = running.any { it.statusEnum == DownloadStatus.ACTIVE }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(title)
            .setContentText(text)
            .setSubText("Hekza")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(max, progress, indeterminate)
            .setContentIntent(contentIntent())

        if (running.isNotEmpty()) {
            builder.addAction(
                NotificationCompat.Action(
                    if (hasActive) R.drawable.ic_notif_pause else R.drawable.ic_notif_play,
                    if (hasActive) "Pause all" else "Resume all",
                    if (hasActive) {
                        DownloadService.pauseAllIntent(context)
                    } else {
                        DownloadService.resumeAllIntent(context)
                    },
                ),
            )
        }

        return builder.build()
    }

    fun update(running: List<DownloadEntity>, speed: Long) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching { manager.notify(NOTIFICATION_ID, build(running, speed)) }
    }

    private fun contentIntent(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val CHANNEL_ID = "hekza_downloads"
        const val NOTIFICATION_ID = 1001
    }
}
