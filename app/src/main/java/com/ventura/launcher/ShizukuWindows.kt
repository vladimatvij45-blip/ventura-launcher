package com.ventura.launcher

import android.content.pm.PackageManager
import android.graphics.Rect
import rikka.shizuku.Shizuku

/**
 * Opens apps in freeform windows through Shizuku (shell-level access granted by the user,
 * e.g. via on-device Wireless debugging). Without Shizuku, Android ignores the windowing mode.
 */
object ShizukuWindows {
    const val REQUEST_CODE = 7001
    private const val WINDOWING_MODE_FREEFORM = 5

    data class Result(val ok: Boolean, val message: String, val output: String = "")

    private var settingsApplied = false

    fun isRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasPermission(): Boolean = runCatching {
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun isReady(): Boolean = isRunning() && hasPermission()

    fun requestPermission() {
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
    }

    /** Blocking: call from a background thread. Starts the app in a freeform window, then sizes it. */
    fun startFreeform(packageName: String, activityName: String, bounds: Rect): Result {
        val component = "$packageName/$activityName".replace("'", "")
        // Make sure system window/transition animations are on (open/close animations of the windows).
        val prefix = if (settingsApplied) "" else
            "settings put global enable_freeform_support 1; settings put global force_resizable_activities 1; " +
                "settings put global window_animation_scale 1.0; settings put global transition_animation_scale 1.0; " +
                "settings put global animator_duration_scale 1.0; "
        val result = exec("${prefix}am start -W --windowingMode $WINDOWING_MODE_FREEFORM -n '$component'")
        if (!result.ok) return result
        settingsApplied = true
        resize(packageName, bounds)
        return result
    }

    /** Best effort: find the task of [packageName] and resize it. Errors are ignored. Blocking. */
    fun resize(packageName: String, b: Rect) {
        val pkg = packageName.replace("'", "")
        val find = "tid=$(dumpsys activity recents | grep -m1 -E \"(A=([0-9]+:)?|cmp=)$pkg[ /]\" | " +
            "sed -n 's/.*#\\([0-9][0-9]*\\) .*/\\1/p'); "
        val cmd = find + "[ -n \"\$tid\" ] && (am task resize \$tid ${b.left} ${b.top} ${b.right} ${b.bottom} || " +
            "am task resize \$tid ${b.left},${b.top},${b.right},${b.bottom})"
        exec(cmd)
    }

    /** Blocking: collects window / focus / keyboard state for troubleshooting. */
    fun diagnose(): String {
        val cmd = "echo '== settings =='; " +
            "settings get global enable_freeform_support; settings get global force_resizable_activities; " +
            "getprop ro.build.version.release; getprop ro.product.model; " +
            "echo '== tasks =='; dumpsys activity recents | grep -E 'Recent #|Task\\{' | head -24; " +
            "echo '== focus =='; dumpsys window | grep -E 'mCurrentFocus|mFocusedApp|imeLayeringTarget|imeInputTarget|mInputMethodTarget|mImeControlTarget' | head -8; " +
            "echo '== keyboard =='; dumpsys input_method | grep -E 'mCurId|mCurFocusedWindow|mShowRequested|mInputShown|mCurAttribute' | head -8"
        val r = exec(cmd)
        return if (r.output.isNotBlank()) r.output else r.message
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
        Result(!failed, text.lineSequence().firstOrNull { it.isNotBlank() } ?: "exit $code", text)
    } catch (t: Throwable) {
        Result(false, t.javaClass.simpleName + ": " + (t.message ?: ""))
    }
}
