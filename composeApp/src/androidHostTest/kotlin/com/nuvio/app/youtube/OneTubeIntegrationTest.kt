package com.nuvio.app.youtube

import com.nuvio.app.AppScreenTab
import com.nuvio.app.features.player.skip.SkipInterval
import com.nuvio.app.features.player.skip.internalSkipAction
import com.nuvio.app.features.youtube.YouTubePlayRequest
import com.nuvio.app.toAppScreenTab
import com.nuvio.app.toNativeNavigationTab
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OneTubeIntegrationTest {
    @Test
    fun launchPreservesClientAndResumePositionAndUsesAnIsolatedId() {
        val request = YouTubePlayRequest(
            url = "http://127.0.0.1:1234/yt/abc.mpd",
            title = "Example",
            poster = null,
            videoId = "abc",
            startPositionMs = 12_000,
            headers = mapOf("User-Agent" to "Test client"),
        )
        val launch = request.playerLaunch(2)
        assertEquals(2, launch.profileId)
        assertEquals("youtube:abc", launch.parentMetaId)
        assertEquals("abc", launch.videoId)
        assertEquals("youtube", launch.contentType)
        assertEquals(request.headers, launch.sourceHeaders)
        assertEquals(12_000L, launch.initialPositionMs)
        assertEquals(0L, request.copy(startPositionMs = -5).playerLaunch(2).initialPositionMs)
    }

    @Test
    fun tabRoundTripsWithoutChangingAnyOtherTab() {
        for (tab in AppScreenTab.entries) assertEquals(tab, tab.toNativeNavigationTab().toAppScreenTab())
    }

    @Test
    fun shortVideoAllowsSponsorBlockButKeepsPlaceholderGuardForEpisodes() {
        val sponsor = SkipInterval(2.0, 7.5, "sponsorblock:sponsor", "sponsorblock")
        val intro = SkipInterval(2.0, 7.5, "intro", "episodes")
        assertEquals(7_500L, sponsor.internalSkipAction(listOf(sponsor), 30_000)?.targetMs)
        assertNull(intro.internalSkipAction(listOf(intro), 30_000))
        assertNull(sponsor.copy(endTime = Double.NaN).internalSkipAction(emptyList(), 30_000))
    }
}
