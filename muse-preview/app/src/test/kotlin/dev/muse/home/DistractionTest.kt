package dev.muse.home

import android.app.Activity
import android.app.Dialog
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w390dp-h844dp-xhdpi")
class DistractionTest {
    private val host = Robolectric.buildActivity(Activity::class.java).setup().get()
    private fun View.labels(): List<TextView> = when (this) {
        is TextView -> listOf(this)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).labels() }
        else -> emptyList()
    }
    private fun Dialog.labels() = window!!.decorView.labels()
    private fun Dialog.tap(key: String) {
        assertTrue(labels().first { it.text.toString()==key && it.isClickable }.performClick())
    }
    private fun Dialog.answer(hard: Boolean) {
        val expr = labels().map { it.text.toString() }.single { " + " in it || " − " in it }
        val numbers = Regex("[0-9]+").findAll(expr).map { it.value.toInt() }.toList()
        assertEquals(hard,"×" in expr)
        val result = when {
            hard -> (numbers[0]+numbers[1])*numbers[2]-numbers[3]
            expr.indexOf('+') < expr.indexOf('−') -> numbers[0]+numbers[1]-numbers[2]
            else -> numbers[0]-numbers[1]+numbers[2]
        }
        result.toString().forEach { tap(it.toString()) }
        tap("✓")
    }
    @Test fun randomRoundsRequireEveryCorrectAnswerAndStopAfterSuccess() {
        for (seed in 1..100) for (edit in listOf(true,false)) {
            val round = MathRound(edit,Random(seed))
            assertEquals(if (edit) 3 else 2,round.total)
            repeat(round.total) {
                val expr = round.current.expression
                val operands = Regex("[0-9]+").findAll(expr).map { it.value.toInt() }.toList()
                assertEquals(if (edit) 4 else 3,operands.size)
                assertEquals(operands.size,operands.distinct().size)
                assertTrue(round.current.answer in 1..9999)
                if (edit) assertTrue(operands[2] in 12..15)
                else assertTrue(expr.contains('+') && expr.contains('−'))
                assertFalse(round.submit(""))
                assertFalse(round.submit("0"))
                assertEquals(it,round.solved)
                assertTrue(round.submit(round.current.answer.toString()))
            }
            assertFalse(round.submit(round.current.answer.toString()))
        }
    }
    @Test fun threeDefaultsAndNoBypassAfterCancelOrSuccess() {
        var count = 0
        assertEquals(setOf("com.twitter.android","com.android.chrome","com.google.android.youtube"),host.distractingApps)
        host.guardLaunch("com.google.android.apps.youtube.music","Music") { count++ }
        assertEquals(1,count)
        for (pkg in host.distractingApps) {
            host.guardLaunch(pkg,"Test") { count++ }
            ShadowDialog.getLatestDialog().apply {
                answer(false)
                tap("Cancel")
                assertFalse(isShowing)
            }
        }
        assertEquals(1,count)
        repeat(2) {
            host.guardLaunch("com.android.chrome","Chrome") { count++ }
            ShadowDialog.getLatestDialog().apply {
                tap("0")
                tap("✓")
                assertTrue(labels().any { it.text=="Try that one again" })
                answer(false)
                assertTrue(isShowing)
                answer(false)
                assertFalse(isShowing)
            }
            assertEquals(it+2,count)
        }
    }
    @Test fun cancellingEditDoesNotCommitAndEmptySelectionPersists() {
        val defaults = host.distractingApps
        host.changeDistractions(emptySet()) { fail("Unexpected save") }
        ShadowDialog.getLatestDialog().apply { repeat(2) { answer(true) }; cancel() }
        assertEquals(defaults,host.distractingApps)
        var saves = 0
        host.changeDistractions(emptySet()) { saves++ }
        ShadowDialog.getLatestDialog().apply { repeat(3) { answer(true) } }
        assertEquals(1,saves)
        assertTrue(host.applicationContext.distractingApps.isEmpty())
    }
}
