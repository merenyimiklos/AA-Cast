package hu.tukor.aacast.car

import android.content.Context
import android.graphics.PointF
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import hu.tukor.aacast.CarEvents
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.Prefs
import hu.tukor.aacast.SecondRenderer
import hu.tukor.aacast.ShellClient
import hu.tukor.aacast.ShellService
import hu.tukor.aacast.ShellGate
import hu.tukor.aacast.SharedVideo
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * Az autó felülete és a telefon második (láthatatlan) kijelzői közti kapcsolat. A sablonos
 * ([SecondScreen]) és az activity-s ([CarActivity]) autós képernyő is ezt használja: képrajzoló,
 * második kijelzők, appindítás, érintések átszámítása és a hibás autós felület helyreállítása.
 *
 * Két ablak van: jobb oldalon a választott videós app, bal oldalon (ha be van kapcsolva) a telefonos
 * Google Térkép, a kép harmadán. Mindkettő a saját második kijelzőjén fut.
 *
 * @param requestSurface új autós felületet kér (a hibás felület helyreállításához).
 * @param showMessage üzenet az autó kijelzőjén.
 * @param onMovedChanged az [appMoved] megváltozott (a felület mutassa vagy rejtse el a „Vissza az autóra” gombot).
 */
class DisplayLink(
    private val context: Context,
    private val requestSurface: () -> Unit,
    private val showMessage: (String) -> Unit,
    private val onMovedChanged: () -> Unit,
) {

    /** Egy ablak: a második kijelzője, annak mérete, és hová rajzoljuk az autó kijelzőjén. */
    private class Pane(val slot: Int) {
        var displayId: Int? = null
        var size: Rect? = null
        var drawn: Rect? = null

        // Figyelés: az app, amit ide indítottunk, még itt fut-e (lásd [checkApps]).
        // Csak azután figyelünk, hogy egyszer már láttuk a kijelzőn (indulás közben még nincs ott).
        var seen = false
        var misses = 0
        var moved = false
        var movedTask: Int? = null
        var movable = false
        val restarts = ArrayDeque<Long>()

        fun reset() {
            displayId = null
            size = null
            resetWatch()
        }

        fun resetWatch() {
            seen = false
            misses = 0
            moved = false
            movedTask = null
        }
    }

    /** Egy figyelési kör eredménye egy ablakra. */
    private class Observation(
        val pane: Pane,
        val displayId: Int,
        val pkg: String,
        val here: Boolean,
        val elsewhere: ShellService.RootTask?,
        val running: Boolean,
    )

    /** Egy érintés helye: melyik második kijelzőn ([slot]), és azon hol. */
    class Hit(val slot: Int, val x: Float, val y: Float)

    private val handler = Handler(Looper.getMainLooper())

    private var surface: Surface? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var dpi = 0

    // A kép teljes helye, és ahová a videó most kerülhet (pl. kisebb, amíg az Android Auto gombjai látszanak).
    private var frame: Rect? = null
    private var view: Rect? = null

    private var renderer: SecondRenderer? = null
    private var rendererTarget: Surface? = null
    private var displayClient: ShellClient? = null

    private val video = Pane(ShellService.VIDEO)
    private val map = Pane(ShellService.MAP)
    private val panes = listOf(video, map)

    // Melegedéskor a Térkép kikapcsol (két app = több hő); lehűléskor visszajön, a Prefs érintetlen.
    private var mapPausedForHeat = false
    private var mapOn = Prefs.mapEnabled(context)

    /**
     * A Térkép a bal oldalon. A felhasználói beállítás a Prefs-ben marad; melegedéskor ideiglenesen
     * kikapcsolható anélkül, hogy a Prefs megváltozna.
     */
    var mapEnabled: Boolean
        get() = mapOn
        set(value) {
            if (mapPausedForHeat) mapPausedForHeat = false
            if (value == mapOn) {
                // Hő miatti szünet alatt a kép már ki van; a felhasználói választást akkor is mentsük.
                Prefs.setMapEnabled(context, value)
                return
            }
            setMapOn(value, persist = true)
        }

    /** Az utoljára megérintett ablak második kijelzője; a húzás ide megy. */
    var focusSlot = ShellService.VIDEO
        private set

    // Túlmelegedés után a második kijelző áll, amíg a felhasználó újra nem indítja.
    private var stopped = false

    private var recoveryAttempts = 0

    private var released = false

    // Nem jött meg időben a pontos terület: a teljes felülettel indulunk (lásd [attach]).
    private var areaTimedOut = false
    private val areaTimeout = Runnable {
        if (frame != null || released) return@Runnable
        EventLog.log("A kép területe nem érkezett meg, a teljes felületet használom")
        areaTimedOut = true
        attach()
    }
    private var watchScheduled = false
    private var watchInFlight = false
    private var watchFailed = false
    private val watchTick = Runnable { checkApps() }

    // A telefont lezárták: a következő figyelési kör a telefonra került appot azonnal visszahozza.
    private var returnOnNextCheck = false
    private val phoneLockedListener: () -> Unit = { onPhoneLocked() }
    private val warmingListener: () -> Unit = { pauseMapForHeat() }
    private val thermalOkListener: () -> Unit = { restoreMapAfterHeat() }
    private val sharedListener: () -> Boolean = { onShared() }

    /** A videólejátszóban már elindult egy videó (a felület ilyenkor nem nyitja meg a videólistát). */
    var videoStarted = false
        private set

    init {
        CarEvents.addSharedListener(sharedListener)
        CarEvents.addPhoneLockedListener(phoneLockedListener)
        CarEvents.addWarmingListener(warmingListener)
        CarEvents.addThermalOkListener(thermalOkListener)
    }

    private fun setMapOn(value: Boolean, persist: Boolean) {
        if (value == mapOn) return
        mapOn = value
        if (persist) Prefs.setMapEnabled(context, value)
        EventLog.log("Térkép a bal oldalon: ${if (value) "be" else "ki"}")
        if (!value && map.displayId != null) {
            send { release(ShellService.MAP) }
            map.reset()
        }
        attach()
    }

    /** Melegedés: a Térkép kikapcsol, a videó megy tovább. A Prefs (felhasználói választás) megmarad. */
    private fun pauseMapForHeat() {
        if (released || !mapOn) return
        mapPausedForHeat = true
        EventLog.log("Melegedés: Térkép kikapcsolva (akkukímélés)")
        setMapOn(false, persist = false)
        showMessage("Térkép kikapcsolva, a telefon melegszik")
    }

    /** Lehűlés: a hő miatt kikapcsolt Térkép visszajön, ha a felhasználó eredetileg bekapcsolta. */
    private fun restoreMapAfterHeat() {
        if (released || !mapPausedForHeat) return
        mapPausedForHeat = false
        if (!Prefs.mapEnabled(context)) return
        EventLog.log("Lehűlt: Térkép visszakapcsolva")
        setMapOn(true, persist = false)
    }

    /** Valamelyik app a telefonra került (pl. ott is megnyitották); a [bringBack] visszahozza. */
    val appMoved: Boolean get() = panes.any { it.moved }

    /** Pl. „A YouTube átkerült a telefonra” (vagy „A YouTube és a Térkép …”); null, ha egyik sem. */
    val movedMessage: String?
        get() {
            val names = panes.filter { it.moved }.mapNotNull { watchedPackage(it) }.map(::label)
            if (names.isEmpty()) return null
            val subject = names.mapIndexed { i, name ->
                sentenceStart(name).let { if (i == 0) it else it.replaceFirstChar(Char::lowercaseChar) }
            }.joinToString(" és ")
            return "$subject átkerült a telefonra"
        }

    /** A videós app a telefonra került. */
    val videoMoved: Boolean get() = video.moved

    /** Az épp futó app a videós kijelzőn. Induláskor az utoljára használt (ha még telepítve van). */
    var currentApp: String? = Prefs.lastApp(context)
        ?.takeIf { context.packageManager.getLaunchIntentForPackage(it) != null || it == AppPickerScreen.SAMSUNG_VIDEO }
        private set

    fun setSurface(surface: Surface, width: Int, height: Int, dpi: Int) {
        this.surface = surface
        surfaceWidth = width
        surfaceHeight = height
        this.dpi = dpi
        attach()
    }

    fun surfaceDestroyed() {
        surface = null
        detachRenderer()
    }

    /**
     * A kép helye. A [frame] a teljes hely: a Térkép ennek bal harmadát kapja, teljes magasságban.
     * A [view] ahová a videó most kerülhet (pl. kisebb, amíg az Android Auto gombjai látszanak).
     * A videó kijelzőjének mérete a [frame]-hez igazodik, a [view]-ba csak kicsinyítve rajzoljuk:
     * így a gombok megjelenésekor és eltűnésekor a kijelzőt nem kell átméretezni, és a YouTube
     * nem építi újra a lejátszóját (ami alatt eltűnne a kép).
     */
    fun setArea(frame: Rect, view: Rect = frame) {
        handler.removeCallbacks(areaTimeout)
        if (frame == this.frame && view == this.view) return
        if (frame != this.frame) EventLog.log("Kép területe: $frame")
        this.frame = Rect(frame)
        this.view = Rect(view)
        attach()
    }

    /** Az autós képernyő előtérbe került: a hibás felület helyreállítása elölről indulhat. */
    fun resetRecovery() {
        recoveryAttempts = 0
    }

    fun stop() {
        stopped = true
        panes.forEach(Pane::reset)
    }

    fun resume() {
        stopped = false
        attach()
    }

    fun release() {
        released = true
        CarEvents.removeSharedListener(sharedListener)
        CarEvents.removePhoneLockedListener(phoneLockedListener)
        CarEvents.removeWarmingListener(warmingListener)
        CarEvents.removeThermalOkListener(thermalOkListener)
        handler.removeCallbacksAndMessages(null)
        detachRenderer()
        send { release() }
        panes.forEach(Pane::reset)
    }

    /** Összeköti az autó felületét, a képrajzolót és a második kijelzőket, ha minden készen áll. */
    fun attach() {
        if (stopped) return
        val surface = surface ?: return
        val client = ShellGate.client ?: return
        // A pontos területet az Android Auto a felület után kb. fél másodperccel adja meg. Addig nem hozunk
        // létre kijelzőt: különben a teljes felület méretével jönne létre, és rögtön át kellene méretezni,
        // amitől a YouTube az induláskor újraépíti a képét. Ha a terület nem jön meg, a teljes felületet vesszük.
        if (frame == null && !areaTimedOut) {
            handler.removeCallbacks(areaTimeout)
            handler.postDelayed(areaTimeout, AREA_WAIT_MS)
            return
        }
        val frame = frame ?: Rect(0, 0, surfaceWidth, surfaceHeight)
        val view = view ?: frame
        // Ha a shell-szolgáltatás újraindult (pl. app-frissítés után), a második kijelzők vele együtt megszűntek.
        if (displayClient !== client) {
            panes.forEach(Pane::reset)
            displayClient = client
        }

        if (rendererTarget !== surface) {
            detachRenderer()
            renderer = try {
                SecondRenderer(surface, surfaceWidth, surfaceHeight, panes.size) { handler.post(::onOutputLost) }
            } catch (e: IllegalStateException) {
                EventLog.log("Képrajzoló hiba: ${e.cause ?: e}")
                return
            }
            rendererTarget = surface
        }
        val r = renderer ?: return

        // Keskeny helyen (pl. az Android Auto osztott nézetében) csak a videó látszik.
        val mapComponent = launcherComponent(MAPS)
        val mapArea = if (mapEnabled && mapComponent != null && frame.width() >= MAP_MIN_WIDTH_PX) {
            Rect(frame.left, frame.top, frame.left + frame.width() / 3, frame.bottom)
        } else {
            null
        }
        // A videó kijelzője a teljes helyhez igazodik, a látható helyre arányosan kicsinyítve kerül.
        val videoFull = if (mapArea != null) Rect(mapArea.right + GAP_PX, frame.top, frame.right, frame.bottom) else frame
        val videoView = if (mapArea != null) Rect(mapArea.right + GAP_PX, view.top, view.right, view.bottom) else view

        val videoComponent = currentApp?.takeIf { it != AppPickerScreen.SAMSUNG_VIDEO }?.let(::launcherComponent)
        show(client, r, video, videoFull, fit(videoFull, videoView), videoComponent)
        show(client, r, map, mapArea, mapArea, mapComponent)
        scheduleWatch()
    }

    /** A [size] arányú legnagyobb téglalap, amely elfér az [into]-ban, középre igazítva. */
    private fun fit(size: Rect, into: Rect): Rect {
        if (size.width() <= 0 || size.height() <= 0) return Rect(into)
        val scale = minOf(into.width().toFloat() / size.width(), into.height().toFloat() / size.height(), 1f)
        val w = (size.width() * scale).roundToInt()
        val h = (size.height() * scale).roundToInt()
        val left = into.left + (into.width() - w) / 2
        val top = into.top + (into.height() - h) / 2
        return Rect(left, top, left + w, top + h)
    }

    /**
     * Az ablak kijelzője [size] méretű, a képe az [area] helyre kerül (null: elrejtjük);
     * szükség esetén létrehozzuk a kijelzőjét.
     */
    private fun show(client: ShellClient, r: SecondRenderer, pane: Pane, size: Rect?, area: Rect?, component: String?) {
        pane.drawn = area
        if (size == null || area == null) return r.setArea(pane.slot, null, 0, 0)
        val width = size.width()
        val height = size.height()
        r.setArea(pane.slot, area, width, height)
        val input = r.inputSurface(pane.slot)
        try {
            if (pane.displayId == null) {
                pane.displayId = client.create(pane.slot, input, width, height, dpi)
                pane.size = Rect(0, 0, width, height)
                EventLog.log("Második kijelző létrehozva (${name(pane)}, #${pane.displayId}): ${width}×$height, $dpi dpi")
                // A telefonról küldött videó elsőbbséget kap a korábbi app folytatásával szemben.
                if (pane === video && playShared()) return
                // Lecsatlakozáskor parkolt task visszahozása (YouTube stb. ott folytatja); ha nincs, indítás.
                val pkg = component?.substringBefore('/') ?: watchedPackage(pane)
                val restored = pkg != null && runCatching { client.unpark(pane.slot, pkg) }.getOrDefault(false)
                if (restored) {
                    EventLog.log("Parkolt app visszahozva (${name(pane)}): $pkg")
                    pane.resetWatch()
                } else {
                    component?.let { client.launch(it, pane.slot) }
                }
            } else {
                if (pane.size?.width() != width || pane.size?.height() != height) {
                    client.resize(pane.slot, width, height, dpi)
                    pane.size = Rect(0, 0, width, height)
                    EventLog.log("Második kijelző átméretezve (${name(pane)}): ${width}×$height")
                }
                client.setSurface(pane.slot, input)
            }
        } catch (e: Exception) {
            EventLog.log("Második kijelző hiba (${name(pane)}): $e")
        }
    }

    /**
     * Az autó felületének egy pontja a második kijelzőkön: melyik ablakba esik, és azon hol.
     * [clamp] esetén a legközelebbi ablak szélére igazítjuk (húzásnál), különben a képen kívüli
     * pontra null.
     */
    fun toDisplay(x: Float, y: Float, clamp: Boolean = false): Hit? {
        val pane = panes.firstOrNull { p -> p.drawn?.contains(x.toInt(), y.toInt()) == true && p.size != null }
            ?: video.takeIf { clamp && it.drawn != null && it.size != null }
            ?: return null
        focusSlot = pane.slot
        return mapTo(pane, x, y)
    }

    /** Mint a [toDisplay], de egy adott ablakba, a szélére igazítva (a második ujjhoz). */
    fun toDisplayIn(slot: Int, x: Float, y: Float): Hit? = mapTo(panes.first { it.slot == slot }, x, y)

    private fun mapTo(pane: Pane, x: Float, y: Float): Hit? {
        val d = pane.drawn ?: return null
        val size = pane.size ?: return null
        val px = ((x - d.left) * size.width() / d.width()).coerceIn(0f, size.width() - 1f)
        val py = ((y - d.top) * size.height() / d.height()).coerceIn(0f, size.height() - 1f)
        return Hit(pane.slot, px, py)
    }

    /** Az ablak második kijelzőjének mérete (a húzáshoz). */
    fun displaySize(slot: Int): Rect? = panes.first { it.slot == slot }.size

    /**
     * App indítása a videós kijelzőn; a választás megmarad a következő indulásra. Ha ez az app épp
     * a telefonra került, visszahozzuk (az állapotával együtt).
     */
    fun launch(pkg: String) {
        if (pkg == currentApp && video.moved) return bringBack()
        select(pkg)
        if (pkg == AppPickerScreen.SAMSUNG_VIDEO) return
        val component = launcherComponent(pkg) ?: return EventLog.log("Nincs kezdőképernyő: $pkg")
        sendToDisplay { launch(component) }
    }

    /** Ez az app fut ezután a videós kijelzőn (a figyelés elölről indul, a választás megmarad). */
    private fun select(pkg: String) {
        val wasMoved = video.moved
        video.resetWatch()
        video.restarts.clear()
        if (wasMoved) onMovedChanged()
        currentApp = pkg
        videoStarted = false
        Prefs.setLastApp(context, pkg)
    }

    /** Videó lejátszása a Samsung Videólejátszóval a videós kijelzőn. */
    fun play(uri: Uri) {
        EventLog.log("Videó lejátszása: $uri")
        videoStarted = true
        sendToDisplay { play(uri.toString(), AppPickerScreen.SAMSUNG_PLAYER) }
    }

    /**
     * A telefonról videót küldtek. Ha a videós kijelző kész, most indítjuk; különben a kijelző
     * létrehozásakor ([show]). Igaz: ez az autós képernyő átvette.
     */
    private fun onShared(): Boolean {
        if (released) return false
        if (!stopped && surface != null && video.displayId != null && ShellGate.client != null) playShared()
        return true
    }

    /** A várakozó, telefonról küldött videó indítása a videós kijelzőn. Hamis, ha nem volt ilyen. */
    private fun playShared(): Boolean {
        val item = SharedVideo.take(context) ?: return false
        EventLog.log("Telefonról küldött videó indítása: $item")
        showMessage("Videó a telefonról")
        when (item) {
            is SharedVideo.YouTube -> {
                select(AppPickerScreen.YOUTUBE)
                sendToDisplay { openUrl(item.url, AppPickerScreen.YOUTUBE) }
            }
            is SharedVideo.File -> {
                select(AppPickerScreen.SAMSUNG_VIDEO)
                play(item.uri)
            }
        }
        return true
    }

    /**
     * A telefonra került app(ok) visszahozása az autóra. A feladatot helyezzük vissza, így pl. a YouTube
     * ott folytatja, ahol tartott; ha ez nem megy, újraindítjuk az autós kijelzőn.
     */
    fun bringBack() {
        for (pane in panes.filter { it.moved }) {
            val pkg = watchedPackage(pane)
            val task = pane.movedTask
            val movable = pane.movable
            pane.resetWatch()
            if (pkg == null) continue
            EventLog.log("Vissza az autóra: $pkg (${name(pane)})")
            val client = ShellGate.client ?: continue
            val moved = task != null && movable && try {
                client.moveTask(pane.slot, task)
                true
            } catch (e: Exception) {
                EventLog.log("Áthelyezés sikertelen, újraindítás: ${e.message}")
                false
            }
            if (!moved) relaunch(pane, pkg)
        }
        onMovedChanged()
    }

    fun send(block: ShellClient.() -> Unit) {
        val client = ShellGate.client ?: return
        try {
            client.block()
        } catch (e: Exception) {
            EventLog.log("Shell hívás hiba: $e")
        }
    }

    /** Amit az ablak kijelzőjén futnia kell: a választott videós app, illetve a Térkép (ha látszik). */
    private fun watchedPackage(pane: Pane): String? = when {
        pane === video -> currentApp
        pane.drawn != null -> MAPS
        else -> null
    }

    private fun scheduleWatch() {
        if (watchScheduled || released) return
        watchScheduled = true
        handler.postDelayed(watchTick, WATCH_INTERVAL_MS)
    }

    /**
     * Figyelés: fut-e még a második kijelzőkön az app, amit oda indítottunk. Ha eltűnt onnan:
     * - másik kijelzőn (a telefonon) van, mert ott is megnyitották: jelezzük, és a felület a
     *   „Vissza az autóra” gombbal visszahozhatja ([bringBack]); magunktól nem, mert a telefonon
     *   épp használhatják;
     * - a folyamata sem fut (összeomlott vagy a rendszer leállította): újraindítjuk;
     * - a folyamata fut, de nincs feladata (pl. az autón kiléptek belőle): nem teszünk semmit.
     * Csak amíg az autón látszik a kép; a lekérdezés háttérszálon fut.
     */
    private fun checkApps() {
        watchScheduled = false
        if (watchInFlight) return
        if (stopped || released || surface == null) {
            returnOnNextCheck = false
            return
        }
        val client = ShellGate.client
        if (client == null) {
            returnOnNextCheck = false
            return scheduleWatch()
        }
        val targets = panes.mapNotNull { pane ->
            val id = pane.displayId ?: return@mapNotNull null
            val pkg = watchedPackage(pane) ?: return@mapNotNull null
            Triple(pane, id, pkg)
        }
        if (targets.isEmpty()) {
            returnOnNextCheck = false
            return scheduleWatch()
        }
        val ours = targets.map { it.second }.toSet()
        watchInFlight = true
        thread(name = "AACast-watch") {
            val result = runCatching {
                val tasks = client.rootTasks()
                targets.map { (pane, id, pkg) ->
                    val here = tasks.any { it.displayId == id && pkg in it.packages }
                    val elsewhere = if (here) null else tasks.firstOrNull { it.displayId !in ours && pkg in it.packages }
                    val running = here || elsewhere != null || client.isProcessRunning(pkg)
                    Observation(pane, id, pkg, here, elsewhere, running)
                }
            }
            handler.post {
                watchInFlight = false
                if (released) return@post
                result.onSuccess(::onObserved).onFailure {
                    // Pl. egy régebbi szerver, ami ezt még nem ismeri; csak egyszer írjuk a naplóba.
                    if (!watchFailed) EventLog.log("Appfigyelés hiba: $it")
                    watchFailed = true
                }
                scheduleWatch()
            }
        }
    }

    /**
     * Autós kapcsolat közben lezárták a telefont: a telefonra került app visszamehet az autóra. Ha még
     * nem vettük észre, hogy átkerült (a figyelés pár másodperc), most azonnal megnézzük.
     */
    private fun onPhoneLocked() {
        if (released || stopped || surface == null) return
        if (appMoved) {
            EventLog.log("Telefon lezárva: vissza az autóra")
            bringBack()
            return
        }
        returnOnNextCheck = true
        if (watchInFlight) return
        handler.removeCallbacks(watchTick)
        checkApps()
    }

    private fun onObserved(observations: List<Observation>) {
        val returning = returnOnNextCheck
        returnOnNextCheck = false
        var changed = false
        for (o in observations) {
            val pane = o.pane
            // Közben más app indult, vagy újra létrejött a kijelző: ez az eredmény már nem érvényes.
            if (pane.displayId != o.displayId || watchedPackage(pane) != o.pkg) continue
            if (o.here) {
                pane.seen = true
                pane.misses = 0
                if (pane.moved) {
                    pane.moved = false
                    pane.movedTask = null
                    changed = true
                }
                continue
            }
            if (!pane.seen || pane.moved) continue
            // Egy kör kimaradása még lehet átmeneti (pl. az app épp képernyőt vált).
            val elsewhere = o.elsewhere
            if (++pane.misses < MISSES_BEFORE_ACTION && !(returning && elsewhere != null)) continue
            when {
                elsewhere != null -> {
                    pane.moved = true
                    pane.movedTask = elsewhere.id
                    // Ha a feladatcsoportban más app is van (pl. osztott képernyő), azt nem visszük magunkkal.
                    pane.movable = elsewhere.packages.all { it == o.pkg }
                    changed = true
                    EventLog.log("${o.pkg} átkerült a telefonra (${name(pane)}, kijelző #${elsewhere.displayId})")
                    if (!returning) showMessage("${sentenceStart(label(o.pkg))} átkerült a telefonra")
                }
                !o.running -> restartAfterCrash(pane, o.pkg)
                else -> {
                    // Az autón kiléptek belőle: így marad.
                    pane.seen = false
                    pane.misses = 0
                }
            }
        }
        if (returning && appMoved) {
            EventLog.log("Telefon lezárva: vissza az autóra")
            bringBack()
            return
        }
        if (changed) onMovedChanged()
    }

    /** Az app leállt az autós kijelzőn (összeomlott vagy a rendszer leállította): újraindítjuk. */
    private fun restartAfterCrash(pane: Pane, pkg: String) {
        pane.seen = false
        pane.misses = 0
        val now = SystemClock.elapsedRealtime()
        while (pane.restarts.isNotEmpty() && now - pane.restarts.first() > RESTART_WINDOW_MS) pane.restarts.removeFirst()
        val label = label(pkg)
        if (pane.restarts.size >= MAX_RESTARTS) {
            EventLog.log("$pkg ismét leállt, nem indítom újra (${name(pane)})")
            showMessage("${sentenceStart(label)} többször leállt. Indítsd újra az appválasztóból.")
            return
        }
        // A videólejátszót csak a kiválasztott videóval lehetne újraindítani.
        if (pkg == AppPickerScreen.SAMSUNG_VIDEO) {
            EventLog.log("A videólejátszó leállt (${name(pane)})")
            return
        }
        pane.restarts.addLast(now)
        EventLog.log("$pkg leállt, újraindítás (${name(pane)})")
        showMessage("${sentenceStart(label)} leállt, újraindítom")
        relaunch(pane, pkg)
    }

    private fun relaunch(pane: Pane, pkg: String) {
        if (pkg == AppPickerScreen.SAMSUNG_VIDEO) return
        val component = launcherComponent(pkg) ?: return
        if (pane === video) sendToDisplay { launch(component) } else send { launch(component, pane.slot) }
    }

    private fun label(pkg: String): String = runCatching {
        context.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() }
    }.getOrDefault(pkg)

    /** „A YouTube”, „Az Opera”: a névelő a név első hangjától függ. */
    private fun sentenceStart(name: String) =
        (if (name.firstOrNull()?.lowercaseChar()?.let { it in VOWELS } == true) "Az " else "A ") + name

    private fun launcherComponent(pkg: String): String? =
        context.packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToShortString()

    private fun name(pane: Pane) = if (pane === map) "Térkép" else "videó"

    /**
     * Indítás a videós kijelzőn. Ha közben megszűnt (pl. a shell-szolgáltatás újraindult),
     * újat hozunk létre, és egyszer újrapróbáljuk.
     */
    private fun sendToDisplay(block: ShellClient.() -> Unit) {
        val client = ShellGate.client ?: return
        try {
            client.block()
        } catch (e: Exception) {
            if (e.message?.contains(ShellService.NO_DISPLAY) != true) {
                EventLog.log("Indítás sikertelen: ${e.message}")
                return
            }
            EventLog.log("A második kijelző eltűnt, újat hozok létre")
            video.reset()
            attach()
            try {
                ShellGate.client?.block()
            } catch (retry: Exception) {
                EventLog.log("Indítás sikertelen: ${retry.message}")
            }
        }
    }

    /**
     * Az Android Auto érvénytelen felületet adott (gyakran app-frissítés vagy indulás után).
     * Néhányszor, egyre később új felületet és új képrajzolót kérünk; ha így sem jön át kép,
     * csak az appváltás segít, ezt kérjük a felhasználótól.
     */
    private fun onOutputLost() {
        if (surface == null) return
        recoveryAttempts++
        if (recoveryAttempts > MAX_RECOVERY_ATTEMPTS) {
            // Egy próbára több hibás felület is jöhet; az üzenetet csak egyszer mutatjuk.
            if (recoveryAttempts == MAX_RECOVERY_ATTEMPTS + 1) {
                EventLog.log("Az autós felület továbbra is érvénytelen")
                showMessage("A kép nem frissül: lépj át egy másik appra, majd vissza")
            }
            return
        }
        EventLog.log("Az autós felület érvénytelen, új felület kérése ($recoveryAttempts. próba)")
        handler.postDelayed({
            detachRenderer()
            requestSurface()
            attach()
            // Ha a próba után átjön a kép, a számláló nullázódik (a következő hiba ismét elölről indul).
            handler.postDelayed({ if (renderer?.framesDelivered == true) recoveryAttempts = 0 }, RECOVERY_CHECK_MS)
        }, RECOVERY_DELAY_MS * recoveryAttempts)
    }

    private fun detachRenderer() {
        if (renderer != null) panes.filter { it.displayId != null }.forEach { p -> send { setSurface(p.slot, null) } }
        renderer?.release()
        renderer = null
        rendererTarget = null
    }

    companion object {
        const val MAPS = "com.google.android.apps.maps"

        private const val MAX_RECOVERY_ATTEMPTS = 3
        private const val RECOVERY_DELAY_MS = 700L
        private const val RECOVERY_CHECK_MS = 5000L

        // Ennyit várunk a pontos területre, mielőtt a teljes felülettel hoznánk létre a kijelzőt.
        private const val AREA_WAIT_MS = 1500L

        // Appfigyelés: ennyi időnként nézzük meg, és ennyi egymás utáni hiányzás után teszünk valamit.
        private const val WATCH_INTERVAL_MS = 3000L
        private const val MISSES_BEFORE_ACTION = 2

        // Összeomlás után legfeljebb ennyiszer indítjuk újra ennyi időn belül.
        private const val MAX_RESTARTS = 2
        private const val RESTART_WINDOW_MS = 120_000L

        private const val VOWELS = "aáeéiíoóöőuúüű"

        // Ennél keskenyebb helyen a Térkép nem fér el a videó mellett.
        private const val MAP_MIN_WIDTH_PX = 600

        // Hézag a Térkép és a videó között.
        private const val GAP_PX = 6
    }
}
