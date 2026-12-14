package hu.tukor.aacast.car.display

import android.os.Handler
import hu.tukor.aacast.EventLog

// After an update or at startup Android Auto often hands over an invalid surface; a new one is requested a few times.
class OutputRecovery(
    private val handler: Handler,
    private val retry: () -> Unit,
    private val framesDelivered: () -> Boolean,
    private val showStuckMessage: () -> Unit,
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
        EventLog.log("The car surface is invalid, requesting a new one (attempt $attempts)")
        handler.postDelayed({
            retry()
            handler.postDelayed({ if (framesDelivered()) attempts = 0 }, SUCCESS_CHECK_MS)
        }, RETRY_DELAY_MS * attempts)
    }

    private fun giveUp() {
        EventLog.log("The car surface is still invalid")
        showStuckMessage()
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
        const val RETRY_DELAY_MS = 700L
        const val SUCCESS_CHECK_MS = 5000L
    }
}
