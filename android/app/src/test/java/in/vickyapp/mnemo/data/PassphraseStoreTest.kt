package `in`.vickyapp.mnemo.data

import `in`.vickyapp.mnemo.data.security.KeyUnwrapException
import `in`.vickyapp.mnemo.data.security.KeyWrapper
import `in`.vickyapp.mnemo.data.security.PassphraseStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.Assert.fail
import java.io.File

/** Reversible stand-in for the AndroidKeyStore: a marker, then every byte XOR-ed. */
private class FakeKeyWrapper : KeyWrapper {
    private val marker = byteArrayOf(0x46, 0x4B, 0x57) // "FKW"
    var failWrap = false

    override fun wrap(plain: ByteArray): ByteArray {
        if (failWrap) throw IllegalStateException("keystore unavailable")
        return marker + plain.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
    }

    override fun unwrap(wrapped: ByteArray): ByteArray {
        if (wrapped.size <= marker.size || !wrapped.copyOfRange(0, marker.size).contentEquals(marker)) {
            throw KeyUnwrapException()
        }
        return wrapped.copyOfRange(marker.size, wrapped.size).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
    }
}

class PassphraseStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun keyFile(): File = File(tmp.root, "db.key")

    @Test
    fun `creates a 32 byte passphrase on first use`() {
        val passphrase = PassphraseStore(keyFile(), FakeKeyWrapper()).loadOrCreate()
        assertEquals("spec §9: the passphrase is 32 random bytes", 32, passphrase.size)
    }

    @Test
    fun `unwrapping returns exactly what was wrapped`() {
        val wrapper = FakeKeyWrapper()
        val first = PassphraseStore(keyFile(), wrapper).loadOrCreate()
        val second = PassphraseStore(keyFile(), wrapper).loadOrCreate()
        assertArrayEquals("a restart must recover the same passphrase or the database is lost", first, second)
    }

    @Test
    fun `never writes the plain passphrase to disk`() {
        val passphrase = PassphraseStore(keyFile(), FakeKeyWrapper()).loadOrCreate()
        val onDisk = keyFile().readBytes()
        assertFalse("the key file must hold the wrapped form only", String(onDisk, Charsets.ISO_8859_1).contains(String(passphrase, Charsets.ISO_8859_1)))
        assertNotEquals("wrapped bytes differ from the plain bytes", passphrase.toList(), onDisk.toList())
    }

    @Test
    fun `different installs get different passphrases`() {
        val a = PassphraseStore(File(tmp.root, "a.key"), FakeKeyWrapper()).loadOrCreate()
        val b = PassphraseStore(File(tmp.root, "b.key"), FakeKeyWrapper()).loadOrCreate()
        assertFalse("32 random bytes must not repeat", a.contentEquals(b))
    }

    @Test
    fun `a damaged key file is reported, not silently replaced`() {
        keyFile().writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        try {
            PassphraseStore(keyFile(), FakeKeyWrapper()).loadOrCreate()
            fail("replacing a key that exists would orphan the encrypted database")
        } catch (expected: KeyUnwrapException) {
            assertTrue("the damaged file stays untouched for the caller to decide", keyFile().exists())
        }
    }

    @Test
    fun `deleting the key file lets a fresh passphrase be created`() {
        val store = PassphraseStore(keyFile(), FakeKeyWrapper())
        val old = store.loadOrCreate()
        store.delete()
        assertFalse("delete removes the key file", store.exists)
        assertFalse("a new passphrase is generated afterwards", old.contentEquals(store.loadOrCreate()))
    }

    @Test
    fun `a wrapping failure leaves no half-written key file behind`() {
        val wrapper = FakeKeyWrapper().apply { failWrap = true }
        try {
            PassphraseStore(keyFile(), wrapper).loadOrCreate()
            fail("the failure must propagate")
        } catch (expected: IllegalStateException) {
            assertFalse("no key file may exist without a usable wrapped key", keyFile().exists())
            assertFalse("no temp file either", File(tmp.root, "db.key.tmp").exists())
        }
    }
}
