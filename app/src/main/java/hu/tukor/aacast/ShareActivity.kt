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
            ?: return "Csak YouTube-link vagy a telefonon tárolt videó küldhető az autóra"
        SharedVideo.put(this, video)
        EventLog.log("Telefonról küldve: $video")
        return if (CarEvents.videoShared()) "Elküldve az autóra" else "Az autón az AA Cast következő megnyitásakor indul"
    }
}
