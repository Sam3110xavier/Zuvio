package com.nuvio.app.youtube

import com.nuvio.app.features.party.PartyMedia
import com.nuvio.app.features.party.PartyPlayback
import com.nuvio.app.features.party.PartySync
import com.nuvio.app.features.party.oneTubeVideoId
import com.nuvio.app.features.player.shouldRefreshOneTubeLink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OneTubePartyTest {
    private val id = "abc_123-XYZ"
    private val media = PartyMedia("youtube", "youtube:$id", "youtube", id)

    @Test
    fun guestAcceptsOnlyMatchingOneTubeIdentifiers() {
        assertEquals(id, media.oneTubeVideoId())
        assertEquals(id, media.copy(videoId = null).oneTubeVideoId())
        assertNull(media.copy(videoId = "different01").oneTubeVideoId())
        assertNull(media.copy(metaType = "movie").oneTubeVideoId())
        assertNull(media.copy(videoId = null, metaId = "youtube:http://127.0.0.1").oneTubeVideoId())
    }

    @Test
    fun guestAccountsForLookupLatencyOnlyWhilePlaying() {
        val state = PartyPlayback(1, paused = false, positionMs = 49_000L, at = 1_000L, mediaKey = media.key)
        assertEquals(54_000L, PartySync.expectedPositionMs(state, 6_000L))
        assertEquals(49_000L, PartySync.expectedPositionMs(state.copy(paused = true), 6_000L))
    }

    @Test
    fun retryOnlyRejectedLinksAndStopAfterTwoAttempts() {
        val message = "HTTP 403 Forbidden [ERROR_CODE_IO_BAD_HTTP_STATUS]"
        assertTrue(shouldRefreshOneTubeLink(message, 0))
        assertTrue(shouldRefreshOneTubeLink("HTTP 410 Gone", 1))
        assertFalse(shouldRefreshOneTubeLink(message, 2))
        assertFalse(shouldRefreshOneTubeLink("Decoder failure", 0))
    }

    @Test
    fun refreshProducesANewPlaybackKeyAndKeepsTheOldManifestReadable() {
        val first = "<MPD><Period/></MPD>".toByteArray()
        val second = "<MPD><Period id=\"next\"/></MPD>".toByteArray()
        val original = YouTubeMpdServer.publish(id, first)
        val replacement = YouTubeMpdServer.publish(id, second)
        assertNotEquals(original, replacement)
        assertEquals(String(first), YouTubeMpdServer.castManifest(original)?.decodeToString())
        assertEquals(String(second), YouTubeMpdServer.castManifest(replacement)?.decodeToString())
    }
}
