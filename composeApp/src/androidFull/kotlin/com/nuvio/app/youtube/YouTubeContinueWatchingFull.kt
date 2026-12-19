package com.nuvio.app.youtube

import com.nuvio.app.features.profiles.ProfileRepository
import android.content.Context
import android.widget.Toast
import com.nuvio.app.features.youtube.YouTubeHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.youtube_continue_unavailable

internal fun installYouTubeContinuation(context: Context) = YouTubeContinueWatchingFull.install(context)

/** The Home row is available in the full distribution. */
object YouTubeContinueWatchingFull {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var opening = false

    fun install(context: Context) {
        val app = context.applicationContext
        YouTubeHost.continueWatchingRow = { YouTubeContinueWatchingRow() }
        YouTubeHost.openContinuation = open@{ item ->
            if (opening) return@open
            opening = true
            val profileId = ProfileRepository.activeProfileId
            scope.launch {
                val request = YouTubeHost.resolve?.invoke(item.videoId, item.title, item.poster, false)
                withContext(Dispatchers.Main.immediate) {
                    opening = false
                    if (profileId != ProfileRepository.activeProfileId) return@withContext
                    if (request == null) {
                        val message = runCatching {
                            org.jetbrains.compose.resources.getString(Res.string.youtube_continue_unavailable)
                        }.getOrDefault("This video can't be resumed right now.")
                        Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
                    } else {
                        YouTubeHost.openVideo?.invoke(request.copy(startPositionMs = item.positionMs))
                    }
                }
            }
        }
    }
}
