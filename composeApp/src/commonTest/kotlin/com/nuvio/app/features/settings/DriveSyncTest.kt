package com.nuvio.app.features.settings

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class DriveSyncTest {
    private fun settings(vararg values: Pair<String, String>) =
        JsonObject(values.associate { (key, value) -> key to JsonPrimitive(value) })

    private fun plan(local: JsonObject, remote: JsonObject, base: DriveCheckpoint, choice: DriveChoice? = null) =
        planDriveSync(local, remote, base, local.fingerprints(), remote.fingerprints(), choice)

    @Test
    fun independentEditsAndUnsupportedSectionsSurvive() {
        val initial = settings("home" to "list", "progress" to "12")
        val base = DriveCheckpoint("user", local = initial.fingerprints(), remote = initial.fingerprints())
        val local = settings("home" to "grid", "progress" to "12")
        val remote = settings("home" to "list", "progress" to "30", "plugins" to "full")
        val result = plan(local, remote, base)
        assertTrue(result.conflicts.isEmpty())
        assertEquals(settings("progress" to "30"), result.restore)
        assertEquals(settings("home" to "grid", "progress" to "30", "plugins" to "full"), result.merged)
    }

    @Test
    fun firstConnectionProtectsCloudHistoryAndSupportsExplicitResolution() {
        val local = settings("library" to "empty")
        val remote = settings("library" to "saved")
        val base = DriveCheckpoint("user")
        assertEquals(setOf("library"), plan(local, remote, base).conflicts)
        assertEquals(remote, plan(local, remote, base, DriveChoice.Drive).restore)
        assertEquals(local, plan(local, remote, base, DriveChoice.Device).merged)
    }

    @Test
    fun unchangedPlatformSpecificRepresentationIsNotPushedBack() {
        val local = settings("home" to "normalized", "live" to "off")
        val remote = settings("home" to "original", "live" to "on")
        val base = DriveCheckpoint("user", local = local.fingerprints(), remote = remote.fingerprints())
        assertEquals(remote, plan(local, remote, base).merged)
        assertTrue(plan(local, remote, base).restore.isEmpty())
    }

    @Test
    fun editingSharedPreferencesKeepsOtherPlatformKeysAndPropagatesKnownResets() {
        val local = Json.parseToJsonElement("""{"general":{"downloads":true,"channel":"beta"}}""").jsonObject
        val remote = Json.parseToJsonElement("""{"general":{"downloads":true,"channel":"beta","dns":"custom"}}""").jsonObject
        val base = DriveCheckpoint("user", local = local.fingerprints(), remote = remote.fingerprints(),
            localPreferenceKeys = local.localPreferenceKeys())
        val edit = Json.parseToJsonElement("""{"general":{"downloads":false}}""").jsonObject
        val expected = Json.parseToJsonElement("""{"general":{"downloads":false,"dns":"custom"}}""").jsonObject
        assertEquals(expected, plan(edit, remote, base).merged)
    }

    @Test
    fun rowOrderIsSignificantAndObjectFieldOrderIsNot() {
        val left = Json.parseToJsonElement("""{"home":{"rows":[1,2],"grid":true}}""").jsonObject
        val same = Json.parseToJsonElement("""{"home":{"grid":true,"rows":[1,2]}}""").jsonObject
        val changed = Json.parseToJsonElement("""{"home":{"rows":[2,1],"grid":true}}""").jsonObject
        assertEquals(left.fingerprints(), same.fingerprints())
        assertNotEquals(left.fingerprints(), changed.fingerprints())
    }

    @Test
    fun createsPrivateBackupAndReadsTheSameProfile() = runBlocking {
        val sections = listOf("home", "native_library", "watched_history", "watch_progress", "live_tv_profile")
        val profileData = JsonObject(sections.associateWith { JsonObject(emptyMap()) })
        var uploaded = ""
        val http = HttpClient(MockEngine { request ->
            when (request.method) {
                HttpMethod.Post -> {
                    assertEquals("multipart", request.url.parameters["uploadType"])
                    val parts = request.body.toByteArray().decodeToString().split("\r\n")
                    val metadata = Json.parseToJsonElement(parts.first { it.startsWith("{") }).jsonObject
                    assertEquals("appDataFolder", metadata.getValue("parents").jsonArray.single().jsonObject.getValue("id").jsonPrimitive.content)
                    uploaded = parts.last { it.startsWith("{") }
                    respond("""{"id":"file","etag":"rev"}""")
                }
                else -> {
                    assertEquals("media", request.url.parameters["alt"])
                    assertEquals("rev", request.headers[HttpHeaders.IfMatch])
                    respond(uploaded)
                }
            }
        })
        try {
            val files = GoogleDriveFiles(http)
            val created = files.write("test", null, "profile", profileData)
            assertEquals(profileData, files.read("test", created, "profile"))
        } finally {
            http.close()
        }
    }

    @Test
    fun staleUploadUsesTheObservedRevisionAndPropagatesPreconditionFailure() = runBlocking {
        val http = HttpClient(MockEngine { request ->
            assertEquals(HttpMethod.Put, request.method)
            assertEquals("\"revision-1\"", request.headers[HttpHeaders.IfMatch])
            assertEquals("Bearer test", request.headers[HttpHeaders.Authorization])
            respond("", HttpStatusCode.PreconditionFailed)
        })
        try {
            val error = assertFailsWith<DriveHttpError> {
                GoogleDriveFiles(http).write("test", DriveFile("id", "\"revision-1\""), "profile", settings())
            }
            assertEquals(412, error.code)
        } finally {
            http.close()
        }
    }

    @Test
    fun refusesBackupForAnotherProfileBeforeImport() = runBlocking {
        val http = HttpClient(MockEngine {
            respond("""{"version":1,"profile":"other","settings":{}}""")
        })
        try {
            assertFailsWith<IllegalArgumentException> {
                GoogleDriveFiles(http).read("test", DriveFile("id", "revision"), "expected")
            }
            Unit
        } finally {
            http.close()
        }
    }

    @Test
    fun findsBackupBeyondAnEmptyPage() = runBlocking {
        val http = HttpClient(MockEngine { request ->
            when (request.url.parameters["pageToken"]) {
                null -> respond("""{"nextPageToken":"next"}""")
                "next" -> respond("""{"items":[{"id":"existing","etag":"rev"}]}""")
                else -> error("Unexpected page")
            }
        })
        try {
            assertEquals(DriveFile("existing", "rev"), GoogleDriveFiles(http).find("token", "profile"))
        } finally {
            http.close()
        }
    }

    @Test
    fun anIncompleteOrRepeatingListingIsNeverTreatedAsAMissingBackup() = runBlocking {
        for (body in listOf("""{"incompleteSearch":true}""", """{"nextPageToken":"repeated"}""")) {
            val http = HttpClient(MockEngine { respond(body) })
            try {
                assertFailsWith<IllegalStateException> { GoogleDriveFiles(http).find("token", "profile") }
            } finally {
                http.close()
            }
        }
    }
}
