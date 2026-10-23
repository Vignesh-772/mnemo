package `in`.vickyapp.mnemo.backup

import `in`.vickyapp.mnemo.domain.BackupFrequency
import `in`.vickyapp.mnemo.domain.BackupSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR = 60L * 60 * 1000
private const val DAY = 24 * HOUR

class BackupScheduleTest {
    private val now = 100 * DAY

    @Test
    fun `weekly is the default frequency`() {
        assertEquals(BackupFrequency.Weekly, BackupFrequency.DEFAULT)
        assertEquals("an unknown stored value falls back to the default", BackupFrequency.Weekly, BackupFrequency.fromWire("fortnightly"))
        assertEquals(BackupFrequency.Off, BackupFrequency.fromWire("off"))
    }

    @Test
    fun `a backup that has never run is due, unless backups are off`() {
        assertTrue(BackupSchedule.isDue(BackupFrequency.Weekly, null, null, now))
        assertFalse("Off is never due", BackupSchedule.isDue(BackupFrequency.Off, null, null, now))
    }

    @Test
    fun `daily is due after a day, weekly after a week`() {
        assertFalse(BackupSchedule.isDue(BackupFrequency.Daily, now - DAY + 1, null, now))
        assertTrue(BackupSchedule.isDue(BackupFrequency.Daily, now - DAY, null, now))
        assertFalse(BackupSchedule.isDue(BackupFrequency.Weekly, now - 6 * DAY, null, now))
        assertTrue(BackupSchedule.isDue(BackupFrequency.Weekly, now - 7 * DAY, null, now))
    }

    @Test
    fun `after a failure it waits half an hour before trying again`() {
        assertFalse("offline phones do not retry at every chance", BackupSchedule.isDue(BackupFrequency.Weekly, null, now - 10 * 60 * 1000, now))
        assertTrue(BackupSchedule.isDue(BackupFrequency.Weekly, null, now - BackupSchedule.RETRY_DELAY_MS, now))
    }

    @Test
    fun `the periodic job first runs when the next backup is due, but not sooner than 15 minutes`() {
        assertNull(BackupSchedule.initialDelayMs(BackupFrequency.Off, null, now))
        assertEquals("never backed up: soon", BackupSchedule.MINIMUM_LEAD_MS, BackupSchedule.initialDelayMs(BackupFrequency.Weekly, null, now))
        assertEquals(2 * DAY, BackupSchedule.initialDelayMs(BackupFrequency.Weekly, now - 5 * DAY, now))
        assertEquals("overdue: soon", BackupSchedule.MINIMUM_LEAD_MS, BackupSchedule.initialDelayMs(BackupFrequency.Daily, now - 3 * DAY, now))
    }
}

class BackupSecretRulesTest {
    @Test
    fun `a password needs 8 characters and two matching entries`() {
        assertFalse(BackupSecretRules.passwordIsValid("short", "short"))
        assertFalse("the two must match", BackupSecretRules.passwordIsValid("long enough", "long enougH"))
        assertTrue(BackupSecretRules.passwordIsValid("long enough", "long enough"))
    }

    @Test
    fun `characters are counted by what the person sees, not by UTF-16 units`() {
        // Eight emoji are 16 UTF-16 units but 8 characters; seven are 7.
        assertTrue(BackupSecretRules.passwordIsValid("😀".repeat(8), "😀".repeat(8)))
        assertFalse(BackupSecretRules.passwordIsValid("😀".repeat(7), "😀".repeat(7)))
        assertEquals(BackupError.PasswordTooShort, BackupSecretRules.passwordProblem("😀".repeat(7), ""))
    }

    @Test
    fun `the password message stays quiet until there is something to say`() {
        assertNull(BackupSecretRules.passwordProblem("", ""))
        assertEquals(BackupError.PasswordTooShort, BackupSecretRules.passwordProblem("abc", ""))
        assertNull("not yet confirmed", BackupSecretRules.passwordProblem("long enough", ""))
        assertEquals(BackupError.PasswordsDoNotMatch, BackupSecretRules.passwordProblem("long enough", "long"))
        assertNull(BackupSecretRules.passwordProblem("long enough", "long enough"))
    }

    @Test
    fun `a typed key matches however it is grouped`() {
        val key = BackupCrypto.makeKey()
        assertTrue(BackupSecretRules.keyMatches(BackupCrypto.displayKey(key), key))
        assertTrue(BackupSecretRules.keyMatches(BackupCrypto.bytesToHex(key).uppercase(), key))
        assertFalse(BackupSecretRules.keyMatches(BackupCrypto.displayKey(BackupCrypto.makeKey()), key))
    }

    @Test
    fun `the key message waits for all 64 digits`() {
        val key = BackupCrypto.makeKey()
        val hex = BackupCrypto.bytesToHex(key)
        assertFalse("still typing", BackupSecretRules.keyIsWrong(hex.take(40), key))
        assertTrue("64 digits that are not the key", BackupSecretRules.keyIsWrong(BackupCrypto.bytesToHex(BackupCrypto.makeKey()), key))
        assertFalse("the right key", BackupSecretRules.keyIsWrong(hex, key))
    }

    @Test
    fun `the displayed key is eight groups of eight digits`() {
        val shown = BackupCrypto.displayKey(ByteArray(32) { it.toByte() })
        assertEquals(8, shown.split(" ").size)
        assertTrue(shown.split(" ").all { it.length == 8 })
        assertEquals("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f", shown.replace(" ", ""))
    }
}
