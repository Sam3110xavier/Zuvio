package com.nuvio.app.features.downloads

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class DownloadPreviewTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val spec get() = DataSpec(Uri.parse("preview:test"))

    @Test fun onlyPartialDownloadsWithBytesOfferPreview() {
        val item = downloadItem().copy(downloadedBytes = 1)
        assertFalse(downloadItem().canPreviewDownload())
        assertTrue(item.canPreviewDownload())
        assertTrue(item.copy(status = DownloadStatus.Paused).canPreviewDownload())
        assertTrue(item.copy(status = DownloadStatus.Queued).canPreviewDownload())
        assertFalse(item.copy(status = DownloadStatus.Completed).canPreviewDownload())
        assertFalse(item.copy(status = DownloadStatus.Failed).canPreviewDownload())
    }

    @Test fun temporaryEofWaitsForLocalBytesAcrossRename() {
        val scheduler = AndroidDownloadScheduler(context)
        val item = downloadItem().copy(fileName = "growing.mp4", totalBytes = 6L)
        scheduler.store.begin(item)
        scheduler.directory.mkdirs()
        val partial = File(scheduler.directory, "growing.mp4.part").apply { writeText("abc") }
        val reader = GrowingDownloadSource(context, scheduler, item)
        val worker = Executors.newSingleThreadExecutor()
        try {
            assertEquals(6L, reader.open(spec))
            val bytes = ByteArray(3)
            assertEquals(3, reader.read(bytes, 0, 3))
            assertEquals("abc", bytes.decodeToString())
            val next = worker.submit<Int> { reader.read(bytes, 0, 3) }
            assertFailsWith<TimeoutException> { next.get(100, TimeUnit.MILLISECONDS) }
            partial.appendText("def")
            assertTrue(partial.renameTo(File(scheduler.directory, item.fileName)))
            assertEquals(3, next.get(3, TimeUnit.SECONDS))
            assertEquals("def", bytes.decodeToString())
            assertEquals(C.RESULT_END_OF_INPUT, reader.read(bytes, 0, 3))
            assertEquals(DownloadStatus.Downloading, scheduler.store.get(item.fileName)?.item?.status)
        } finally {
            worker.shutdownNow()
            reader.close()
        }
    }

    @Test fun closingWhilePausedInterruptsTheReader() {
        val scheduler = AndroidDownloadScheduler(context)
        val item = downloadItem().copy(fileName = "paused-preview.mp4")
        val transfer = scheduler.store.begin(item)
        scheduler.store.update(item.fileName, transfer.generation) {
            it.copy(item = item.copy(status = DownloadStatus.Paused))
        }
        scheduler.directory.mkdirs()
        File(scheduler.directory, "paused-preview.mp4.part").writeText("a")
        val reader = GrowingDownloadSource(context, scheduler, item)
        val worker = Executors.newSingleThreadExecutor()
        try {
            reader.open(spec)
            assertEquals(1, reader.read(ByteArray(1), 0, 1))
            val pending = worker.submit<Int> { reader.read(ByteArray(1), 0, 1) }
            assertFailsWith<TimeoutException> { pending.get(100, TimeUnit.MILLISECONDS) }
            pending.cancel(true)
            worker.shutdownNow()
            assertTrue(worker.awaitTermination(2, TimeUnit.SECONDS))
        } finally {
            worker.shutdownNow()
            reader.close()
        }
    }

    @Test fun missingPartialNeverFallsBackToSourceUrl() {
        val scheduler = AndroidDownloadScheduler(context)
        val item = downloadItem().copy(fileName = "missing.mp4")
        scheduler.store.begin(item)
        assertFailsWith<IOException> { GrowingDownloadSource(context, scheduler, item).open(spec) }
    }

    @Test fun previewBookmarkDefersToNewerHistoryAndClearsOnRemoval() {
        DownloadsStorage.initialize(context)
        val item = downloadItem()
        DownloadsStorage.savePreview(item.fileName, 12345L)
        assertEquals(12345L, DownloadPreview.position(item, -1))
        assertNull(DownloadPreview.position(item, Long.MAX_VALUE))
        DownloadsStorage.clearPreview(item.fileName)
        assertNull(DownloadPreview.position(item, -1))
    }
}
