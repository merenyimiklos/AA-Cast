package hu.tukor.aacast

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        EventLog.init(this)
        EventLog.log("Alkalmazás elindult")
        // Play-telepítésnél a sablonos út (gyári AA sáv) kapja az indítót; különben activity fallback.
        CarEntryMode.apply(this)
        ShellGate.init(this)
        CarSessionWatcher.init(this)
        KeepAliveService.start(this)
    }
}
