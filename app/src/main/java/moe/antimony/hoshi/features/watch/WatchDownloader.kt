package moe.antimony.hoshi.features.watch

import android.util.Log
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import moe.antimony.hoshi.di.IoDispatcher

enum class WatchDownloadOutcome {
    Completed,
    Failed,

    /** A network problem; the download stays queued and runs again later. */
    WillRetry,

    /** The download was removed while it ran. */
    Cancelled,
}

/**
 * Downloads one Jellyfin video for offline playback: the original file, the Japanese and English
 * subtitles as SRT, and the artwork. Only videos this device can play directly are downloaded, so
 * the file always plays offline the way it plays online. The video continues from a `.part` file
 * after any interruption.
 */
@Singleton
class WatchDownloader @Inject constructor(
    private val playbackRepository: WatchPlaybackRepository,
    private val subtitleRepository: WatchSubtitleRepository,
    private val store: WatchDownloadStore,
    private val fileDownloader: WatchFileDownloader,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    /** Runs the download of [itemId] to the end. [onProgress] gets the bytes on disk and the total, when known. */
    suspend fun download(
        itemId: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit = { _, _ -> },
    ): WatchDownloadOutcome {
        store.update(itemId) { it.copy(state = WatchDownloadState.Downloading, failure = null) }
            ?: return WatchDownloadOutcome.Cancelled
        return try {
            val source = playbackRepository.prepare(itemId, forDownload = true).getOrThrow()
            if (source.isTranscoding) {
                return fail(itemId, WatchDownloadFailure.NeedsTranscoding)
            }
            val mediaSourceId = checkNotNull(source.mediaSourceId) { "Jellyfin sent no media source id" }
            store.update(itemId) { it.copy(mediaSourceId = mediaSourceId, sizeBytes = source.sizeBytes ?: it.sizeBytes) }
                ?: return discard(itemId)

            val part = store.partFile(itemId)
            fileDownloader.download(
                url = source.originalStreamUrl,
                headers = source.requestHeaders,
                target = part,
                expectedSize = source.sizeBytes,
                isWanted = { store.contains(itemId) },
                onProgress = { downloaded, total ->
                    store.setProgress(itemId, downloaded)
                    onProgress(downloaded, total)
                },
            )

            val subtitleTracks = saveSubtitles(itemId, mediaSourceId, source.subtitleTracks)
            val posterFile = saveImage(itemId, source.item.posterUrl, "poster.jpg")
            val thumbFile = saveImage(itemId, source.item.thumbUrl, "thumb.jpg")

            val video = File(store.directory(itemId), "video.${fileExtension(source.containerExtension)}")
            video.delete()
            if (!part.renameTo(video)) throw IOException("Could not finish the video file")
            val completed = store.update(itemId) {
                it.copy(
                    state = WatchDownloadState.Completed,
                    failure = null,
                    attempts = 0,
                    sizeBytes = video.length(),
                    videoFileName = video.name,
                    audioStreams = source.audioStreams.map { stream ->
                        WatchDownloadStream(stream.index, stream.label, stream.language)
                    },
                    audioStreamIndex = source.audioStreamIndex,
                    subtitleTracks = subtitleTracks,
                    posterFileName = posterFile,
                    thumbFileName = thumbFile,
                    positionMs = source.item.positionMs,
                    played = source.item.played,
                )
            } ?: return discard(itemId)
            store.clearProgress(itemId)
            Log.i(Tag, "Downloaded ${completed.name}: ${completed.sizeBytes} bytes")
            WatchDownloadOutcome.Completed
        } catch (error: WatchDownloadCancelledException) {
            discard(itemId)
        } catch (error: CancellationException) {
            // The worker was stopped; the record stays Downloading and continues from the .part file.
            throw error
        } catch (error: Exception) {
            Log.w(Tag, "Download of $itemId failed: ${error.javaClass.simpleName}: ${error.message}")
            val failure = downloadFailure(error)
            val record = store.get(itemId) ?: return discard(itemId)
            if (failure == WatchDownloadFailure.Network && record.attempts + 1 < MaxAttempts) {
                store.update(itemId) { it.copy(state = WatchDownloadState.Queued, attempts = it.attempts + 1) }
                store.clearProgress(itemId)
                WatchDownloadOutcome.WillRetry
            } else {
                fail(itemId, failure)
            }
        }
    }

    private fun fail(itemId: String, failure: WatchDownloadFailure): WatchDownloadOutcome {
        store.clearProgress(itemId)
        val updated = store.update(itemId) { it.copy(state = WatchDownloadState.Failed, failure = failure) }
        return if (updated == null) discard(itemId) else WatchDownloadOutcome.Failed
    }

    /** The record is gone; make sure no half-written files stay behind. */
    private fun discard(itemId: String): WatchDownloadOutcome {
        if (!store.contains(itemId)) store.remove(itemId)
        return WatchDownloadOutcome.Cancelled
    }

    /** Japanese, English and untagged tracks are kept; they are small and drive the lookups and cards. */
    private suspend fun saveSubtitles(
        itemId: String,
        mediaSourceId: String,
        tracks: List<WatchSubtitleTrack>,
    ): List<WatchDownloadStream> {
        val wanted = tracks.filter { it.isJapanese() || it.isEnglish() || it.isUntagged() }
        return wanted.map { track ->
            val text = fetchSubtitleWithRetries(itemId, mediaSourceId, track.index)
            if (!store.contains(itemId)) throw WatchDownloadCancelledException()
            withContext(ioDispatcher) {
                store.subtitleFile(itemId, track.index).also { it.parentFile?.mkdirs() }.writeText(text)
            }
            WatchDownloadStream(track.index, track.label, track.language)
        }
    }

    private suspend fun fetchSubtitleWithRetries(itemId: String, mediaSourceId: String, streamIndex: Int): String {
        var lastError: Exception? = null
        repeat(SubtitleAttempts) {
            try {
                return subtitleRepository.fetchSrt(itemId, mediaSourceId, streamIndex)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                lastError = error
            }
        }
        throw checkNotNull(lastError)
    }

    /** Artwork is nice to have offline; a failure leaves a placeholder instead of failing the download. */
    private suspend fun saveImage(itemId: String, url: String?, fileName: String): String? {
        if (url == null || !store.contains(itemId)) return null
        return withContext(ioDispatcher) {
            val file = store.imageFile(itemId, fileName)
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = ImageTimeoutMs
                connection.readTimeout = ImageTimeoutMs
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
                connection.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
                fileName
            } catch (error: IOException) {
                Log.w(Tag, "Artwork download failed: ${error.message}")
                file.delete()
                null
            } finally {
                connection.disconnect()
            }
        }
    }

    private companion object {
        const val Tag = "WatchDownloader"
        const val MaxAttempts = 5
        const val SubtitleAttempts = 3
        const val ImageTimeoutMs = 15_000
    }
}

/** Extension for the downloaded file from Jellyfin's container list such as `mov,mp4,m4a`. */
internal fun fileExtension(container: String?): String {
    val names = container.orEmpty().lowercase().split(',').map { it.filter(Char::isLetterOrDigit) }.filter(String::isNotEmpty)
    return when {
        "mp4" in names -> "mp4"
        "matroska" in names || "mkv" in names -> "mkv"
        else -> names.firstOrNull() ?: "mkv"
    }
}

/** What went wrong, for the Downloads screen. Network problems are retried before this is shown. */
internal fun downloadFailure(error: Throwable): WatchDownloadFailure = when (error) {
    is WatchDownloadNoSpaceException -> WatchDownloadFailure.NoSpace
    is WatchDownloadHttpException ->
        if (error.status == 401 || error.status == 403) WatchDownloadFailure.SessionExpired else WatchDownloadFailure.Network
    is IOException -> WatchDownloadFailure.Network
    else -> when (watchLoadFailure(error)) {
        WatchLoadFailure.NotSignedIn, WatchLoadFailure.SessionExpired -> WatchDownloadFailure.SessionExpired
        WatchLoadFailure.ServerUnreachable, WatchLoadFailure.SecureConnectionFailed -> WatchDownloadFailure.Network
        WatchLoadFailure.PlaybackUnavailable -> WatchDownloadFailure.NeedsTranscoding
        WatchLoadFailure.Unknown -> WatchDownloadFailure.Unknown
    }
}
