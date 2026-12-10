package hu.tukor.aacast

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

/** Üzenetek a háttérből (melegedésfigyelő, telefon kijelzője) a nyitott autós képernyőnek. */
object CarEvents {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val messageListeners = CopyOnWriteArraySet<(String) -> Unit>()
    private val overheatListeners = CopyOnWriteArraySet<() -> Unit>()
    private val cooledListeners = CopyOnWriteArraySet<() -> Unit>()
    private val warmingListeners = CopyOnWriteArraySet<() -> Unit>()
    private val thermalOkListeners = CopyOnWriteArraySet<() -> Unit>()
    private val phoneLockedListeners = CopyOnWriteArraySet<() -> Unit>()
    private val sharedListeners = CopyOnWriteArraySet<() -> Boolean>()

    /** Rövid üzenet az autó kijelzőjére. */
    fun announce(text: String) = mainHandler.post { messageListeners.forEach { it(text) } }

    /** A telefon túlmelegedett: a második kijelzőt le kell állítani. */
    fun overheated() = mainHandler.post { overheatListeners.forEach { it() } }

    /** A telefon lehűlt a túlmelegedés után: a lejátszás folytatható. */
    fun cooled() = mainHandler.post { cooledListeners.forEach { it() } }

    /** A telefon melegszik: érdemes csökkenteni a terhelést (pl. Térkép kikapcsolása). */
    fun warming() = mainHandler.post { warmingListeners.forEach { it() } }

    /** A hőállapot visszatért OK-ra (melegedés vagy túlmelegedés után). */
    fun thermalOk() = mainHandler.post { thermalOkListeners.forEach { it() } }

    /** Autós kapcsolat közben kikapcsolták (lezárták) a telefont. */
    fun phoneLocked() = mainHandler.post { phoneLockedListeners.forEach { it() } }

    /**
     * A telefonról videót küldtek az autóra ([SharedVideo]). A fő szálon, közvetlenül hívjuk: igaz, ha
     * egy autós képernyő átvette (azonnal vagy a kijelzője elkészülésekor indítja).
     */
    fun shared(): Boolean = sharedListeners.any { it() }

    fun addSharedListener(listener: () -> Boolean) = sharedListeners.add(listener)

    fun removeSharedListener(listener: () -> Boolean) = sharedListeners.remove(listener)

    fun addMessageListener(listener: (String) -> Unit) = messageListeners.add(listener)

    fun removeMessageListener(listener: (String) -> Unit) = messageListeners.remove(listener)

    fun addOverheatListener(listener: () -> Unit) = overheatListeners.add(listener)

    fun removeOverheatListener(listener: () -> Unit) = overheatListeners.remove(listener)

    fun addCooledListener(listener: () -> Unit) = cooledListeners.add(listener)

    fun removeCooledListener(listener: () -> Unit) = cooledListeners.remove(listener)

    fun addWarmingListener(listener: () -> Unit) = warmingListeners.add(listener)

    fun removeWarmingListener(listener: () -> Unit) = warmingListeners.remove(listener)

    fun addThermalOkListener(listener: () -> Unit) = thermalOkListeners.add(listener)

    fun removeThermalOkListener(listener: () -> Unit) = thermalOkListeners.remove(listener)

    fun addPhoneLockedListener(listener: () -> Unit) = phoneLockedListeners.add(listener)

    fun removePhoneLockedListener(listener: () -> Unit) = phoneLockedListeners.remove(listener)
}
