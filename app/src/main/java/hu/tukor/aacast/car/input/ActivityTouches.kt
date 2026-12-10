package hu.tukor.aacast.car.input

import android.view.MotionEvent
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.car.display.DisplayLink

class ActivityTouches(private val link: DisplayLink, private val onTouchStart: () -> Unit) {

    private var secondFingerDown = false

    fun onTouch(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            onTouchStart()
            secondFingerDown = false
        }
        if (isExtraFinger(event)) return true
        val first = link.toDisplay(event.getX(0), event.getY(0), clamp = true) ?: return false
        val second = if (event.pointerCount > 1) link.toDisplayIn(first.slot, event.getX(1), event.getY(1)) else null
        val slot = first.slot
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                EventLog.log("Érintés: %.0f, %.0f".format(first.x, first.y))
                link.send { touch(MotionEvent.ACTION_DOWN, first.x, first.y, slot) }
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (second != null && !secondFingerDown) {
                secondFingerDown = true
                link.send { twoFingers(MotionEvent.ACTION_POINTER_DOWN, first.x, first.y, second.x, second.y, slot) }
            }
            MotionEvent.ACTION_MOVE -> if (secondFingerDown && second != null) {
                link.send { twoFingers(MotionEvent.ACTION_MOVE, first.x, first.y, second.x, second.y, slot) }
            } else {
                link.send { touch(MotionEvent.ACTION_MOVE, first.x, first.y, slot) }
            }
            MotionEvent.ACTION_POINTER_UP -> if (secondFingerDown && second != null) {
                secondFingerDown = false
                link.send { twoFingers(MotionEvent.ACTION_POINTER_UP, first.x, first.y, second.x, second.y, slot) }
                if (event.actionIndex == 0) link.send { touch(MotionEvent.ACTION_MOVE, second.x, second.y, slot) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                secondFingerDown = false
                link.send { touch(MotionEvent.ACTION_UP, first.x, first.y, slot) }
            }
        }
        return true
    }

    private fun isExtraFinger(event: MotionEvent): Boolean {
        val pointerChange = event.actionMasked == MotionEvent.ACTION_POINTER_DOWN ||
            event.actionMasked == MotionEvent.ACTION_POINTER_UP
        return pointerChange && event.actionIndex > 1
    }
}
