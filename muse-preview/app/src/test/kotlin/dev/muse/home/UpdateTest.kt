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
        val quiet = p.updateCard(read("E7 202612180010 BRIEFING: Morning ready END")!!)
        assertNotNull(quiet.find("Morning ready"))
        assertNull(quiet.find("Later"))
    }
}
