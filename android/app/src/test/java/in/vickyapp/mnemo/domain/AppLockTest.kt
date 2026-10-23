package `in`.vickyapp.mnemo.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTest {
    @Test
    fun `never locks when app lock is off`() {
        assertFalse("cold start, long absence, but disabled", AppLock.shouldLock(false, coldStart = true, backgroundMs = 10_000_000, timeoutS = 60))
    }

    @Test
    fun `always locks on a cold start when enabled`() {
        assertTrue("a fresh process must ask", AppLock.shouldLock(true, coldStart = true, backgroundMs = 0, timeoutS = 300))
    }

    @Test
    fun `stays unlocked for a short trip to the background`() {
        assertFalse("59.999 s away with a 60 s timeout", AppLock.shouldLock(true, coldStart = false, backgroundMs = 59_999, timeoutS = 60))
    }

    @Test
    fun `locks once the background time reaches the timeout`() {
        assertTrue("exactly 60 s away with a 60 s timeout", AppLock.shouldLock(true, coldStart = false, backgroundMs = 60_000, timeoutS = 60))
        assertTrue("well past the timeout", AppLock.shouldLock(true, coldStart = false, backgroundMs = 600_000, timeoutS = 300))
    }

    @Test
    fun `an immediate timeout locks on every return`() {
        assertTrue("timeout 0 means lock after any time away", AppLock.shouldLock(true, coldStart = false, backgroundMs = 0, timeoutS = 0))
    }
}
