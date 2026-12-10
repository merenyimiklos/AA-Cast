package hu.tukor.aacast

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import android.view.Display
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface

/**
 * A shell (fejlesztői) jogosultsággal futó szerver ([ShellServer]) szolgáltatása. Csak itt hozható létre
 * olyan második kijelző, amelyen más appok (pl. a YouTube) is elindíthatók, és csak innen
 * küldhetők rá érintések. Az app a [ShellClient]-en keresztül hívja.
 *
 * Két második kijelző lehet egyszerre: a videós appé ([VIDEO]) és a Térképé ([MAP]); a hívások
 * első paramétere mondja meg, melyikre vonatkoznak.
 */
class ShellService : Binder() {

    private val displayManager: DisplayManager = createDisplayManager()
    private val displays = arrayOfNulls<VirtualDisplay>(SLOTS)
    private var downTime = 0L

    private val inputManager: Any by lazy {
        val cls = try {
            Class.forName("android.hardware.input.InputManagerGlobal")
        } catch (_: ClassNotFoundException) {
            Class.forName("android.hardware.input.InputManager")
        }
        cls.getDeclaredMethod("getInstance").invoke(null)!!
    }
    private val injectMethod by lazy {
        inputManager.javaClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
    }
    private val setDisplayIdMethod by lazy {
        InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code !in FIRST_CODE..LAST_CODE) return super.onTransact(code, data, reply, flags)
        data.enforceInterface(DESCRIPTOR)
        try {
            when (code) {
                CREATE -> {
                    val slot = data.readInt()
                    val surface = readSurface(data)
                    val id = create(slot, surface, data.readInt(), data.readInt(), data.readInt())
                    reply?.writeNoException()
                    reply?.writeInt(id)
                    return true
                }
                SET_SURFACE -> {
                    val slot = data.readInt()
                    displays[slot]?.surface = readSurface(data)
                }
                RESIZE -> displays[data.readInt()]?.resize(data.readInt(), data.readInt(), data.readInt())
                LAUNCH -> launch(data.readInt(), data.readString().orEmpty())
                PLAY -> play(data.readString().orEmpty(), data.readString().orEmpty())
                OPEN_URL -> openUrl(data.readString().orEmpty(), data.readString().orEmpty())
                PANEL -> setPhonePanel(data.readInt() != 0)
                WAKE -> wake()
                SLEEP_REASON -> {
                    val reason = sleepReason()
                    reply?.writeNoException()
                    reply?.writeString(reason)
                    return true
                }
                DIAGNOSTICS -> {
                    val text = diagnostics()
                    reply?.writeNoException()
                    reply?.writeString(text)
                    return true
                }
                TASKS -> {
                    val tasks = rootTasks()
                    reply?.writeNoException()
                    reply?.writeInt(tasks.size)
                    tasks.forEach { task ->
                        reply?.writeInt(task.id)
                        reply?.writeInt(task.displayId)
                        reply?.writeStringList(task.packages)
                    }
                    return true
                }
                PROCESS_RUNNING -> {
                    val running = exec("pidof", data.readString().orEmpty()).isNotBlank()
                    reply?.writeNoException()
                    reply?.writeInt(if (running) 1 else 0)
                    return true
                }
                MOVE_TASK -> moveTask(data.readInt(), data.readInt())
                UNPARK -> {
                    val ok = unpark(data.readInt(), data.readString().orEmpty())
                    reply?.writeNoException()
                    reply?.writeInt(if (ok) 1 else 0)
                    return true
                }
                TOUCH -> touch(data.readInt(), data.readInt(), data.readFloat(), data.readFloat())
                TWO_FINGERS -> twoFingers(
                    data.readInt(), data.readInt(), data.readFloat(), data.readFloat(), data.readFloat(), data.readFloat(),
                )
                KEY -> key(data.readInt(), data.readInt())
                RELEASE -> {
                    val slot = data.readInt()
                    if (slot == ALL) releaseAll() else release(slot)
                }
            }
            reply?.writeNoException()
        } catch (t: Throwable) {
            reply?.writeException(IllegalStateException(t.toString()))
        }
        return true
    }

    private fun create(slot: Int, surface: Surface?, width: Int, height: Int, dpi: Int): Int {
        release(slot)
        val vd = displayManager.createVirtualDisplay("AA Cast $slot", width, height, dpi, surface, DISPLAY_FLAGS)
        displays[slot] = vd
        return vd.display.displayId
    }

    /**
     * Appot indít a második kijelzőn a pontos kezdőképernyőjével ([component], pl. "csomag/.Activity").
     * Csomagnévvel nem megy: sok app (Netflix, Saját fájlok) kezdőképernyője így nem található meg.
     * Új feladatként indítja, így nem a telefonon futó példányt veszi át.
     */
    private fun launch(slot: Int, component: String) = startActivity(
        slot, "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-n", component,
    )

    /** Videófájl megnyitása a megadott lejátszóval (pl. Samsung Videólejátszó) a videós kijelzőn. */
    private fun play(uri: String, component: String) = startActivity(
        VIDEO, "-a", "android.intent.action.VIEW", "-t", "video/*", "-d", uri, "-n", component,
    )

    /** Link (pl. YouTube-videó) megnyitása a megadott appal a videós kijelzőn. */
    private fun openUrl(url: String, pkg: String) = startActivity(
        VIDEO, "-a", "android.intent.action.VIEW", "-d", url, "-p", pkg,
    )

    /**
     * `am start` a második kijelzőre. Ha a kijelző már nem létezik vagy az indítás sikertelen,
     * kivételt dob, hogy az app újra létrehozhassa a kijelzőt, és a hiba a naplóba kerüljön.
     */
    private fun startActivity(slot: Int, vararg intentArgs: String) {
        val vd = displays[slot]
        if (vd == null || !vd.display.isValid) throw IllegalStateException(NO_DISPLAY)
        val output = exec(
            "am", "start", "--display", vd.display.displayId.toString(), "-f", "0x10008000", *intentArgs,
        ).trim()
        if (output.contains("Error")) throw IllegalStateException(output)
    }

    /** Egy feladatcsoport (root task): melyik kijelzőn van, és mely appok feladatai vannak benne. */
    class RootTask(val id: Int, val displayId: Int, val packages: List<String>)

    private var directTasksFailed = false

    /**
     * Az összes feladatcsoport az összes kijelzőn. Közvetlenül a rendszertől kérdezzük; ha ez nem megy
     * (más Android-verzió), az `am stack list` kimenetéből olvassuk ki.
     */
    private fun rootTasks(): List<RootTask> {
        if (!directTasksFailed) {
            runCatching { return rootTasksDirect() }
                .onFailure {
                    directTasksFailed = true
                    System.err.println("rootTasks: $it")
                }
        }
        return rootTasksFromShell()
    }

    private fun rootTasksDirect(): List<RootTask> {
        val infos = taskManager.javaClass.getMethod("getAllRootTaskInfos").invoke(taskManager) as List<*>
        return infos.filterNotNull().map { info ->
            val cls = info.javaClass
            val names = cls.getField("childTaskNames").get(info) as? Array<*>
            RootTask(
                cls.getField("taskId").getInt(info),
                cls.getField("displayId").getInt(info),
                names.orEmpty().mapNotNull { (it as? String)?.substringBefore('/') },
            )
        }
    }

    private fun rootTasksFromShell(): List<RootTask> {
        val tasks = mutableListOf<RootTask>()
        var current: RootTask? = null
        for (line in exec("am", "stack", "list").lineSequence().map(String::trim)) {
            val root = ROOT_TASK_LINE.find(line)
            if (root != null) {
                current?.let(tasks::add)
                current = RootTask(root.groupValues[1].toInt(), root.groupValues[2].toInt(), mutableListOf())
                continue
            }
            val task = TASK_LINE.find(line) ?: continue
            (current?.packages as? MutableList)?.add(task.groupValues[1])
        }
        current?.let(tasks::add)
        return tasks
    }

    /** Egy (pl. a telefonra átkerült) feladatcsoport áthelyezése a második kijelzőre, az állapota megmarad. */
    private fun moveTask(slot: Int, taskId: Int) {
        val vd = displays[slot]
        if (vd == null || !vd.display.isValid) throw IllegalStateException(NO_DISPLAY)
        moveRootTaskToDisplay(taskId, vd.display.displayId)
    }

    /**
     * Lecsatlakozáskor / kijelző-elengedéskor a második kijelzőn futó appok ideiglenes helye.
     * A telefon kijelzőjére kerülnek (háttérbe), így az állapotuk megmarad; újracsatlakozáskor
     * [unpark] visszahozza őket.
     */
    private class ParkedTask(val taskId: Int, val packages: List<String>, val slot: Int)

    private val parkedTasks = mutableListOf<ParkedTask>()

    /** A [slot] kijelző összes (egyetlen appos) feladatát a telefonra teszi, majd megjegyzi. */
    private fun parkSlot(slot: Int) {
        val vd = displays[slot] ?: return
        if (!vd.display.isValid) return
        val displayId = vd.display.displayId
        parkedTasks.removeAll { it.slot == slot }
        for (task in rootTasks().filter { it.displayId == displayId }) {
            val pkgs = task.packages.distinct()
            // Osztott képernyő / több app: ne vigyük magunkkal idegen feladatokat.
            if (pkgs.size != 1) continue
            runCatching {
                moveRootTaskToDisplay(task.id, Display.DEFAULT_DISPLAY)
                moveTaskToBack(task.id)
                parkedTasks.add(ParkedTask(task.id, pkgs, slot))
                System.err.println("park: task ${task.id} (${pkgs[0]}) slot $slot -> telefon")
            }.onFailure { System.err.println("park sikertelen ${task.id}: $it") }
        }
    }

    /**
     * Parkolt (vagy a telefonon talált) app visszahozása a [slot] kijelzőre.
     * @return true, ha sikerült áthelyezni (nem kell újraindítani).
     */
    private fun unpark(slot: Int, pkg: String): Boolean {
        if (pkg.isEmpty()) return false
        val vd = displays[slot] ?: return false
        if (!vd.display.isValid) return false
        val target = vd.display.displayId
        val remembered = parkedTasks.filter { it.slot == slot && pkg in it.packages }
        parkedTasks.removeAll { it.slot == slot && pkg in it.packages }
        for (parked in remembered) {
            if (runCatching { moveRootTaskToDisplay(parked.taskId, target); true }.getOrDefault(false)) {
                System.err.println("unpark: task ${parked.taskId} ($pkg) -> kijelző #$target")
                return true
            }
        }
        // A jegyzék elavult lehet (szerver újraindult): keressük a csomagot a telefonon.
        val ourDisplays = displays.mapNotNull { it?.takeIf { d -> d.display.isValid }?.display?.displayId }.toSet()
        val elsewhere = rootTasks().firstOrNull { task ->
            task.displayId !in ourDisplays &&
                pkg in task.packages &&
                task.packages.distinct().all { it == pkg }
        } ?: return false
        return runCatching {
            moveRootTaskToDisplay(elsewhere.id, target)
            System.err.println("unpark (keresés): task ${elsewhere.id} ($pkg) -> kijelző #$target")
            true
        }.getOrDefault(false)
    }

    private fun moveRootTaskToDisplay(taskId: Int, displayId: Int) {
        runCatching {
            taskManager.javaClass
                .getMethod("moveRootTaskToDisplay", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .invoke(taskManager, taskId, displayId)
        }.onFailure {
            val output = exec("am", "display", "move-stack", taskId.toString(), displayId.toString()).trim()
            if (output.contains("Error") || output.contains("Exception")) throw IllegalStateException(output.ifEmpty { it.toString() })
        }
    }

    /** A telefonra parkolt feladat ne ugorjon előtérbe (ha a rendszer engedi). */
    private fun moveTaskToBack(taskId: Int) {
        runCatching {
            taskManager.javaClass.getMethod("moveTaskToBack", Int::class.javaPrimitiveType)
                .invoke(taskManager, taskId)
        }.recoverCatching {
            taskManager.javaClass
                .getMethod("moveTaskToBack", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                .invoke(taskManager, taskId, false)
        }
    }

    private val taskManager: Any by lazy {
        Class.forName("android.app.IActivityTaskManager\$Stub").getMethod("asInterface", IBinder::class.java)
            .invoke(null, systemService("activity_task"))!!
    }

    private fun systemService(name: String) = Class.forName("android.os.ServiceManager")
        .getMethod("getService", String::class.java).invoke(null, name) as IBinder

    /**
     * Parancs futtatása, a kimenet visszaadása. A stderr a stdout-ba van irányítva, így egyetlen
     * folyamot olvasunk: ha külön olvasnánk őket, a teli stderr-puffer a folyamatot (és minket) blokkolná.
     */
    private fun exec(vararg cmd: String): String {
        val process = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        return output
    }

    /**
     * A telefon saját kijelzőjének panelje be/ki, miközben a rendszer ébren marad (mint a scrcpy-ban).
     * Így a második kijelző tovább fut, a telefon kijelzője viszont sötét.
     */
    private fun setPhonePanel(on: Boolean) {
        val setMode = Class.forName("android.view.SurfaceControl")
            .getMethod("setDisplayPowerMode", IBinder::class.java, Int::class.javaPrimitiveType)
        val mode = if (on) POWER_MODE_NORMAL else POWER_MODE_OFF
        physicalDisplayTokens().forEach { setMode.invoke(null, it, mode) }
        if (!on) keepAwake()
    }

    private var lastKeepAwake = 0L

    /**
     * Amíg a panel sötét, a rendszer nem alhat el. Lezárt telefonon a lezárási képernyő kb. 5 mp
     * után időtúllépéssel elaltatja, és ezt az app ébrentartása (wake lock) nem akadályozza meg:
     * a rendszer a háttérben lévő appokét letilthatja. Ezért innen, shell-joggal felhasználói
     * aktivitást jelzünk, ami az időtúllépést újraindítja. Az app a panelt sűrűn sötétíti, ez
     * minden hívásnál ide fut; másodpercenként egyszer elég.
     */
    fun keepAwake() {
        val now = SystemClock.uptimeMillis()
        if (now - lastKeepAwake < KEEP_AWAKE_MS) return
        lastKeepAwake = now
        runCatching {
            when (userActivityMethod.parameterTypes.size) {
                4 -> userActivityMethod.invoke(powerManager, Display.DEFAULT_DISPLAY, now, USER_ACTIVITY_EVENT_OTHER, 0)
                else -> userActivityMethod.invoke(powerManager, now, USER_ACTIVITY_EVENT_OTHER, 0)
            }
        }.onFailure { if (!keepAwakeFailed) System.err.println("keepAwake: $it") }
            .onFailure { keepAwakeFailed = true }
    }

    private var keepAwakeFailed = false

    private val powerManager: Any by lazy {
        Class.forName("android.os.IPowerManager\$Stub").getMethod("asInterface", IBinder::class.java)
            .invoke(null, systemService(Context.POWER_SERVICE))!!
    }
    private val userActivityMethod by lazy {
        powerManager.javaClass.methods.first { it.name == "userActivity" && it.parameterTypes.size in 3..4 }
    }

    /** A fizikai kijelzők azonosítói. Android 14-től a DisplayControl a services.jar-ban van. */
    private val physicalDisplayTokens: () -> List<IBinder> by lazy {
        val factory = Class.forName("com.android.internal.os.ClassLoaderFactory")
        val loader = factory.getDeclaredMethod(
            "createClassLoader", String::class.java, String::class.java, String::class.java,
            ClassLoader::class.java, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, String::class.java,
        ).invoke(null, "/system/framework/services.jar", null, null, ClassLoader.getSystemClassLoader(), 0, true, null)
            as ClassLoader
        val control = loader.loadClass("com.android.server.display.DisplayControl")
        Runtime::class.java.getDeclaredMethod("loadLibrary0", Class::class.java, String::class.java)
            .apply { isAccessible = true }.invoke(Runtime.getRuntime(), control, "android_servers")
        val ids = control.getMethod("getPhysicalDisplayIds")
        val token = control.getMethod("getPhysicalDisplayToken", Long::class.javaPrimitiveType)
        val get: () -> List<IBinder> = { (ids.invoke(null) as LongArray).map { token.invoke(null, it) as IBinder } }
        get
    }

    /**
     * Android Auto hibakeresés: a rendszernaplóból (amit csak shell-joggal lehet olvasni) kigyűjti az
     * Android Auto döntéseit a saját appjainkról, a beállítás-változásokat és a kapcsolat eseményeit,
     * valamint a telepítési adatokat.
     */
    private fun diagnostics(): String {
        val out = StringBuilder()
        fun run(vararg cmd: String) = runCatching {
            exec(*cmd)
        }.getOrDefault("")

        out.appendLine("== Android Auto verzió")
        run("dumpsys", "package", AA_PACKAGE).lineSequence()
            .filter { it.contains("versionName=") || it.contains("lastUpdateTime=") }.take(2)
            .forEach { out.appendLine(it.trim()) }
        for (pkg in OUR_PACKAGES) {
            out.appendLine("== $pkg")
            run("dumpsys", "package", pkg).lineSequence()
                .filter { line -> DUMPSYS_KEYS.any { line.contains(it) } }.take(6)
                .forEach { out.appendLine(it.trim()) }
        }

        out.appendLine("== Android Auto napló")
        var last = ""
        run("logcat", "-d", "-v", "time").lineSequence()
            .filter { line -> LOG_PATTERNS.any { line.contains(it) } }
            .filter { line -> !line.contains("CAR.VALIDATOR") || OUR_PACKAGES.any { line.contains(it) } }
            .forEach { line ->
                // Az ismétlődő sorokat (pl. a beállítás-üzenetek tucatjait) csak egyszer írjuk ki.
                val message = line.substringAfter("): ", line)
                if (message != last) out.appendLine(line)
                last = message
            }
        return out.toString()
    }

    private fun touch(slot: Int, action: Int, x: Float, y: Float) {
        val id = displays[slot]?.display?.displayId ?: return
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downTime = now
        injectFingers(id, now, action, floatArrayOf(x, y))
    }

    /**
     * Két ujj (pl. csippentés a Térkép nagyításához). Az első ujjat előtte a [touch] teszi le
     * (ACTION_DOWN), és utána az emeli fel (ACTION_UP); itt csak a második ujj kerül le
     * (ACTION_POINTER_DOWN), mozog a kettő együtt (ACTION_MOVE), és emelkedik fel (ACTION_POINTER_UP).
     */
    private fun twoFingers(slot: Int, action: Int, x0: Float, y0: Float, x1: Float, y1: Float) {
        val id = displays[slot]?.display?.displayId ?: return
        val masked = when (action) {
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP ->
                action or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            else -> MotionEvent.ACTION_MOVE
        }
        injectFingers(id, SystemClock.uptimeMillis(), masked, floatArrayOf(x0, y0, x1, y1))
    }

    /** Érintés a megadott ujjakkal ([points]: x, y párok; az ujjak azonosítója a sorszámuk). */
    private fun injectFingers(displayId: Int, now: Long, action: Int, points: FloatArray) {
        val count = points.size / 2
        val properties = Array(count) { i ->
            MotionEvent.PointerProperties().apply {
                id = i
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(count) { i ->
            MotionEvent.PointerCoords().apply {
                x = points[2 * i]
                y = points[2 * i + 1]
                pressure = 1f
                size = 1f
            }
        }
        val event = MotionEvent.obtain(
            downTime, now, action, count, properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        inject(event, displayId)
        event.recycle()
    }

    private fun key(slot: Int, keyCode: Int) {
        val id = displays[slot]?.display?.displayId ?: return
        val now = SystemClock.uptimeMillis()
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val event = KeyEvent(now, now, action, keyCode, 0, 0, -1, 0, 0, InputDevice.SOURCE_KEYBOARD)
            inject(event, id)
        }
    }

    /**
     * A telefon felébresztése. Közvetlenül küldjük a gombnyomást: az `input` parancs elindítása
     * több száz ezredmásodperc, és addig az autón is áll a kép.
     */
    private fun wake() {
        runCatching {
            val now = SystemClock.uptimeMillis()
            for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                val event = KeyEvent(now, now, action, KeyEvent.KEYCODE_WAKEUP, 0, 0, -1, 0, 0, InputDevice.SOURCE_KEYBOARD)
                inject(event, Display.DEFAULT_DISPLAY)
            }
        }.onFailure {
            // Ugyanaz az exec-út: stderr összevonva, különben a teli pipe beragadhat.
            exec("input", "keyevent", "KEYCODE_WAKEUP")
        }
    }

    /**
     * Miért aludt el utoljára a telefon kijelzője (pl. "power_button", "timeout")? Csak a `dumpsys power`
     * mutatja meg, amit csak shell-joggal lehet olvasni. Üres, ha nem található.
     *
     * A telefon saját kijelzőcsoportjának (groupId: 0) okát olvassuk. A globális ok csak akkor frissül,
     * ha az egész rendszer elalszik; autós módban a második kijelzők (saját csoportjukban) ébren
     * vannak, így a globális egy régi értéken (pl. "timeout") ragadna, a bekapcsológombot sem mutatná.
     */
    private fun sleepReason(): String {
        val lines = exec("dumpsys", "power").lineSequence().map { it.trim() }.toList()
        val group = lines.indexOf("groupId: 0")
        if (group >= 0) {
            val code = lines.drop(group + 1).takeWhile { !it.startsWith("groupId:") }
                .firstOrNull { it.startsWith(GROUP_SLEEP_REASON_KEY) }
                ?.substringAfter(GROUP_SLEEP_REASON_KEY)?.trim()?.toIntOrNull()
            if (code != null) return SLEEP_REASON_NAMES.getOrElse(code) { "reason_$code" }
        }
        return SLEEP_REASON_KEYS.firstNotNullOfOrNull { key ->
            lines.firstOrNull { it.startsWith(key) }?.substringAfter(key)?.substringBefore(' ')?.trim()
        }.orEmpty()
    }

    private fun inject(event: InputEvent, displayId: Int) {
        setDisplayIdMethod.invoke(event, displayId)
        injectMethod.invoke(inputManager, event, INJECT_ASYNC)
    }

    /** Minden második kijelző leállítása (előtte az appok a telefonra parkolnak). */
    fun releaseAll() = displays.indices.forEach(::release)

    private fun release(slot: Int) {
        parkSlot(slot)
        displays[slot]?.release()
        displays[slot] = null
    }

    private fun readSurface(data: Parcel): Surface? =
        if (data.readInt() != 0) Surface.CREATOR.createFromParcel(data) else null

    /** Rendszerkörnyezet a shell folyamatban (ugyanígy, mint a scrcpy-ban). */
    private fun createDisplayManager(): DisplayManager {
        val at = Class.forName("android.app.ActivityThread")
        val thread = at.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        at.getDeclaredField("sCurrentActivityThread").apply { isAccessible = true }.set(null, thread)
        at.getDeclaredField("mSystemThread").apply { isAccessible = true }.setBoolean(thread, true)
        // A Samsung kijelzőkezelője (CompatSandbox) a ConfigurationController-t is használja.
        runCatching {
            val ccClass = Class.forName("android.app.ConfigurationController")
            val internal = Class.forName("android.app.ActivityThreadInternal")
            val cc = ccClass.getDeclaredConstructor(internal).apply { isAccessible = true }.newInstance(thread)
            ccClass.getDeclaredMethod("setConfiguration", Configuration::class.java)
                .apply { isAccessible = true }.invoke(cc, Configuration().apply { setToDefaults() })
            at.getDeclaredField("mConfigurationController").apply { isAccessible = true }.set(thread, cc)
        }
        val system = at.getDeclaredMethod("getSystemContext").invoke(thread) as Context
        val context = object : ContextWrapper(system) {
            override fun getPackageName() = "com.android.shell"
            override fun getOpPackageName() = "com.android.shell"
            override fun getApplicationContext(): Context = this
        }
        return DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }.newInstance(context)
    }

    companion object {
        const val DESCRIPTOR = "hu.tukor.aacast.IShellService"

        /** A videós app és a Térkép kijelzője; [ALL] a kijelzők leállításánál mindkettőt jelenti. */
        const val VIDEO = 0
        const val MAP = 1
        const val ALL = -1
        private const val SLOTS = 2

        const val CREATE = FIRST_CALL_TRANSACTION
        const val SET_SURFACE = FIRST_CALL_TRANSACTION + 1
        const val RESIZE = FIRST_CALL_TRANSACTION + 2
        const val LAUNCH = FIRST_CALL_TRANSACTION + 3
        const val TOUCH = FIRST_CALL_TRANSACTION + 4
        const val KEY = FIRST_CALL_TRANSACTION + 5
        const val RELEASE = FIRST_CALL_TRANSACTION + 6
        const val PLAY = FIRST_CALL_TRANSACTION + 7
        const val PANEL = FIRST_CALL_TRANSACTION + 8
        const val WAKE = FIRST_CALL_TRANSACTION + 9
        const val DIAGNOSTICS = FIRST_CALL_TRANSACTION + 10
        const val SLEEP_REASON = FIRST_CALL_TRANSACTION + 11
        const val TASKS = FIRST_CALL_TRANSACTION + 12
        const val PROCESS_RUNNING = FIRST_CALL_TRANSACTION + 13
        const val MOVE_TASK = FIRST_CALL_TRANSACTION + 14
        const val UNPARK = FIRST_CALL_TRANSACTION + 15
        const val OPEN_URL = FIRST_CALL_TRANSACTION + 16
        const val TWO_FINGERS = FIRST_CALL_TRANSACTION + 17
        private const val FIRST_CODE = CREATE
        private const val LAST_CODE = TWO_FINGERS
        private val SLEEP_REASON_KEYS = listOf("mLastGlobalSleepReason=", "mLastSleepReason=")
        private const val GROUP_SLEEP_REASON_KEY = "mLastSleepReason="

        // PowerManager.GO_TO_SLEEP_REASON_* sorrendben (a kijelzőcsoport számként adja meg).
        private val SLEEP_REASON_NAMES = listOf(
            "application", "device_admin", "timeout", "lid_switch", "power_button", "hdmi", "sleep_button",
            "accessibility", "force_suspend", "inattentive", "quiescent", "display_group_removed",
            "display_groups_turned_off", "device_fold",
        )

        // Az `am stack list` sorai: "RootTask id=12 bounds=[…] displayId=0 userId=0" és
        // "taskId=12: com.google.android.youtube/….MainActivity bounds=[…] …".
        private val ROOT_TASK_LINE = Regex("""^RootTask id=(\d+)\b.*\bdisplayId=(-?\d+)""")
        private val TASK_LINE = Regex("""^taskId=\d+: ([^/\s]+)/""")

        private const val KEEP_AWAKE_MS = 1000L
        private const val USER_ACTIVITY_EVENT_OTHER = 0
        private const val POWER_MODE_OFF = 0
        private const val POWER_MODE_NORMAL = 2
        private const val AA_PACKAGE = "com.google.android.projection.gearhead"
        private val OUR_PACKAGES = listOf("hu.tukor.aacast", "hu.tukor.aamirror")
        private val DUMPSYS_KEYS = listOf(
            "versionName=", "versionCode=", "installerPackageName=", "initiatingPackageName=", "lastUpdateTime=",
        )
        private val LOG_PATTERNS = listOf(
            "CAR.VALIDATOR", "allow_unknown_sources", "Car connection state changed",
            "GH.ConnLoggerV2", "GH.WIRELESS.SETUP: State changed", "hu.tukor.aacast.car", "hu.tukor.aamirror.car",
        )

        const val NO_DISPLAY = "A második kijelző nem létezik"
        private const val INJECT_ASYNC = 0

        // PUBLIC | OWN_CONTENT_ONLY | SUPPORTS_TOUCH | DESTROY_CONTENT_ON_REMOVAL |
        // TRUSTED | OWN_DISPLAY_GROUP | ALWAYS_UNLOCKED | TOUCH_FEEDBACK_DISABLED | OWN_FOCUS.
        // ROTATES_WITH_CONTENT szándékosan nincs benne: álló tájolást kérő appok (pl. a YouTube a
        // teljes képernyőn kívül) különben elforgatnák a kijelzőt, és a kép oldalra dőlne.
        private const val DISPLAY_FLAGS = 1 or 8 or 64 or 256 or
            (1 shl 10) or (1 shl 11) or (1 shl 12) or (1 shl 13) or (1 shl 14)
    }
}
