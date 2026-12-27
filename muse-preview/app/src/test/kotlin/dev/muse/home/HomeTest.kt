package dev.muse.home

import android.app.Activity
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.AlarmClock
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeTest {
    private fun View.tree(): Sequence<View> = sequence {
        if (visibility != View.VISIBLE) return@sequence
        yield(this@tree)
        if (this@tree is ViewGroup) {
            for (i in 0 until childCount) yieldAll(getChildAt(i).tree())
        }
    }

    private fun HomePanel.label(value: String) =
        tree().filterIsInstance<TextView>().first { it.text.toString() == value }

    private fun HomePanel.input() = tree().filterIsInstance<EditText>().first()

    private fun HomePanel.tap(value: String) {
        var target: View = label(value)
        while (!target.isClickable) target = target.parent as View
        assertTrue(target.performClick())
    }

    private fun panel(): HomePanel {
        val host = Robolectric.buildActivity(Activity::class.java).setup().get()
        return HomePanel(host).apply {
            prefs.load(emptyList())
            content.setPadding(0,dp(36),0,dp(24))
            home()
        }
    }

    private fun HomePanel.render(name: String) {
        measure(View.MeasureSpec.makeMeasureSpec(dp(390), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dp(844), View.MeasureSpec.EXACTLY))
        layout(0,0,measuredWidth,measuredHeight)
        val bitmap = Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap))
        val dir = File("build/reports/screens").apply { mkdirs() }
        File(dir,"$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
        bitmap.recycle()
    }

    private fun HomePanel.clockTarget() = tree().filterIsInstance<android.widget.TextClock>().first().parent as View

    @Test fun clockTapUsesTheClockLauncherEntryAndHonorsDistractionRules() = with(panel()) {
        val pm = org.robolectric.Shadows.shadowOf(host.packageManager)
        val activity = org.robolectric.Shadows.shadowOf(host)
        val clock = ComponentName("example.clock","example.clock.Main")
        val alarm = ComponentName("example.clock","example.clock.Alarm")
        pm.addActivityIfNotPresent(alarm)
        pm.addIntentFilterForActivity(alarm,IntentFilter(AlarmClock.ACTION_SHOW_ALARMS).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
        })
        assertTrue(clockTarget().performClick())
        assertEquals(AlarmClock.ACTION_SHOW_ALARMS,activity.nextStartedActivity.action)
        pm.addActivityIfNotPresent(clock)
        pm.addIntentFilterForActivity(clock,IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        })
        assertTrue(clockTarget().performClick())
        assertEquals(clock,activity.nextStartedActivity.component)
        host.getSharedPreferences("eclipse_distractions",0).edit()
            .putStringSet("packages",setOf(clock.packageName)).apply()
        assertTrue(clockTarget().performClick())
        assertNull(activity.nextStartedActivity)
        org.robolectric.shadows.ShadowDialog.getLatestDialog().run {
            assertTrue(isShowing)
            cancel()
        }
        assertNull(activity.nextStartedActivity)
    }

    @Test fun clockHoldOpensSettingsWithDistractionsOffHome() = with(panel()) {
        fun onHome() {
            assertNotNull(label("All apps"))
            assertFalse(tree().filterIsInstance<TextView>().any { it.text == "Distracting apps" })
        }
        onHome()
        assertTrue(clockTarget().performLongClick())
        assertNull(org.robolectric.Shadows.shadowOf(host).nextStartedActivity)
        assertNotNull(label("Edit home"))
        tap("Distracting apps")
        tap("Edit distracting apps")
        assertNotNull(label("Save changes"))
        assertTrue(back())
        assertNotNull(label("Edit distracting apps"))
        assertTrue(back())
        assertNotNull(label("Edit home"))
        assertTrue(back())
        onHome()
    }

    @Test fun weatherShortcutHasItsOwnTouchTargetAndOnlyOpensOnTap() = with(panel()) {
        render("weather")
        val weather = tree().single { it.contentDescription == "Open weather forecast" }
        assertEquals(dp(48),weather.width)
        assertEquals(dp(48),weather.height)
        val activity = org.robolectric.Shadows.shadowOf(host)
        assertNull(activity.nextStartedActivity)
        assertTrue(weather.performClick())
        val forecast = activity.nextStartedActivity
        assertEquals("com.sec.android.daemonapp",forecast.`package`)
        assertEquals("com.samsung.android.weather.intent.action.DETAIL",forecast.action)
        assertNull(activity.nextStartedActivity)
    }

    @Test fun weatherStaysBesideClockAcrossQuietBriefingAndRequestStates() = with(panel()) {
        org.robolectric.shadows.ShadowRoleManager.addRoleHolder(
            RoleManager.ROLE_HOME,host.packageName,android.os.Process.myUserHandle())
        val manager = host.getSystemService(android.app.NotificationManager::class.java)!!
        org.robolectric.Shadows.shadowOf(manager).setNotificationListenerAccessGranted(
            android.content.ComponentName(host,MuseUpdates::class.java),true)
        briefing.dashboardTarget = "aura_space_my-muse-dash"
        val now = System.currentTimeMillis()
        val format = java.time.format.DateTimeFormatter.ofPattern("uuuuMMddHHmm",java.util.Locale.ROOT)
            .withZone(java.time.ZoneOffset.UTC)
        fun deliver(minutesAgo: Int, body: String) {
            val stamp = format.format(java.time.Instant.ofEpochMilli(now - minutesAgo*60_000L))
            host.ingest(sequenceOf("E7 $stamp $body END"),now)
            home()
        }
        fun weatherTarget() = tree().single { it.isClickable &&
            it.contentDescription?.contains("forecast",ignoreCase=true) == true }
        deliver(4,"F63 BRIEFING: Quiet")
        render("quiet-weather")
        fun bounds(view: View) = android.graphics.Rect(0,0,view.width,view.height).also {
            offsetDescendantRectToMyCoords(view,it)
        }
        val clock = tree().filterIsInstance<android.widget.TextClock>().first()
        val shortcut = bounds(weatherTarget())
        assertTrue(shortcut.centerX() < bounds(clock).centerX())
        assertTrue(shortcut.centerY() in bounds(clock).top..bounds(clock).bottom)
        assertTrue(weatherTarget().contentDescription.startsWith("63 degrees"))
        assertFalse(tree().filterIsInstance<TextView>().any { it.text == "63°F" })
        assertTrue(weatherTarget().performClick())
        assertEquals("com.sec.android.daemonapp",org.robolectric.Shadows.shadowOf(host).nextStartedActivity.`package`)
        deliver(3,"F64 BRIEFING: Inbox sorted")
        render("briefing-weather")
        assertNotNull(label("Inbox sorted"))
        assertEquals(shortcut, bounds(weatherTarget()))
        assertTrue(weatherTarget().contentDescription.startsWith("64 degrees"))
        assertEquals(dp(48),weatherTarget().width)
        deliver(2,"ACTION: D/q3 Review quote")
        assertNotNull(label("Review quote"))
        assertTrue(weatherTarget().contentDescription.startsWith("64 degrees"))
        deliver(1,"BRIEFING: Quiet")
        assertTrue(weatherTarget().contentDescription.startsWith("64 degrees"))
        assertFalse(tree().filterIsInstance<TextView>().any { it.text == "64°F" })
        host.updates().edit().putLong("weatherUntil",now-1).apply()
        home()
        assertEquals("Open weather forecast",weatherTarget().contentDescription)
        assertFalse(tree().filterIsInstance<TextView>().any { it.text=="64°F" })
    }

    @Test fun mutedIconsAreDefaultAndOriginalsAreOptional() = with(panel()) {
        assertTrue(prefs.themedIcons)
        edit()
        tap("App icons")
        assertFalse(prefs.themedIcons)
        val reload = Settings(host)
        reload.load(emptyList())
        assertFalse(reload.themedIcons)
        tap("App icons")
        assertTrue(prefs.themedIcons)
    }

    @Test fun noSampleContentOrPhantomActions() = with(panel()) {
        render("unconfigured")
        assertFalse(tree().filterIsInstance<TextView>().any {
            it.text.contains("Demo") || it.text.contains("meeting") || it.text == "Approve"
        })
        tap("Set up Muse")
        assertTrue(back())
        home()
        tap("All apps")
        render("drawer")
        tap("Ask Muse")
        assertEquals("Ask Muse",input().hint)
        tap("Apps")
        assertEquals("Search apps",input().hint)
        assertTrue(back())
        assertFalse(back())
    }

    @Test fun previousInstallKeepsCustomGroupsButDropsSampleDecisions() = with(panel()) {
        val store = host.getSharedPreferences("muse_home_v1",Activity.MODE_PRIVATE)
        prefs.groups = listOf(Group("Exercise","Dumbbell",emptyList()))
        prefs.save()
        val old = org.json.JSONObject(store.getString("config",null)!!)
            .put("pending",true).put("demo",true)
        store.edit().putString("config",old.toString()).apply()
        val updated = HomePanel(host)
        updated.prefs.load(emptyList())
        updated.home()
        assertEquals("Exercise",updated.label("Exercise").text.toString())
        assertFalse(updated.tree().filterIsInstance<TextView>().any { it.text == "Approve" })
        updated.prefs.save()
        assertFalse(org.json.JSONObject(store.getString("config",null)!!).has("demo"))
    }

    @Test fun renameAndIconSurviveNavigation() = with(panel()) {
        edit()
        tap("App groups")
        tap("Mind")
        input().setText("Focus")
        tap("Group icon")
        input().setText("gym")
        render("icons")
        tap("Gym")
        tap("Save group")
        home()
        assertEquals("Focus",label("Focus").text.toString())
        val restored = Settings(host).apply { load(emptyList()) }
        assertEquals("Dumbbell",restored.groups.single { it.name == "Focus" }.icon)
    }

    @Test fun clockEditsGroupsAndExposesWidgetSetup() = with(panel()) {
        val clockParent = tree().filterIsInstance<android.widget.TextClock>().first().parent as View
        assertTrue(clockParent.performLongClick())
        tap("App groups")
        tap("＋  Add group")
        input().setText("Travel")
        tap("Save group")
        assertEquals(5,prefs.groups.size)
        tap("Travel")
        tap("Delete group")
        val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(4,prefs.groups.size)
        assertTrue(back())
        tap("Home widget")
        assertTrue(tree().filterIsInstance<TextView>().any { it.text.startsWith("No Muse widgets") })
        assertTrue(back())
        assertEquals("Edit home",label("Edit home").text.toString())
        assertTrue(back())
        assertEquals("Set up Muse",label("Set up Muse").text.toString())
    }

    @Test fun bottomEdgeDoesNotOpenTheAppDrawer() = with(panel()) {
        render("gesture")
        fun send(action: Int, y: Int) {
            val event = android.view.MotionEvent.obtain(0,10,action,dp(84).toFloat(),dp(y).toFloat(),0)
            dispatchTouchEvent(event)
            event.recycle()
        }
        send(android.view.MotionEvent.ACTION_DOWN,836)
        send(android.view.MotionEvent.ACTION_UP,610)
        val title = label("COLLECTIONS")
        val bounds = android.graphics.Rect()
        title.getDrawingRect(bounds)
        offsetDescendantRectToMyCoords(title,bounds)
        val origin = (bounds.centerY()/density).toInt()
        send(android.view.MotionEvent.ACTION_DOWN,origin)
        send(android.view.MotionEvent.ACTION_UP,origin-100)
        assertEquals("Search apps",input().hint)
    }

    @Test fun widgetOffPersistsWithoutPromotingPinsOrLosingAskBar() = with(panel()) {
        val store = host.getSharedPreferences("muse_widget_v1",Activity.MODE_PRIVATE)
        store.edit().putInt("briefingWidget",12).putInt("askBarId",13)
            .putString("widgetPins","""[{"id":5,"name":"Health"},{"id":7,"name":"Mind"}]""")
            .putInt("selectedSpace",7).apply()
        openLauncher(true)
        tap("Home widget")
        tap("Remove Muse Space widget")
        assertFalse(briefing.hasWidget())
        assertTrue(briefing.isOff)
        assertEquals("Off",briefing.homeLabel)
        assertFalse(tree().filterIsInstance<TextView>().any { it.text == "Choose briefing widget" })
        val restored = HomePanel(host)
        restored.prefs.load(emptyList())
        restored.home()
        assertTrue(restored.briefing.isOff)
        assertEquals(13,restored.briefing.askId)
        assertEquals(listOf(5,7),restored.briefing.pinned.map { it.id })
        restored.edit()
        restored.tap("Home widget")
        restored.tap("Favorite Space preview")
        assertEquals(7,restored.briefing.selected)
        assertEquals("Mind",restored.briefing.homeLabel)
    }

    @Test fun restoredWidgetIdsAreNeverReassignedToANewSelection() = with(panel()) {
        host.getSharedPreferences("muse_widget_v1",0).edit()
            .putString("widgetPins","""[{"id":2,"name":"First"},{"id":3,"name":"Second"}]""")
            .putInt("askBarId",4).putInt("briefingWidget",5).putInt("spaceBriefingId",6).apply()
        var next = 2
        val freed = mutableListOf<Int>()
        assertEquals(7,host.allocateDistinctId({ next++ },{ freed.add(it) }))
        assertEquals((2..6).toList(),freed)
        assertEquals(listOf(2,3),briefing.pinned.map { it.id })
    }

    private fun HomePanel.bindTestWidget(id: Int, kind: String) {
        val info = android.appwidget.AppWidgetProviderInfo().apply {
            provider = ComponentName(MUSE_PACKAGE,"$MUSE_PACKAGE.widgets.$kind")
            val receiver = android.content.pm.ActivityInfo().apply {
                applicationInfo = host.applicationInfo
            }
            javaClass.getDeclaredField("providerInfo").apply { isAccessible = true }.set(this,receiver)
        }
        val manager = org.robolectric.Shadows.shadowOf(android.appwidget.AppWidgetManager.getInstance(host))
        manager.addInstalledProvidersForProfile(android.os.Process.myUserHandle(),info)
        manager.addBoundWidget(id,info)
    }

    @Test fun spaceBriefingHostsOnlyTheSelectedSpaceAndSurvivesReturningHome() = with(panel()) {
        bindTestWidget(41,SPACE)
        briefingSetup()
        tap("Space briefing")
        val launch = org.robolectric.Shadows.shadowOf(host).nextStartedActivity
        assertEquals(SPACE,launch.getStringExtra("kind"))
        assertTrue(launch.getBooleanExtra("spaceBriefingId",false))
        assertFalse(briefing.spaceMode) // Picker not yet confirmed.
        host.getSharedPreferences("muse_widget_v1",0).edit().putInt("spaceBriefingId",41).apply()
        assertTrue(briefing.refreshNeeded())
        repeat(2) {
            home()
            assertFalse(briefing.refreshNeeded())
            val view = tree().filterIsInstance<android.appwidget.AppWidgetHostView>().single()
            for (stamp in listOf("9 AM","10 AM")) {
                val snapshot = android.widget.RemoteViews("android",android.R.layout.simple_list_item_1)
                snapshot.setTextViewText(android.R.id.text1,"Updated $stamp")
                view.updateAppWidget(snapshot)
                assertNotNull(label("Updated $stamp"))
            }
            render("space-briefing")
            assertEquals(41,view.appWidgetId)
            assertEquals(dp(launch.getIntExtra("heightDp",0)),view.height)
            assertTrue(label("All apps").width > 0)
            tap("All apps")
        }
    }

    @Test fun repeatHomeKeepsBoundViewsButRecoversFromMissingOrCollapsedPages() = with(panel()) {
        bindTestWidget(41,SPACE)
        host.getSharedPreferences("muse_widget_v1",0).edit().putInt("spaceBriefingId",41).apply()
        home()
        fun widget() = tree().filterIsInstance<android.appwidget.AppWidgetHostView>().single()
        val original = widget()
        val snapshot = android.widget.RemoteViews("android",android.R.layout.simple_list_item_1)
        snapshot.setTextViewText(android.R.id.text1,"First snapshot")
        original.updateAppWidget(snapshot)
        render("repeat-home")
        repeat(20) { returnHome(false) }
        assertSame(original,widget())
        assertNotNull(label("First snapshot"))
        assertNotSame(android.view.LayoutInflater.from(host),
            android.view.LayoutInflater.from(widget().context))
        assertEquals(host.resources.configuration.densityDpi,widget().resources.configuration.densityDpi)
        val page = content.getChildAt(0) as android.widget.ScrollView
        page.getChildAt(0).layout(0,0,0,0)
        returnHome(false)
        assertNotSame(page,content.getChildAt(0))
        content.removeAllViews()
        returnHome(false)
        render("recovered-home")
        assertTrue(widget().height > 0)
        assertTrue(label("All apps").width > 0)
        assertTrue(label("Search or ask").height > 0)
    }

    // Robolectric's default shadow dereferences null before the Android
    // fallback can run. Exercise the same framework path for both updates.
    private fun android.appwidget.AppWidgetHostView.deliver(views: android.widget.RemoteViews?) {
        org.robolectric.shadow.api.Shadow.directlyOn<Void,android.appwidget.AppWidgetHostView>(
            this,android.appwidget.AppWidgetHostView::class.java,"updateAppWidget",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(android.widget.RemoteViews::class.java,views))
    }

    @Test fun timestampOnlyImageSurvivesHomeAndAcceptsANewBitmap() = with(panel()) {
        bindTestWidget(41,SPACE)
        host.getSharedPreferences("muse_widget_v1",0).edit().putInt("spaceBriefingId",41).apply()
        home()
        val widget = tree().filterIsInstance<android.appwidget.AppWidgetHostView>().single()
        for ((i,line) in listOf("As of 10:15 PM","One decision waiting").withIndex()) {
            // Muse publishes pixels. Even a mostly empty image is a valid update.
            val bitmap = Bitmap.createBitmap(320,128,Bitmap.Config.ARGB_8888)
            Canvas(bitmap).drawText(line,12f,20f,android.graphics.Paint().apply { color = -1 })
            val views = android.widget.RemoteViews("android",android.R.layout.activity_list_item)
            views.setImageViewBitmap(android.R.id.icon,bitmap)
            widget.deliver(views)
            render("bitmap-home-$i")
            returnHome(false)
            assertSame(widget,tree().filterIsInstance<android.appwidget.AppWidgetHostView>().single())
            val image = widget.findViewById<android.widget.ImageView>(android.R.id.icon)
            assertNotNull(image.drawable)
            assertTrue(bitmap.sameAs((image.drawable as android.graphics.drawable.BitmapDrawable).bitmap))
            assertTrue(label("All apps").width > 0)
        }
    }

    @Test fun widgetRecoversFromMissingSnapshotWithoutReopeningHome() = with(panel()) {
        bindTestWidget(41,SPACE)
        host.getSharedPreferences("muse_widget_v1",0).edit().putInt("spaceBriefingId",41).apply()
        home()
        val view = tree().filterIsInstance<android.appwidget.AppWidgetHostView>().single()
        repeat(6) { cycle ->
            val snapshot = android.widget.RemoteViews("android",android.R.layout.simple_list_item_1)
            snapshot.setTextViewText(android.R.id.text1,"Snapshot $cycle")
            view.deliver(snapshot)
            assertNotNull(label("Snapshot $cycle"))
            view.deliver(null)
            assertTrue(label("Widget unavailable · Settings").isClickable)
            assertFalse(tree().filterIsInstance<TextView>().any { it.text == "Snapshot $cycle" })
            assertNotNull(label("All apps"))
        }
        tap("Widget unavailable · Settings")
        assertNotNull(label("Change briefing Space"))
    }

    @Test fun mixedReturnsNeverLoseLauncherControls() = with(panel()) {
        val random = kotlin.random.Random(20261226)
        repeat(80) { index ->
            when (random.nextInt(6)) {
                0 -> drawer(false)
                1 -> { drawer(true); input().requestFocus(); input().setText("cal") }
                2 -> edit()
                3 -> home()
                4 -> returnHome(true)
                else -> content.removeAllViews()
            }
            returnHome(false)
            measure(View.MeasureSpec.makeMeasureSpec(dp(390), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(dp(844), View.MeasureSpec.EXACTLY))
            layout(0,0,measuredWidth,measuredHeight)
            for (title in listOf("All spaces","All apps","Search or ask")) {
                val target = label(title)
                assertTrue("Lost $title at step $index",target.width > 0 && target.height > 0)
            }
        }
    }

    @Test fun swipePagesCancelClicksLeaveTapsAloneAndNeverActOnTasks() = with(panel()) {
        host.getSharedPreferences("muse_widget_v1",0).edit().putInt("spaceBriefingId",41)
            .putString("widgetPins","""[{"id":42,"name":"Health Dashboard"}]""").apply()
        bindTestWidget(41,SPACE)
        bindTestWidget(42,SPACE)
        home()
        val pager = tree().filterIsInstance<SwipeCard>().single()
        fun widget() = tree().filterIsInstance<android.appwidget.AppWidgetHostView>().single()
        val events = mutableListOf<Int>()
        val original = widget()
        original.setOnTouchListener { _,event ->
            events.add(event.actionMasked)
            true
        }
        fun swipe(x: Int, y: Int = 0, cancel: Boolean = false) {
            render("pager")
            fun send(action: Int, dx: Int, dy: Int) {
                val ev = android.view.MotionEvent.obtain(0,10,action,
                    dp(160+dx).toFloat(),dp(52+dy).toFloat(),0)
                pager.dispatchTouchEvent(ev)
                ev.recycle()
            }
            send(android.view.MotionEvent.ACTION_DOWN,0,0)
            send(android.view.MotionEvent.ACTION_MOVE,x/2,y/2)
            send(if (cancel) android.view.MotionEvent.ACTION_CANCEL else android.view.MotionEvent.ACTION_UP,x,y)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        swipe(0)
        assertEquals(android.view.MotionEvent.ACTION_UP,events.last())
        swipe(-90,cancel=true)
        assertSame(original,widget())
        events.clear()
        swipe(-90)
        assertNotNull(label("PENDING DECISIONS"))
        assertEquals(listOf(android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_CANCEL),events)
        swipe(90)
        assertSame(original,widget())
        swipe(100)
        assertEquals(42,widget().appWidgetId)
        swipe(100)
        assertNotNull(label("PENDING DECISIONS"))
        swipe(-90)
        assertEquals(42,widget().appWidgetId)
        swipe(-90)
        assertSame(original,widget())
        swipe(30,60)
        assertSame(original,widget())
        assertNull(org.robolectric.Shadows.shadowOf(host).nextStartedActivity)
        assertTrue(pager.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,null))
        assertNotNull(label("PENDING DECISIONS"))
        renderHome(spacePageOffset)
        assertNotNull(label("PENDING DECISIONS"))
        home()
        assertEquals(41,widget().appWidgetId)
    }

    @Test fun swipeSettingsReuseFavoritesAndDoNotAffectTheBriefingBinding() = with(panel()) {
        val store = host.getSharedPreferences("muse_widget_v1",0)
        store.edit().putInt("spaceBriefingId",41)
            .putString("widgetPins","""[{"id":42,"name":"Health Dashboard"},{"id":43,"name":"Reading"}]""").apply()
        briefingSetup()
        tap("Swipe left")
        tap("Reading")
        assertEquals(43,briefing.sidePin(true)?.id)
        tap("Swipe right")
        assertFalse(tree().filterIsInstance<TextView>().any { it.text == "Reading" })
        tap("Off")
        assertNull(briefing.sidePin(false))
        assertEquals(43,HomePanel(host).briefing.sidePin(true)?.id)
        assertEquals(41,store.getInt("spaceBriefingId",0))
        assertEquals(listOf(42,43),briefing.pinned.map { it.id })
    }

    @Test fun spaceBriefingRejectsFeedAndSupportsRecoveryWithoutNotificationAccess() = with(panel()) {
        bindTestWidget(41,FEED)
        val store = host.getSharedPreferences("muse_widget_v1",0)
        store.edit().putInt("spaceBriefingId",41).putBoolean("homeWidgetOff",true).apply()
        home()
        assertFalse(tree().any { it is android.appwidget.AppWidgetHostView })
        tap("Reconnect Space briefing")
        tap("Restore previous layout")
        assertEquals("Off",briefing.homeLabel)
        assertFalse(briefing.hasWidget())
    }

    @Test fun newRequestsStayAvailableForComparisonAndRestoreWithPreviousLayout() = with(panel()) {
        val store = host.getSharedPreferences("muse_widget_v1",0)
        store.edit().putInt("spaceBriefingId",41).putInt("askBarId",13).putInt("briefingWidget",12)
            .putString("widgetPins","""[{"id":5,"name":"First"},{"id":7,"name":"Second"}]""")
            .putInt("selectedSpace",7).putString("dashboardTarget","aura_space_demo").apply()
        val manager = host.getSystemService(android.app.NotificationManager::class.java)!!
        org.robolectric.Shadows.shadowOf(manager).setNotificationListenerAccessGranted(
            ComponentName(host,MuseUpdates::class.java),true)
        val now = System.currentTimeMillis()
        val stamp = java.time.format.DateTimeFormatter.ofPattern("uuuuMMddHHmm",java.util.Locale.ROOT)
            .withZone(java.time.ZoneOffset.UTC).format(java.time.Instant.ofEpochMilli(now))
        val value = host.ingest(sequenceOf("E7 $stamp F62 ACTION: D/q3 Review quote END"),now)
        assertNotNull(value)
        home()
        assertNull(displayedSnapshot)
        assertEquals(62,displayedWeather?.degrees)
        assertNotNull(tree().single { it.contentDescription == "62 degrees Fahrenheit, open weather forecast" })
        assertTrue(briefing.spaceMode)
        assertFalse(tree().filterIsInstance<TextView>().any { it.text == "Review quote" })
        tap("Reconnect Space briefing")
        render("space-settings")
        tap("Compare notification briefing")
        tap("View latest update")
        assertNotNull(label("Review quote"))
        home()
        edit()
        tap("Home widget")
        tap("Restore previous layout")
        assertEquals("Briefing & requests",briefing.homeLabel)
        assertEquals(value,displayedSnapshot)
        assertEquals(62,displayedWeather?.degrees)
        assertNotNull(label("Review quote"))
        assertEquals(13,briefing.askId)
        assertEquals(12,briefing.primary)
        assertEquals(7,store.getInt("selectedSpace",0))
        assertEquals(listOf(5,7),briefing.pinned.map { it.id })
    }

    @Test fun turningOffDashboardKeepsFilterAndFavorites() = with(panel()) {
        val store = host.getSharedPreferences("muse_widget_v1",Activity.MODE_PRIVATE)
        store.edit().putString("widgetPins","""[{"id":5,"name":"Health"}]""").apply()
        host.triagePrefs.edit().putBoolean("jev",true).apply()
        briefing.dashboardTarget = "aura_space_demo"
        briefingSetup()
        tap("Turn off Home widget")
        assertNull(briefing.dashboardTarget)
        assertFalse(briefing.hasWidget())
        assertTrue(host.triagePrefs.getBoolean("jev",false))
        assertEquals(5,briefing.pinned.single().id)
        briefing.dashboardTarget = "aura_space_demo"
        assertFalse(briefing.isOff)
        assertEquals("Briefing & requests",briefing.homeLabel)
    }

    @Test fun widgetTabsRememberSelectionAndLeaveOtherPinsIntact() = with(panel()) {
        val store = host.getSharedPreferences("muse_widget_v1",Activity.MODE_PRIVATE)
        store.edit().putString("widgetPins","""[{"id":5,"name":"First"},{"id":7,"name":"Second"}]""")
            .putInt("selectedSpace",5).apply()
        home()
        tap("Second")
        assertEquals(7,briefing.selected)
        assertEquals(7,HomePanel(host).briefing.selected)
        briefing.namePin(7,"Updated")
        assertEquals("Updated",briefing.pinned.last().name)
        briefing.unpin(7)
        assertEquals(5,briefing.selected)
        assertEquals("First",briefing.pinned.single().name)
    }

    @Test fun compactDashboardLeavesAllFiveSlotsAndRestoresWidget() = with(panel()) {
        val store = host.getSharedPreferences("muse_widget_v1",Activity.MODE_PRIVATE)
        store.edit().putInt("briefingWidget",12).putString("widgetPins",
            """[{"id":1,"name":"Food log"},{"id":2,"name":"Writing"},{"id":3,"name":"Health"},{"id":4,"name":"Medicines"},{"id":5,"name":"Reading list"}]""").apply()
        briefing.dashboardTarget = "aura_space_demo"
        render("compact")
        assertEquals("aura_space_demo",HomePanel(host).briefing.dashboardTarget)
        assertTrue(label("All spaces").width > 0)
        assertTrue(label("Dashboard").width > 0)
        assertFalse(tree().filterIsInstance<TextView>().any { it.text == "Briefing & requests" })
        assertTrue(label("Reading list").width > 0)
        assertEquals(5,briefing.pinned.size)
        val pin = briefing.pinned.first()
        assertEquals("Utensils",briefing.pinIcon(pin))
        briefing.setIcon(pin.id,"Star")
        assertEquals("Star",HomePanel(host).briefing.pinIcon(pin))
        tap("All spaces")
        assertEquals("Favorite Spaces",label("Favorite Spaces").text.toString())
        home()
        briefingSetup()
        tap("Restore full widget")
        assertNull(briefing.dashboardTarget)
        assertEquals(12,briefing.primary)
        assertEquals(5,briefing.pinned.size)
    }

    @Test fun fiveSpacesFitAndPersist() = with(panel()) {
        spacesEditor()
        for (i in 1..5) {
            tap("＋  Pin a Space")
            val fields = tree().filterIsInstance<EditText>().toList()
            fields[0].setText("Space $i")
            fields[1].setText("https://example.org/space/$i")
            tap("Save Space")
        }
        assertFalse(tree().filterIsInstance<TextView>().any { it.text.toString().contains("Pin a Space") })
        tap("Done")
        render("five")
        for (i in 1..5) assertTrue(label("Space $i").width > 0)
        assertEquals(5,Settings(host).apply { load(emptyList()) }.spaces.size)
    }
    // Fixture uses the Android 14 framework's test-only constructors via Robolectric.
    private fun installFixture(host: Activity, name: String, index: Int) {
        val user = android.os.Process.myUserHandle()
        val info = android.content.pm.ActivityInfo().apply {
            packageName = "example.app$index"
            this.name = "example.app$index.MainActivity"
            nonLocalizedLabel = name
            applicationInfo = host.applicationInfo
            icon = android.R.drawable.sym_def_app_icon
        }
        val states = Class.forName("android.content.pm.IncrementalStatesInfo").constructors
            .single { it.parameterCount == 3 }.newInstance(false,1f,0L)
        val data = Class.forName("android.content.pm.LauncherActivityInfoInternal").constructors
            .single { it.parameterCount == 3 }.newInstance(info,states,user)
        val fixture = android.content.pm.LauncherActivityInfo::class.java.declaredConstructors
            .single { it.parameterCount == 2 }.apply { isAccessible = true }
            .newInstance(host,data) as android.content.pm.LauncherActivityInfo
        val service = host.getSystemService(android.content.pm.LauncherApps::class.java)!!
        org.robolectric.Shadows.shadowOf(service).addActivity(user,fixture)
    }

    @Test fun activityLoadsAppsAndSwitchesModes() {
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        val activity = controller.get()
        listOf("Phone","WhatsApp","Messages","Tesla","Camera","Samsung Wallet")
            .forEachIndexed { i,name -> installFixture(activity,name,i) }
        controller.setup()
        val panel = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as HomePanel
        val main = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        val until = System.nanoTime() + 3_000_000_000L
        while (!panel.prefs.loaded && System.nanoTime() < until) {
            main.idle()
            Thread.yield()
        }
        assertTrue(panel.prefs.loaded)
        assertEquals(6,panel.apps.size)
        assertEquals(listOf("Phone","WhatsApp","Messages","Tesla"),
            panel.prefs.dock.map { panel.byId(it)?.title })
        panel.render("catalog")
        panel.tap("Search or ask")
        panel.input().setText("pay")
        panel.render("search")
        assertEquals("Samsung Wallet",panel.label("Samsung Wallet").text.toString())
        assertEquals("Search apps",panel.input().hint)
        panel.input().setText("What changed since this morning?")
        assertEquals("Search apps",panel.input().hint)
        panel.tap("Ask Muse")
        panel.tap("Choose Muse app")
        panel.render("choose-muse")
        val picker = panel.tree().filterIsInstance<android.widget.ListView>().first()
        picker.performItemClick(picker.getChildAt(0),0,0)
        assertEquals("What changed since this morning?",panel.input().text.toString())
        assertEquals("Ask Muse",panel.input().hint)
        assertEquals("Copy & open Muse",panel.label("Copy & open Muse").text.toString())
        assertTrue(panel.back())
        panel.edit()
        panel.tap("Favorite apps")
        panel.render("favorites")
        val list = panel.tree().filterIsInstance<android.widget.ListView>().first()
        fun choose(name: String) {
            val idx = panel.apps.indexOfFirst { it.title == name }
            list.performItemClick(list.getChildAt(idx),idx,idx.toLong())
        }
        choose("Camera")
        choose("Samsung Wallet")
        panel.tap("Done   ·   5 / 5")
        assertEquals("Camera",panel.byId(panel.prefs.dock.last())?.title)
        assertEquals(5,Settings(activity).apply { load(emptyList()) }.dock.size)
        controller.pause().stop().destroy()
    }

    @Test fun notificationDigestIsFiniteAndDoesNotDismissOriginals() = with(panel()) {
        val routing = MessageTriage(host) { 3 }
        MessageTriage.current = routing
        host.triagePrefs.edit().putBoolean("enabled",true).commit()
        try {
            repeat(5) {
                routing.queue.put(MessagePreview("k$it","app$it","Chat","Friend $it",
                    "Meet for dinner at 6?",it.toLong(),direct=true), Attention.SUMMARY)
            }
            home()
            render("catch-up-home")
            assertEquals(3,displayedPicks.size)
            tap("Chat  ·  Friend 4")
            render("catch-up-detail")
            assertEquals(3,tree().filterIsInstance<TextView>().count { it.text=="Hide" })
            assertTrue(inboxOpen)
            routing.defer(routing.queue.visible.first())
            messageInbox()
            assertEquals(4,routing.queue.visible.size)
            assertNotNull(routing.queue["k4"])
            assertTrue(back())
            assertFalse(inboxOpen)
        } finally {
            MessageTriage.current = null
        }
    }

    @Test fun drawerNeverLeavesKeyboardSpaceOnHome() = with(panel()) {
        val ime = android.view.WindowInsets.Type.ime()
        val bars = android.view.WindowInsets.Type.systemBars()
        val insets = android.view.WindowInsets.Builder()
            .setInsets(bars,android.graphics.Insets.of(0,dp(36),0,dp(48)))
            .setInsets(ime,android.graphics.Insets.of(0,0,0,dp(320)))
            .setVisible(ime,true).build()
        drawer(true)
        input().requestFocus()
        dispatchApplyWindowInsets(insets)
        assertEquals(dp(320),content.paddingBottom)
        assertTrue(back())
        assertEquals(dp(48),content.paddingBottom)
        // A late frame from the hide animation must not resize Home again.
        dispatchApplyWindowInsets(insets)
        assertEquals(dp(48),content.paddingBottom)
        render("after-keyboard")
        val search = label("Search or ask")
        val bounds = android.graphics.Rect(0,0,search.width,search.height)
        offsetDescendantRectToMyCoords(search,bounds)
        assertTrue(bounds.height() > 0 && bounds.bottom <= height - dp(48))
        assertTrue(bounds.top > height / 2)
    }

    @Test fun catchUpKeepsHomeAndShowsBothItemsFromOneApp() = with(panel()) {
        val routing = MessageTriage(host) { 3 }
        MessageTriage.current = routing
        host.triagePrefs.edit().putBoolean("enabled",true).commit()
        try {
            for (i in 1..2) routing.queue.put(MessagePreview("key$i","travel","Travel","Trip $i",
                "Check reservation $i tomorrow",i.toLong()),Attention.SUMMARY)
            home()
            val homeView = content.getChildAt(0)
            val first = displayedPicks.single()
            tap(first.line)
            assertSame(homeView,content.getChildAt(0))
            assertEquals(2,content.childCount)
            assertEquals("Check reservation 1 tomorrow",label("Check reservation 1 tomorrow").text)
            assertEquals(2,tree().filterIsInstance<TextView>().count { it.text == "Hide" })
            assertFalse(tree().filterIsInstance<TextView>().any { it.text in listOf("Open app","Open notification") })
            messageInbox()
            assertEquals(2,content.childCount)
            assertTrue(back())
            assertEquals(1,content.childCount)
            assertFalse(back())
        } finally { MessageTriage.current = null }
    }

    @Test fun bypassUsesAndroidSettingsFromBothScreens() = with(panel()) {
        essentials()
        tap("Manage bypass apps")
        assertEquals("android.settings.ZEN_MODE_SETTINGS",
            org.robolectric.Shadows.shadowOf(host).nextStartedActivity.action)
        messageSettings()
        tap("Manage bypass apps")
        assertEquals("android.settings.ZEN_MODE_SETTINGS",
            org.robolectric.Shadows.shadowOf(host).nextStartedActivity.action)
    }
}
