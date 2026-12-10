package moe.antimony.hoshi.features.watch

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WatchFileDownloaderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val content = ByteArray(700_000) { (it * 31 + it / 7).toByte() }
    private val requests = CopyOnWriteArrayList<String?>()
    private val requestCount = AtomicInteger()
    private lateinit var server: HttpServer
    private lateinit var target: File

    /** Set by a test to change how the server answers. */
    private var behaviour: (HttpExchange, Int) -> Boolean = { _, _ -> false }

    private val url get() = "http://127.0.0.1:${server.address.port}/video"

    private fun downloader(maxRetries: Int = 3, reserveBytes: Long = 0) =
        WatchFileDownloader(maxRetries = maxRetries, retryDelayMs = 1, reserveBytes = reserveBytes)

    @Before
    fun startServer() {
        target = File(folder.root, "video.part")
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/video") { exchange ->
            val number = requestCount.incrementAndGet()
            requests += exchange.requestHeaders.getFirst("Range")
            if (!behaviour(exchange, number)) serve(exchange, honourRange = true)
        }
        server.start()
    }

    @After
    fun stopServer() {
        server.stop(0)
    }

    private fun serve(exchange: HttpExchange, honourRange: Boolean) {
        val range = exchange.requestHeaders.getFirst("Range")
        val start = if (honourRange) range?.removePrefix("bytes=")?.removeSuffix("-")?.toLongOrNull() else null
        exchange.use {
            when {
                start == null -> {
                    exchange.sendResponseHeaders(200, content.size.toLong())
                    exchange.responseBody.write(content)
                }
                start >= content.size -> {
                    exchange.responseHeaders.add("Content-Range", "bytes */${content.size}")
                    exchange.sendResponseHeaders(416, -1)
                }
                else -> {
                    val body = content.copyOfRange(start.toInt(), content.size)
                    exchange.responseHeaders.add("Content-Range", "bytes $start-${content.size - 1}/${content.size}")
                    exchange.sendResponseHeaders(206, body.size.toLong())
                    exchange.responseBody.write(body)
                }
            }
        }
    }

    @Test
    fun downloadsTheWholeFileAndReportsProgress() = runBlocking {
        val progress = mutableListOf<Pair<Long, Long?>>()

        val size = downloader().download(url, emptyMap(), target) { downloaded, total -> progress += downloaded to total }

        assertEquals(content.size.toLong(), size)
        assertArrayEquals(content, target.readBytes())
        assertEquals(content.size.toLong() to content.size.toLong(), progress.last())
    }

    @Test
    fun sendsTheGivenHeaders() = runBlocking {
        var authorization: String? = null
        behaviour = { exchange, _ ->
            authorization = exchange.requestHeaders.getFirst("Authorization")
            false
        }

        downloader().download(url, mapOf("Authorization" to "MediaBrowser Token=\"abc\""), target)

        assertEquals("MediaBrowser Token=\"abc\"", authorization)
    }

    @Test
    fun resumesAPartialFileWithARangeRequest() = runBlocking {
        target.writeBytes(content.copyOf(250_000))

        downloader().download(url, emptyMap(), target)

        assertEquals(listOf<String?>("bytes=250000-"), requests)
        assertArrayEquals(content, target.readBytes())
    }

    @Test
    fun startsOverWhenTheServerIgnoresTheRange() = runBlocking {
        behaviour = { exchange, _ ->
            serve(exchange, honourRange = false)
            true
        }
        target.writeBytes(ByteArray(10_000) { 1 })

        downloader().download(url, emptyMap(), target)

        assertArrayEquals(content, target.readBytes())
    }

    @Test
    fun acceptsAnAlreadyCompleteFile() = runBlocking {
        target.writeBytes(content)

        val size = downloader().download(url, emptyMap(), target)

        assertEquals(content.size.toLong(), size)
        assertArrayEquals(content, target.readBytes())
    }

    @Test
    fun startsOverWhenThePartialFileIsLongerThanTheServersFile() = runBlocking {
        target.writeBytes(ByteArray(content.size + 5_000) { 9 })

        downloader().download(url, emptyMap(), target)

        assertArrayEquals(content, target.readBytes())
    }

    @Test
    fun continuesAfterTheConnectionDropsHalfway() = runBlocking {
        behaviour = { exchange, number ->
            if (number == 1) {
                // Promise everything, send half, then hang up.
                exchange.sendResponseHeaders(200, content.size.toLong())
                exchange.responseBody.write(content, 0, 300_000)
                exchange.responseBody.flush()
                exchange.close()
                true
            } else {
                false
            }
        }

        downloader().download(url, emptyMap(), target)

        assertArrayEquals(content, target.readBytes())
        assertEquals(2, requestCount.get())
        assertTrue(requests.last()!!.startsWith("bytes="))
    }

    @Test
    fun retriesServerErrorsAndGivesUpAfterTheLimit() {
        behaviour = { exchange, _ ->
            exchange.sendResponseHeaders(503, -1)
            exchange.close()
            true
        }

        val error = assertThrows(WatchDownloadHttpException::class.java) {
            runBlocking { downloader(maxRetries = 2).download(url, emptyMap(), target) }
        }

        assertEquals(503, error.status)
        assertEquals(3, requestCount.get())
    }

    @Test
    fun doesNotRetryClientErrors() {
        behaviour = { exchange, _ ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
            true
        }

        val error = assertThrows(WatchDownloadHttpException::class.java) {
            runBlocking { downloader().download(url, emptyMap(), target) }
        }

        assertEquals(404, error.status)
        assertEquals(1, requestCount.get())
    }

    @Test
    fun stopsWhenTheDownloadIsNoLongerWanted() {
        assertThrows(WatchDownloadCancelledException::class.java) {
            runBlocking { downloader().download(url, emptyMap(), target, isWanted = { false }) }
        }

        assertEquals(0, requestCount.get())
    }

    @Test
    fun refusesToFillTheDisk() {
        assertThrows(WatchDownloadNoSpaceException::class.java) {
            runBlocking { downloader(reserveBytes = Long.MAX_VALUE / 2).download(url, emptyMap(), target) }
        }

        assertFalse(target.exists() && target.length() > 0)
    }
}
