package hu.tukor.aacast.connection

import android.os.IBinder
import android.os.Parcel
import android.view.Surface
import hu.tukor.aacast.shell.DisplaySlot
import hu.tukor.aacast.shell.RootTask
import hu.tukor.aacast.shell.ShellProtocol

class ShellClient(val binder: IBinder) {

    fun create(slot: Int, surface: Surface, width: Int, height: Int, dpi: Int): Int = call(ShellProtocol.CREATE, {
        writeInt(slot)
        writeSurface(surface)
        writeInt(width)
        writeInt(height)
        writeInt(dpi)
    }) { readInt() }

    fun setSurface(slot: Int, surface: Surface?) = call(ShellProtocol.SET_SURFACE) {
        writeInt(slot)
        writeSurface(surface)
    }

    fun resize(slot: Int, width: Int, height: Int, dpi: Int) = call(ShellProtocol.RESIZE) {
        writeInt(slot)
        writeInt(width)
        writeInt(height)
        writeInt(dpi)
    }

    fun launch(component: String, slot: Int = DisplaySlot.VIDEO) = call(ShellProtocol.LAUNCH) {
        writeInt(slot)
        writeString(component)
    }

    fun play(uri: String, component: String) = call(ShellProtocol.PLAY) {
        writeString(uri)
        writeString(component)
    }

    fun openUrl(url: String, pkg: String) = call(ShellProtocol.OPEN_URL) {
        writeString(url)
        writeString(pkg)
    }

    fun touch(action: Int, x: Float, y: Float, slot: Int = DisplaySlot.VIDEO) = call(ShellProtocol.TOUCH) {
        writeInt(slot)
        writeInt(action)
        writeFloat(x)
        writeFloat(y)
    }

    fun twoFingers(action: Int, x0: Float, y0: Float, x1: Float, y1: Float, slot: Int) = call(ShellProtocol.TWO_FINGERS) {
        writeInt(slot)
        writeInt(action)
        writeFloat(x0)
        writeFloat(y0)
        writeFloat(x1)
        writeFloat(y1)
    }

    fun key(keyCode: Int, slot: Int = DisplaySlot.VIDEO) = call(ShellProtocol.KEY) {
        writeInt(slot)
        writeInt(keyCode)
    }

    fun release(slot: Int = DisplaySlot.ALL) = call(ShellProtocol.RELEASE) { writeInt(slot) }

    fun setPhonePanel(on: Boolean) = call(ShellProtocol.PANEL) { writeInt(if (on) 1 else 0) }

    fun wake() = call(ShellProtocol.WAKE) {}

    fun sleepReason(): String = call(ShellProtocol.SLEEP_REASON, {}) { readString().orEmpty() }

    fun diagnostics(): String = call(ShellProtocol.DIAGNOSTICS, {}) { readString().orEmpty() }

    fun rootTasks(): List<RootTask> = call(ShellProtocol.TASKS, {}) {
        List(readInt()) { RootTask(readInt(), readInt(), createStringArrayList().orEmpty()) }
    }

    fun isProcessRunning(pkg: String): Boolean =
        call(ShellProtocol.PROCESS_RUNNING, { writeString(pkg) }) { readInt() != 0 }

    fun moveTask(slot: Int, taskId: Int) = call(ShellProtocol.MOVE_TASK) {
        writeInt(slot)
        writeInt(taskId)
    }

    fun unpark(slot: Int, pkg: String): Boolean = call(ShellProtocol.UNPARK, {
        writeInt(slot)
        writeString(pkg)
    }) { readInt() != 0 }

    private fun Parcel.writeSurface(surface: Surface?) {
        if (surface == null) {
            writeInt(0)
        } else {
            writeInt(1)
            surface.writeToParcel(this, 0)
        }
    }

    private fun call(code: Int, write: Parcel.() -> Unit) = call(code, write) { }

    private fun <T> call(code: Int, write: Parcel.() -> Unit, read: Parcel.() -> T): T {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(ShellProtocol.DESCRIPTOR)
            data.write()
            if (!binder.transact(code, data, reply, 0)) throw UnsupportedOperationException("The server does not know call $code")
            reply.readException()
            return reply.read()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }
}
