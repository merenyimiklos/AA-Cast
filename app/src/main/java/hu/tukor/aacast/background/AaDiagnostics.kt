package hu.tukor.aacast.background

import android.content.Context
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.connection.ShellGate
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

object AaDiagnostics {

    private const val FILE_NAME = "aa_diagnostics.txt"
    private const val MAX_BYTES = 400_000
    private const val OUR_PACKAGE = "hu.tukor.aacast"
    private const val SERVER_NOT_RUNNING = "The server is not running, so the Android Auto log cannot be read."

    fun file(context: Context) = File(context.filesDir, FILE_NAME)

    fun capture(context: Context, reason: String, onDone: ((String) -> Unit)? = null) {
        val appContext = context.applicationContext
        thread {
            val report = ShellGate.client
                ?.let { client -> runCatching { client.diagnostics() }.getOrElse { "Error: $it" } }
                ?: SERVER_NOT_RUNNING
            val combined = prepend(appContext, reason, report)
            logSummary(report)
            onDone?.let { appContext.mainExecutor.execute { it(combined) } }
        }
    }

    private fun prepend(context: Context, reason: String, report: String): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val file = file(context)
        val previous = if (file.exists()) file.readText() else ""
        val combined = "##### $stamp ($reason)\n$report\n$previous"
        file.writeText(combined.take(MAX_BYTES))
        return combined
    }

    private fun logSummary(report: String) {
        val decisions = report.lineSequence()
            .filter { it.contains("CAR.VALIDATOR") && it.contains(OUR_PACKAGE) }
            .map { it.substringAfter("CAR.VALIDATOR").trim(' ', ':', '(').substringAfter("): ") }
            .toList()
        if (decisions.isEmpty()) {
            EventLog.log("AA diagnostics: no rejection of our apps")
        } else {
            decisions.takeLast(2).forEach { EventLog.log("AA diagnostics: $it") }
        }
        if (report == SERVER_NOT_RUNNING) EventLog.log("AA diagnostics: the server is not running")
    }
}
