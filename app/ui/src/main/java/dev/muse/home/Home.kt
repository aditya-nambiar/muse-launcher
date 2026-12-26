package dev.muse.home

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Typeface
import android.provider.AlarmClock
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextClock

private fun HomePanel.tile(name: String, icon: String?, size: Int, onTap: () -> Unit) =
    column().apply {
        gravity = Gravity.CENTER
        contentDescription = name
        if (icon != null) {
            addView(glyph(icon,size))
            gap(4)
        }
        put(text(name,if (size == 19) 12 else 14).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        })
        setOnClickListener { onTap() }
    }

private fun HomePanel.clock(pattern: String, format24: String, size: Int, weight: Int) =
    TextClock(host).apply {
        format12Hour = pattern
        format24Hour = format24
        typeface = Typeface.create(font,weight,false)
        fontVariationSettings = "'wght' $weight"
        setTextColor(ink)
        textSize = size.toFloat()
        letterSpacing = if (size > 20) -.065f else -.01f
        gravity = Gravity.CENTER
        includeFontPadding = false
    }

private fun HomePanel.collectionsHeader(): View {
    val header = row()
    val title = caption("Collections")
    header.flex(title,48)
    var x = 0f
    var y = 0f
    val location = IntArray(2)
    title.setOnClickListener { drawer(false) }
    title.setOnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x = event.rawX
                y = event.rawY
                getLocationOnScreen(location)
                view.parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_UP -> {
                view.parent.requestDisallowInterceptTouchEvent(false)
                val dx = (event.rawX-x)/density
                val dy = (event.rawY-y)/density
                if (drawerSwipe((y-location[1])/density,height/density,navInset/density,dx,dy)
                    || (kotlin.math.abs(dx)<8 && kotlin.math.abs(dy)<8)) view.performClick()
            }
            MotionEvent.ACTION_CANCEL -> view.parent.requestDisallowInterceptTouchEvent(false)
        }
        true
    }
    header.put(sectionLink("All apps") { drawer(false) },83,48)
    return header
}

private fun HomePanel.sectionLink(label: String, action: () -> Unit) = row().apply {
    gravity = Gravity.CENTER_VERTICAL or Gravity.END
    put(text(label,13,muted,500),WRAP)
    gap(3)
    addView(glyph("ChevronRight",15,muted))
    setOnClickListener { action() }
}

private fun HomePanel.spaceTile(name: String, icon: String, active: Boolean, action: () -> Unit) =
    row().apply {
        pad(13,6)
        minimumHeight = dp(52)
        background = box(if (active) 0xff302b4b.toInt() else 0xff1c1e2b.toInt(),17)
        addView(glyph(icon,19,accent))
        gap(10)
        flex(text(name,14,ink,500).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        isSelected = active
        setOnClickListener { action() }
        setOnLongClickListener { spacesEditor(); true }
    }

private fun HomePanel.clockFace() = column().apply {
    put(clock("h:mm","HH:mm",62,225),h=74)
    put(clock("EEEE, MMMM d","EEEE, MMMM d",15,450),h=22)
}

private fun HomePanel.openClock() {
    // Use the phone's alarm handler to identify Clock, then open its normal entry point.
    val alarms = Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val pm = host.packageManager
    val pkg = alarms.resolveActivity(pm)?.packageName ?: return notice("No clock app available")
    val intent = pm.getLaunchIntentForPackage(pkg) ?: alarms
    host.guardLaunch(pkg,"Clock") {
        try {
            host.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            notice("No clock app available")
        } catch (_: SecurityException) {
            notice("Couldn't open Clock")
        }
    }
}

// Draw immediately on process start. Loading profile apps can take several frames.
internal fun HomePanel.startingHome() = column().apply {
    pad(24)
    put(clockFace(),top=6)
}

fun HomePanel.home() = renderHome(0)

// Preserve the page on an in-place notification redraw, but start each Home visit at the briefing.
internal fun HomePanel.renderHome(offset: Int) {
    if (!prefs.loaded) return
    spacePageOffset = 0
    val c = column()
    c.pad(24)
    val time = clockFace()
    time.setOnClickListener { openClock() }
    time.setOnLongClickListener { edit(); true }
    val count = pendingMessages().size
    // Keep the clock centred whether or not the pending shortcut is visible.
    val heading = FrameLayout(host)
    heading.addView(time,FrameLayout.LayoutParams(FILL,WRAP))
    fun clockSide(gravity: Int) = FrameLayout.LayoutParams(dp(48),dp(48),gravity or Gravity.TOP).apply {
        topMargin = dp(13)
    }
    val update = homeSnapshot()
    val spaceMode = briefing.spaceMode
    val weather = homeWeather()
    displayedWeather = weather
    val compact = briefing.dashboardTarget
    val expandedWeather = weather?.takeIf { update == null && compact != null }
    if (expandedWeather == null) heading.addView(weatherShortcut(weather),clockSide(Gravity.START))
    if (count > 0) {
        val noun = if (count == 1) "notification" else "notifications"
        val pending = iconButton("Clock","Pending $count $noun") {
            if (!inboxOpen) messageInbox(true)
        }
        val inset = dp(15)
        pending.setPadding(inset,inset,inset,inset)
        heading.addView(pending,clockSide(Gravity.END))
    }
    c.put(heading,top=6)
    wasDefault = isHomeApp()
    displayedSnapshot = update
    displayedDate = java.time.LocalDate.now()
    trackExpiry(update,displayedWeather)
    if (!wasDefault || update != null) c.gap(8)
    else if (!spaceMode && expandedWeather == null) c.gap(24)
    if (!wasDefault) c.put(button("Set as Home",true,::chooseHome))
    val widget = briefing.view()
    if (!spaceMode && compact == null && update == null) {
        val badge = row()
        badge.gravity = Gravity.CENTER
        badge.addView(glyph("AudioLines",20,accent))
        badge.gap(6)
        badge.put(text(if (museApp() == null) "Set up Muse" else "Open Muse",16,accent,650),WRAP)
        badge.setOnClickListener { openMuse() }
        c.put(badge,h=48)
        if (widget != null) c.put(widget,h=briefing.height)
    }

    // Center the Space or quiet weather without moving the controls below it.
    if (spaceMode || expandedWeather != null) {
        val gap = if (widget != null) 3 else 12
        c.put(View(host),h=gap,weight=1f)
        when {
            expandedWeather != null -> c.put(weatherCard(expandedWeather))
            widget != null -> c.put(spacePager(widget,offset))
            else -> c.put(button("Reconnect Space briefing",false,::briefingSetup))
        }
        c.put(View(host),h=gap,weight=1f)
    } else {
        c.put(View(host),h=0,weight=1f)
        if (update != null) c.put(updateCard(update,compact != null))
    }
    val picks = highlights()
    if (picks.isNotEmpty()) c.put(digestCard(picks),top=8)
    val header = row()
    header.flex(caption("Spaces").apply { setOnClickListener { spacesEditor() } },48)
    if (compact != null) header.put(sectionLink("Dashboard") { openDashboard(compact) }.apply {
        setOnLongClickListener { briefingSetup(); true }
    },98,48)
    header.put(sectionLink("All spaces",::openAllSpaces),94,48)
    c.put(header,top=if (spaceMode || compact == null || update != null || expandedWeather != null) 0 else 10)
    val direct = spaceShortcuts()
    val tiles = briefing.pinned.map { pin ->
        val active = !spaceMode && compact == null && pin.id !in direct && pin.id == briefing.selected
        spaceTile(pin.name,briefing.pinIcon(pin),active) { launchSpacePin(pin,direct[pin.id]) }
    } + prefs.spaces.map { space ->
        spaceTile(space.name,space.icon,false) { openSpace(space) }
    }
    if (tiles.isEmpty()) c.put(button("＋  Pin a Space") { spacesEditor() })
    tiles.chunked(2).forEachIndexed { i,pair ->
        val spaces = row()
        for ((index,item) in pair.withIndex()) {
            if (index != 0) spaces.gap(9)
            spaces.flex(item)
        }
        c.put(spaces,top=if (i == 0) 0 else 9)
    }
    c.put(collectionsHeader(),top=6)
    val groupRow = row()
    val wide = prefs.groups.size > 4
    prefs.groups.forEachIndexed { index,group ->
        val cell = tile(group.name,group.icon.takeIf { prefs.showIcons },22) { groupPage(index) }
        cell.setOnLongClickListener { groupEditor(index); true }
        if (wide) groupRow.put(cell,85,58) else groupRow.flex(cell,58)
    }
    if (prefs.groups.isEmpty()) groupRow.flex(button("＋  Add group") { groupEditor(-1) })
    c.put(if (wide) HorizontalScrollView(host).apply {
        addView(groupRow)
        isHorizontalScrollBarEnabled = false
    } else groupRow)
    val dock = row()
    val entries = prefs.dock.mapNotNull(::byId)
    if (entries.isEmpty()) {
        dock.flex(caption("Favorite apps"),48)
        dock.addView(iconButton("Plus","Choose favorite apps",::favorites))
        dock.setOnClickListener { favorites() }
    }
    if (entries.size == 1) dock.gravity = Gravity.CENTER
    entries.forEachIndexed { i,app ->
        if (i>0) dock.flex(View(host),1)
        val target = row()
        target.gravity = Gravity.CENTER
        target.background = box(surface,35)
        target.contentDescription = app.label
        target.addView(appIcon(app,38))
        target.setOnClickListener { open(app) }
        target.setOnLongClickListener { favorites(); true }
        dock.put(target,if (entries.size == 5 || resources.configuration.screenWidthDp < 340) 52 else 60,if (entries.size == 5 || resources.configuration.screenWidthDp < 340) 52 else 60)
    }
    c.put(dock,top=if (update == null) 20 else 12)
    val controls = row()
    val nativeAsk = briefing.askView()
    if (nativeAsk != null) {
        val appsButton = iconButton("Search","Search or ask") { drawer(true) }
        appsButton.background = box(surface,28)
        controls.put(appsButton,54,54)
        controls.gap(10)
        controls.flex(nativeAsk,60)
    } else {
        val search = row()
        search.pad(18)
        search.background = box(surface,32,line)
        search.addView(glyph("Search",20))
        search.gap(10)
        search.flex(text("Search or ask",16,muted))
        search.setOnClickListener { drawer(true) }
        controls.flex(search,60)
        controls.gap(10)
        val call = row()
        call.gravity = Gravity.CENTER
        call.background = box(accent,32)
        call.addView(glyph("AudioLines",22,bg))
        call.gap(7)
        val voice = museIntent(CALL) != null || (prefs.voiceShortcut.isNotEmpty() && byId(prefs.museId) != null)
        call.put(text(if (voice) "Call Muse" else "Muse",16,bg,650),WRAP)
        call.setOnClickListener { openMuse(voice) }
        call.setOnLongClickListener { museSetup(); true }
        controls.put(call,if (resources.configuration.screenWidthDp >= 370) 130 else 104,60)
    }
    c.put(controls,top=if (update == null) 20 else 12)
    c.gap(10)
    show(scroll(c))
    displayedPicks = picks
    displayedCount = count
}
