package com.nuvio.app

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material.icons.filled.PlayCircle
import com.nuvio.app.features.youtube.YouTubeHost
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.features.livetv.LiveTvRepository
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal val AppScreenTab.isHomeSection: Boolean
    get() = this == AppScreenTab.Home || this == AppScreenTab.YouTube ||
        (this == AppScreenTab.LiveTv && YouTubeHost.available)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun homeSectionsMenu(onTabSelected: (AppScreenTab) -> Unit): (() -> Unit)? {
    if (!YouTubeHost.available) return null
    var open by remember { mutableStateOf(false) }
    if (open) {
        val tv by LiveTvRepository.uiState.collectAsStateWithLifecycle()
        NuvioModalBottomSheet(
            onDismissRequest = { open = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Text(
                stringResource(Res.string.onetube_more_sections),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                style = MaterialTheme.typography.titleMedium,
            )
            if (YouTubeHost.visible) {
                NuvioBottomSheetActionRow(
                    title = stringResource(Res.string.compose_settings_page_youtube),
                    icon = Icons.Filled.PlayCircle,
                    onClick = {
                        open = false
                        onTabSelected(AppScreenTab.YouTube)
                    },
                )
            }
            NuvioBottomSheetActionRow(
                title = stringResource(Res.string.compose_nav_live_tv),
                icon = Icons.Filled.Tv,
                onClick = {
                    open = false
                    onTabSelected(AppScreenTab.LiveTv)
                },
                trailingContent = {
                    if (!tv.hasPlaylist) Text(stringResource(Res.string.onetube_setup))
                },
            )
        }
    }
    return { open = true }
}
