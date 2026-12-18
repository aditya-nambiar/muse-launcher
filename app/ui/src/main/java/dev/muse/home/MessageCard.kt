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
    val target = MuseUpdates.currentTargets(listOf(item))[item.message.key]
    if (target == null || target != expected) {
        notice("This notification changed or expired")
        messageInbox()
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

internal fun HomePanel.messageInbox() {
    val picks = highlights()
    val items = picks.flatMap { it.members }
    val targets = MuseUpdates.currentTargets(items)
    val overlay = FrameLayout(host).apply {
        setBackgroundColor(0x99050810.toInt())
        setOnClickListener { home() }
        accessibilityPaneTitle = "Catch up"
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    val sheet = column().apply {
        background = box(0xff181a26.toInt(),26,line)
        pad(16,12)
        isClickable = true
    }
    val bar = row()
    bar.flex(text("Catch up",21,ink,600))
    bar.addView(iconButton("Settings","Filter settings",::messageSettings))
    bar.addView(iconButton("X","Close catch up",::home))
    sheet.put(bar)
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
        controls.put(text("Hide",15,muted,500).apply {
            gravity = Gravity.CENTER
            setOnClickListener { MessageTriage.current?.defer(item) }
        },66,48)
        targets[m.key]?.let { target ->
            controls.gap(8)
            controls.flex(button("Open notification",true) { openMessage(item,target) })
        }
        card.put(controls,top=8)
        list.put(card,top=8)
    }
    sheet.put(scroll(list).apply { isFillViewport = false },h=WRAP,weight=1f)
    overlay.addView(sheet,FrameLayout.LayoutParams(FILL,WRAP,Gravity.BOTTOM).apply {
        setMargins(dp(10),dp(80),dp(10),dp(8))
    })
    displayedPicks = picks
    showInbox(overlay)
}

internal fun HomePanel.messageSettings() {
    val c = page("On-device filter",::essentials)
    val prefs = host.triagePrefs
    val enabled = host.triageEnabled()
    c.put(caption(when {
        !enabled -> "Off"
        !host.essentialsActive() -> "Paused  ·  Essentials is off"
        else -> "On  ·  This phone only"
    }))
    c.put(text("A small model sorts personal notifications hidden by Essentials. Nothing is sent to a server. Calls, alarms and Muse reviews keep their own rules.",15,muted),top=12)
    fun tier(title: String, detail: String) {
        c.put(text(title,16,ink,550),top=15)
        c.put(text(detail,14,muted),top=3)
    }
    tier("Pass through","One private alert for time-sensitive items. Silent channels stay silent.")
    tier("Summarize","Up to three highlights on Home, using original wording. Uncertain items go here.")
    tier("Discard","Noise stays hidden. Turn off Essentials to see originals that are still active.")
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
