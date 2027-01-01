package com.nuvio.app.youtube

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.youtube_empty_nothing
import nuvio.composeapp.generated.resources.youtube_empty_signed_out_home
import nuvio.composeapp.generated.resources.youtube_sign_in
import nuvio.composeapp.generated.resources.youtube_sign_in_to_see
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.LocalNuvioBottomNavigationOverlayPadding
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.features.youtube.YouTubePlayRequest
import nuvio.composeapp.generated.resources.*

/** The YouTube page: feeds, search and sign-in, laid out for touch. Playing hands off to Nuvio's own player. */
@Composable
fun YouTubeScreen(modifier: Modifier = Modifier, onPlay: (YouTubePlayRequest) -> Unit) {
    val context = LocalContext.current.applicationContext
    val vm: YouTubeViewModel = viewModel { YouTubeViewModel(context) }
    val accounts: YouTubeAccountViewModel = viewModel { YouTubeAccountViewModel(context) }
    YouTubeSession.feed = vm
    val state by vm.state.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val account by accounts.state.collectAsStateWithLifecycle()
    val profileState by com.nuvio.app.features.profiles.ProfileRepository.state.collectAsStateWithLifecycle()
    val profileName = profileState.activeProfile?.name
    var query by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    var showAccounts by remember { mutableStateOf(false) }
    var searchFocused by remember { mutableStateOf(false) }
    val suggestions by vm.suggestions.collectAsStateWithLifecycle()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var tabsVersion by remember { mutableStateOf(0) }
    val settingsVersion = YouTubeSession.settingsVersion
    LaunchedEffect(settingsVersion) {
        if (settingsVersion != YouTubeSession.appliedSettingsVersion) {
            YouTubeSession.appliedSettingsVersion = settingsVersion
            tabsVersion++
            vm.selectTab(YouTubeSettings.visibleTabs(context).let { if (state.tab in it) state.tab else it.first() })
        }
    }
    val tabs = remember(tabsVersion) { YouTubeSettings.visibleTabs(context) }
    val partyState by com.nuvio.app.features.party.PartyRepository.state.collectAsStateWithLifecycle()
    val previewsOn = remember(tabsVersion) { YouTubeSettings.feedPreview(context) } && partyState.party == null &&
        !com.nuvio.app.features.player.MiniPlayerController.isActive

    LaunchedEffect(Unit) { accounts.refresh() }
    LaunchedEffect(account.checked, account.signedIn) { if (account.checked && account.signedIn != state.signedIn) vm.selectTab(state.tab) }
    val active = LocalScreenActive.current
    LaunchedEffect(vm, active, account.accountName, state.signedIn, state.tab, state.subTitle) {
        if (active && state.signedIn && state.tab == YtTab.HOME && state.subTitle == null) vm.warmCreatorImages()
    }
    androidx.compose.runtime.DisposableEffect(vm, active) {
        onDispose { if (active) vm.cancelActivation() }
    }
    BackHandler(enabled = active && vm.canGoBack) { vm.back() }

    fun play(item: YtItem, from: List<YtItem>) {
        vm.activate(item, from) { p ->
            YouTubeProgress.remember(context, p.videoId, p.title, p.poster)
            onPlay(YouTubePlayRequest(p.url, p.title, p.poster, p.videoId, p.startPositionMs, p.headers))
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val compact = maxWidth < 600.dp
    val useRail = maxWidth >= 1000.dp && maxHeight >= 480.dp
    val navBarStyle by com.nuvio.app.features.settings.ThemeSettingsRepository.navBarStyle.collectAsStateWithLifecycle()
    // Only the CLASSIC tablet top rail needs clearing; the bottom pill doesn't.
    val topRail = maxWidth >= 768.dp && navBarStyle == com.nuvio.app.features.settings.NavBarStyle.CLASSIC
    val bottomBar = LocalNuvioBottomNavigationOverlayPadding.current
    var searchOpen by remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalDiscovery provides vm, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
    Column(modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = if (topRail) 72.dp else 0.dp, bottom = bottomBar)) {
        fun closeSearch() {
            focusManager.clearFocus()
            searchOpen = false
            searchFocused = false
        }
        fun submitSearch(text: String) {
            if (text.isBlank()) return
            query = text
            vm.search(text)
            closeSearch()
        }
        val searchField: @Composable (Modifier) -> Unit = { m ->
            OutlinedTextField(
                value = query,
                onValueChange = { query = it; vm.suggest(it) },
                modifier = m.onFocusChanged {
                    searchFocused = it.isFocused
                    if (it.isFocused) vm.suggest(query)
                },
                singleLine = true,
                placeholder = { Text(stringResource(Res.string.youtube_ui_search_youtube)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { query = ""; vm.suggest("") }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.episode_navigator_clear_search))
                        }
                    }
                } else null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submitSearch(query) }),
            )
        }
        BackHandler(enabled = active && searchOpen) { closeSearch() }
        BrowseToolbar(
            account = account,
            searching = searchOpen,
            canGoBack = vm.canGoBack,
            onBack = { vm.back() },
            onSearch = { if (searchOpen) closeSearch() else searchOpen = true },
            onSettings = { showSettings = true },
            onAccount = { showAccounts = true },
            onSignIn = { accounts.startSignIn() },
            searchField = searchField,
        )
        val selectSection: (YtTab) -> Unit = { tab ->
            closeSearch()
            query = ""
            if (tab != state.tab || state.subTitle != null) vm.selectTab(tab)
        }
        if (!useRail && state.subTitle == null && !searchOpen) BrowseSections(tabs, state.tab, false, selectSection)
        Row(Modifier.fillMaxSize()) {
            if (useRail) BrowseSections(tabs, state.tab, true, selectSection)
            Column(Modifier.weight(1f).fillMaxHeight()) {
                if (searchOpen && searchFocused && suggestions.isNotEmpty()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .heightIn(max = 192.dp).verticalScroll(rememberScrollState()),
                    ) {
                        suggestions.forEach { s ->
                            Text(
                                s,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { submitSearch(s) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (query.isBlank()) TextButton(onClick = { vm.clearSearchHistory() }) { Text(stringResource(Res.string.youtube_ui_clear_search_history)) }
                    }
                }

                var topic by remember(state.tab, state.subTitle, state.channel?.id) { mutableStateOf<String?>(null) }
                val selected = topic?.takeIf { label -> state.rows.any { it.topicLabel == label } }
                if (!searchFocused) DiscoveryHeader(state, selected) { topic = it }

                Box(modifier = Modifier.fillMaxSize()) {
                    when {
                        (state.loading || !account.checked && !state.signedIn && (state.tab.needsSignIn || state.tab == YtTab.HOME)) && state.isEmpty ->
                            CircularProgressIndicator(Modifier.align(Alignment.Center))
                        state.isEmpty -> Message(
                            modifier = Modifier.align(Alignment.Center),
                            text = when {
                                state.error != null -> state.error!!
                                state.subTitle == null && state.tab == YtTab.HOME && !state.signedIn ->
                                    stringResource(Res.string.youtube_empty_signed_out_home)
                                state.subTitle == null && state.tab.needsSignIn && !state.signedIn -> stringResource(
                                    Res.string.youtube_sign_in_to_see,
                                    stringResource(state.tab.titleRes).lowercase(),
                                )
                                else -> stringResource(Res.string.youtube_empty_nothing)
                            },
                            action = if (state.subTitle == null && (state.tab.needsSignIn || state.tab == YtTab.HOME) && !state.signedIn) stringResource(Res.string.youtube_sign_in) else null,
                            onAction = { accounts.startSignIn() },
                        )
                        state.tab == YtTab.CHANNELS && state.subTitle == null && state.grid.isNotEmpty() ->
                            ChannelsList(state, vm, split = !compact, onItem = { item, from -> play(item, from) })
                        state.tab == YtTab.SHORTS && state.subTitle == null && state.grid.isNotEmpty() ->
                            ShortsPager(state.grid, active && previewsOn, state.canLoadMore, vm::loadMore) { play(it, state.grid) }
                        state.grid.isNotEmpty() -> FeedGrid(
                            state,
                            previewsOn = previewsOn,
                            resolvePreview = vm::previewStream,
                            onItem = { play(it, state.grid) },
                            onMore = vm::loadMore,
                        )
                        else -> androidx.compose.runtime.key(selected, state.subTitle, state.options) {
                            FeedRows(
                                state = state,
                                selected = selected,
                                previewsOn = previewsOn,
                                resolvePreview = vm::previewStream,
                                onItem = { item, row -> play(item, row) },
                                onMoreRow = vm::loadMoreRow,
                            )
                        }
                    }
                    error?.let {
                        AlertDialog(
                            onDismissRequest = vm::clearError,
                            confirmButton = { TextButton(onClick = vm::clearError) { Text(stringResource(Res.string.action_ok)) } },
                            text = { Text(it) },
                        )
                    }
                }
            }
        }
    }
    }
    }

    if (showSettings) {
        YouTubeSettingsSheet(onClose = {
            showSettings = false
            tabsVersion++
            vm.selectTab(YouTubeSettings.visibleTabs(context).let { if (state.tab in it) state.tab else it.first() })
        })
    }

    YouTubeSignInDialog(accounts, account)
    if (showAccounts) {
        YouTubeAccountsDialog(
            account = account,
            onSelect = { id -> showAccounts = false; accounts.selectAccount(id) { vm.accountChanged() } },
            onAdd = { showAccounts = false; accounts.startSignIn() },
            onSignOut = { showAccounts = false; accounts.signOut { vm.accountChanged() } },
            onDismiss = { showAccounts = false },
            profileName = profileName,
            onLinkToNuvioOne = accounts::linkToNuvioOne,
        )
    }
}

@Composable
private fun Message(modifier: Modifier, text: String, action: String?, onAction: () -> Unit) {
    Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null) Button(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun FeedRows(
    selected: String?,
    state: YtUiState,
    previewsOn: Boolean,
    resolvePreview: suspend (YtItem) -> YtPlayable?,
    onItem: (YtItem, List<YtItem>) -> Unit,
    onMoreRow: (Int) -> Unit,
) {
    var soundOn by remember { mutableStateOf(false) }
    val previewPlayer = if (previewsOn && LocalScreenActive.current) rememberFeedPreviewPlayer() else null
    val gridState = rememberLazyGridState()
    val screenActive = LocalScreenActive.current
    val activeKey by rememberActivePreviewKey(
        enabled = previewsOn && screenActive,
        isScrolling = { gridState.isScrollInProgress },
        candidates = { gridState.previewCandidates() },
    )
    // One column on a phone, more on a tablet; each row's title spans the full width.
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(minSize = 300.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.rows.forEachIndexed { rowIndex, row ->
            if (selected != null && row.topicLabel != selected) return@forEachIndexed
            if (row.items.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "more:$rowIndex") {
                    LaunchedEffect(row.group) { onMoreRow(rowIndex) }
                    Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                return@forEachIndexed
            }
            if (row.title.isNotBlank() && selected == null) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "h:$rowIndex") {
                    Text(
                        row.title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 10.dp),
                    )
                }
            }
            if (selected == null && row.items.all { it.isShorts }) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "shorts:$rowIndex") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        itemsIndexed(row.items) { index, short ->
                            if (row.canLoadMore && index >= row.items.size - 3) {
                                LaunchedEffect(row.items.size) { onMoreRow(rowIndex) }
                            }
                            VideoCard(short, Modifier.width(156.dp)) { onItem(short, row.items) }
                        }
                    }
                }
                return@forEachIndexed
            }
            itemsIndexed(row.items, key = { index, item -> "$VIDEO_KEY_PREFIX$rowIndex:$index:${item.videoId ?: item.title}" }) { index, item ->
                // Ask for the row's next page when you get near its end.
                if (row.canLoadMore && index >= row.items.size - 4) {
                    LaunchedEffect(row.items.size) { onMoreRow(rowIndex) }
                }
                BigVideoCard(
                    item = item,
                    active = activeKey == "$VIDEO_KEY_PREFIX$rowIndex:$index:${item.videoId ?: item.title}",
                    resolvePreview = resolvePreview,
                    previewPlayer = previewPlayer,
                    soundOn = soundOn,
                    onSoundChange = { soundOn = it },
                ) { onItem(item, row.items) }
            }
        }
    }
}

/** Your subscribed channels. Wide screens show the highlighted channel's videos beside the list; phones open a channel on tap. */
@Composable
private fun ChannelsList(state: YtUiState, vm: YouTubeViewModel, split: Boolean, onItem: (YtItem, List<YtItem>) -> Unit) {
    val preview by vm.preview.collectAsStateWithLifecycle()
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedChannel = state.grid.firstOrNull { it.channelPreviewKey == selectedKey } ?: state.grid.first()
    val previewKey = selectedChannel.channelPreviewKey
    LaunchedEffect(previewKey, split) {
        if (split) vm.previewChannel(selectedChannel)
    }
    val listState = rememberLazyListState()
    LaunchedEffect(listState, state.canLoadMore, state.grid.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (last >= state.grid.size - 5) vm.loadMore() }
    }
    val channelList: @Composable (Modifier) -> Unit = { m ->
        LazyColumn(m, state = listState, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(state.grid) { channel ->
                val on = split && previewKey == channel.channelPreviewKey
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (on) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                        .clickable { vm.open(channel) }
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.size(44.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(channel.title.take(1).uppercase(), color = MaterialTheme.colorScheme.onSecondaryContainer)
                        val image = channel.thumbnail?.takeIf { it.isNotBlank() } ?: channel.avatar
                        if (image != null) AsyncImage(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Text(channel.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).weight(1f))
                    if (split) TextButton(onClick = { selectedKey = channel.channelPreviewKey }) {
                        Text(stringResource(Res.string.onetube_channel_preview))
                    }
                }
            }
        }
    }
    if (!split) {
        channelList(Modifier.fillMaxSize())
        return
    }
    Row(Modifier.fillMaxSize()) {
        channelList(Modifier.width(300.dp).fillMaxHeight())
        Box(Modifier.weight(1f).fillMaxHeight()) {
            when {
                preview.cacheKey != previewKey || (preview.loading && preview.items.isEmpty()) ->
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                preview.failed -> Message(
                    modifier = Modifier.align(Alignment.Center),
                    text = stringResource(Res.string.onetube_channel_preview_failed),
                    action = stringResource(Res.string.action_retry),
                    onAction = { vm.previewChannel(selectedChannel) },
                )
                preview.items.isEmpty() -> Text(
                    stringResource(Res.string.youtube_empty_nothing),
                    modifier = Modifier.align(Alignment.Center),
                )
                else -> key(previewKey) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 220.dp),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(preview.items) { item -> VideoCard(item, Modifier.fillMaxWidth()) { onItem(item, preview.items) } }
                        if (preview.canLoadMore) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                LaunchedEffect(preview.items.size) { vm.previewMore() }
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedGrid(
    state: YtUiState,
    previewsOn: Boolean,
    resolvePreview: suspend (YtItem) -> YtPlayable?,
    onItem: (YtItem) -> Unit,
    onMore: () -> Unit,
) {
    var soundOn by remember { mutableStateOf(false) }
    val previewPlayer = if (previewsOn && LocalScreenActive.current) rememberFeedPreviewPlayer() else null
    val gridState = rememberLazyGridState()
    val screenActive = LocalScreenActive.current
    val activeKey by rememberActivePreviewKey(
        enabled = previewsOn && screenActive,
        isScrolling = { gridState.isScrollInProgress },
        candidates = { gridState.previewCandidates() },
    )
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(minSize = 300.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(state.grid, key = { index, item -> "$VIDEO_KEY_PREFIX$index:${item.videoId ?: item.title}" }) { index, item ->
            BigVideoCard(
                item = item,
                active = activeKey == "$VIDEO_KEY_PREFIX$index:${item.videoId ?: item.title}",
                resolvePreview = resolvePreview,
                previewPlayer = previewPlayer,
                soundOn = soundOn,
                onSoundChange = { soundOn = it },
            ) { onItem(item) }
        }
        if (state.canLoadMore) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "more") {
                LaunchedEffect(state.grid.size) { onMore() }
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
    }
}

@Composable
private fun VideoCard(item: YtItem, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (item.isShorts) 9f / 16f else 16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color(0xFF222222))) {
            AsyncImage(
                model = item.thumbnail,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            item.badge?.let {
                Text(
                    it,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .background(Color(0xCC000000), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
            }
            val appContext = LocalContext.current.applicationContext
            val watched = remember(item.videoId) { maxOf(item.percentWatched, YouTubeProgress.localPercent(appContext, item.videoId)) }
            if (watched > 0) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x66FFFFFF))) {
                    Box(Modifier.fillMaxWidth(watched.coerceIn(0, 100) / 100f).height(3.dp).background(Color(0xFFE53935)))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            VideoMenu(item)
        }
        item.details?.let {
            Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
