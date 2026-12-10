package hu.tukor.aacast

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

class Listeners<L> {

    private val listeners = CopyOnWriteArraySet<L>()

    fun add(listener: L) {
        listeners.add(listener)
    }

    fun remove(listener: L) {
        listeners.remove(listener)
    }

    fun notifyNow(call: (L) -> Unit) = listeners.forEach(call)

    fun notifyOnMain(call: (L) -> Unit) {
        mainHandler.post { listeners.forEach(call) }
    }

    fun any(predicate: (L) -> Boolean): Boolean = listeners.any(predicate)

    private companion object {
        val mainHandler = Handler(Looper.getMainLooper())
    }
}

fun Listeners<() -> Unit>.notifyOnMain() = notifyOnMain { it() }
