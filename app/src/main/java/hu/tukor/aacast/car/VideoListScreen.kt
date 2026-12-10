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
import hu.tukor.aacast.R
import hu.tukor.aacast.media.VideoStore
import kotlin.concurrent.thread

class VideoListScreen(carContext: CarContext, private val onPick: (Uri) -> Unit) : Screen(carContext) {

    private data class Item(val video: VideoStore.Video, val thumbnail: CarIcon?)

    private var items: List<Item>? = null

    init {
        if (VideoStore.hasPermission(carContext)) {
            thread {
                val list = VideoStore.load(carContext, maxItems()).map { Item(it, null) }
                show(list)
                show(list.map { it.copy(thumbnail = thumbnail(it.video.uri)) })
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onGetTemplate(): Template {
        if (!VideoStore.hasPermission(carContext)) {
            return message(carContext.getString(R.string.videos_permission))
        }
        val list = items ?: return ListTemplate.Builder().setTitle(carContext.getString(R.string.videos_title)).setHeaderAction(Action.BACK).setLoading(true).build()
        if (list.isEmpty()) return message(carContext.getString(R.string.videos_none))
        val rows = ItemList.Builder()
        list.forEach { rows.addItem(row(it)) }
        return ListTemplate.Builder().setTitle(carContext.getString(R.string.videos_title)).setHeaderAction(Action.BACK).setSingleList(rows.build()).build()
    }

    private fun row(item: Item): Row {
        val row = Row.Builder()
            .setTitle(item.video.name)
            .addText(item.video.details)
            .setOnClickListener {
                onPick(item.video.uri)
                screenManager.pop()
            }
        item.thumbnail?.let { row.setImage(it, Row.IMAGE_TYPE_LARGE) }
        return row.build()
    }

    private fun thumbnail(uri: Uri): CarIcon? =
        VideoStore.thumbnail(carContext, uri, THUMBNAIL_PX)?.let { CarIcon.Builder(IconCompat.createWithBitmap(it)).build() }

    private fun show(list: List<Item>) = carContext.mainExecutor.execute {
        items = list
        invalidate()
    }

    private fun maxItems(): Int {
        if (carContext.carAppApiLevel < 2) return DEFAULT_LIMIT
        return carContext.getCarService(ConstraintManager::class.java)
            .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
    }

    @Suppress("DEPRECATION")
    private fun message(text: String) = MessageTemplate.Builder(text)
        .setTitle(carContext.getString(R.string.videos_title))
        .setHeaderAction(Action.BACK)
        .build()

    private companion object {
        const val THUMBNAIL_PX = 160
        const val DEFAULT_LIMIT = 6
    }
}
