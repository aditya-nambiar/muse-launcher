package dev.muse.home

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.random.Random

// Match packages, not localized titles or launcher activity aliases. A saved empty set is intentional.
private val initialDistractions = setOf("com.twitter.android","com.android.chrome","com.google.android.youtube")
private val Context.rules get() = getSharedPreferences("eclipse_distractions",Context.MODE_PRIVATE)
internal val Context.distractingApps: Set<String>
    get() = rules.getStringSet("packages",null)?.toSet() ?: initialDistractions

internal data class Problem(val expression: String, val answer: Int)

internal class MathRound(val editing: Boolean, private val random: Random = Random.Default) {
    val total = if (editing) 3 else 2
    var solved = 0
        private set
    var current = next()
        private set

    private fun next(): Problem {
        // Disjoint ranges prevent cancelling terms and keep every step positive.
        val a = random.nextInt(71,99)
        val b = random.nextInt(22,44)
        val c = random.nextInt(54,70)
        if (editing) {
            val factor = random.nextInt(12,16)
            return Problem("($a + $b) × $factor − $c",(a + b) * factor - c)
        }
        return if (solved == 0) Problem("$a + $b − $c",a + b - c)
        else Problem("$a − $b + $c",a - b + c)
    }

    fun submit(input: String): Boolean {
        if (solved == total || input.toIntOrNull() != current.answer) return false
        solved++
        if (solved < total) current = next()
        return true
    }
}

// A successful round authorizes one callback. No global unlocked state or grace period.
internal fun Activity.mathChallenge(title: String, editing: Boolean = false, done: () -> Unit) {
    if (isFinishing || isDestroyed) return
    val round = MathRound(editing)
    val dialog = Dialog(this,android.R.style.Theme_Material_Dialog_NoActionBar)
    val font = Typeface.createFromAsset(assets,"muse_dm.ttf")
    fun dp(value: Int) = (resources.displayMetrics.density * value + .5f).toInt()
    fun shape(tint: Int,radius: Int) = GradientDrawable().apply {
        setColor(tint)
        cornerRadius = dp(radius).toFloat()
    }
    fun label(value: String,size: Int,tint: Int = ink) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        typeface = font
        setTextColor(tint)
        gravity = Gravity.CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }
    val panel = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18),dp(20),dp(18),dp(4))
    }
    val step = label("",14,accent)
    val question = label("",if (editing) 22 else 25)
    val answer = label("",23)
    val error = label("",14,accent)
    step.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    error.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    fun update() {
        step.text = "Question ${round.solved+1} of ${round.total}"
        question.text = round.current.expression
    }
    update()
    panel.addView(label(title,20),FILL,WRAP)
    panel.addView(step,FILL,dp(32))
    panel.addView(question,FILL,dp(58))
    answer.background = shape(surface,16)
    answer.hint = "Answer"
    answer.setHintTextColor(muted)
    panel.addView(answer,FILL,dp(50))
    panel.addView(error,FILL,dp(30))
    fun submit() {
        if (!dialog.isShowing) return
        val valid = round.submit(answer.text.toString())
        answer.text = ""
        when {
            !valid -> error.text = "Try that one again"
            round.solved == round.total -> {
                dialog.dismiss()
                if (!isFinishing && !isDestroyed) done()
            }
            else -> update()
        }
    }
    for (keys in listOf("123","456","789","⌫0✓")) {
        val row = LinearLayout(this)
        for (key in keys) {
            val button = label(key.toString(),21,if (key == '✓') bg else ink)
            button.background = shape(if (key == '✓') accent else surface,18)
            if (key == '⌫') button.contentDescription = "Delete digit"
            if (key == '✓') button.contentDescription = "Check answer"
            button.setOnClickListener {
                error.text = ""
                when (key) {
                    '✓' -> submit()
                    '⌫' -> answer.text = answer.text.dropLast(1)
                    else -> if (answer.length() < 5) answer.append(key.toString())
                }
            }
            row.addView(button,LinearLayout.LayoutParams(0,dp(50),1f).apply { setMargins(dp(3),dp(3),dp(3),dp(3)) })
        }
        panel.addView(row,FILL,WRAP)
    }
    panel.addView(label("Cancel",16,muted).apply { setOnClickListener { dialog.cancel() } },FILL,dp(48))
    dialog.setContentView(ScrollView(this).apply { addView(panel) })
    dialog.window?.apply {
        setBackgroundDrawable(shape(bg,28))
        setDimAmount(.72f)
        setLayout(minOf(dp(360),resources.displayMetrics.widthPixels-dp(32)),WRAP)
    }
    dialog.setOwnerActivity(this)
    dialog.show()
}

internal fun Activity.guardLaunch(pkg: String, name: String, launch: () -> Unit) {
    if (pkg in distractingApps) mathChallenge("Open $name",done=launch) else launch()
}

internal val AppEntry.pkg get() = info.componentName.packageName

internal fun HomePanel.distractionGroup() {
    val c = page("Distracting apps",::home,false)
    val selected = host.distractingApps
    c.put(text("Solve two questions each time you open an app.",14,muted))
    val query = field("Find an app")
    c.put(query,top=12)
    appList(c,query,{ apps.filter { it.pkg in selected } }) { open(it) }
    c.put(button("Edit distracting apps") { editDistractions(::distractionGroup) },top=8)
}

internal fun Activity.changeDistractions(next: Set<String>, saved: () -> Unit) {
    if (next == distractingApps) return saved()
    mathChallenge("Save app changes",editing=true) {
        rules.edit().putStringSet("packages",next.toSet()).apply()
        saved()
    }
}

internal fun HomePanel.editDistractions(back: () -> Unit) {
    val selected = host.distractingApps.toMutableSet()
    val c = page("Distracting apps",back,false)
    c.put(text("Select apps to challenge across profiles. Saving changes takes three harder questions.",14,muted))
    val query = field("Search apps")
    c.put(query,top=12)
    // Different activities and profiles for the same app share one rule.
    fun entries() = apps.distinctBy { it.pkg }
    val save = button("Save changes",true) {
        host.changeDistractions(selected.toSet(),back)
    }
    appList(c,query,::entries,selectedPackage = { it in selected }) {
        if (!selected.add(it.pkg)) selected.remove(it.pkg)
    }
    c.put(save,top=8)
}
