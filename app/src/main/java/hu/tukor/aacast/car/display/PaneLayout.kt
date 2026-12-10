package hu.tukor.aacast.car.display

import android.graphics.Rect
import kotlin.math.roundToInt

class PaneLayout(val map: Rect?, val videoDisplay: Rect, val videoDrawn: Rect) {

    companion object {
        private const val MAP_MIN_FRAME_WIDTH_PX = 600
        private const val GAP_PX = 6

        // A videó kijelzője a teljes kerethez méreteződik, a látható részbe csak kicsinyítve kerül:
        // így a gombok megjelenésekor nem kell átméretezni, és a YouTube nem építi újra a lejátszóját.
        fun compute(frame: Rect, visible: Rect, withMap: Boolean): PaneLayout {
            if (!withMap || frame.width() < MAP_MIN_FRAME_WIDTH_PX) return PaneLayout(null, frame, fit(frame, visible))
            val map = Rect(frame.left, frame.top, frame.left + frame.width() / 3, frame.bottom)
            val videoLeft = map.right + GAP_PX
            val videoDisplay = Rect(videoLeft, frame.top, frame.right, frame.bottom)
            val videoVisible = Rect(videoLeft, visible.top, visible.right, visible.bottom)
            return PaneLayout(map, videoDisplay, fit(videoDisplay, videoVisible))
        }

        private fun fit(size: Rect, into: Rect): Rect {
            if (size.width() <= 0 || size.height() <= 0) return Rect(into)
            val scale = minOf(into.width().toFloat() / size.width(), into.height().toFloat() / size.height(), 1f)
            val width = (size.width() * scale).roundToInt()
            val height = (size.height() * scale).roundToInt()
            val left = into.left + (into.width() - width) / 2
            val top = into.top + (into.height() - height) / 2
            return Rect(left, top, left + width, top + height)
        }
    }
}
