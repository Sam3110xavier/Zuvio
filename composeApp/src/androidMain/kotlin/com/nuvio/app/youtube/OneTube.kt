package com.nuvio.app.youtube

import android.app.Application
import com.nuvio.app.features.player.seekpreview.SeekPreviewExtraSource
import com.nuvio.app.features.player.seekpreview.openYouTubeStoryboardFrameSource
import com.nuvio.app.features.youtube.YouTubeAccountLinkHost
import com.nuvio.app.features.youtube.YouTubeHost

internal fun Application.installOneTube() {
    YouTubeContentRegion.apply(this)
    val resolver = OneTubeResolver(this)
    YouTubeHost.resolve = { id, title, poster, refresh ->
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (refresh) YouTubeSession.feed?.forgetStream(id)
            try {
                val video = resolver.resolveBlocking(id, title, poster, refresh)
                com.nuvio.app.features.youtube.YouTubePlayRequest(
                    video.url, title, poster, id, headers = video.headers,
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("OneTube", "Stream lookup failed: ${failure.javaClass.simpleName}")
                null
            }
        }
    }
    val navigation = getSharedPreferences("onetube_navigation", Application.MODE_PRIVATE)
    YouTubeHost.setTabEnabled(navigation.getBoolean("show_tab", true))
    YouTubeHost.saveTabEnabled = { navigation.edit().putBoolean("show_tab", it).apply() }
    YouTubeHost.playerPanel = { videoId, onDismiss ->
        YouTubePlayerPanel(videoId, onDismiss)
    }
    YouTubeHost.sponsorSegments = { videoId ->
        YouTubeSponsorBlock.segments(this, videoId)
    }
    YouTubeHost.sponsorNotice = { YouTubeSettings.sponsorNotice(this) }
    YouTubeHost.sponsorAutoSkip = {
        !YouTubeSettings.sponsorAsk(this)
    }
    YouTubeHost.playerOverlay = { videoId, position, duration, ended, playNext ->
        YouTubePlayerOverlay(videoId, position, duration, ended, playNext)
    }
    YouTubeHost.settingsContent = { YouTubeSettingsContent() }
    YouTubeHost.recordProgress = { id, position, duration ->
        YouTubeProgress.record(this, id, position, duration)
    }
    YouTubeHost.playerControls = { videoId, openPanel ->
        rememberYouTubePlayerAction(videoId, openPanel)
    }
    YouTubeHost.screen = { modifier, onPlay ->
        YouTubeScreen(modifier, onPlay)
    }
    installYouTubeContinuation(this)
    // OneTube's seek previews come from YouTube's own sprite sheets, not a second decoder.
    SeekPreviewExtraSource.forVideo = { videoId ->
        YouTubeStoryboards.getOrFetch(videoId)?.let { storyboard ->
            openYouTubeStoryboardFrameSource(
                this,
                storyboard,
                videoId,
            )
        }
    }
    // The YouTube account linked to the active Zuvio profile travels in its synced settings.
    YouTubeAccountLinkHost.export = {
        YouTubeAccountLink.exportRaw(this).orEmpty()
    }
    YouTubeAccountLinkHost.apply = { raw ->
        if (raw.isBlank()) YouTubeAccountLink.clear(this) else YouTubeAccountLink.applyRaw(this, raw)
    }
    YouTubeAccountLinkHost.clear = {
        YouTubeAccountLink.clearAll(this)
        YouTubeProgress.clearAll(this)
        YouTubeContinueWatchingRepository.refresh(this)
    }
}
