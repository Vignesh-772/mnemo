package `in`.vickyapp.mnemo.platform

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import `in`.vickyapp.mnemo.domain.Entry
import `in`.vickyapp.mnemo.domain.TextExporter
import java.io.File
import java.time.Clock
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Sharing {
    private const val EXPORT_DIR = "export"

    /** Share sheet for one entry's text (spec §4.5). The text goes to the app the user picks, nowhere else. */
    fun shareText(context: Context, text: String, title: String? = null) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** "Export as text" (spec §4.8): one `.txt` of every entry, handed to the share sheet. */
    fun exportAsText(context: Context, entries: List<Entry>, clock: Clock) {
        val dir = File(context.cacheDir, EXPORT_DIR).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // never leave an older export lying around
        val zone = ZoneId.systemDefault()
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd").format(clock.instant().atZone(zone))
        val file = File(dir, "mnemo-export-$stamp.txt")
        file.writeText(TextExporter.format(entries, clock.instant(), zone, Locale.getDefault()))

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Called at start-up: an export is plaintext diary in the cache, so it should not outlive its share. */
    fun sweepExports(context: Context) {
        File(context.cacheDir, EXPORT_DIR).listFiles()?.forEach { it.delete() }
    }
}
