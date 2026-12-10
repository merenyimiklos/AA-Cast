package hu.tukor.aacast.car

import android.graphics.Color
import android.graphics.PointF
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlin.math.sqrt
import hu.tukor.aacast.CarEvents
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.R
import hu.tukor.aacast.SharedVideo
import hu.tukor.aacast.ShellGate

/**
 * Az autó kijelzője: a telefon második (láthatatlan) kijelzőit mutatja: jobb oldalon a videós appot
 * (pl. YouTube), bal oldalon a telefonos Google Térképet. A telefon saját kijelzője közben szabadon
 * használható.
 */
class SecondScreen(carContext: CarContext) : Screen(carContext) {

    private val handler = Handler(Looper.getMainLooper())

    private val link: DisplayLink = DisplayLink(
        carContext,
        // A háttérben (pl. frissítés után, amíg a Térkép látszik) a felület mindig érvénytelen; ott nem
        // teszünk semmit, megnyitáskor úgyis új, jó felületet kapunk.
        requestSurface = {
            if (isVisible()) {
                val appManager = carContext.getCarService(AppManager::class.java)
                appManager.setSurfaceCallback(null)
                appManager.setSurfaceCallback(surfaceCallback)
            }
        },
        showMessage = { if (isVisible()) CarToast.makeText(carContext, it, CarToast.LENGTH_LONG).show() },
        onMovedChanged = {
            invalidate()
            if (link.appMoved) showControls()
        },
    )

    private var surfaceHeight = 0
    private var dpi = 0

    // Az Android Auto által megadott szabad terület (osztott képernyőn a bal oldali kártya).
    private var visibleArea: Rect? = null
    private val applyArea = Runnable { updateArea() }

    // Az Android Auto a gombokat érintés után kb. 10 másodperccel elrejti, de erről nem szól,
    // ezért a saját időzítőnkkel követjük; érintésre újra megjelennek.
    private var controlsShown = true
    private val hideControls = Runnable {
        controlsShown = false
        updateArea()
    }

    private var shownState: ShellGate.State? = null

    // A Samsung Videólejátszóhoz a videólistát egyszer, induláskor magunk nyitjuk meg.
    private var videoListShown = false
    private var pickerOpen = false

    // Húzás: az Android Auto nem adja meg az érintés kezdőpontját és az ujj felemelését,
    // ezért a kép közepéről indulunk, és rövid szünet után engedjük el. A húzás abba az ablakba
    // megy, amelyikbe utoljára koppintottak (pl. a Térkép görgetéséhez).
    private var dragPos: PointF? = null
    private var dragSlot = 0
    private val endDrag = Runnable { finishDrag() }

    // Csippentés: az Android Auto csak a nagyítás mértékét és középpontját adja meg, az ujjakat
    // nem; két, a középpont körül szimmetrikus ujjat teszünk le, és a távolságukat a mértékkel
    // változtatjuk. A végét sem jelzi, ezért rövid szünet után emeljük fel őket.
    private var pinch: Pinch? = null
    private val endPinch = Runnable { finishPinch() }

    // Túlmelegedés után a második kijelző áll, amíg a felhasználó újra nem indítja.
    private var overheated = false

    private val messageListener: (String) -> Unit = {
        CarToast.makeText(carContext, it, CarToast.LENGTH_LONG).show()
    }

    private val overheatListener: () -> Unit = {
        overheated = true
        link.stop()
        invalidate()
    }

    private val cooledListener: () -> Unit = {
        if (overheated) {
            EventLog.log("Lehűlt: lejátszás folytatása")
            overheated = false
            link.resume()
            invalidate()
        }
    }

    private val gateListener: () -> Unit = {
        if (ShellGate.state() != shownState) invalidate()
        link.attach()
    }

    private val surfaceCallback: SurfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(container: SurfaceContainer) {
            EventLog.log("Autó kijelző: ${container.width}×${container.height}, ${container.dpi} dpi")
            val surface = container.surface ?: return
            surfaceHeight = container.height
            dpi = container.dpi
            link.setSurface(surface, container.width, container.height, container.dpi)
        }

        override fun onSurfaceDestroyed(container: SurfaceContainer) {
            EventLog.log("Autó kijelző megszűnt")
            stopDrag()
            link.surfaceDestroyed()
        }

        override fun onVisibleAreaChanged(visibleArea: Rect) {
            this@SecondScreen.visibleArea = Rect(visibleArea)
            // Induláskor a terület gyorsan egymás után többször változik; csak a végsőt követjük,
            // hogy a második kijelzőt (és vele a YouTube felületét) ne méretezzük át feleslegesen.
            handler.removeCallbacks(applyArea)
            handler.postDelayed(applyArea, AREA_SETTLE_MS)
        }

        override fun onStableAreaChanged(stableArea: Rect) = Unit

        override fun onClick(x: Float, y: Float) {
            showControls()
            val p = link.toDisplay(x, y) ?: return
            EventLog.log("Koppintás (%d): %.0f, %.0f".format(p.slot, p.x, p.y))
            link.send { touch(MotionEvent.ACTION_DOWN, p.x, p.y, p.slot) }
            link.send { touch(MotionEvent.ACTION_UP, p.x, p.y, p.slot) }
        }

        override fun onScroll(distanceX: Float, distanceY: Float) {
            // Csippentés közben az ujjak középpontjának mozgása is görgetésnek jön; azt nem
            // továbbítjuk, mert a két ujj már lent van.
            if (pinch != null) return
            if (dragPos == null) dragSlot = link.focusSlot
            val slot = dragSlot
            val bounds = link.displaySize(slot) ?: return
            val pos = dragPos ?: PointF(bounds.exactCenterX(), bounds.exactCenterY()).also {
                link.send { touch(MotionEvent.ACTION_DOWN, it.x, it.y, slot) }
                dragPos = it
            }
            pos.set(
                (pos.x - distanceX).coerceIn(0f, bounds.width() - 1f),
                (pos.y - distanceY).coerceIn(0f, bounds.height() - 1f),
            )
            link.send { touch(MotionEvent.ACTION_MOVE, pos.x, pos.y, slot) }
            handler.removeCallbacks(endDrag)
            handler.postDelayed(endDrag, DRAG_IDLE_MS)
            showControls()
        }

        override fun onFling(velocityX: Float, velocityY: Float) {
            val pos = dragPos ?: return
            handler.removeCallbacks(endDrag)
            val slot = dragSlot
            val bounds = link.displaySize(slot) ?: return
            pos.set(
                (pos.x + velocityX * FLING_FACTOR).coerceIn(0f, bounds.width() - 1f),
                (pos.y + velocityY * FLING_FACTOR).coerceIn(0f, bounds.height() - 1f),
            )
            link.send { touch(MotionEvent.ACTION_MOVE, pos.x, pos.y, slot) }
            finishDrag()
            showControls()
        }

        override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
            showControls()
            if (!scaleFactor.isFinite() || scaleFactor <= 0f) return
            val p = pinch ?: startPinch(focusX, focusY) ?: return
            var span = p.span * scaleFactor
            // A kijelző szélén az ujjak nem mehetnek tovább: felemeljük őket, és középről újra
            // kezdjük, így a nagyítás egy mozdulaton belül is folytatódik.
            if (span > p.maxSpan || span < p.minSpan) {
                finishPinch()
                val again = startPinch(p) ?: return
                span = (again.span * scaleFactor).coerceIn(again.minSpan, again.maxSpan)
            }
            pinch?.let {
                it.span = span
                sendFingers(it, MotionEvent.ACTION_MOVE)
            }
            handler.removeCallbacks(endPinch)
            handler.postDelayed(endPinch, PINCH_IDLE_MS)
        }
    }

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceCallback)
                ShellGate.addListener(gateListener)
                CarEvents.addMessageListener(messageListener)
                CarEvents.addOverheatListener(overheatListener)
                CarEvents.addCooledListener(cooledListener)
            }

            override fun onStart(owner: LifecycleOwner) {
                if (ShellGate.state() != shownState) invalidate()
                link.resetRecovery()
                showControls()
            }

            override fun onDestroy(owner: LifecycleOwner) {
                handler.removeCallbacksAndMessages(null)
                ShellGate.removeListener(gateListener)
                CarEvents.removeMessageListener(messageListener)
                CarEvents.removeOverheatListener(overheatListener)
                CarEvents.removeCooledListener(cooledListener)
                carContext.getCarService(AppManager::class.java).setSurfaceCallback(null)
                link.release()
            }
        })
    }

    override fun onGetTemplate(): Template {
        val state = ShellGate.state()
        shownState = state
        if (state != ShellGate.State.READY) return setupTemplate(state)
        if (overheated) return overheatTemplate()
        // Ha még nincs (vagy már nincs telepítve) korábban használt app, az appválasztó nyílik meg.
        // A telefonról küldött, még induló videó helyett nem nyitunk választót vagy videólistát.
        val sharedPending = SharedVideo.pending(carContext)
        if (link.currentApp == null && !pickerOpen && !sharedPending) handler.post { showPicker() }
        if (link.currentApp == AppPickerScreen.SAMSUNG_VIDEO && !videoListShown && !link.videoStarted && !sharedPending) {
            videoListShown = true
            handler.post { showVideoList() }
        }

        if (link.appMoved) return movedTemplate()

        // Az ActionStrip legfeljebb 4 gomb: vissza kimarad (a képen / AA-n elérhető), a play/pause
        // a tekerés mellé kerül. A fallback CarActivity-n mind az öt gomb megvan.
        val actions = ActionStrip.Builder()
            // Tekerés: a YouTube a nyílbillentyűkre 10 másodpercet ugrik. A csúszka érintéssel nem
            // húzható, mert az Android Auto húzásnál nem adja meg, hol kezdődött az érintés.
            .addAction(button(R.drawable.ic_rewind) { CarSessionActions.seekBack(link) })
            .addAction(button(R.drawable.ic_play_pause) { CarSessionActions.playPause(link) })
            .addAction(button(R.drawable.ic_forward) { CarSessionActions.seekForward(link) })
            // A ház gomb az appválasztót nyitja (onnan a futó app is újraindítható).
            .addAction(button(R.drawable.ic_home) {
                CarSessionActions.openPicker(link) { showPicker() }
            })
            .build()
        // Érintőképernyőn a PAN gomb nem jelenik meg; forgatógombos autóban ezzel lehet görgetni.
        val mapActions = ActionStrip.Builder().addAction(Action.PAN).build()
        return NavigationTemplate.Builder()
            .setActionStrip(actions)
            .setMapActionStrip(mapActions)
            .build()
    }

    /**
     * Az app a telefonra került (ott is megnyitották): a gombsoron a visszahozás és az appválasztó.
     * A kép (pl. a Térkép a bal oldalon) közben ugyanúgy látszik.
     */
    private fun movedTemplate(): Template {
        val actions = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle("Vissza az autóra")
                    .setIcon(icon(R.drawable.ic_back))
                    .setOnClickListener {
                        showControls()
                        CarSessionActions.bringBack(link)
                    }
                    .build(),
            )
            .addAction(button(R.drawable.ic_home) {
                CarSessionActions.openPicker(link) { showPicker() }
            })
            .build()
        return NavigationTemplate.Builder()
            .setActionStrip(actions)
            .setMapActionStrip(ActionStrip.Builder().addAction(Action.PAN).build())
            .build()
    }

    @Suppress("DEPRECATION")
    private fun overheatTemplate(): Template = MessageTemplate.Builder(CarSessionActions.OVERHEAT_MESSAGE)
        .setTitle("AA Cast")
        .setHeaderAction(Action.APP_ICON)
        .addAction(
            Action.Builder()
                .setTitle("Újraindítás")
                .setOnClickListener {
                    overheated = false
                    invalidate()
                    link.resume()
                }
                .build(),
        )
        .build()

    private fun setupTemplate(state: ShellGate.State): Template {
        @Suppress("DEPRECATION")
        val builder = MessageTemplate.Builder(ShellGate.carMessage(state))
            .setTitle("AA Cast")
            .setHeaderAction(Action.APP_ICON)
        if (state == ShellGate.State.FAILED) {
            builder.addAction(
                Action.Builder()
                    .setTitle("Újrapróbálás")
                    .setOnClickListener { ShellGate.ensureRunning() }
                    .build(),
            )
        }
        return builder.build()
    }

    private fun isVisible() = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    // Felül az Android Auto gombjainak sávja; osztott képernyőn nincs ilyen (a felső margó alig nagyobb).
    private fun hasControlsBand(visible: Rect) =
        visible.top - (surfaceHeight - visible.bottom) > CONTROLS_MIN_DP * dpi / 160

    /** A gombok megjelennek (érintés, indulás); a kép összehúzódik alattuk, majd újra elrejtjük őket. */
    private fun showControls() {
        handler.removeCallbacks(hideControls)
        handler.postDelayed(hideControls, CONTROLS_HIDE_MS)
        if (!controlsShown) {
            controlsShown = true
            updateArea()
        }
    }

    /**
     * A teljes terület a gombok sávját is magában foglalja (felül ugyanannyi margóval, mint alul).
     * A Térkép ennek bal harmadát kapja teljes magasságban, mert a gombok jobb felül vannak. A videó
     * amíg a gombok látszanak, alattuk fér el, elrejtésük után felnő a helyükre; a kijelzője
     * átméreteződik, így a YouTube a felületét a helyhez igazítja.
     */
    private fun updateArea() {
        val visible = visibleArea ?: return
        if (!hasControlsBand(visible)) return link.setArea(visible)
        val frame = Rect(visible).apply { top = surfaceHeight - visible.bottom }
        link.setArea(frame, if (controlsShown) visible else frame)
    }

    /** Mi fusson a második kijelzőn. */
    private fun showPicker() {
        if (pickerOpen) return
        pickerOpen = true
        val besideApp = link.currentApp?.takeIf { !link.mapEnabled }
        val picker = AppPickerScreen(carContext, besideApp, onAddMap = { link.mapEnabled = true }) { pkg, withMap ->
            if (CarSessionActions.pick(link, pkg, withMap)) showVideoList()
        }
        picker.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                pickerOpen = false
            }
        })
        screenManager.push(picker)
    }

    /** A Samsung Videólejátszónak nincs saját listája: az autón mutatjuk a telefon videóit. */
    private fun showVideoList() {
        screenManager.push(VideoListScreen(carContext) { uri -> link.play(uri) })
    }

    private fun finishDrag() {
        val pos = dragPos ?: return
        dragPos = null
        val slot = dragSlot
        link.send { touch(MotionEvent.ACTION_UP, pos.x, pos.y, slot) }
    }

    private fun stopDrag() {
        handler.removeCallbacks(endDrag)
        dragPos = null
        handler.removeCallbacks(endPinch)
        pinch = null
    }

    /** Két ujj a második kijelzőn: középpont, a köztük lévő távolság és annak határai. */
    private class Pinch(val slot: Int, val cx: Float, val cy: Float, val vertical: Boolean, val minSpan: Float, val maxSpan: Float) {
        var span = sqrt(minSpan * maxSpan)
    }

    /** Csippentés kezdete a fókuszpont alatti ablakban (ha nincs fókuszpont, az ablak közepén). */
    private fun startPinch(focusX: Float, focusY: Float): Pinch? {
        // Egy még tartó húzás ujját előbb felemeljük, különben a két ujjas érintés összekeveredne vele.
        if (dragPos != null) {
            handler.removeCallbacks(endDrag)
            finishDrag()
        }
        val hit = if (focusX >= 0f && focusY >= 0f) link.toDisplay(focusX, focusY) else null
        val slot = hit?.slot ?: link.focusSlot
        val bounds = link.displaySize(slot) ?: return null
        // A szélekhez túl közeli középpontnál nem férne el a két ujj, ezért kicsit beljebb húzzuk.
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        val cx = (hit?.x ?: (w / 2)).coerceIn(w * EDGE_MARGIN, w * (1 - EDGE_MARGIN))
        val cy = (hit?.y ?: (h / 2)).coerceIn(h * EDGE_MARGIN, h * (1 - EDGE_MARGIN))
        // A hosszabb irányban (ahol több hely van) tesszük le az ujjakat.
        val roomX = minOf(cx, w - 1 - cx)
        val roomY = minOf(cy, h - 1 - cy)
        val vertical = roomY > roomX
        val maxSpan = 2 * maxOf(roomX, roomY) * 0.95f
        val minSpan = (dpi.takeIf { it > 0 } ?: DEFAULT_DPI) * MIN_SPAN_INCH
        EventLog.log("Csippentés (%d): %.0f, %.0f".format(slot, cx, cy))
        return startPinch(Pinch(slot, cx, cy, vertical, minSpan, maxSpan.coerceAtLeast(minSpan * 2)))
    }

    /** Ujjak letétele a [template] helyén, a kiinduló távolsággal. */
    private fun startPinch(template: Pinch): Pinch? {
        val p = Pinch(template.slot, template.cx, template.cy, template.vertical, template.minSpan, template.maxSpan)
        val (x0, y0) = finger(p, 0)
        link.send { touch(MotionEvent.ACTION_DOWN, x0, y0, p.slot) }
        sendFingers(p, MotionEvent.ACTION_POINTER_DOWN)
        pinch = p
        return p
    }

    private fun finishPinch() {
        handler.removeCallbacks(endPinch)
        val p = pinch ?: return
        pinch = null
        sendFingers(p, MotionEvent.ACTION_POINTER_UP)
        val (x0, y0) = finger(p, 0)
        link.send { touch(MotionEvent.ACTION_UP, x0, y0, p.slot) }
    }

    private fun sendFingers(p: Pinch, action: Int) {
        val (x0, y0) = finger(p, 0)
        val (x1, y1) = finger(p, 1)
        link.send { twoFingers(action, x0, y0, x1, y1, p.slot) }
    }

    /** Az [index]. ujj helye: a középponttól fél távolságra, egyik vagy másik irányban. */
    private fun finger(p: Pinch, index: Int): Pair<Float, Float> {
        val offset = if (index == 0) -p.span / 2 else p.span / 2
        return if (p.vertical) p.cx to p.cy + offset else p.cx + offset to p.cy
    }

    private fun button(iconRes: Int, onClick: () -> Unit) = Action.Builder()
        .setIcon(icon(iconRes))
        .setOnClickListener {
            // A gomb megnyomásától számítva tartja őket láthatóan az Android Auto.
            showControls()
            onClick()
        }
        .build()

    /** Az ikont képként adjuk át, mert erőforrás-azonosítóval az Android Auto gyorsítótárazza. */
    private fun icon(res: Int): CarIcon {
        val drawable = requireNotNull(ContextCompat.getDrawable(carContext, res)).mutate()
        drawable.setTint(Color.WHITE)
        return CarIcon.Builder(IconCompat.createWithBitmap(drawable.toBitmap(ICON_PX, ICON_PX))).build()
    }

    private companion object {
        const val DRAG_IDLE_MS = 250L
        const val PINCH_IDLE_MS = 300L
        const val EDGE_MARGIN = 0.2f
        const val MIN_SPAN_INCH = 0.25f
        const val DEFAULT_DPI = 160
        const val AREA_SETTLE_MS = 300L
        const val CONTROLS_HIDE_MS = 10_000L
        const val CONTROLS_MIN_DP = 40
        const val FLING_FACTOR = 0.1f
        const val ICON_PX = 96
    }
}
