package hu.tukor.aacast.car.display

import android.content.Context
import android.os.Handler
import android.os.SystemClock
import hu.tukor.aacast.EventLog
import hu.tukor.aacast.R
import hu.tukor.aacast.car.CarApps
import hu.tukor.aacast.connection.ShellClient
import hu.tukor.aacast.connection.ShellGate
import hu.tukor.aacast.shell.DisplaySlot
import hu.tukor.aacast.shell.RootTask
import kotlin.concurrent.thread

class AppWatchdog(private val context: Context, private val handler: Handler, private val host: Host) {

    interface Host {
        fun isShowing(): Boolean
        fun watchTargets(): List<Target>
        fun appLabel(pkg: String): String
        fun relaunch(slot: Int, pkg: String)
        fun bringBack()
        fun onMovedChanged()
        fun showMessage(text: String)
    }

    class Target(val pane: Pane, val displayId: Int, val pkg: String)

    class MovedApp(val slot: Int, val taskId: Int?, val movable: Boolean)

    private class PaneState {
        var seen = false
        var misses = 0
        var moved = false
        var movedTask: Int? = null
        var movable = false
        val restarts = ArrayDeque<Long>()

        fun reset() {
            seen = false
            misses = 0
            moved = false
            movedTask = null
        }
    }

    private class Observation(val target: Target, val here: Boolean, val elsewhere: RootTask?, val running: Boolean)

    private val states = Array(DisplaySlot.COUNT) { PaneState() }
    private var scheduled = false
    private var inFlight = false
    private var failureLogged = false
    private var released = false
    private var returnOnNextCheck = false
    private val tick = Runnable { check() }

    fun isMoved(slot: Int) = states[slot].moved

    fun anyMoved() = states.any { it.moved }

    fun reset(slot: Int) = states[slot].reset()

    fun forget(slot: Int): Boolean {
        val wasMoved = states[slot].moved
        states[slot].reset()
        states[slot].restarts.clear()
        return wasMoved
    }

    fun takeMovedApps(): List<MovedApp> = states.indices.filter { states[it].moved }.map { slot ->
        val state = states[slot]
        MovedApp(slot, state.movedTask, state.movable).also { state.reset() }
    }

    fun schedule() {
        if (scheduled || released) return
        scheduled = true
        handler.postDelayed(tick, INTERVAL_MS)
    }

    fun release() {
        released = true
        handler.removeCallbacks(tick)
    }

    fun onPhoneLocked() {
        if (released || !host.isShowing()) return
        if (anyMoved()) {
            EventLog.log("Phone locked: back to the car")
            host.bringBack()
            return
        }
        returnOnNextCheck = true
        if (inFlight) return
        handler.removeCallbacks(tick)
        check()
    }

    private fun check() {
        scheduled = false
        if (inFlight) return
        if (released || !host.isShowing()) {
            returnOnNextCheck = false
            return
        }
        val client = ShellGate.client
        val targets = host.watchTargets()
        if (client == null || targets.isEmpty()) {
            returnOnNextCheck = false
            return schedule()
        }
        inFlight = true
        thread(name = "AACast-watch") {
            val result = runCatching { observe(client, targets) }
            handler.post {
                inFlight = false
                if (released) return@post
                result.onSuccess(::apply).onFailure {
                    if (!failureLogged) EventLog.log("App watch error: $it")
                    failureLogged = true
                }
                schedule()
            }
        }
    }

    private fun observe(client: ShellClient, targets: List<Target>): List<Observation> {
        val tasks = client.rootTasks()
        val ourDisplays = targets.map { it.displayId }.toSet()
        return targets.map { target ->
            val pkg = target.pkg
            val here = tasks.any { it.displayId == target.displayId && pkg in it.packages }
            val elsewhere = if (here) null else tasks.firstOrNull { it.displayId !in ourDisplays && pkg in it.packages }
            val running = here || elsewhere != null || client.isProcessRunning(pkg)
            Observation(target, here, elsewhere, running)
        }
    }

    private fun apply(observations: List<Observation>) {
        val returning = returnOnNextCheck
        returnOnNextCheck = false
        var changed = false
        val current = host.watchTargets()
        for (observation in observations) {
            if (current.none { it.isSameAs(observation.target) }) continue
            changed = apply(observation, returning) || changed
        }
        if (returning && anyMoved()) {
            EventLog.log("Phone locked: back to the car")
            host.bringBack()
            return
        }
        if (changed) host.onMovedChanged()
    }

    private fun apply(observation: Observation, returning: Boolean): Boolean {
        val target = observation.target
        val state = states[target.pane.slot]
        if (observation.here) {
            state.seen = true
            state.misses = 0
            if (!state.moved) return false
            state.moved = false
            state.movedTask = null
            return true
        }
        if (!state.seen || state.moved) return false
        val elsewhere = observation.elsewhere
        if (++state.misses < MISSES_BEFORE_ACTION && !(returning && elsewhere != null)) return false
        when {
            elsewhere != null -> {
                markMoved(state, target, elsewhere, announce = !returning)
                return true
            }
            !observation.running -> restartAfterCrash(state, target)
            else -> {
                state.seen = false
                state.misses = 0
            }
        }
        return false
    }

    private fun markMoved(state: PaneState, target: Target, task: RootTask, announce: Boolean) {
        state.moved = true
        state.movedTask = task.id
        state.movable = task.singleApp == target.pkg
        EventLog.log("${target.pkg} moved to the phone (${target.pane.name}, display #${task.displayId})")
        if (announce) host.showMessage(context.getString(R.string.moved_to_phone, host.appLabel(target.pkg)))
    }

    private fun restartAfterCrash(state: PaneState, target: Target) {
        state.seen = false
        state.misses = 0
        val pkg = target.pkg
        val now = SystemClock.elapsedRealtime()
        while (state.restarts.isNotEmpty() && now - state.restarts.first() > RESTART_WINDOW_MS) state.restarts.removeFirst()
        val label = host.appLabel(pkg)
        if (state.restarts.size >= MAX_RESTARTS) {
            EventLog.log("$pkg stopped again, not relaunching (${target.pane.name})")
            host.showMessage(context.getString(R.string.app_keeps_crashing, label))
            return
        }
        if (pkg == CarApps.SAMSUNG_VIDEO) {
            EventLog.log("The video player stopped (${target.pane.name})")
            return
        }
        state.restarts.addLast(now)
        EventLog.log("$pkg stopped, relaunching (${target.pane.name})")
        host.showMessage(context.getString(R.string.app_restarting, label))
        host.relaunch(target.pane.slot, pkg)
    }

    private fun Target.isSameAs(other: Target) = pane === other.pane && displayId == other.displayId && pkg == other.pkg

    private companion object {
        const val INTERVAL_MS = 3000L
        const val MISSES_BEFORE_ACTION = 2
        const val MAX_RESTARTS = 2
        const val RESTART_WINDOW_MS = 120_000L
    }
}
