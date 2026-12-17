package dev.muse.home

import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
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
    val all = row()
    all.gravity = Gravity.CENTER_VERTICAL or Gravity.END
    all.put(text("All apps",13,muted,500),WRAP)
    all.addView(glyph("ChevronRight",15,muted))
    all.setOnClickListener { drawer(false) }
    header.put(all,97,48)
    return header
}

fun HomePanel.home() {
    if (!prefs.loaded) return
    val c = column()
    c.pad(24)
    val time = column()
    time.put(clock("h:mm","HH:mm",62,225),h=74)
    time.put(clock("EEEE, MMMM d","EEEE, MMMM d",15,450),h=22)
    time.setOnLongClickListener { edit(); true }
    c.put(time,top=6)
    wasDefault = isHomeApp()
    c.gap(if (wasDefault) 24 else 8)
    if (!wasDefault) c.put(button("Set as Home",true,::chooseHome))
    val badge = row()
    badge.gravity = Gravity.CENTER
    badge.addView(glyph("AudioLines",20,accent))
    badge.gap(6)
    badge.put(text(if (museApp() == null) "Set up Muse" else "Open Muse",16,accent,650),WRAP)
    badge.setOnClickListener { openMuse() }
    c.put(badge,h=48)
    val widget = briefing.view()
    if (widget != null) c.put(widget,h=briefing.height)
    else if (briefing.available(SPACE) || briefing.available(FEED) || briefing.hasWidget()) {
        c.put(button("Choose briefing widget") { briefingSetup() },top=8)
    }
    // Quiet mornings leave the daily controls anchored within thumb reach.
    c.put(View(host),h=18,weight=1f)
    val spaces = row()
    val pinned = prefs.spaces
    val snapshots = briefing.pinned
    val direct = spaceShortcuts()
    val count = snapshots.size + pinned.size
    if (count == 0) {
        spaces.flex(caption("Spaces"),48)
        spaces.addView(iconButton("Plus","Pin a Space",::spacesEditor))
        spaces.setOnClickListener { spacesEditor() }
    } else {
        val label = caption("Spaces")
        label.setOnClickListener { spacesEditor() }
        c.put(label,h=18)
    }
    snapshots.forEachIndexed { index,pin ->
        if (index > 0) spaces.gap(5)
        val active = pin.id !in direct && pin.id == briefing.selected
        val tab = text(pin.name,if (count > 4) 11 else 13,if (active) bg else ink,550).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(3),0,dp(3),0)
            background = box(if (active) accent else surface,15)
            isSelected = active
            setOnClickListener { launchSpacePin(pin,direct[pin.id]) }
            setOnLongClickListener { spacesEditor(); true }
        }
        spaces.flex(tab,56)
    }
    for ((index,space) in pinned.withIndex()) {
        if (index > 0 || snapshots.isNotEmpty()) spaces.gap(if (count > 3) 5 else 9)
        val cell = if (count > 3) tile(space.name,space.icon,19) { openSpace(space) }
        else row().apply {
            gravity = Gravity.CENTER
            addView(glyph(space.icon,16,accent))
            gap(5)
            put(text(space.name,14).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },WRAP)
            setOnClickListener { openSpace(space) }
        }
        cell.background = box(surface,15)
        cell.setOnLongClickListener { spacesEditor(); true }
        spaces.flex(cell,if (count > 3) 56 else 48)
    }
    c.put(spaces,top=8)
    c.put(collectionsHeader(),top=12)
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
    c.put(dock,top=20)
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
    c.put(controls,top=20)
    c.gap(10)
    show(scroll(c))
}
