package com.nuvio.app.youtube

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val YtTab.railIcon: androidx.compose.ui.graphics.vector.ImageVector
    get() = when (this) {
        YtTab.HOME -> Icons.Filled.Home
        YtTab.SUBSCRIPTIONS -> Icons.Rounded.Subscriptions
        YtTab.HISTORY -> Icons.Rounded.History
        YtTab.PLAYLISTS -> Icons.Rounded.VideoLibrary
        YtTab.LIVE -> Icons.Rounded.LiveTv
        YtTab.MUSIC -> Icons.Rounded.LibraryMusic
        YtTab.GAMING -> Icons.Rounded.SportsEsports
        YtTab.NEWS -> Icons.Rounded.Newspaper
        YtTab.SPORTS -> Icons.Rounded.SportsSoccer
        YtTab.SHORTS -> Icons.Rounded.OndemandVideo
        YtTab.CHANNELS -> Icons.Rounded.People
    }

@Composable
internal fun BrowseSections(tabs: List<YtTab>, current: YtTab, rail: Boolean, select: (YtTab) -> Unit) {
    val destinations: @Composable () -> Unit = {
        tabs.forEach { tab ->
            val selected = current == tab
            val shape = RoundedCornerShape(12.dp)
            val colors = MaterialTheme.colorScheme
            Row(
                modifier = (if (rail) Modifier.fillMaxWidth() else Modifier)
                    .clip(shape)
                    .then(if (selected) Modifier.background(colors.secondaryContainer) else Modifier)
                    .selectable(selected = selected, role = Role.Tab, onClick = { select(tab) })
                    .heightIn(min = 48.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (rail) Icon(tab.railIcon, null, Modifier.size(20.dp),
                    tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant)
                Text(stringResource(tab.titleRes), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant)
            }
        }
    }
    if (rail) {
        Column(Modifier.width(168.dp).fillMaxHeight().verticalScroll(rememberScrollState())
            .selectableGroup().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) { destinations() }
    } else {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup()
            .padding(horizontal = 8.dp)) { destinations() }
    }
}

@Composable
internal fun BrowseToolbar(
    account: YouTubeAccountState,
    searching: Boolean,
    canGoBack: Boolean,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onAccount: () -> Unit,
    onSignIn: () -> Unit,
    searchField: @Composable (Modifier) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (canGoBack && !searching) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.action_back)) }
        }
        if (searching) {
            val focus = remember { FocusRequester() }
            searchField(Modifier.weight(1f).focusRequester(focus))
            LaunchedEffect(focus) { focus.requestFocus() }
        } else {
            Text(stringResource(Res.string.compose_settings_page_youtube), Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        IconButton(onClick = onSearch) {
            Icon(if (searching) Icons.Filled.Close else Icons.Filled.Search,
                stringResource(if (searching) Res.string.action_back else Res.string.youtube_ui_search_youtube))
        }
        if (!searching) {
            IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, stringResource(Res.string.compose_settings_page_root)) }
            if (account.signedIn) {
                val name = account.accountName ?: stringResource(Res.string.compose_settings_page_account)
                val avatar = account.accounts.firstOrNull { it.selected }?.avatar
                IconButton(onClick = onAccount, modifier = Modifier.semantics { contentDescription = name }) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center) {
                        Text(name.take(1).uppercase(), color = MaterialTheme.colorScheme.onSecondaryContainer)
                        if (!avatar.isNullOrBlank()) AsyncImage(avatar, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
            } else if (account.checked) {
                TextButton(onClick = onSignIn) { Text(stringResource(Res.string.youtube_sign_in)) }
            }
        }
    }
}
