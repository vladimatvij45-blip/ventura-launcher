package com.ventura.launcher

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Hosts real Android widgets on the desktop (add / configure / remove, persisted by id). */
class WidgetController(
    private val activity: ComponentActivity,
    private val prefs: SharedPreferences
) {
    private val manager: AppWidgetManager = AppWidgetManager.getInstance(activity)
    private val host = AppWidgetHost(activity, HOST_ID)
    private var pendingId = -1

    var ids by mutableStateOf(load())
        private set

    fun start() { runCatching { host.startListening() } }

    fun stop() { runCatching { host.stopListening() } }

    fun installed(): List<AppWidgetProviderInfo> = runCatching {
        manager.installedProviders.sortedBy { it.loadLabel(activity.packageManager).lowercase() }
    }.getOrDefault(emptyList())

    fun info(id: Int): AppWidgetProviderInfo? = runCatching { manager.getAppWidgetInfo(id) }.getOrNull()

    fun createView(context: Context, id: Int): View? {
        val info = info(id) ?: return null
        return runCatching { host.createView(context, id, info) }.getOrNull()
    }

    fun add(provider: AppWidgetProviderInfo) {
        val id = host.allocateAppWidgetId()
        pendingId = id
        if (manager.bindAppWidgetIdIfAllowed(id, provider.provider)) {
            afterBind(id)
        } else {
            val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider.provider)
            @Suppress("DEPRECATION")
            runCatching { activity.startActivityForResult(intent, REQ_BIND) }.onFailure { cancel() }
        }
    }

    /** Returns true if the result belonged to the widget flow. */
    fun onActivityResult(requestCode: Int, resultCode: Int): Boolean {
        when (requestCode) {
            REQ_BIND -> if (resultCode == Activity.RESULT_OK && pendingId != -1) afterBind(pendingId) else cancel()
            REQ_CONFIG -> if (resultCode == Activity.RESULT_OK && pendingId != -1) finish(pendingId) else cancel()
            else -> return false
        }
        return true
    }

    fun remove(id: Int) {
        runCatching { host.deleteAppWidgetId(id) }
        ids = ids - id
        save()
    }

    private fun afterBind(id: Int) {
        val info = info(id)
        if (info?.configure != null) {
            runCatching { host.startAppWidgetConfigureActivityForResult(activity, id, 0, REQ_CONFIG, null) }
                .onFailure { finish(id) }
        } else {
            finish(id)
        }
    }

    private fun finish(id: Int) {
        ids = ids + id
        save()
        pendingId = -1
    }

    private fun cancel() {
        if (pendingId != -1) runCatching { host.deleteAppWidgetId(pendingId) }
        pendingId = -1
    }

    private fun load(): List<Int> =
        prefs.getString(KEY_WIDGETS, null)?.split(',')?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()

    private fun save() {
        prefs.edit().putString(KEY_WIDGETS, ids.joinToString(",")).apply()
    }

    companion object {
        private const val HOST_ID = 4242
        private const val REQ_BIND = 9101
        private const val REQ_CONFIG = 9102
        private const val KEY_WIDGETS = "desktop_widget_ids"
    }
}
