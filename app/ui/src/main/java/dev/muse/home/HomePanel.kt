package dev.muse.home

import android.app.Activity
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import android.widget.Space as SpaceView
import dev.muse.home.Space
import android.widget.LinearLayout.LayoutParams as LP

const val FILL = -1
const val WRAP = -2
val bg = Color.rgb(14,16,25)
val surface = Color.rgb(32,34,47)
val ink = Color.rgb(245,244,253)
val muted = Color.rgb(182,183,207)
val accent = Color.rgb(198,182,255)
val line = Color.rgb(53,55,73)

class HomePanel(val host: Activity, val systemSearch: (() -> Unit)? = null) : FrameLayout(host) {
    val prefs = Settings(host)
    internal val briefing = Briefing(this)
    internal var wasDefault = false
    internal var inboxOpen = false
    internal var pendingOpen = false
    internal var displayedCount = 0
    internal var spacePageOffset = 0
    internal var displayedPicks = emptyList<Highlight>()
    private var chatsChanged = false
    private val refreshChats = Runnable {
        if (!isAttachedToWindow || !prefs.loaded || !hasWindowFocus()) return@Runnable
        if (returnTo == null) renderHome(spacePageOffset)
        else if (pendingOpen && pendingMessages().isEmpty()) home()
        else if (inboxOpen) messageInbox(pendingOpen)
        chatsChanged = false
    }
    private val onChats: () -> Unit = {
        chatsChanged = true
        removeCallbacks(refreshChats)
        if (hasWindowFocus()) postDelayed(refreshChats,150)
    }
    internal var displayedSnapshot: MuseSnapshot? = null
    internal var displayedWeather: Temperature? = null
    internal var displayedDate: java.time.LocalDate? = null
    internal var updateScreen: (() -> Unit)? = null
    internal fun visibleUpdate(): MuseSnapshot? {
        if (host.hasUpdates()) return host.snapshot()
        if (host.updates().contains(UPDATE_KEY)) host.updates().edit().clear().apply()
        return null
    }
    internal fun homeWeather() = host.temperature()
    internal fun homeSnapshot() = visibleUpdate()?.takeIf {
        !briefing.spaceMode && !host.updates().getBoolean("hidden",false) &&
            it.showOnHome(host.updates().getInt("later",0),briefing.dashboardTarget != null,System.currentTimeMillis())
    }
    private val refreshUpdates = Runnable {
        if (!isAttachedToWindow || !prefs.loaded) return@Runnable
        if (returnTo == null) {
            if (displayedSnapshot != homeSnapshot() || displayedWeather != homeWeather() ||
                (displayedSnapshot != null && displayedDate != java.time.LocalDate.now())) renderHome(spacePageOffset)
        } else updateScreen?.invoke()
    }
    private val updateListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
        if (key == UPDATE_KEY || key == null) {
            removeCallbacks(refreshUpdates)
            post(refreshUpdates)
        }
    }
    internal fun trackExpiry(value: MuseSnapshot?, weather: Temperature? = null) {
        removeCallbacks(refreshUpdates)
        if (value == null && weather == null) return
        val now = System.currentTimeMillis()
        val expiry = minOf(value?.let { it.version + SNAPSHOT_LIFE } ?: Long.MAX_VALUE,
            weather?.expires ?: Long.MAX_VALUE)
        val zone = java.time.ZoneId.systemDefault()
        val midnight = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            .plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        // Re-evaluate the date once, without an alarm or waking the phone.
        postDelayed(refreshUpdates,(minOf(expiry,midnight) - now).coerceAtLeast(1))
    }
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus || !prefs.loaded) return
        // A replaced page may still be unmeasured on the first frame after resume.
        ensurePageLayout()
        MessageTriage.current?.processIfDue()
        if ((returnTo == null || inboxOpen) &&
            (chatsChanged || displayedPicks != highlights() || displayedCount != pendingMessages().size)) refreshChats.run()
        if (briefing.refreshNeeded() || wasDefault != isHomeApp()) home()
        else refreshUpdates.run()
    }

    val density = resources.displayMetrics.density
    fun dp(n: Int) = if (n < 0) n else (n*density+.5f).toInt()
    val font = Typeface.createFromAsset(resources.assets, "muse_dm.ttf")
    val glyphs = resources.assets.open("muse_icons.tsv").bufferedReader().useLines {
        it.map { row -> val (key, name, tags) = row.split('\t'); Glyph(key, name, tags) }.toList()
    }
    private val images = mutableMapOf<String,Bitmap>()
    private fun bitmap(file: String) = images.getOrPut(file) {
        resources.assets.open(file).use { BitmapFactory.decodeStream(it)!! }
    }
    var apps = listOf<AppEntry>()
    private var returnTo: (() -> Unit)? = null
    private var catalog: Catalog? = null
    private var editAfterLoad = false
    // A repeated HOME intent during an app transition should not tear down a
    // measured Home and reinflate its RemoteViews. Focus handles data changes.
    internal fun returnHome(editHome: Boolean) {
        val page = content.getChildAt(0) as? ScrollView
        if (!editHome && prefs.loaded && returnTo == null && spacePageOffset == 0 &&
            page != null && page.width > 0 && page.height > 0 && page.scrollY == 0 &&
            page.childCount == 1 && page.getChildAt(0).height > 0 && !briefing.refreshNeeded()) {
            ensurePageLayout()
            return
        }
        openLauncher(editHome)
    }

    internal fun openLauncher(editHome: Boolean) {
        editAfterLoad = editHome && !prefs.loaded
        if (!prefs.loaded) return
        home()
        if (editHome) edit()
    }
    var navInset = 0
    private var imeInset = 0
    private fun applyBottomInset() {
        // Gboard can finish hiding after the drawer is detached without a final
        // zero IME inset. Only a screen with a text editor may reserve that space.
        val keyboard = if (returnTo != null && !inboxOpen && content.findFocus() is EditText)
            imeInset else 0
        content.setPadding(content.paddingLeft,content.paddingTop,content.paddingRight,
            maxOf(dp(20),navInset,keyboard))
    }
    val content = FrameLayout(host)
    val wallpaper = ImageView(host).apply {
        setImageBitmap(bitmap("muse_horizon.png"))
        scaleType = ImageView.ScaleType.FIT_XY
    }
    var onRefresh: (() -> Unit)? = null
    init {
        setBackgroundColor(bg)
        addView(wallpaper, LayoutParams(FILL, dp(285)))
        addView(content, LayoutParams(FILL,FILL))
        content.addView(startingHome(), LayoutParams(FILL,FILL))
        setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            navInset = bars.bottom
            imeInset = if (insets.isVisible(WindowInsets.Type.ime()))
                insets.getInsets(WindowInsets.Type.ime()).bottom else 0
            content.setPadding(bars.left,maxOf(bars.top,dp(36)),bars.right,content.paddingBottom)
            applyBottomInset()
            insets
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestApplyInsets()
        MessageTriage.onChange = onChats
        host.updates().registerOnSharedPreferenceChangeListener(updateListener)
        briefing.start()
        catalog = Catalog(host) { entries ->
            apps = entries
            prefs.load(entries)
            val refresh = onRefresh
            if (returnTo == null) openLauncher(editAfterLoad) else refresh?.invoke()
        }.also { it.start() }
    }

    override fun onDetachedFromWindow() {
        if (MessageTriage.onChange === onChats) MessageTriage.onChange = null
        removeCallbacks(refreshChats)
        removeCallbacks(repairLayout)
        host.updates().unregisterOnSharedPreferenceChangeListener(updateListener)
        removeCallbacks(refreshUpdates)
        briefing.stop()
        catalog?.stop()
        catalog = null
        super.onDetachedFromWindow()
    }

    fun notice(text: String) = Toast.makeText(host,text,Toast.LENGTH_SHORT).show()
    fun back(): Boolean {
        val fn = returnTo ?: return false
        fn()
        return true
    }
    fun show(view: View, onBack: (() -> Unit)? = null) {
        requireNotNull(host.getSystemService(InputMethodManager::class.java)).hideSoftInputFromWindow(windowToken,0)
        content.findFocus()?.clearFocus()
        imeInset = 0
        onRefresh = null
        updateScreen = null
        inboxOpen = false
        pendingOpen = false
        displayedCount = 0
        displayedPicks = emptyList()
        returnTo = onBack
        wallpaper.visibility = if (onBack == null) VISIBLE else GONE
        content.removeAllViews()
        content.addView(view, LayoutParams(FILL,FILL))
        ensurePageLayout()
        applyBottomInset()
        requestApplyInsets()
    }

    private val repairLayout = Runnable {
        if (!isAttachedToWindow || width <= 0 || height <= 0) return@Runnable
        val page = content.getChildAt(0)
        if (page == null || (page is ScrollView && page.childCount == 0)) {
            if (prefs.loaded) home()
            return@Runnable
        }
        val body = (page as? ScrollView)?.getChildAt(0) ?: page
        if (page.width == 0 || page.height == 0 || body.width == 0 || body.height == 0) {
            body.forceLayout()
            page.forceLayout()
            content.forceLayout()
            requestLayout()
        }
    }

    private fun ensurePageLayout() {
        removeCallbacks(repairLayout)
        postOnAnimation(repairLayout)
    }

    internal fun showInbox(sheet: View) {
        // Keep Home as the backdrop. Only the sheet is interactive or accessible.
        if (inboxOpen) content.removeViewAt(content.childCount - 1)
        content.getChildAt(0).importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        content.getChildAt(0).clearFocus()
        returnTo = ::home
        inboxOpen = true
        applyBottomInset()
        content.addView(sheet, LayoutParams(FILL,FILL))
    }

    fun open(app: AppEntry, voice: String = "") {
        host.guardLaunch(app.pkg,app.label) { launchEntry(app,voice) }
    }

    private fun launchEntry(app: AppEntry, voice: String) {
        val service = catalog ?: return
        try {
            if (voice.isEmpty()) service.launch(app) else service.launchShortcut(app,voice)
            if (returnTo != null) home()
        } catch (_: RuntimeException) { notice("Unavailable. Check the app or shortcut in Edit home.") }
    }
    fun shortcuts(app: AppEntry) = runCatching { catalog?.shortcuts(app).orEmpty() }.getOrDefault(emptyList())
    fun byId(id: String) = apps.find { it.id == id }
    fun appIcon(app: AppEntry, size: Int = 36) = ImageView(host).apply {
        layoutParams = LP(dp(size),dp(size))
        catalog?.bind(this,app,prefs.themedIcons)
    }
    fun openSpace(space: Space) {
        if (!validSpace(space.url)) return
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(space.url)).addCategory(Intent.CATEGORY_BROWSABLE)
        val target = intent.resolveActivity(host.packageManager)?.packageName
        val app = apps.firstOrNull { it.personal && it.pkg == target }
        host.guardLaunch(target.orEmpty(),app?.label ?: space.name) {
            try { host.startActivity(intent) }
            catch (_: RuntimeException) { notice("No app available to open this Space.") }
        }
    }

    fun column() = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
    fun row() = LinearLayout(host).apply { gravity = Gravity.CENTER_VERTICAL }
    fun box(color: Int, radius: Int = 18, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1),stroke)
    }

    fun text(value: String, size: Int = 16, color: Int = ink, weight: Int = 450) = TextView(host).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        typeface = Typeface.create(font,weight,false)
        includeFontPadding = false
        gravity = Gravity.CENTER_VERTICAL
        letterSpacing = -0.015f
    }
    fun glyph(name: String, size: Int = 20, color: Int = ink) = ImageView(host).apply {
        setImageBitmap(bitmap("muse/$name.png"))
        setColorFilter(color)
        layoutParams = LP(dp(size),dp(size))
    }
    fun button(title: String, primary: Boolean = false, action: () -> Unit) =
        text(title,16,if (primary) bg else ink, if (primary) 650 else 500).apply {
            gravity = Gravity.CENTER
            background = box(if (primary) accent else surface,30)
            setPadding(dp(10),dp(9),dp(10),dp(9))
            minimumHeight = dp(48)
            setOnClickListener { action() }
        }

    fun iconButton(key: String, label: String, action: () -> Unit) = glyph(key,48).apply {
        contentDescription = label
        setPadding(dp(13),dp(13),dp(13),dp(13))
        setOnClickListener { action() }
    }
    fun LinearLayout.put(child: View, w: Int = FILL, h: Int = WRAP, weight: Float = 0f, top: Int = 0) {
        addView(child,LP(dp(w),dp(h),weight).apply { topMargin = dp(top) })
    }
    fun LinearLayout.flex(child: View, h: Int = WRAP) = put(child,0,h,1f)
    fun LinearLayout.gap(n: Int) = put(SpaceView(host),n,n)
    fun LinearLayout.pad(x: Int = 24, y: Int = 0) = setPadding(dp(x),dp(y),dp(x),dp(y))
    fun LinearLayout.rule() = put(View(host).apply { setBackgroundColor(line) }, FILL,1)
    fun caption(label: String) = text(label.uppercase(),11,muted,650).apply { letterSpacing = .14f }
    fun scroll(child: View) = ScrollView(host).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        addView(child,LayoutParams(FILL,WRAP))
    }
    fun page(title: String, goBack: () -> Unit, scrolling: Boolean = true): LinearLayout {
        val c = column()
        c.pad(24,8)
        val nav = row()
        nav.addView(iconButton("ArrowLeft","Back",goBack))
        nav.flex(text(title,23,ink,550).apply { gravity = Gravity.CENTER })
        nav.gap(48)
        c.put(nav)
        c.gap(16)
        show(if (scrolling) scroll(c) else c,goBack)
        return c
    }

    fun keyboard(field: EditText) {
        field.requestFocus()
        field.post {
            if (field.isAttachedToWindow && field.hasFocus())
                requireNotNull(host.getSystemService(InputMethodManager::class.java)).showSoftInput(field,0)
        }
    }
}
