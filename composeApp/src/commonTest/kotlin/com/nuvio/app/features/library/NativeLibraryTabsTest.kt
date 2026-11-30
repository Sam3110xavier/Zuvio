package com.nuvio.app.features.library

import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import kotlin.test.Test
import kotlin.test.assertEquals

class NativeLibraryTabsTest {
    @Test
    fun `saved titles use watched progress and explicit statuses while Watching includes unsaved titles`() {
        val savedTitles = listOf(
            title("planned"),
            title("watching"),
            title("watched"),
            title("watched-planned", NativeLibraryStatus.PLAN_TO_WATCH),
            title("held", NativeLibraryStatus.ON_HOLD),
            title("dropped", NativeLibraryStatus.DROPPED),
        )
        val continuing = listOf("unsaved", "watching", "held", "dropped", "watched", "watched-planned", "watched-unsaved")
            .map(::progress)
            .associateBy(ContinueWatchingItem::libraryKey)

        fun ids(tab: NativeLibraryTab): List<String> =
            buildNativeLibrarySections(
                sections = listOf(LibrarySection("movie", "Movies", savedTitles)),
                tab = tab,
                continueWatching = continuing,
                isWatched = { it.id.startsWith("watched") || it.id == "held" },
            ).flatMap { section -> section.items.map(LibraryItem::id) }

        assertEquals(listOf("planned"), ids(NativeLibraryTab.PLANNED))
        assertEquals(listOf("unsaved", "watching"), ids(NativeLibraryTab.WATCHING))
        assertEquals(listOf("watched", "watched-planned"), ids(NativeLibraryTab.COMPLETED))
        assertEquals(listOf("held"), ids(NativeLibraryTab.ON_HOLD))
        assertEquals(listOf("dropped"), ids(NativeLibraryTab.DROPPED))
    }

    @Test
    fun `each manual status offers only the other two destinations`() {
        for (status in NativeLibraryStatus.entries) {
            assertEquals(NativeLibraryStatus.entries - status, nativeMoveDestinations(status.tab(), status))
        }
        assertEquals(
            listOf(NativeLibraryStatus.ON_HOLD, NativeLibraryStatus.DROPPED),
            nativeMoveDestinations(NativeLibraryTab.PLANNED, null),
        )
        assertEquals(emptyList(), nativeMoveDestinations(NativeLibraryTab.COMPLETED, null))
    }

    @Test
    fun `moving back to planned supersedes older playback until playback resumes`() {
        val saved = title("rewatch", NativeLibraryStatus.PLAN_TO_WATCH).copy(savedAtEpochMs = 10L)
        val progress = progress(saved.id)
        fun visible(tab: NativeLibraryTab, lastPlayed: Long): Boolean = buildNativeLibrarySections(
            sections = listOf(LibrarySection("movie", "Movies", listOf(saved))),
            tab = tab,
            continueWatching = mapOf(progress.libraryKey() to progress),
            latestActivity = mapOf(progress.libraryKey() to lastPlayed),
            isWatched = { false },
        ).isNotEmpty()

        assertEquals(true, visible(NativeLibraryTab.PLANNED, 9L))
        assertEquals(false, visible(NativeLibraryTab.WATCHING, 9L))
        assertEquals(false, visible(NativeLibraryTab.PLANNED, 11L))
        assertEquals(true, visible(NativeLibraryTab.WATCHING, 11L))
    }

    private fun title(id: String, status: NativeLibraryStatus? = null) =
        LibraryItem(id = id, type = "movie", name = id, savedAtEpochMs = 1L, nativeStatus = status)

    private fun progress(id: String) = ContinueWatchingItem(
        parentMetaId = id,
        parentMetaType = "movie",
        videoId = id,
        title = id,
        subtitle = "",
        imageUrl = null,
        resumePositionMs = 20L,
        durationMs = 100L,
        progressFraction = 0.2f,
    )
}
