package hu.tukor.aacast.shell

object SystemDiagnostics {

    private const val AA_PACKAGE = "com.google.android.projection.gearhead"
    private val OUR_PACKAGES = listOf("hu.tukor.aacast", "hu.tukor.aamirror")
    private val PACKAGE_KEYS = listOf(
        "versionName=", "versionCode=", "installerPackageName=", "initiatingPackageName=", "lastUpdateTime=",
    )
    private val LOG_PATTERNS = listOf(
        "CAR.VALIDATOR", "allow_unknown_sources", "Car connection state changed",
        "GH.ConnLoggerV2", "GH.WIRELESS.SETUP: State changed", "hu.tukor.aacast.car", "hu.tukor.aamirror.car",
    )

    fun report(): String = buildString {
        appendLine("== Android Auto verzió")
        packageInfo(AA_PACKAGE, listOf("versionName=", "lastUpdateTime="), limit = 2).forEach(::appendLine)
        for (pkg in OUR_PACKAGES) {
            appendLine("== $pkg")
            packageInfo(pkg, PACKAGE_KEYS, limit = 6).forEach(::appendLine)
        }
        appendLine("== Android Auto napló")
        androidAutoLog().forEach(::appendLine)
    }

    private fun packageInfo(pkg: String, keys: List<String>, limit: Int): List<String> =
        run("dumpsys", "package", pkg).lineSequence()
            .filter { line -> keys.any { line.contains(it) } }
            .take(limit)
            .map { it.trim() }
            .toList()

    private fun androidAutoLog(): List<String> {
        var previousMessage = ""
        return run("logcat", "-d", "-v", "time").lineSequence()
            .filter { line -> LOG_PATTERNS.any { line.contains(it) } }
            .filter { line -> !line.contains("CAR.VALIDATOR") || OUR_PACKAGES.any { line.contains(it) } }
            .filter { line ->
                val message = line.substringAfter("): ", line)
                (message != previousMessage).also { previousMessage = message }
            }
            .toList()
    }

    private fun run(vararg command: String) = runCatching { SystemAccess.exec(*command) }.getOrDefault("")
}
