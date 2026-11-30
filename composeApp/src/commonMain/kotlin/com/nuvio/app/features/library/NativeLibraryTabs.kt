package com.nuvio.app.features.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.library_status_completed
import nuvio.composeapp.generated.resources.library_status_dropped
import nuvio.composeapp.generated.resources.library_status_on_hold
import nuvio.composeapp.generated.resources.library_status_plan_to_watch
import nuvio.composeapp.generated.resources.library_status_watching
import org.jetbrains.compose.resources.StringResource

enum class NativeLibraryTab(internal val label: StringResource) {
    PLANNED(Res.string.library_status_plan_to_watch),
    WATCHING(Res.string.library_status_watching),
    COMPLETED(Res.string.library_status_completed),
    ON_HOLD(Res.string.library_status_on_hold),
    DROPPED(Res.string.library_status_dropped),
}

data class NativeLibraryViewAll(
    val tab: NativeLibraryTab,
    val type: String?,
    val genre: String?,
    val year: String?,
)

internal fun NativeLibraryStatus.tab(): NativeLibraryTab = when (this) {
    NativeLibraryStatus.PLAN_TO_WATCH -> NativeLibraryTab.PLANNED
    NativeLibraryStatus.ON_HOLD -> NativeLibraryTab.ON_HOLD
    NativeLibraryStatus.DROPPED -> NativeLibraryTab.DROPPED
}

internal fun nativeMoveDestinations(tab: NativeLibraryTab, status: NativeLibraryStatus?): List<NativeLibraryStatus> {
    val current = status ?: NativeLibraryStatus.PLAN_TO_WATCH
    return if (current.tab() == tab) NativeLibraryStatus.entries.filter { it != current } else emptyList()
}

internal fun ContinueWatchingItem.libraryKey(): String = libraryDisplayItemKey(parentMetaType, parentMetaId)

internal fun buildNativeLibrarySections(
    sections: List<LibrarySection>,
    tab: NativeLibraryTab,
    continueWatching: Map<String, ContinueWatchingItem>,
    latestActivity: Map<String, Long> = emptyMap(),
    isWatched: (LibraryItem) -> Boolean,
): List<LibrarySection> {
    fun explicitlyPlanned(item: LibraryItem): Boolean =
        item.nativeStatus == NativeLibraryStatus.PLAN_TO_WATCH &&
            item.savedAtEpochMs > (latestActivity[libraryDisplayItemKey(item)] ?: 0L)

    if (tab == NativeLibraryTab.WATCHING) {
        val savedItems = sections.flatMap(LibrarySection::items).associateBy(::libraryDisplayItemKey)
        return continueWatching.values.mapIndexedNotNull { index, progress ->
            val saved = savedItems[progress.libraryKey()]
            if (saved?.nativeStatus == NativeLibraryStatus.ON_HOLD || saved?.nativeStatus == NativeLibraryStatus.DROPPED) {
                return@mapIndexedNotNull null
            }
            if (saved != null && explicitlyPlanned(saved)) return@mapIndexedNotNull null
            val sortTimestamp = continueWatching.size.toLong() - index
            val item = saved ?: LibraryItem(
                id = progress.parentMetaId,
                type = progress.parentMetaType,
                name = progress.title,
                poster = progress.rawPosterUrl ?: progress.poster,
                banner = progress.rawBackgroundUrl ?: progress.background,
                logo = progress.logo,
                savedAtEpochMs = sortTimestamp,
            )
            if (isWatched(item)) null else item.copy(savedAtEpochMs = sortTimestamp)
        }.groupBy(LibraryItem::type).map { (type, items) ->
            LibrarySection(type, type.toLibraryDisplayTitle(), items)
        }
    }

    return sections.mapNotNull { section ->
        val items = section.items.filter { item ->
            // Completion is derived from synced watch history and takes precedence
            // over manual placement. Keep the manual status for marking unwatched.
            if (isWatched(item)) {
                tab == NativeLibraryTab.COMPLETED
            } else {
                val explicitTab = item.nativeStatus?.tab()
                when (tab) {
                    NativeLibraryTab.PLANNED ->
                        (explicitTab == null || explicitTab == tab) &&
                            (explicitlyPlanned(item) || libraryDisplayItemKey(item) !in continueWatching)
                    NativeLibraryTab.COMPLETED -> false
                    else -> explicitTab == tab
                }
            }
        }
        section.copy(items = items).takeIf { items.isNotEmpty() }
    }
}


@Composable
internal fun rememberNativeLibraryActivity(
    tab: NativeLibraryTab?,
    items: List<LibraryItem>,
    watched: List<WatchedItem>,
): Map<String, Long> {
    if ((tab != NativeLibraryTab.PLANNED && tab != NativeLibraryTab.WATCHING) ||
        items.none { it.nativeStatus == NativeLibraryStatus.PLAN_TO_WATCH }
    ) return emptyMap()

    val progress by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    return remember(progress.entries, watched) {
        buildMap<String, Long> {
            fun record(type: String, id: String, time: Long) {
                val key = libraryDisplayItemKey(type, id)
                put(key, maxOf(get(key) ?: 0L, time))
            }
            progress.entries.forEach { record(it.parentMetaType, it.parentMetaId, it.lastUpdatedEpochMs) }
            watched.forEach { record(it.type, it.id, it.markedAtEpochMs) }
        }
    }
}
