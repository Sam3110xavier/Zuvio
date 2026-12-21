package com.nuvio.app.youtube

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions
import kotlinx.coroutines.launch

internal val LocalDiscovery = staticCompositionLocalOf<YouTubeViewModel> { error("Missing OneTube feed") }

private val searchFilters = listOf(
    listOf("All" to 0, "Videos" to SearchOptions.TYPE_VIDEO, "Channels" to SearchOptions.TYPE_CHANNEL,
        "Playlists" to SearchOptions.TYPE_PLAYLIST, "Live" to SearchOptions.FEATURE_LIVE),
    listOf("Any date" to 0, "Today" to SearchOptions.UPLOAD_DATE_TODAY, "This week" to SearchOptions.UPLOAD_DATE_THIS_WEEK,
        "This month" to SearchOptions.UPLOAD_DATE_THIS_MONTH, "This year" to SearchOptions.UPLOAD_DATE_THIS_YEAR),
    listOf("Any length" to 0, "Under 4 min" to SearchOptions.DURATION_UNDER_4,
        "4–20 min" to SearchOptions.DURATION_BETWEEN_4_20, "Over 20 min" to SearchOptions.DURATION_OVER_20),
    listOf("Relevance" to 0, "Newest" to SearchOptions.SORT_BY_UPLOAD_DATE, "Views" to SearchOptions.SORT_BY_VIEW_COUNT),
)

@Composable
private fun Strip(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
private fun SearchFilters(query: String, options: Int) {
    val vm = LocalDiscovery.current
    Strip {
        searchFilters.forEachIndexed { index, choices ->
            if (index > 0 && (options and (SearchOptions.TYPE_CHANNEL or SearchOptions.TYPE_PLAYLIST)) != 0) return@forEachIndexed
            val mask = choices.fold(0) { acc, pair -> acc or pair.second }
            val current = options and mask
            var expanded by remember { mutableStateOf(false) }
            Box {
                FilterChip(selected = current != 0, onClick = { expanded = true },
                    label = { Text(choices.first { it.second == current }.first + " ▾") })
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    choices.forEach { (title, value) ->
                        DropdownMenuItem(text = { Text(title) }, onClick = {
                            expanded = false
                            val next = if (value == SearchOptions.TYPE_CHANNEL || value == SearchOptions.TYPE_PLAYLIST) value
                                else (options and mask.inv()) or value
                            vm.search(query, next, replace = true)
                        })
                    }
                }
            }
        }
        if (options != 0) TextButton(onClick = { vm.search(query, replace = true) }) { Text("Reset") }
    }
}

internal val YtRow.topicLabel: String
    get() = title.trim().ifBlank {
        when {
            items.all { it.isShorts } -> "Shorts"
            items.all { it.isLive } -> "Live"
            items.all { it.kind == YtKind.PLAYLIST } -> "Playlists"
            else -> "Videos"
        }
    }

@Composable
internal fun DiscoveryHeader(state: YtUiState, topic: String?, select: (String?) -> Unit) {
    val vm = LocalDiscovery.current
    val channel = state.channel
    val query = state.query
    when {
        channel != null -> ChannelHeader(state, channel)
        query != null -> {
            Text(query, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            SearchFilters(query, state.options)
        }
        state.subTitle != null -> Text(state.subTitle, style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        state.tab == YtTab.SUBSCRIPTIONS && state.creators.isNotEmpty() ->
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.creators) { creator ->
                    Column(Modifier.width(78.dp).clickable { vm.open(creator) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        AsyncImage(creator.thumbnail, null, Modifier.size(48.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                        Text(creator.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        state.signedIn && state.tab == YtTab.PLAYLISTS -> Strip {
            if (!state.loading && state.grid.none { it.libraryPlaylistId == "WL" }) {
                OutlinedButton(onClick = { vm.libraryPlaylist("WL", "Watch Later") }) { Text("Watch Later") }
            }
            if (!state.loading && state.grid.none { it.libraryPlaylistId == "LL" }) {
                OutlinedButton(onClick = { vm.libraryPlaylist("LL", "Liked videos") }) { Text("Liked videos") }
            }
        }
    }
    if (state.rows.size > 1 && (channel != null || state.tab == YtTab.HOME && state.subTitle == null)) {
        Strip {
            FilterChip(selected = topic == null, onClick = { select(null) }, label = { Text(if (channel == null) "All" else "Home") })
            state.rows.filter { it.items.isNotEmpty() || it.title.isNotBlank() }.map { it.topicLabel }.distinct().forEach { label ->
                FilterChip(selected = topic == label, onClick = { select(label) }, label = { Text(label, maxLines = 1) })
            }
        }
    }
}

@Composable
private fun ChannelHeader(state: YtUiState, channel: YtChannel) {
    val vm = LocalDiscovery.current
    val scope = rememberCoroutineScope()
    var searching by remember(channel.id) { mutableStateOf(false) }
    var text by remember(channel.id) { mutableStateOf("") }
    var busy by remember(channel.id) { mutableStateOf(false) }
    val video = remember(state.rows, state.grid, channel.id) {
        (state.rows.asSequence().flatMap { it.items.asSequence() } + state.grid.asSequence()).firstOrNull {
            it.kind == YtKind.VIDEO && (channel.id == null || it.channelId == null || it.channelId == channel.id)
        }
    }
    LaunchedEffect(channel.name, channel.id, video?.videoId, state.loading, channel.section) {
        if (!state.loading && channel.section == null) vm.channelDetails(channel, video)
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(16.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant)) {
        channel.banner?.let { AsyncImage(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = 0.16f) }
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                if (channel.image != null) AsyncImage(channel.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Text(channel.name.take(1).uppercase())
            }
            Column(Modifier.weight(1f)) {
                Text(channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                channel.subscribers?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            if (state.signedIn && channel.id != null) {
                Button(enabled = !busy, onClick = {
                    busy = true
                    scope.launch { try { vm.toggleChannel(channel) } finally { busy = false } }
                }) { Text(if (channel.subscribed == true) "Subscribed" else "Subscribe") }
            }
        }
    }
    if (channel.id == null) return
    Strip {
        if (channel.section != null) TextButton(onClick = { vm.back() }) { Text("‹ Channel") }
        TextButton(onClick = { searching = !searching }) { Text(if (searching) "Close" else "Search channel") }
        channel.sorts.forEach { sort ->
            FilterChip(selected = channel.section == sort.title, onClick = { vm.channelSection(channel, sort = sort) },
                label = { Text(sort.title.orEmpty()) })
        }
        if (channel.section != null && channel.sorts.none { it.title == channel.section }) Text(channel.section)
    }
    if (searching) Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, modifier = Modifier.weight(1f),
            placeholder = { Text("Search this channel") })
        TextButton(enabled = text.isNotBlank(), onClick = { searching = false; vm.channelSection(channel, query = text.trim()) }) { Text("Search") }
    }
}

@Composable
internal fun VideoMenu(item: YtItem) {
    val id = item.videoId ?: return
    if (item.kind != YtKind.VIDEO) return
    val vm = LocalDiscovery.current
    var expanded by remember(id) { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) { Icon(Icons.Filled.MoreVert, "Video options") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            val state = vm.state.value
            DropdownMenuItem(text = { Text("Open channel") }, onClick = {
                expanded = false
                vm.openCreator(item)
            })
            if (!item.isLive) DropdownMenuItem(text = { Text("Add to queue") }, onClick = { expanded = false; vm.queueNext(item) })
            if (state.signedIn) DropdownMenuItem(text = { Text("Watch Later") }, onClick = { expanded = false; vm.watchLater(id) })
            if (state.tab == YtTab.HISTORY && state.subTitle == null) DropdownMenuItem(
                text = { Text("Clear progress on this device") }, onClick = { expanded = false; vm.clearProgress(id) })
        }
    }
}
