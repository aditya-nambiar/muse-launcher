package dev.muse.home

import android.app.AlarmManager
import android.app.Activity
import android.app.NotificationManager
import android.os.Looper
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JevTest {
    private val app = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val sample = MessagePreview("one","example.trip","Travel","Sam","Train departs in 15 minutes",1L)
    private class Client : RemoteClassifier {
        val requests = mutableListOf<(Attention?) -> Unit>()
        var on = true
        override fun enabled() = on
        override fun submit(message: MessagePreview, valid: () -> Boolean, result: (Attention?) -> Unit) {
            assertTrue(valid())
            requests.add(result)
        }
    }
    private val client = Client()
    private val normal = NotificationManager.IMPORTANCE_DEFAULT
    private var level: Int? = normal
    private val engine = MessageTriage(app,client,{true}) { level }

    @Test fun payloadIsMinimal() {
        val data = JevApi.payload(sample).toString()
        assertTrue(data.contains(sample.body))
        for (s in listOf("Sam","example.trip","Travel")) assertFalse(data.contains(s))
        assertEquals(Attention.PASS,JevApi.parse("""{"answers":{"route":{"type":"choice","confidence":0.94,"choice":"PASS"}}}"""))
        assertEquals(Attention.SUMMARY,JevApi.parse("""{"answers":{"route":{"type":"choice","confidence":0.61,"choice":"DISCARD"}}}"""))
        assertTrue(runCatching { JevApi.parse("{}") }.isFailure)
    }

    @Test fun exclusionsAndReplaysNeverReachJev() {
        for (pkg in listOf(WHATSAPP,"com.whatsapp.w4b","org.telegram.messenger",
            "org.telegram.messenger.web","org.thunderdog.challegram","com.slack",MUSE_PACKAGE)) {
            engine.classify(sample.copy(key=pkg,pkg=pkg),normal,false)
        }
        for (text in listOf("Enter OTP","Your balance is ready","Visit https://example.org","Lab code 7532","Your prescription is ready"))
            engine.classify(sample.copy(key=text,body=text),normal,false)
        engine.classify(sample.copy(key="replay"),normal,true)
        assertTrue(client.requests.isEmpty())
    }

    @Test fun redactionsNeverAppearOrUpload() {
        for (m in listOf(sample.copy(protected=true),sample.copy(body="Private notification"),
            sample.copy(body="Sensitive notification content hidden"))) {
            engine.classify(m,normal,false)
            assertTrue(Digest.summarize(listOf(ChatItem(m,Attention.SUMMARY))).isEmpty())
        }
        assertTrue(engine.queue.visible.isEmpty())
        assertTrue(engine.recentHidden.isEmpty())
        assertTrue(client.requests.isEmpty())
    }

    @Test fun onlyLiveLatestDecisionApplies() {
        engine.classify(sample,normal,false)
        engine.processNow()
        engine.classify(sample,normal,false)
        engine.processNow()
        assertEquals(1,client.requests.size)
        engine.classify(sample.copy(body="Trip moved",time=2),normal,false)
        engine.processNow()
        client.requests[0](Attention.PASS)
        assertTrue(engine.queue.visible.isEmpty())
        client.requests[1](Attention.SUMMARY)
        assertEquals("Trip moved",engine.queue.visible.single().message.body)
        engine.classify(sample.copy(time=3),normal,false)
        engine.processNow()
        engine.remove(sample.key)
        client.requests.last()(Attention.PASS)
        assertTrue(engine.queue.visible.isEmpty())
        assertTrue(app.alerts.activeNotifications.isEmpty())
    }

    @Test fun bypassAndQuietChannelStillWin() {
        engine.classify(sample,normal,false)
        engine.processNow()
        engine.removeBypassed { true }
        client.requests.single()(Attention.PASS)
        assertTrue(engine.queue.visible.isEmpty())
        engine.classify(sample,normal,false)
        engine.processNow()
        level = NotificationManager.IMPORTANCE_LOW
        client.requests.last()(Attention.PASS)
        assertEquals(Attention.SUMMARY,engine.queue.visible.single().attention)
        assertTrue(app.alerts.activeNotifications.isEmpty())
    }

    @Test fun timeoutAndLateResultDoNotDoubleAlert() {
        engine.classify(sample,normal,false)
        engine.processNow()
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6))
        assertEquals(1,engine.fallbacks)
        val result = engine.queue.visible
        client.requests.single()(Attention.PASS)
        assertEquals(0,engine.classified)
        assertEquals(result,engine.queue.visible)
    }

    @Test fun hiddenCanBeCorrectedWithLocalMemory() {
        engine.classify(sample,normal,false)
        engine.processNow()
        client.requests.single()(Attention.DISCARD)
        assertEquals(sample,engine.recentHidden.single())
        engine.teach(sample,Attention.SUMMARY)
        assertEquals(sample,engine.queue.visible.single().message)
        val feedback = Feedback(app)
        val updated = sample.copy(time=2,body="Train departs in 20 minutes")
        assertEquals(Attention.SUMMARY,feedback.get(updated))
        assertNull(feedback.get(updated.copy(pkg="another.app")))
        assertNull(feedback.get(updated.copy(body="Train cancelled")))
        assertFalse(app.triagePrefs.all.toString().contains("Train"))
        engine.classify(updated,normal,false)
        assertEquals(1,client.requests.size)
        assertEquals(updated,engine.queue.visible.single().message)
        feedback.reset()
        assertNull(feedback.get(updated))
    }

    @Test fun burstWaitsAndRespectsRemovalAndUpdates() {
        engine.classify(sample,normal,false)
        val newer = sample.copy(time=3,body="Train leaves tomorrow")
        engine.classify(newer,normal,false)
        engine.classify(sample.copy(key="removed"),normal,false)
        engine.classify(sample.copy(key="bypass"),normal,false)
        engine.classify(sample.copy(key="also"),normal,false)
        engine.remove("removed")
        engine.removeBypassed { it == "bypass" }
        assertEquals(listOf(newer,sample.copy(key="also")),engine.waiting)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(29))
        engine.processIfDue()
        assertTrue(client.requests.isEmpty())
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(60))
        engine.processIfDue()
        assertEquals(2,client.requests.size)
        client.requests.forEach { it(Attention.SUMMARY) }
        assertTrue(engine.waiting.isEmpty())
        assertEquals(2,engine.classified)
    }

    @Test fun nonWakingAlarmFiresOnceAndCancelsWhenEmpty() {
        val alarms = Shadows.shadowOf(app.getSystemService(AlarmManager::class.java)!!)
        fun scheduled() = alarms.scheduledAlarms.filter { it.tag == "Eclipse pending" }
        val start = android.os.SystemClock.elapsedRealtime()
        engine.classify(sample,normal,false)
        engine.classify(sample.copy(key="second"),normal,false)
        val alarm = scheduled().single()
        assertEquals(AlarmManager.ELAPSED_REALTIME,alarm.type)
        assertEquals(start + Duration.ofMinutes(30).toMillis(),alarm.triggerAtMs)
        assertEquals(0L,alarm.intervalMs)
        alarms.fireAlarm(alarm)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2,client.requests.size)
        client.requests.forEach { it(Attention.SUMMARY) }
        assertTrue(scheduled().isEmpty())
        engine.classify(sample.copy(key="third"),normal,false)
        assertEquals(1,scheduled().size)
        engine.remove("third")
        assertTrue(scheduled().isEmpty())
    }

    @Test fun boundedAndSeparateBatches() {
        repeat(6) { engine.classify(sample.copy(key="item$it"),normal,false) }
        engine.processNow()
        assertEquals(2,client.requests.size)
        engine.classify(sample,normal,false)
        repeat(6) { client.requests[it](Attention.DISCARD) }
        assertEquals(6,client.requests.size)
        assertEquals(listOf(sample),engine.waiting)
        engine.teach(sample,Attention.SUMMARY)
        engine.processNow()
        assertTrue(engine.waiting.isEmpty())
        assertEquals(6,client.requests.size)
    }

    @Test fun pendingSheetOnlyShowsUnprocessedItems() {
        app.triagePrefs.edit().putBoolean("enabled",true).apply()
        MessageTriage.current = engine
        try {
            val panel = HomePanel(app)
            panel.prefs.load(emptyList())
            engine.classify(sample,normal,false)
            engine.classify(sample.copy(key="other",body="Private notification"),normal,false)
            engine.classify(sample.copy(key="critical",body="Smoke detected"),normal,false)
            panel.home()
            assertEquals(1,panel.displayedCount)
            val button = panel.findViewsWithTextList("Pending 1 notification",android.view.View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
            val icon = button.single() as android.widget.ImageView
            assertEquals(panel.dp(48),icon.layoutParams.width)
            assertEquals(panel.dp(18),icon.layoutParams.width - icon.paddingLeft - icon.paddingRight)
            assertTrue(panel.findViewsWithTextList("Pending",android.view.View.FIND_VIEWS_WITH_TEXT).isEmpty())
            assertTrue(icon.performClick())
            assertTrue(panel.pendingOpen)
            assertEquals(1,panel.findViewsWithTextList(sample.body,android.view.View.FIND_VIEWS_WITH_TEXT).size)
            assertTrue(client.requests.isEmpty())
            panel.findViewsWithTextList("Process now",android.view.View.FIND_VIEWS_WITH_TEXT).first().performClick()
            assertEquals(1,client.requests.size)
            client.requests.first()(Attention.SUMMARY)
            panel.home()
            assertEquals(0,panel.displayedCount)
            assertTrue(panel.findViewsWithTextList("Pending",android.view.View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION).isEmpty())
        } finally { MessageTriage.current = null }
    }

    private fun android.view.View.findViewsWithTextList(text: String,flags: Int) =
        arrayListOf<android.view.View>().also { findViewsWithText(it,text,flags) }
}
