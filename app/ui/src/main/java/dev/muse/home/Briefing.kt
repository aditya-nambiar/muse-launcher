package dev.muse.home

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.view.View
import android.widget.Toast

// Independent of Kvaesitso's widget screen. Never adopt IDs owned by a different host.
private const val HOST_ID = 0x4D5553
private const val WIDGET = "briefingWidget"
internal const val SPACE = "SpaceWidgetReceiver"
internal const val FEED = "FeedWidgetReceiver"
private fun Context.widgetPrefs() = getSharedPreferences("muse_widget_v1",Context.MODE_PRIVATE)
private fun Context.widgetId() = widgetPrefs().getInt(WIDGET,AppWidgetManager.INVALID_APPWIDGET_ID)
private fun AppWidgetProviderInfo.isMuse(kind: String) =
    kind in setOf(SPACE,FEED) && profile == Process.myUserHandle() &&
        provider.packageName == MUSE_PACKAGE && provider.className == "$MUSE_PACKAGE.widgets.$kind"

internal class Briefing(private val panel: HomePanel) {
    private val activity = panel.host
    private val manager = AppWidgetManager.getInstance(activity)
    private val widgets = AppWidgetHost(activity,HOST_ID)
    private var listening = false
    private var displayedId = activity.widgetId()

    fun refreshNeeded() = displayedId != activity.widgetId()
    fun hasWidget() = activity.widgetId() != AppWidgetManager.INVALID_APPWIDGET_ID
    fun available(kind: String) = manager.getInstalledProvidersForPackage(
        MUSE_PACKAGE,Process.myUserHandle()
    ).any { it.isMuse(kind) }

    fun start() {
        if (!listening && hasWidget()) {
            listening = runCatching { widgets.startListening() }.isSuccess
        }
    }

    fun stop() {
        if (listening) widgets.stopListening()
        listening = false
    }

    fun view(height: Int): View? {
        displayedId = activity.widgetId()
        if (!hasWidget()) return null
        return runCatching {
            val info = manager.getAppWidgetInfo(displayedId) ?: return null
            if (!info.isMuse(SPACE) && !info.isMuse(FEED)) return null
            start()
            widgets.createView(activity,displayedId,info).apply {
                val width = (resources.configuration.screenWidthDp - 48).coerceAtLeast(1)
                updateAppWidgetSize(null,width,height,width,height)
            }
        }.getOrNull()
    }

    fun remove() {
        val id = activity.widgetId()
        stop()
        activity.widgetPrefs().edit().remove(WIDGET).apply()
        if (id in widgets.appWidgetIds) widgets.deleteAppWidgetId(id)
        panel.home()
    }

    fun choose(kind: String) {
        panel.home()
        activity.startActivity(Intent(activity,BriefingSetupActivity::class.java).putExtra("kind",kind))
    }
}

// The system owns binding consent. Muse owns configuration and every RemoteViews tap.
@Suppress("DEPRECATION")
class BriefingSetupActivity : Activity() {
    private val widgets by lazy { AppWidgetHost(this,HOST_ID) }
    private val manager by lazy { AppWidgetManager.getInstance(this) }
    private val kind by lazy { intent.getStringExtra("kind").orEmpty() }
    private var id = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (state != null) {
            id = state.getInt(WIDGET)
            return
        }
        setup {
            val info = manager.getInstalledProvidersForPackage(MUSE_PACKAGE,Process.myUserHandle())
                .firstOrNull { it.isMuse(kind) }
                ?: return@setup cancel("That Muse widget isn't installed.")
            id = widgets.allocateAppWidgetId()
            if (manager.bindAppWidgetIdIfAllowed(id,info.provider)) configure()
            else startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER,info.provider),1)
        }
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putInt(WIDGET,id)
        super.onSaveInstanceState(state)
    }

    private fun setup(block: () -> Unit) {
        try { block() }
        catch (_: RuntimeException) { cancel("Couldn't add this Muse widget. Try again from Edit home.") }
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code,result,data)
        setup {
            if (result != RESULT_OK) cancel()
            else if (code == 1) configure()
            else if (code == 2) save()
            else cancel()
        }
    }

    private fun configure() {
        val info = manager.getAppWidgetInfo(id)
        if (info?.isMuse(kind) != true) return cancel("Widget unavailable")
        if (info.configure != null) widgets.startAppWidgetConfigureActivityForResult(this,id,0,2,null)
        else save()
    }

    private fun save() {
        if (manager.getAppWidgetInfo(id)?.isMuse(kind) != true) return cancel("Widget unavailable")
        val old = widgetId()
        widgetPrefs().edit().putInt(WIDGET,id).apply()
        if (old != id && old in widgets.appWidgetIds) widgets.deleteAppWidgetId(old)
        finish()
    }

    private fun cancel(reason: String? = null) {
        if (id != widgetId() && id in widgets.appWidgetIds) widgets.deleteAppWidgetId(id)
        if (reason != null) Toast.makeText(this,reason,Toast.LENGTH_LONG).show()
        finish()
    }
}
