package hu.tukor.aacast

import android.app.ActivityManager
import android.content.AttributionSource
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.Process
import java.io.File
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Az AA Cast jogosult szervere: shell (fejlesztői) joggal fut, az [AdbStarter] indítja a vezeték
 * nélküli hibakeresésen át (`app_process`). Benne fut a [ShellService], amit az appnak a
 * [ShellBinderProvider]-en keresztül adunk át, valahányszor az app (újra)indul.
 *
 * A szerver a telefon újraindításáig fut, a hibakeresés kikapcsolása után is. Az app frissítésekor
 * kilép, az új verzió újat indít.
 */
object ShellServer {

    const val PROCESS_NAME = "aacast_server"
    private const val PACKAGE = "hu.tukor.aacast"
    private const val POLL_MS = 2000L

    @JvmStatic
    fun main(args: Array<String>) {
        Looper.prepareMainLooper()
        val service = ShellService()
        thread(name = "AA Cast binder") { deliverLoop(service) }
        Looper.loop()
    }

    /** Figyeli az app folyamatát: az újonnan indult appnak átadjuk a szolgáltatást. */
    private fun deliverLoop(service: ShellService) {
        val apk = File(System.getProperty("java.class.path").orEmpty())
        var deliveredPid = -1
        while (true) {
            // Az app frissítése után a régi APK eltűnik: kilépünk, az új verzió újat indít.
            if (!apk.exists()) exitProcess(0)
            val pid = runCatching { appPid() }.getOrNull() ?: -1
            if (pid != deliveredPid) {
                // Az app leállt: a második kijelzők (és a rajtuk futó appok) vele együtt megszűnnek.
                if (deliveredPid != -1) service.releaseAll()
                deliveredPid = if (pid != -1 && runCatching { deliver(service) }.isSuccess) pid else -1
            }
            Thread.sleep(POLL_MS)
        }
    }

    private val activityManager: Any by lazy {
        ActivityManager::class.java.getMethod("getService").invoke(null)!!
    }

    private fun appPid(): Int? {
        val am = activityManager
        @Suppress("UNCHECKED_CAST")
        val processes = am.javaClass.getMethod("getRunningAppProcesses").invoke(am)
            as List<ActivityManager.RunningAppProcessInfo>?
        return processes?.firstOrNull { it.processName == PACKAGE }?.pid
    }

    /** A szolgáltatás átadása az app providerének. */
    private fun deliver(service: ShellService) {
        val am = activityManager
        val token = Binder()
        val holder = am.javaClass.getMethod(
            "getContentProviderExternal", String::class.java, Int::class.javaPrimitiveType,
            IBinder::class.java, String::class.java,
        ).invoke(am, ShellBinderProvider.AUTHORITY, 0, token, PROCESS_NAME)
            ?: throw IllegalStateException("Az AA Cast providere nem érhető el")
        try {
            val provider = holder.javaClass.getField("provider").get(holder)!!
            val extras = Bundle().apply { putBinder(ShellBinderProvider.KEY_BINDER, service) }
            val call = provider.javaClass.methods.filter { it.name == "call" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val source = AttributionSource.Builder(Process.myUid()).setPackageName(SHELL_PACKAGE).build()
                call.first { it.parameterTypes.size == 5 }
                    .invoke(provider, source, ShellBinderProvider.AUTHORITY, ShellBinderProvider.METHOD, null, extras)
            } else {
                call.first { it.parameterTypes.size == 6 }
                    .invoke(provider, SHELL_PACKAGE, null, ShellBinderProvider.AUTHORITY, ShellBinderProvider.METHOD, null, extras)
            }
        } finally {
            runCatching {
                am.javaClass.getMethod("removeContentProviderExternalAsUser", String::class.java, IBinder::class.java, Int::class.javaPrimitiveType)
                    .invoke(am, ShellBinderProvider.AUTHORITY, token, 0)
            }
        }
    }

    private const val SHELL_PACKAGE = "com.android.shell"
}
