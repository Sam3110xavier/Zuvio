package com.nuvio.app.youtube

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.nuvio.app.features.party.PartyRepository
import com.nuvio.app.features.player.MiniPlayerController
import com.nuvio.app.features.youtube.YouTubeHost
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private enum class PanelMode { MAIN, PLAYLISTS, COMMENTS, REPLIES, QUALITY }

/**
 * What you can do about the video that's playing: like, subscribe, save, read comments. A side sheet on wide
 * screens and a bottom sheet on phones. Tapping outside it, or Back, closes it.
 */
@Composable
fun YouTubePlayerPanel(videoId: String, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val vm: YouTubePlayerViewModel = viewModel(key = "yt-player-$videoId") { YouTubePlayerViewModel(context) }
    val state by vm.state.collectAsStateWithLifecycle()
    var mode by remember(videoId) {
        mutableStateOf(if (YouTubeSession.showComments) PanelMode.COMMENTS else PanelMode.MAIN)
    }
    LaunchedEffect(Unit) { YouTubeSession.showComments = false }

    LaunchedEffect(videoId) { vm.load(videoId) }
    LaunchedEffect(mode, videoId, state.info?.videoId) {
        when (mode) {
            PanelMode.PLAYLISTS -> vm.loadPlaylists()
            PanelMode.COMMENTS -> if (state.comments.isEmpty()) vm.loadComments(newest = state.info?.commentsKey.isNullOrBlank())
            else -> Unit
        }
    }
    BackHandler {
        when (mode) {
            PanelMode.MAIN -> onDismiss()
            PanelMode.REPLIES -> { vm.clearReplies(); mode = PanelMode.COMMENTS }
            else -> mode = PanelMode.MAIN
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        Box(
            Modifier.fillMaxSize().background(Color(0x99000000))
                .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, onClick = onDismiss)
        )
        Surface(
            modifier = Modifier
                .align(if (wide) Alignment.CenterEnd else Alignment.BottomCenter)
                .then(if (wide) Modifier.fillMaxHeight().widthIn(max = 440.dp) else Modifier.fillMaxWidth().height(maxHeight * 0.75f))
                .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {},
            color = Color(0xF2141414),
            shape = if (wide) RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp) else RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        ) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Column(Modifier.fillMaxSize().then(if (wide) Modifier.statusBarsPadding() else Modifier).navigationBarsPadding()) {
                    Header(videoId, state.info, mode) {
                        when (mode) {
                            PanelMode.MAIN -> onDismiss()
                            PanelMode.REPLIES -> { vm.clearReplies(); mode = PanelMode.COMMENTS }
                            else -> mode = PanelMode.MAIN
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (mode) {
                            PanelMode.MAIN -> Main(state, vm, onDismiss, onPlaylists = { mode = PanelMode.PLAYLISTS }, onComments = { mode = PanelMode.COMMENTS }, onQuality = { mode = PanelMode.QUALITY })
                            PanelMode.QUALITY -> Quality()
                            PanelMode.PLAYLISTS -> Playlists(state, vm)
                            PanelMode.COMMENTS -> Comments(state, vm, onReplies = { key -> vm.loadReplies(key); mode = PanelMode.REPLIES })
                            PanelMode.REPLIES -> Replies(state, vm)
                        }
                    }
                    state.message?.let {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = vm::clearMessage) { Text(stringResource(Res.string.action_ok)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(videoId: String, info: YtVideoInfo?, mode: PanelMode, onBack: () -> Unit) {
    val context = LocalContext.current
    val shareLabel = stringResource(Res.string.music_ui_share)
    Row(
        Modifier.fillMaxWidth().padding(16.dp, 16.dp, 16.dp, 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (mode != PanelMode.MAIN) TextButton(onClick = onBack) { Text(stringResource(Res.string.action_back)) }
        if (mode != PanelMode.MAIN) info?.authorImage?.let {
            AsyncImage(model = it, contentDescription = null, modifier = Modifier.size(40.dp).clip(CircleShape), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f)) {
            Text(
                when (mode) {
                    PanelMode.MAIN -> info?.title ?: stringResource(Res.string.youtube_ui_loading)
                    PanelMode.PLAYLISTS -> stringResource(Res.string.youtube_ui_save_to_playlist)
                    PanelMode.COMMENTS -> stringResource(Res.string.detail_comments_title)
                    PanelMode.REPLIES -> stringResource(Res.string.youtube_ui_replies)
                    PanelMode.QUALITY -> stringResource(Res.string.player_toolbar_button_quality)
                },
                maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
            )
            if (mode == PanelMode.MAIN && info != null && info.stats.isNotBlank()) {
                Text(
                    info.stats,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFB0B0B0),
                )
            }
        }
        if (mode == PanelMode.MAIN) {
            IconButton(
                onClick = {
                    com.nuvio.app.sharePlainText(
                        context = context,
                        chooserTitle = shareLabel,
                        text = "https://www.youtube.com/watch?v=$videoId",
                    )
                },
            ) {
                Icon(Icons.Filled.Share, contentDescription = shareLabel)
            }
        }
    }
}

@Composable
private fun CreatorRow(info: YtVideoInfo, subscribe: () -> Unit, dismiss: () -> Unit) {
    val feed = YouTubeSession.feed
    val channel = info.channelId
    val image = info.authorImage ?: channel?.let { feed?.avatars?.get(it) }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.weight(1f).clickable(enabled = channel != null && feed != null) {
            if (channel != null && feed != null) {
                feed.openChannel(channel, info.author)
                dismiss()
                YouTubeHost.closePlayer?.invoke()
            }
        }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(Color(0xFF383838)), contentAlignment = Alignment.Center) {
                Text(info.author.take(1).uppercase())
                if (image != null) AsyncImage(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f)) {
                Text(info.author, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                info.subscribers?.let { Text(it, maxLines = 1, color = Color.LightGray, style = MaterialTheme.typography.bodySmall) }
            }
        }
        if (channel != null) Surface(
            modifier = Modifier.clip(CircleShape).clickable(onClick = subscribe),
            color = if (info.subscribed) Color(0xFF303030) else Color.White,
            contentColor = if (info.subscribed) Color.White else Color.Black,
            shape = CircleShape,
        ) {
            Text(stringResource(if (info.subscribed) Res.string.youtube_ui_subscribed else Res.string.youtube_ui_subscribe),
                Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun WatchButton(icon: ImageVector, label: String, active: Boolean, click: () -> Unit) {
    Row(Modifier.clip(CircleShape).background(if (active) Color.White else Color(0xFF303030))
        .clickable(onClick = click).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        val color = if (active) Color.Black else Color.White
        Icon(icon, null, Modifier.size(19.dp), tint = color)
        Text(label, color = color, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun Main(state: YtPlayerState, vm: YouTubePlayerViewModel, onDismiss: () -> Unit, onPlaylists: () -> Unit, onComments: () -> Unit, onQuality: () -> Unit) {
    val info = state.info
    if (state.loading && info == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val party by PartyRepository.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (info != null) {
            CreatorRow(info, vm::toggleSubscribe, onDismiss)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WatchButton(Icons.Rounded.ThumbUp, info.likeCount ?: stringResource(Res.string.music_ui_like), info.liked, vm::toggleLike)
                WatchButton(Icons.Rounded.ThumbDown, stringResource(Res.string.youtube_ui_dislike), info.disliked, vm::toggleDislike)
                if (!info.commentsKey.isNullOrBlank() || !info.newestCommentsKey.isNullOrBlank()) {
                    WatchButton(Icons.Rounded.Forum, stringResource(Res.string.detail_comments_title), false, onComments)
                }
                WatchButton(Icons.Filled.Bookmark, stringResource(Res.string.youtube_ui_save_to_playlist), false, onPlaylists)
            }
        }
        YouTubePlayerHandle.player?.let { player ->
            val pinned = player.pinnedHeight()
            val playing = player.videoFormat?.height?.takeIf { it > 0 }
            Action(
                label = stringResource(Res.string.player_toolbar_button_quality),
                detail = if (pinned > 0) YouTubeSettings.qualityLabel(pinned) else stringResource(Res.string.youtube_settings_auto) + (playing?.let { " (${it}p)" } ?: ""),
                onClick = onQuality,
            )
        }
        if (MiniPlayerController.hostedRuntime != null && !MiniPlayerController.isActive && party.party == null) {
            Action("Minimize player") {
                if (MiniPlayerController.requestMinimize()) {
                    onDismiss()
                    YouTubeHost.closePlayer?.invoke()
                }
            }
        }
        info?.description?.let { description ->
            var expanded by remember(info.videoId) { mutableStateOf(false) }
            Text(description, Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 8.dp),
                maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Show less" else "Show more") }
        }
        if (info != null && party.party?.isHost != false) {
            if (info.chapters.isNotEmpty()) {
                var showChapters by remember(info.videoId) { mutableStateOf(false) }
                Action("Chapters (${info.chapters.size})") { showChapters = !showChapters }
                if (showChapters) info.chapters.forEach { (name, ms) ->
                    TextButton(onClick = {
                        if (PartyRepository.state.value.party?.isHost != false) {
                            YouTubePlayerHandle.player?.seekTo(ms)
                            onDismiss()
                        }
                    }) { Text("${ms / 60000}:${(ms / 1000 % 60).toString().padStart(2, '0')}  $name") }
                }
            }
            RelatedVideos(info)
        }
        Action(label = stringResource(Res.string.youtube_ui_hide_this_channel), detail = stringResource(Res.string.youtube_ui_keeps_it_off_the_youtube_page), onClick = vm::hideChannel)
        if (!state.signedIn) {
            Text(
                stringResource(Res.string.youtube_ui_sign_in_on_the_youtube_page_to_like_subscribe_or_save),
                style = MaterialTheme.typography.bodySmall, color = Color(0xFFB0B0B0), modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun RelatedVideos(info: YtVideoInfo) {
    if (info.related.isEmpty()) return
    val context = LocalContext.current.applicationContext
    var selected by remember(info.videoId) { mutableStateOf<RelatedVideo?>(null) }
    val party by PartyRepository.state.collectAsStateWithLifecycle()
    LaunchedEffect(selected, info.videoId, party.party?.isHost) {
        val video = selected ?: return@LaunchedEffect
        val request = YouTubeHost.resolve?.invoke(video.id, video.title, video.poster, false)
        if (PartyRepository.state.value.party?.isHost == false) return@LaunchedEffect
        if (request != null) {
            YouTubeProgress.remember(context, video.id, video.title, video.poster)
            YouTubeHost.openVideo?.invoke(request)
        } else {
            android.widget.Toast.makeText(context, "Could not open video", android.widget.Toast.LENGTH_SHORT).show()
            selected = null
        }
    }
    Text("Recommended", style = MaterialTheme.typography.titleMedium)
    info.related.forEach { video ->
        Row(Modifier.fillMaxWidth().clickable { selected = if (selected == video) null else video }
            .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            coil3.compose.AsyncImage(video.poster, null, Modifier.size(96.dp, 54.dp).clip(RoundedCornerShape(6.dp)))
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(video.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                video.details?.let {
                    Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Color.LightGray,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            if (selected == video) CircularProgressIndicator(Modifier.size(22.dp))
        }
    }
}

@Composable
private fun Action(label: String, modifier: Modifier = Modifier, detail: String? = null, highlighted: Boolean = false, onClick: () -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        color = if (highlighted) Color(0xFFE53935) else Color(0xFF262626),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFFD0D0D0), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun Quality() {
    val context = LocalContext.current.applicationContext
    val player = YouTubePlayerHandle.player
    if (player == null) {
        Centered(stringResource(Res.string.youtube_ui_nothing_is_playing))
        return
    }
    var version by remember { mutableStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") version
    val heights = remember(version) { player.availableHeights() }
    val pinned = player.pinnedHeight()
    var codec by remember { mutableStateOf(YouTubeSettings.codecPreference(context)) }
    LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(stringResource(Res.string.stream_info_codec), style = MaterialTheme.typography.bodySmall, color = Color(0xFFB0B0B0))
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                YouTubeSettings.codecChoices.forEach { choice ->
                    FilterChip(
                        selected = codec == choice,
                        onClick = {
                            codec = choice
                            YouTubeSettings.setCodecPreference(context, choice)
                            player.applyCodecPreference(context)
                            // Pick the same size again so it's in the new codec.
                            if (player.pinnedHeight() > 0) player.selectQuality(context, player.pinnedHeight())
                            version++
                        },
                        label = { Text(YouTubeSettings.codecLabel(choice)) },
                    )
                }
            }
            Text(stringResource(Res.string.youtube_ui_size), style = MaterialTheme.typography.bodySmall, color = Color(0xFFB0B0B0), modifier = Modifier.padding(top = 12.dp))
        }
        item {
            Action(label = stringResource(Res.string.youtube_settings_auto), highlighted = pinned == 0, onClick = { player.selectQuality(context, 0); version++ })
        }
        items(heights) { h ->
            Action(label = YouTubeSettings.qualityLabel(h), highlighted = pinned == h, onClick = { player.selectQuality(context, h); version++ })
        }
    }
}

@Composable
private fun Playlists(state: YtPlayerState, vm: YouTubePlayerViewModel) {
    val rows = state.playlists
    when {
        !state.signedIn -> Centered(stringResource(Res.string.youtube_ui_sign_in_on_the_youtube_page_to_save_videos))
        rows == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        rows.isEmpty() -> Centered(stringResource(Res.string.youtube_ui_you_don_t_have_any_playlists_yet))
        else -> LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            items(rows) { row ->
                Row(
                    Modifier.fillMaxWidth().clickable { vm.togglePlaylist(row) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = row.contains, onCheckedChange = { vm.togglePlaylist(row) })
                    Text(row.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun Comments(state: YtPlayerState, vm: YouTubePlayerViewModel, onReplies: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.live_tv_ui_sort_by), style = MaterialTheme.typography.bodySmall, color = Color(0xFFB0B0B0))
            FilterChip(selected = state.commentsSort == 0, onClick = { vm.loadComments(newest = false) }, label = { Text(stringResource(Res.string.settings_stream_badge_position_top)) })
            FilterChip(selected = state.commentsSort == 1, onClick = { vm.loadComments(newest = true) }, label = { Text(stringResource(Res.string.youtube_ui_newest)) })
        }
        when {
            state.commentsLoading && state.comments.isEmpty() ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            state.comments.isEmpty() -> Centered(stringResource(Res.string.youtube_ui_no_comments_to_show))
            else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                items(state.comments) { c -> CommentRow(c, onLike = { vm.toggleCommentLike(c) }, onReplies = onReplies) }
                if (state.canLoadMoreComments) {
                    item {
                        LaunchedEffect(state.comments.size) { vm.loadMoreComments() }
                        Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Replies(state: YtPlayerState, vm: YouTubePlayerViewModel) {
    when {
        state.repliesLoading && state.replies.isEmpty() ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        state.replies.isEmpty() -> Centered(stringResource(Res.string.youtube_ui_no_replies_to_show))
        else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(state.replies) { c -> CommentRow(c, onLike = { vm.toggleCommentLike(c) }, onReplies = null) }
            if (state.canLoadMoreReplies) {
                item {
                    LaunchedEffect(state.replies.size) { vm.loadMoreReplies() }
                    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun CommentRow(c: YtComment, onLike: () -> Unit, onReplies: ((String) -> Unit)?) {
    Column {
        Text(c.author, style = MaterialTheme.typography.labelMedium, color = Color(0xFFB0B0B0))
        Spacer(Modifier.height(2.dp))
        Text(c.text, style = MaterialTheme.typography.bodyMedium)
        val meta = listOfNotNull(c.published, c.likes?.let { "$it likes" }).joinToString("  ·  ")
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (meta.isNotEmpty()) {
                Text(meta, style = MaterialTheme.typography.bodySmall, color = Color(0xFF909090))
            }
            Spacer(Modifier.width(8.dp))
            TextButton(
                onClick = onLike,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Icon(
                    Icons.Filled.ThumbUp,
                    contentDescription = if (c.liked) stringResource(Res.string.youtube_ui_unlike_comment) else stringResource(Res.string.youtube_ui_like_comment),
                    modifier = Modifier.size(14.dp),
                    tint = if (c.liked) MaterialTheme.colorScheme.primary else Color(0xFF909090),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    if (c.liked) stringResource(Res.string.youtube_ui_liked) else stringResource(Res.string.music_ui_like),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (c.liked) MaterialTheme.colorScheme.primary else Color(0xFF909090),
                )
            }
        }
        val key = c.replyKey
        if (key != null && onReplies != null) {
            val label = c.replyCount?.let { if (it.any(Char::isLetter)) it else "$it replies" } ?: stringResource(Res.string.youtube_ui_replies)
            TextButton(onClick = { onReplies(key) }) { Text(label) }
        }
    }
}

@Composable
private fun Centered(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFB0B0B0))
    }
}
