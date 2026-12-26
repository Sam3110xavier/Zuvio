package com.nuvio.app.features.player

import com.nuvio.app.features.youtube.YouTubeHost
import kotlinx.coroutines.launch

internal fun shouldRefreshOneTubeLink(message: String, attempts: Int): Boolean =
    attempts < 2 && (message.contains("HTTP 403") || message.contains("HTTP 410"))

internal fun PlayerScreenRuntime.refreshOneTubeLink(message: String): Boolean {
    if (credentialRefreshJob?.isActive == true) return true
    val resolve = YouTubeHost.resolve ?: return false
    val id = activeVideoId ?: return false
    if (!shouldRefreshOneTubeLink(message, oneTubeRefreshCount)) return false
    val failed = activeSourceUrl
    val position = if (initialSeekApplied) playbackSnapshot.positionMs.coerceAtLeast(0L) else activeInitialPositionMs
    oneTubeRefreshCount++
    credentialRefreshJob = scope.launch {
        val request = resolve(id, title, poster, true)
        if (activeVideoId != id || activeSourceUrl != failed) return@launch
        if (request == null || request.url == failed) {
            errorMessage = message
            controlsVisible = !playerControlsLocked
            return@launch
        }
        activeInitialPositionMs = position
        activeInitialProgressFraction = null
        initialSeekApplied = position <= 0L
        activeSourceHeaders = request.headers
        activeSourceUrl = request.url
        activePlaybackSourceUrl = request.url
        errorMessage = null
    }
    return true
}
