package dev.muse.home

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import java.util.Date
import kotlin.math.abs

internal class SwipeCard(ctx: Context, val move: (Int) -> Unit) : LinearLayout(ctx) {
    private var x = 0f
    private var y = 0f
    private val threshold = resources.displayMetrics.density * 32
    private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
    private var horizontal = false
    private var cancelled = false

    // Once a drag crosses touch slop, cancel the RemoteViews click before
    // ACTION_UP. A tap (including Muse's own menu) still goes to the child.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x = ev.x
                y = ev.y
                horizontal = false
                cancelled = false
            }
            MotionEvent.ACTION_MOVE -> if (!horizontal && !cancelled) {
                val dx = abs(ev.x - x)
                val dy = abs(ev.y - y)
                if (dx > slop && dx > dy * 1.5) {
                    horizontal = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                } else if (dy > slop) cancelled = true
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> cancelled = true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent) = horizontal ||
        ev.actionMasked == MotionEvent.ACTION_POINTER_DOWN

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_UP && horizontal && !cancelled &&
            abs(ev.x - x) > threshold && abs(ev.x - x) > abs(ev.y - y) * 1.5)
            move(if (ev.x < x) 1 else -1)
        return true
    }
}

private fun HomePanel.stamp(value: MuseSnapshot): String {
    val time = android.text.format.DateFormat.getTimeFormat(host).format(Date(value.version))
    return if (value.sameDay(System.currentTimeMillis())) time else "Yesterday · $time"
}

// A selected dashboard can be any Space. Only route board items to the
// configured Muse Dash shortcut, and resolve it again on tap in case it changed.
internal fun boardShortcut(selected: String?, pinned: List<String>): String? =
    selected?.takeIf { it in pinned && (it == "aura_space_muse-dash" ||
        (it.startsWith("aura_space_") && it.endsWith("-muse-dash"))) }

private fun HomePanel.boardTarget() = boardShortcut(briefing.dashboardTarget,pinnedSpaces().map { it.id })

private fun HomePanel.boardButton(value: MuseSnapshot, item: BoardItem, target: String) =
    button("Open Muse Dash",true) {
        if (visibleUpdate() != value || value.lines.none { it.item == item } || boardTarget() != target) {
            notice("Briefing or shortcut changed. Check the latest update.")
            home()
        } else {
            openDashboard(target)
            notice("Choose ${item.board.tab} in Muse Dash")
        }
    }

internal fun HomePanel.updateCard(
    value: MuseSnapshot,
    showBriefing: Boolean = false,
    now: Long = System.currentTimeMillis(),
    dashboard: String? = if (value.lines.any { it.item != null }) boardTarget() else null
): View {
    val hidden = host.updates().getInt("later",0)
    val pending = value.homeDecisions(hidden)
    val alert = value.urgent
    val needsYou = alert != null || pending.isNotEmpty()
    val heading = when {
        host.updates().getBoolean("manual",false) -> "Pasted briefing"
        needsYou -> "Muse  ·  Needs you"
        else -> "Muse  ·  Briefing"
    }
    val lines = if (showBriefing) value.summaryLines(now) else emptyList()
    val container = column()
    var index = 0
    fun render() {
        container.removeAllViews()
        val card = SwipeCard(host) { direction ->
            if (pending.size > 1) {
                index = (index + pending.size + direction) % pending.size
                render()
            }
        }
        card.orientation = LinearLayout.VERTICAL
        card.pad(16,6)
        card.background = box(0xff1f1e30.toInt(),24,0xff403c56.toInt())
        val top = row()
        top.addView(glyph("AudioLines",18,accent))
        top.gap(7)
        top.flex(caption(heading).apply { setTextColor(accent) })
        top.put(text(stamp(value),12,muted),WRAP)
        top.gap(9)
        top.addView(glyph("ChevronRight",16,muted))
        top.setOnClickListener { updateDetails() }
        top.setOnLongClickListener { updateSettings(); true }
        card.put(top,h=42)
        fun summary(label: String,size: Int,color: Int,limit: Int) {
            card.put(text(label,size,color,if (size >= 17) 600 else 450).apply {
                maxLines = limit
                ellipsize = TextUtils.TruncateAt.END
                setOnClickListener { updateDetails() }
            },top=2)
        }
        // Keep decisions within thumb reach. The full snapshot is one tap away.
        val count = if (needsYou) (if (alert != null && pending.isNotEmpty()) 0 else 1) else 2
        lines.take(count).forEachIndexed { i,line ->
            val headline = i == 0 && !needsYou
            val title = if (line.kind == Kind.TODAY) "Today  ·  " else ""
            summary(title + line.body,if (headline) 17 else 14,if (headline) ink else muted,if (headline) 2 else 1)
        }
        if (alert != null) summary(alert.body,if (pending.isEmpty()) 18 else 14,ink,2)
        if (pending.isNotEmpty()) {
            val current = pending[index]
            val title = row()
            title.flex(text(current.value.body,18,ink,600).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setOnClickListener { updateDetails() }
            })
            if (pending.size > 1) {
                title.put(text("${index+1} / ${pending.size}",13,accent,600).apply {
                    gravity = Gravity.CENTER
                    contentDescription = "Next decision, ${index+1} of ${pending.size}"
                    setOnClickListener {
                        index = (index+1) % pending.size
                        render()
                    }
                },54,44)
            } else title.minimumHeight = dp(36)
            card.put(title)
            val item = current.value.item
            if (item != null && dashboard != null) {
                card.put(text("Muse Dash  ›  ${item.board.tab}",14,muted),top=2)
            }
            val buttons = row()
            buttons.put(button("Later") {
                if (host.snapshot() == value) {
                    host.updates().edit().putInt("later",hidden or (1 shl current.index)).apply()
                    notice("Hidden until the next update")
                }
                home()
            },88)
            buttons.gap(8)
            buttons.flex(if (item != null && dashboard != null) boardButton(value,item,dashboard)
                else button("Details",true,::updateDetails))
            card.put(buttons,top=4)
        }
        card.gap(if (pending.isEmpty() && !value.incomplete) 11 else 6)
        container.put(card)
    }
    render()
    return container
}

internal fun HomePanel.updateDetails() {
    val value = visibleUpdate() ?: return home()
    val c = page("Muse update",::home)
    updateScreen = ::updateDetails
    trackExpiry(value)
    val source = if (host.updates().getBoolean("manual",false)) "Pasted" else "Updated"
    c.put(caption("$source  ·  " + stamp(value)))
    if (value.incomplete) c.put(text("This update was cut short or unreadable. Open Muse for the full text."),top=16)
    val target = if (value.lines.any { it.item != null }) boardTarget() else null
    value.lines.forEach { line ->
        c.put(caption(line.kind.name),top=20)
        c.put(text(line.body,18),top=5)
        line.item?.let { item ->
            c.put(text("Muse Dash  ›  ${item.board.tab}  ·  Ref ${item.id}",14,muted),top=6)
            if (target != null) c.put(boardButton(value,item,target),top=10)
            else c.put(text("Select your pinned Muse Dash under Home widget to open this board.",14,muted),top=8)
        }
    }
    if (target == null && value.lines.any { it.item != null })
        c.put(button("Home widget",false,::briefingSetup),top=12)
    if (!value.incomplete && value.lines.none { it.item != null || it.kind == Kind.DECISION })
        c.put(text("Muse didn’t include a link with this update.",14,muted),top=20)
    if (value.lines.any { it.kind == Kind.DECISION })
        c.put(text("No link for this question. Ask Witcher in Muse chat. Approvals stay in Muse.",14,muted),top=20)
    if (host.updates().getInt("later",0) != 0) c.put(button("Show hidden decisions") {
        host.updates().edit().remove("later").apply()
        home()
    },top=10)
    if (!briefing.spaceMode) c.put(button("Hide this update") {
        if (host.snapshot() == value) host.updates().edit().putBoolean("hidden",true).apply()
        home()
    },top=10)
    c.put(button("Update settings",false,::updateSettings),top=10)
}

internal fun HomePanel.updateSettings() {
    val c = page("Muse updates",::edit)
    val enabled = host.hasUpdates()
    val current = visibleUpdate()
    val now = System.currentTimeMillis()
    val compact = briefing.dashboardTarget != null
    val hidden = host.updates().getBoolean("hidden",false)
    val later = host.updates().getInt("later",0)
    trackExpiry(current)
    c.put(caption(when {
        !enabled -> "Off"
        current == null -> "Waiting for Witcher"
        current.incomplete -> "Incomplete update"
        else -> "Latest  ·  " + stamp(current)
    }))
    c.put(text(when {
        briefing.spaceMode && !enabled -> "Notification briefings are off. Your Space briefing works independently."
        briefing.spaceMode && current == null -> "No recent notification briefing to compare. Home shows your Space."
        briefing.spaceMode -> "Home shows your Space. View the last notification briefing below to compare."
        !enabled -> "Enable notification access for Eclipse · Muse updates to receive briefings."
        current == null || !current.sameDay(now) -> "No briefing received today. Check for a missed Muse notification or open Muse."
        current.incomplete -> "The last message was incomplete. Open Muse to check the original."
        hidden -> "You hid this update. A new briefing will clear that choice."
        current.needsAttention(later) -> "An alert or request is on Home. Review any approvals in Muse."
        current.summaryLines(now).isEmpty() -> "Muse checked in. Nothing new to show on Home."
        !compact -> "Choose a compact dashboard under Home widget to show briefings on Home."
        else -> "Today’s briefing is on Home. Tap it for details."
    },15,muted),top=14)
    if (current != null) {
        if (!briefing.spaceMode && current.showOnHome(later,compact,now) && hidden) c.put(button("Restore on Home") {
            host.updates().edit().remove("hidden").apply()
            home()
        },top=10)
        c.put(button("View latest update",false,::updateDetails),top=10)
    }
    if (enabled) {
        c.put(button("Check active notifications") {
            val before = host.snapshot()
            val checked = MuseUpdates.recheck()
            notice(when {
                !checked -> "Waiting for notification access"
                host.snapshot() == before -> "No newer briefing found"
                else -> "Briefing updated"
            })
            updateSettings()
        },top=10)
        c.put(button("Recover from chat",false,::recoverBriefing),top=10)
    }
    c.put(button("Home widget",false,::briefingSetup),top=10)
    c.put(text("Eclipse keeps the last tagged Muse update for up to 24 hours. Android grants notification access across apps. Only personal Muse notifications supply this history. Space widgets work separately.",14,muted),top=16)
    c.put(button("Notification access",!enabled) {
        val detail = Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(AndroidSettings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                ComponentName(host,MuseUpdates::class.java).flattenToString())
        runCatching { host.startActivity(detail) }.recoverCatching {
            host.startActivity(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }.onFailure { notice("Open Notification access in Android Settings") }
    },top=20)
    c.put(button("Done",false,::home),top=10)
    updateScreen = ::updateSettings
}

private fun HomePanel.recoverBriefing() {
    val c = page("Recover briefing",::updateSettings)
    c.put(text("In your Muse chat, copy the latest line from E7 through END. Paste it below. Only a newer, complete update from the last 24 hours can replace the current one.",15,muted))
    c.put(button("Open Muse") { openMuse() },top=16)
    val input = field("Paste the E7 line").apply {
        isSingleLine = false
        minLines = 3
        maxLines = 5
        isSaveEnabled = false
        imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    }
    c.put(input,top=16)
    c.put(button("Use this briefing",true) {
        if (!host.hasUpdates()) return@button updateSettings()
        if (!host.importBriefing(input.text.toString(),System.currentTimeMillis())) {
            notice("Use a newer, complete E7 line from the last 24 hours")
            return@button
        }
        home()
    },top=12)
}
