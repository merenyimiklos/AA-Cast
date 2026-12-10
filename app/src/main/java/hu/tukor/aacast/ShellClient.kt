package hu.tukor.aacast

import android.os.IBinder
import android.os.Parcel
import android.view.Surface

/** A [ShellService] hívása az app folyamatából. */
class ShellClient(val binder: IBinder) {

    fun create(slot: Int, surface: Surface, width: Int, height: Int, dpi: Int): Int = call(ShellService.CREATE, {
        writeInt(slot)
        writeSurface(surface)
        writeInt(width)
        writeInt(height)
        writeInt(dpi)
    }) { readInt() }

    fun setSurface(slot: Int, surface: Surface?) = call(ShellService.SET_SURFACE, {
        writeInt(slot)
        writeSurface(surface)
    })

    fun resize(slot: Int, width: Int, height: Int, dpi: Int) = call(ShellService.RESIZE, {
        writeInt(slot)
        writeInt(width)
        writeInt(height)
        writeInt(dpi)
    })

    fun launch(component: String, slot: Int = ShellService.VIDEO) = call(ShellService.LAUNCH, {
        writeInt(slot)
        writeString(component)
    })

    fun play(uri: String, component: String) = call(ShellService.PLAY, {
        writeString(uri)
        writeString(component)
    })

    /** Link megnyitása a [pkg] appal a videós kijelzőn (pl. telefonról küldött YouTube-videó). */
    fun openUrl(url: String, pkg: String) = call(ShellService.OPEN_URL, {
        writeString(url)
        writeString(pkg)
    })

    fun setPhonePanel(on: Boolean) = call(ShellService.PANEL, { writeInt(if (on) 1 else 0) })

    fun wake() = call(ShellService.WAKE, {})

    /** A rendszer utolsó elalvásának oka (pl. "power_button", "timeout"), vagy üres, ha nem tudni. */
    fun sleepReason(): String = call(ShellService.SLEEP_REASON, {}) { readString().orEmpty() }

    fun diagnostics(): String = call(ShellService.DIAGNOSTICS, {}) { readString().orEmpty() }

    /** Az összes feladatcsoport az összes kijelzőn. */
    fun rootTasks(): List<ShellService.RootTask> = call(ShellService.TASKS, {}) {
        List(readInt()) { ShellService.RootTask(readInt(), readInt(), createStringArrayList().orEmpty()) }
    }

    /** Fut-e az app folyamata (pl. összeomlás után már nem). */
    fun isProcessRunning(pkg: String): Boolean = call(ShellService.PROCESS_RUNNING, { writeString(pkg) }) { readInt() != 0 }

    /** Feladatcsoport áthelyezése a [slot] második kijelzőjére. */
    fun moveTask(slot: Int, taskId: Int) = call(ShellService.MOVE_TASK, {
        writeInt(slot)
        writeInt(taskId)
    })

    /**
     * Lecsatlakozáskor telefonra parkolt app visszahozása a [slot] kijelzőre.
     * @return true, ha az állapot megmaradt (nem kell újraindítani).
     */
    fun unpark(slot: Int, pkg: String): Boolean = call(ShellService.UNPARK, {
        writeInt(slot)
        writeString(pkg)
    }) { readInt() != 0 }

    fun touch(action: Int, x: Float, y: Float, slot: Int = ShellService.VIDEO) = call(ShellService.TOUCH, {
        writeInt(slot)
        writeInt(action)
        writeFloat(x)
        writeFloat(y)
    })

    /** Két ujjas érintés (lásd ShellService.twoFingers); az első ujj a [touch]-csal kerül le és fel. */
    fun twoFingers(action: Int, x0: Float, y0: Float, x1: Float, y1: Float, slot: Int) =
        call(ShellService.TWO_FINGERS, {
            writeInt(slot)
            writeInt(action)
            writeFloat(x0)
            writeFloat(y0)
            writeFloat(x1)
            writeFloat(y1)
        })

    fun key(keyCode: Int, slot: Int = ShellService.VIDEO) = call(ShellService.KEY, {
        writeInt(slot)
        writeInt(keyCode)
    })

    fun release(slot: Int = ShellService.ALL) = call(ShellService.RELEASE, { writeInt(slot) })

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
            data.writeInterfaceToken(ShellService.DESCRIPTOR)
            data.write()
            // Egy régebbi (még az előző app-verzióból futó) szerver az új hívásokat nem ismeri. Ilyenkor
            // üres választ adna, amit nem szabad érvényes eredménynek venni.
            if (!binder.transact(code, data, reply, 0)) throw UnsupportedOperationException("A szerver nem ismeri: $code")
            reply.readException()
            return reply.read()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }
}
