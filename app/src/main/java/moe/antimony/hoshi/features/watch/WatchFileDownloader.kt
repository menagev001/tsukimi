package moe.antimony.hoshi.features.watch

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** The server answered with a status that retrying will not fix, such as 401 or 404. */
class WatchDownloadHttpException(val status: Int) : IOException("HTTP $status")

class WatchDownloadNoSpaceException : IOException("Not enough free space")

/** The caller no longer wants the file, for example because the download was removed. */
class WatchDownloadCancelledException : IOException("Download cancelled")

/**
 * Downloads one file over HTTP into a `.part` file and resumes it with Range requests after an
 * interruption, which happens often through tunnels and on Wi-Fi roaming. Files are large, so this
 * streams to disk with a small buffer and never holds them in memory.
 */
class WatchFileDownloader(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxRetries: Int = 6,
    private val retryDelayMs: Long = 2_000,
    /** Free space that must remain after the download. */
    private val reserveBytes: Long = 256L * 1024 * 1024,
    private val connectTimeoutMs: Int = 20_000,
    private val readTimeoutMs: Int = 30_000,
) {
    /**
     * Downloads [url] into [target], continuing from what [target] already holds. Returns the file
     * size. [onProgress] gets the bytes on disk and the total, when known. [isWanted] is asked while
     * downloading; false stops with [WatchDownloadCancelledException].
     */
    suspend fun download(
        url: String,
        headers: Map<String, String>,
        target: File,
        expectedSize: Long? = null,
        isWanted: () -> Boolean = { true },
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit = { _, _ -> },
    ): Long = withContext(ioDispatcher) {
        target.parentFile?.mkdirs()
        downloadWithRetries(url, headers, target, expectedSize, isWanted, onProgress)
    }

    private suspend fun downloadWithRetries(
        url: String,
        headers: Map<String, String>,
        target: File,
        expectedSize: Long?,
        isWanted: () -> Boolean,
        onProgress: (Long, Long?) -> Unit,
    ): Long {
        var failures = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            if (!isWanted()) throw WatchDownloadCancelledException()
            try {
                return attempt(url, headers, target, expectedSize, isWanted, onProgress)
            } catch (error: WatchDownloadHttpException) {
                if (error.status < 500) throw error
                failures = retryOrThrow(failures, error)
            } catch (error: WatchDownloadNoSpaceException) {
                throw error
            } catch (error: WatchDownloadCancelledException) {
                throw error
            } catch (error: IOException) {
                failures = retryOrThrow(failures, error)
            }
        }
    }

    private suspend fun retryOrThrow(failures: Int, error: IOException): Int {
        if (failures >= maxRetries) throw error
        delay(retryDelayMs * (failures + 1))
        return failures + 1
    }

    private suspend fun attempt(
        url: String,
        headers: Map<String, String>,
        target: File,
        expectedSize: Long?,
        isWanted: () -> Boolean,
        onProgress: (Long, Long?) -> Unit,
    ): Long {
        val existing = if (target.isFile) target.length() else 0L
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = true
            // A compressed body would make Content-Length and Range offsets disagree with the file.
            connection.setRequestProperty("Accept-Encoding", "identity")
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            if (existing > 0) connection.setRequestProperty("Range", "bytes=$existing-")

            val status = connection.responseCode
            when (status) {
                HttpURLConnection.HTTP_OK, HttpURLConnection.HTTP_PARTIAL -> Unit
                REQUESTED_RANGE_NOT_SATISFIABLE -> {
                    val total = contentRangeTotal(connection.getHeaderField("Content-Range"))
                    if (total != null && total == existing) return existing
                    // The partial file does not fit the server's file any more; start over.
                    target.delete()
                    throw IOException("Partial file does not match the server's file")
                }
                else -> throw WatchDownloadHttpException(status)
            }

            val resumed = status == HttpURLConnection.HTTP_PARTIAL
            val startOffset = if (resumed) existing else 0L
            val contentLength = connection.contentLengthLong.takeIf { it >= 0 }
            val total = (if (resumed) contentRangeTotal(connection.getHeaderField("Content-Range")) else null)
                ?: contentLength?.let { it + startOffset }
                ?: expectedSize
            if (total != null) {
                val missing = total - startOffset
                val free = target.parentFile?.usableSpace ?: Long.MAX_VALUE
                if (free < missing + reserveBytes) throw WatchDownloadNoSpaceException()
            }

            var written = startOffset
            var lastReportMs = 0L
            val buffer = ByteArray(BufferSize)
            connection.inputStream.use { input ->
                FileOutputStream(target, resumed).use { output ->
                    onProgress(written, total)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (!isWanted()) throw WatchDownloadCancelledException()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                        val now = System.nanoTime() / 1_000_000
                        if (now - lastReportMs >= ProgressIntervalMs) {
                            lastReportMs = now
                            onProgress(written, total)
                        }
                    }
                }
            }
            if (total != null && written != total) {
                throw IOException("Download ended after $written of $total bytes")
            }
            onProgress(written, total ?: written)
            return written
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val REQUESTED_RANGE_NOT_SATISFIABLE = 416
        const val BufferSize = 256 * 1024
        const val ProgressIntervalMs = 250L

        /** The total after the slash of a `Content-Range` header, null when the server says `*`. */
        fun contentRangeTotal(header: String?): Long? =
            header?.substringAfterLast('/')?.trim()?.toLongOrNull()
    }
}
