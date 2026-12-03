package com.nuvio.app.features.settings

import androidx.compose.runtime.Composable
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSUserDefaults
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Implemented by the Swift host, which owns the Google Sign-In session and presentation. */
fun interface DriveTokenCallback {
    fun complete(token: String?, retryable: Boolean)
}

interface GoogleDriveAuthorization {
    fun requestToken(interactive: Boolean, completion: DriveTokenCallback)
}

object GoogleDriveSignInBridge {
    var authorization: GoogleDriveAuthorization? = null
}

private object IosDrivePlatform : DrivePlatform {
    override suspend fun accessToken(interactive: Boolean): String {
        val provider = GoogleDriveSignInBridge.authorization ?: throw DriveAuthorizationRequired()
        return suspendCancellableCoroutine { continuation ->
            provider.requestToken(interactive) { token, retryable ->
                if (retryable) continuation.resumeWithException(IllegalStateException("Google authorization unavailable"))
                else if (token == null) continuation.resumeWithException(DriveAuthorizationRequired())
                else continuation.resume(token)
            }
        }
    }

    override fun read(key: String): String? = NSUserDefaults.standardUserDefaults.stringForKey(key)
    override fun write(key: String, value: String?) {
        if (value == null) NSUserDefaults.standardUserDefaults.removeObjectForKey(key)
        else NSUserDefaults.standardUserDefaults.setObject(value, forKey = key)
    }
}

@Composable
internal actual fun rememberDrivePlatform(): DrivePlatform = IosDrivePlatform
