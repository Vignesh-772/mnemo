package `in`.vickyapp.mnemo.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * Conformance with `shared-assets/backup-vectors.json`, written by tools/backup_ref.py and checked by the iOS app too:
 * the proof that a backup made by either app restores on the other. Compressed and serialised bytes are never compared
 * (the platforms' deflaters and JSON writers differ); only what was encrypted is.
 */
class BackupVectorsTest {
    // Unit tests run with the module directory (android/app) as the working directory.
    private val vectors: JsonObject = Json.parseToJsonElement(File("../../shared-assets/backup-vectors.json").readText()).jsonObject

    private fun text(vararg path: String): String {
        var node: JsonElement = vectors
        path.forEach { node = node.jsonObject.getValue(it) }
        return node.jsonPrimitive.content
    }

    private fun bytes(vararg path: String): ByteArray = Base64.getDecoder().decode(text(*path))

    private val password = text("password")
    private val rawKeyHex = text("rawKeyHex")
    private val header = BackupHeader.decode(vectors.getValue("header").toString().toByteArray())
    private val backupKey = BackupCrypto.hexToBytes(text("expected", "backupKeyHex"))!!
    private val entriesAudioId = header.audio.single().id

    @Test
    fun `the key-encryption key derived from the vector's password is the expected one`() {
        val kek = BackupCrypto.deriveKey(password, Base64.getDecoder().decode(header.kdf.salt), header.kdf.iterations)
        assertEquals("PBKDF2-HMAC-SHA256 over the UTF-8 bytes of a non-ASCII password", text("expected", "kekHex"), BackupCrypto.bytesToHex(kek))
    }

    @Test
    fun `the backup key unwraps with the password`() {
        assertArrayEquals(backupKey, BackupKeys.unwrap(header.kdf, header.wrappedKey, password))
    }

    @Test
    fun `the backup key unwraps with the raw 64-digit key, however it is typed`() {
        val raw = BackupHeader.Kdf(BackupHeader.Kdf.RAW)
        val sealed = BackupHeader.Sealed(text("rawKeyWrappedKey", "nonce"), text("rawKeyWrappedKey", "data"))
        assertArrayEquals("plain hex", backupKey, BackupKeys.unwrap(raw, sealed, rawKeyHex))
        assertArrayEquals("upper case with spaces between groups of 8", backupKey, BackupKeys.unwrap(raw, sealed, rawKeyHex.uppercase().chunked(8).joinToString(" ")))
        assertArrayEquals("dashes and a trailing newline", backupKey, BackupKeys.unwrap(raw, sealed, rawKeyHex.chunked(16).joinToString("-") + "\n"))
    }

    @Test
    fun `a wrong password is rejected, and so is a wrong or malformed raw key`() {
        assertEquals(BackupError.WrongSecret, assertThrows(BackupError::class.java) { BackupKeys.unwrap(header.kdf, header.wrappedKey, "$password!") })
        assertEquals("an empty password", BackupError.WrongSecret, assertThrows(BackupError::class.java) { BackupKeys.unwrap(header.kdf, header.wrappedKey, "") })
        val raw = BackupHeader.Kdf(BackupHeader.Kdf.RAW)
        val sealed = BackupHeader.Sealed(text("rawKeyWrappedKey", "nonce"), text("rawKeyWrappedKey", "data"))
        assertEquals("another 32 bytes", BackupError.WrongSecret, assertThrows(BackupError::class.java) { BackupKeys.unwrap(raw, sealed, "00".repeat(32)) })
        assertEquals("63 digits", BackupError.InvalidKey, assertThrows(BackupError::class.java) { BackupKeys.unwrap(raw, sealed, rawKeyHex.dropLast(1)) })
        assertEquals("not hex", BackupError.InvalidKey, assertThrows(BackupError::class.java) { BackupKeys.unwrap(raw, sealed, "zz".repeat(32)) })
    }

    @Test
    fun `the entries blob decrypts to the plaintext and inflates to the expected document`() {
        val deflated = BackupCrypto.open(bytes("blobs", "entries"), backupKey, Base64.getDecoder().decode(header.entries.nonce), BackupCrypto.ENTRIES_AAD)
        assertArrayEquals("the exact plaintext the reference sealed", bytes("plaintexts", "entriesDeflated"), deflated)
        val inflated = BackupCrypto.inflate(deflated)
        assertEquals(
            "the JSON, compared semantically",
            vectors.getValue("expected").jsonObject.getValue("document"),
            Json.parseToJsonElement(inflated.toString(Charsets.UTF_8)),
        )
    }

    @Test
    fun `the document reads into the models and writes back to the same JSON`() {
        val expected = vectors.getValue("expected").jsonObject.getValue("document")
        val document = BackupDocument.decode(expected.toString().toByteArray())
        assertEquals(2, document.entries.size)
        assertEquals("non-ASCII text survives", "Walked at Besant Nagar.\nகடல் அலைகள் 🌊", document.entries[0].body)
        assertEquals(35.0f, document.entries[0].location?.accuracyM)
        assertEquals("a null title stays null", null, document.entries[1].title)
        assertEquals("what we write is what the reference wrote", expected, Json.parseToJsonElement(document.encode().toString(Charsets.UTF_8)))
    }

    @Test
    fun `the audio blob decrypts to the clip`() {
        val plain = BackupCrypto.open(bytes("blobs", "audio", entriesAudioId), backupKey, Base64.getDecoder().decode(header.audio.single().nonce), BackupCrypto.audioAad(entriesAudioId))
        assertArrayEquals(bytes("plaintexts", "audio", entriesAudioId), plain)
        assertEquals("the header's size is the stored size", header.audio.single().size, bytes("blobs", "audio", entriesAudioId).size.toLong())
    }

    @Test
    fun `the header's digest is the digest of the stored entries blob`() {
        assertEquals(header.entries.sha256, BackupCrypto.sha256Hex(bytes("blobs", "entries")))
    }

    @Test
    fun `sealing the exact plaintext with the fixed nonces gives the identical blobs`() {
        val kek = BackupCrypto.deriveKey(password, Base64.getDecoder().decode(header.kdf.salt), header.kdf.iterations)
        assertArrayEquals(
            "wrapped key, password mode",
            Base64.getDecoder().decode(header.wrappedKey.data),
            BackupCrypto.seal(backupKey, kek, Base64.getDecoder().decode(header.wrappedKey.nonce), BackupCrypto.WRAP_AAD),
        )
        assertArrayEquals(
            "wrapped key, raw mode",
            bytes("rawKeyWrappedKey", "data"),
            BackupCrypto.seal(backupKey, BackupCrypto.hexToBytes(rawKeyHex)!!, bytes("rawKeyWrappedKey", "nonce"), BackupCrypto.WRAP_AAD),
        )
        assertArrayEquals(
            "entries",
            bytes("blobs", "entries"),
            BackupCrypto.seal(bytes("plaintexts", "entriesDeflated"), backupKey, Base64.getDecoder().decode(header.entries.nonce), BackupCrypto.ENTRIES_AAD),
        )
        assertArrayEquals(
            "audio",
            bytes("blobs", "audio", entriesAudioId),
            BackupCrypto.seal(bytes("plaintexts", "audio", entriesAudioId), backupKey, Base64.getDecoder().decode(header.audio.single().nonce), BackupCrypto.audioAad(entriesAudioId)),
        )
    }

    @Test
    fun `a blob is bound to its purpose and to every one of its bytes`() {
        val entries = bytes("blobs", "entries")
        val nonce = Base64.getDecoder().decode(header.entries.nonce)
        assertThrows("an entries blob offered as an audio clip", BackupError.Corrupt::class.java) {
            BackupCrypto.open(entries, backupKey, nonce, BackupCrypto.audioAad(entriesAudioId))
        }
        assertThrows("one flipped bit", BackupError.Corrupt::class.java) {
            BackupCrypto.open(entries.copyOf().also { it[10] = (it[10].toInt() xor 1).toByte() }, backupKey, nonce, BackupCrypto.ENTRIES_AAD)
        }
        assertThrows("a missing tag", BackupError.Corrupt::class.java) {
            BackupCrypto.open(entries.copyOf(entries.size - 1), backupKey, nonce, BackupCrypto.ENTRIES_AAD)
        }
        val audioAad = BackupCrypto.audioAad("someone-elses-clip")
        assertThrows("an audio blob offered as another clip", BackupError.Corrupt::class.java) {
            BackupCrypto.open(bytes("blobs", "audio", entriesAudioId), backupKey, Base64.getDecoder().decode(header.audio.single().nonce), audioAad)
        }
    }

    @Test
    fun `the vector header reads as a header`() {
        assertEquals("mnemo-backup", header.format)
        assertEquals(1, header.version)
        assertEquals("android", header.app)
        assertEquals(1000, header.kdf.iterations)
    }

    @Test
    fun `deflate and inflate agree, and raw deflate has no zlib header`() {
        val data = ("Mnemo ".repeat(500) + "நினைவு").toByteArray()
        val deflated = BackupCrypto.deflate(data)
        assertArrayEquals(data, BackupCrypto.inflate(deflated))
        assertTrue("smaller than the input", deflated.size < data.size)
        // A zlib stream begins 0x78; a raw stream of this kind does not.
        assertTrue("no zlib header (RFC 1951 only)", deflated[0].toInt() and 0xFF != 0x78)
    }
}
