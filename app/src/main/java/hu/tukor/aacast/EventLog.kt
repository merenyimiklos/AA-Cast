package hu.tukor.aacast

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object EventLog {

    private const val TAG = "AACast"
    private const val MAX_LINES = 2000

    val onChanged = Listeners<() -> Unit>()

    private val lines = ArrayDeque<String>()
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
    private var file: File? = null

    @Synchronized
    fun init(context: Context) {
        val logFile = File(context.filesDir, "events.log")
        file = logFile
        if (logFile.exists()) {
            lines.addAll(logFile.readLines().takeLast(MAX_LINES))
            logFile.writeText(lines.joinToString("\n", postfix = "\n"))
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
        onChanged.notifyNow { it() }
    }

    @Synchronized
    fun text(): String = lines.joinToString("\n")

    fun clear() {
        synchronized(this) {
            lines.clear()
            file?.delete()
        }
        onChanged.notifyNow { it() }
    }
}
