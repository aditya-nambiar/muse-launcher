package dev.muse.home

import android.app.Activity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Replays synthetic data only. This reports policy agreement, not device timings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationBenchmarkTest {
    @Test fun replay() {
        val model = AttentionModel.load(Robolectric.buildActivity(Activity::class.java).setup().get())
        val cases = checkNotNull(javaClass.getResourceAsStream("/notification_cases.tsv"))
            .bufferedReader().use { it.readLines() }
        assertEquals(100, cases.distinct().size)
        val results = cases.mapIndexed { i, line ->
            val (label, kind, text) = line.split('\t')
            require(kind in listOf("app", "direct", "group"))
            val message = MessagePreview("case-$i","synthetic","Example","",text,1L,
                direct = kind == "direct", group = kind == "group")
            Attention.valueOf(label) to message.route(model, emptySet())
        }
        for (expected in Attention.entries) {
            val counts = results.filter { it.first == expected }.groupingBy { it.second }.eachCount()
            println("Expected $expected -> $counts")
        }
        println("Agreement ${results.count { it.first == it.second }}/${results.size}")
    }
}
