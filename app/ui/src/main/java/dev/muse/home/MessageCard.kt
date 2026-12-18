package dev.muse.home

import android.app.KeyguardManager
import android.text.TextUtils
import android.view.Gravity
import android.view.inputmethod.EditorInfo

private fun HomePanel.unlocked() = host.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false

private fun HomePanel.openMessage(item: ChatItem) {
    val current = MessageTriage.current ?: return
    if (current.queue[item.message.key] != item || !host.hasWindowFocus() || !unlocked()) return
    // Never delegate an app-defined PendingIntent or action under launcher privileges.
    val app = apps.firstOrNull { it.personal && it.info.componentName.packageName == item.message.pkg }
    if (app != null) open(app) else notice("Open the original from Android notifications")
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
    setOnClickListener { messageInbox() }
    setOnLongClickListener { messageSettings(); true }
}

internal fun HomePanel.highlights(): List<Highlight> {
    if (!unlocked() || !host.triageEnabled()) return emptyList()
    return Digest.summarize(MessageTriage.current?.queue?.visible.orEmpty()).take(3)
}

internal fun HomePanel.messageInbox() {
    val c = page("Catch up",::home)
    val picks = highlights()
    if (picks.isEmpty()) c.put(text("Nothing waiting",16,muted))
    picks.forEach { pick ->
        val item = pick.item
        val card = column()
        card.background = box(0xff1c1c2b.toInt(),22,0xff38364b.toInt())
        card.pad(16,14)
        card.put(caption(if (item.attention == Attention.PASS) "Priority" else "Summary").apply { setTextColor(accent) })
        card.put(text(pick.heading(),17,ink,550).apply { maxLines=2; ellipsize=TextUtils.TruncateAt.END },top=7)
        card.put(text(pick.line,15,muted).apply { maxLines=4; ellipsize=TextUtils.TruncateAt.END },top=5)
        val controls = row()
        controls.flex(text("Hide",15,muted,500).apply {
            gravity = Gravity.CENTER
            setOnClickListener { MessageTriage.current?.defer(item) }
        },48)
        controls.gap(8)
        controls.flex(button("Open app",false) { openMessage(item) })
        card.put(controls,top=8)
        c.put(card,top=10)
    }
    c.put(text("Selected on this phone. Hide only removes the highlight.",14,muted),top=18)
    c.put(button("Filter settings",false,::messageSettings),top=14)
    c.put(button("Done",true,::home),top=10)
    displayedPicks = picks
    inboxOpen = true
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
