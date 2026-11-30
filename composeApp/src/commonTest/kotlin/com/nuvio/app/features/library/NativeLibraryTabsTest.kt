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
            title("held", NativeLibraryStatus.ON_HOLD),
            title("dropped", NativeLibraryStatus.DROPPED),
        )
        val continuing = listOf("unsaved", "watching", "held", "dropped")
            .map(::progress)
            .associateBy(ContinueWatchingItem::libraryKey)

        fun ids(tab: NativeLibraryTab): List<String> =
            buildNativeLibrarySections(
                sections = listOf(LibrarySection("movie", "Movies", savedTitles)),
                tab = tab,
                continueWatching = continuing,
                isWatched = { it.id == "watched" || it.id == "held" },
            ).flatMap { section -> section.items.map(LibraryItem::id) }

        assertEquals(listOf("planned"), ids(NativeLibraryTab.PLANNED))
        assertEquals(listOf("unsaved", "watching"), ids(NativeLibraryTab.WATCHING))
        assertEquals(listOf("watched"), ids(NativeLibraryTab.COMPLETED))
        assertEquals(listOf("held"), ids(NativeLibraryTab.ON_HOLD))
        assertEquals(listOf("dropped"), ids(NativeLibraryTab.DROPPED))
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
