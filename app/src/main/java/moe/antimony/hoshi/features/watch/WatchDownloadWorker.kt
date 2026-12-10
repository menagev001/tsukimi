package moe.antimony.hoshi.features.watch

import android.app.NotificationChannel
import android.app.NotificationManager
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import moe.antimony.hoshi.R

/**
 * Downloads every queued video, one after another, in a foreground service so the system keeps it
 * running with the screen off. Android may stop it (lost Wi-Fi, a time limit); WorkManager then runs
 * it again and the file continues from where it stopped.
 */
@HiltWorker
internal class WatchDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val store: WatchDownloadStore,
    private val downloader: WatchDownloader,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val deferred = mutableSetOf<String>()
        while (true) {
            val next = store.nextPending(exclude = deferred) ?: break
            val percent = MutableStateFlow<Int?>(null)
            val outcome = coroutineScope {
                // The notification is updated through setForeground, as WorkManager documents.
                val notifier = launch { percent.collect { showProgress(next.name, it) } }
                try {
                    downloader.download(next.itemId) { downloaded, total ->
                        percent.value = total?.takeIf { it > 0 }?.let { (downloaded * 100 / it).toInt() }
                    }
                } finally {
                    notifier.cancel()
                }
            }
            if (outcome == WatchDownloadOutcome.WillRetry) deferred += next.itemId
        }
        return if (deferred.isEmpty()) Result.success() else Result.retry()
    }

    private suspend fun showProgress(name: String, percent: Int?) {
        try {
            setForeground(foregroundInfo(name, percent))
        } catch (error: IllegalStateException) {
            // Android 12+ refuses a foreground service started from the background. The download
            // still runs, but only for the time WorkManager gives a normal job.
            Log.w(Tag, "Could not run in the foreground: ${error.message}")
        }
    }

    // The type is a constant inlined at build time; Android before 10 ignores it.
    @SuppressLint("InlinedApi")
    private fun foregroundInfo(name: String, percent: Int?) = ForegroundInfo(
        NotificationId,
        notification(name, percent),
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
    )

    private fun notification(name: String, percent: Int?): android.app.Notification {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(
                ChannelId,
                applicationContext.getString(R.string.watch_download_notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val openApp = applicationContext.packageManager.getLaunchIntentForPackage(applicationContext.packageName)
            ?.let { intent ->
                PendingIntent.getActivity(applicationContext, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            }
        return NotificationCompat.Builder(applicationContext, ChannelId)
            .setSmallIcon(R.drawable.ic_stat_hoshi)
            .setContentTitle(applicationContext.getString(R.string.watch_download_notification_title))
            .setContentText(name)
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            .build()
    }

    private companion object {
        const val Tag = "WatchDownloadWorker"
        const val ChannelId = "tsukimi_watch_downloads"
        const val NotificationId = 4101
    }
}
