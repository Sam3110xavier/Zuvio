package com.nuvio.app.features.settings

import android.app.Activity
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.Scopes
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private class DriveConsent {
    var pending: CompletableDeferred<String>? = null
}

@Composable
internal actual fun rememberDrivePlatform(): DrivePlatform {
    val context = LocalContext.current
    val client = remember(context) { Identity.getAuthorizationClient(context) }
    val consent = remember { DriveConsent() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val pending = consent.pending ?: return@rememberLauncherForActivityResult
        val intent = result.data
        if (result.resultCode != Activity.RESULT_OK || intent == null) {
            pending.completeExceptionally(DriveAuthorizationRequired())
        } else {
            runCatching { requireNotNull(client.getAuthorizationResultFromIntent(intent).accessToken) }
                .onSuccess { pending.complete(it) }
                .onFailure { pending.completeExceptionally(it) }
        }
    }
    return remember(context, launcher) {
        object : DrivePlatform {
            private val prefs = context.getSharedPreferences("zuvio_drive_sync", Context.MODE_PRIVATE)

            override suspend fun accessToken(interactive: Boolean): String {
                val request = AuthorizationRequest.builder()
                    .setRequestedScopes(listOf(Scope(Scopes.DRIVE_APPFOLDER)))
                    .build()
                val result = suspendCancellableCoroutine<com.google.android.gms.auth.api.identity.AuthorizationResult> { continuation ->
                    client.authorize(request)
                        .addOnSuccessListener { continuation.resume(it) }
                        .addOnFailureListener { continuation.resumeWithException(it) }
                        .addOnCanceledListener { continuation.resumeWithException(DriveAuthorizationRequired()) }
                }
                result.accessToken?.let { return it }
                val resolution = result.pendingIntent ?: throw DriveAuthorizationRequired()
                if (!interactive) throw DriveAuthorizationRequired()
                val pending = CompletableDeferred<String>()
                consent.pending = pending
                return try {
                    launcher.launch(IntentSenderRequest.Builder(resolution).build())
                    pending.await()
                } finally {
                    consent.pending = null
                }
            }

            override fun read(key: String): String? = prefs.getString(key, null)
            override fun write(key: String, value: String?) {
                prefs.edit().putString(key, value).apply()
            }
        }
    }
}
