package hu.tukor.aacast.car

import android.content.Context
import android.view.KeyEvent
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.background.CarEvents
import hu.tukor.aacast.car.display.DisplayLink
import hu.tukor.aacast.connection.ShellGate
import hu.tukor.aacast.media.SharedVideo

class CarController(private val context: Context, private val ui: Ui) {

    interface Ui {
        fun requestSurface()
        fun showMessage(text: String)
        fun announce(text: String)
        fun refresh()
        fun onShellStateChanged()
        fun onMovedChanged()
        fun openPicker()
        fun openVideoList()
    }

    val link = DisplayLink(
        context,
        requestSurface = { ui.requestSurface() },
        showMessage = { ui.showMessage(it) },
        onMovedChanged = { ui.onMovedChanged() },
    )

    var overheated = false
        private set

    private var videoListShown = false

    private val messageListener: (String) -> Unit = { ui.announce(it) }
    private val shellStateListener: () -> Unit = {
        ui.onShellStateChanged()
        link.attach()
    }
    private val overheatListener: () -> Unit = {
        overheated = true
        link.stop()
        ui.refresh()
    }
    private val cooledListener: () -> Unit = {
        if (overheated) {
            EventLog.log("Lehűlt: lejátszás folytatása")
            overheated = false
            link.resume()
            ui.refresh()
        }
    }

    fun start() {
        ShellGate.onStateChanged.add(shellStateListener)
        CarEvents.onMessage.add(messageListener)
        CarEvents.onOverheat.add(overheatListener)
        CarEvents.onCooled.add(cooledListener)
    }

    fun release() {
        ShellGate.onStateChanged.remove(shellStateListener)
        CarEvents.onMessage.remove(messageListener)
        CarEvents.onOverheat.remove(overheatListener)
        CarEvents.onCooled.remove(cooledListener)
        link.release()
    }

    fun restartAfterOverheat() {
        overheated = false
        ui.refresh()
        link.resume()
    }

    fun openStartupLists(pickerOpen: Boolean) {
        val sharedPending = SharedVideo.pending(context)
        if (link.currentApp == null && !pickerOpen && !sharedPending) ui.openPicker()
        val needsVideoList = link.currentApp == CarApps.SAMSUNG_VIDEO && !link.videoStarted
        if (needsVideoList && !videoListShown && !sharedPending) {
            videoListShown = true
            ui.openVideoList()
        }
    }

    fun pick(pkg: String, withMap: Boolean) {
        EventLog.log("App választva: $pkg${if (withMap) " (Térkép mellett)" else ""}")
        val alreadyRunning = pkg == link.currentApp && pkg != CarApps.SAMSUNG_VIDEO && !link.videoMoved
        link.mapEnabled = withMap
        if (!alreadyRunning) link.launch(pkg)
        if (pkg == CarApps.SAMSUNG_VIDEO) ui.openVideoList()
    }

    fun addMapBesideCurrentApp(): Boolean {
        if (link.currentApp == null || link.mapEnabled) return false
        link.mapEnabled = true
        return true
    }

    fun back() = pressKey("Vissza", KeyEvent.KEYCODE_BACK)

    fun seekBack() = pressKey("vissza 10 mp", KeyEvent.KEYCODE_DPAD_LEFT)

    fun seekForward() = pressKey("előre 10 mp", KeyEvent.KEYCODE_DPAD_RIGHT)

    fun playPause() = pressKey("play/pause", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)

    fun home() {
        EventLog.log("Gomb: appválasztó")
        ui.openPicker()
    }

    fun bringBack() {
        EventLog.log("Gomb: vissza az autóra")
        link.bringBack()
    }

    private fun pressKey(name: String, keyCode: Int) {
        EventLog.log("Gomb: $name")
        link.send { key(keyCode) }
    }

    companion object {
        const val OVERHEAT_MESSAGE =
            "A telefon túlmelegedett, ezért a lejátszás leállt. Hagyd hűlni — magától folytatja, vagy indítsd újra."
    }
}
