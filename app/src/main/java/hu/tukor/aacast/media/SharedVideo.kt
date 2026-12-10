package hu.tukor.aacast.media

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.IntentCompat
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.Prefs

sealed class SharedVideo {
    data class YouTube(val url: String) : SharedVideo()
    data class File(val uri: Uri) : SharedVideo()

    companion object {
        private const val MAX_AGE_MS = 12 * 60 * 60 * 1000L
        private const val YOUTUBE_PREFIX = "youtube|"
        private const val FILE_PREFIX = "file|"
        private val URL = Regex("""https?://\S+""")
        private val YOUTUBE_HOSTS = setOf("youtu.be", "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com")

        fun from(context: Context, intent: Intent): SharedVideo? {
            if (intent.action != Intent.ACTION_SEND) return null
            if (intent.type.orEmpty().startsWith("video/")) {
                val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) ?: return null
                return mediaStoreUri(context, stream)?.let(::File)
            }
            val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            return URL.findAll(text).map { it.value }
                .firstOrNull { Uri.parse(it).host?.lowercase() in YOUTUBE_HOSTS }
                ?.let(::YouTube)
        }

        fun put(context: Context, video: SharedVideo) = Prefs.setSharedVideo(
            context,
            when (video) {
                is YouTube -> YOUTUBE_PREFIX + video.url
                is File -> FILE_PREFIX + video.uri
            },
        )

        fun take(context: Context): SharedVideo? {
            val (value, sentAt) = Prefs.sharedVideo(context) ?: return null
            Prefs.setSharedVideo(context, null)
            if (System.currentTimeMillis() - sentAt > MAX_AGE_MS) return null
            return when {
                value.startsWith(YOUTUBE_PREFIX) -> YouTube(value.removePrefix(YOUTUBE_PREFIX))
                value.startsWith(FILE_PREFIX) -> File(Uri.parse(value.removePrefix(FILE_PREFIX)))
                else -> null
            }
        }

        fun pending(context: Context): Boolean = Prefs.sharedVideo(context) != null

        // A szerver által indított lejátszó csak médiatár-címet nyithat meg: más appok címét név és méret alapján
        // keressük meg benne.
        private fun mediaStoreUri(context: Context, uri: Uri): Uri? {
            if (uri.authority == MediaStore.AUTHORITY && uri.pathSegments.firstOrNull() != "picker") return uri
            if (!VideoStore.hasPermission(context)) return null
            return runCatching {
                val (name, size) = nameAndSize(context, uri) ?: return null
                context.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Video.Media._ID),
                    "${MediaStore.Video.Media.DISPLAY_NAME} = ? AND ${MediaStore.Video.Media.SIZE} = ?",
                    arrayOf(name, size.toString()),
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0))
                    } else {
                        null
                    }
                }
            }.onFailure { EventLog.log("Megosztott videó keresése sikertelen: $it") }.getOrNull()
        }

        private fun nameAndSize(context: Context, uri: Uri): Pair<String, Long>? = context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null,
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) to cursor.getLong(1) else null }
    }
}
