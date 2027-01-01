package com.nuvio.app.features.downloads

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AndroidDownloadTransferTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun resumesPartialFileWithRangeAndValidator(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 5-10/11")
                .setHeader("ETag", "\"version-1\"").setBody(" world"))
            val directory = temporary.newFolder()
            val output = File(directory, "video.mkv.part").apply { writeText("hello") }
            transferAndroidDownload(downloadItem(server.url("/video").toString()), FileDownloadSink(output),
                "\"version-1\"", onHeaders = { _, _ -> }, onProgress = { _, _ -> })

            assertEquals("hello world", output.readText())
            val request = server.takeRequest()
            assertEquals("bytes=5-", request.getHeader("Range"))
            assertEquals("\"version-1\"", request.getHeader("If-Range"))
            assertEquals("identity", request.getHeader("Accept-Encoding"))
            assertEquals("Bearer test", request.getHeader("Authorization"))
        }
    }

    @Test
    fun ignoredRangeRestartsInsteadOfAppending(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("new file"))
            val directory = temporary.newFolder()
            val output = File(directory, "video.mkv.part").apply { writeText("old prefix") }
            transferAndroidDownload(downloadItem(server.url("/video").toString()), FileDownloadSink(output),
                null, onHeaders = { _, _ -> }, onProgress = { _, _ -> })
            assertEquals("new file", output.readText())
        }
    }

    @Test
    fun unsatisfiedRangeRetriesFromZero(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(416))
            server.enqueue(MockResponse().setBody("replacement"))
            val directory = temporary.newFolder()
            val output = File(directory, "video.mkv.part").apply { writeText("old prefix") }
            transferAndroidDownload(downloadItem(server.url("/video").toString()), FileDownloadSink(output),
                null, onHeaders = { _, _ -> }, onProgress = { _, _ -> })
            assertEquals("replacement", output.readText())
            assertEquals("bytes=10-", server.takeRequest().getHeader("Range"))
            assertNull(server.takeRequest().getHeader("Range"))
        }
    }

    @Test
    fun completeRangeDoesNotRestartOrTruncate(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(416).setHeader("Content-Range", "bytes */5"))
            server.enqueue(MockResponse().setBody("unexpected replacement"))
            val partial = temporary.newFile().apply { writeText("hello") }
            val item = downloadItem(server.url("/video").toString()).copy(totalBytes = 5L)
            transferAndroidDownload(item, FileDownloadSink(partial), null,
                onHeaders = { _, _ -> }, onProgress = { bytes, total ->
                    assertEquals(5L, bytes)
                    assertEquals(5L, total)
                })
            assertEquals(1, server.requestCount)
            assertEquals("hello", partial.readText())
        }
    }

    @Test
    fun changedValidatorPreventsAcceptingSameLengthFile(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(416).setHeader("Content-Range", "bytes */5")
                .setHeader("ETag", "new"))
            server.enqueue(MockResponse().setBody("fresh"))
            val partial = temporary.newFile().apply { writeText("hello") }
            transferAndroidDownload(downloadItem(server.url("/video").toString()), FileDownloadSink(partial),
                "old", onHeaders = { _, _ -> }, onProgress = { _, _ -> })
            assertEquals("fresh", partial.readText())
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun emptyOrIndeterminatePartialResponsePreservesExistingBytes(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(""))
            server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 5-6/*").setBody("xx"))
            val partial = temporary.newFile().apply { writeText("hello") }
            repeat(2) {
                assertFailsWith<IOException> {
                    transferAndroidDownload(downloadItem(server.url("/video").toString()), FileDownloadSink(partial),
                        null, onHeaders = { _, _ -> }, onProgress = { _, _ -> })
                }
                assertEquals("hello", partial.readText())
            }
        }
    }

    @Test
    fun mismatchedRangeDoesNotCorruptThePartialFile(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 2-4/5").setBody("bad"))
            val directory = temporary.newFolder()
            val partial = File(directory, "video.mkv.part").apply { writeText("hello") }
            assertFailsWith<IOException> {
                transferAndroidDownload(downloadItem(server.url("/video").toString()), FileDownloadSink(File(directory, "video.mkv.part")),
                    null, onHeaders = { _, _ -> }, onProgress = { _, _ -> })
            }
            assertEquals("hello", partial.readText())
        }
    }

    @Test
    fun truncatedResponseNeverBecomesCompletedFile(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("abcdefghij").setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
            val directory = temporary.newFolder()
            assertFailsWith<IOException> {
                transferAndroidDownload(downloadItem(server.url("/video").toString()), FileDownloadSink(File(directory, "video.mkv.part")),
                    null, onHeaders = { _, _ -> }, onProgress = { _, _ -> })
            }
            assertFalse(File(directory, "video.mkv").exists())
            assertTrue(File(directory, "video.mkv.part").length() < 10)
        }
    }

    @Test
    fun cancellationClosesBlockedSocketPromptlyAndKeepsPartialBytes(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("abcdefghij").throttleBody(1, 10, TimeUnit.SECONDS))
            val directory = temporary.newFolder()
            val task = async(Dispatchers.Default) {
                transferAndroidDownload(downloadItem(server.url("/video").toString()), FileDownloadSink(File(directory, "video.mkv.part")),
                    null, onHeaders = { _, _ -> }, onProgress = { _, _ -> })
            }
            withContext(Dispatchers.IO) { server.takeRequest(5, TimeUnit.SECONDS) }
            withTimeout(5_000) {
                while (File(directory, "video.mkv.part").length() == 0L) delay(10)
            }
            withTimeout(2_000) { task.cancelAndJoin() }
            assertEquals(1L, File(directory, "video.mkv.part").length())
            assertFalse(File(directory, "video.mkv").exists())
        }
    }

    @Test
    fun retryPolicyDistinguishesTransientAndPermanentFailures() {
        assertTrue(shouldRetryAndroidDownload(IOException("connection lost"), 0))
        assertTrue(shouldRetryAndroidDownload(DownloadHttpException(503), 0))
        assertTrue(shouldRetryAndroidDownload(DownloadHttpException(429), 0))
        assertFalse(shouldRetryAndroidDownload(DownloadHttpException(403), 0))
        assertFalse(shouldRetryAndroidDownload(IOException("connection lost"), 4))
    }
}

internal fun downloadItem(url: String = "https://example.com/video.mkv", id: String = "test-download") = DownloadItem(
    id = id,
    contentType = "movie",
    parentMetaId = "test-movie",
    parentMetaType = "movie",
    videoId = "test-movie",
    title = "Download test",
    streamTitle = "Test video",
    providerName = "Test",
    sourceUrl = url,
    sourceHeaders = mapOf("Authorization" to "Bearer test"),
    fileName = "video.mkv",
    status = DownloadStatus.Downloading,
    createdAtEpochMs = 1L,
    updatedAtEpochMs = 1L,
)

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
class DownloadRecoveryTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun saveRetryKeepsVerifiedDocumentAfterProcessRestart() {
        val directory = temporary.newFolder()
        val store = AndroidDownloadStore(directory)
        val item = downloadItem()
        val first = store.begin(item, "original")
        store.update(item.fileName, first.generation) {
            it.copy(verifiedBytes = 5L, partialDocumentUri = "content://test/part",
                item = item.copy(status = DownloadStatus.Failed))
        }
        val retry = AndroidDownloadStore(directory).begin(item, "different")
        assertEquals(5L, retry.verifiedBytes)
        assertEquals("original", retry.exportTreeUri)
        assertEquals("content://test/part", retry.partialDocumentUri)
    }

    @Test
    fun staleQueueCannotReopenCompletedDownload() {
        val store = AndroidDownloadStore(temporary.newFolder())
        val item = downloadItem()
        val first = store.begin(item)
        val completed = store.update(item.fileName, first.generation) {
            it.copy(item = item.copy(status = DownloadStatus.Completed, localFileUri = "file:///video.mkv"))
        }
        assertEquals(completed, store.begin(item.copy(status = DownloadStatus.Queued)))
    }
}
