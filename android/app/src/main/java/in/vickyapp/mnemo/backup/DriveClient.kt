package `in`.vickyapp.mnemo.backup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.coroutineContext

/** Hands out Google access tokens. A token that Drive refused is asked for again with [forceRefresh]. */
fun interface DriveTokenProvider {
    suspend fun token(forceRefresh: Boolean): String
}

/**
 * Google Drive REST v3 over `HttpURLConnection`, limited to the app's own `appDataFolder` (scope `drive.appdata`).
 * No Google API client library. It never logs: not tokens, not file names, not content.
 *
 * It never uses PATCH (Android's HttpURLConnection refuses it): replacing a file is creating the new one and then
 * deleting the old one, which the engine's write order tolerates by design.
 */
class DriveClient(
    private val tokens: DriveTokenProvider,
    private val baseUrl: String = "https://www.googleapis.com",
    /** Called before every request; throws to stop a transfer that must not run (Wi-Fi only on a metered network). */
    private val beforeRequest: () -> Unit = {},
    private val pause: suspend (millis: Long) -> Unit = { delay(it) },
) : BackupStorage {

    override suspend fun list(): List<RemoteFile> {
        val files = mutableListOf<RemoteFile>()
        var pageToken: String? = null
        do {
            val query = buildString {
                append("spaces=appDataFolder&pageSize=1000&fields=").append(encode("nextPageToken,files($FILE_FIELDS)"))
                pageToken?.let { append("&pageToken=").append(encode(it)) }
            }
            val body = send("GET", "$baseUrl/drive/v3/files?$query")
            val page = try {
                BackupJson.decodeFromString(ListResponse.serializer(), body.toString(Charsets.UTF_8))
            } catch (_: Exception) {
                throw BackupError.Corrupt
            }
            files += page.files.map(DriveFile::toRemote)
            pageToken = page.nextPageToken
        } while (pageToken != null)
        return files
    }

    override suspend fun download(file: RemoteFile): ByteArray =
        send("GET", "$baseUrl/drive/v3/files/${encode(file.id)}?alt=media")

    override suspend fun upload(name: String, data: ByteArray, replacing: RemoteFile?): RemoteFile {
        // A new file names its parent, the app's hidden folder.
        val metadata = JsonObject(mapOf("name" to JsonPrimitive(name), "parents" to JsonArray(listOf(JsonPrimitive("appDataFolder")))))
        val boundary = "mnemo-${UUID.randomUUID()}"
        val body = ByteArrayOutputStream(data.size + 512).apply {
            write("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n".toByteArray())
            write(metadata.toString().toByteArray(Charsets.UTF_8))
            write("\r\n--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray())
            write(data)
            write("\r\n--$boundary--".toByteArray())
        }.toByteArray()
        val response = send(
            "POST",
            "$baseUrl/upload/drive/v3/files?uploadType=multipart&fields=${encode(FILE_FIELDS)}",
            body = body,
            contentType = "multipart/related; boundary=$boundary",
        )
        val created = try {
            BackupJson.decodeFromString(DriveFile.serializer(), response.toString(Charsets.UTF_8)).toRemote()
        } catch (_: Exception) {
            throw BackupError.Corrupt
        }
        // The new file is in place; only now does the one it replaces go.
        if (replacing != null && replacing.id != created.id) delete(replacing)
        return created
    }

    override suspend fun delete(file: RemoteFile) {
        try {
            send("DELETE", "$baseUrl/drive/v3/files/${encode(file.id)}")
        } catch (e: BackupError.Drive) {
            if (e.status != 404) throw e // already gone is what was asked for
        }
    }

    // ---- transport ----

    /**
     * One request with a bearer token. A 401 is tried once more with a fresh token, and busy servers and dropped
     * connections are retried a few times with a growing pause.
     */
    private suspend fun send(method: String, url: String, body: ByteArray? = null, contentType: String? = null): ByteArray {
        var attempt = 0
        var refreshed = false
        while (true) {
            attempt++
            coroutineContext.ensureActive()
            beforeRequest()
            val token = tokens.token(forceRefresh = refreshed)
            try {
                val reply = withContext(Dispatchers.IO) { execute(method, url, token, body, contentType) }
                when {
                    reply.status in 200..299 -> return reply.body
                    reply.status == 401 && !refreshed -> refreshed = true
                    reply.status == 401 -> throw BackupError.NotSignedIn
                    reply.status == 403 && reply.body.toString(Charsets.UTF_8).contains("insufficient", ignoreCase = true) ->
                        throw BackupError.DriveAccessNotGranted
                    reply.status in BUSY && attempt < MAX_ATTEMPTS -> pause(attempt * 1000L)
                    else -> throw BackupError.Drive(reply.status)
                }
            } catch (e: IOException) {
                if (attempt >= MAX_ATTEMPTS) throw BackupError.Network
                pause(attempt * 1000L)
            }
        }
    }

    private class Reply(val status: Int, val body: ByteArray)

    private fun execute(method: String, url: String, token: String, body: ByteArray?, contentType: String?): Reply {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                contentType?.let { connection.setRequestProperty("Content-Type", it) }
                connection.outputStream.use { it.write(body) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            return Reply(status, stream?.use { it.readBytes() } ?: ByteArray(0))
        } finally {
            connection.disconnect()
        }
    }

    // ---- wire types ----

    @Serializable
    private class ListResponse(val files: List<DriveFile> = emptyList(), val nextPageToken: String? = null)

    @Serializable
    private class DriveFile(
        val id: String,
        val name: String,
        val size: String? = null,
        val sha256Checksum: String? = null,
        val modifiedTime: String? = null,
    ) {
        fun toRemote() = RemoteFile(
            id = id,
            name = name,
            size = size?.toLongOrNull(),
            sha256 = sha256Checksum?.lowercase(),
            modifiedAt = modifiedTime?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
        )
    }

    private companion object {
        const val FILE_FIELDS = "id,name,size,sha256Checksum,modifiedTime"
        const val MAX_ATTEMPTS = 4
        const val CONNECT_TIMEOUT_MS = 20_000
        const val READ_TIMEOUT_MS = 60_000
        val BUSY = setOf(429, 500, 502, 503, 504)

        fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    }
}
