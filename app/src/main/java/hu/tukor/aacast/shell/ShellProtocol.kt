package hu.tukor.aacast.shell

import android.os.IBinder.FIRST_CALL_TRANSACTION

object ShellProtocol {
    const val DESCRIPTOR = "hu.tukor.aacast.IShellService"
    const val NO_DISPLAY = "The second display does not exist"

    const val CREATE = FIRST_CALL_TRANSACTION
    const val SET_SURFACE = FIRST_CALL_TRANSACTION + 1
    const val RESIZE = FIRST_CALL_TRANSACTION + 2
    const val LAUNCH = FIRST_CALL_TRANSACTION + 3
    const val TOUCH = FIRST_CALL_TRANSACTION + 4
    const val KEY = FIRST_CALL_TRANSACTION + 5
    const val RELEASE = FIRST_CALL_TRANSACTION + 6
    const val PLAY = FIRST_CALL_TRANSACTION + 7
    const val PANEL = FIRST_CALL_TRANSACTION + 8
    const val WAKE = FIRST_CALL_TRANSACTION + 9
    const val DIAGNOSTICS = FIRST_CALL_TRANSACTION + 10
    const val SLEEP_REASON = FIRST_CALL_TRANSACTION + 11
    const val TASKS = FIRST_CALL_TRANSACTION + 12
    const val PROCESS_RUNNING = FIRST_CALL_TRANSACTION + 13
    const val MOVE_TASK = FIRST_CALL_TRANSACTION + 14
    const val UNPARK = FIRST_CALL_TRANSACTION + 15
    const val OPEN_URL = FIRST_CALL_TRANSACTION + 16
    const val TWO_FINGERS = FIRST_CALL_TRANSACTION + 17

    val CODES = CREATE..TWO_FINGERS
}

object DisplaySlot {
    const val VIDEO = 0
    const val MAP = 1
    const val ALL = -1
    const val COUNT = 2
}

class RootTask(val id: Int, val displayId: Int, val packages: List<String>) {
    val singleApp: String? get() = packages.distinct().singleOrNull()
}
