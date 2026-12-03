package com.nuvio.app.features.settings

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DriveSyncEffect(profile: DriveProfile) {
    val platform = rememberDrivePlatform()
    val started = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.STARTED)
    val enabled = driveProfileSync.status(profile, platform) != DriveStatus.Off && platform.read(profile.localKey) != null
    LaunchedEffect(profile, enabled, started) {
        if (!enabled || !started) return@LaunchedEffect
        while (true) {
            when (driveProfileSync.status(profile, platform)) {
                DriveStatus.Ready, DriveStatus.Synced, DriveStatus.Failed, DriveStatus.Partial ->
                    driveProfileSync.run(profile, platform)
                else -> Unit
            }
            delay(60_000)
        }
    }
}

@Composable
internal fun GoogleDriveSettings(isTablet: Boolean) {
    val auth by AuthRepository.state.collectAsStateWithLifecycle()
    val profiles by ProfileRepository.state.collectAsStateWithLifecycle()
    val profile = remember(auth, profiles.activeProfile) { DriveProfile.from(auth, profiles.activeProfile) } ?: return
    val platform = rememberDrivePlatform()
    val state = driveProfileSync.status(profile, platform)
    val connected = platform.read(profile.localKey) != null
    val scope = rememberCoroutineScope()
    val description = when (state) {
        DriveStatus.Off -> Res.string.drive_sync_consent
        DriveStatus.Ready -> Res.string.drive_sync_ready
        DriveStatus.Syncing -> Res.string.drive_sync_busy
        DriveStatus.Synced -> Res.string.drive_sync_done
        DriveStatus.Choose -> Res.string.drive_sync_conflict
        DriveStatus.Missing -> Res.string.drive_sync_missing
        DriveStatus.Reconnect -> Res.string.drive_sync_reconnect
        DriveStatus.Failed -> Res.string.drive_sync_failed
        DriveStatus.Partial -> Res.string.drive_sync_partial
    }
    SettingsNavigationRow(
        title = stringResource(Res.string.drive_sync_title),
        description = stringResource(description),
        enabled = state != DriveStatus.Syncing && state != DriveStatus.Choose && state != DriveStatus.Missing,
        isTablet = isTablet,
        onClick = { scope.launch { driveProfileSync.run(profile, platform, interactive = !connected || state == DriveStatus.Reconnect) } },
    )
    if (state == DriveStatus.Choose || state == DriveStatus.Missing) {
        if (state == DriveStatus.Choose) {
            SettingsNavigationRow(title = stringResource(Res.string.drive_sync_use_cloud), description = null, isTablet = isTablet) {
                scope.launch { driveProfileSync.run(profile, platform, choice = DriveChoice.Drive) }
            }
        }
        SettingsNavigationRow(title = stringResource(Res.string.drive_sync_use_device), description = null, isTablet = isTablet) {
            scope.launch { driveProfileSync.run(profile, platform, choice = DriveChoice.Device) }
        }
    }
    if (connected) {
        SettingsNavigationRow(
            title = stringResource(Res.string.drive_sync_disconnect), description = null, isTablet = isTablet,
            enabled = state != DriveStatus.Syncing,
        ) { driveProfileSync.disconnect(profile, platform) }
    }
    SettingsGroupDivider(isTablet = isTablet)
}
