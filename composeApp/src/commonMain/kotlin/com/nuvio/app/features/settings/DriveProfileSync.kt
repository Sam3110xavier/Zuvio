package com.nuvio.app.features.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.ProfilePinCrypto
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

internal interface DrivePlatform {
    suspend fun accessToken(interactive: Boolean): String
    fun read(key: String): String?
    fun write(key: String, value: String?)
}

@Composable
internal expect fun rememberDrivePlatform(): DrivePlatform

internal data class DriveProfile(val localKey: String, val cloudKey: String) {
    companion object {
        fun from(auth: AuthState, profile: NuvioProfile?): DriveProfile? {
            if (auth !is AuthState.Authenticated || profile == null || profile.userId != auth.userId) return null
            val account = if (auth.isAnonymous) "guest" else "${auth.userId}/${profile.id}"
            return DriveProfile(
                "drive-sync-${auth.userId}-${profile.profileIndex}-${profile.id}",
                ProfilePinCrypto.sha256Hex("$account/${profile.profileIndex}"),
            )
        }
    }

    fun ensureActive() {
        val profile = ProfileRepository.state.value.activeProfile
        check(profile?.profileIndex == ProfileRepository.activeProfileId && from(AuthRepository.state.value, profile) == this)
    }
}

internal enum class DriveStatus { Off, Ready, Syncing, Synced, Choose, Reconnect, Failed, Partial, Missing }
internal class DriveAuthorizationRequired : Exception()

internal val driveProfileSync by lazy {
    DriveSyncCoordinator(
        GoogleDriveFiles(),
        { SettingsConfigTransfer.snapshot(includeCredentials = false, includeProfileData = true) },
        SettingsConfigTransfer::importFromDrive,
        { SettingsConfigTransfer.isImporting.value },
        DriveProfile::ensureActive,
    )
}

internal class DriveSyncCoordinator(
    private val files: GoogleDriveFiles,
    private val snapshot: () -> JsonObject,
    private val restore: suspend (JsonObject, () -> Unit) -> Int,
    private val importing: () -> Boolean,
    private val ensureActive: (DriveProfile) -> Unit,
) {
    private val mutex = Mutex()
    private val states = mutableStateMapOf<DriveProfile, DriveStatus>()
    private val conflicts = mutableMapOf<DriveProfile, DriveFile?>()
    private val json = Json { ignoreUnknownKeys = true }

    fun status(profile: DriveProfile, platform: DrivePlatform): DriveStatus =
        states[profile] ?: if (platform.read(profile.localKey) == null) DriveStatus.Off else DriveStatus.Ready

    fun disconnect(profile: DriveProfile, platform: DrivePlatform) {
        platform.write(profile.localKey, null)
        conflicts.remove(profile)
        states[profile] = DriveStatus.Off
    }

    suspend fun run(
        profile: DriveProfile,
        platform: DrivePlatform,
        interactive: Boolean = false,
        choice: DriveChoice? = null,
    ) {
        if (!mutex.tryLock()) return
        try {
            var link = platform.read(profile.localKey)
            if (link == null && !interactive) return
            states[profile] = DriveStatus.Syncing
            fun checkOwner() {
                ensureActive(profile)
                check(platform.read(profile.localKey) == link)
            }
            checkOwner()
            val token = platform.accessToken(interactive)
            val account = files.account(token)
            checkOwner()
            var base = link?.let { json.decodeFromString<DriveCheckpoint>(it) } ?: DriveCheckpoint(account)
            if (base.account != account) throw DriveAuthorizationRequired()
            if (link == null) {
                link = json.encodeToString(base)
                platform.write(profile.localKey, link)
            }
            val file = files.find(token, profile.cloudKey)
            checkOwner()
            val explicitChoice = choice.takeIf { conflicts.containsKey(profile) && conflicts[profile] == file }
            if (file == null && base.file != null && explicitChoice != DriveChoice.Device) {
                conflicts[profile] = null
                states[profile] = DriveStatus.Missing
                return
            }
            if (file?.id != base.file?.id) base = DriveCheckpoint(account)
            if (importing()) {
                states[profile] = DriveStatus.Ready
                return
            }

            val local = snapshot()
            val hashes = withContext(Dispatchers.Default) { local.fingerprints() }
            checkOwner()
            if (file != null && file == base.file && hashes == base.local) {
                states[profile] = DriveStatus.Synced
                return
            }
            val remote = file?.let { files.read(token, it, profile.cloudKey) } ?: JsonObject(emptyMap())
            val remoteHashes = withContext(Dispatchers.Default) { remote.fingerprints() }
            val plan = planDriveSync(local, remote, base, hashes, remoteHashes, explicitChoice)
            checkOwner()
            if (plan.conflicts.isNotEmpty()) {
                conflicts[profile] = file
                states[profile] = DriveStatus.Choose
                return
            }

            // A playback tick must not starve an unrelated restore. Its captured hash
            // stays in the checkpoint so the next pass still sees the newer position.
            val current = if (plan.restore.isEmpty()) local else snapshot()
            if (importing() || plan.restore.keys.any { current[it] != local[it] }) {
                states[profile] = DriveStatus.Ready
                return
            }
            var preferenceKeys = local.localPreferenceKeys()
            val localHashes = if (plan.restore.isEmpty()) hashes else {
                val failures = restore(plan.restore, ::checkOwner)
                if (failures != 0) {
                    states[profile] = DriveStatus.Partial
                    return
                }
                checkOwner()
                val restored = snapshot()
                preferenceKeys += restored.localPreferenceKeys().filterKeys(plan.restore::containsKey)
                hashes + withContext(Dispatchers.Default) {
                    JsonObject(restored.filterKeys(plan.restore::containsKey)).fingerprints()
                }
            }
            checkOwner()
            val savedFile = if (file == null || plan.merged != remote) {
                files.write(token, file, profile.cloudKey, plan.merged)
            } else file
            val savedHashes = withContext(Dispatchers.Default) { plan.merged.fingerprints() }
            checkOwner()
            val checkpoint = DriveCheckpoint(account, savedFile, localHashes, savedHashes, preferenceKeys)
            platform.write(profile.localKey, json.encodeToString(checkpoint))
            conflicts.remove(profile)
            states[profile] = DriveStatus.Synced
        } catch (cancelled: CancellationException) {
            states.remove(profile)
            throw cancelled
        } catch (_: DriveAuthorizationRequired) {
            states[profile] = DriveStatus.Reconnect
        } catch (error: DriveHttpError) {
            states[profile] = when (error.code) {
                401 -> DriveStatus.Reconnect
                412 -> DriveStatus.Ready
                else -> DriveStatus.Failed
            }
        } catch (_: Exception) {
            states[profile] = DriveStatus.Failed
        } finally {
            mutex.unlock()
        }
    }

    fun clearAccountState() {
        conflicts.clear()
        states.clear()
    }
}
