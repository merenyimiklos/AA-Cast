package hu.tukor.aacast.media

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import hu.tukor.aacast.EventLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object VideoStore {

    private val DATE_FORMAT = SimpleDateFormat("yyyy.MM.dd.", Locale.forLanguageTag("hu"))

    data class Video(val uri: Uri, val name: String, val durationMs: Long, val addedSec: Long) {
        val details: String
            get() = "${formatDuration(durationMs)} · ${DATE_FORMAT.format(Date(addedSec * 1000))}"
    }

    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED

    fun load(context: Context, limit: Int): List<Video> {
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.DATE_ADDED,
        )
        val videos = mutableListOf<Video>()
        try {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, projection, null, null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC",
            )?.use { cursor ->
                while (cursor.moveToNext() && videos.size < limit) {
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0))
                    videos += Video(uri, cursor.getString(1).orEmpty(), cursor.getLong(2), cursor.getLong(3))
                }
            }
        } catch (e: RuntimeException) {
            EventLog.log("Videólista hiba: $e")
        }
        return videos
    }

    fun thumbnail(context: Context, uri: Uri, px: Int): Bitmap? = runCatching {
        context.contentResolver.loadThumbnail(uri, Size(px, px), null)
    }.getOrNull()

    private fun formatDuration(ms: Long): String {
        val total = ms / 1000
        val hours = total / 3600
        val minutes = total % 3600 / 60
        val seconds = total % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
    }
}
