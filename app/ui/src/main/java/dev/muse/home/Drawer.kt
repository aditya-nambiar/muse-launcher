package dev.muse.home

import android.content.ClipData
import android.content.ClipboardManager
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.*

fun HomePanel.field(hintText: String, value: String = "") = EditText(host).apply {
    hint = hintText
    setText(value)
    typeface = font
    textSize = 16f
    setTextColor(ink)
    setHintTextColor(muted)
    isSingleLine = true
    setPadding(dp(18),dp(12),dp(18),dp(12))
    background = box(surface,24,line)
    minimumHeight = dp(52)
    setSelection(value.length)
}
fun EditText.watch(action: (String) -> Unit) {
    addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?,start: Int,count: Int,after: Int) {}
        override fun afterTextChanged(s: Editable?) {}
        override fun onTextChanged(s: CharSequence?,start: Int,before: Int,count: Int) = action(s.toString())
    })
}

fun HomePanel.appList(
    page: LinearLayout, query: EditText, items: () -> List<AppEntry>,
    checked: (() -> List<String>)? = null,
    selectedPackage: ((String) -> Boolean)? = null,
    click: (AppEntry) -> Unit
): FrameLayout {
    val frame = FrameLayout(host)
    val list = ListView(host)
    val empty = text("No matching apps",16,muted).apply { gravity = Gravity.CENTER }
    frame.addView(list)
    frame.addView(empty)
    list.emptyView = empty
    page.put(frame,h=0,weight=1f)
    var results = items()
    val adapter = object : BaseAdapter() {
        override fun getCount() = results.size
        override fun getItem(position: Int) = results[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, reusable: View?, parent: ViewGroup): View {
            val app = getItem(position)
            val cell = reusable as? LinearLayout ?: row().apply {
                minimumHeight = dp(56)
                pad(2,6)
                gap(40)
                gap(10)
                flex(text("",17))
                put(text("",15,accent,600),WRAP)
            }
            cell.removeViewAt(0)
            cell.addView(appIcon(app,36),0)
            (cell.getChildAt(2) as TextView).text = app.label
            val rank = checked?.invoke()?.indexOf(app.id) ?: -1
            (cell.getChildAt(3) as TextView).text = when {
                selectedPackage?.invoke(app.pkg) == true -> "✓"
                rank >= 0 -> "✓  " + (rank + 1)
                else -> ""
            }
            return cell
        }
    }
    list.adapter = adapter
    list.setOnItemClickListener { _,_,i,_ ->
        click(results[i])
        adapter.notifyDataSetChanged()
    }
    val refresh = {
        results = items().filter { matches(it.title,query.text.toString()) }
        adapter.notifyDataSetChanged()
    }
    onRefresh = refresh
    query.watch { refresh(); list.setSelection(0) }
    return frame
}

fun HomePanel.drawer(focus: Boolean, draft: String? = null) {
    val c = page("All apps",::home,false)
    val input = field("Search apps")
    val area = appList(c,input,{ apps }) { open(it) }
    val ask = column()
    ask.put(text("Ask Muse",24,ink,550))
    val configured = museApp() != null
    val share = museIntent(android.content.Intent.ACTION_SEND) != null
    ask.put(text(if (share) "Share this text with the Muse app." else if (configured) "Copy your question and paste it in Muse. Nothing is sent automatically."
        else "Choose the Muse app once. Your question will stay here until you copy it.",16,muted),top=10)
    ask.put(button(if (share) "Share with Muse" else if (configured) "Copy & open Muse" else "Choose Muse app",true) {
        val q = input.text.toString().trim()
        val target = museApp()
        when {
            target == null -> {
                val list = page("Choose Muse app",{ drawer(true,input.text.toString()) },false)
                val filter = field("Search apps")
                list.put(filter)
                appList(list,filter,{ apps }) { choice ->
                    prefs.museId = choice.id
                    prefs.voiceShortcut = ""
                    prefs.save()
                    drawer(true,input.text.toString())
                }
            }
            q.isBlank() -> openMuse()
            share -> museIntent(android.content.Intent.ACTION_SEND,q)?.let(::launchMuse)
                ?: notice("Sharing to Muse is unavailable.")
            else -> {
                requireNotNull(host.getSystemService(ClipboardManager::class.java)).setPrimaryClip(ClipData.newPlainText("Question",q))
                open(target)
            }
        }
    },top=20)
    val askPage = scroll(ask)
    c.put(askPage,h=0,weight=1f)

    askPage.visibility = View.GONE
    val modes = row()
    val appsButton = button("Apps",true) {}
    val museButton = button("Ask Muse") {}
    fun select(muse: Boolean) {
        area.visibility = if (muse) View.GONE else View.VISIBLE
        askPage.visibility = if (muse) View.VISIBLE else View.GONE
        input.hint = if (muse) "Ask Muse" else "Search apps"
        listOf(appsButton,museButton).forEachIndexed { index,btn ->
            val active = (index == 1) == muse
            btn.background = box(if (active) accent else surface,26)
            btn.setTextColor(if (active) bg else ink)
            btn.isSelected = active
        }
        keyboard(input)
    }
    appsButton.setOnClickListener { select(false) }
    museButton.setOnClickListener { select(true) }
    modes.flex(appsButton)
    modes.gap(8)
    modes.flex(museButton)
    systemSearch?.let { go -> modes.gap(8); modes.flex(button("More") { go() }) }
    c.put(modes,top=10)
    input.imeOptions = EditorInfo.IME_ACTION_DONE
    c.put(input,top=9)
    if (draft != null) {
        input.setText(draft)
        input.setSelection(draft.length)
        select(true)
    } else if (focus) keyboard(input)
}

fun HomePanel.groupPage(index: Int) {
    val group = prefs.groups[index]
    val c = page(group.name,::home,false)
    val query = field("Find in " + group.name)
    c.put(query)
    appList(c,query,{ group.ids.mapNotNull(::byId) }) { open(it) }
    c.put(button("Edit group") { groupEditor(index) })
}

fun HomePanel.chooseApps(
    title: String, ids: List<String>, max: Int, cancel: () -> Unit, save: (List<String>) -> Unit
) {
    var selected = ids
    val c = page(title,cancel,false)
    val query = field("Search apps")
    c.put(query)
    val done = button("Done",true) { save(selected) }
    fun updateCount() {
        done.text = if (max == MAX_PINS) "Done   ·   " + selected.size + " / 5" else "Done   ·   " + selected.size
    }
    updateCount()
    val missing = selected.filter { byId(it) == null }
    if (missing.isNotEmpty()) {
        val remove = button("Remove unavailable apps (" + missing.size + ")") {}
        remove.setOnClickListener {
            selected = selected - missing.toSet()
            remove.visibility = View.GONE
            updateCount()
            onRefresh?.invoke()
        }
        c.put(remove,top=6)
    }
    appList(c,query,{ apps },{ selected }) { item ->
        val next = toggle(selected,item.id,max)
        if (next == selected) notice("Remove a favorite first.")
        selected = next
        updateCount()
    }
    c.put(done,top=10)
}

fun HomePanel.favorites() = chooseApps("Favorite apps",prefs.dock,MAX_PINS,::edit) {
    prefs.dock = it
    prefs.save()
    edit()
}
