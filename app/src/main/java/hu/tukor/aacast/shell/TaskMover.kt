package hu.tukor.aacast.shell

import android.view.Display

class TaskMover(private val displays: VirtualDisplays) {

    private class ParkedTask(val taskId: Int, val pkg: String, val slot: Int)

    private val parked = mutableListOf<ParkedTask>()
    private var reflectionFailed = false

    private val taskManager: Any by lazy {
        SystemAccess.serviceInterface("android.app.IActivityTaskManager", "activity_task")
    }

    fun rootTasks(): List<RootTask> {
        if (!reflectionFailed) {
            runCatching { return rootTasksByReflection() }
                .onFailure {
                    reflectionFailed = true
                    SystemAccess.log("rootTasks: $it")
                }
        }
        return rootTasksFromShell()
    }

    fun moveToSlot(slot: Int, taskId: Int) = moveToDisplay(taskId, displays.requireDisplayId(slot))

    fun park(slot: Int) {
        val displayId = displays.validDisplayId(slot) ?: return
        parked.removeAll { it.slot == slot }
        for (task in rootTasks().filter { it.displayId == displayId }) {
            val pkg = task.singleApp ?: continue
            runCatching {
                moveToDisplay(task.id, Display.DEFAULT_DISPLAY)
                moveToBack(task.id)
                parked += ParkedTask(task.id, pkg, slot)
                SystemAccess.log("park: task ${task.id} ($pkg) slot $slot -> telefon")
            }.onFailure { SystemAccess.log("park sikertelen ${task.id}: $it") }
        }
    }

    fun unpark(slot: Int, pkg: String): Boolean {
        if (pkg.isEmpty()) return false
        val target = displays.validDisplayId(slot) ?: return false
        val remembered = parked.filter { it.slot == slot && it.pkg == pkg }
        parked.removeAll(remembered)
        for (task in remembered) {
            if (tryMove(task.taskId, target)) {
                SystemAccess.log("unpark: task ${task.taskId} ($pkg) -> kijelző #$target")
                return true
            }
        }
        val ours = displays.validDisplayIds()
        val onPhone = rootTasks().firstOrNull { it.displayId !in ours && it.singleApp == pkg } ?: return false
        return tryMove(onPhone.id, target).also { moved ->
            if (moved) SystemAccess.log("unpark (keresés): task ${onPhone.id} ($pkg) -> kijelző #$target")
        }
    }

    private fun tryMove(taskId: Int, displayId: Int) = runCatching { moveToDisplay(taskId, displayId) }.isSuccess

    private fun rootTasksByReflection(): List<RootTask> {
        val infos = taskManager.javaClass.getMethod("getAllRootTaskInfos").invoke(taskManager) as List<*>
        return infos.filterNotNull().map { info ->
            val type = info.javaClass
            val names = type.getField("childTaskNames").get(info) as? Array<*>
            RootTask(
                type.getField("taskId").getInt(info),
                type.getField("displayId").getInt(info),
                names.orEmpty().mapNotNull { (it as? String)?.substringBefore('/') },
            )
        }
    }

    private fun rootTasksFromShell(): List<RootTask> {
        val tasks = mutableListOf<RootTask>()
        var packages = mutableListOf<String>()
        for (line in SystemAccess.exec("am", "stack", "list").lineSequence().map(String::trim)) {
            val root = ROOT_TASK_LINE.find(line)
            if (root != null) {
                packages = mutableListOf()
                tasks += RootTask(root.groupValues[1].toInt(), root.groupValues[2].toInt(), packages)
                continue
            }
            TASK_LINE.find(line)?.let { packages += it.groupValues[1] }
        }
        return tasks
    }

    private fun moveToDisplay(taskId: Int, displayId: Int) {
        runCatching {
            taskManager.javaClass
                .getMethod("moveRootTaskToDisplay", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .invoke(taskManager, taskId, displayId)
        }.onFailure { reflectionError ->
            val output = SystemAccess.exec("am", "display", "move-stack", taskId.toString(), displayId.toString()).trim()
            if (output.contains("Error") || output.contains("Exception")) {
                throw IllegalStateException(output.ifEmpty { reflectionError.toString() })
            }
        }
    }

    private fun moveToBack(taskId: Int) {
        runCatching {
            taskManager.javaClass.getMethod("moveTaskToBack", Int::class.javaPrimitiveType)
                .invoke(taskManager, taskId)
        }.recoverCatching {
            taskManager.javaClass
                .getMethod("moveTaskToBack", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                .invoke(taskManager, taskId, false)
        }
    }

    private companion object {
        val ROOT_TASK_LINE = Regex("""^RootTask id=(\d+)\b.*\bdisplayId=(-?\d+)""")
        val TASK_LINE = Regex("""^taskId=\d+: ([^/\s]+)/""")
    }
}
