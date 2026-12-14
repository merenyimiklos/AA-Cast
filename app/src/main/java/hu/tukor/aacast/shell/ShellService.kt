package hu.tukor.aacast.shell

import android.os.Binder
import android.os.Parcel
import android.view.Surface
import hu.tukor.aacast.shell.ShellProtocol.CREATE
import hu.tukor.aacast.shell.ShellProtocol.DIAGNOSTICS
import hu.tukor.aacast.shell.ShellProtocol.KEY
import hu.tukor.aacast.shell.ShellProtocol.LAUNCH
import hu.tukor.aacast.shell.ShellProtocol.MOVE_TASK
import hu.tukor.aacast.shell.ShellProtocol.OPEN_URL
import hu.tukor.aacast.shell.ShellProtocol.PANEL
import hu.tukor.aacast.shell.ShellProtocol.PLAY
import hu.tukor.aacast.shell.ShellProtocol.PROCESS_RUNNING
import hu.tukor.aacast.shell.ShellProtocol.RELEASE
import hu.tukor.aacast.shell.ShellProtocol.RESIZE
import hu.tukor.aacast.shell.ShellProtocol.SET_SURFACE
import hu.tukor.aacast.shell.ShellProtocol.SLEEP_REASON
import hu.tukor.aacast.shell.ShellProtocol.TASKS
import hu.tukor.aacast.shell.ShellProtocol.TOUCH
import hu.tukor.aacast.shell.ShellProtocol.TWO_FINGERS
import hu.tukor.aacast.shell.ShellProtocol.UNPARK
import hu.tukor.aacast.shell.ShellProtocol.WAKE

class ShellService : Binder() {

    private val displays = VirtualDisplays(SystemAccess.createDisplayManager())
    private val tasks = TaskMover(displays)
    private val starter = ActivityStarter(displays)
    private val input = InputInjector(displays)
    private val power = PhonePower()

    // Set by ShellServer before the Binder is handed to the app; any other caller is refused.
    @Volatile
    var clientUid = NO_CLIENT

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code !in ShellProtocol.CODES) return super.onTransact(code, data, reply, flags)
        if (getCallingUid() != clientUid) {
            SystemAccess.log("Refused call $code from uid ${getCallingUid()}")
            reply?.writeException(SecurityException("Only AA Cast may call this server"))
            return true
        }
        data.enforceInterface(ShellProtocol.DESCRIPTOR)
        try {
            val writeResult = handle(code, data)
            reply?.writeNoException()
            reply?.writeResult()
        } catch (t: Throwable) {
            reply?.writeException(IllegalStateException(t.toString()))
        }
        return true
    }

    private fun handle(code: Int, data: Parcel): Parcel.() -> Unit = with(data) {
        when (code) {
            CREATE -> {
                val id = createDisplay(readInt(), readSurface(), readInt(), readInt(), readInt())
                result { writeInt(id) }
            }
            SET_SURFACE -> noResult { displays.setSurface(readInt(), readSurface()) }
            RESIZE -> noResult { displays.resize(readInt(), readInt(), readInt(), readInt()) }
            LAUNCH -> noResult { starter.launch(readInt(), readString().orEmpty()) }
            PLAY -> noResult { starter.play(readString().orEmpty(), readString().orEmpty()) }
            OPEN_URL -> noResult { starter.openUrl(readString().orEmpty(), readString().orEmpty()) }
            TOUCH -> noResult { input.touch(readInt(), readInt(), readFloat(), readFloat()) }
            TWO_FINGERS -> noResult {
                input.twoFingers(readInt(), readInt(), readFloat(), readFloat(), readFloat(), readFloat())
            }
            KEY -> noResult { input.key(readInt(), readInt()) }
            PANEL -> noResult { power.setPanel(readInt() != 0) }
            WAKE -> noResult { input.wakePhone() }
            SLEEP_REASON -> power.sleepReason().let { reason -> result { writeString(reason) } }
            DIAGNOSTICS -> SystemDiagnostics.report().let { report -> result { writeString(report) } }
            TASKS -> tasks.rootTasks().let { list -> result { writeTasks(list) } }
            PROCESS_RUNNING -> isRunning(readString().orEmpty()).let { running -> result { writeBoolean(running) } }
            MOVE_TASK -> noResult { tasks.moveToSlot(readInt(), readInt()) }
            UNPARK -> tasks.unpark(readInt(), readString().orEmpty()).let { ok -> result { writeBoolean(ok) } }
            RELEASE -> noResult { readInt().let { slot -> if (slot == DisplaySlot.ALL) releaseAll() else release(slot) } }
            else -> error("Unknown call: $code")
        }
    }

    fun releaseAll() = displays.slots.forEach(::release)

    private fun createDisplay(slot: Int, surface: Surface?, width: Int, height: Int, dpi: Int): Int {
        release(slot)
        return displays.create(slot, surface, width, height, dpi)
    }

    private fun release(slot: Int) {
        tasks.park(slot)
        displays.release(slot)
    }

    private fun isRunning(pkg: String) = SystemAccess.exec("pidof", pkg).isNotBlank()

    private fun Parcel.readSurface(): Surface? = if (readInt() != 0) Surface.CREATOR.createFromParcel(this) else null

    private fun Parcel.writeTasks(list: List<RootTask>) {
        writeInt(list.size)
        list.forEach { task ->
            writeInt(task.id)
            writeInt(task.displayId)
            writeStringList(task.packages)
        }
    }

    private inline fun noResult(action: () -> Unit): Parcel.() -> Unit {
        action()
        return {}
    }

    private fun result(write: Parcel.() -> Unit) = write

    companion object {
        const val NO_CLIENT = -1
    }
}
