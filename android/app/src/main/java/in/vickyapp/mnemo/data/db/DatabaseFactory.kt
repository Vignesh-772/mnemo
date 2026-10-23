package `in`.vickyapp.mnemo.data.db

import android.content.Context
import androidx.room.Room
import `in`.vickyapp.mnemo.data.security.KeyUnwrapException
import `in`.vickyapp.mnemo.data.security.PassphraseStore
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File

/** Opens the SQLCipher-encrypted Room database (spec §9). */
object DatabaseFactory {
    fun create(context: Context, passphrases: PassphraseStore): MnemoDatabase {
        System.loadLibrary("sqlcipher")

        val passphrase = try {
            passphrases.loadOrCreate()
        } catch (_: KeyUnwrapException) {
            // The Keystore key is gone (a device restore or a vendor bug). The old file can never be
            // decrypted again, so start empty rather than crash on every launch.
            wipeUnreadableDatabase(context)
            passphrases.delete()
            passphrases.loadOrCreate()
        }

        // SupportOpenHelperFactory wipes the array it is given once the database is open.
        val factory = SupportOpenHelperFactory(passphrase.copyOf())
        passphrase.fill(0)

        return Room.databaseBuilder(context.applicationContext, MnemoDatabase::class.java, MnemoDatabase.FILE_NAME)
            .openHelperFactory(factory)
            .build()
    }

    private fun wipeUnreadableDatabase(context: Context) {
        val path = context.getDatabasePath(MnemoDatabase.FILE_NAME)
        listOf("", "-wal", "-shm", "-journal").forEach { File(path.path + it).delete() }
    }
}
