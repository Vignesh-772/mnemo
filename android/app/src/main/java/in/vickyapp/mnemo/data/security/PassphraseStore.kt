package `in`.vickyapp.mnemo.data.security

import java.io.File
import java.security.SecureRandom

/**
 * Owns the SQLCipher passphrase: 32 random bytes, kept on disk only in wrapped form
 * (`filesDir/db.key`, spec §9). The plain bytes exist in memory just long enough to open
 * the database.
 */
class PassphraseStore(
    private val file: File,
    private val wrapper: KeyWrapper,
    private val random: SecureRandom = SecureRandom(),
) {
    val exists: Boolean get() = file.exists()

    /**
     * The passphrase, created and persisted on first use.
     * @throws KeyUnwrapException when a key file exists but can no longer be unwrapped.
     */
    fun loadOrCreate(): ByteArray {
        if (file.exists()) return wrapper.unwrap(file.readBytes())

        val fresh = ByteArray(PASSPHRASE_BYTES).also(random::nextBytes)
        writeAtomically(wrapper.wrap(fresh))
        return fresh
    }

    fun delete() {
        file.delete()
    }

    /** Write-then-rename: a crash can leave the old file or the new one, never half of one. */
    private fun writeAtomically(bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(file)) {
            temp.delete()
            throw java.io.IOException("Could not store the database key")
        }
    }

    companion object {
        const val PASSPHRASE_BYTES = 32
        const val FILE_NAME = "db.key"
    }
}
