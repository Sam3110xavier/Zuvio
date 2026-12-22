package com.nuvio.app.youtube

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.yt_tab_channels
import nuvio.composeapp.generated.resources.yt_tab_gaming
import nuvio.composeapp.generated.resources.yt_tab_history
import nuvio.composeapp.generated.resources.yt_tab_home
import nuvio.composeapp.generated.resources.yt_tab_live
import nuvio.composeapp.generated.resources.yt_tab_music
import nuvio.composeapp.generated.resources.yt_tab_news
import nuvio.composeapp.generated.resources.yt_tab_playlists
import nuvio.composeapp.generated.resources.yt_tab_shorts
import nuvio.composeapp.generated.resources.yt_tab_sports
import nuvio.composeapp.generated.resources.yt_tab_subscriptions
import org.jetbrains.compose.resources.StringResource

enum class YtKind { VIDEO, CHANNEL, PLAYLIST }

/** One card. Kept separate from MediaServiceCore's types so the UI never touches them. */
data class YtItem(
    val kind: YtKind,
    val videoId: String?,
    val title: String,
    val author: String?,
    val thumbnail: String?,
    val avatar: String?,
    val details: String?,
    val badge: String?,
    val isLive: Boolean,
    /** A Short: rendered as a tall 9:16 card instead of a 16:9 one. */
    val isShorts: Boolean = false,
    val channelId: String?,
    /** How much YouTube says you've watched (0-100), from your account. */
    val percentWatched: Int,
    internal val source: MediaItem
)

internal val YtItem.channelPreviewKey: String
    get() = channelId?.takeIf { it.isNotBlank() }
        ?: source.reloadPageKey?.takeIf { it.isNotBlank() }
        ?: title

internal val YtItem.libraryPlaylistId: String?
    get() = if (kind == YtKind.PLAYLIST) {
        (source.playlistId?.takeIf { it.isNotBlank() } ?: channelId?.takeIf { it.startsWith("VL") })
            ?.removePrefix("VL")
    } else null

data class YtRow(
    val title: String,
    val items: List<YtItem>,
    /** Where this row's next page comes from, so scrolling to its end can load more. */
    internal val group: MediaGroup? = null,
    val canLoadMore: Boolean = false,
)

/** The feeds along the top. Grid feeds are one long list; the others are rows of videos. */
enum class YtTab(
    val title: String,
    val titleRes: StringResource,
    val needsSignIn: Boolean = false,
    val grid: Boolean = false,
) {
    // No Trending: YouTube retired that page, and its requests are now refused.
    HOME("Home", Res.string.yt_tab_home),
    SUBSCRIPTIONS("Subscriptions", Res.string.yt_tab_subscriptions, needsSignIn = true, grid = true),
    HISTORY("History", Res.string.yt_tab_history, needsSignIn = true, grid = true),
    PLAYLISTS("Playlists", Res.string.yt_tab_playlists, needsSignIn = true, grid = true),
    LIVE("Live", Res.string.yt_tab_live),
    MUSIC("Music", Res.string.yt_tab_music),
    GAMING("Gaming", Res.string.yt_tab_gaming),
    NEWS("News", Res.string.yt_tab_news),
    SPORTS("Sports", Res.string.yt_tab_sports),
    SHORTS("Shorts", Res.string.yt_tab_shorts, grid = true),
    CHANNELS("Channels", Res.string.yt_tab_channels, needsSignIn = true, grid = true)
}

data class YtChannel(
    val id: String?,
    val name: String,
    val image: String? = null,
    val banner: String? = null,
    val subscribers: String? = null,
    val subscribed: Boolean? = null,
    val sorts: List<MediaGroup> = emptyList(),
    val section: String? = null,
)

data class YtUiState(
    val channel: YtChannel? = null,
    val query: String? = null,
    val options: Int = 0,
    val creators: List<YtItem> = emptyList(),
    val tab: YtTab = YtTab.HOME,
    val signedIn: Boolean = false,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val rows: List<YtRow> = emptyList(),
    val grid: List<YtItem> = emptyList(),
    val canLoadMore: Boolean = false,
    /** Set while looking at a channel, playlist or search opened from a feed; Back returns to the feed. */
    val subTitle: String? = null
) {
    val isEmpty get() = rows.isEmpty() && grid.isEmpty()
}

/** What the player needs to start a video. */
data class YtPlayable(
    val url: String,
    val title: String,
    val poster: String?,
    val videoId: String,
    val headers: Map<String, String> = emptyMap(),
    /** Where to start, in milliseconds. */
    val startPositionMs: Long = 0L,
    /** When this was looked up. YouTube's stream links stop working after a few hours. */
    val lookedUpAt: Long = android.os.SystemClock.elapsedRealtime()
) {
    /** Still safe to play from, without asking YouTube again. */
    val isFresh: Boolean get() = android.os.SystemClock.elapsedRealtime() - lookedUpAt < 20 * 60 * 1000L
}

/**
 * The YouTube section's data. Everything here is shown only inside the YouTube page; nothing is
 * handed to Home, Continue Watching or the library.
 */
class YouTubeViewModel (private val context: Context) : ViewModel() {
    override fun onCleared() {
        if (YouTubeSession.feed === this) YouTubeSession.feed = null
    }

    private companion object {
        const val TAG = "YouTubeVM"
        const val PREFETCH_DELAY_MS = 250L
        const val MAX_CACHED = 24
        /** Stops endless scrolling from growing a feed without limit; plenty to browse. */
        const val MAX_ROW_ITEMS = 300
        const val MAX_GRID_ITEMS = 800
        /** How much of a video counts as watched for hiding it. */
        const val WATCHED_PERCENT = 90
    }

    internal val avatars = androidx.compose.runtime.mutableStateMapOf<String, String>()

    private val _state = MutableStateFlow(YtUiState())
    val state: StateFlow<YtUiState> = _state.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val service by lazy {
        // MediaServiceCore reads its prefs through this singleton, so it must exist first.
        GlobalPreferences.instance(context)
        YouTubeServiceManager.instance()
    }
    private val content: ContentService get() = service.contentService

    /** The page being shown: pages opened from it go on top, and Back takes them off. */
    private class Page(var state: YtUiState, val group: MediaGroup?, val channelBlockOn: Boolean, val filtersOn: Boolean)
    private val backStack = ArrayDeque<Page>()
    private var currentGroup: MediaGroup? = null
    private var loadJob: Job? = null

    val canGoBack: Boolean get() = backStack.isNotEmpty()



    // ---- feeds ----

    fun selectTab(tab: YtTab) {
        cancelActivation()
        YouTubeContentRegion.apply(context)
        backStack.clear()
        previewJob?.cancel()
        previews.clear()
        _preview.value = ChannelPreview()
        filtersOn = tab != YtTab.HISTORY && tab != YtTab.SHORTS
        channelBlockOn = true
        YouTubeSettings.setLastTab(context, tab)
        _state.update { YtUiState(tab = tab, signedIn = it.signedIn, loading = true) }
        val rowsSource: (() -> io.reactivex.Observable<List<MediaGroup>>)? = when (tab) {
            YtTab.HOME -> { { content.homeObserve } }
            YtTab.LIVE -> { { content.liveObserve } }
            YtTab.MUSIC -> { { content.musicObserve } }
            YtTab.GAMING -> { { content.gamingObserve } }
            YtTab.NEWS -> { { content.newsObserve } }
            YtTab.SPORTS -> { { content.sportsObserve } }
            else -> null
        }
        if (rowsSource != null) {
            loadRows(tab.title, rowsSource)
            return
        }
        load(tab.title, checkAccount = true) {
            val signed = _state.value.signedIn
            if (tab.needsSignIn && !signed) return@load Feed.Nothing
            withRetry {
            when (tab) {
                YtTab.HOME -> rows(content.homeObserve.blockingFirst())
                YtTab.LIVE -> rows(content.liveObserve.blockingFirst())
                YtTab.MUSIC -> rows(content.musicObserve.blockingFirst())
                YtTab.GAMING -> rows(content.gamingObserve.blockingFirst())
                YtTab.NEWS -> rows(content.newsObserve.blockingFirst())
                YtTab.SPORTS -> rows(content.sportsObserve.blockingFirst())
                YtTab.SUBSCRIPTIONS -> grid(content.subscriptionsObserve.blockingFirst())
                YtTab.SHORTS -> grid(content.shortsObserve.blockingFirst())
                YtTab.CHANNELS -> grid(content.subscribedChannelsObserve.blockingFirst())
                YtTab.HISTORY -> grid(content.historyObserve.blockingFirst())
                YtTab.PLAYLISTS -> grid(content.playlistsObserve.blockingFirst())
            }
            }
        }
    }

    fun search(query: String, options: Int = 0, replace: Boolean = false) {
        if (query.isBlank()) return
        beginPage(query.trim(), replace = replace)
        _state.update { it.copy(query = query.trim(), options = options) }
        if (options != 0) {
            loadRows(query) { content.getSearchObserve(query.trim(), options) }
            return
        }
        loadRows(query) {
            io.reactivex.Observable.fromCallable {
                val mixed = content.getSearchObserve(query).blockingFirst()
                val hasChannel = mixed.any { group ->
                    group.mediaItems.orEmpty().any { it.type == MediaItem.TYPE_CHANNEL }
                }
                if (hasChannel) {
                    mixed
                } else {
                    // YouTube's default search answer often contains only videos. Ask for the
                    // channel filter as well so an unsubscribed channel still gets a card.
                    val channels = runCatching {
                        content.getSearchObserve(query, SearchOptions.TYPE_CHANNEL).blockingFirst()
                    }.getOrDefault(emptyList())
                    channels + mixed
                }
            }
        }
    }

    private fun beginPage(title: String, channel: YtChannel? = null, replace: Boolean = false) {
        cancelActivation()
        loadJob?.cancel()
        val old = _state.value
        if (!replace && (!old.loading || old.subTitle == null)) {
            backStack.addLast(Page(old.copy(loadingMore = false), currentGroup, channelBlockOn, filtersOn))
        }
        filtersOn = true
        channelBlockOn = channel == null
        _state.value = YtUiState(tab = old.tab, signedIn = old.signedIn, subTitle = title, channel = channel)
    }

    fun open(item: YtItem) {
        if (item.kind == YtKind.CHANNEL) {
            val id = item.channelId
            beginPage(item.title, YtChannel(id, item.title, item.thumbnail,
                item.source.backgroundImageUrl?.takeUnless { it == item.thumbnail },
                subscribed = true.takeIf { _state.value.subTitle == null && _state.value.tab in setOf(YtTab.CHANNELS, YtTab.SUBSCRIPTIONS) }))
            if (id != null || item.source.reloadPageKey == null) {
                loadRows(item.title) { content.getChannelObserve(item.source) }
                return
            }
        } else beginPage(item.title)
        val playlistId = item.libraryPlaylistId
        load(item.title) {
            if (playlistId != null && item.source.reloadPageKey.isNullOrBlank()) {
                grid(content.getPlaylist(playlistId))
            } else {
                grid(content.getGroupObserve(item.source).blockingFirst())
            }
        }
    }

    data class Creator(val id: String, val name: String, val avatar: String?)
    private val videoCreators = android.util.LruCache<String, Creator>(160)
    private val creatorRequests = kotlinx.coroutines.sync.Semaphore(3)

    suspend fun creatorFor(item: YtItem): Creator? {
        val id = item.channelId?.takeIf { it.isNotBlank() }
        val image = item.avatar ?: id?.let { avatars[it] }
        if (id != null && image != null) return Creator(id, item.author.orEmpty(), image)
        val video = item.videoId ?: return null
        videoCreators.get(video)?.let { return it }
        creatorRequests.acquire()
        try {
            videoCreators.get(video)?.let { return it }
            val creator = withContext(Dispatchers.IO) {
                runCatching {
                    val meta = service.mediaItemService.getMetadataObserve(video).blockingFirst()
                    meta.channelId?.takeIf { it.isNotBlank() }?.let {
                        Creator(it, meta.author ?: item.author.orEmpty(), meta.authorImageUrl)
                    }
                }.getOrNull()
            } ?: return null
            videoCreators.put(video, creator)
            creator.avatar?.let { avatars[creator.id] = it }
            return creator
        } finally {
            creatorRequests.release()
        }
    }

    fun openCreator(item: YtItem) {
        cancelActivation()
        val cached = item.videoId?.let { videoCreators.get(it) }
        val id = cached?.id ?: item.channelId
        if (!id.isNullOrBlank()) {
            openChannel(id, cached?.name ?: item.author.orEmpty())
            return
        }
        activation = viewModelScope.launch {
            val creator = creatorFor(item)
            if (creator == null) _error.value = "Could not load this channel. Try again."
            else openChannel(creator.id, creator.name)
        }
    }

    fun openChannel(channelId: String, name: String) {
        beginPage(name, YtChannel(channelId, name, image = avatars[channelId]))
        loadRows(name) { content.getChannelObserve(channelId) }
    }

    fun channelSection(channel: YtChannel, query: String? = null, sort: MediaGroup? = null) {
        val id = channel.id ?: return
        beginPage(channel.name, channel.copy(section = query ?: sort?.title), replace = channel.section != null)
        load(channel.name) {
            grid(if (sort != null) content.continueGroupObserve(sort).blockingFirst()
                else content.getChannelSearchObserve(id, query.orEmpty()).blockingFirst())
        }
    }

    // Called on IO only when neither video metadata nor the subscription list already supplied the answer.
    private fun subscriptionStatus(id: String, request: Job): Boolean? {
        var group = content.subscribedChannelsObserve.blockingFirst()
        val seen = mutableSetOf<String>()
        while (true) {
            request.ensureActive()
            if (group.mediaItems.orEmpty().any { it.channelId == id }) return true
            val next = group.nextPageKey?.takeIf { it.isNotBlank() } ?: return false
            if (!seen.add(next)) return null
            group = content.continueGroupObserve(group).blockingFirst()
        }
    }

    suspend fun channelDetails(channel: YtChannel, video: YtItem?) {
        val id = channel.id ?: video?.channelId ?: return
        if (channel.section != null) return
        val signedIn = _state.value.signedIn
        val knownStatus = channel.subscribed ?: true.takeIf { id in knownSubscriptions }
        val details = withContext(Dispatchers.IO) {
            val sorts = runCatching { content.getChannelSortingOptionsObserve(id).blockingFirst() }
                .getOrNull().orEmpty().filterNotNull().filter { !it.title.isNullOrBlank() && it.nextPageKey != null }
            val meta = video?.videoId?.let { key ->
                runCatching { service.mediaItemService.getMetadataObserve(key).blockingFirst() }.getOrNull()
            }?.takeIf { it.channelId == id }
            val request = coroutineContext[Job]!!
            val subscribed = meta?.isSubscribed ?: knownStatus ?: if (signedIn) {
                runCatching { subscriptionStatus(id, request) }.getOrNull()
            } else null
            channel.copy(id = id, image = meta?.authorImageUrl ?: channel.image, subscribers = meta?.subscriberCount,
                subscribed = subscribed, sorts = sorts)
        }
        details.image?.let { avatars[id] = it }
        _state.update { current ->
            val shown = current.channel
            when {
                shown === channel -> current.copy(channel = details)
                shown != null && shown.id == id && shown.section == channel.section ->
                    current.copy(channel = details.copy(subscribed = shown.subscribed ?: details.subscribed))
                else -> current
            }
        }
    }

    suspend fun toggleChannel(channel: YtChannel) {
        val id = channel.id ?: return
        val subscribed = channel.subscribed == true
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val media = service.mediaItemService
                (if (subscribed) media.unsubscribeObserve(id) else media.subscribeObserve(id)).ignoreElements().blockingAwait()
            }
        }
        if (result.isFailure) {
            _error.value = "Could not update subscription"
            return
        }
        if (subscribed) knownSubscriptions.remove(id) else knownSubscriptions.add(id)
        fun YtUiState.updated(): YtUiState {
            val current = this.channel ?: return this
            return if (current.id == id) copy(channel = current.copy(subscribed = !subscribed)) else this
        }
        _state.update { it.updated() }
        backStack.forEach { it.state = it.state.updated() }
    }

    fun libraryPlaylist(id: String, title: String) {
        beginPage(title)
        filtersOn = false
        load(title) { grid(content.getPlaylist(id)) }
    }

    fun watchLater(id: String) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching { service.mediaItemService.addToPlaylistObserve("WL", id).ignoreElements().blockingAwait() }
            }
            android.widget.Toast.makeText(context, if (saved.isSuccess) "Saved to Watch Later" else "Could not save video",
                android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun queueNext(item: YtItem) {
        val id = item.videoId ?: return
        if (pendingQueue.none { it.videoId == id }) pendingQueue.addLast(item)
        upNextFor = null
        nextJob?.cancel()
        _upNext.value = null
        android.widget.Toast.makeText(context, "Added to queue", android.widget.Toast.LENGTH_SHORT).show()
    }

    private val pendingQueue = ArrayDeque<YtItem>()

    fun accountChanged() {
        avatars.clear()
        creatorsLoaded = false
        knownSubscriptions.clear()
        pendingQueue.clear()
        queue = emptyList()
        nextJob?.cancel()
        upNextFor = null
        _upNext.value = null
        selectTab(_state.value.tab)
    }

    fun clearProgress(id: String) {
        YouTubeProgress.clear(context, id)
        _state.update { it.copy(grid = it.grid.filterNot { video -> video.videoId == id }) }
    }

    /** Takes the top page off. Returns false when there's nothing to go back to. */
    fun back(): Boolean {
        cancelActivation()
        val page = backStack.removeLastOrNull() ?: return false
        loadJob?.cancel()
        if (page.state.loading && page.state.isEmpty) {
            selectTab(page.state.tab)
            return true
        }
        filtersOn = page.filtersOn
        currentGroup = page.group
        channelBlockOn = page.channelBlockOn
        _state.value = page.state.copy(loading = false)
        return true
    }

    private val rowsLoading: MutableSet<MediaGroup> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private data class Continuation(val group: MediaGroup, val items: List<YtItem>, val hasMore: Boolean)

    private suspend fun nextVisiblePage(
        start: MediaGroup,
        existing: List<YtItem>,
        stillVisible: () -> Boolean = { true },
    ): Continuation {
        var cursor = start
        val visited = mutableSetOf<String>()
        while (true) {
            val key = cursor.nextPageKey
            if (!stillVisible() || key.isNullOrBlank() || !visited.add(key)) return Continuation(cursor, emptyList(), false)
            val next = withContext(Dispatchers.IO) {
                runCatching { content.continueGroupObserve(cursor).blockingFirst() }.getOrNull()
            } ?: return Continuation(cursor, emptyList(), false)
            val items = toItems(next).newItems(existing)
            val nextKey = next.nextPageKey
            val hasMore = !nextKey.isNullOrBlank() && nextKey !in visited
            if (items.isNotEmpty() || !hasMore) return Continuation(next, items, hasMore)
            cursor = next
        }
    }

    private suspend fun firstVisiblePage(group: MediaGroup): Continuation {
        val items = toItems(group)
        val hasMore = !group.nextPageKey.isNullOrBlank()
        return if (items.isEmpty() && hasMore) nextVisiblePage(group, emptyList())
            else Continuation(group, items, hasMore)
    }

    /** Loads the next page of row [index], when you're getting near its end. */
    fun loadMoreRow(index: Int) {
        val row = _state.value.rows.getOrNull(index) ?: return
        val group = row.group ?: return
        if (!row.canLoadMore || !rowsLoading.add(group)) return
        viewModelScope.launch {
            val (next, more, hasMore) = nextVisiblePage(group, row.items) { _state.value.rows.any { it.group === group } }
            _state.update { s ->
                s.copy(rows = s.rows.map { r ->
                    if (r.group === group) r.copy(
                        items = r.items + more,
                        group = next,
                        canLoadMore = hasMore && r.items.size + more.size < MAX_ROW_ITEMS
                    ) else r
                }.filter { it.items.isNotEmpty() || it.canLoadMore })
            }
            rowsLoading.remove(group)
            fetchDeArrow()
        }
    }

    /** The videos of the channel highlighted in the Channels list, shown beside it. */
    data class ChannelPreview(
        val cacheKey: String = "",
        val items: List<YtItem> = emptyList(),
        val loading: Boolean = false,
        val failed: Boolean = false,
        val canLoadMore: Boolean = false,
        internal val group: MediaGroup? = null
    )

    private val _preview = MutableStateFlow(ChannelPreview())
    val preview: StateFlow<ChannelPreview> = _preview.asStateFlow()
    private val previews = object : java.util.LinkedHashMap<String, ChannelPreview>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChannelPreview>?) = size > 24
    }.let { java.util.Collections.synchronizedMap(it) }
    private var previewJob: Job? = null

    /** Shows [channel]'s videos beside the list. Waits a moment, so scrolling past channels doesn't ask for each one. */
    fun previewChannel(channel: YtItem) {
        previewJob?.cancel()
        val key = channel.channelPreviewKey
        previews[key]?.let { _preview.value = it; return }
        _preview.value = ChannelPreview(cacheKey = key, loading = true)
        previewJob = viewModelScope.launch {
            delay(350)
            val group = withContext(Dispatchers.IO) {
                runCatching { content.getGroupObserve(channel.source).blockingFirst() }.getOrNull()
            }
            val page = group?.let { firstVisiblePage(it) }
            val result = ChannelPreview(
                cacheKey = key,
                failed = group == null,
                items = page?.items.orEmpty(),
                canLoadMore = page?.hasMore == true,
                group = page?.group
            )
            if (group != null) previews[key] = result
            _preview.value = result
            fetchDeArrow()
        }
    }

    fun previewMore() {
        val cur = _preview.value
        val group = cur.group ?: return
        if (cur.loading || !cur.canLoadMore) return
        _preview.value = cur.copy(loading = true)
        viewModelScope.launch {
            val (next, more, hasMore) = nextVisiblePage(group, cur.items) { _preview.value.group === group }
            val merged = cur.copy(
                items = cur.items + more,
                loading = false,
                canLoadMore = hasMore && cur.items.size + more.size < MAX_ROW_ITEMS,
                group = next
            )
            if (_preview.value.group === group) {
                previews[cur.cacheKey] = merged
                _preview.value = merged
            }
            fetchDeArrow()
        }
    }

    fun loadMore() {
        val group = currentGroup ?: return
        val s = _state.value
        if (s.loading || s.loadingMore || !s.canLoadMore) return
        _state.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            val (next, more, hasMore) = nextVisiblePage(group, s.grid) { currentGroup === group }
            if (currentGroup !== group || !_state.value.loadingMore) return@launch
            currentGroup = next
            _state.update {
                it.copy(
                    grid = it.grid + more,
                    loadingMore = false,
                    canLoadMore = hasMore && it.grid.size + more.size < MAX_GRID_ITEMS
                )
            }
            fetchDeArrow()
        }
    }

    /**
     * Runs a feed request, trying again if YouTube answers with nothing or an error. Right after a
     * clean install the first answers can be empty until the engine has set up its session, so the
     * first retry also asks it to refresh that.
     */
    private fun toRows(groups: List<MediaGroup>?): List<YtRow> =
        groups.orEmpty().map { YtRow(it.title.orEmpty(), toItems(it), it, it.nextPageKey != null) }.filter { it.items.isNotEmpty() || it.canLoadMore }

    /**
     * Loads a page made of rows. YouTube sends it in batches of rows, and SmartTube keeps taking batches until
     * there are none left; so the first batch shows straight away, and the rest are added underneath as they come.
     */
    private fun loadRows(label: String, source: () -> io.reactivex.Observable<List<MediaGroup>>) {
        refreshHidden()
        loadJob?.cancel()
        currentGroup = null
        loadJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val signed = runCatching { service.signInService.isSigned }.getOrDefault(false)
                    val request = coroutineContext[Job]!!
                    request.ensureActive()
                    _state.update { if (request.isActive) it.copy(signedIn = signed) else it }
                    val tab = _state.value.tab
                    if (_state.value.subTitle == null && tab.needsSignIn && !signed) return@runCatching
                    var got = false
                    var lastError: Throwable? = null
                    for (attempt in 0 until 3) {
                        try {
                            source().blockingForEach { groups ->
                                ensureActive()
                                val batch = toRows(groups)
                                if (batch.isEmpty()) return@blockingForEach
                                val firstEver = !got
                                got = true
                                _state.update { s ->
                                    if (!request.isActive) s else s.copy(loading = false, grid = emptyList(), canLoadMore = false, rows = if (firstEver) batch else s.rows + batch)
                                }
                                if (firstEver) {
                                    // The first lookup after the app starts is slow, so do it while you're still choosing.
                                    batch.firstOrNull()?.items?.firstOrNull { it.kind == YtKind.VIDEO }?.let { lookup(it) }
                                }
                            }
                            lastError = null
                            break
                        } catch (e: Throwable) {
                            ensureActive()
                            lastError = e
                            if (got) break // what's already shown stays
                            if (attempt == 0) runCatching { service.refreshCacheIfNeeded() }
                            if (attempt < 2) Thread.sleep(1500L * (attempt + 1))
                        }
                    }
                    lastError?.let { if (!got) throw it }
                }
            }
            result.onFailure { e ->
                Log.e(TAG, "couldn't load $label", e)
                _state.update {
                    if (e is NoSuchElementException) it.copy(loading = false)
                    else it.copy(loading = false, error = e.message ?: "Couldn't load $label")
                }
            }
            _state.update { it.copy(loading = false) }
            _state.value.rows.forEach { rememberCreators(it.items) }
            fetchDeArrow()
        }
    }

    private fun <T> withRetry(block: () -> T): T {
        var last: Throwable? = null
        for (attempt in 0 until 3) {
            try {
                return block()
            } catch (e: Throwable) {
                last = e
                if (attempt == 0) runCatching { service.refreshCacheIfNeeded() }
                if (attempt < 2) Thread.sleep(1500L * (attempt + 1))
            }
        }
        throw last ?: IllegalStateException("No answer from YouTube")
    }

    private sealed interface Feed {
        data object Nothing : Feed
        class Rows(val rows: List<YtRow>) : Feed
        class Grid(val group: MediaGroup) : Feed
    }

    private fun rows(groups: List<MediaGroup>?): Feed =
        Feed.Rows(groups.orEmpty().map { YtRow(it.title.orEmpty(), toItems(it), it, it.nextPageKey != null) }.filter { it.items.isNotEmpty() || it.canLoadMore })

    private fun grid(group: MediaGroup?): Feed = if (group == null) Feed.Nothing else Feed.Grid(group)

    private fun load(label: String, checkAccount: Boolean = false, fetch: () -> Feed) {
        refreshHidden()
        loadJob?.cancel()
        currentGroup = null
        loadJob = viewModelScope.launch {
            if (checkAccount) {
                val signed = withContext(Dispatchers.IO) { runCatching { service.signInService.isSigned }.getOrDefault(false) }
                _state.update { it.copy(signedIn = signed) }
                if (signed && _state.value.tab == YtTab.SUBSCRIPTIONS) launch {
                    val creators = withContext(Dispatchers.IO) {
                        runCatching { toItems(content.subscribedChannelsByNewContentObserve.blockingFirst()) }.getOrDefault(emptyList())
                    }
                    rememberCreators(creators)
                    _state.update { it.copy(creators = creators) }
                }
            }
            val result = withContext(Dispatchers.IO) { runCatching { fetch() } }
            result.fold(
                onSuccess = { feed ->
                    when (feed) {
                        Feed.Nothing -> _state.update { it.copy(loading = false) }
                        is Feed.Rows -> {
                            _state.update { it.copy(loading = false, rows = feed.rows, grid = emptyList(), canLoadMore = false) }
                            // The first lookup after the app starts is slow (YouTube's player scripts
                            // load then), so do it now, while you're still choosing.
                            feed.rows.firstOrNull()?.items?.firstOrNull { it.kind == YtKind.VIDEO }?.let { lookup(it) }
                        }
                        is Feed.Grid -> {
                            val page = firstVisiblePage(feed.group)
                            currentGroup = page.group
                            rememberCreators(page.items)
                            _state.update {
                                it.copy(
                                    loading = false,
                                    rows = emptyList(),
                                    grid = page.items,
                                    canLoadMore = page.hasMore
                                )
                            }
                        }
                    }
                    fetchDeArrow()
                },
                onFailure = { e ->
                    Log.e(TAG, "couldn't load $label", e)
                    _state.update {
                        // "Nothing came back" is an empty page, not a broken connection.
                        if (e is NoSuchElementException) it.copy(loading = false)
                        else it.copy(loading = false, error = e.message ?: "Couldn't load $label")
                    }
                }
            )
        }
    }

    // ---- DeArrow: community titles and thumbnails ----

    private val deArrow = object : java.util.LinkedHashMap<String, Pair<String?, String?>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String?, String?>>?) = size > 1500
    }.let { java.util.Collections.synchronizedMap(it) }
    private val deArrowAsked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** [item] with its DeArrow title and thumbnail, if they've been looked up and you've left them on. */
    private fun deArrowCached(item: YtItem): YtItem {
        val id = item.videoId ?: return item
        val (title, thumb) = deArrow[id] ?: return item
        return item.copy(
            title = title?.takeIf { it.isNotBlank() && YouTubeSettings.deArrowTitles(context) } ?: item.title,
            thumbnail = thumb?.takeIf { it.isNotBlank() && YouTubeSettings.deArrowThumbnails(context) } ?: item.thumbnail
        )
    }

    /** Looks up DeArrow data for what's on screen, and swaps it in as each answer arrives. */
    private fun fetchDeArrow() {
        if (!YouTubeSettings.deArrowTitles(context) && !YouTubeSettings.deArrowThumbnails(context)) return
        val s = _state.value
        val ids = (s.rows.asSequence().flatMap { it.items.asSequence() } + s.grid.asSequence())
            .mapNotNull { it.videoId }
            .filter { deArrowAsked.add(it) }
            .take(60)
            .toList()
        if (ids.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                service.mediaItemService.getDeArrowDataObserve(ids).blockingForEach { d ->
                    val id = d.videoId ?: return@blockingForEach
                    deArrow[id] = d.title to d.thumbnailUrl
                    _state.update { st ->
                        st.copy(
                            rows = st.rows.map { r -> r.copy(items = r.items.map { if (it.videoId == id) deArrowCached(it) else it }) },
                            grid = st.grid.map { if (it.videoId == id) deArrowCached(it) else it }
                        )
                    }
                }
            }.onFailure { Log.w(TAG, "DeArrow lookup failed", it) }
        }
    }

    /** Feed filters apply everywhere except History, which is meant to show what you've watched. */
    private var filtersOn = true
    /** Hidden channels are left out of feeds, but not out of that channel's own page. */
    private var channelBlockOn = true
    private var hiddenWords: List<String> = emptyList()
    private var hiddenChannelIds: Set<String> = emptySet()

    private fun refreshHidden() {
        hiddenWords = YouTubeSettings.hiddenKeywords(context)
        hiddenChannelIds = YouTubeSettings.hiddenChannels(context).map { it.first }.toSet()
    }

    private fun List<YtItem>.newItems(previous: List<YtItem>): List<YtItem> {
        fun identity(item: YtItem): Pair<YtKind, String>? {
            val id = when (item.kind) {
                YtKind.VIDEO -> item.videoId
                YtKind.PLAYLIST -> item.libraryPlaylistId ?: item.source.reloadPageKey
                YtKind.CHANNEL -> null
            }
            return id?.takeIf { it.isNotBlank() }?.let { item.kind to it }
        }
        val seen = previous.mapNotNullTo(hashSetOf(), ::identity)
        return filter { identity(it)?.let(seen::add) != false }
    }

    private val knownSubscriptions = mutableSetOf<String>()
    private var creatorsLoaded = false

    // Some Home rows omit avatar URLs. Reuse one subscription page instead of fetching each video.
    suspend fun warmCreatorImages() {
        if (creatorsLoaded) return
        val creators = withContext(Dispatchers.IO) {
            runCatching { toItems(content.subscribedChannelsObserve.blockingFirst()) }.getOrNull()
        } ?: return
        rememberCreators(creators)
        creators.mapNotNullTo(knownSubscriptions) { it.channelId }
        creatorsLoaded = true
    }

    private fun rememberCreators(items: List<YtItem>) {
        for (item in items) {
            val id = item.channelId ?: continue
            val url = if (item.kind == YtKind.CHANNEL) item.thumbnail else item.avatar
            if (!url.isNullOrBlank()) avatars[id] = url
        }
    }

    private fun toItems(g: MediaGroup): List<YtItem> =
        g.mediaItems.orEmpty().filter(::allowed)
            .mapNotNull { toItem(it, playlistCard = g.type == MediaGroup.TYPE_USER_PLAYLISTS) }
            .newItems(emptyList())

    /** Whether your filters in Settings let [i] through. Channels and playlists always do. */
    private fun allowed(i: MediaItem): Boolean {
        if (!filtersOn) return true
        if (i.type == MediaItem.TYPE_CHANNEL || i.type == MediaItem.TYPE_PLAYLIST) return true
        if (i.isShorts && YouTubeSettings.hideShorts(context)) return false
        if (i.isUpcoming && YouTubeSettings.hideUpcoming(context)) return false
        if (hiddenWords.isNotEmpty()) {
            val text = "${i.title.orEmpty()} ${i.author.orEmpty()}".lowercase()
            if (hiddenWords.any { it in text }) return false
        }
        if (channelBlockOn && i.channelId != null && i.channelId in hiddenChannelIds) return false
        if (YouTubeSettings.hideWatched(context)) {
            val watched = maxOf(i.percentWatched, YouTubeProgress.localPercent(context, i.videoId))
            if (watched >= WATCHED_PERCENT) return false
        }
        return true
    }

    private fun toItem(i: MediaItem): YtItem? = toItem(i, playlistCard = false)

    private fun toItem(i: MediaItem, playlistCard: Boolean): YtItem? {
        val kind = when {
            playlistCard -> YtKind.PLAYLIST
            i.type == MediaItem.TYPE_CHANNEL -> YtKind.CHANNEL
            i.type == MediaItem.TYPE_PLAYLIST -> YtKind.PLAYLIST
            // A subscribed channel in the Channels list: no video, opened through its reload key.
            i.videoId == null && i.reloadPageKey != null -> YtKind.CHANNEL
            else -> YtKind.VIDEO
        }
        if (kind == YtKind.VIDEO && i.videoId == null) return null
        val base = YtItem(
            kind = kind,
            videoId = i.videoId,
            title = i.title.orEmpty(),
            author = i.author ?: i.secondTitle?.toString()?.substringBefore(" • "),
            thumbnail = i.cardImageUrl,
            avatar = i.channelAvatarUrl?.let { if (it.startsWith("//")) "https:$it" else it }?.takeIf { it.startsWith("https://") },
            details = i.secondTitle?.toString()?.takeIf { it.isNotBlank() } ?: i.author,
            badge = i.badgeText,
            isLive = i.isLive,
            isShorts = i.isShorts,
            channelId = i.channelId,
            percentWatched = i.percentWatched.coerceIn(0, 100),
            source = i
        )
        return deArrowCached(base)
    }

    // ---- playback ----

    private val resolved = java.util.concurrent.ConcurrentHashMap<String, YtPlayable>()
    fun forgetStream(videoId: String) { resolved.remove(videoId) }

    private var activation: Job? = null
    private var prefetchJob: Job? = null
    private val inflight = java.util.concurrent.ConcurrentHashMap<String, Deferred<Result<YtPlayable>>>()

    /** One lookup per video at a time: hovering a card and then pressing OK share the same request. */
    private fun lookup(video: YtItem): Deferred<Result<YtPlayable>> {
        val id = video.videoId ?: return CompletableDeferred(Result.failure(IllegalStateException("Not a video")))
        resolved[id]?.takeIf { it.isFresh }?.let { return CompletableDeferred(Result.success(it)) }
        synchronized(inflight) {
            inflight[id]?.let { return it }
            val task = viewModelScope.async(Dispatchers.IO) {
                runCatching { OneTubeResolver(context).resolveBlocking(id, video.title, video.thumbnail) }.also { r ->
                    r.getOrNull()?.let {
                        if (resolved.size >= MAX_CACHED) resolved.clear()
                        resolved[id] = it
                    }
                }
            }
            inflight[id] = task
            task.invokeOnCompletion { inflight.remove(id, task) }
            return task
        }
    }

    /** The stream for a feed preview, or null when it can't be had (live streams are never previewed). */
    suspend fun previewStream(item: YtItem): YtPlayable? {
        if (item.kind != YtKind.VIDEO || item.isLive || item.videoId == null) return null
        return lookup(item).await().getOrNull()
    }

    /**
     * Starts looking up [item]'s stream while its card is highlighted, so pressing OK is instant.
     * Waits a moment first so scrolling past cards doesn't fire a request for each one.
     */
    fun prefetch(item: YtItem) {
        val id = item.videoId ?: return
        if (item.kind != YtKind.VIDEO || resolved[id]?.isFresh == true) return
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            delay(PREFETCH_DELAY_MS)
            lookup(item)
        }
    }

    /** What plays after the video that's on now: the rest of the list it was picked from, then YouTube's pick. */
    private var queue: List<YtItem> = emptyList()
    private val played = HashSet<String>()

    /** What will play after the video on now, once it's been picked. Shown as the "up next" card. */
    private val _upNext = MutableStateFlow<YtItem?>(null)
    val upNext: StateFlow<YtItem?> = _upNext.asStateFlow()
    private var nextJob: Job? = null
    private var upNextFor: String? = null

    /**
     * Picks what plays after [currentVideoId] ahead of time, and starts looking up its stream, so the
     * card can show it and the switch is instant when the video ends.
     */
    fun prepareNext(currentVideoId: String) {
        if (upNextFor == currentVideoId) return
        nextJob?.cancel()
        upNextFor = currentVideoId
        _upNext.value = null
        nextJob = viewModelScope.launch {
            val next = pickNext(currentVideoId)
            if (upNextFor == currentVideoId) _upNext.value = next
            next?.let { lookup(it) }
        }
    }

    /** The video after [currentVideoId]: the rest of the list it came from, then YouTube's pick. */
    private suspend fun pickNext(currentVideoId: String): YtItem? {
        played += currentVideoId
        while (pendingQueue.firstOrNull()?.videoId == currentVideoId) pendingQueue.removeFirst()
        pendingQueue.firstOrNull()?.let { return it }
        val fromList = queue.dropWhile { it.videoId != currentVideoId }.drop(1)
            .firstOrNull { it.kind == YtKind.VIDEO && !it.isLive && it.videoId !in played }
        if (fromList != null) return fromList
        val excluded = played.toSet()
        val suggestions = withContext(Dispatchers.IO) {
            runCatching { upNext(currentVideoId, excluded) }.getOrDefault(emptyList())
        }
        queue = suggestions
        return suggestions.firstOrNull()
    }

    /** Share the card's pending selection, but leave navigation to the active player. */
    suspend fun nextPlayable(currentVideoId: String): YtPlayable? {
        prepareNext(currentVideoId)
        nextJob?.join()
        if (upNextFor != currentVideoId) return null
        val next = _upNext.value ?: return null
        return lookup(next).await().getOrNull()?.takeIf { upNextFor == currentVideoId }
    }

    private fun upNext(currentVideoId: String, excluded: Set<String>): List<YtItem> {
        val meta = service.mediaItemService.getMetadataObserve(currentVideoId).blockingFirst()
        val candidates = listOfNotNull(meta.nextVideo) + meta.suggestions.orEmpty().flatMap { it.mediaItems.orEmpty() }
        return candidates.filter(::allowed).mapNotNull(::toItem)
            .filter { it.kind == YtKind.VIDEO && !it.isLive && it.videoId !in excluded }
    }

    /** Where to start: if your account says you stopped part-way through, resume from there. */
    private fun resumeMs(item: YtItem): Long {
        val durationMs = item.source.durationMs
        if (item.isLive || durationMs <= 0) return 0L
        // This device's own place wins (nearly finished or barely started means from the top); then the account's.
        YouTubeProgress.localState(context, item.videoId)?.let { (pos, dur) ->
            return if ((pos * 100 / dur).toInt() in 3..94) pos else 0L
        }
        if (item.percentWatched !in 3..94) return 0L
        return durationMs * item.percentWatched / 100
    }

    fun cancelActivation() {
        activation?.cancel()
        activation = null
    }

    /** Plays a video, or opens a channel or playlist. [onReady] runs on the main thread. */
    fun activate(item: YtItem, from: List<YtItem>, onReady: (YtPlayable) -> Unit) {
        cancelActivation()
        if (item.kind != YtKind.VIDEO) {
            open(item)
            return
        }
        val startMs = resumeMs(item)
        // What was on screen with it becomes the list that plays on from here.
        queue = from.filter { it.kind == YtKind.VIDEO }
        played.clear()
        prefetchJob?.cancel()
        nextJob?.cancel()
        upNextFor = null
        _upNext.value = null
        activation = viewModelScope.launch {
            lookup(item).await().fold(
                onSuccess = { onReady(it.copy(startPositionMs = startMs)) },
                onFailure = { _error.value = it.message ?: "Couldn't play this video" }
            )
        }
    }

    // ---- search suggestions and recent searches ----

    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions.asStateFlow()
    private var suggestJob: Job? = null

    /** What to offer under the search box for [text]; with nothing typed, your recent searches. */
    fun suggest(text: String) {
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch {
            delay(250)
            val found = withContext(Dispatchers.IO) {
                runCatching { content.getSearchTagsObserve(text.trim()).blockingFirst() }.getOrNull().orEmpty()
            }
            _suggestions.value = found.filter { it.isNotBlank() }.take(8)
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { content.clearSearchHistory() }
            _suggestions.value = emptyList()
        }
    }

    fun clearError() { _error.value = null }

    // The first request reads the filters and caches, so initialize those first.
    init { selectTab(YouTubeSettings.lastTab(context)) }
}
