package `in`.vickyapp.mnemo.backup

import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The cryptography of the Drive backup (spec M6): the platform's own `javax.crypto` and `java.util.zip` and
 * nothing else. Nothing here logs, and nothing keeps a key or a password beyond the call that was handed it.
 */
object BackupCrypto {
    const val KEY_LENGTH = 32
    const val SALT_LENGTH = 16
    const val NONCE_LENGTH = 12
    const val TAG_LENGTH = 16

    /** What real backups use; the conformance vectors use 1000 so unit tests stay fast. */
    const val ITERATIONS = 600_000
    const val MINIMUM_PASSWORD_LENGTH = 8

    /** A header from outside is not trusted to ask for an endless key derivation. */
    private const val MAXIMUM_ITERATIONS = 10_000_000

    // The associated data ties every blob to its purpose, so an entries blob can never be passed off as a
    // wrapped key or as someone else's audio clip.
    const val WRAP_AAD = "mnemo-backup-v1|key"
    const val ENTRIES_AAD = "mnemo-backup-v1|entries"
    fun audioAad(clipId: String) = "mnemo-backup-v1|audio|$clipId"

    private val random = SecureRandom()

    fun randomBytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

    /**
     * PBKDF2-HMAC-SHA256 over the password's UTF-8 bytes, exactly as typed: no case folding and no Unicode
     * normalisation, so every platform derives the same key.
     */
    fun deriveKey(password: String, salt: ByteArray, iterations: Int): ByteArray {
        if (iterations !in 1..MAXIMUM_ITERATIONS || salt.isEmpty()) throw BackupError.Corrupt
        if (password.isEmpty()) throw BackupError.WrongSecret
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_LENGTH * 8)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } catch (_: GeneralSecurityException) {
            throw BackupError.CryptoFailure
        } finally {
            spec.clearPassword()
        }
    }

    /** The written-down key: 64 hexadecimal digits, in any case, with or without spaces, dashes or colons between the groups. */
    fun parseKey(text: String): ByteArray {
        val digits = text.filter { !it.isWhitespace() && it != '-' && it != ':' }
        if (digits.length != KEY_LENGTH * 2) throw BackupError.InvalidKey
        return hexToBytes(digits) ?: throw BackupError.InvalidKey
    }

    /** A new random 32-byte key for key mode. */
    fun makeKey(): ByteArray = randomBytes(KEY_LENGTH)

    /** Eight groups of eight digits, which is easier to copy by hand than one long run. */
    fun displayKey(key: ByteArray): String = bytesToHex(key).chunked(8).joinToString(" ")

    /**
     * `ciphertext ‖ 16-byte tag`, the stored form of every blob. The nonce is passed in, never chosen here, so the
     * conformance vectors can pin it; callers use a fresh random one.
     */
    fun seal(plaintext: ByteArray, key: ByteArray, nonce: ByteArray, aad: String): ByteArray {
        if (key.size != KEY_LENGTH || nonce.size != NONCE_LENGTH) throw BackupError.Corrupt
        return try {
            cipher(Cipher.ENCRYPT_MODE, key, nonce, aad).doFinal(plaintext)
        } catch (_: GeneralSecurityException) {
            throw BackupError.CryptoFailure
        }
    }

    /**
     * The reverse of [seal]. A wrong key, a changed byte or the wrong associated data all fail the same way, as
     * [BackupError.Corrupt]; callers that know what they were opening say more (a wrapped key that fails means
     * the wrong password).
     */
    fun open(stored: ByteArray, key: ByteArray, nonce: ByteArray, aad: String): ByteArray {
        if (stored.size < TAG_LENGTH || key.size != KEY_LENGTH || nonce.size != NONCE_LENGTH) throw BackupError.Corrupt
        return try {
            cipher(Cipher.DECRYPT_MODE, key, nonce, aad).doFinal(stored)
        } catch (_: AEADBadTagException) {
            throw BackupError.Corrupt
        } catch (_: GeneralSecurityException) {
            throw BackupError.Corrupt
        }
    }

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, aad: String): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_LENGTH * 8, nonce))
            updateAAD(aad.toByteArray(Charsets.UTF_8))
        }

    /** Raw DEFLATE (RFC 1951, no zlib or gzip header): `Deflater(level, true)`, and what iOS's `.zlib` algorithm produces too. */
    fun deflate(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        return try {
            deflater.setInput(data)
            deflater.finish()
            val out = ByteArrayOutputStream(data.size / 2 + 64)
            val buffer = ByteArray(BUFFER)
            while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    fun inflate(data: ByteArray): ByteArray {
        val inflater = Inflater(true)
        return try {
            inflater.setInput(data)
            val out = ByteArrayOutputStream(data.size * 4)
            val buffer = ByteArray(BUFFER)
            while (!inflater.finished()) {
                val read = inflater.inflate(buffer)
                if (read == 0 && (inflater.needsInput() || inflater.needsDictionary())) throw BackupError.Corrupt
                out.write(buffer, 0, read)
                if (out.size() > MAXIMUM_INFLATED) throw BackupError.Corrupt
            }
            out.toByteArray()
        } catch (_: DataFormatException) {
            throw BackupError.Corrupt
        } finally {
            inflater.end()
        }
    }

    fun sha256Hex(data: ByteArray): String = bytesToHex(MessageDigest.getInstance("SHA-256").digest(data))

    fun bytesToHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        bytes.forEach { append(HEX[(it.toInt() shr 4) and 0xF]).append(HEX[it.toInt() and 0xF]) }
    }

    fun hexToBytes(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val high = Character.digit(hex[i * 2], 16)
            val low = Character.digit(hex[i * 2 + 1], 16)
            if (high < 0 || low < 0) return null
            out[i] = ((high shl 4) or low).toByte()
        }
        return out
    }

    private const val BUFFER = 16 * 1024

    /** A decrypted entries blob can only come from someone holding the key, but a size cap costs nothing. */
    private const val MAXIMUM_INFLATED = 512 * 1024 * 1024
    private val HEX = "0123456789abcdef".toCharArray()
}
