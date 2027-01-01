package com.nuvio.app.features.downloads

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InterruptedIOException

/** Media3 reads on its loader thread. An open descriptor survives the final .part rename. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class GrowingDownloadSource(
    private val context: Context,
    private val scheduler: AndroidDownloadScheduler,
    private val item: DownloadItem,
) : BaseDataSource(false) {
    private var stream: FileInputStream? = null
    private var openedUri: Uri? = null
    private var remaining = 0L

    private fun current() = scheduler.store.get(item.fileName)?.item?.takeIf { it.id == item.id }
        ?: throw IOException("Download was removed")

    override fun getUri(): Uri? = openedUri

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val transfer = scheduler.store.get(item.fileName)?.takeIf { it.item.id == item.id }
            ?: throw IOException("Missing download")
        val name = item.fileName
        if (name.isBlank() || File(name).name != name || name == "." || name == "..") throw IOException("Invalid file name")
        val finalFile = File(scheduler.directory, name)
        val document = transfer.partialDocumentUri
            ?: transfer.item.localFileUri?.takeIf(AndroidDownloadExport::isContentUri)
        // Never use the network URL, even if Media3 requests another URI.
        val input = try {
            if (document == null) {
                FileInputStream(if (finalFile.isFile) finalFile else File(scheduler.directory, "$name.part"))
            } else {
                val uri = Uri.parse(document)
                if (uri.scheme != "content") throw IOException("Invalid download document")
                val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IOException("Cannot open download document")
                ParcelFileDescriptor.AutoCloseInputStream(descriptor)
            }
        } catch (denied: SecurityException) {
            throw IOException("Download access revoked", denied)
        }
        try {
            input.channel.position(dataSpec.position)
            val total = transfer.item.totalBytes?.takeIf { it > 0 }
            remaining = when {
                dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
                total == null -> C.LENGTH_UNSET.toLong()
                else -> (total - dataSpec.position).coerceAtLeast(0)
            }
            stream = input
            openedUri = dataSpec.uri
            transferStarted(dataSpec)
            return remaining
        } catch (error: Exception) {
            input.close()
            throw error
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val input = stream ?: throw IOException("Preview closed")
        val size = if (remaining < 0) length else minOf(length.toLong(), remaining).toInt()
        while (true) {
            val count = input.read(buffer, offset, size)
            if (count > 0) {
                if (remaining > 0) remaining -= count
                bytesTransferred(count)
                return count
            }
            when (current().status) {
                DownloadStatus.Completed -> return C.RESULT_END_OF_INPUT
                DownloadStatus.Failed -> throw IOException("Download failed")
                else -> try {
                    Thread.sleep(300)
                } catch (_: InterruptedException) {
                    throw InterruptedIOException("Preview cancelled")
                }
            }
        }
    }

    override fun close() {
        val input = stream ?: return
        stream = null
        openedUri = null
        try {
            input.close()
        } finally {
            transferEnded()
        }
    }
}
