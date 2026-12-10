package hu.tukor.aacast.shell

class ActivityStarter(private val displays: VirtualDisplays) {

    fun launch(slot: Int, component: String) = start(
        slot, "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-n", component,
    )

    fun play(uri: String, component: String) = start(
        DisplaySlot.VIDEO, "-a", "android.intent.action.VIEW", "-t", "video/*", "-d", uri, "-n", component,
    )

    fun openUrl(url: String, pkg: String) = start(
        DisplaySlot.VIDEO, "-a", "android.intent.action.VIEW", "-d", url, "-p", pkg,
    )

    private fun start(slot: Int, vararg intentArgs: String) {
        val displayId = displays.requireDisplayId(slot)
        val output = SystemAccess.exec(
            "am", "start", "--display", displayId.toString(), "-f", NEW_TASK_CLEAR_TASK, *intentArgs,
        ).trim()
        if (output.contains("Error")) throw IllegalStateException(output)
    }

    private companion object {
        const val NEW_TASK_CLEAR_TASK = "0x10008000"
    }
}
