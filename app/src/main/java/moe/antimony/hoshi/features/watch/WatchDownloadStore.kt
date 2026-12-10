package moe.antimony.hoshi.features.watch

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/**
 * The downloaded videos on disk: one folder per Jellyfin item under [root] with `record.json`, the
 * video file, subtitle files and artwork. [root] belongs in no-backup storage, because the files
 * are large and re-downloadable.
 *
 * Records are small and read once when the store is created. All changes go through here so the
 * [records] flow and the files agree; blocking file work is short and safe to call from any thread.
 */
class WatchDownloadStore(private val root: File) {
    private val lock = Any()
    private val _records = MutableStateFlow<Map<String, WatchDownloadRecord>>(emptyMap())
    private val _progress = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** All records by item id, in no particular order. */
    val records: StateFlow<Map<String, WatchDownloadRecord>> = _records.asStateFlow()

    /** Bytes of the video file downloaded so far by item id, for items being downloaded right now. */
    val progress: StateFlow<Map<String, Long>> = _progress.asStateFlow()

    init {
        _records.value = loadRecords()
    }

    fun get(itemId: String): WatchDownloadRecord? = _records.value[itemId]

    fun contains(itemId: String): Boolean = itemId in _records.value

    /** The record when its video file is complete and still on disk, else null. */
    fun completed(itemId: String): WatchDownloadRecord? =
        get(itemId)?.takeIf { it.state == WatchDownloadState.Completed && videoFile(it)?.isFile == true }

    /** The oldest queued or interrupted download that is not in [exclude]. */
    fun nextPending(exclude: Set<String> = emptySet()): WatchDownloadRecord? =
        _records.value.values
            .filter { it.isPending && it.itemId !in exclude }
            .minWithOrNull(compareBy<WatchDownloadRecord> { it.queuedAtMs }.thenBy { it.itemId })

    /** Adds or replaces a record. */
    fun put(record: WatchDownloadRecord) {
        synchronized(lock) {
            write(record)
            _records.value = _records.value + (record.itemId to record)
        }
    }

    /** Changes a record in place; returns the new record, or null when it is gone (cancelled or removed). */
    fun update(itemId: String, transform: (WatchDownloadRecord) -> WatchDownloadRecord): WatchDownloadRecord? =
        synchronized(lock) {
            val current = _records.value[itemId] ?: return null
            val updated = transform(current)
            write(updated)
            _records.value = _records.value + (itemId to updated)
            updated
        }

    /** Deletes the record and all its files. A running download notices that the record is gone and stops. */
    fun remove(itemId: String) {
        synchronized(lock) {
            _records.value = _records.value - itemId
            _progress.value = _progress.value - itemId
            directory(itemId).deleteRecursively()
        }
    }

    fun setProgress(itemId: String, downloadedBytes: Long) {
        _progress.value = _progress.value + (itemId to downloadedBytes)
    }

    fun clearProgress(itemId: String) {
        _progress.value = _progress.value - itemId
    }

    fun directory(itemId: String): File = File(root, safeName(itemId))

    /** Where the video is written until it is complete. */
    fun partFile(itemId: String): File = File(directory(itemId), PartFileName)

    fun videoFile(record: WatchDownloadRecord): File? =
        record.videoFileName?.let { File(directory(record.itemId), it) }

    fun subtitleFile(itemId: String, streamIndex: Int): File =
        File(File(directory(itemId), SubtitleFolder), "$streamIndex.srt")

    fun imageFile(itemId: String, fileName: String): File = File(directory(itemId), fileName)

    /** Free bytes on the volume that holds the downloads. */
    fun freeBytes(): Long {
        root.mkdirs()
        return root.usableSpace
    }

    /** Bytes used by completed downloads. */
    fun usedBytes(): Long =
        _records.value.values.filter { it.state == WatchDownloadState.Completed }.sumOf { it.sizeBytes ?: 0L }

    private fun write(record: WatchDownloadRecord) {
        val directory = directory(record.itemId).also { it.mkdirs() }
        val temporary = File(directory, "$RecordFileName.tmp")
        temporary.writeText(Json.encodeToString(WatchDownloadRecord.serializer(), record))
        val target = File(directory, RecordFileName)
        if (!temporary.renameTo(target)) {
            target.delete()
            check(temporary.renameTo(target)) { "Could not save download record ${record.itemId}" }
        }
    }

    private fun loadRecords(): Map<String, WatchDownloadRecord> {
        val folders = root.listFiles { file -> file.isDirectory }.orEmpty()
        return folders.mapNotNull { folder ->
            val file = File(folder, RecordFileName)
            if (!file.isFile) return@mapNotNull null
            runCatching { Json { ignoreUnknownKeys = true }.decodeFromString(WatchDownloadRecord.serializer(), file.readText()) }
                .getOrNull()
        }.associateBy { it.itemId }
    }

    private companion object {
        const val RecordFileName = "record.json"
        const val PartFileName = "video.part"
        const val SubtitleFolder = "subtitles"

        /** Jellyfin ids are UUIDs; anything else must not leave the downloads folder. */
        fun safeName(itemId: String): String = itemId.filter { it.isLetterOrDigit() || it == '-' }.ifEmpty { "_" }
    }
}
