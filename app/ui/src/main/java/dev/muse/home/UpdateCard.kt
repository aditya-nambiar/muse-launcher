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

private class SwipeCard(ctx: Context, val move: (Int) -> Unit) : LinearLayout(ctx) {
    private var x = 0f
    private var y = 0f
    private val threshold = resources.displayMetrics.density * 32
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            x = ev.x
            y = ev.y
        }
        return ev.actionMasked == MotionEvent.ACTION_MOVE &&
            abs(ev.x - x) > threshold && abs(ev.x - x) > abs(ev.y - y) * 1.5
    }
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_UP && abs(ev.x - x) > threshold &&
            abs(ev.x - x) > abs(ev.y - y) * 1.5) move(if (ev.x < x) 1 else -1)
        return true
    }
}

private fun HomePanel.stamp(value: MuseSnapshot) =
    android.text.format.DateFormat.getTimeFormat(host).format(Date(value.version))

private fun HomePanel.reviewUpdate(value: MuseSnapshot) {
    if (host.hasUpdates() && host.snapshot() == value && MuseUpdates.review(host,value.version)) return
    val app = apps.firstOrNull { it.personal && it.info.componentName.packageName == MUSE_PACKAGE }
    if (app != null) open(app) else notice("Muse is unavailable")
}

internal fun HomePanel.updateCard(value: MuseSnapshot): View {
    val hidden = host.updates().getInt("later",0)
    val pending = value.decisions.withIndex().filter { hidden and (1 shl it.index) == 0 }
    val info = value.lines.filter { it.kind != Kind.DECISION }
    val heading = info.firstOrNull { it.kind == Kind.BRIEFING } ?: info.firstOrNull()
    val sub = info.firstOrNull { it.kind != Kind.BRIEFING && it != heading }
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
        top.flex(caption(if (pending.isEmpty()) "Muse" else "Muse  ·  Needs you").apply { setTextColor(accent) })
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
        if (value.incomplete) summary("Update incomplete",16,ink,2)
        else if (pending.isEmpty()) {
            summary(heading?.body ?: "Decisions saved for later",18,ink,2)
            if (sub != null) summary(sub.body,14,muted,2)
        } else {
            if (heading != null) summary(heading.body,14,muted,1)
            if (sub?.kind == Kind.TODAY) summary(sub.body,13,muted,1)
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
            val buttons = row()
            buttons.put(button("Later") {
                if (host.snapshot() == value) {
                    host.updates().edit().putInt("later",hidden or (1 shl current.index)).apply()
                    notice("Hidden until the next update")
                }
                home()
            },88)
            buttons.gap(8)
            buttons.flex(button("Review in Muse",true) { reviewUpdate(value) })
            card.put(buttons,top=4)
        }
        if (value.incomplete) card.put(button("Open Muse") { reviewUpdate(value) },top=8)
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
    c.put(caption("Updated  ·  " + stamp(value)))
    if (value.incomplete) c.put(text("This update was cut short or unreadable. Open Muse for the full text."),top=16)
    value.lines.forEach {
        c.put(caption(it.kind.name),top=20)
        c.put(text(it.body,18),top=5)
    }
    c.put(text("This snapshot can miss requests. Check Muse for the latest status and any approvals.",14,muted),top=20)
    c.put(button("Open Muse",true) { reviewUpdate(value) },top=18)
    if (host.updates().getInt("later",0) != 0) c.put(button("Show hidden decisions") {
        host.updates().edit().remove("later").apply()
        home()
    },top=10)
    c.put(button("Hide this update") {
        if (host.snapshot() == value) host.updates().edit().putBoolean("hidden",true).apply()
        home()
    },top=10)
    briefing.dashboardTarget?.let { c.put(dashboardCard(it),top=14) }
    c.put(button("Update settings",false,::updateSettings),top=10)
}

internal fun HomePanel.updateSettings() {
    val c = page("Muse updates",::edit)
    val enabled = host.hasUpdates()
    val current = visibleUpdate()
    c.put(caption(when {
        !enabled -> "Off"
        current == null -> "Waiting for Witcher"
        current.incomplete -> "Incomplete update"
        else -> "Latest  ·  " + stamp(current)
    }))
    c.put(text("Android grants notification access across apps. Choose Eclipse · Muse updates. This listener filters for Muse in your personal profile and stores only the latest tagged update on this phone.",15,muted),top=14)
    c.put(text("An update replaces the briefing widget for up to 24 hours. Swipe between decisions. Later hides one here until the next update. Review opens Muse, where you decide.",15,muted),top=14)
    c.put(button("Notification access",true) {
        val detail = Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(AndroidSettings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                ComponentName(host,MuseUpdates::class.java).flattenToString())
        runCatching { host.startActivity(detail) }.recoverCatching {
            host.startActivity(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }.onFailure { notice("Open Notification access in Android Settings") }
    },top=20)
    if (current != null) {
        if (host.updates().getBoolean("hidden",false)) c.put(button("Restore on Home") {
            host.updates().edit().remove("hidden").apply()
            home()
        },top=10)
        c.put(button("View latest update",false,::updateDetails),top=10)
    }
    c.put(button("Briefing widget",false,::briefingSetup),top=10)
    c.put(button("Done",false,::home),top=10)
    updateScreen = ::updateSettings
}
