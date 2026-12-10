package hu.tukor.aacast.car

import android.view.KeyEvent
import hu.tukor.aacast.EventLog

/**
 * Közös autós UI-logika a sablonos [SecondScreen] és a [CarActivity] között: appválasztás,
 * gombsor, túlmelegedés szövege. A két felület más API-t használ (template vs View), ezért
 * csak a döntések és a [DisplayLink] hívások vannak itt.
 */
object CarSessionActions {

    const val OVERHEAT_MESSAGE =
        "A telefon túlmelegedett, ezért a lejátszás leállt. Hagyd hűlni — magától folytatja, vagy indítsd újra."

    /**
     * Appválasztás: Térkép be/ki, indítás ha kell.
     * @return true, ha a Samsung videólista kell (nincs saját listája a lejátszónak).
     */
    fun pick(link: DisplayLink, pkg: String, withMap: Boolean): Boolean {
        EventLog.log("App választva: $pkg${if (withMap) " (Térkép mellett)" else ""}")
        // A már futó app újraválasztása csak a Térképet kapcsolja ki, az appot nem indítja újra
        // (ha a telefonra került, a launch visszahozza).
        val running = pkg == link.currentApp && pkg != AppPickerScreen.SAMSUNG_VIDEO && !link.videoMoved
        link.mapEnabled = withMap
        if (!running) link.launch(pkg)
        return pkg == AppPickerScreen.SAMSUNG_VIDEO
    }

    /**
     * Térkép gomb: ha már fut videós app és a Térkép még nem látszik, mellé nyílik.
     * @return true, ha a Térkép azonnal bekapcsolt; false, ha meg kell kérdezni, mi legyen mellette.
     */
    fun addMapBesideCurrent(link: DisplayLink): Boolean {
        if (link.currentApp != null && !link.mapEnabled) {
            link.mapEnabled = true
            return true
        }
        return false
    }

    fun pressBack(link: DisplayLink) {
        EventLog.log("Gomb: Vissza")
        link.send { key(KeyEvent.KEYCODE_BACK) }
    }

    fun seekBack(link: DisplayLink) {
        EventLog.log("Gomb: vissza 10 mp")
        link.send { key(KeyEvent.KEYCODE_DPAD_LEFT) }
    }

    fun seekForward(link: DisplayLink) {
        EventLog.log("Gomb: előre 10 mp")
        link.send { key(KeyEvent.KEYCODE_DPAD_RIGHT) }
    }

    fun playPause(link: DisplayLink) {
        EventLog.log("Gomb: play/pause")
        link.send { key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
    }

    fun openPicker(link: DisplayLink, open: () -> Unit) {
        EventLog.log("Gomb: appválasztó")
        open()
    }

    fun bringBack(link: DisplayLink) {
        EventLog.log("Gomb: vissza az autóra")
        link.bringBack()
    }
}
