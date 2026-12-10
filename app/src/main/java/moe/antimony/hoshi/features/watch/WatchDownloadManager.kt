package moe.antimony.hoshi.features.watch

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dagger.Lazy
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * What the screens use to download videos: it records the wish in [WatchDownloadStore] and makes
 * sure [WatchDownloadWorker] runs. Downloads wait for an unmetered connection, because a season is
 * many gigabytes.
 */
@Singleton
class WatchDownloadManager @Inject constructor(
    private val store: WatchDownloadStore,
    private val workManager: Lazy<WorkManager>,
) {
    /** The download status of every item that was ever queued, by item id. */
    val statuses: Flow<Map<String, WatchDownloadStatus>> =
        combine(store.records, store.progress) { records, progress ->
            records.mapValues { (itemId, record) -> watchDownloadStatus(record, progress[itemId]) }
        }

    fun freeBytes(): Long = store.freeBytes()

    /** Queues the playable [items] that are not downloaded or downloading yet; failed ones start again. */
    fun enqueue(items: List<WatchItem>) {
        val now = System.currentTimeMillis()
        var queued = false
        items.filter { it.isPlayable && needsDownload(it.id) }.forEachIndexed { index, item ->
            // The index keeps a season in episode order.
            store.put(item.toDownloadRecord(nowMs = now + index))
            queued = true
        }
        if (queued) schedule()
    }

    fun retry(itemId: String) {
        val updated = store.update(itemId) {
            it.copy(
                state = WatchDownloadState.Queued,
                failure = null,
                attempts = 0,
                queuedAtMs = System.currentTimeMillis(),
            )
        }
        if (updated != null) schedule()
    }

    /** Cancels a running or queued download, or deletes a finished one. */
    fun remove(itemId: String) {
        store.remove(itemId)
    }

    private fun needsDownload(itemId: String): Boolean {
        val record = store.get(itemId) ?: return true
        return when (record.state) {
            WatchDownloadState.Failed -> true
            WatchDownloadState.Completed -> store.completed(itemId) == null
            WatchDownloadState.Queued, WatchDownloadState.Downloading -> false
        }
    }

    private fun schedule() {
        val request = OneTimeWorkRequestBuilder<WatchDownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BackoffSeconds, TimeUnit.SECONDS)
            .build()
        // One worker downloads the whole queue, one video after another. Appending after a running
        // worker (instead of keeping it) means videos queued while it finishes are never missed.
        workManager.get().enqueueUniqueWork(UniqueWorkName, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    private companion object {
        const val UniqueWorkName = "watch-downloads"
        const val BackoffSeconds = 30L
    }
}
