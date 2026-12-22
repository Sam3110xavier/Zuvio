package com.nuvio.app.features.downloads

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class DownloadsNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val downloadId = intent.getStringExtra(extraDownloadId)?.trim().orEmpty()
        if (downloadId.isBlank()) return

        val app = context.applicationContext
        DownloadsStorage.initialize(app)
        DownloadsSettingsStorage.initialize(app)
        DownloadNetworkGuard.initialize(app)
        DownloadsLiveStatusPlatform.initialize(app)
        val scheduler = DownloadsPlatformDownloader.scheduler(app)
        val fileName = intent.getStringExtra(AndroidDownloadScheduler.FILE_NAME)
        DownloadsRepository.ensureLoaded()
        val current = DownloadsRepository.uiState.value.items.firstOrNull {
            it.id == downloadId && (fileName == null || it.fileName == fileName)
        }
        if (current != null) {
            when (action) {
                actionPause -> DownloadsRepository.pauseDownload(downloadId)
                actionResume -> DownloadsRepository.resumeDownload(downloadId)
            }
            return
        }

        // Another profile owns this notification. Never launch it under this profile's settings.
        val transfer = fileName?.let(scheduler.store::get)?.takeIf { it.item.id == downloadId } ?: return
        when (action) {
            actionPause -> scheduler.pause(transfer.item.fileName)
            actionResume -> scheduler.queueForProfile(transfer)
        }
    }

    companion object {
        const val actionPause = "com.nuvio.app.downloads.action.PAUSE"
        const val actionResume = "com.nuvio.app.downloads.action.RESUME"
        const val extraDownloadId = "download_id"
    }
}
