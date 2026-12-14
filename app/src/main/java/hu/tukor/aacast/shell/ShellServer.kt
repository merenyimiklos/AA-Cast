package hu.tukor.aacast.shell

import android.app.ActivityManager
import android.content.AttributionSource
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.Process
import hu.tukor.aacast.ShellBinderProvider
import java.io.File
import kotlin.concurrent.thread
import kotlin.system.exitProcess

object ShellServer {

    const val PROCESS_NAME = "aacast_server"
    private const val APP_PACKAGE = "hu.tukor.aacast"
    private const val POLL_MS = 2000L

    private val activityManager: Any by lazy {
        ActivityManager::class.java.getMethod("getService").invoke(null)!!
    }

    @JvmStatic
    @Suppress("DEPRECATION")
    fun main(args: Array<String>) {
        Looper.prepareMainLooper()
        val service = ShellService()
        thread(name = "AA Cast binder") { serveApp(service) }
        Looper.loop()
    }

    private fun serveApp(service: ShellService) {
        val apk = File(System.getProperty("java.class.path").orEmpty())
        var servedPid = NO_PID
        while (true) {
            if (!apk.exists()) exitProcess(0)
            val app = runCatching { appProcess() }.getOrNull()
            val pid = app?.pid ?: NO_PID
            if (pid != servedPid) {
                if (servedPid != NO_PID) service.releaseAll()
                service.clientUid = app?.uid ?: ShellService.NO_CLIENT
                servedPid = if (app != null && runCatching { deliver(service) }.isSuccess) pid else NO_PID
            }
            Thread.sleep(POLL_MS)
        }
    }

    private fun appProcess(): ActivityManager.RunningAppProcessInfo? {
        @Suppress("UNCHECKED_CAST")
        val processes = activityManager.javaClass.getMethod("getRunningAppProcesses").invoke(activityManager)
            as List<ActivityManager.RunningAppProcessInfo>?
        return processes?.firstOrNull { it.processName == APP_PACKAGE }
    }

    private fun deliver(service: ShellService) {
        val am = activityManager
        val token = Binder()
        val holder = am.javaClass.getMethod(
            "getContentProviderExternal", String::class.java, Int::class.javaPrimitiveType,
            IBinder::class.java, String::class.java,
        ).invoke(am, ShellBinderProvider.AUTHORITY, 0, token, PROCESS_NAME)
            ?: throw IllegalStateException("The AA Cast provider is not available")
        try {
            val provider = holder.javaClass.getField("provider").get(holder)!!
            val extras = Bundle().apply { putBinder(ShellBinderProvider.KEY_BINDER, service) }
            callProvider(provider, extras)
        } finally {
            runCatching {
                am.javaClass.getMethod(
                    "removeContentProviderExternalAsUser", String::class.java, IBinder::class.java, Int::class.javaPrimitiveType,
                ).invoke(am, ShellBinderProvider.AUTHORITY, token, 0)
            }
        }
    }

    private fun callProvider(provider: Any, extras: Bundle) {
        val call = provider.javaClass.methods.filter { it.name == "call" }
        val authority = ShellBinderProvider.AUTHORITY
        val method = ShellBinderProvider.METHOD
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val source = AttributionSource.Builder(Process.myUid()).setPackageName(SystemAccess.SHELL_PACKAGE).build()
            call.first { it.parameterTypes.size == 5 }.invoke(provider, source, authority, method, null, extras)
        } else {
            call.first { it.parameterTypes.size == 6 }
                .invoke(provider, SystemAccess.SHELL_PACKAGE, null, authority, method, null, extras)
        }
    }

    private const val NO_PID = -1
}
