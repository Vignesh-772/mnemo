package `in`.vickyapp.mnemo.backup

import `in`.vickyapp.mnemo.data.security.KeyUnwrapException
import `in`.vickyapp.mnemo.data.security.KeyWrapper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupVaultTest {
    @get:Rule
    val tmp = TemporaryFolder()

    /** The Keystore does not exist on the JVM: a reversible stand-in, as for the database key. */
    private class XorWrapper(var key: Int = 0x5A) : KeyWrapper {
        override fun wrap(plain: ByteArray) = byteArrayOf(1, 2, 3) + plain.map { (it.toInt() xor key).toByte() }
        override fun unwrap(wrapped: ByteArray): ByteArray {
            if (wrapped.size < 3 || wrapped[0] != 1.toByte() || key == 0) throw KeyUnwrapException()
            return wrapped.drop(3).map { (it.toInt() xor key).toByte() }.toByteArray()
        }
    }

    private val file get() = java.io.File(tmp.root, "backup.vault")

    @Test
    fun `the vault round trips and is not readable on disk`() {
        val vault = BackupVault(WrappedFileVaultStore(file, XorWrapper()))
        val contents = vaultOf("correct horse battery", lastHeaderAt = 1234)
        vault.save(contents)

        assertEquals(contents, vault.load())
        assertFalse("the backup key is not in the file in the clear", String(file.readBytes(), Charsets.ISO_8859_1).contains("correct horse"))
        assertNotEquals("nor as the raw bytes", contents.backupKey.toList(), file.readBytes().take(32))
    }

    @Test
    fun `no vault until one is saved, and none after it is cleared`() {
        val vault = BackupVault(WrappedFileVaultStore(file, XorWrapper()))
        assertNull(vault.load())
        vault.save(vaultOf())
        vault.clear()
        assertNull(vault.load())
    }

    @Test
    fun `a vault the Keystore can no longer open counts as no vault`() {
        val wrapper = XorWrapper()
        BackupVault(WrappedFileVaultStore(file, wrapper)).save(vaultOf())
        wrapper.key = 0 // the Keystore key is gone (a restored phone, a reset lock screen)
        assertNull("the person sets a password again", BackupVault(WrappedFileVaultStore(file, wrapper)).load())
    }

    @Test
    fun `a vault that is not JSON counts as no vault`() {
        file.writeBytes(XorWrapper().wrap("garbage".toByteArray()))
        assertNull(BackupVault(WrappedFileVaultStore(file, XorWrapper())).load())
    }

    @Test
    fun `the key never shows in a printout`() {
        val text = vaultOf().toString()
        assertTrue(text.contains("lastHeaderAt"))
        assertFalse("no key bytes, no wrapped key", text.contains("wrappedKey") || text.contains("backupKey"))
    }

    @Test
    fun `saving replaces the old vault whole`() {
        val vault = BackupVault(WrappedFileVaultStore(file, XorWrapper()))
        vault.save(vaultOf("first password!!", lastHeaderAt = 1))
        val second = vaultOf("second password!", lastHeaderAt = 2)
        vault.save(second)
        assertEquals(second, vault.load())
        assertArrayEquals(second.backupKey, vault.load()!!.backupKey)
        assertFalse("no temp file left behind", java.io.File(tmp.root, "backup.vault.tmp").exists())
    }
}
