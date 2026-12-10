package moe.antimony.hoshi.features.watch

import java.io.File

/** A fresh queued record for [this] item; the download fills in the media details later. */
internal fun WatchItem.toDownloadRecord(nowMs: Long): WatchDownloadRecord = WatchDownloadRecord(
    itemId = id,
    name = name,
    kind = kind.name,
    seriesId = seriesId,
    seriesName = seriesName,
    seasonNumber = seasonNumber,
    episodeNumber = episodeNumber,
    productionYear = productionYear,
    runTimeMs = runTimeMs,
    overview = overview,
    positionMs = positionMs,
    played = played,
    state = WatchDownloadState.Queued,
    queuedAtMs = nowMs,
    sizeBytes = sizeBytes,
)

/** The item as the browse screens know it, with artwork read from the downloaded files. */
internal fun WatchDownloadStore.watchItem(record: WatchDownloadRecord): WatchItem = WatchItem(
    id = record.itemId,
    name = record.name,
    kind = WatchItemKind.entries.firstOrNull { it.name == record.kind } ?: WatchItemKind.Video,
    seriesId = record.seriesId,
    seriesName = record.seriesName,
    seasonNumber = record.seasonNumber,
    episodeNumber = record.episodeNumber,
    productionYear = record.productionYear,
    runTimeMs = record.runTimeMs,
    positionMs = record.positionMs,
    played = record.played,
    overview = record.overview,
    posterUrl = existingImageUri(record, record.posterFileName),
    thumbUrl = existingImageUri(record, record.thumbFileName),
    sizeBytes = record.sizeBytes,
)

private fun WatchDownloadStore.existingImageUri(record: WatchDownloadRecord, fileName: String?): String? =
    fileName?.let { imageFile(record.itemId, it) }?.takeIf(File::isFile)?.toURI()?.toString()

/**
 * What the player needs to open a downloaded video, with no connection to Jellyfin. The video file
 * is also the "original file" that sentence audio clips are cut from.
 */
internal fun WatchDownloadStore.playbackSource(
    record: WatchDownloadRecord,
    preferredAudioLanguage: String?,
    startPositionMs: Long? = null,
): WatchPlaybackSource {
    val item = watchItem(record)
    val fileUrl = checkNotNull(videoFile(record)).toURI().toString()
    return WatchPlaybackSource(
        item = item,
        streamUrl = fileUrl,
        requestHeaders = emptyMap(),
        isTranscoding = false,
        mediaSourceId = record.mediaSourceId,
        playSessionId = null,
        startPositionMs = startPositionMs ?: resumePositionMs(item),
        audioStreams = record.audioStreams.map { WatchAudioStream(it.index, it.label, it.language) },
        audioStreamIndex = record.audioStreamIndex,
        preferredAudioLanguage = preferredAudioLanguage,
        subtitleTracks = record.subtitleTracks.map { WatchSubtitleTrack(it.index, it.label, it.language) },
        originalStreamUrl = fileUrl,
        sizeBytes = record.sizeBytes,
        isDownloaded = true,
    )
}
