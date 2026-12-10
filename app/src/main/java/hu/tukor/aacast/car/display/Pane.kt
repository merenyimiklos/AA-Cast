package hu.tukor.aacast.car.display

import android.graphics.Rect
import hu.tukor.aacast.shell.DisplaySlot

class Pane(val slot: Int) {
    var displayId: Int? = null
    var size: Rect? = null
    var drawn: Rect? = null

    val name: String get() = if (slot == DisplaySlot.MAP) "Térkép" else "videó"

    fun forgetDisplay() {
        displayId = null
        size = null
    }

    fun toDisplay(x: Float, y: Float): DisplayPoint? {
        val drawn = drawn ?: return null
        val size = size ?: return null
        val px = ((x - drawn.left) * size.width() / drawn.width()).coerceIn(0f, size.width() - 1f)
        val py = ((y - drawn.top) * size.height() / drawn.height()).coerceIn(0f, size.height() - 1f)
        return DisplayPoint(slot, px, py)
    }
}

class DisplayPoint(val slot: Int, val x: Float, val y: Float)
