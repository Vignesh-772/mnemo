package `in`.vickyapp.mnemo.backup

import kotlinx.serialization.Serializable
import java.util.Base64

/** What the person chose to protect the backup with. */
sealed interface BackupSecret {
    data class Password(val text: String) : BackupSecret

    /** The 32 bytes behind a written-down 64-digit key. */
    class Key(val bytes: ByteArray) : BackupSecret
}

/**
 * How the backup key (BK) is wrapped: the non-secret half of the header, kept on the device so every later backup
 * can write the same wrapping without asking for the password again.
 */
@Serializable
data class BackupEnvelope(val kdf: BackupHeader.Kdf, val wrappedKey: BackupHeader.Sealed)

object BackupKeys {
    /**
     * Wraps [backupKey] under a key made from the person's secret: PBKDF2 with a fresh salt for a password, the
     * bytes themselves for a written-down key (kdf `raw`, no salt, no iterations).
     */
    fun makeEnvelope(backupKey: ByteArray, secret: BackupSecret, iterations: Int = BackupCrypto.ITERATIONS): BackupEnvelope {
        val kdf: BackupHeader.Kdf
        val kek: ByteArray
        when (secret) {
            is BackupSecret.Password -> {
                if (secret.text.codePointCount(0, secret.text.length) < BackupCrypto.MINIMUM_PASSWORD_LENGTH) {
                    throw BackupError.PasswordTooShort
                }
                val salt = BackupCrypto.randomBytes(BackupCrypto.SALT_LENGTH)
                kek = BackupCrypto.deriveKey(secret.text, salt, iterations)
                kdf = BackupHeader.Kdf(BackupHeader.Kdf.PASSWORD, iterations, b64(salt))
            }
            is BackupSecret.Key -> {
                if (secret.bytes.size != BackupCrypto.KEY_LENGTH) throw BackupError.InvalidKey
                kek = secret.bytes
                kdf = BackupHeader.Kdf(BackupHeader.Kdf.RAW, iterations = 0, salt = "")
            }
        }
        val nonce = BackupCrypto.randomBytes(BackupCrypto.NONCE_LENGTH)
        val sealed = BackupCrypto.seal(backupKey, kek, nonce, BackupCrypto.WRAP_AAD)
        return BackupEnvelope(kdf, BackupHeader.Sealed(nonce = b64(nonce), data = b64(sealed)))
    }

    /**
     * Opens a wrapped key with what the person typed, read the way the header says: a password for PBKDF2, 64 hex
     * digits for a raw key. A wrong secret fails cleanly as [BackupError.WrongSecret].
     */
    fun unwrap(kdf: BackupHeader.Kdf, wrappedKey: BackupHeader.Sealed, entered: String): ByteArray {
        val kek = when (kdf.name) {
            BackupHeader.Kdf.PASSWORD -> {
                val salt = unb64(kdf.salt) ?: throw BackupError.Corrupt
                BackupCrypto.deriveKey(entered, salt, kdf.iterations)
            }
            BackupHeader.Kdf.RAW -> BackupCrypto.parseKey(entered)
            else -> throw BackupError.Corrupt
        }
        return unwrap(wrappedKey, kek)
    }

    /** For callers that already hold the key-encryption key. */
    fun unwrap(wrappedKey: BackupHeader.Sealed, kek: ByteArray): ByteArray {
        val nonce = unb64(wrappedKey.nonce)
        val data = unb64(wrappedKey.data)
        if (nonce == null || data == null) throw BackupError.Corrupt
        return try {
            BackupCrypto.open(data, kek, nonce, BackupCrypto.WRAP_AAD)
        } catch (_: BackupError.Corrupt) {
            throw BackupError.WrongSecret
        }
    }

    fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun unb64(text: String): ByteArray? = try {
        Base64.getDecoder().decode(text)
    } catch (_: IllegalArgumentException) {
        null
    }
}
