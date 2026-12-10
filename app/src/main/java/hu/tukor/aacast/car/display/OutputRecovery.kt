package hu.tukor.aacast.car.display

import android.os.Handler
import hu.tukor.aacast.EventLog

// Az Android Auto frissítés vagy indulás után gyakran érvénytelen felületet ad; néhányszor újat kérünk.
class OutputRecovery(
    private val handler: Handler,
    private val retry: () -> Unit,
    private val framesDelivered: () -> Boolean,
    private val showMessage: (String) -> Unit,
) {
    private var attempts = 0

    fun reset() {
        attempts = 0
    }

    fun onOutputLost() {
        attempts++
        if (attempts > MAX_ATTEMPTS) {
            if (attempts == MAX_ATTEMPTS + 1) giveUp()
            return
        }
        EventLog.log("Az autós felület érvénytelen, új felület kérése ($attempts. próba)")
        handler.postDelayed({
            retry()
            handler.postDelayed({ if (framesDelivered()) attempts = 0 }, SUCCESS_CHECK_MS)
        }, RETRY_DELAY_MS * attempts)
    }

    private fun giveUp() {
        EventLog.log("Az autós felület továbbra is érvénytelen")
        showMessage("A kép nem frissül: lépj át egy másik appra, majd vissza")
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
        const val RETRY_DELAY_MS = 700L
        const val SUCCESS_CHECK_MS = 5000L
    }
}
