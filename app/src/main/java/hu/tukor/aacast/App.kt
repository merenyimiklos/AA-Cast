package hu.tukor.aacast

import android.app.Application
import hu.tukor.aacast.background.CarConnectionWatcher
import hu.tukor.aacast.background.CarEntryMode
import hu.tukor.aacast.connection.ShellGate

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        EventLog.init(this)
        EventLog.log("Alkalmazás elindult")
        CarEntryMode.apply(this)
        ShellGate.init(this)
        CarConnectionWatcher.init(this)
        KeepAliveService.start(this)
    }
}
