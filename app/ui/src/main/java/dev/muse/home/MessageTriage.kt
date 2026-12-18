package dev.muse.home

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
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

internal class MessageTriage(private val app: Context, private val blocked: (String) -> Int?) {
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
        val preview = runCatching { sbn.preview(label(sbn.packageName)) }.getOrNull() ?: return
        val names = app.triagePrefs.getStringSet("priority",emptySet()).orEmpty()
        val decision = preview.route(model,names)
        // Respect silent channels. A muted conversation never gets promoted to sound.
        val routed = if (importance < NotificationManager.IMPORTANCE_DEFAULT && decision == Attention.PASS)
            Attention.SUMMARY else decision
        if (queue.put(preview,routed)) changed(replay)
    }
    fun remove(key: String) {
        if (queue.remove(key)) changed(true)
    }
    fun removeBypassed(matches: (String) -> Boolean) {
        if (queue.removeMatching(matches)) changed(true)
    }
    fun defer(item: ChatItem) {
        queue.defer(item)
        changed(true)
    }
    fun clear() {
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
