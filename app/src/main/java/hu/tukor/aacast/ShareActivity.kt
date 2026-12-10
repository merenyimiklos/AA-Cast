package hu.tukor.aacast

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.IntentCompat

/**
 * „Lejátszás az autón” a telefon megosztási menüjében: YouTube-link (a YouTube-ból, böngészőből,
 * üzenetből) vagy a telefonon tárolt videó. Ha épp fut az autós képernyő, azonnal indul; különben az
 * AA Cast következő autós megnyitásakor ([SharedVideo]). Nincs saját felülete, csak egy rövid üzenet.
 */
class ShareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val item = SharedVideo.from(this, intent)
        val text = when {
            item == null -> "Csak YouTube-link vagy a telefonon tárolt videó küldhető az autóra"
            else -> {
                SharedVideo.put(this, item)
                EventLog.log("Telefonról küldve: $item")
                if (CarEvents.shared()) "Elküldve az autóra" else "Az autón az AA Cast következő megnyitásakor indul"
            }
        }
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
        finish()
    }
}

/** Az autóra küldött videó: YouTube-link, vagy a telefon médiatárában lévő videófájl. */
sealed class SharedVideo {
    data class YouTube(val url: String) : SharedVideo()
    data class File(val uri: Uri) : SharedVideo()

    companion object {
        // Egy elfelejtett küldés ne induljon el napokkal később.
        private const val MAX_AGE_MS = 12 * 60 * 60 * 1000L
        private val URL = Regex("""https?://\S+""")
        private val YOUTUBE_HOSTS = setOf("youtu.be", "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com")

        /** A megosztásból: YouTube-link a szövegben, vagy videófájl. Null, ha egyik sem. */
        fun from(context: Context, intent: Intent): SharedVideo? {
            if (intent.action != Intent.ACTION_SEND) return null
            val type = intent.type.orEmpty()
            if (type.startsWith("video/")) {
                val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) ?: return null
                return mediaStoreUri(context, stream)?.let(::File)
            }
            val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            return URL.findAll(text).map { it.value }
                .firstOrNull { Uri.parse(it).host?.lowercase() in YOUTUBE_HOSTS }
                ?.let(::YouTube)
        }

        /**
         * A videó a telefon médiatárában. A lejátszót a szerver indítja, ezért csak olyan címet adhatunk
         * át, amit a lejátszó maga is megnyithat: a médiatárét. Más appok saját címét (pl. a Saját
         * fájlokét) név és méret alapján keressük meg benne.
         */
        private fun mediaStoreUri(context: Context, uri: Uri): Uri? {
            if (uri.authority == MediaStore.AUTHORITY && uri.pathSegments.firstOrNull() != "picker") return uri
            if (!VideoStore.hasPermission(context)) return null
            return runCatching {
                val (name, size) = context.contentResolver.query(
                    uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null,
                )?.use { c -> if (c.moveToFirst()) c.getString(0) to c.getLong(1) else null } ?: return null
                context.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Video.Media._ID),
                    "${MediaStore.Video.Media.DISPLAY_NAME} = ? AND ${MediaStore.Video.Media.SIZE} = ?",
                    arrayOf(name, size.toString()),
                    null,
                )?.use { c ->
                    if (c.moveToFirst()) ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(0)) else null
                }
            }.onFailure { EventLog.log("Megosztott videó keresése sikertelen: $it") }.getOrNull()
        }

        fun put(context: Context, item: SharedVideo) = Prefs.setSharedVideo(
            context,
            when (item) {
                is YouTube -> "youtube|${item.url}"
                is File -> "file|${item.uri}"
            },
        )

        /** A várakozó küldés kivétele (egyszer indul el). Null, ha nincs, vagy túl régi. */
        fun take(context: Context): SharedVideo? {
            val (value, at) = Prefs.sharedVideo(context) ?: return null
            Prefs.setSharedVideo(context, null)
            if (System.currentTimeMillis() - at > MAX_AGE_MS) return null
            val kind = value.substringBefore('|')
            val data = value.substringAfter('|')
            return when (kind) {
                "youtube" -> YouTube(data)
                "file" -> File(Uri.parse(data))
                else -> null
            }
        }

        fun pending(context: Context): Boolean = Prefs.sharedVideo(context) != null
    }
}
