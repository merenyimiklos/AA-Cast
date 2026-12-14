package hu.tukor.aacast.shell

import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.IBinder

object SystemAccess {

    fun exec(vararg command: String): String {
        // A single output stream: read separately, a full stderr buffer would block the process.
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        return output
    }

    fun log(message: String) = System.err.println(message)

    fun service(name: String): IBinder = Class.forName("android.os.ServiceManager")
        .getMethod("getService", String::class.java).invoke(null, name) as IBinder

    fun serviceInterface(stubClass: String, serviceName: String): Any =
        Class.forName("$stubClass\$Stub").getMethod("asInterface", IBinder::class.java)
            .invoke(null, service(serviceName))!!

    fun createDisplayManager(): DisplayManager {
        val activityThread = Class.forName("android.app.ActivityThread")
        val thread = activityThread.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        activityThread.field("sCurrentActivityThread").set(null, thread)
        activityThread.field("mSystemThread").setBoolean(thread, true)
        runCatching { installConfigurationController(activityThread, thread) }
        val system = activityThread.getDeclaredMethod("getSystemContext").invoke(thread) as Context
        val shellContext = object : ContextWrapper(system) {
            override fun getPackageName() = SHELL_PACKAGE
            override fun getOpPackageName() = SHELL_PACKAGE
            override fun getApplicationContext(): Context = this
        }
        return DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }.newInstance(shellContext)
    }

    // Runs in the shell server (app_process), where the app's hidden API restrictions do not apply.
    @SuppressLint("BlockedPrivateApi")
    private fun installConfigurationController(activityThread: Class<*>, thread: Any) {
        val controllerClass = Class.forName("android.app.ConfigurationController")
        val internal = Class.forName("android.app.ActivityThreadInternal")
        val controller = controllerClass.getDeclaredConstructor(internal).apply { isAccessible = true }.newInstance(thread)
        controllerClass.getDeclaredMethod("setConfiguration", Configuration::class.java)
            .apply { isAccessible = true }.invoke(controller, Configuration().apply { setToDefaults() })
        activityThread.field("mConfigurationController").set(thread, controller)
    }

    private fun Class<*>.field(name: String) = getDeclaredField(name).apply { isAccessible = true }

    const val SHELL_PACKAGE = "com.android.shell"
}
