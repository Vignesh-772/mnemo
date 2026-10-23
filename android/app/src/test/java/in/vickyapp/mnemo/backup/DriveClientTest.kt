package `in`.vickyapp.mnemo.backup

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

/**
 * The Drive client against a local stand-in for the three Drive endpoints it uses. It cannot prove Google agrees, but it
 * pins what the client sends: the folder, the scope's token, the multipart shape, the paging, the retries.
 */
class DriveClientTest {
    private class Request(val method: String, val path: String, val query: String, val headers: Map<String, String>, val body: ByteArray)
    private class Reply(val status: Int, val body: ByteArray = ByteArray(0))

    private lateinit var server: HttpServer
    private val requests = mutableListOf<Request>()
    private var respond: (Request) -> Reply = { Reply(404) }
    private val tokenCalls = mutableListOf<Boolean>()
    private val pauses = mutableListOf<Long>()

    private val baseUrl get() = "http://127.0.0.1:${server.address.port}"

    private fun client(before: () -> Unit = {}) = DriveClient(
        tokens = { forceRefresh -> tokenCalls += forceRefresh; if (forceRefresh) "fresh-token" else "token-1" },
        baseUrl = baseUrl,
        beforeRequest = before,
        pause = { pauses += it },
    )

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange: HttpExchange ->
            val request = Request(
                exchange.requestMethod, exchange.requestURI.path, exchange.requestURI.rawQuery.orEmpty(),
                exchange.requestHeaders.entries.associate { it.key.lowercase() to it.value.first() }, exchange.requestBody.readBytes(),
            )
            requests += request
            val reply = respond(request)
            exchange.sendResponseHeaders(reply.status, if (reply.body.isEmpty() && reply.status == 204) -1 else reply.body.size.toLong())
            if (reply.body.isNotEmpty()) exchange.responseBody.use { it.write(reply.body) }
            exchange.close()
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun json(text: String, status: Int = 200) = Reply(status, text.toByteArray())

    @Test
    fun `listing asks for the app folder only, follows the pages and reads the fields`() = runBlocking {
        respond = { request ->
            if ("pageToken=next-page" in request.query) {
                json("""{"files":[{"id":"b","name":"mnemo-entries.bin","size":"2048","sha256Checksum":"ABCDEF","modifiedTime":"2026-10-24T10:00:00.500Z"}]}""")
            } else {
                json("""{"nextPageToken":"next-page","files":[{"id":"a","name":"mnemo-backup.json","size":"300","modifiedTime":"2026-10-24T09:00:00Z"}]}""")
            }
        }
        val files = client().list()

        assertEquals(listOf("a", "b"), files.map { it.id })
        assertEquals(300L, files[0].size)
        assertEquals("a checksum is compared lower-case", "abcdef", files[1].sha256)
        assertEquals(java.time.Instant.parse("2026-10-24T10:00:00.500Z").toEpochMilli(), files[1].modifiedAt)
        assertTrue("only the app's hidden folder", requests.all { "spaces=appDataFolder" in it.query })
        assertEquals("Bearer token-1", requests[0].headers["authorization"])
        assertTrue(requests.all { it.method == "GET" && it.path == "/drive/v3/files" })
    }

    @Test
    fun `an upload is one multipart request into the app folder, carrying the exact bytes`() = runBlocking {
        respond = { json("""{"id":"new-id","name":"audio-x.bin","size":"256","modifiedTime":"2026-10-24T10:00:00Z"}""") }
        val data = ByteArray(256) { it.toByte() } // every byte value, so any text-mode mangling would show
        val created = client().upload("audio-x.bin", data)

        val request = requests.single()
        assertEquals("POST", request.method)
        assertEquals("/upload/drive/v3/files", request.path)
        assertTrue(request.query.contains("uploadType=multipart"))
        val contentType = request.headers.getValue("content-type")
        assertTrue(contentType.startsWith("multipart/related; boundary="))
        val boundary = contentType.substringAfter("boundary=")

        val body = String(request.body, Charsets.ISO_8859_1)
        val parts = body.split("--$boundary").filter { it.isNotBlank() && it.trim() != "--" }
        assertEquals(2, parts.size)
        val metadata = parts[0].substringAfter("\r\n\r\n").trim()
        assertEquals("""{"name":"audio-x.bin","parents":["appDataFolder"]}""", metadata)
        val media = parts[1].substringAfter("\r\n\r\n").removeSuffix("\r\n")
        assertArrayEquals("the blob, byte for byte", data, media.toByteArray(Charsets.ISO_8859_1))
        assertEquals("new-id", created.id)
        assertEquals(256L, created.size)
    }

    @Test
    fun `replacing a file creates the new one first and only then deletes the old one, without PATCH`() = runBlocking {
        respond = { request -> if (request.method == "POST") json("""{"id":"new-id","name":"mnemo-backup.json"}""") else Reply(204) }
        client().upload("mnemo-backup.json", "x".toByteArray(), replacing = RemoteFile("old-id", "mnemo-backup.json"))

        assertEquals(listOf("POST", "DELETE"), requests.map { it.method })
        assertEquals("/drive/v3/files/old-id", requests[1].path)
        assertFalse(requests.any { it.method == "PATCH" })
    }

    @Test
    fun `a download asks for the media`() = runBlocking {
        respond = { Reply(200, byteArrayOf(1, 2, 3, 4)) }
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), client().download(RemoteFile("file-9", "x")))
        assertEquals("/drive/v3/files/file-9", requests.single().path)
        assertEquals("alt=media", requests.single().query)
    }

    @Test
    fun `deleting something already gone is fine, and any other refusal is reported`() = runBlocking {
        respond = { Reply(404) }
        client().delete(RemoteFile("gone", "x"))

        respond = { Reply(500) }
        assertEquals(BackupError.Drive(500), assertThrows(BackupError::class.java) { runBlocking { client().delete(RemoteFile("x", "x")) } })
    }

    @Test
    fun `a rejected token is replaced once and the request is repeated`() = runBlocking {
        var first = true
        respond = { if (first) { first = false; Reply(401) } else json("""{"files":[]}""") }
        assertEquals(emptyList<RemoteFile>(), client().list())
        assertEquals(listOf(false, true), tokenCalls)
        assertEquals("Bearer fresh-token", requests.last().headers["authorization"])
    }

    @Test
    fun `a token rejected twice means the person has to connect again`() = runBlocking {
        respond = { Reply(401) }
        assertEquals(BackupError.NotSignedIn, assertThrows(BackupError::class.java) { runBlocking { client().list() } })
        assertEquals(2, requests.size)
    }

    @Test
    fun `a missing permission is its own error`() = runBlocking {
        respond = { json("""{"error":{"errors":[{"reason":"insufficientPermissions"}]}}""", 403) }
        assertEquals(BackupError.DriveAccessNotGranted, assertThrows(BackupError::class.java) { runBlocking { client().list() } })
    }

    @Test
    fun `a busy server is retried with a growing pause`() = runBlocking {
        var calls = 0
        respond = { if (++calls < 3) Reply(503) else json("""{"files":[]}""") }
        client().list()
        assertEquals(3, requests.size)
        assertEquals(listOf(1000L, 2000L), pauses)
    }

    @Test
    fun `a server that stays busy ends in an error after a few tries`() = runBlocking {
        respond = { Reply(503) }
        assertEquals(BackupError.Drive(503), assertThrows(BackupError::class.java) { runBlocking { client().list() } })
        assertEquals(4, requests.size)
    }

    @Test
    fun `a dropped connection is a network error`() = runBlocking {
        server.stop(0)
        assertEquals(BackupError.Network, assertThrows(BackupError::class.java) { runBlocking { client().list() } })
        assertEquals("tried a few times before giving up", 3, pauses.size)
    }

    @Test
    fun `a transfer that must not run sends nothing`() = runBlocking {
        assertEquals(
            BackupError.WifiRequired,
            assertThrows(BackupError::class.java) { runBlocking { client(before = { throw BackupError.WifiRequired }).list() } },
        )
        assertTrue(requests.isEmpty())
    }
}
