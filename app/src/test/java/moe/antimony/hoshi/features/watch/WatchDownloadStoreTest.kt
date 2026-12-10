package moe.antimony.hoshi.features.watch

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WatchDownloadStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val root get() = File(folder.root, "downloads")

    private fun record(id: String, state: WatchDownloadState = WatchDownloadState.Queued, queuedAtMs: Long = 0) =
        WatchDownloadRecord(itemId = id, name = "Episode $id", kind = "Episode", state = state, queuedAtMs = queuedAtMs)

    @Test
    fun recordsSurviveARestart() {
        val first = WatchDownloadStore(root)
        first.put(
            record("a").copy(
                seriesName = "Show",
                audioStreams = listOf(WatchDownloadStream(1, "Japanese", "jpn")),
                subtitleTracks = listOf(WatchDownloadStream(3, "Japanese", "jpn")),
                state = WatchDownloadState.Completed,
                videoFileName = "video.mkv",
            ),
        )

        val second = WatchDownloadStore(root)

        assertEquals(first.get("a"), second.get("a"))
        assertEquals("Japanese", second.get("a")?.audioStreams?.single()?.label)
    }

    @Test
    fun updateChangesTheRecordAndReturnsNullForMissingOnes() {
        val store = WatchDownloadStore(root)
        store.put(record("a"))

        val updated = store.update("a") { it.copy(positionMs = 5_000, hasUnsyncedPosition = true) }

        assertEquals(5_000L, updated?.positionMs)
        assertEquals(5_000L, WatchDownloadStore(root).get("a")?.positionMs)
        assertNull(store.update("missing") { it.copy(positionMs = 1) })
    }

    @Test
    fun removeDeletesTheFilesAndTheRecord() {
        val store = WatchDownloadStore(root)
        store.put(record("a"))
        store.partFile("a").writeText("partial")
        store.setProgress("a", 7)

        store.remove("a")

        assertNull(store.get("a"))
        assertFalse(store.directory("a").exists())
        assertFalse("a" in store.progress.value)
    }

    @Test
    fun nextPendingPicksTheOldestQueuedOrInterruptedDownloadAndSkipsExcluded() {
        val store = WatchDownloadStore(root)
        store.put(record("late", queuedAtMs = 30))
        store.put(record("interrupted", WatchDownloadState.Downloading, queuedAtMs = 20))
        store.put(record("done", WatchDownloadState.Completed, queuedAtMs = 1))
        store.put(record("failed", WatchDownloadState.Failed, queuedAtMs = 2))

        assertEquals("interrupted", store.nextPending()?.itemId)
        assertEquals("late", store.nextPending(exclude = setOf("interrupted"))?.itemId)
        assertNull(store.nextPending(exclude = setOf("interrupted", "late")))
    }

    @Test
    fun completedNeedsTheVideoFileOnDisk() {
        val store = WatchDownloadStore(root)
        store.put(record("a", WatchDownloadState.Completed).copy(videoFileName = "video.mkv"))
        assertNull(store.completed("a"))

        File(store.directory("a"), "video.mkv").writeText("video")

        assertNotNull(store.completed("a"))
        assertNull(store.completed("unknown"))
    }

    @Test
    fun subtitleFilesLiveInTheItemFolderAndItemIdsCannotEscapeIt() {
        val store = WatchDownloadStore(root)

        assertTrue(store.subtitleFile("abc-123", 4).path.endsWith("abc-123/subtitles/4.srt"))
        assertTrue(store.directory("../../etc").canonicalPath.startsWith(root.canonicalPath))
    }

    @Test
    fun corruptRecordsAreIgnored() {
        File(root, "broken").mkdirs()
        File(root, "broken/record.json").writeText("{ not json")

        assertTrue(WatchDownloadStore(root).records.value.isEmpty())
    }

    @Test
    fun statusFollowsTheRecordStateAndProgress() {
        val downloading = record("a", WatchDownloadState.Downloading).copy(sizeBytes = 200)

        assertEquals(WatchDownloadStatus.Queued, watchDownloadStatus(downloading, null))
        val status = watchDownloadStatus(downloading, 50) as WatchDownloadStatus.Downloading
        assertEquals(0.25f, status.progress)
        assertEquals(
            WatchDownloadStatus.Failed(WatchDownloadFailure.NoSpace),
            watchDownloadStatus(record("b", WatchDownloadState.Failed).copy(failure = WatchDownloadFailure.NoSpace), null),
        )
        assertEquals(
            WatchDownloadStatus.Completed(10),
            watchDownloadStatus(record("c", WatchDownloadState.Completed).copy(sizeBytes = 10), null),
        )
    }
}
