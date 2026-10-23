package `in`.vickyapp.mnemo.platform

import java.io.File

/**
 * Remembers across launches that the previous run crashed, so the review prompt (spec §5,
 * `crashedThisSession`) stays away right after one. A marker file rather than Crashlytics'
 * own flag, because that one reports nothing when the user has turned crash reports off.
 */
class CrashMarker(private val file: File) {
    /** Whether the previous run ended in a crash. Read once, at construction, then cleared. */
    val crashedLastRun: Boolean = file.exists().also { if (it) file.delete() }

    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { file.createNewFile() }
            previous?.uncaughtException(thread, error)
        }
    }
}
