package hu.tukor.aacast

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A telefonon tárolt videók (legújabb elöl); az autós sablon és az autós activity is ezt használja. */
object VideoStore {

    data class Video(val uri: Uri, val name: String, val durationMs: Long, val addedSec: Long) {
        /** Hossz és dátum, pl. "3:25 · 2026.10.22." */
        val details: String
            get() = "${formatDuration(durationMs)} · ${DATE_FORMAT.format(Date(addedSec * 1000))}"
    }

    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) ==
            PackageManager.PERMISSION_GRANTED

    fun load(context: Context, limit: Int): List<Video> {
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.DATE_ADDED,
        )
        val result = mutableListOf<Video>()
        try {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, projection, null, null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC",
            )?.use { c ->
                while (c.moveToNext() && result.size < limit) {
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(0))
                    result += Video(uri, c.getString(1).orEmpty(), c.getLong(2), c.getLong(3))
                }
            }
        } catch (e: RuntimeException) {
            EventLog.log("Videólista hiba: $e")
        }
        return result
    }

    fun thumbnail(context: Context, uri: Uri, px: Int): Bitmap? = runCatching {
        context.contentResolver.loadThumbnail(uri, Size(px, px), null)
    }.getOrNull()

    private fun formatDuration(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = total % 3600 / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    private val DATE_FORMAT = SimpleDateFormat("yyyy.MM.dd.", Locale.forLanguageTag("hu"))
}
