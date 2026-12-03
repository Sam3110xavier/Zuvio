package com.nuvio.app.features.settings

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class DriveSyncCoordinatorTest {
    private val profile = DriveProfile("local-profile", "cloud-profile")
    private val initial = Json.parseToJsonElement(
        """{"home":{"layout":"row"},"installed_addons":[],"live_tv_profile":{},"native_library":[],
           "watch_progress":[],"watched_history":{}}"""
    ).jsonObject

    private fun JsonObject.with(key: String, json: String) = JsonObject(this + (key to Json.parseToJsonElement(json)))

    private class Device(var settings: JsonObject) : DrivePlatform {
        var stored: String? = null
        var active = true
        var failNextRead = false
        override suspend fun accessToken(interactive: Boolean) = "token"
        override fun read(key: String): String? {
            if (failNextRead) {
                failNextRead = false
                error("Storage unavailable")
            }
            return stored
        }
        override fun write(key: String, value: String?) { stored = value }

        fun coordinator(http: HttpClient) = DriveSyncCoordinator(
            GoogleDriveFiles(http), { settings }, { sections, checkOwner ->
                checkOwner()
                settings = JsonObject(settings + sections)
                0
            }, { false }, { check(active) },
        )
    }

    private class Cloud {
        var account = "account"
        var content: String? = null
        var revision = 0
        var onDownload: () -> Unit = {}
        var onWrite: () -> Unit = {}
        private fun metadata() = """{"id":"backup","etag":"$revision"}"""
        val http = HttpClient(MockEngine { request ->
            when {
                request.url.encodedPath.endsWith("/about") -> respond("""{"user":{"permissionId":"$account"}}""")
                request.method == HttpMethod.Get && request.url.encodedPath.endsWith("/files") ->
                    respond(if (content == null) "{}" else """{"items":[${metadata()}]}""")
                request.method == HttpMethod.Get -> {
                    onDownload()
                    respond(checkNotNull(content))
                }
                else -> {
                    val body = request.body.toByteArray().decodeToString()
                    content = when (request.method) {
                        HttpMethod.Post -> {
                            check(content == null)
                            body.split("\r\n").last { it.startsWith("{") }
                        }
                        HttpMethod.Put -> {
                            assertEquals(revision.toString(), request.headers[HttpHeaders.IfMatch])
                            body
                        }
                        else -> error("Unexpected request")
                    }
                    revision++
                    onWrite()
                    respond(metadata())
                }
            }
        })
        fun saved() = Json.decodeFromString<DriveBackup>(checkNotNull(content)).settings
    }

    @Test
    fun twoDevicesRestoreAndPropagateSectionEditsAndRemovals() = runBlocking {
        val cloud = Cloud()
        try {
            val populated = initial.with("installed_addons", """[{"url":"a","enabled":false}]""")
                .with("native_library", """[{"id":"film"}]""")
                .with("live_tv_profile", """{"favorites":["channel"]}""")
                .with("watch_progress", """[{"position":17}]""")
            val first = Device(populated)
            val second = Device(initial)
            val a = first.coordinator(cloud.http)
            val b = second.coordinator(cloud.http)
            a.run(profile, first, interactive = true)
            assertEquals(populated, cloud.saved())
            b.run(profile, second, interactive = true)
            assertEquals(DriveStatus.Choose, b.status(profile, second))
            assertEquals(initial, second.settings)
            b.run(profile, second, choice = DriveChoice.Drive)
            assertEquals(populated, second.settings)
            assertEquals(1, cloud.revision)
            second.settings = second.settings.with("installed_addons", "[]")
            b.run(profile, second)
            first.settings = first.settings.with("home", """{"layout":"grid"}""")
            a.run(profile, first)
            b.run(profile, second)
            assertEquals(populated.with("installed_addons", "[]").with("home", """{"layout":"grid"}"""), cloud.saved())
            assertEquals(cloud.saved(), second.settings)
            assertEquals(cloud.saved(), first.settings)
            assertEquals(3, cloud.revision)
        } finally {
            cloud.http.close()
        }
    }

    @Test
    fun playbackDuringDownloadDoesNotBlockHomeRestoreOrLoseTheNewPosition() = runBlocking {
        val cloud = Cloud()
        try {
            val device = Device(initial)
            val sync = device.coordinator(cloud.http)
            sync.run(profile, device, interactive = true)
            val next = initial.with("home", """{"layout":"grid"}""")
            cloud.content = Json.encodeToString(DriveBackup(1, profile.cloudKey, next))
            cloud.revision++
            cloud.onDownload = { device.settings = device.settings.with("watch_progress", "[42]") }
            sync.run(profile, device)
            assertEquals(next.with("watch_progress", "[42]"), device.settings)
            assertEquals(2, cloud.revision)
            cloud.onDownload = {}
            sync.run(profile, device)
            assertEquals(device.settings, cloud.saved())
            assertEquals(3, cloud.revision)
        } finally {
            cloud.http.close()
        }
    }

    @Test
    fun localEditOfARestoreTargetTriggersAReplanAndConflict() = runBlocking {
        val cloud = Cloud()
        try {
            val device = Device(initial)
            val sync = device.coordinator(cloud.http)
            sync.run(profile, device, interactive = true)
            val next = initial.with("home", """{"layout":"grid"}""")
            cloud.content = Json.encodeToString(DriveBackup(1, profile.cloudKey, next))
            cloud.revision++
            cloud.onDownload = { device.settings = initial.with("home", """{"layout":"list"}""") }
            sync.run(profile, device)
            assertEquals(DriveStatus.Ready, sync.status(profile, device))
            sync.run(profile, device)
            assertEquals(DriveStatus.Choose, sync.status(profile, device))
            assertEquals(next, cloud.saved())
            assertEquals(initial.with("home", """{"layout":"list"}"""), device.settings)
        } finally {
            cloud.http.close()
        }
    }

    @Test
    fun storageFailureCanRetryAndAnAccountChangeCannotOverwriteTheBackup() = runBlocking {
        val cloud = Cloud()
        try {
            val device = Device(initial)
            val sync = device.coordinator(cloud.http)
            device.failNextRead = true
            sync.run(profile, device, interactive = true)
            assertEquals(DriveStatus.Failed, sync.status(profile, device))
            sync.run(profile, device, interactive = true)
            assertEquals(DriveStatus.Synced, sync.status(profile, device))
            cloud.account = "different"
            device.settings = initial.with("watch_progress", "[100]")
            sync.run(profile, device)
            assertEquals(DriveStatus.Reconnect, sync.status(profile, device))
            assertEquals(initial, cloud.saved())
        } finally {
            cloud.http.close()
        }
    }

    @Test
    fun profileSwitchDuringDownloadAndLinkRemovalDuringUploadAreRespected() = runBlocking {
        val cloud = Cloud()
        try {
            val device = Device(initial)
            val sync = device.coordinator(cloud.http)
            sync.run(profile, device, interactive = true)
            val prior = device.stored
            val next = initial.with("home", """{"layout":"grid"}""")
            cloud.content = Json.encodeToString(DriveBackup(1, profile.cloudKey, next))
            cloud.revision++
            cloud.onDownload = { device.active = false }
            sync.run(profile, device)
            assertEquals(initial, device.settings)
            assertEquals(prior, device.stored)
            cloud.onDownload = {}
            device.active = true
            device.settings = initial.with("watch_progress", "[100]")
            cloud.onWrite = { device.stored = null }
            sync.run(profile, device)
            assertNull(device.stored)
        } finally {
            cloud.http.close()
        }
    }
}
