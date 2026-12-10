package moe.antimony.hoshi.features.watch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import moe.antimony.hoshi.di.IoDispatcher

data class WatchDownloadEntry(
    val item: WatchItem,
    val status: WatchDownloadStatus,
)

data class WatchDownloadsUiState(
    /** Null until the downloads were read from disk. */
    val entries: List<WatchDownloadEntry>? = null,
    val usedBytes: Long = 0,
    val freeBytes: Long = 0,
)

@HiltViewModel
internal class WatchDownloadsViewModel @Inject constructor(
    private val store: WatchDownloadStore,
    private val manager: WatchDownloadManager,
    @param:IoDispatcher ioDispatcher: CoroutineDispatcher,
) : ViewModel() {
    val uiState: StateFlow<WatchDownloadsUiState> =
        combine(store.records, store.progress) { records, progress ->
            WatchDownloadsUiState(
                entries = records.values.sortedWith(downloadOrder).map { record ->
                    WatchDownloadEntry(store.watchItem(record), watchDownloadStatus(record, progress[record.itemId]))
                },
                usedBytes = store.usedBytes(),
                freeBytes = store.freeBytes(),
            )
        }
            .flowOn(ioDispatcher)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WatchDownloadsUiState())

    fun retry(itemId: String) = manager.retry(itemId)

    fun remove(itemId: String) = manager.remove(itemId)

    private companion object {
        /** Series by name with their episodes in order, then films and other videos. */
        val downloadOrder = compareBy<WatchDownloadRecord>(
            { it.seriesName == null },
            { it.seriesName.orEmpty().lowercase() },
            { it.seasonNumber ?: 0 },
            { it.episodeNumber ?: 0 },
            { it.name.lowercase() },
        )
    }
}
