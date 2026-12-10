package hu.tukor.aacast

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import hu.tukor.aacast.background.Notifications
import hu.tukor.aacast.connection.ShellGate

class KeepAliveService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground()
        ShellGate.autoStart()
        return START_STICKY
    }

    private fun startForeground() {
        val notification = Notifications.builder(this, Notifications.Channel.KEEP_ALIVE)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("AA Cast készenlétben")
            .setContentText("Autó csatlakozásakor magától elindítja a szervert")
            .setContentIntent(Notifications.openApp(this))
            .setOngoing(true)
            .setSilent(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, Notifications.KEEP_ALIVE_ID, notification, type)
    }

    companion object {
        fun start(context: Context) {
            val app = context.applicationContext
            runCatching { app.startForegroundService(Intent(app, KeepAliveService::class.java)) }
                .onFailure { EventLog.log("Készenléti szolgáltatás indítása sikertelen: $it") }
        }
    }
}
