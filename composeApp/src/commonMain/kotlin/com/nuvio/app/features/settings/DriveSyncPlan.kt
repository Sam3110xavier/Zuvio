package com.nuvio.app.features.settings

import com.nuvio.app.features.profiles.ProfilePinCrypto
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

internal enum class DriveChoice { Device, Drive }

@Serializable
internal data class DriveCheckpoint(
    val account: String,
    val file: DriveFile? = null,
    val local: Map<String, String> = emptyMap(),
    val remote: Map<String, String> = emptyMap(),
    val localPreferenceKeys: Map<String, Set<String>> = emptyMap(),
)

internal data class DrivePlan(val merged: JsonObject, val restore: JsonObject, val conflicts: Set<String>)

internal fun JsonObject.fingerprints(): Map<String, String> = mapValues { (_, value) ->
    ProfilePinCrypto.sha256Hex(value.canonical().toString())
}

// These exporters omit unset and unsupported preference keys on each platform.
private val sparsePreferenceSections = setOf("general", "player", "theme")

internal fun JsonObject.localPreferenceKeys(): Map<String, Set<String>> =
    sparsePreferenceSections.mapNotNull { key -> (get(key) as? JsonObject)?.let { key to it.keys } }.toMap()

private fun JsonElement.canonical(): JsonElement = when (this) {
    is JsonObject -> JsonObject(keys.sorted().associateWith { getValue(it).canonical() })
    is JsonArray -> JsonArray(map { it.canonical() })
    else -> this
}

internal fun planDriveSync(
    local: JsonObject,
    remote: JsonObject,
    base: DriveCheckpoint,
    localHashes: Map<String, String>,
    remoteHashes: Map<String, String>,
    choice: DriveChoice?,
): DrivePlan {
    val merged = remote.toMutableMap()
    val restore = mutableMapOf<String, JsonElement>()
    val conflicts = mutableSetOf<String>()
    // Entries unavailable on this distribution (e.g. plugins) stay in Drive.
    for ((key, value) in local) {
        val other = remote[key]
        if (other == null || value == other) {
            merged[key] = value
            continue
        }
        val localChanged = localHashes[key] != base.local[key]
        val remoteChanged = remoteHashes[key] != base.remote[key]
        when {
            localChanged && remoteChanged && choice == null -> conflicts += key
            localChanged && (!remoteChanged || choice == DriveChoice.Device) -> {
                merged[key] = if (key in sparsePreferenceSections && other is JsonObject && value is JsonObject) {
                    JsonObject((other - base.localPreferenceKeys[key].orEmpty()) + value)
                } else value
            }
            remoteChanged -> restore[key] = other
        }
    }
    return DrivePlan(JsonObject(merged), JsonObject(restore), conflicts)
}
