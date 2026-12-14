package hu.tukor.aacast.shell

import android.annotation.SuppressLint
import android.content.Context
import android.os.IBinder
import android.os.SystemClock
import android.view.Display

class PhonePower {

    private var lastKeepAwake = 0L
    private var keepAwakeFailed = false

    private val powerManager: Any by lazy {
        SystemAccess.serviceInterface("android.os.IPowerManager", Context.POWER_SERVICE)
    }
    private val userActivityMethod by lazy {
        powerManager.javaClass.methods.first { it.name == "userActivity" && it.parameterTypes.size in 3..4 }
    }
    private val setDisplayPowerMode by lazy {
        Class.forName("android.view.SurfaceControl")
            .getMethod("setDisplayPowerMode", IBinder::class.java, Int::class.javaPrimitiveType)
    }
    private val physicalDisplayTokens: () -> List<IBinder> by lazy { loadPhysicalDisplayTokens() }

    fun setPanel(on: Boolean) {
        val mode = if (on) POWER_MODE_NORMAL else POWER_MODE_OFF
        physicalDisplayTokens().forEach { setDisplayPowerMode.invoke(null, it, mode) }
        if (!on) keepAwake()
    }

    // The lock screen puts the system to sleep after a few seconds; only user activity postpones it.
    private fun keepAwake() {
        val now = SystemClock.uptimeMillis()
        if (now - lastKeepAwake < KEEP_AWAKE_INTERVAL_MS) return
        lastKeepAwake = now
        runCatching {
            if (userActivityMethod.parameterTypes.size == 4) {
                userActivityMethod.invoke(powerManager, Display.DEFAULT_DISPLAY, now, USER_ACTIVITY_EVENT_OTHER, 0)
            } else {
                userActivityMethod.invoke(powerManager, now, USER_ACTIVITY_EVENT_OTHER, 0)
            }
        }.onFailure {
            if (!keepAwakeFailed) SystemAccess.log("keepAwake: $it")
            keepAwakeFailed = true
        }
    }

    fun sleepReason(): String {
        val lines = SystemAccess.exec("dumpsys", "power").lineSequence().map { it.trim() }.toList()
        return phoneGroupSleepReason(lines) ?: globalSleepReason(lines)
    }

    // The phone's own display group is needed: in car mode the global reason sticks at an old value.
    private fun phoneGroupSleepReason(lines: List<String>): String? {
        val group = lines.indexOf("groupId: 0")
        if (group < 0) return null
        val code = lines.drop(group + 1).takeWhile { !it.startsWith("groupId:") }
            .firstOrNull { it.startsWith(GROUP_SLEEP_REASON_KEY) }
            ?.substringAfter(GROUP_SLEEP_REASON_KEY)?.trim()?.toIntOrNull()
            ?: return null
        return SLEEP_REASON_NAMES.getOrElse(code) { "reason_$code" }
    }

    private fun globalSleepReason(lines: List<String>): String = GLOBAL_SLEEP_REASON_KEYS.firstNotNullOfOrNull { key ->
        lines.firstOrNull { it.startsWith(key) }?.substringAfter(key)?.substringBefore(' ')?.trim()
    }.orEmpty()

    // Runs in the shell server (app_process), where the app's hidden API restrictions do not apply.
    @SuppressLint("BlockedPrivateApi")
    private fun loadPhysicalDisplayTokens(): () -> List<IBinder> {
        val loader = Class.forName("com.android.internal.os.ClassLoaderFactory").getDeclaredMethod(
            "createClassLoader", String::class.java, String::class.java, String::class.java,
            ClassLoader::class.java, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, String::class.java,
        ).invoke(null, "/system/framework/services.jar", null, null, ClassLoader.getSystemClassLoader(), 0, true, null)
            as ClassLoader
        val displayControl = loader.loadClass("com.android.server.display.DisplayControl")
        Runtime::class.java.getDeclaredMethod("loadLibrary0", Class::class.java, String::class.java)
            .apply { isAccessible = true }.invoke(Runtime.getRuntime(), displayControl, "android_servers")
        val ids = displayControl.getMethod("getPhysicalDisplayIds")
        val token = displayControl.getMethod("getPhysicalDisplayToken", Long::class.javaPrimitiveType)
        return { (ids.invoke(null) as LongArray).map { token.invoke(null, it) as IBinder } }
    }

    private companion object {
        const val KEEP_AWAKE_INTERVAL_MS = 1000L
        const val USER_ACTIVITY_EVENT_OTHER = 0
        const val POWER_MODE_OFF = 0
        const val POWER_MODE_NORMAL = 2
        const val GROUP_SLEEP_REASON_KEY = "mLastSleepReason="
        val GLOBAL_SLEEP_REASON_KEYS = listOf("mLastGlobalSleepReason=", "mLastSleepReason=")

        val SLEEP_REASON_NAMES = listOf(
            "application", "device_admin", "timeout", "lid_switch", "power_button", "hdmi", "sleep_button",
            "accessibility", "force_suspend", "inattentive", "quiescent", "display_group_removed",
            "display_groups_turned_off", "device_fold",
        )
    }
}
