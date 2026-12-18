package dev.muse.home

import android.app.Activity
import android.app.Notification
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-xhdpi")
class UpdateTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val now = Instant.parse("2026-12-18T00:12:00Z").toEpochMilli()
    private val first = "E7 202612180010 BRIEFING: Inbox sorted. DECISION: Route? DECISION: Time? END"
    private val next = "E7 202612180011 COMPLETED: Route picked. ALERT: Delay. DECISION: Time? END"
    private fun read(s: String) = MuseSnapshot.parse(s,now)

    @Test fun exactFramesAndLengthLimit() {
        assertEquals(listOf("Route?","Time?"),read(first)!!.decisions.map { it.body })
        assertEquals(Kind.ALERT,read(next)!!.lines[1].kind)
        val raw = "E7 202612180012 BRIEFING: X END"
        val limit = raw.replace("X","a".repeat(91-raw.length))
        assertEquals(90,limit.length)
        assertFalse(read(limit)!!.incomplete)
        assertTrue(read(limit.replace("a END","aa END"))!!.incomplete)
        assertTrue(read(first.dropLast(3)+"…")!!.incomplete)
        assertTrue(read(first.replace("Time?","\u202eTime?"))!!.incomplete)
        assertTrue(read("E7 202612180010 DECISION:  END")!!.incomplete)
        assertNull(read("Witcher said $first"))
        assertNull(read(first.replace("202612180010","202602300010")))
        assertNull(read(first.replace("0010","0018")))
        assertNull(read(first.replace("180010","170012")))
    }

    @Test fun replayGapsAndRepair() {
        with(activity) {
            ingest(sequenceOf(first),now)
            updates().edit().putInt("later",1).apply()
            assertEquals(read(first),ingest(sequenceOf(first,first),now))
            assertEquals(1,updates().getInt("later",0))
            assertTrue(ingest(sequenceOf(next.dropLast(5),first),now)!!.incomplete)
            assertFalse(updates().getString(UPDATE_KEY,"")!!.contains("Route"))
            assertTrue(snapshot(now)!!.incomplete)
            assertEquals(read(next),ingest(sequenceOf(next,first,next.dropLast(5)),now))
            assertEquals(0,updates().getInt("later",0))
            assertEquals(read(next),snapshot(now))
            assertNull(snapshot(now+SNAPSHOT_LIFE))
            assertFalse(updates().contains(UPDATE_KEY))
        }
    }

    @Test fun messagingHistoryAndSummaries() {
        val n = Notification.Builder(activity,"aura_conversations").setContentText("Witcher").build()
        n.extras.putParcelableArray(Notification.EXTRA_MESSAGES,arrayOf(next,first,"other").map {
            Bundle().apply { putCharSequence("text",it) }
        }.toTypedArray())
        assertEquals(read(next),activity.ingest(notificationLines(n),now))
        n.flags = Notification.FLAG_GROUP_SUMMARY
        assertFalse(notificationLines(n).any())
        val other = Notification.Builder(activity,"other").setContentText(first).build()
        assertFalse(notificationLines(other).any())
    }

    private fun View.find(s: String): View? {
        if (this is TextView && text.toString()==s) return this
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).find(s)?.let { return it }
        return null
    }
    @Test fun twoDecisionsAndQuietState() {
        val p = HomePanel(activity)
        val card = p.updateCard(read(first)!!)
        assertNotNull(card.find("Route?"))
        assertTrue(card.find("1 / 2")!!.performClick())
        assertNotNull(card.find("Time?"))
        assertNull(card.find("Approve"))
        assertNull(card.find("Inbox sorted."))
        assertFalse(read("E7 202612180010 BRIEFING: Morning ready END")!!.needsAttention(0))
        assertFalse(read(first)!!.needsAttention(3))
        assertTrue(read(first)!!.needsAttention(1))
        assertTrue(read(next)!!.needsAttention(1))
        val urgent = p.updateCard(read(next)!!)
        assertNotNull(urgent.find("Delay."))
        assertNull(urgent.find("Route picked."))
    }

    @Test fun onlyExplicitRequestsReachHome() {
        for (body in listOf("BRIEFING: Quiet","COMPLETED: Sent","TODAY: 10am",
            "BRIEFING: No verified update DECISION: An optional choice", "DECISION: Check swipe",
            "DECISION: ?", "BRIEFING: News...")) {
            assertFalse(body,read("E7 202612180011 $body END")!!.needsAttention(0))
        }
        val mixed = read("E7 202612180011 DECISION: FYI DECISION: Move meeting? END")!!
        assertEquals(1,mixed.homeDecisions(0).single().index)
        assertTrue(mixed.needsAttention(1))
        assertFalse(mixed.needsAttention(2))
        assertTrue(read("E7 202612180011 ALERT: Leave by 8 END")!!.needsAttention(0))
    }

    @Test fun routineBriefingIsRealTextOnlyOnCompactHome() {
        val item = read("E7 202612180012 BRIEFING: Inbox sorted TODAY: Lunch at noon END")!!
        assertTrue(item.showOnHome(0,true,now))
        assertFalse(item.showOnHome(0,false,now))
        val card = HomePanel(activity).updateCard(item,true,now)
        assertNotNull(card.find("Inbox sorted"))
        assertNotNull(card.find("Today  ·  Lunch at noon"))
        assertNull(card.find("Review in Muse"))
        assertNull(card.find("Later"))
        assertFalse(read("E7 202612180012 BRIEFING: Quiet END")!!.showOnHome(0,true,now))
        assertFalse(read(first.dropLast(4))!!.showOnHome(0,true,now))
    }

    @Test fun calendarDayAndActionExpiryAreIndependent() {
        val zone = java.time.ZoneId.of("America/Los_Angeles")
        val item = read(first)!!
        assertTrue(item.summaryLines(now,zone).isNotEmpty())
        assertTrue(item.summaryLines(Instant.parse("2026-12-18T08:00:00Z").toEpochMilli(),zone).isEmpty())
        assertTrue(item.showOnHome(0,false,now))
        assertTrue(item.showOnHome(3,true,now))
        assertFalse(item.showOnHome(3,false,now))
    }

    @Test fun recoveryRejectsStaleOrBrokenInputAndClearsOnLiveUpdate() {
        with(activity) {
            ingest(sequenceOf(first.dropLast(4)),now)
            assertFalse(importBriefing("anything else",now))
            assertFalse(importBriefing(next.dropLast(3),now))
            assertTrue(importBriefing(first,now))
            assertTrue(updates().getBoolean("manual",false))
            assertFalse(importBriefing(first,now))
            assertEquals(read(next),ingest(sequenceOf(next),now))
            assertFalse(updates().getBoolean("manual",false))
            assertFalse(importBriefing(first,now))
            assertFalse(importBriefing(next,now+SNAPSHOT_LIFE))
        }
    }

    @Test fun boardItemsKeepTheirOwnSourceAndLaterIndex() {
        val raw = "E7 202612180012 ACTION: D/ab-2 Check quote ACTION: T/394 Pay invoice END"
        val update = read(raw)!!
        val first = update.homeDecisions(0).first().value
        assertEquals("Check quote",first.body)
        assertEquals(BoardItem(Board.D,"ab-2"),first.item)
        assertEquals(BoardItem(Board.T,"394"),update.homeDecisions(1).single().value.item)
        assertFalse(update.needsAttention(3))
        assertTrue(activity.importBriefing(raw,now))
        assertEquals(update,activity.snapshot(now))
        val card = HomePanel(activity).updateCard(update,true,now)
        assertNotNull(card.find("Check quote"))
        assertNotNull(card.find("Details"))
        assertNull(card.find("Open Muse Dash"))
        assertNull(card.find("Review in Muse"))
        assertTrue(card.find("1 / 2")!!.performClick())
        assertNotNull(card.find("Pay invoice"))
    }

    @Test fun noGuessingFromTextOrUnverifiedTargets() {
        val selected = "aura_space_my-muse-dash"
        val other = "aura_space_fitness"
        val pinned = listOf(selected,other)
        assertEquals(selected,boardShortcut(selected,pinned))
        assertNull(boardShortcut(other,pinned))
        assertNull(boardShortcut(selected,listOf(other)))
        assertNull(boardShortcut(null,pinned))
        val plain = read("E7 202612180012 TODAY: Cancel a subscription END")!!
        assertNull(plain.lines.single().item)
        assertFalse(plain.needsAttention(0))
        for (invalid in listOf("D/ New","Z/x New","T/../x New","https://example.org Open",
            "D/123", "D/1 A ACTION: D/1 B")) {
            assertTrue(invalid,read("E7 202612180012 ACTION: $invalid END")!!.incomplete)
        }
    }

    @Test fun cyclingSwitchesTabsAndExpiredActionCannotLaunch() {
        val raw = "E7 202612180012 ACTION: D/13 Review quote ACTION: T/3 Call shop END"
        val panel = HomePanel(activity)
        panel.prefs.load(emptyList())
        val card = panel.updateCard(read(raw)!!,true,now,"aura_space_my-muse-dash")
        assertNotNull(card.find("Muse Dash  ›  Muse dashboard"))
        assertTrue(card.find("1 / 2")!!.performClick())
        assertNull(card.find("Muse Dash  ›  Muse dashboard"))
        assertNotNull(card.find("Muse Dash  ›  Tasks"))
        assertTrue(card.find("Open Muse Dash")!!.performClick())
        assertNull(org.robolectric.Shadows.shadowOf(activity).nextStartedActivity)
        assertEquals("Briefing or shortcut changed. Check the latest update.",
            org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test fun quietTemperatureExpiresIndependentlyAndNeverReplacesAction() = with(activity) {
        val cold = "E7 202612180010 F-4 BRIEFING: Quiet END"
        val hot = "E7 202612180011 F75 ACTION: T/q1 Call shop END"
        val quiet = ingest(sequenceOf(cold),now)!!
        assertFalse(quiet.showOnHome(0,true,now))
        assertEquals(-4,temperature(now)!!.degrees)
        val action = ingest(sequenceOf(hot),now)!!
        assertEquals("Call shop",action.decisions.single().body)
        assertEquals(75,temperature(now)!!.degrees)
        ingest(sequenceOf("E7 202612180012 BRIEFING: Quiet END"),now)
        assertEquals(75,temperature(now)!!.degrees)
        assertNull(temperature(action.version+TEMPERATURE_LIFE))
        assertTrue(read("E7 202612180012 F60 BRIEFING: Quiet")!!.incomplete)
        assertNull(read("E7 202612180012 F999 BRIEFING: Quiet END")!!.degreesF)
    }
}
