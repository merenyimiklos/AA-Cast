package hu.tukor.aacast.car

import android.content.Context
import hu.tukor.aacast.R
import hu.tukor.aacast.car.display.SurfaceOverlay
import hu.tukor.aacast.car.views.CarViews
import hu.tukor.aacast.car.views.ListOverlay

class SurfacePicker(context: Context, private val controller: CarController, private val onClosed: () -> Unit) {

    private var list: ListOverlay? = null

    val overlay = SurfaceOverlay(context) { displayContext ->
        val views = CarViews(displayContext)
        val backButton = { onClick: () -> Unit -> views.iconButton(R.drawable.ic_back, onClick) }
        val created = ListOverlay(displayContext, views, backButton, onClose = onClosed)
        created.showAppPicker(controller)
        list = created
        created.view
    }

    fun click(x: Float, y: Float) = overlay.click(x, y)

    fun close() {
        val shown = list
        if (shown != null) shown.close() else onClosed()
    }

    fun scroll(distanceY: Float) {
        list?.scrollBy(distanceY)
    }

    fun fling(velocityY: Float) {
        list?.fling(velocityY)
    }
}
