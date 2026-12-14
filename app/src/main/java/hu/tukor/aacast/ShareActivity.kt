package hu.tukor.aacast

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import hu.tukor.aacast.background.CarEvents
import hu.tukor.aacast.media.SharedVideo

class ShareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Toast.makeText(this, share(), Toast.LENGTH_LONG).show()
        finish()
    }

    private fun share(): String {
        val video = SharedVideo.from(this, intent)
            ?: return getString(R.string.share_unsupported)
        SharedVideo.put(this, video)
        EventLog.log("Sent from the phone: $video")
        return getString(if (CarEvents.videoShared()) R.string.share_sent else R.string.share_queued)
    }
}
