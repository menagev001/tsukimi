package moe.antimony.hoshi.features.watch

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WatchDownloadPlaybackTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val episode = WatchItem(
        id = "11111111-1111-1111-1111-111111111111",
        name = "The Beginning",
        kind = WatchItemKind.Episode,
        seriesId = "22222222-2222-2222-2222-222222222222",
        seriesName = "Some Show",
        seasonNumber = 1,
        episodeNumber = 3,
        runTimeMs = 24 * 60_000L,
        positionMs = 5 * 60_000L,
        sizeBytes = 1_500_000_000L,
    )

    private fun store() = WatchDownloadStore(File(folder.root, "downloads"))

    @Test
    fun aQueuedRecordKeepsTheItemDetails() {
        val record = episode.toDownloadRecord(nowMs = 42)

        assertEquals(WatchDownloadState.Queued, record.state)
        assertEquals(42L, record.queuedAtMs)
        assertEquals(1_500_000_000L, record.sizeBytes)
        assertEquals(episode, store().watchItem(record))
    }

    @Test
    fun aDownloadedVideoPlaysFromItsFileWithItsSavedDetails() {
        val store = store()
        val record = episode.toDownloadRecord(nowMs = 0).copy(
            state = WatchDownloadState.Completed,
            videoFileName = "video.mkv",
            mediaSourceId = "source",
            audioStreams = listOf(WatchDownloadStream(1, "Japanese", "jpn"), WatchDownloadStream(2, "English", "eng")),
            audioStreamIndex = 1,
            subtitleTracks = listOf(WatchDownloadStream(4, "Japanese", "jpn")),
        )
        store.put(record)
        File(store.directory(record.itemId), "video.mkv").writeText("video")

        val source = store.playbackSource(checkNotNull(store.completed(record.itemId)), preferredAudioLanguage = "ja")

        assertTrue(source.isDownloaded)
        assertFalse(source.isTranscoding)
        assertTrue(source.streamUrl.startsWith("file:"))
        assertTrue(source.streamUrl.endsWith("/video.mkv"))
        // Sentence audio clips are cut from the same file.
        assertEquals(source.streamUrl, source.originalStreamUrl)
        assertTrue(source.requestHeaders.isEmpty())
        assertEquals("source", source.mediaSourceId)
        assertEquals(5 * 60_000L, source.startPositionMs)
        assertEquals(listOf(1, 2), source.audioStreams.map { it.index })
        assertEquals(1, source.audioStreamIndex)
        assertEquals(listOf(4), source.subtitleTracks.map { it.index })
        assertEquals("ja", source.preferredAudioLanguage)
    }

    @Test
    fun anExplicitStartPositionWinsOverTheSavedOne() {
        val store = store()
        val record = episode.toDownloadRecord(nowMs = 0).copy(state = WatchDownloadState.Completed, videoFileName = "video.mp4")
        store.put(record)
        File(store.directory(record.itemId), "video.mp4").writeText("video")

        assertEquals(90_000L, store.playbackSource(record, null, startPositionMs = 90_000L).startPositionMs)
    }

    @Test
    fun artworkIsOnlyLinkedWhenTheFileExists() {
        val store = store()
        val record = episode.toDownloadRecord(nowMs = 0).copy(posterFileName = "poster.jpg", thumbFileName = "thumb.jpg")
        store.put(record)
        File(store.directory(record.itemId), "poster.jpg").writeText("image")

        val item = store.watchItem(record)

        assertNotNull(item.posterUrl)
        assertTrue(item.posterUrl!!.endsWith("/poster.jpg"))
        assertNull(item.thumbUrl)
    }

    @Test
    fun fileExtensionFollowsJellyfinsContainerList() {
        assertEquals("mp4", fileExtension("mov,mp4,m4a,3gp,3g2,mj2"))
        assertEquals("mkv", fileExtension("matroska,webm"))
        assertEquals("mkv", fileExtension("mkv"))
        assertEquals("avi", fileExtension("avi"))
        assertEquals("mkv", fileExtension(null))
    }

    @Test
    fun failuresAreSortedIntoWhatTheUserCanDoAboutThem() {
        assertEquals(WatchDownloadFailure.NoSpace, downloadFailure(WatchDownloadNoSpaceException()))
        assertEquals(WatchDownloadFailure.SessionExpired, downloadFailure(WatchDownloadHttpException(401)))
        assertEquals(WatchDownloadFailure.Network, downloadFailure(WatchDownloadHttpException(502)))
        assertEquals(WatchDownloadFailure.Network, downloadFailure(IOException("reset")))
        assertEquals(WatchDownloadFailure.SessionExpired, downloadFailure(JellyfinNotSignedInException()))
        assertEquals(WatchDownloadFailure.NeedsTranscoding, downloadFailure(WatchPlaybackUnavailableException()))
        assertEquals(WatchDownloadFailure.Unknown, downloadFailure(IllegalStateException("boom")))
    }
}
