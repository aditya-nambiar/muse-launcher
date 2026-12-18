package dev.muse.home

import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.PendingIntent
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import android.text.TextUtils
import android.view.Gravity
import android.view.inputmethod.EditorInfo

private fun HomePanel.unlocked() = host.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false

@Suppress("DEPRECATION")
private fun HomePanel.openMessage(item: ChatItem, expected: PendingIntent) {
    if (!inboxOpen || host.isFinishing || !host.hasWindowFocus() || !unlocked()) return
    val target = MuseUpdates.currentTargets(listOf(item),pendingOpen)[item.message.key]
    if (target == null || target != expected) {
        notice("This notification changed or expired")
        messageInbox(pendingOpen)
        return
    }
    val mode = if (Build.VERSION.SDK_INT >= 36)
        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
    else ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
    try {
        val options = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(mode)
        target.send(host,0,null,null,null,null,options.toBundle())
    } catch (_: PendingIntent.CanceledException) {
        notice("This notification has expired")
    } catch (_: SecurityException) {
        notice("This notification can’t be opened")
    }
}

private fun Highlight.heading(): String {
    val m = item.message
    val name = if (m.name.isBlank() || m.name.equals(m.app,true)) m.app else "${m.app}  ·  ${m.name}"
    return if (count > 1) "$name  ·  $count" else name
}

internal fun HomePanel.digestCard(highlights: List<Highlight>) = row().apply {
    background = box(0xff1c1c2b.toInt(),22,0xff38364b.toInt())
    pad(15,11)
    val top = highlights.first()
    val content = column()
    val urgent = top.item.attention == Attention.PASS
    val label = if (urgent) "Priority" else "Catch up"
    content.put(caption(if (highlights.size > 1) "$label  ·  ${highlights.size} highlights" else label)
        .apply { setTextColor(accent) })
    content.put(text(top.heading(),15,ink,600).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    },top=4)
    content.put(text(top.line,14,muted).apply {
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    },top=2)
    flex(content)
    gap(6)
    addView(glyph("ChevronRight",18,muted))
    setOnClickListener { if (parent != null && !inboxOpen) messageInbox() }
    setOnLongClickListener { messageSettings(); true }
}

internal fun HomePanel.highlights(): List<Highlight> {
    if (!unlocked() || !host.triageEnabled()) return emptyList()
    return Digest.summarize(MessageTriage.current?.queue?.visible.orEmpty()).take(3)
}

internal fun HomePanel.pendingMessages(): List<MessagePreview> =
    if (unlocked() && host.triageEnabled()) MessageTriage.current?.waiting.orEmpty() else emptyList()

internal fun HomePanel.messageInbox(pending: Boolean = false) {
    val picks = highlights()
    val waiting = pendingMessages()
    val items = if (pending) waiting.map { ChatItem(it,Attention.SUMMARY) } else picks.flatMap { it.members }
    val targets = MuseUpdates.currentTargets(items,pending)
    val title = if (pending) "Pending notifications" else "Catch up"
    val overlay = FrameLayout(host).apply {
        setBackgroundColor(0x99050810.toInt())
        setOnClickListener { home() }
        accessibilityPaneTitle = title
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    val sheet = column().apply {
        background = box(0xff181a26.toInt(),26,line)
        pad(16,12)
        isClickable = true
    }
    val bar = row()
    bar.flex(text(title,21,ink,600))
    bar.addView(iconButton("Settings","Filter settings",::messageSettings))
    bar.addView(iconButton("X","Close ${title.lowercase()}",::home))
    sheet.put(bar)
    if (pending && items.isNotEmpty()) {
        if (MessageTriage.current?.canProcess == true) {
            sheet.put(button("Process now") {
                if (unlocked()) MessageTriage.current?.processNow()
            },top=6)
        } else sheet.put(text("Processing…",15,muted),top=6)
    }
    val list = column()
    if (items.isEmpty()) list.put(text("Nothing waiting",16,muted),top=8)
    for (item in items) {
        val m = item.message
        val card = column()
        card.background = box(surface,18)
        card.pad(14,10)
        val title = if (m.name.isBlank() || m.name.equals(m.app,true)) m.app else "${m.app}  ·  ${m.name}"
        if (item.attention == Attention.PASS) card.put(caption("Priority").apply { setTextColor(accent) })
        card.put(text(title,16,ink,600),top=4)
        card.put(text(m.snippets.ifEmpty { listOf(m.body) }.joinToString("\n"),15,muted),top=5)
        val controls = row()
        controls.addView(iconButton("SlidersHorizontal","Teach filter") { teachFilter(m,fromPending=pending) })
        if (!pending) controls.put(text("Hide",15,muted,500).apply {
            gravity = Gravity.CENTER
            setOnClickListener { MessageTriage.current?.defer(item) }
        },55,48)
        targets[m.key]?.let { target ->
            controls.gap(8)
            controls.flex(button("Open",true) {
                if (host.hasWindowFocus()) host.guardLaunch(m.pkg,m.app) { post { openMessage(item,target) } }
            }.apply { contentDescription = "Open notification" })
        }
        card.put(controls,top=8)
        list.put(card,top=8)
    }
    if (!pending && !MessageTriage.current?.recentHidden.isNullOrEmpty())
        list.put(button("Review hidden",false,::reviewHidden),top=10)
    sheet.put(scroll(list).apply { isFillViewport = false },h=WRAP,weight=1f)
    overlay.addView(sheet,FrameLayout.LayoutParams(FILL,WRAP,Gravity.BOTTOM).apply {
        setMargins(dp(10),dp(80),dp(10),dp(8))
    })
    displayedPicks = picks
    pendingOpen = pending
    displayedCount = waiting.size
    showInbox(overlay)
}

private fun HomePanel.teachFilter(m: MessagePreview, fromHidden: Boolean = false, fromPending: Boolean = false) {
    if (!unlocked() || m.redacted) return
    fun close() {
        if (fromHidden) reviewHidden() else {
            home()
            if (fromPending) messageInbox(true) else if (highlights().isNotEmpty()) messageInbox()
        }
    }
    val c = page("Teach filter",::close)
    val feedback = Feedback(host)
    val previous = feedback.get(m)
    val card = column().apply { pad(16,16); background = box(surface,20) }
    card.put(text(m.app,16,accent,600))
    card.put(text(m.body.ifBlank { m.name },16,ink),top=6)
    c.put(card)
    c.put(text("For this app and similar wording, including changes to numbers and times",15,muted),top=16)
    fun choose(label: String, route: Attention?) {
        c.put(button(label,route != null && previous == route) {
            if (!unlocked()) return@button
            MessageTriage.current?.teach(m,route) ?: return@button home()
            notice(if (route == null) "Choice removed" else "Saved on this phone")
            close()
        },top=10)
    }
    choose("Interrupt",Attention.PASS)
    choose("Catch up",Attention.SUMMARY)
    choose("Hide",Attention.DISCARD)
    if (previous != null) choose("Forget this choice",null)
    c.put(text("Silent channels stay silent. Priority contacts and critical alerts keep their own rules.",14,muted),top=14)
}

private fun HomePanel.reviewHidden() {
    val c = page("Review hidden",::messageSettings)
    if (!unlocked()) return
    val hidden = MessageTriage.current?.recentHidden.orEmpty()
    c.put(text("Up to 20 active alerts hidden by the filter. Tap one to teach Eclipse.",15,muted))
    if (hidden.isEmpty()) c.put(text("Nothing hidden",17,ink,550),top=22)
    for (m in hidden) {
        val card = column().apply { pad(16,14); background = box(surface,18) }
        card.put(text(m.app,15,accent,600))
        card.put(text(m.body.ifBlank { m.name },15,ink).apply { maxLines=3; ellipsize=TextUtils.TruncateAt.END },top=5)
        card.setOnClickListener { teachFilter(m,true) }
        c.put(card,top=10)
    }
}

internal fun HomePanel.messageSettings() {
    val c = page("Attention filter",::essentials)
    val prefs = host.triagePrefs
    val enabled = host.triageEnabled()
    val ready = JevVault.provisioned(host)
    val jev = ready && prefs.getBoolean("jev",false)
    val current = MessageTriage.current
    c.put(caption(when {
        !enabled -> "Off"
        !host.essentialsActive() -> "Paused  ·  Essentials is off"
        current == null -> "Waiting for notification access"
        jev -> "Jev  ·  30 min batches"
        else -> "On  ·  This phone only"
    }))
    c.put(text("Jev sends eligible personal alert text and source type to TypeSafe in batches after about 30 minutes, later during sleep. Tap Pending on Home to review or process early. WhatsApp, Telegram, work profiles and detected sensitive alerts stay out. Priority rules, feedback and Catch up run on this phone.",15,muted),top=12)
    if (jev && current != null) c.put(text("This session  ·  ${current.classified} Jev decisions  ·  ${current.fallbacks} fallbacks",14,accent),top=12)
    if (jev) current?.lastFailure?.let { c.put(text("Last fallback · $it",14,muted),top=4) }
    if (ready) c.put(button(if (jev) "Switch to local only" else "Use hosted Jev") {
        prefs.edit().putBoolean("jev",!jev).apply()
        MuseUpdates.triageChanged()
        messageSettings()
    },top=12)
    val feedback = Feedback(host)
    c.put(caption("Your feedback  ·  ${feedback.count} saved"),top=20)
    c.put(text("Tap the sliders on a Catch up item to change how similar alerts are handled. Hide alone is temporary.",15,muted),top=8)
    c.put(button("Review hidden",false,::reviewHidden),top=10)
    if (feedback.count > 0) c.put(button("Reset learned choices") {
        val confirm = page("Reset feedback?",::messageSettings)
        confirm.put(text("Remove all saved attention choices from this phone?",16))
        confirm.put(button("Reset choices",true) { feedback.reset(); MuseUpdates.triageChanged(); messageSettings() },top=20)
        confirm.put(button("Cancel",false,::messageSettings),top=10)
    },top=10)
    c.put(button(if (enabled) "Turn off filter" else "Turn on filter",!enabled) {
        runCatching { host.enableTriage(!enabled) }.onFailure {
            notice("Turn on Essentials and allow priority alerts first.")
        }
        messageSettings()
    },top=16)
    c.put(button("Manage bypass apps",false,::bypassApps),top=12)
    c.put(text("In Do Not Disturb, allow apps to keep their original notifications. They skip this filter.",14,muted),top=8)
    c.put(caption("Priority chats"),top=22)
    c.put(text("Comma-separated exact display names for direct messages. A name can be shared by several people.",14,muted),top=6)
    val input = field("Priority names",prefs.getStringSet("priority",emptySet()).orEmpty().joinToString(", "))
    input.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    c.put(input,top=10)
    c.put(button("Save names") {
        prefs.edit().putStringSet("priority",input.text.toString().split(',').map { it.trim() }
            .filter { it.isNotBlank() }.toSet()).apply()
        MuseUpdates.triageChanged()
        notice("Priority names saved")
        messageSettings()
    },top=8)
    c.put(button("Done",true,::home),top=16)
}
