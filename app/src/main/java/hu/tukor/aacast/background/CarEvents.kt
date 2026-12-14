package hu.tukor.aacast.background

import hu.tukor.aacast.Listeners
import hu.tukor.aacast.notifyOnMain

object CarEvents {

    val onMessage = Listeners<(String) -> Unit>()
    val onOverheat = Listeners<() -> Unit>()
    val onCooled = Listeners<() -> Unit>()
    val onWarming = Listeners<() -> Unit>()
    val onThermalOk = Listeners<() -> Unit>()
    val onPhoneLocked = Listeners<() -> Unit>()
    val onVideoShared = Listeners<() -> Boolean>()

    fun announce(text: String) = onMessage.notifyOnMain { it(text) }

    fun overheated() = onOverheat.notifyOnMain()

    fun cooled() = onCooled.notifyOnMain()

    fun warming() = onWarming.notifyOnMain()

    fun thermalOk() = onThermalOk.notifyOnMain()

    fun phoneLocked() = onPhoneLocked.notifyOnMain()

    fun videoShared(): Boolean = onVideoShared.any { it() }
}
