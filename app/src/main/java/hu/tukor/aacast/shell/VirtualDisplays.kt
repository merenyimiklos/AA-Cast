package hu.tukor.aacast.shell

import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.view.Surface

class VirtualDisplays(private val displayManager: DisplayManager) {

    private val displays = arrayOfNulls<VirtualDisplay>(DisplaySlot.COUNT)

    val slots: IntRange get() = displays.indices

    fun create(slot: Int, surface: Surface?, width: Int, height: Int, dpi: Int): Int {
        val display = displayManager.createVirtualDisplay("AA Cast $slot", width, height, dpi, surface, FLAGS)
        displays[slot] = display
        return display.display.displayId
    }

    fun setSurface(slot: Int, surface: Surface?) {
        displays[slot]?.surface = surface
    }

    fun resize(slot: Int, width: Int, height: Int, dpi: Int) {
        displays[slot]?.resize(width, height, dpi)
    }

    fun release(slot: Int) {
        displays[slot]?.release()
        displays[slot] = null
    }

    fun displayId(slot: Int): Int? = displays[slot]?.display?.displayId

    fun validDisplayId(slot: Int): Int? = displays[slot]?.display?.takeIf { it.isValid }?.displayId

    fun requireDisplayId(slot: Int): Int = validDisplayId(slot) ?: throw IllegalStateException(ShellProtocol.NO_DISPLAY)

    fun validDisplayIds(): Set<Int> = slots.mapNotNull(::validDisplayId).toSet()

    private companion object {
        const val PUBLIC = 1 shl 0
        const val OWN_CONTENT_ONLY = 1 shl 3
        const val SUPPORTS_TOUCH = 1 shl 6
        const val DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
        const val TRUSTED = 1 shl 10
        const val OWN_DISPLAY_GROUP = 1 shl 11
        const val ALWAYS_UNLOCKED = 1 shl 12
        const val TOUCH_FEEDBACK_DISABLED = 1 shl 13
        const val OWN_FOCUS = 1 shl 14

        // Without ROTATES_WITH_CONTENT: apps requesting portrait would otherwise turn the picture sideways.
        const val FLAGS = PUBLIC or OWN_CONTENT_ONLY or SUPPORTS_TOUCH or DESTROY_CONTENT_ON_REMOVAL or
            TRUSTED or OWN_DISPLAY_GROUP or ALWAYS_UNLOCKED or TOUCH_FEEDBACK_DISABLED or OWN_FOCUS
    }
}
