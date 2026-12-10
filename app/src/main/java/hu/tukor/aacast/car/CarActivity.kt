package hu.tukor.aacast.car

import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import hu.tukor.aacast.CarEvents
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.R
import hu.tukor.aacast.SharedVideo
import hu.tukor.aacast.ShellGate
import hu.tukor.aacast.VideoStore
import kotlin.concurrent.thread

/**
 * Fallback autós képernyő (CAR_LAUNCHER / parked). Sideloadnál ez jelenik meg az indítóban,
 * egyszerűsített alsó sávval; Play-telepítésnél a [hu.tukor.aacast.CarEntryMode] kikapcsolja, hogy a
 * sablonos [SecondScreen] kapja a gyári AA sávot. Ugyanúgy a telefon második kijelzőjét mutatja,
 * SurfaceView-val és valódi MotionEvent-ekkel.
 */
class CarActivity : ComponentActivity() {

    private val handler = Handler(Looper.getMainLooper())

    private val link by lazy {
        DisplayLink(
            this,
            // Az activity nem kérhet új felületet az Android Autótól, de a SurfaceView elrejtése és
            // visszahozása újat hoz létre.
            requestSurface = {
                surfaceView.visibility = View.GONE
                surfaceView.post { surfaceView.visibility = View.VISIBLE }
            },
            showMessage = ::showMessage,
            onMovedChanged = ::updateMovedBar,
        )
    }

    private var videoListShown = false
    private var listOpen = false

    // Túlmelegedés után a második kijelző áll, amíg a felhasználó újra nem indítja.
    private var overheated = false

    private lateinit var surfaceView: SurfaceView
    private lateinit var buttons: LinearLayout
    private lateinit var panel: LinearLayout
    private lateinit var panelText: TextView
    private lateinit var panelActions: LinearLayout
    private lateinit var listOverlay: LinearLayout
    private lateinit var listTitle: TextView
    private lateinit var listItems: LinearLayout
    private lateinit var messageView: TextView
    private lateinit var movedBar: LinearLayout
    private lateinit var movedText: TextView

    private val hideMessage = Runnable { messageView.visibility = View.GONE }
    private val hideButtons = Runnable {
        buttons.visibility = View.GONE
        updateArea()
    }
    private val messageListener: (String) -> Unit = { showMessage(it) }
    private var applySurface = Runnable {}

    // A SurfaceView mérete (a második kijelzők ebben kapnak helyet).
    private var surfaceSize: Rect? = null

    private val overheatListener: () -> Unit = {
        overheated = true
        link.stop()
        refresh()
    }

    private val cooledListener: () -> Unit = {
        if (overheated) {
            EventLog.log("Lehűlt: lejátszás folytatása")
            overheated = false
            link.resume()
            refresh()
        }
    }

    private val gateListener: () -> Unit = {
        refresh()
        link.attach()
    }

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) = Unit

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            EventLog.log("Autó kijelző (activity, #${display?.displayId}): $width×$height")
            // Induláskor a felület gyorsan egymás után kétszer is méretet vált (pl. 800×407, majd
            // 800×327); csak a végsőhöz hozzuk létre a második kijelzőt.
            handler.removeCallbacks(applySurface)
            applySurface = Runnable {
                surfaceSize = Rect(0, 0, width, height)
                updateArea()
                // Az autó activity-je 209 dpi körüli sűrűséget kap; ennyivel a YouTube a kis
                // magasság miatt nem teljes képernyős lejátszót mutat. 160 dpi-vel (mint a sablonos
                // felületen) a videó kitölti a képet.
                link.setSurface(holder.surface, width, height, DisplayMetrics.DENSITY_DEFAULT)
            }
            handler.postDelayed(applySurface, SURFACE_SETTLE_MS)
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            handler.removeCallbacks(applySurface)
            EventLog.log("Autó kijelző megszűnt (activity)")
            link.surfaceDestroyed()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        EventLog.log("Autós activity indult (kijelző #${display?.displayId})")

        surfaceView = SurfaceView(this).apply {
            holder.addCallback(surfaceCallback)
            setOnTouchListener { _, event -> onSurfaceTouch(event) }
        }

        // Kis gombsor jobb felül a kép fölött; néhány másodperc után eltűnik, érintésre visszajön.
        buttons = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.argb(150, 0, 0, 0))
                cornerRadius = buttonPx() / 2f
            }
            addView(iconButton(R.drawable.ic_back) { CarSessionActions.pressBack(link) })
            // Tekerés: a YouTube a nyílbillentyűkre 10 másodpercet ugrik.
            addView(iconButton(R.drawable.ic_rewind) { CarSessionActions.seekBack(link) })
            addView(iconButton(R.drawable.ic_play_pause) { CarSessionActions.playPause(link) })
            addView(iconButton(R.drawable.ic_forward) { CarSessionActions.seekForward(link) })
            // A ház gomb az appválasztót nyitja (onnan a futó app is újraindítható).
            addView(iconButton(R.drawable.ic_home) {
                CarSessionActions.openPicker(link) { showPicker() }
            })
        }

        panelText = text(22f).apply { gravity = Gravity.CENTER }
        panelActions = LinearLayout(this).apply { gravity = Gravity.CENTER }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK)
            setPadding(PADDING_PX, PADDING_PX, PADDING_PX, PADDING_PX)
            addView(text(30f).apply {
                text = "AA Cast"
                gravity = Gravity.CENTER
            })
            addView(panelText, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = PADDING_PX })
            addView(panelActions, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = PADDING_PX })
        }

        listTitle = text(26f)
        listItems = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(PADDING_PX, PADDING_PX / 2, PADDING_PX, 0)
            visibility = View.GONE
            addView(LinearLayout(this@CarActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(iconButton(R.drawable.ic_back) { hideList() })
                addView(listTitle)
            })
            addView(ScrollView(this@CarActivity).apply { addView(listItems) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }

        messageView = text(20f).apply {
            setBackgroundColor(Color.argb(200, 40, 40, 40))
            setPadding(PADDING_PX, PADDING_PX / 2, PADDING_PX, PADDING_PX / 2)
            visibility = View.GONE
        }

        // Ha az app a telefonra került (ott is megnyitották): visszahozás egy koppintással.
        movedBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.argb(200, 40, 40, 40))
                cornerRadius = PADDING_PX / 2f
            }
            setPadding(PADDING_PX / 2, PADDING_PX / 4, PADDING_PX / 4, PADDING_PX / 4)
            visibility = View.GONE
            movedText = text(20f)
            addView(movedText)
            addView(actionButton("Vissza az autóra") {
                CarSessionActions.bringBack(link)
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = PADDING_PX / 2 })
        }

        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            // Az Android Auto alsó sávja (és a többi rendszersáv) helyére nem rajzolunk, hogy látható maradjon.
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                WindowInsets.CONSUMED
            }
            addView(surfaceView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(buttons, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                topMargin = PADDING_PX / 2
                rightMargin = PADDING_PX / 2
            })
            addView(listOverlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(movedBar, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER).apply {
                leftMargin = PADDING_PX
                rightMargin = PADDING_PX
            })
            addView(messageView, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = PADDING_PX
            })
        })

        ShellGate.addListener(gateListener)
        CarEvents.addMessageListener(messageListener)
        CarEvents.addOverheatListener(overheatListener)
        CarEvents.addCooledListener(cooledListener)
        refresh()
        showButtons()
    }

    override fun onResume() {
        super.onResume()
        link.resetRecovery()
        refresh()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        ShellGate.removeListener(gateListener)
        CarEvents.removeMessageListener(messageListener)
        CarEvents.removeOverheatListener(overheatListener)
        CarEvents.removeCooledListener(cooledListener)
        link.release()
        EventLog.log("Autós activity vége")
        super.onDestroy()
    }

    /** A szerver állapota és a melegedés alapján a beállítási panel vagy a második kijelző látszik. */
    private fun refresh() {
        val state = ShellGate.state()
        if (state != ShellGate.State.READY) return showSetup(state)
        if (overheated) return showOverheat()
        panel.visibility = View.GONE
        // Ha még nincs (vagy már nincs telepítve) korábban használt app, az appválasztó nyílik meg.
        // A telefonról küldött, még induló videó helyett nem nyitunk választót vagy videólistát.
        val sharedPending = SharedVideo.pending(this)
        if (link.currentApp == null && !listOpen && !sharedPending) showPicker()
        if (link.currentApp == AppPickerScreen.SAMSUNG_VIDEO && !videoListShown && !link.videoStarted && !sharedPending) {
            videoListShown = true
            showVideoList()
        }
    }

    private fun showSetup(state: ShellGate.State) {
        panelText.text = ShellGate.carMessage(state)
        panelActions.removeAllViews()
        if (state == ShellGate.State.FAILED) {
            panelActions.addView(actionButton("Újrapróbálás") { ShellGate.ensureRunning() })
        }
        panel.visibility = View.VISIBLE
    }

    private fun showOverheat() {
        panelText.text = CarSessionActions.OVERHEAT_MESSAGE
        panelActions.removeAllViews()
        panelActions.addView(actionButton("Újraindítás") {
            overheated = false
            refresh()
            link.resume()
        })
        panel.visibility = View.VISIBLE
    }

    // Le van-e téve a második ujj a második kijelzőn (csippentés).
    private var secondFinger = false

    /**
     * Az első két ujj mozgását egy az egyben továbbítjuk a második kijelzőre (a második ujjal pl. a
     * Térkép csippentéssel nagyítható). A második ujj abba az ablakba megy, ahol az első van.
     */
    private fun onSurfaceTouch(event: MotionEvent): Boolean {
        val masked = event.actionMasked
        if (masked == MotionEvent.ACTION_DOWN) {
            showButtons()
            secondFinger = false
        }
        // A harmadik és további ujjakat figyelmen kívül hagyjuk.
        if ((masked == MotionEvent.ACTION_POINTER_DOWN || masked == MotionEvent.ACTION_POINTER_UP) &&
            event.actionIndex > 1
        ) return true
        val first = link.toDisplay(event.getX(0), event.getY(0), clamp = true) ?: return false
        val second = if (event.pointerCount > 1) link.toDisplayIn(first.slot, event.getX(1), event.getY(1)) else null
        when (masked) {
            MotionEvent.ACTION_DOWN -> {
                EventLog.log("Érintés: %.0f, %.0f".format(first.x, first.y))
                link.send { touch(MotionEvent.ACTION_DOWN, first.x, first.y, first.slot) }
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (second != null && !secondFinger) {
                secondFinger = true
                link.send { twoFingers(MotionEvent.ACTION_POINTER_DOWN, first.x, first.y, second.x, second.y, first.slot) }
            }
            MotionEvent.ACTION_MOVE -> if (secondFinger && second != null) {
                link.send { twoFingers(MotionEvent.ACTION_MOVE, first.x, first.y, second.x, second.y, first.slot) }
            } else {
                link.send { touch(MotionEvent.ACTION_MOVE, first.x, first.y, first.slot) }
            }
            MotionEvent.ACTION_POINTER_UP -> if (secondFinger && second != null) {
                secondFinger = false
                link.send { twoFingers(MotionEvent.ACTION_POINTER_UP, first.x, first.y, second.x, second.y, first.slot) }
                // Ha az első ujj emelkedett fel, a megmaradt (második) ujj lesz az első.
                if (event.actionIndex == 0) {
                    link.send { touch(MotionEvent.ACTION_MOVE, second.x, second.y, first.slot) }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                secondFinger = false
                link.send { touch(MotionEvent.ACTION_UP, first.x, first.y, first.slot) }
            }
        }
        return true
    }

    /**
     * Mi fusson a második kijelzőn (mint az [AppPickerScreen]): egy videós app teljes képernyőn, vagy
     * a Térkép mellette. Ha már fut egy videós app, a Térkép mellé nyílik; különben (vagy ha a
     * Térkép már látszik) megkérdezzük, mi legyen mellette ([besideMap]).
     */
    private fun showPicker(besideMap: Boolean = false) {
        val pm = packageManager
        openList(if (besideMap) "Mi legyen a Térkép mellett?" else "Mi fusson az autón?")
        for (pkg in AppPickerScreen.order(this, withMap = !besideMap)) {
            val info = AppPickerScreen.installed(pm, pkg) ?: continue
            if (pkg == DisplayLink.MAPS) {
                addRow("Térkép", null, ImageView(this).apply { setImageDrawable(pm.getApplicationIcon(info)) }) {
                    if (CarSessionActions.addMapBesideCurrent(link)) hideList()
                    else showPicker(besideMap = true)
                }
                continue
            }
            addRow(
                pm.getApplicationLabel(info),
                AppPickerScreen.drmNote(pkg),
                ImageView(this).apply { setImageDrawable(pm.getApplicationIcon(info)) },
            ) {
                hideList()
                if (CarSessionActions.pick(link, pkg, besideMap)) showVideoList()
            }
        }
    }

    /** A telefonon tárolt videók (legújabb elöl); a kiválasztottat a Samsung Videólejátszó játssza le. */
    private fun showVideoList() {
        openList("Videók")
        if (!VideoStore.hasPermission(this)) {
            listItems.addView(text(20f).apply {
                text = "Engedélyezd a videók elérését a telefonon az AA Cast alkalmazásban."
            })
            return
        }
        thread {
            val videos = VideoStore.load(this, VIDEO_LIMIT)
            runOnUiThread {
                if (!listOpen) return@runOnUiThread
                if (videos.isEmpty()) listItems.addView(text(20f).apply { text = "Nem találtam videót a telefonon." })
                videos.forEach { video -> addVideoRow(video) }
            }
        }
    }

    private fun addVideoRow(video: VideoStore.Video) {
        val thumb = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        addRow(video.name, video.details, thumb) {
            hideList()
            link.play(video.uri)
        }
        // A bélyegkép utólag töltődik be, hogy a lista azonnal megjelenjen.
        thread {
            val bitmap = VideoStore.thumbnail(this, video.uri, THUMB_PX) ?: return@thread
            runOnUiThread { thumb.setImageBitmap(bitmap) }
        }
    }

    private fun openList(title: String) {
        listOpen = true
        listTitle.text = title
        listItems.removeAllViews()
        listOverlay.visibility = View.VISIBLE
    }

    private fun hideList() {
        listOpen = false
        listOverlay.visibility = View.GONE
    }

    private fun addRow(title: CharSequence, subtitle: String?, image: ImageView, onClick: () -> Unit) {
        val rowPx = (ROW_DP * resources.displayMetrics.density).toInt()
        listItems.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, PADDING_PX / 4, 0, PADDING_PX / 4)
            isClickable = true
            setOnClickListener { onClick() }
            addView(image, LinearLayout.LayoutParams(rowPx, rowPx))
            addView(LinearLayout(this@CarActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(PADDING_PX, 0, 0, 0)
                addView(text(22f).apply { text = title })
                subtitle?.let { addView(text(16f).apply { text = it; setTextColor(Color.LTGRAY) }) }
            })
        })
    }

    private fun showButtons() {
        val wasHidden = buttons.visibility != View.VISIBLE
        buttons.visibility = View.VISIBLE
        handler.removeCallbacks(hideButtons)
        handler.postDelayed(hideButtons, BUTTONS_HIDE_MS)
        if (wasHidden) updateArea()
    }

    /**
     * Amíg a gombsor látszik, a videó alatta fér el (különben takarná pl. a YouTube beállításait),
     * elrejtése után felnő a helyére. A Térkép a bal oldalon mindig teljes magasságú, a gombok
     * jobb felül vannak.
     */
    private fun updateArea() {
        val frame = surfaceSize ?: return
        if (buttons.visibility != View.VISIBLE) return link.setArea(frame)
        val view = Rect(frame).apply { top = minOf(bottom, PADDING_PX + buttonPx()) }
        link.setArea(frame, view)
    }

    private fun updateMovedBar() {
        val message = link.movedMessage
        movedText.text = message
        movedBar.visibility = if (message != null) View.VISIBLE else View.GONE
    }

    private fun showMessage(text: String) {
        messageView.text = text
        messageView.visibility = View.VISIBLE
        handler.removeCallbacks(hideMessage)
        handler.postDelayed(hideMessage, MESSAGE_MS)
    }

    private fun text(size: Float) = TextView(this).apply {
        setTextColor(Color.WHITE)
        textSize = size
    }

    private fun actionButton(title: String, onClick: () -> Unit) = Button(this).apply {
        text = title
        textSize = 20f
        setOnClickListener { onClick() }
    }

    private fun iconButton(res: Int, onClick: () -> Unit) = ImageButton(this).apply {
        setImageDrawable(requireNotNull(ContextCompat.getDrawable(this@CarActivity, res)).mutate())
        setColorFilter(Color.WHITE)
        setBackgroundColor(Color.TRANSPARENT)
        scaleType = ImageView.ScaleType.FIT_CENTER
        val pad = buttonPx() / 4
        setPadding(pad, pad, pad, pad)
        layoutParams = LinearLayout.LayoutParams(buttonPx(), buttonPx())
        setOnClickListener {
            showButtons()
            onClick()
        }
    }

    private fun buttonPx() = (BUTTON_DP * resources.displayMetrics.density).toInt()

    private companion object {
        const val BUTTON_DP = 44
        const val BUTTONS_HIDE_MS = 10_000L
        const val ROW_DP = 64
        const val PADDING_PX = 32
        const val THUMB_PX = 160
        const val VIDEO_LIMIT = 50
        const val MESSAGE_MS = 4000L
        const val SURFACE_SETTLE_MS = 300L
    }
}
