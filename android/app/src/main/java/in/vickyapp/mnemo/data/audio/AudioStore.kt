package `in`.vickyapp.mnemo.data.audio

import java.io.File

/**
 * The app-private `audio/` directory (spec §3). Clips are AAC `.m4a`, named after the clip id,
 * so a file can never collide with another entry's or leak what it was about.
 */
class AudioStore(private val directory: File) {
    init {
        directory.mkdirs()
    }

    fun fileNameFor(clipId: String): String = "$clipId.m4a"

    /** Resolves a stored name to its file. Only the last path segment is used, so a corrupted name cannot escape the directory. */
    fun file(fileName: String): File = File(directory, File(fileName).name)

    fun exists(fileName: String): Boolean = file(fileName).isFile

    fun delete(fileName: String) {
        file(fileName).delete()
    }

    /** Moves a finished recording from scratch space into the store. */
    fun adopt(scratch: File, clipId: String): File {
        val target = file(fileNameFor(clipId))
        if (!scratch.renameTo(target)) {
            scratch.copyTo(target, overwrite = true)
            scratch.delete()
        }
        return target
    }
}
