package dev.muse.home

import android.app.AlertDialog
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout

private fun HomePanel.option(parent: LinearLayout, icon: String, title: String, detail: String = "", action: () -> Unit) {
    val item = row()
    item.pad(4,12)
    item.minimumHeight = dp(62)
    item.addView(glyph(icon,23,accent))
    item.gap(14)
    val label = column()
    label.put(text(title,17,ink,500))
    if (detail.isNotEmpty()) label.put(text(detail,13,muted),top=4)
    item.flex(label)
    item.addView(glyph("ChevronRight",17,muted))
    item.setOnClickListener { action() }
    parent.put(item)
    parent.rule()
}

fun HomePanel.edit() {
    val c = page("Edit home",::home)
    c.put(caption("Home screen"))
    option(c,"CalendarDays","Home widget",briefing.homeLabel,::briefingSetup)
    if (!briefing.spaceMode && briefing.hasFeed && briefing.dashboardTarget == null) {
        option(c,"Minus","Remove Muse Feed","Keep favorite Spaces and the Ask Bar",briefing::turnOff)
    }
    option(c,"LayoutGrid","Favorite apps","Choose up to five dock shortcuts",::favorites)
    option(c,"Orbit","App groups","Choose names, icons and apps",::groupsEditor)
    option(c,"Lock","Distracting apps","Require math before opening selected apps",::distractionGroup)
    option(c,"Star","Favorite Spaces","Pin up to five Spaces",::spacesEditor)
    c.put(caption("Appearance"),top=18)
    option(c,"Palette","App icons",if (prefs.themedIcons) "Eclipse · Muted lavender" else "Original colours") {
        prefs.themedIcons = !prefs.themedIcons
        prefs.save()
        edit()
    }
    option(c,"LayoutGrid","Group icons",if (prefs.showIcons) "Shown" else "Hidden") {
        prefs.showIcons = !prefs.showIcons
        prefs.save()
        edit()
    }
    c.put(caption("Muse"),top=18)
    option(c,"AudioLines","Muse shortcuts",museApp()?.label ?: "Select the Muse app",::museSetup)
    if (briefing.askId != 0) option(c,"Mic","Remove Muse Ask Bar","Restore the search and Muse buttons") {
        briefing.removeAsk()
    } else if (briefing.available(ASK)) option(c,"Mic","Use Muse Ask Bar","Keep app search beside Muse’s own widget") {
        briefing.choose(ASK)
    }
    option(c,"Sparkles","Muse updates",if (host.hasUpdates()) "On · Stored on this phone" else "Off",::updateSettings)
    c.put(caption("System"),top=18)
    if (android.os.Build.VERSION.SDK_INT >= 35) option(c,"Moon","Notifications",
        if (host.essentialsActive()) "Essentials · On" else "Essentials · Off",::essentials)
    option(c,"House","Default home app",if (isHomeApp()) "Eclipse is Home" else "Set Eclipse as Home",::chooseHome)
    c.put(button("Done",true,::home),top=20)
}

fun HomePanel.museSetup() {
    val c = page("Muse shortcuts",::edit)
    val target = museApp()
    option(c,"AudioLines","Muse app",target?.label ?: "Select an installed app") {
        val list = page("Choose Muse app",::museSetup,false)
        val input = field("Search apps")
        list.put(input)
        appList(list,input,{ apps }) { app ->
            prefs.museId = app.id
            prefs.voiceShortcut = ""
            prefs.save()
            museSetup()
        }
    }
    if (museIntent(CALL) != null && prefs.voiceShortcut.isEmpty()) {
        option(c,"Phone","Call Muse","Use Muse’s voice action on Home") { openMuse(true) }
        option(c,"AudioLines","Open chat") { openMuse() }
    } else if (target != null) {
        c.put(caption("Voice shortcut"),top=22)
        val available = shortcuts(target).filterNot { it.id.startsWith("aura_space_") || it.id == "aura_identity_shortcut" }
        c.put(text(if (available.isEmpty())
            "No shortcuts available. Android may require setting this launcher as Home. You can still open the app."
            else "Only pick a shortcut that starts a Muse call. Otherwise leave this set to Open app.",14,muted),top=12)
        fun setShortcut(id: String) {
            prefs.voiceShortcut = id
            prefs.save()
            museSetup()
        }
        option(c,"Phone","Open app",if (prefs.voiceShortcut.isEmpty()) "Selected" else "") { setShortcut("") }
        available.forEach { shortcut ->
            option(c,"Mic",shortcut.shortLabel.toString(),
                if (prefs.voiceShortcut == shortcut.id) "Selected" else "") { setShortcut(shortcut.id) }
        }
        option(c,"Minus","Remove app selection") {
            prefs.museId = ""
            setShortcut("")
        }
    }
    c.put(button("Done",true,::home),top=18)
}

fun HomePanel.briefingSetup() {
    val c = page("Home widget",::edit)
    val space = briefing.available(SPACE)
    val feed = briefing.available(FEED)
    val shortcuts = pinnedSpaces()
    val compact = briefing.dashboardTarget
    val current = briefing.homeLabel
    c.put(caption("Current selection"))
    c.put(text(current,21,ink,600),top=6)
    if (space) option(c,"Orbit",if (briefing.spaceMode) "Change briefing Space" else "Space briefing",
        "Choose Muse Dash in Muse for a silent snapshot") {
        briefing.choose(SPACE,asBriefing=true)
    }
    if (briefing.spaceMode) {
        c.put(text(if (space) "Muse refreshes this widget. Tap it on Home to open the Space. Your chat schedule is separate."
            else "The Muse widget is unavailable. Reinstall Muse or restore your previous layout.",14,muted),top=10)
        c.put(caption("Swipe from briefing"),top=18)
        option(c,"ArrowLeft","Swipe left",briefing.sidePin(true)?.name ?: "Pending decisions") {
            chooseSide(true)
        }
        option(c,"ChevronRight","Swipe right",briefing.sidePin(false)?.name ?: "Off") {
            chooseSide(false)
        }
        option(c,"Sparkles","Compare notification briefing","Check the last update received by Eclipse",::updateSettings)
        c.put(button("Restore previous layout",false,briefing::restorePrevious),top=14)
        return
    }
    if (briefing.hasWidget() || compact != null) {
        val remove = when {
            compact != null -> "Turn off Home widget"
            briefing.hasFeed -> "Remove Muse Feed"
            briefing.hasPrimary -> "Remove Muse Space widget"
            else -> "Turn off Home widget"
        }
        c.put(button(remove,false,briefing::turnOff),top=12)
    }
    c.put(text("Favorite Spaces, the Ask Bar and notification highlights are separate.",14,muted),top=10)

    if (space || feed || briefing.hasPrimary || briefing.pinned.isNotEmpty()) {
        c.put(caption("Widgets"),top=22)
        if (compact != null && briefing.hasPrimary) option(c,"LayoutGrid","Restore full widget",
            if (briefing.hasFeed) "Muse Feed" else "Muse Space") { briefing.dashboardTarget = null }
        if (feed && !briefing.hasFeed) option(c,"ListChecks","Muse Feed","Show scheduled posts on Home") {
            briefing.choose(FEED)
        }
        if (space) option(c,"LayoutGrid",if (briefing.canPinCurrent) "Change Muse Space" else "Muse Space",
            "Choose a snapshot in Muse") { briefing.choose(SPACE) }
        if (!briefing.hasPrimary && briefing.pinned.isNotEmpty() && (briefing.isOff || compact != null)) {
            option(c,"Star","Favorite Space preview","Use the selected favorite as the Home widget") {
                briefing.dashboardTarget = null
            }
        }
    }
    if (shortcuts.isNotEmpty()) {
        c.put(caption("Compact dashboard"),top=20)
        c.put(text("Show today’s briefing on Home when Muse sends it. Choose the Space for the Dashboard shortcut.",14,muted),top=8)
        for (shortcut in shortcuts) {
            option(c,"Orbit",shortcut.longLabel?.toString() ?: shortcut.shortLabel.toString(),
                if (compact == shortcut.id) "Selected" else "") {
                briefing.dashboardTarget = shortcut.id
            }
        }
    } else if (space) {
        c.put(text("For a compact dashboard, use Add shortcut inside your Muse Space, then return here.",14,muted),top=16)
    }
    if (!space && !feed) {
        c.put(text("No Muse widgets found. Install Muse in your personal profile, then return here.",16,muted),top=16)
        c.put(button("Muse shortcuts",false,::museSetup),top=16)
    }
}

private fun HomePanel.chooseSide(left: Boolean) {
    val c = page(if (left) "Swipe left" else "Swipe right",::briefingSetup)
    val other = briefing.sidePin(!left)?.id
    if (left) option(c,"ListChecks","Pending decisions","Review in Muse Dash") {
        briefing.selectSide(true,0)
    } else option(c,"Minus","Off") { briefing.selectSide(false,0) }
    for (pin in briefing.pinned.filter { it.id != other }) {
        option(c,briefing.pinIcon(pin),pin.name,"Favorite Space") { briefing.selectSide(left,pin.id) }
    }
}

fun HomePanel.groupsEditor() {
    val c = page("App groups",::edit)
    prefs.groups.forEachIndexed { i,g ->
        option(c,g.icon,g.name,g.ids.size.toString() + " apps") { groupEditor(i) }
    }
    c.put(button("＋  Add group",true) { groupEditor(-1) },top=20)
}

private fun HomePanel.chooseIcon(cancel: () -> Unit, choose: (String) -> Unit) {
    val c = page("Choose icon",cancel,false)
    val query = field("Try gym, money or travel")
    c.put(query)
    val grid = GridLayout(host).apply { columnCount = 5 }
    val empty = text("No icons found",15,muted)
    c.put(empty,top=10)
    c.put(scroll(grid),h=0,weight=1f,top=8)
    fun render(q: String) {
        grid.removeAllViews()
        val matches = glyphs.search(q)
        empty.visibility = if (matches.isEmpty()) View.VISIBLE else View.GONE
        for (icon in matches) {
            val tile = column()
            tile.gravity = Gravity.CENTER
            tile.addView(glyph(icon.key,23))
            tile.gap(5)
            tile.put(text(icon.name,11).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            tile.setOnClickListener { choose(icon.key) }
            val lp = GridLayout.LayoutParams()
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED,GridLayout.FILL,1f)
            lp.width = 0
            lp.height = dp(70)
            grid.addView(tile,lp)
        }
    }
    query.watch { render(it) }
    render("")
}

private fun HomePanel.confirmRemoval(label: String, action: () -> Unit) {
    AlertDialog.Builder(host,android.R.style.Theme_Material_Dialog_Alert)
        .setTitle("Remove $label from Home?")
        .setNegativeButton("Cancel",null)
        .setPositiveButton("Remove") { _,_ -> action() }.show()
}

fun HomePanel.groupEditor(index: Int, draft: Group = prefs.groups.getOrNull(index) ?: Group("","LayoutGrid",emptyList())) {
    val c = page(if (index == -1) "New group" else "Edit group",::groupsEditor)
    val name = field("Group name",draft.name)
    c.put(name)
    fun current() = draft.copy(name = name.text.toString().trim())
    option(c,draft.icon,"Group icon","Search 72 icons") {
        val saved = current()
        chooseIcon({ groupEditor(index,saved) }) { groupEditor(index,saved.copy(icon=it)) }
    }
    option(c,"LayoutGrid","Apps in this group",draft.ids.mapNotNull { byId(it)?.title }.joinToString(" · ").ifBlank { "Choose apps" }) {
        val saved = current()
        chooseApps("Choose apps",draft.ids,Int.MAX_VALUE,{ groupEditor(index,saved) }) {
            groupEditor(index,saved.copy(ids=it))
        }
    }
    c.put(button("Save group",true) {
        val item = current()
        if (item.name.isEmpty()) name.error = "Enter a name"
        else {
            prefs.groups = prefs.groups.toMutableList().apply { if (index < 0) add(item) else set(index,item) }
            prefs.save()
            groupsEditor()
        }
    },top=24)
    if (index >= 0) c.put(button("Delete group") {
        confirmRemoval(draft.name) {
            prefs.groups = prefs.groups.filterIndexed { i,_ -> i != index }
            prefs.save()
            groupsEditor()
        }
    },top=14)
}

fun HomePanel.spacesEditor() {
    val c = page("Favorite Spaces",::edit)
    val pins = briefing.pinned
    val count = pins.size + prefs.spaces.size
    c.put(text("Use Add shortcut in a Muse Space to open it in one tap. Without a matching shortcut, tap the name and then its snapshot.",15,muted))
    val direct = spaceShortcuts()
    pins.forEach { pin ->
        option(c,"LayoutGrid",pin.name,if (pin.id in direct) "Opens in Muse" else "Muse snapshot") { widgetName(pin.id,pin.name) }
    }
    if (count < MAX_PINS) {
        if (briefing.canPinCurrent) option(c,"Star","Pin current Space","Keep the existing snapshot") {
            widgetName(briefing.primary)
        }
        if (briefing.available(SPACE)) option(c,"Plus","Add from Muse","Choose a new Space widget") {
            widgetName(0)
        }
    }
    prefs.spaces.forEachIndexed { i,s ->
        option(c,s.icon,s.name,java.net.URI(s.url).host.orEmpty()) { spaceEditor(i) }
    }
    if (count < MAX_PINS) c.put(button("＋  Pin a Space",true) { spaceEditor(-1) },top=20)
    c.put(button("Done",false,::home),top=12)
}

private fun HomePanel.widgetName(id: Int, old: String = "", draft: String = old) {
    val c = page("Space name",::spacesEditor)
    val name = field("Name on Home",draft)
    c.put(name)
    c.put(button(if (id == 0) "Choose in Muse" else "Save name",true) {
        val value = name.text.toString().trim()
        if (value.isBlank()) name.error = "Enter a name"
        else briefing.namePin(id,value)
    },top=16)
    if (old.isNotEmpty()) {
        val pin = WidgetPin(id,old)
        option(c,briefing.pinIcon(pin),"Space icon") {
            val typed = name.text.toString()
            chooseIcon({ widgetName(id,old,typed) }) {
                briefing.setIcon(id,it)
                widgetName(id,old,typed)
            }
        }
        val choices = pinnedSpaces()
        if (choices.isNotEmpty()) {
            val current = spaceShortcuts()[id]
            c.put(caption("Open on tap"),top=24)
            fun bind(value: String) {
                host.getSharedPreferences("muse_space_shortcuts",0).edit().putString(id.toString(),value).apply()
                briefing.namePin(id,name.text.toString().trim().ifBlank { old })
            }
            option(c,"LayoutGrid","Widget preview",if (current == null) "Selected" else "") { bind("") }
            choices.forEach { choice ->
                option(c,"Star",choice.longLabel?.toString() ?: choice.shortLabel.toString(),
                    if (current == choice.id) "Selected" else "Open in Muse") { bind(choice.id) }
            }
        }
    }
    if (old.isNotEmpty()) c.put(button("Unpin Space") {
        confirmRemoval(old) { briefing.unpin(id) }
    },top=14)
}

private fun HomePanel.spaceEditor(index: Int, draft: Space = prefs.spaces.getOrNull(index) ?: Space("","Star","")) {
    val c = page("Space shortcut",::spacesEditor)
    val name = field("Name",draft.name)
    val url = field("HTTPS link",draft.url)
    url.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
    c.put(name)
    c.put(url,top=12)
    fun current() = draft.copy(name=name.text.toString().trim(),url=url.text.toString().trim())
    option(c,draft.icon,"Icon") {
        val item = current()
        chooseIcon({ spaceEditor(index,item) }) { spaceEditor(index,item.copy(icon=it)) }
    }
    c.put(button("Save Space",true) {
        val item = current()
        when {
            item.name.isEmpty() -> name.error = "Enter a name"
            !validSpace(item.url) -> url.error = "Use a valid HTTPS link"
            index < 0 && prefs.spaces.size + briefing.pinned.size >= MAX_PINS -> notice("Remove a Space first.")
            else -> {
                prefs.spaces = prefs.spaces.toMutableList().apply { if (index < 0) add(item) else set(index,item) }
                prefs.save()
                spacesEditor()
            }
        }
    },top=20)
    if (index >= 0) c.put(button("Unpin Space") {
        confirmRemoval(draft.name) {
            prefs.spaces = prefs.spaces.filterIndexed { i,_ -> i != index }
            prefs.save()
            spacesEditor()
        }
    },top=12)
}
