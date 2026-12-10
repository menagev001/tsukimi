package moe.antimony.hoshi.features.watch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Videos the user asked to download, waiting for a confirmation that shows the size. */
data class WatchDownloadRequest(
    val items: List<WatchItem>,
    /** Sum of the known file sizes, or null when Jellyfin gave none. */
    val totalBytes: Long?,
    val freeBytes: Long,
) {
    val fitsOnDevice: Boolean
        get() = totalBytes == null || totalBytes <= freeBytes
}

/** Download buttons for the browse screens: shared status and the confirmation for several videos. */
@HiltViewModel
internal class WatchDownloadActionsViewModel @Inject constructor(
    private val manager: WatchDownloadManager,
    private val browseRepository: WatchBrowseRepository,
) : ViewModel() {
    val statuses: StateFlow<Map<String, WatchDownloadStatus>> =
        manager.statuses.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _request = MutableStateFlow<WatchDownloadRequest?>(null)
    val request: StateFlow<WatchDownloadRequest?> = _request.asStateFlow()

    /** True while the episodes of a whole series are listed. */
    private val _isPreparing = MutableStateFlow(false)
    val isPreparing: StateFlow<Boolean> = _isPreparing.asStateFlow()

    fun download(item: WatchItem) = manager.enqueue(listOf(item))

    fun retry(itemId: String) = manager.retry(itemId)

    fun remove(itemId: String) = manager.remove(itemId)

    /** Asks for confirmation to download [items] that are not downloaded yet. */
    fun requestDownload(items: List<WatchItem>) {
        val missing = items.filter { item ->
            item.isPlayable && statuses.value[item.id].let { it == null || it is WatchDownloadStatus.Failed }
        }
        if (missing.isEmpty()) return
        val known = missing.mapNotNull { it.sizeBytes }
        _request.value = WatchDownloadRequest(
            items = missing,
            totalBytes = known.sum().takeIf { known.isNotEmpty() },
            freeBytes = manager.freeBytes(),
        )
    }

    /** Lists the episodes of every season except the specials, then asks for confirmation. */
    fun requestSeries(seriesId: String, seasons: List<WatchItem>) {
        if (_isPreparing.value) return
        viewModelScope.launch {
            _isPreparing.value = true
            val episodes = seasons
                .filter { (it.seasonNumber ?: 0) > 0 }
                .flatMap { season -> browseRepository.episodes(seriesId, season.id).getOrNull().orEmpty() }
            _isPreparing.value = false
            requestDownload(episodes)
        }
    }

    fun confirm() {
        _request.value?.let { manager.enqueue(it.items) }
        _request.value = null
    }

    fun dismiss() {
        _request.value = null
    }
}
