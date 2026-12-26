package dev.muse.home

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout

private class SpacePage(val title: String, create: () -> View) {
    // Do not inflate off-screen widgets or ask Muse to reload when changing pages.
    val view by lazy(create)
}

private fun HomePanel.decisionsPage(): View {
    val target = boardShortcut(briefing.dashboardTarget,pinnedSpaces().map { it.id })
    return column().apply {
        pad(16,8)
        background = box(surface,22)
        gravity = Gravity.CENTER_VERTICAL
        put(caption("Pending decisions").apply { setTextColor(accent) })
        put(text("Muse dashboard  ›  Needs You",17,ink,600),top=5)
        put(text("Dismiss an item or snooze it for later.",14,muted),top=2)
        put(button(if (target == null) "Find Muse Dash in Spaces" else "Open Muse Dash",true) {
            if (target == null) openAllSpaces() else openDashboard(target)
        },top=8)
    }
}

internal fun HomePanel.spacePager(brief: View, offset: Int): View {
    fun pinPage(pin: WidgetPin) = SpacePage(pin.name) {
        briefing.pageWidget(pin.id) ?: button("Check favorite Spaces",false,::spacesEditor)
    }
    val left = briefing.sidePin(true)
    val right = briefing.sidePin(false)?.takeUnless { it.id == left?.id }
    val pages = mutableListOf<SpacePage>()
    if (right != null) pages.add(pinPage(right))
    val initial = pages.size
    pages.add(SpacePage("Briefing") { brief })
    pages.add(left?.let { pinPage(it) } ?: SpacePage("Pending decisions") { decisionsPage() })

    val slot = FrameLayout(host)
    val marks = row().apply {
        gravity = Gravity.CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    var index = (initial + offset).coerceIn(pages.indices)
    fun showPage() {
        val selected = pages[index]
        slot.removeAllViews()
        slot.addView(selected.view,FrameLayout.LayoutParams(FILL,FILL))
        marks.removeAllViews()
        pages.indices.forEach { i ->
            if (i > 0) marks.gap(5)
            val active = i == index
            marks.put(View(host).apply { background = box(if (active) accent else line,3) },
                if (active) 14 else 5,4)
        }
    }
    lateinit var pager: SwipeCard
    fun move(direction: Int) {
        val next = index + direction
        if (pages.size == 2 && next !in pages.indices) return
        index = (next + pages.size) % pages.size
        spacePageOffset = index - initial
        showPage()
        pager.contentDescription = "${pages[index].title}, page ${index + 1} of ${pages.size}"
    }
    pager = SwipeCard(host,::move).apply {
        orientation = LinearLayout.VERTICAL
        put(slot,h=briefing.height)
        put(marks,h=18)
        isFocusable = true
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(v: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(v,info)
                info.isScrollable = true
                if (pages.size > 2 || index < pages.lastIndex)
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
                if (pages.size > 2 || index > 0)
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            }
            override fun performAccessibilityAction(v: View, action: Int, args: Bundle?): Boolean {
                when (action) {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> move(1)
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> move(-1)
                    else -> return super.performAccessibilityAction(v,action,args)
                }
                return true
            }
        }
    }
    move(0)
    return pager
}
