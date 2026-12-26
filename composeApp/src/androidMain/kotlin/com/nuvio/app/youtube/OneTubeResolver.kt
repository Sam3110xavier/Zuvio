package com.nuvio.app.youtube

import android.content.Context
import android.util.Log
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Feed, resume, recovery and party guests all resolve on the playing device. */
internal class OneTubeResolver(context: Context) {
    private val service by lazy {
        GlobalPreferences.instance(context.applicationContext)
        YouTubeServiceManager.instance()
    }

    private companion object {
        const val TAG = "OneTubeResolver"
        const val MAX_CLIENT_SWITCHES = 8
        /** A single format lookup that takes longer than this is treated as stuck. */
        const val LOOKUP_TIMEOUT_MS = 30_000L
        /** Total time a video may spend switching clients before the user gets an error. */
        const val LOOKUP_BUDGET_MS = 75_000L
        const val LOOKUP_TIMEOUT_MESSAGE = "YouTube took too long to find this video. Try again."
    }

    fun resolveBlocking(videoId: String, title: String, poster: String?, refresh: Boolean = false): YtPlayable {
        require(videoId.matches(Regex("[A-Za-z0-9_-]{11}")))
        if (refresh) YouTubeServiceManager.invalidatePlaybackInfo()
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val deadline = startedAt + LOOKUP_BUDGET_MS
        fun since() = android.os.SystemClock.elapsedRealtime() - startedAt
        fun remainingMs() = (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        // The engine's blocking call has no timeout of its own. A stuck client used to leave the
        // spinner up for minutes; give each lookup a limit and keep the whole switch loop bounded.
        fun nextInfo(): MediaItemFormatInfo {
            val remaining = remainingMs()
            if (remaining <= 0L) error(LOOKUP_TIMEOUT_MESSAGE)
            return service.mediaItemService.getFormatInfoObserve(videoId)
                .timeout(minOf(LOOKUP_TIMEOUT_MS, remaining), TimeUnit.MILLISECONDS)
                .blockingFirst()
        }
        var info = try {
            nextInfo()
        } catch (e: Throwable) {
            if (!e.isLookupTimeout()) throw e
            Log.w(TAG, "first lookup $videoId timed out after ${since()}ms; switching client", e)
            if (remainingMs() <= 0L) error(LOOKUP_TIMEOUT_MESSAGE)
            service.switchNextClientNow()
            try {
                nextInfo()
            } catch (e2: Throwable) {
                if (e2.isLookupTimeout()) {
                    Log.w(TAG, "lookup $videoId still timed out after ${since()}ms", e2)
                    error(LOOKUP_TIMEOUT_MESSAGE)
                }
                throw e2
            }
        }
        Log.i(TAG, "first lookup $videoId client=${info.clientInfo?.clientName} at ${since()}ms")
        // YouTube answers some client types with SABR only (no plain stream URLs), which the stock
        // player can't read. Step through the engine's other clients until one returns streams we can play.
        var attempts = 0
        while (!playable(info) && attempts++ < MAX_CLIENT_SWITCHES) {
            Log.i(TAG, "client ${info.clientInfo?.clientName} gave no plain streams " +
                "(sabr=${info.containsSabrFormats()} unplayable=${info.isUnplayable}); switching")
            service.switchNextClientNow()
            info = try {
                nextInfo()
            } catch (e: Throwable) {
                if (e.isLookupTimeout()) {
                    Log.w(TAG, "lookup $videoId timed out after ${since()}ms", e)
                    error(LOOKUP_TIMEOUT_MESSAGE)
                }
                throw e
            }
            Log.i(TAG, "lookup with client=${info.clientInfo?.clientName} at ${since()}ms")
        }
        if (info.isUnplayable) error(friendlyReason(info.playabilityReason))
        // Seek previews use YouTube's sprite sheets, so they need no second decoder. Some clients
        // omit storyboards from their answer; those are fetched in the background instead.
        if (info.isLive) {
            YouTubeStoryboards.clear(videoId)
        } else {
            val direct = runCatching { info.createStoryboard() }.getOrNull()
            YouTubeStoryboards.put(videoId, direct)
            if (direct == null) YouTubeStoryboards.ensure(videoId)
        }
        Log.i(TAG, "formats video=$videoId dash=${info.containsDashFormats()} " +
            "sabr=${info.containsSabrFormats()} hls=${info.containsHlsUrl()} " +
            "adaptive=${info.adaptiveFormats?.size} live=${info.isLive} client=${info.clientInfo?.clientName}")
        // Live streams come as HLS. Everything else is separate video and audio streams, which we
        // describe in a DASH manifest so the player can offer every quality. A single combined
        // stream (one low quality) is the last resort.
        val url = info.hlsManifestUrl?.takeIf { info.isLive && it.isNotBlank() }
            ?: dashUrl(videoId, info)
            ?: info.hlsManifestUrl?.takeIf { it.isNotBlank() }
            ?: info.dashManifestUrl?.takeIf { it.isNotBlank() }
            ?: info.urlFormats?.filter { !it.url.isNullOrBlank() }?.maxByOrNull { it.height }?.url
            ?: error("YouTube didn't return a stream for this video. Try again in a moment.")
        // For casting: a Cast device can't open the phone's local manifest, so remember the video's own
        // single stream (picture and sound together, the best of them) to send it instead.
        info.urlFormats?.filter { !it.url.isNullOrBlank() && (it.mimeType ?: "").startsWith("video/mp4") }
            ?.maxByOrNull { it.height }?.url?.let { YouTubeMpdServer.registerCast(url, it) }
        Log.i(TAG, "ready $videoId after ${since()}ms")
        // Stream URLs are tied to the client that asked for them, so the player has to present
        // the same user-agent.
        val headers = info.clientInfo?.userAgent?.takeIf { it.isNotBlank() }
            ?.let { mapOf("User-Agent" to it) }.orEmpty()
        return YtPlayable(url, title, poster, videoId, headers)
    }

    /** RxJava wraps the checked TimeoutException, so walk the cause chain. */
    private fun Throwable.isLookupTimeout(): Boolean {
        var current: Throwable? = this
        while (current != null) {
            if (current is TimeoutException) return true
            current = current.cause
        }
        return false
    }

    /** Turns YouTube's reason for refusing a video into something that says what to do. */
    private fun friendlyReason(reason: String?): String {
        val r = reason.orEmpty().lowercase()
        val signedIn = runCatching { service.signInService.isSigned }.getOrDefault(false)
        return when {
            "age" in r || "confirm your age" in r || "inappropriate" in r ->
                if (signedIn) "This video is age-restricted, and your account can't play it."
                else "This video is age-restricted. Sign in to YouTube to watch it."
            "country" in r || "region" in r || "location" in r -> "This video isn't available in your country."
            "private" in r -> "This video is private."
            "member" in r || "join this channel" in r -> "This video is for channel members only."
            "premiere" in r || "will begin" in r || "live event" in r -> "This video hasn't started yet."
            "copyright" in r -> "This video was removed over a copyright claim."
            "removed" in r || "terminated" in r || "no longer available" in r || "unavailable" in r ->
                "This video has been removed or isn't available."
            "sign in" in r -> "YouTube wants you to sign in to watch this one."
            reason.isNullOrBlank() -> "This video can't be played."
            else -> reason
        }
    }

    private fun playable(info: MediaItemFormatInfo): Boolean =
        !info.isUnplayable && (info.containsDashFormats() ||
            !info.hlsManifestUrl.isNullOrBlank() || !info.dashManifestUrl.isNullOrBlank() ||
            info.urlFormats?.any { !it.url.isNullOrBlank() } == true)

    private fun dashUrl(videoId: String, info: MediaItemFormatInfo): String? {
        if (!info.containsDashFormats()) return null
        val mpd = runCatching { info.createMpdStream()?.use { it.readBytes() } }.getOrNull()
        Log.i(TAG, "mpd bytes=${mpd?.size}")
        return mpd?.takeIf { it.isNotEmpty() }?.let { YouTubeMpdServer.publish(videoId, it) }
    }
}
