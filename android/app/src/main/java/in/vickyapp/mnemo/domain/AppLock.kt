package `in`.vickyapp.mnemo.domain

object AppLock {
    /** Spec §5: lock on a cold start, or once the app has been away for the whole timeout. */
    fun shouldLock(enabled: Boolean, coldStart: Boolean, backgroundMs: Long, timeoutS: Int): Boolean =
        enabled && (coldStart || backgroundMs >= timeoutS * 1000L)
}
