package hu.tukor.aacast.car

import android.net.Uri
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import hu.tukor.aacast.VideoStore
import kotlin.concurrent.thread

/** A telefonon tárolt videók (legújabb elöl); a kiválasztottat a Samsung Videólejátszó játssza le. */
class VideoListScreen(
    carContext: CarContext,
    private val onPick: (Uri) -> Unit,
) : Screen(carContext) {

    private data class Item(val video: VideoStore.Video, val thumb: CarIcon?)

    private var items: List<Item>? = null

    init {
        if (VideoStore.hasPermission(carContext)) {
            // Előbb a lista jelenik meg, a bélyegképek utána töltődnek be.
            thread {
                val list = VideoStore.load(carContext, maxItems()).map { Item(it, null) }
                show(list)
                show(list.map { it.copy(thumb = loadThumbnail(it.video.uri)) })
            }
        }
    }

    override fun onGetTemplate(): Template {
        if (!VideoStore.hasPermission(carContext)) {
            return message("Engedélyezd a videók elérését a telefonon az AA Cast alkalmazásban.")
        }
        val list = items
        @Suppress("DEPRECATION")
        val builder = ListTemplate.Builder().setTitle("Videók").setHeaderAction(Action.BACK)
        if (list == null) return builder.setLoading(true).build()
        if (list.isEmpty()) return message("Nem találtam videót a telefonon.")

        val rows = ItemList.Builder()
        list.forEach { item ->
            val row = Row.Builder()
                .setTitle(item.video.name)
                .addText(item.video.details)
                .setOnClickListener {
                    onPick(item.video.uri)
                    screenManager.pop()
                }
            item.thumb?.let { row.setImage(it, Row.IMAGE_TYPE_LARGE) }
            rows.addItem(row.build())
        }
        return builder.setSingleList(rows.build()).build()
    }

    private fun loadThumbnail(uri: Uri): CarIcon? =
        VideoStore.thumbnail(carContext, uri, THUMB_PX)?.let { CarIcon.Builder(IconCompat.createWithBitmap(it)).build() }

    private fun show(list: List<Item>) = carContext.mainExecutor.execute {
        items = list
        invalidate()
    }

    /** Vezetés közben az autó korlátozhatja a lista hosszát. */
    private fun maxItems(): Int {
        if (carContext.carAppApiLevel < 2) return DEFAULT_LIMIT
        return carContext.getCarService(ConstraintManager::class.java)
            .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
    }

    @Suppress("DEPRECATION")
    private fun message(text: String) = MessageTemplate.Builder(text)
        .setTitle("Videók")
        .setHeaderAction(Action.BACK)
        .build()

    private companion object {
        const val THUMB_PX = 160
        const val DEFAULT_LIMIT = 6
    }
}
