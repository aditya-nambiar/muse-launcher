package dev.muse.home

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Build
import android.util.SizeF
import android.os.Process
import android.view.View
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

// Independent of Kvaesitso's widget screen. Never adopt IDs owned by a different host.
private const val HOST_ID = 0x4D5553
private const val WIDGET = "briefingWidget"
private const val SPACE_BRIEFING = "spaceBriefingId"
private const val WIDGET_OFF = "homeWidgetOff"
internal const val SPACE = "SpaceWidgetReceiver"
internal const val ASK = "AskBarWidgetReceiver"
private const val ASK_ID = "askBarId"
private const val ASK_HEIGHT = 60
internal const val FEED = "FeedWidgetReceiver"
private fun Context.widgetPrefs() = getSharedPreferences("muse_widget_v1",Context.MODE_PRIVATE)
private const val PINS = "widgetPins"
private const val SELECTED = "selectedSpace"
private const val PIN_NAME = "pinName"
internal data class WidgetPin(val id: Int, val name: String)

private fun Context.primaryId() = widgetPrefs().getInt(WIDGET,AppWidgetManager.INVALID_APPWIDGET_ID)
private fun Context.pins(): List<WidgetPin> {
    val list = JSONArray(widgetPrefs().getString(PINS,"[]") ?: "[]")
    return List(list.length()) {
        val pin = list.getJSONObject(it)
        WidgetPin(pin.getInt("id"),pin.getString("name"))
    }
}
private fun Context.widgetId(): Int {
    if (widgetPrefs().getBoolean(WIDGET_OFF,false)) return 0
    val selected = widgetPrefs().getInt(SELECTED,0)
    val pins = pins()
    return primaryId().takeIf { it != 0 } ?: pins.find { it.id == selected }?.id
        ?: pins.firstOrNull()?.id ?: 0
}
// A dedicated binding overlays the previous layout. Don't re-use a pin, even at the five-Space limit.
private fun Context.spaceBriefingId() = widgetPrefs().getInt(SPACE_BRIEFING,0)
private fun Context.activeId() = spaceBriefingId().takeIf { it != 0 } ?: widgetId()
private fun Context.savedIds() = pins().mapTo(mutableSetOf()) { it.id }.apply {
    add(primaryId())
    add(spaceBriefingId())
    add(widgetPrefs().getInt(ASK_ID,0))
}
private fun Context.releaseUnused(host: AppWidgetHost, id: Int) {
    if (id != 0 && id !in savedIds() && id in host.appWidgetIds) host.deleteAppWidgetId(id)
}

// Restored preferences can outlive Android's widget database. A new allocation
// must not become an alias of a stale favorite or a previous Home layout.
internal fun Context.allocateDistinctId(allocate: () -> Int, release: (Int) -> Unit): Int {
    val reserved = savedIds()
    repeat(reserved.size + 1) {
        val next = allocate()
        check(next != AppWidgetManager.INVALID_APPWIDGET_ID)
        if (next !in reserved) return next
        release(next)
    }
    error("Could not allocate a distinct widget ID")
}

private fun Context.savePins(items: List<WidgetPin>, active: Int) {
    val array = JSONArray(items.map { JSONObject().put("id",it.id).put("name",it.name) })
    val editor = widgetPrefs().edit().putString(PINS,array.toString()).putInt(SELECTED,active)
    if (items.any { it.id == primaryId() }) editor.remove(WIDGET)
    editor.apply()
}
private fun AppWidgetProviderInfo.isMuse(kind: String) =
    kind in setOf(SPACE,FEED,ASK) && profile == Process.myUserHandle() &&
        provider.packageName == MUSE_PACKAGE && provider.className == "$MUSE_PACKAGE.widgets.$kind"

private fun Context.widgetWidth() = (resources.configuration.screenWidthDp - 48).coerceAtLeast(1)
private fun Context.askWidth() = (widgetWidth() - 64).coerceAtLeast(1)
private fun Context.bindOptions(height: Int, ask: Boolean) = Bundle().apply {
    val width = if (ask) askWidth() else widgetWidth()
    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,width)
    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,width)
    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,height)
    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,height)
    putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY,AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
    if (Build.VERSION.SDK_INT >= 31) {
        putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES,arrayListOf(SizeF(width.toFloat(),height.toFloat())))
    }
}

internal class Briefing(private val panel: HomePanel) {
    private val activity = panel.host
    private val manager = AppWidgetManager.getInstance(activity)
    // Keep the window configuration but isolate RemoteViews from the Activity's
    // AppCompat inflater. Its ImageView replacement rejects setImageBitmap.
    private val widgetContext = activity.createConfigurationContext(Configuration())

    // A bound widget can have no RemoteViews yet, e.g. after a provider restart.
    // Stay subscribed so a real snapshot automatically replaces the recovery view.
    private val widgets = object : AppWidgetHost(activity,HOST_ID) {
        override fun onCreateView(context: Context, appWidgetId: Int, info: AppWidgetProviderInfo) =
            object : AppWidgetHostView(context) {
                private fun recovery() = panel.button("Widget unavailable · Settings") {
                    when {
                        appWidgetId == askId -> panel.edit()
                        pinned.any { it.id == appWidgetId } -> panel.spacesEditor()
                        else -> panel.briefingSetup()
                    }
                }
                override fun getDefaultView(): View = recovery()
                override fun getErrorView(): View = recovery()
            }
    }
    private var listening = false
    private var displayedId = activity.activeId()

    private var displayedAsk = askId
    val askId get() = activity.widgetPrefs().getInt(ASK_ID,0)
    fun refreshNeeded() = displayedId != activity.activeId() || displayedAsk != askId
    fun removeAsk() {
        val old = askId
        activity.widgetPrefs().edit().remove(ASK_ID).apply()
        if (old in widgets.appWidgetIds) widgets.deleteAppWidgetId(old)
        if (!hasWidget() && askId == 0) stop()
        panel.home()
    }
    var dashboardTarget: String?
        get() = activity.widgetPrefs().getString("dashboardTarget",null)
        set(value) {
            activity.widgetPrefs().edit().putString("dashboardTarget",value).remove(WIDGET_OFF).apply()
            panel.home()
        }

    fun pinIcon(pin: WidgetPin): String {
        val chosen = activity.widgetPrefs().getString("icon." + pin.id,null)
        if (chosen != null && panel.glyphs.any { it.key == chosen }) return chosen
        val first = pin.name.trim().substringBefore(' ').trimEnd('s','S')
        return panel.glyphs.firstOrNull { it.name.equals(first,true) }?.key ?: "Sparkles"
    }
    fun setIcon(id: Int, icon: String) {
        activity.widgetPrefs().edit().putString("icon.$id",icon).apply()
    }
    val pinned get() = activity.pins()
    val selected get() = activity.widgetId()
    val primary get() = activity.primaryId()
    val hasPrimary get() = primary != 0
    val isOff get() = activity.widgetPrefs().getBoolean(WIDGET_OFF,false)
    val hasFeed get() = hasPrimary && manager.getAppWidgetInfo(primary)?.isMuse(FEED) == true
    val spaceMode get() = activity.spaceBriefingId() != 0
    val homeLabel: String get() = when {
        spaceMode -> "Space briefing"
        dashboardTarget != null -> "Briefing & requests"
        isOff -> "Off"
        hasFeed -> "Muse Feed"
        hasPrimary -> "Muse Space"
        else -> pinned.firstOrNull { it.id == selected }?.name ?: "Off"
    }
    val canPinCurrent get() = hasPrimary &&
        manager.getAppWidgetInfo(activity.primaryId())?.isMuse(SPACE) == true

    fun select(id: Int) {
        activity.widgetPrefs().edit().putInt(SELECTED,id).remove(WIDGET_OFF).apply()
        panel.home()
    }

    fun namePin(id: Int, name: String) {
        val items = pinned
        if (items.none { it.id == id } && items.size + panel.prefs.spaces.size >= MAX_PINS) return
        if (id == 0) return choose(SPACE,name)
        if (items.any { it.id == id }) {
            activity.savePins(items.map { if (it.id == id) it.copy(name=name) else it },selected)
        } else if (id == activity.primaryId() && canPinCurrent) {
            activity.savePins(items + WidgetPin(id,name),id)
        }
        panel.home()
    }

    fun unpin(id: Int) {
        val remaining = pinned.filterNot { it.id == id }
        if (remaining.size == pinned.size) return
        activity.getSharedPreferences("muse_space_shortcuts",0).edit().remove(id.toString()).apply()
        val prefs = activity.widgetPrefs()
        val edit = prefs.edit().remove("icon.$id")
        for (key in listOf("swipeLeft","swipeRight"))
            if (prefs.getInt(key,-1) == id) edit.remove(key)
        edit.apply()
        activity.savePins(remaining,if (selected == id) 0 else selected)
        if (id in widgets.appWidgetIds) widgets.deleteAppWidgetId(id)
        if (!hasWidget() && askId == 0) stop()
        panel.home()
    }

    fun hasWidget() = activity.activeId() != AppWidgetManager.INVALID_APPWIDGET_ID
    fun available(kind: String) = manager.getInstalledProvidersForPackage(
        MUSE_PACKAGE,Process.myUserHandle()
    ).any { it.isMuse(kind) }

    fun start() {
        if (!listening && (hasWidget() || askId != 0)) {
            listening = runCatching { widgets.startListening() }.isSuccess
        }
    }

    fun stop() {
        if (listening) widgets.stopListening()
        listening = false
    }

    private val spaceHeight get() = (regularHeight + 48).coerceIn(132,160)
    val height get() = if (spaceMode) spaceHeight else regularHeight.coerceIn(132,220)
    private val regularHeight get() = (activity.resources.configuration.screenHeightDp -
        (if (panel.wasDefault) 633 else 671) - ((pinned.size + panel.prefs.spaces.size - 1).coerceAtLeast(0)/2)*61)

    fun preview(id: Int) = render(id,false)
    fun pageWidget(id: Int) = render(id,false,spaceOnly=true)
    fun sidePin(left: Boolean): WidgetPin? {
        val key = if (left) "swipeLeft" else "swipeRight"
        val default = if (left) "Pending decisions" else "Health Dashboard"
        val pins = pinned
        val stored = activity.widgetPrefs().getInt(key,-1)
        return if (stored == -1) pins.singleOrNull { it.name.equals(default,true) }
            else pins.firstOrNull { it.id == stored }
    }
    fun selectSide(left: Boolean, id: Int) {
        val key = if (left) "swipeLeft" else "swipeRight"
        activity.widgetPrefs().edit().putInt(key,id).apply()
        panel.briefingSetup()
    }
    fun view(): View? {
        displayedId = activity.activeId()
        return when {
            spaceMode -> render(displayedId,false,spaceOnly=true)
            dashboardTarget == null -> render(displayedId,false)
            else -> null
        }
    }
    fun askView(): View? {
        displayedAsk = askId
        return render(displayedAsk,true)
    }
    @Suppress("DEPRECATION")
    private fun render(id: Int, ask: Boolean, spaceOnly: Boolean = false): View? {
        if (id == 0) return null
        return runCatching {
            val info = manager.getAppWidgetInfo(id) ?: return null
            if (ask && !info.isMuse(ASK)) return null
            if (!ask && !info.isMuse(SPACE) && (spaceOnly || !info.isMuse(FEED))) return null
            start()
            val widthDp = if (ask) activity.askWidth() else activity.widgetWidth()
            val heightDp = if (ask) ASK_HEIGHT else height
            widgets.createView(widgetContext,id,info).apply {
                if (Build.VERSION.SDK_INT >= 31) {
                    updateAppWidgetSize(Bundle(),arrayListOf(SizeF(widthDp.toFloat(),heightDp.toFloat())))
                } else {
                    updateAppWidgetSize(null,widthDp,heightDp,widthDp,heightDp)
                }
            }
        }.getOrNull()
    }

    // Removing the primary must never promote a favorite to a full widget.
    // The Ask Bar and pinned Space IDs belong to separate controls.
    fun turnOff() {
        val id = primary
        activity.widgetPrefs().edit().remove(WIDGET).remove("dashboardTarget")
            .putBoolean(WIDGET_OFF,true).apply()
        if (id != 0 && id != askId && pinned.none { it.id == id } && id in widgets.appWidgetIds)
            widgets.deleteAppWidgetId(id)
        if (askId == 0) stop()
        panel.home()
    }

    fun restorePrevious() {
        val old = activity.spaceBriefingId()
        activity.widgetPrefs().edit().remove(SPACE_BRIEFING).apply()
        activity.releaseUnused(widgets,old)
        if (!hasWidget() && askId == 0) stop()
        panel.home()
    }

    fun choose(kind: String, name: String = "", asBriefing: Boolean = false) {
        require(!asBriefing || (kind == SPACE && name.isEmpty()))
        val size = when {
            kind == ASK -> ASK_HEIGHT
            asBriefing -> spaceHeight
            else -> height
        }
        panel.home()
        activity.startActivity(Intent(activity,BriefingSetupActivity::class.java)
            .putExtra("kind",kind).putExtra(PIN_NAME,name)
            .putExtra(SPACE_BRIEFING,asBriefing).putExtra("heightDp",size))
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
            id = allocateDistinctId(widgets::allocateAppWidgetId,widgets::deleteAppWidgetId)
            val options = bindOptions(intent.getIntExtra("heightDp",180),kind == ASK)
            if (manager.bindAppWidgetIdIfAllowed(id,info.provider,options)) configure()
            else startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER,info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_OPTIONS,options),1)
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
        if (kind == SPACE && intent.getBooleanExtra(SPACE_BRIEFING,false)) {
            val old = spaceBriefingId()
            widgetPrefs().edit().putInt(SPACE_BRIEFING,id).apply()
            releaseUnused(widgets,old)
            finish()
            return
        }
        if (kind == ASK) {
            val old = widgetPrefs().getInt(ASK_ID,0)
            widgetPrefs().edit().putInt(ASK_ID,id).apply()
            if (old != id && old in widgets.appWidgetIds) widgets.deleteAppWidgetId(old)
            finish()
            return
        }
        val name = intent.getStringExtra(PIN_NAME).orEmpty()
        if (name.isNotBlank() && kind == SPACE) {
            val items = pins()
            val links = Settings(this).apply { load(emptyList()) }.spaces
            if (items.size + links.size >= MAX_PINS) return cancel("Five Spaces already pinned")
            savePins(items + WidgetPin(id,name),id)
            finish()
            return
        }
        val old = primaryId()
        widgetPrefs().edit().putInt(WIDGET,id).remove(WIDGET_OFF).remove(SELECTED).remove("dashboardTarget").apply()
        if (old != id && old in widgets.appWidgetIds) widgets.deleteAppWidgetId(old)
        finish()
    }

    private fun cancel(reason: String? = null) {
        releaseUnused(widgets,id)
        if (reason != null) Toast.makeText(this,reason,Toast.LENGTH_LONG).show()
        finish()
    }
}
