package hu.tukor.aacast.car

import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import androidx.activity.OnBackPressedCallback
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
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.R
import hu.tukor.aacast.car.input.TemplateGestures
import hu.tukor.aacast.connection.ShellGate

class SecondScreen(carContext: CarContext) : Screen(carContext), CarController.Ui {

    private val handler = Handler(Looper.getMainLooper())
    private val controller = CarController(carContext, this)
    private val link get() = controller.link
    private val gestures = TemplateGestures(controller.link, handler)

    private var surfaceHeight = 0
    private var dpi = 0
    private var visibleArea: Rect? = null
    private val applyArea = Runnable { updateArea() }

    // Android Auto silently hides its buttons after about 10 seconds, so an own timer tracks that.
    private var controlsShown = true
    private val hideControls = Runnable {
        controlsShown = false
        updateArea()
    }

    private var shownState: ShellGate.State? = null
    private var picker: SurfacePicker? = null
    private val closePickerOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            picker?.close()
        }
    }

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(container: SurfaceContainer) {
            EventLog.log("Car display: ${container.width}×${container.height}, ${container.dpi} dpi")
            val surface = container.surface ?: return
            surfaceHeight = container.height
            dpi = container.dpi
            gestures.dpi = container.dpi
            link.setSurface(surface, container.width, container.height, container.dpi)
        }

        override fun onSurfaceDestroyed(container: SurfaceContainer) {
            EventLog.log("Car display gone")
            gestures.cancel()
            link.surfaceDestroyed()
        }

        override fun onVisibleAreaChanged(visibleArea: Rect) {
            this@SecondScreen.visibleArea = Rect(visibleArea)
            handler.removeCallbacks(applyArea)
            handler.postDelayed(applyArea, AREA_SETTLE_MS)
        }

        override fun onStableAreaChanged(stableArea: Rect) = Unit

        override fun onClick(x: Float, y: Float) {
            showControls()
            val picker = picker
            if (picker != null) picker.click(x, y) else gestures.click(x, y)
        }

        override fun onScroll(distanceX: Float, distanceY: Float) {
            val picker = picker
            if (picker != null) picker.scroll(distanceY) else gestures.scroll(distanceX, distanceY)
            showControls()
        }

        override fun onFling(velocityX: Float, velocityY: Float) {
            val picker = picker
            if (picker != null) picker.fling(velocityY) else gestures.fling(velocityX, velocityY)
            showControls()
        }

        override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
            showControls()
            if (picker == null) gestures.scale(focusX, focusY, scaleFactor)
        }
    }

    init {
        carContext.onBackPressedDispatcher.addCallback(this, closePickerOnBack)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                appManager().setSurfaceCallback(surfaceCallback)
                controller.start()
            }

            override fun onStart(owner: LifecycleOwner) {
                if (ShellGate.state() != shownState) invalidate()
                link.resetRecovery()
                showControls()
            }

            override fun onDestroy(owner: LifecycleOwner) {
                handler.removeCallbacksAndMessages(null)
                appManager().setSurfaceCallback(null)
                controller.release()
            }
        })
    }

    override fun onGetTemplate(): Template {
        val state = ShellGate.state()
        shownState = state
        if (state != ShellGate.State.READY) return setupTemplate(state)
        if (controller.overheated) return overheatTemplate()
        controller.openStartupLists(pickerOpen = picker != null)
        return if (link.appMoved) movedTemplate() else playerTemplate()
    }

    override fun requestSurface() {
        if (!isVisible()) return
        appManager().setSurfaceCallback(null)
        appManager().setSurfaceCallback(surfaceCallback)
    }

    override fun showMessage(text: String) {
        if (isVisible()) announce(text)
    }

    override fun announce(text: String) = CarToast.makeText(carContext, text, CarToast.LENGTH_LONG).show()

    override fun refresh() = invalidate()

    override fun onShellStateChanged() {
        if (ShellGate.state() != shownState) invalidate()
    }

    override fun onMovedChanged() {
        invalidate()
        if (link.appMoved) showControls()
    }

    override fun openPicker() {
        handler.post { showPicker() }
    }

    override fun openVideoList() {
        handler.post { screenManager.push(VideoListScreen(carContext) { uri -> link.play(uri) }) }
    }

    private fun playerTemplate(): Template {
        val actions = ActionStrip.Builder()
            .addAction(iconAction(R.drawable.ic_rewind) { controller.seekBack() })
            .addAction(iconAction(R.drawable.ic_play_pause) { controller.playPause() })
            .addAction(iconAction(R.drawable.ic_forward) { controller.seekForward() })
            .addAction(iconAction(R.drawable.ic_home) { controller.home() })
            .build()
        return navigationTemplate(actions)
    }

    private fun movedTemplate(): Template {
        val bringBack = Action.Builder()
            .setTitle(carContext.getString(R.string.bring_back))
            .setIcon(icon(R.drawable.ic_back))
            .setOnClickListener {
                showControls()
                controller.bringBack()
            }
            .build()
        val actions = ActionStrip.Builder()
            .addAction(bringBack)
            .addAction(iconAction(R.drawable.ic_home) { controller.home() })
            .build()
        return navigationTemplate(actions)
    }

    private fun navigationTemplate(actions: ActionStrip) = NavigationTemplate.Builder()
        .setActionStrip(actions)
        .setMapActionStrip(ActionStrip.Builder().addAction(Action.PAN).build())
        .build()

    @Suppress("DEPRECATION")
    private fun overheatTemplate(): Template = MessageTemplate.Builder(carContext.getString(R.string.car_overheated))
        .setTitle("AA Cast")
        .setHeaderAction(Action.APP_ICON)
        .addAction(textAction(carContext.getString(R.string.restart)) { controller.restartAfterOverheat() })
        .build()

    @Suppress("DEPRECATION")
    private fun setupTemplate(state: ShellGate.State): Template {
        val builder = MessageTemplate.Builder(ShellGate.carMessage(state))
            .setTitle("AA Cast")
            .setHeaderAction(Action.APP_ICON)
        if (state == ShellGate.State.FAILED) builder.addAction(textAction(carContext.getString(R.string.retry)) { ShellGate.ensureRunning() })
        return builder.build()
    }

    private fun showPicker() {
        if (picker != null) return
        val opened = SurfacePicker(carContext, controller, onClosed = ::closePicker)
        picker = opened
        closePickerOnBack.isEnabled = true
        link.showOverlay(opened.overlay)
    }

    private fun closePicker() {
        picker = null
        closePickerOnBack.isEnabled = false
        link.hideOverlay()
    }

    private fun showControls() {
        handler.removeCallbacks(hideControls)
        handler.postDelayed(hideControls, CONTROLS_HIDE_MS)
        if (!controlsShown) {
            controlsShown = true
            updateArea()
        }
    }

    private fun updateArea() {
        val visible = visibleArea ?: return
        if (!hasControlsBand(visible)) return link.setArea(visible)
        val frame = Rect(visible).apply { top = surfaceHeight - visible.bottom }
        link.setArea(frame, if (controlsShown) visible else frame)
    }

    private fun hasControlsBand(visible: Rect) =
        visible.top - (surfaceHeight - visible.bottom) > CONTROLS_MIN_DP * dpi / 160

    private fun isVisible() = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    private fun appManager() = carContext.getCarService(AppManager::class.java)

    private fun iconAction(iconRes: Int, onClick: () -> Unit) = Action.Builder()
        .setIcon(icon(iconRes))
        .setOnClickListener {
            showControls()
            onClick()
        }
        .build()

    private fun textAction(title: String, onClick: () -> Unit) = Action.Builder()
        .setTitle(title)
        .setOnClickListener { onClick() }
        .build()

    // Passed as a bitmap: with a resource id Android Auto would cache the icon.
    private fun icon(res: Int): CarIcon {
        val drawable = requireNotNull(ContextCompat.getDrawable(carContext, res)).mutate()
        drawable.setTint(Color.WHITE)
        return CarIcon.Builder(IconCompat.createWithBitmap(drawable.toBitmap(ICON_PX, ICON_PX))).build()
    }

    private companion object {
        const val AREA_SETTLE_MS = 300L
        const val CONTROLS_HIDE_MS = 10_000L
        const val CONTROLS_MIN_DP = 40
        const val ICON_PX = 96
    }
}
