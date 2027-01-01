package com.nuvio.app.features.downloads

import androidx.compose.runtime.Composable

internal fun DownloadItem.canPreviewDownload() =
    downloadedBytes > 0 && (status == DownloadStatus.Downloading ||
        status == DownloadStatus.Paused || status == DownloadStatus.Queued)

internal expect object DownloadPreview {
    val supported: Boolean
    fun position(item: DownloadItem, after: Long): Long?

    @Composable
    fun Show(item: DownloadItem, onClose: () -> Unit)
}
