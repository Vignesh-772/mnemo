package `in`.vickyapp.mnemo.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * The person's own wallpaper photo (spec M5.2). The system Photo Picker hands over only the one picture they
 * chose; it is copied, scaled down, into app-private storage, so Mnemo never holds a reference to their library.
 */
class WallpaperStore(private val directory: File, private val resolver: ContentResolver) {
    private val file get() = File(directory, FILE_NAME)

    private val _version = MutableStateFlow(file.takeIf(File::isFile)?.lastModified() ?: 0L)

    /** 0 when there is no photo; otherwise the file's timestamp, which changes whenever the photo does (a cache key). */
    val version: StateFlow<Long> = _version.asStateFlow()

    val hasPhoto: Boolean get() = _version.value != 0L

    fun photoFile(): File = file

    /** Copies [uri] in, scaled so its long side is at most [MAX_SIDE] and rotated upright. False if it could not be read. */
    suspend fun import(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return@runCatching false
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching false

            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@runCatching false

            val orientation = resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
            val upright = decoded.rotated(orientation)

            directory.mkdirs()
            val temp = File(directory, "$FILE_NAME.tmp")
            temp.outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            // Rename last: a crash mid-write must not leave a half-written photo behind.
            check(temp.renameTo(file))
            _version.value = file.lastModified()
            true
        }.getOrDefault(false)
    }

    fun remove() {
        file.delete()
        _version.value = 0L
    }

    private fun Bitmap.rotated(orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return this
        }
        return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
    }

    private companion object {
        const val FILE_NAME = "custom.jpg"

        /** Plenty for a phone screen, small enough to decode quickly. */
        const val MAX_SIDE = 2400
    }
}
