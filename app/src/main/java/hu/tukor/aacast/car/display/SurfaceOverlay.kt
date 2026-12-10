package hu.tukor.aacast.car.display

import android.app.Presentation
import android.content.Context
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Surface
import android.view.View

// Our own view on the car picture: drawn onto a private virtual display that the renderer puts above the panes.
class SurfaceOverlay(private val context: Context, private val createContent: (Context) -> View) {

    private var display: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var area = Rect()

    fun attach(surface: Surface, area: Rect, dpi: Int) {
        val existing = display
        if (existing == null) {
            create(surface, area, dpi)
        } else {
            if (area.width() != this.area.width() || area.height() != this.area.height()) {
                existing.resize(area.width(), area.height(), dpi)
            }
            existing.surface = surface
        }
        this.area = Rect(area)
    }

    fun detach() {
        display?.surface = null
    }

    fun release() {
        presentation?.dismiss()
        presentation = null
        display?.release()
        display = null
    }

    fun click(x: Float, y: Float) {
        val target = presentation ?: return
        if (!area.contains(x.toInt(), y.toInt())) return
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, time, action, x - area.left, y - area.top, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            target.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    private fun create(surface: Surface, area: Rect, dpi: Int) {
        val manager = context.getSystemService(DisplayManager::class.java)
        val created = manager.createVirtualDisplay(
            NAME, area.width(), area.height(), dpi, surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
        )
        display = created
        presentation = Presentation(context, created.display).apply {
            setContentView(createContent(this.context))
            show()
        }
    }

    private companion object {
        const val NAME = "AA Cast overlay"
    }
}
