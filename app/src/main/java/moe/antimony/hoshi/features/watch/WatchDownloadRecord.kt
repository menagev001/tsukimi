package moe.antimony.hoshi.features.watch

import kotlinx.serialization.Serializable

@Serializable
enum class WatchDownloadState { Queued, Downloading, Completed, Failed }

/** Why a download stopped for good; the user can retry it from the Downloads screen. */
@Serializable
enum class WatchDownloadFailure { NeedsTranscoding, NoSpace, Network, SessionExpired, Unknown }

@Serializable
data class WatchDownloadStream(
    val index: Int,
    val label: String,
    val language: String? = null,
)

/**
 * Everything Tsukimi keeps about one downloaded video in its `record.json`: the item's metadata for
 * browsing offline, the media source details the player needs, and the download state.
 * [kind] is the name of a [WatchItemKind].
 */
@Serializable
data class WatchDownloadRecord(
    val itemId: String,
    val name: String,
    val kind: String,
    val seriesId: String? = null,
    val seriesName: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val productionYear: Int? = null,
    val runTimeMs: Long? = null,
    val overview: String? = null,
    /** Last known playback position; updated by offline playback. */
    val positionMs: Long = 0,
    val played: Boolean = false,
    val state: WatchDownloadState = WatchDownloadState.Queued,
    val failure: WatchDownloadFailure? = null,
    /** Failed attempts since the last time the user started the download. */
    val attempts: Int = 0,
    val queuedAtMs: Long = 0,
    /** Size on the server, then the size of the downloaded file. */
    val sizeBytes: Long? = null,
    val videoFileName: String? = null,
    val mediaSourceId: String? = null,
    val audioStreams: List<WatchDownloadStream> = emptyList(),
    val audioStreamIndex: Int? = null,
    val subtitleTracks: List<WatchDownloadStream> = emptyList(),
    val posterFileName: String? = null,
    val thumbFileName: String? = null,
    /** Offline playback moved [positionMs]; Jellyfin has not been told yet. */
    val hasUnsyncedPosition: Boolean = false,
) {
    val isPending: Boolean
        get() = state == WatchDownloadState.Queued || state == WatchDownloadState.Downloading
}

/** What the UI shows for one item's download. */
sealed interface WatchDownloadStatus {
    data object Queued : WatchDownloadStatus

    data class Downloading(val downloadedBytes: Long, val totalBytes: Long?) : WatchDownloadStatus {
        /** Between 0 and 1, or null while the size is not known. */
        val progress: Float?
            get() = totalBytes?.takeIf { it > 0 }?.let { (downloadedBytes.toFloat() / it).coerceIn(0f, 1f) }
    }

    data class Completed(val sizeBytes: Long?) : WatchDownloadStatus

    data class Failed(val failure: WatchDownloadFailure) : WatchDownloadStatus
}

internal fun watchDownloadStatus(record: WatchDownloadRecord, downloadedBytes: Long?): WatchDownloadStatus =
    when (record.state) {
        WatchDownloadState.Queued -> WatchDownloadStatus.Queued
        // The first bytes arrive after the server answered; until then it is still waiting.
        WatchDownloadState.Downloading ->
            downloadedBytes?.let { WatchDownloadStatus.Downloading(it, record.sizeBytes) } ?: WatchDownloadStatus.Queued
        WatchDownloadState.Completed -> WatchDownloadStatus.Completed(record.sizeBytes)
        WatchDownloadState.Failed -> WatchDownloadStatus.Failed(record.failure ?: WatchDownloadFailure.Unknown)
    }
