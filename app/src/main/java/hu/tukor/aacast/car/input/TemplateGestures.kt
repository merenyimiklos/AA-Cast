package hu.tukor.aacast.car.input

import android.graphics.PointF
import android.os.Handler
import android.view.MotionEvent
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.car.display.DisplayLink
import kotlin.math.sqrt

// A sablonos felület nem ad valódi érintéseket, csak kész mozdulatokat: ezekből rakunk össze ujjmozgást.
class TemplateGestures(private val link: DisplayLink, private val handler: Handler) {

    private class Pinch(
        val slot: Int,
        val centerX: Float,
        val centerY: Float,
        val vertical: Boolean,
        val minSpan: Float,
        val maxSpan: Float,
    ) {
        var span = sqrt(minSpan * maxSpan)

        fun restarted() = Pinch(slot, centerX, centerY, vertical, minSpan, maxSpan)

        fun finger(index: Int): PointF {
            val offset = if (index == 0) -span / 2 else span / 2
            return if (vertical) PointF(centerX, centerY + offset) else PointF(centerX + offset, centerY)
        }
    }

    var dpi = 0

    private var dragPosition: PointF? = null
    private var dragSlot = 0
    private val endDrag = Runnable { finishDrag() }

    private var pinch: Pinch? = null
    private val endPinch = Runnable { finishPinch() }

    fun click(x: Float, y: Float) {
        val point = link.toDisplay(x, y) ?: return
        EventLog.log("Koppintás (%d): %.0f, %.0f".format(point.slot, point.x, point.y))
        link.send { touch(MotionEvent.ACTION_DOWN, point.x, point.y, point.slot) }
        link.send { touch(MotionEvent.ACTION_UP, point.x, point.y, point.slot) }
    }

    fun scroll(distanceX: Float, distanceY: Float) {
        if (pinch != null) return
        if (dragPosition == null) dragSlot = link.focusSlot
        val slot = dragSlot
        val bounds = link.displaySize(slot) ?: return
        val position = dragPosition ?: PointF(bounds.exactCenterX(), bounds.exactCenterY()).also {
            link.send { touch(MotionEvent.ACTION_DOWN, it.x, it.y, slot) }
            dragPosition = it
        }
        position.set(
            (position.x - distanceX).coerceIn(0f, bounds.width() - 1f),
            (position.y - distanceY).coerceIn(0f, bounds.height() - 1f),
        )
        link.send { touch(MotionEvent.ACTION_MOVE, position.x, position.y, slot) }
        handler.removeCallbacks(endDrag)
        handler.postDelayed(endDrag, DRAG_IDLE_MS)
    }

    fun fling(velocityX: Float, velocityY: Float) {
        val position = dragPosition ?: return
        handler.removeCallbacks(endDrag)
        val slot = dragSlot
        val bounds = link.displaySize(slot) ?: return
        position.set(
            (position.x + velocityX * FLING_FACTOR).coerceIn(0f, bounds.width() - 1f),
            (position.y + velocityY * FLING_FACTOR).coerceIn(0f, bounds.height() - 1f),
        )
        link.send { touch(MotionEvent.ACTION_MOVE, position.x, position.y, slot) }
        finishDrag()
    }

    fun scale(focusX: Float, focusY: Float, scaleFactor: Float) {
        if (!scaleFactor.isFinite() || scaleFactor <= 0f) return
        val current = pinch ?: startPinch(focusX, focusY) ?: return
        var span = current.span * scaleFactor
        if (span > current.maxSpan || span < current.minSpan) {
            finishPinch()
            val restarted = putFingersDown(current.restarted())
            span = (restarted.span * scaleFactor).coerceIn(restarted.minSpan, restarted.maxSpan)
        }
        pinch?.let {
            it.span = span
            sendFingers(it, MotionEvent.ACTION_MOVE)
        }
        handler.removeCallbacks(endPinch)
        handler.postDelayed(endPinch, PINCH_IDLE_MS)
    }

    fun cancel() {
        handler.removeCallbacks(endDrag)
        dragPosition = null
        handler.removeCallbacks(endPinch)
        pinch = null
    }

    private fun finishDrag() {
        val position = dragPosition ?: return
        dragPosition = null
        val slot = dragSlot
        link.send { touch(MotionEvent.ACTION_UP, position.x, position.y, slot) }
    }

    private fun startPinch(focusX: Float, focusY: Float): Pinch? {
        if (dragPosition != null) {
            handler.removeCallbacks(endDrag)
            finishDrag()
        }
        val focus = if (focusX >= 0f && focusY >= 0f) link.toDisplay(focusX, focusY) else null
        val slot = focus?.slot ?: link.focusSlot
        val bounds = link.displaySize(slot) ?: return null
        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        val centerX = (focus?.x ?: (width / 2)).coerceIn(width * EDGE_MARGIN, width * (1 - EDGE_MARGIN))
        val centerY = (focus?.y ?: (height / 2)).coerceIn(height * EDGE_MARGIN, height * (1 - EDGE_MARGIN))
        val roomX = minOf(centerX, width - 1 - centerX)
        val roomY = minOf(centerY, height - 1 - centerY)
        val minSpan = (dpi.takeIf { it > 0 } ?: DEFAULT_DPI) * MIN_SPAN_INCH
        val maxSpan = (2 * maxOf(roomX, roomY) * 0.95f).coerceAtLeast(minSpan * 2)
        EventLog.log("Csippentés (%d): %.0f, %.0f".format(slot, centerX, centerY))
        return putFingersDown(Pinch(slot, centerX, centerY, vertical = roomY > roomX, minSpan, maxSpan))
    }

    private fun putFingersDown(newPinch: Pinch): Pinch {
        val first = newPinch.finger(0)
        link.send { touch(MotionEvent.ACTION_DOWN, first.x, first.y, newPinch.slot) }
        sendFingers(newPinch, MotionEvent.ACTION_POINTER_DOWN)
        pinch = newPinch
        return newPinch
    }

    private fun finishPinch() {
        handler.removeCallbacks(endPinch)
        val current = pinch ?: return
        pinch = null
        sendFingers(current, MotionEvent.ACTION_POINTER_UP)
        val first = current.finger(0)
        link.send { touch(MotionEvent.ACTION_UP, first.x, first.y, current.slot) }
    }

    private fun sendFingers(target: Pinch, action: Int) {
        val first = target.finger(0)
        val second = target.finger(1)
        link.send { twoFingers(action, first.x, first.y, second.x, second.y, target.slot) }
    }

    private companion object {
        const val DRAG_IDLE_MS = 250L
        const val FLING_FACTOR = 0.1f
        const val PINCH_IDLE_MS = 300L
        const val EDGE_MARGIN = 0.2f
        const val MIN_SPAN_INCH = 0.25f
        const val DEFAULT_DPI = 160
    }
}
