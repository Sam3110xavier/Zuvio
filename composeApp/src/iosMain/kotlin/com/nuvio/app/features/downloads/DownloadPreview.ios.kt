package com.nuvio.app.features.downloads

import androidx.compose.runtime.Composable

internal actual object DownloadPreview {
    actual val supported = false
    actual fun position(item: DownloadItem, after: Long): Long? = null

    @Composable
    actual fun Show(item: DownloadItem, onClose: () -> Unit) = Unit
}
