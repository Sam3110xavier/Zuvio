package com.nuvio.app

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun oneTubeLiveTvMenu(onTabSelected: (AppScreenTab) -> Unit): () -> Unit {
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
            NuvioBottomSheetActionRow(
                title = stringResource(Res.string.compose_nav_live_tv),
                icon = Icons.Filled.Tv,
                onClick = {
                    open = false
                    onTabSelected(AppScreenTab.LiveTv)
                },
                trailingContent = {
                    if (tv.hasPlaylist) {
                        TextButton(onClick = {
                            LiveTvRepository.setNavigationEnabled(!tv.isNavigationEnabled)
                        }) {
                            Text(stringResource(if (tv.isNavigationEnabled) Res.string.onetube_unpin else Res.string.onetube_pin))
                        }
                    } else {
                        Text(stringResource(Res.string.onetube_setup))
                    }
                },
            )
        }
    }
    return { open = true }
}
