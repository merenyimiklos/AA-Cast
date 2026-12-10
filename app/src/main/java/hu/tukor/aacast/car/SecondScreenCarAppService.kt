package hu.tukor.aacast.car

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator
import hu.tukor.aacast.EventLog

/** Navigációs kategóriájú autós app: így kap teljes, vezetés közben is elérhető rajzfelületet. */
class SecondScreenCarAppService : CarAppService() {

    // Sideload-olt alkalmazás, nem a Play Áruházból jön, ezért minden hostot elfogadunk.
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen {
            EventLog.log("Autós munkamenet indult (Car API szint: ${carContext.carAppApiLevel})")
            return SecondScreen(carContext)
        }
    }
}
