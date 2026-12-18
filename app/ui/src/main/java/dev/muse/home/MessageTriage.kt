package dev.muse.home

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.StatusBarNotification

internal const val MESSAGE_CHANNEL = "eclipse_priority"
internal const val MESSAGE_ID = 728202
internal val Context.triagePrefs get() = getSharedPreferences("eclipse_triage",Context.MODE_PRIVATE)
internal fun Context.triageEnabled() = triagePrefs.getBoolean("enabled",false)

internal fun Context.enableTriage(on: Boolean) {
    if (on) {
        check(Build.VERSION.SDK_INT >= 35 && hasUpdates() && essentialsActive() && alerts.areNotificationsEnabled())
        alerts.createNotificationChannel(NotificationChannel(MESSAGE_CHANNEL, "Priority alerts",
            NotificationManager.IMPORTANCE_HIGH).apply {
            setBypassDnd(true)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        })
        val channel = alerts.getNotificationChannel(MESSAGE_CHANNEL)
        check(channel != null && channel.canBypassDnd() && channel.importance >= NotificationManager.IMPORTANCE_DEFAULT)
    }
    triagePrefs.edit().putBoolean("enabled",on).apply()
    MuseUpdates.triageChanged()
}

internal data class ChatItem(val message: MessagePreview,val attention: Attention,val deferred: Boolean = false)

// Android retains originals. Keep at most one extract per active key, in memory only.
internal class ChatQueue {
    private val items = linkedMapOf<String,ChatItem>()
    operator fun get(key: String) = items[key]
    val visible get() = items.values.filter { !it.deferred }
        .sortedWith(compareBy<ChatItem> { it.attention }.thenByDescending { it.message.time })
    val urgent get() = items.values.lastOrNull { !it.deferred && it.attention == Attention.PASS }
    fun refresh(m: MessagePreview) { items[m.key]?.let { items[m.key] = it.copy(message=m) } }
    fun remove(key: String) = items.remove(key) != null
    fun removeMatching(matches: (String) -> Boolean): Boolean {
        val before = items.size
        items.keys.removeAll { matches(it) }
        return before != items.size
    }
    fun clear() = items.clear()
    fun defer(item: ChatItem) {
        if (items[item.message.key] == item) items[item.message.key] = item.copy(deferred=true)
    }
    fun put(next: MessagePreview, attention: Attention): Boolean {
        val old = items[next.key]
        if (old != null && (old.message.time > next.time ||
            (old.message.body == next.body && old.message.name == next.name &&
                (old.message.time == next.time || next.time-old.message.time < 30_000)))) return false
        // A follow-up emoji must not bury a request still in the same chat.
        if (old != null && !old.deferred && (next.group || next.direct) &&
            old.attention < attention && next.snippets.contains(old.message.body)) return false
        if (attention == Attention.DISCARD) return remove(next.key)
        items.remove(next.key)
        items[next.key] = ChatItem(next,attention)
        if (items.size > 64) items.remove(items.values.maxBy { it.attention }.message.key)
        return true
    }
}

internal class MessageTriage(
    private val app: Context,
    private val remote: RemoteClassifier = PhoneJev(app),
    private val active: () -> Boolean = { app.triageEnabled() && app.essentialsActive() },
    private val blocked: (String) -> Int?
) {
    private class Request(val message: MessagePreview, val finish: (Attention?, Int) -> Unit) {
        @Volatile var valid = true
        var ready = false
        var running = false
    }
    private val main = Handler(Looper.getMainLooper())
    private val pending = linkedMapOf<String,Request>()
    val waiting get() = pending.values.map { it.message }.sortedByDescending { it.time }
    val canProcess get() = pending.values.any { !it.ready }
    fun awaiting(m: MessagePreview) = pending[m.key]?.message == m
    private val alarms = checkNotNull(app.getSystemService(AlarmManager::class.java))
    private val alarm = AlarmManager.OnAlarmListener { processNow() }
    private var due = 0L
    private var pumping = false

    // One non-wakeup alarm for the whole queue. Don't postpone the first
    // deadline on replacements, or let a noisy app starve a quieter one.
    private fun schedule() {
        if (due != 0L) return
        due = SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_HALF_HOUR
        alarms.setWindow(AlarmManager.ELAPSED_REALTIME,due,600_000L,"Eclipse pending",alarm,main)
    }
    private fun unschedule() {
        if (due != 0L) alarms.cancel(alarm)
        due = 0L
    }
    fun processIfDue() {
        if (due != 0L && SystemClock.elapsedRealtime() >= due) processNow()
    }
    fun processNow() {
        unschedule()
        pending.values.forEach { it.ready = true }
        pump()
        onChange?.invoke()
    }

    // Keep prompts isolated. Dispatch a bounded burst, rechecking the live
    // ranking just before each send. New arrivals wait for the next window.
    private fun pump() {
        if (pumping) return
        pumping = true
        try {
            while (pending.values.count { it.running } < 2) {
                val ticket = pending.values.firstOrNull { it.ready && !it.running } ?: break
                val m = ticket.message
                if (!active() || blocked(m.key) == null) {
                    remove(m.key)
                    continue
                }
                ticket.running = true
                fun complete(route: Attention?) {
                    if (pending[m.key] !== ticket) return
                    cancel(m.key)
                    val level = blocked(m.key)
                    if (level != null && active()) ticket.finish(route,level) else remove(m.key)
                    pump()
                }
                if (!remote.enabled() || SystemClock.elapsedRealtime() < resumeAt) {
                    complete(null)
                    continue
                }
                main.postAtTime({ complete(null) },ticket,SystemClock.uptimeMillis()+5000)
                remote.submit(m,{ ticket.valid },::complete)
            }
        } finally { pumping = false }
    }
    private val hidden = linkedMapOf<String,MessagePreview>()
    val recentHidden get() = hidden.values.toList().asReversed()
    private val feedback = Feedback(app)
    private val decisions = linkedMapOf<String,Pair<MessagePreview,Attention>>()
    var classified = 0
        private set
    var fallbacks = 0
        private set
    val lastFailure get() = remote.failure
    private var failures = 0
    private var resumeAt = 0L
    private fun cancel(key: String, replacing: Boolean = false) {
        val ticket = pending.remove(key) ?: return
        ticket.valid = false
        main.removeCallbacksAndMessages(ticket)
        if (!replacing && !canProcess) unschedule()
        if (ticket.running && !pumping) main.post { pump() }
        onChange?.invoke()
    }
    val queue = ChatQueue()
    private val model by lazy { AttentionModel.load(app) }
    private var lastAlert: MessagePreview? = null
    private var lastSound = -60_000L
    private val labels = android.util.LruCache<String,String>(64)
    private fun label(pkg: String): String {
        labels.get(pkg)?.let { return it }
        val pm = app.packageManager
        return runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString().take(45) }
            .getOrDefault(pkg).also { labels.put(pkg,it) }
    }
    fun receive(sbn: StatusBarNotification, replay: Boolean = false) {
        if (!app.triageEnabled()) return
        if (!sbn.eligible(app.packageName)) return remove(sbn.key)
        val importance = blocked(sbn.key)
        if (importance == null || (!replay && !app.essentialsActive())) {
            remove(sbn.key)
            return
        }
        val preview = runCatching { sbn.preview(label(sbn.packageName)) }.getOrNull() ?: return remove(sbn.key)
        classify(preview,importance,replay)
    }

    internal fun classify(preview: MessagePreview, importance: Int, replay: Boolean) {
        val key = preview.key
        if (preview.redacted) return remove(key)
        val before = pending[key]?.message ?: decisions[key]?.first
        if (before != null && before.time > preview.time) return
        if (before == preview) return
        if (before != null && preview.time - before.time < 30_000 && before.copy(time=preview.time) == preview) {
            // Android may repost the same content with a newer timestamp. Keep
            // the live target current without scheduling another inference.
            if (!pending.containsKey(key)) {
                queue.refresh(preview)
                if (key in hidden) hidden[key] = preview
                decisions[key]?.let { decisions[key] = preview to it.second }
                onChange?.invoke()
                return
            }
        }
        val names = app.triagePrefs.getStringSet("priority",emptySet()).orEmpty()
        fun finish(route: Attention, level: Int = importance) {
            val routed = if (level < NotificationManager.IMPORTANCE_DEFAULT && route == Attention.PASS)
                Attention.SUMMARY else route
            decisions.remove(key)
            decisions[key] = preview to routed
            if (decisions.size > 96) decisions.remove(decisions.keys.first())
            hidden.remove(key)
            val changed = queue.put(preview,routed)
            if (routed == Attention.DISCARD && queue[key] == null) {
                hidden[key] = preview
                if (hidden.size > 20) hidden.remove(hidden.keys.first())
            }
            if (changed) changed(replay)
        }
        val local = when {
            preview.mustInterrupt(names) -> Attention.PASS
            else -> feedback.get(preview)
        }
        val batch = local == null && !replay && preview.remoteAllowed() && remote.enabled()
        cancel(key,replacing=batch)
        if (local != null) return finish(local)
        if (!batch) return finish(preview.route(model,names))
        if (queue.remove(key)) changed(true)
        hidden.remove(key)
        decisions.remove(key)
        if (pending.size >= 64) {
            fallbacks++
            return finish(preview.route(model,names))
        }
        pending[key] = Request(preview) { route,level ->
            if (route == null || !remote.enabled()) {
                fallbacks++
                if (++failures >= 3) {
                    resumeAt = SystemClock.elapsedRealtime() + 60_000
                    failures = 0
                }
                finish(preview.route(model,names), level)
            } else {
                classified++
                failures = 0
                finish(route,level)
            }
        }
        schedule()
        onChange?.invoke()
    }
    fun remove(key: String) {
        cancel(key)
        hidden.remove(key)
        decisions.remove(key)
        if (queue.remove(key)) changed(true)
    }
    fun removeBypassed(matches: (String) -> Boolean) {
        pending.keys.filter(matches).forEach { cancel(it) }
        decisions.keys.removeAll(matches)
        hidden.keys.removeAll(matches)
        if (queue.removeMatching(matches)) changed(true)
    }
    fun teach(message: MessagePreview, route: Attention?) {
        if (message.protected) return
        feedback.save(message,route)
        if (route == null || (queue[message.key]?.message != message && hidden[message.key] != message && !awaiting(message))) return
        cancel(message.key)
        queue.remove(message.key)
        hidden.remove(message.key)
        decisions.remove(message.key)
        classify(message,blocked(message.key) ?: NotificationManager.IMPORTANCE_LOW,true)
    }
    fun defer(item: ChatItem) {
        queue.defer(item)
        changed(true)
    }
    fun clear() {
        pending.keys.toList().forEach { cancel(it) }
        decisions.clear()
        hidden.clear()
        queue.clear()
        app.alerts.cancel(MESSAGE_ID)
        lastAlert = null
        onChange?.invoke()
    }
    private fun changed(replay: Boolean) {
        val urgent = queue.urgent?.message
        if (urgent !== lastAlert) {
            if (urgent != null && !replay) {
                notifyUrgent(urgent)
                lastAlert = urgent
            } else {
                if (lastAlert != null) app.alerts.cancel(MESSAGE_ID)
                lastAlert = null
            }
        }
        onChange?.invoke()
    }

    @SuppressLint("MissingPermission")
    private fun notifyUrgent(message: MessagePreview) {
        val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(app.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val open = PendingIntent.getActivity(app,MESSAGE_ID,launch,PendingIntent.FLAG_IMMUTABLE)
        val alert = Notification.Builder(app,MESSAGE_CHANNEL)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle("Check ${message.app}")
            .setContentText("A notification may need you now")
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(android.os.SystemClock.elapsedRealtime()-lastSound < 60_000L)
            .build()
        if (android.os.SystemClock.elapsedRealtime()-lastSound >= 60_000L)
            lastSound = android.os.SystemClock.elapsedRealtime()
        try { app.alerts.notify(MESSAGE_ID,alert) } catch (_: SecurityException) { /* Home remains available. */ }
    }

    companion object {
        var current: MessageTriage? = null
        var onChange: (() -> Unit)? = null
    }
}
