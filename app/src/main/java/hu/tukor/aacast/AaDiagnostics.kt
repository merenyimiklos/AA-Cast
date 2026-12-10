package hu.tukor.aacast

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Android Auto hibakeresési napló. A jogosult szerveren keresztül kiolvassa, mit döntött az Android Auto az
 * appjainkról (pl. „Package DENIED”), és egy külön fájlba menti; az eredményt a Naplóba is beírja.
 * Az Android Auto saját naplója csak néhány óráig marad meg, ezért autós csatlakozáskor magától is lefut.
 */
object AaDiagnostics {

    private const val FILE_NAME = "aa_diagnostics.txt"
    private const val MAX_BYTES = 400_000
    private const val OUR_PACKAGE = "hu.tukor.aacast"

    fun file(context: Context) = File(context.filesDir, FILE_NAME)

    /** Háttérszálon lefut; az [onDone] a főszálon kapja meg a mentett szöveget (vagy a hibát). */
    fun capture(context: Context, reason: String, onDone: ((String) -> Unit)? = null) {
        val appContext = context.applicationContext
        thread {
            val client = ShellGate.client
            val text = if (client == null) {
                "A szerver nem fut, az Android Auto naplója nem olvasható."
            } else {
                runCatching { client.diagnostics() }.getOrElse { "Hiba: $it" }
            }
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            val f = file(appContext)
            val previous = if (f.exists()) f.readText() else ""
            val combined = "##### $stamp ($reason)\n$text\n$previous"
            f.writeText(combined.take(MAX_BYTES))
            summarize(text)
            onDone?.let { appContext.mainExecutor.execute { it(combined) } }
        }
    }

    /**
     * A legfontosabb sorok a Naplóba: az Android Auto legutóbbi döntése erről az appról. A testvérapp
     * (AA Mirror) döntései csak a diagnosztikai fájlba kerülnek, a Naplót ne töltsék.
     */
    private fun summarize(text: String) {
        val decisions = text.lineSequence()
            .filter { it.contains("CAR.VALIDATOR") && it.contains(OUR_PACKAGE) }
            .map { it.substringAfter("CAR.VALIDATOR").trim(' ', ':', '(').substringAfter("): ") }
            .toList()
        if (decisions.isEmpty()) {
            EventLog.log("AA diagnosztika: nincs elutasítás az appjainkra")
        } else {
            decisions.takeLast(2).forEach { EventLog.log("AA diagnosztika: $it") }
        }
        if (text.contains("A szerver nem fut")) EventLog.log("AA diagnosztika: a szerver nem fut")
    }
}
