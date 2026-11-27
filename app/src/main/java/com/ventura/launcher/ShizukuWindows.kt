package com.ventura.launcher

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/**
 * Opens apps in freeform windows through Shizuku (shell-level access granted by the user,
 * e.g. via on-device Wireless debugging). Without Shizuku, Android ignores the windowing mode.
 */
object ShizukuWindows {
    const val REQUEST_CODE = 7001
    private const val WINDOWING_MODE_FREEFORM = 5

    data class Result(val ok: Boolean, val message: String)

    private var settingsApplied = false

    fun isRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasPermission(): Boolean = runCatching {
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun isReady(): Boolean = isRunning() && hasPermission()

    fun requestPermission() {
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
    }

    /** Blocking: call from a background thread. */
    fun startFreeform(packageName: String, activityName: String): Result {
        val component = "$packageName/$activityName".replace("'", "")
        val prefix = if (settingsApplied) "" else
            "settings put global enable_freeform_support 1; settings put global force_resizable_activities 1; "
        val result = exec("${prefix}am start --windowingMode $WINDOWING_MODE_FREEFORM -n '$component'")
        if (result.ok) settingsApplied = true
        return result
    }

    private fun exec(command: String): Result = try {
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        method.isAccessible = true
        val process = method.invoke(null, *arrayOf<Any?>(arrayOf("sh", "-c", command), null, null)) as Process
        val out = process.inputStream.bufferedReader().readText()
        val err = process.errorStream.bufferedReader().readText()
        val code = process.waitFor()
        val text = (out + "\n" + err).trim()
        val failed = code != 0 || text.contains("Error", ignoreCase = true) || text.contains("Exception")
        Result(!failed, text.lineSequence().firstOrNull { it.isNotBlank() } ?: "exit $code")
    } catch (t: Throwable) {
        Result(false, t.javaClass.simpleName + ": " + (t.message ?: ""))
    }
}
