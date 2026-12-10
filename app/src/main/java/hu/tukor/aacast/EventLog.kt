package hu.tukor.aacast

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Hibakereső napló: a fontos események (autó kapcsolat, kijelzőméret, érintések, hibák)
 * fájlba is mentődnek, így egy autós teszt után otthon is visszanézhetők.
 */
object EventLog {

    private const val TAG = "AACast"
    // Kb. egy hét autózás; a kijelzőállapot-sorok a hibakereséshez kellenek, ezért nem szűrjük őket.
    private const val MAX_LINES = 2000

    private val lines = ArrayDeque<String>()
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
    private var file: File? = null

    @Synchronized
    fun init(context: Context) {
        val f = File(context.filesDir, "events.log")
        file = f
        if (f.exists()) {
            lines.addAll(f.readLines().takeLast(MAX_LINES))
            // A fájl csak hozzáfűzéssel nő, induláskor visszavágjuk a megtartott sorokra.
            f.writeText(lines.joinToString("\n", postfix = "\n"))
        }
    }

    fun log(message: String) {
        Log.i(TAG, message)
        synchronized(this) {
            val line = "${timeFormat.format(Date())}  $message"
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
            runCatching { file?.appendText(line + "\n") }
        }
        listeners.forEach { it() }
    }

    @Synchronized
    fun text(): String = lines.joinToString("\n")

    fun clear() {
        synchronized(this) {
            lines.clear()
            file?.delete()
        }
        listeners.forEach { it() }
    }

    fun addListener(listener: () -> Unit) = listeners.add(listener)

    fun removeListener(listener: () -> Unit) = listeners.remove(listener)
}
