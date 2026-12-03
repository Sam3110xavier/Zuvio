package com.nuvio.app.features.settings

import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.core.network.readBoundedResponseBody
import io.ktor.client.HttpClient
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid

@Serializable
internal data class DriveFile(val id: String, val etag: String)

@Serializable
internal data class DriveBackup(val version: Int, val profile: String, val settings: JsonObject)

// Drive v2 exposes file ETags, including on uploads. A stale writer must re-read and reconcile.
internal class GoogleDriveFiles(private val http: HttpClient = createApiHttpClient()) {
    private val api = "https://www.googleapis.com/drive/v2"
    private val upload = "https://www.googleapis.com/upload/drive/v2/files"
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun account(token: String): String {
        val result = http.get("$api/about") {
            bearerAuth(token)
            parameter("fields", "user(permissionId)")
        }.readJson()
        return result.getValue("user").jsonObject.getValue("permissionId").jsonPrimitive.content
    }

    suspend fun find(token: String, profile: String): DriveFile? {
        val result = http.get("$api/files") {
            bearerAuth(token)
            parameter("spaces", "appDataFolder")
            parameter("q", "title = 'zuvio-$profile.json' and trashed = false")
            parameter("fields", "items(id,etag),nextPageToken")
            // Concurrent first uploads converge on the oldest file. The other device
            // will see a new file identity and resolve its copy before writing again.
            parameter("orderBy", "createdDate")
            parameter("maxResults", 1)
        }.readJson()
        return result.getValue("items").jsonArray.firstOrNull()?.let { json.decodeFromJsonElement<DriveFile>(it) }
    }

    suspend fun read(token: String, file: DriveFile, profile: String): JsonObject {
        val response = http.get("$api/files/${file.id}") {
            bearerAuth(token)
            header(HttpHeaders.IfMatch, file.etag)
            parameter("alt", "media")
        }
        val backup = json.decodeFromJsonElement<DriveBackup>(response.readJson())
        require(backup.version == 1 && backup.profile == profile)
        require(listOf("home", "native_library", "watched_history", "watch_progress", "live_tv_profile").all(backup.settings::containsKey))
        return backup.settings
    }

    @OptIn(kotlin.uuid.ExperimentalUuidApi::class)
    suspend fun write(token: String, file: DriveFile?, profile: String, settings: JsonObject): DriveFile {
        val content = json.encodeToString(DriveBackup(1, profile, settings))
        require(content.encodeToByteArray().size <= com.nuvio.app.core.network.API_RESPONSE_MAX_BYTES)
        val response = if (file == null) {
            val boundary = "zuvio-${Uuid.random()}"
            val metadata = buildJsonObject {
                put("title", "zuvio-$profile.json")
                put("mimeType", "application/json")
                put("parents", buildJsonArray { add(buildJsonObject { put("id", "appDataFolder") }) })
            }
            http.post(upload) {
                bearerAuth(token)
                parameter("uploadType", "multipart")
                parameter("fields", "id,etag")
                contentType(ContentType.parse("multipart/related; boundary=$boundary"))
                setBody("--$boundary\r\nContent-Type: application/json\r\n\r\n$metadata\r\n" +
                    "--$boundary\r\nContent-Type: application/json\r\n\r\n$content\r\n--$boundary--\r\n")
            }
        } else {
            http.put("$upload/${file.id}") {
                bearerAuth(token)
                header(HttpHeaders.IfMatch, file.etag)
                parameter("uploadType", "media")
                parameter("fields", "id,etag")
                contentType(ContentType.Application.Json)
                setBody(content)
            }
        }
        return json.decodeFromJsonElement(response.readJson())
    }

    private suspend fun HttpResponse.readJson(): JsonObject {
        if (!status.isSuccess()) throw DriveHttpError(status.value)
        return json.parseToJsonElement(readBoundedResponseBody(bodyAsChannel(), contentLength())).jsonObject
    }
}

internal class DriveHttpError(val code: Int) : Exception("Google Drive HTTP $code")
