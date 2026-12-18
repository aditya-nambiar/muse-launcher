package dev.muse.home

import android.app.Activity
import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

internal const val UPDATE_STORE = "eclipse_updates"
internal const val UPDATE_KEY = "snapshot"
internal fun Context.updates() = getSharedPreferences(UPDATE_STORE,Context.MODE_PRIVATE)
internal fun Context.hasUpdates() =
    getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(
        ComponentName(this,MuseUpdates::class.java)) == true

internal fun Context.snapshot(now: Long = System.currentTimeMillis()): MuseSnapshot? {
    val data = updates()
    val raw = data.getString(UPDATE_KEY,null) ?: return null
    val value = MuseSnapshot.parse(raw,now)
    if (value == null) data.edit().clear().apply()
    return value
}

internal fun Context.ingest(messages: Sequence<String>, now: Long): MuseSnapshot? {
    val before = snapshot(now)
    var best = before
    var save: String? = null
    for (raw in messages) {
        val candidate = MuseSnapshot.parse(raw,now) ?: continue
        if (best.accepts(candidate)) {
            best = candidate
            save = if (candidate.incomplete) raw.take(16) else raw
        }
    }
    if (save != null) updates().edit().clear().putString(UPDATE_KEY,save).apply()
    return best
}

// Manual recovery is explicit and cannot replace a newer snapshot or
// dismiss a request with a broken message. Remember its provenance.
internal fun Context.importBriefing(input: String, now: Long): Boolean {
    val raw = input.trim()
    val item = MuseSnapshot.parse(raw,now) ?: return false
    if (item.incomplete || !snapshot(now).accepts(item)) return false
    updates().edit().clear().putString(UPDATE_KEY,raw).putBoolean("manual",true).apply()
    return true
}

@Suppress("DEPRECATION")
internal fun notificationLines(n: Notification): Sequence<String> = sequence {
    if (n.channelId != "aura_conversations" && n.channelId != "aura_task_updates") return@sequence
    if (n.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_FOREGROUND_SERVICE) != 0) return@sequence
    fun line(value: CharSequence?) = value?.takeIf { it.length in 16..4096 && it.startsWith("E7 ") }?.toString()
    n.extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.forEach {
        val bundle = it as? Bundle ?: return@forEach
        line(bundle.getCharSequence("text"))?.let { text -> yield(text) }
    }
    line(n.extras.getCharSequence(Notification.EXTRA_TEXT))?.let { yield(it) }
    line(n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.let { yield(it) }
}

// Keep this opt-in service independent from Kvaesitso's general notification repository.
// Scheduled Muse messages remain local. Remote classification requires explicit provisioning and opt-in.
class MuseUpdates : NotificationListenerService() {
    private val chats by lazy { MessageTriage(applicationContext) { key ->
        val rank = Ranking()
        if (currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY &&
            currentRanking.getRanking(key,rank) && !rank.matchesInterruptionFilter() &&
            !rank.isSuspended && rank.importance > NotificationManager.IMPORTANCE_MIN)
            rank.importance else null
    } }
    private fun restoreChats() {
        chats.clear()
        if (!triageEnabled() || !essentialsActive()) return
        runCatching { activeNotifications }.getOrNull()?.forEach { chats.receive(it,true) }
    }
    private val requests = mutableMapOf<String, ReviewTarget>()
    private fun syncReview() {
        if (Build.VERSION.SDK_INT < 35) return
        val source = requests.maxByOrNull { it.value.posted }
        val rank = Ranking()
        if (source == null || currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_PRIORITY ||
            !essentialsActive() || !currentRanking.getRanking(source.key,rank) ||
            rank.matchesInterruptionFilter()) {
            alerts.cancel(REVIEW_ID)
        } else {
            try { postReview(source.value) } catch (_: SecurityException) { alerts.cancel(REVIEW_ID) }
        }
    }
    override fun onInterruptionFilterChanged(filter: Int) {
        if (requests.isNotEmpty()) syncReview()
        restoreChats()
    }
    override fun onNotificationRankingUpdate(rankingMap: RankingMap) {
        if (connected !== this || currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_PRIORITY) return
        // Android re-ranks active items when the user edits allowed apps. Drop
        // duplicates without re-reading notification bodies or sounding an alert.
        val rank = Ranking()
        chats.removeBypassed { key ->
            rankingMap.getRanking(key,rank) && rank.matchesInterruptionFilter()
        }
    }
    override fun onListenerConnected() {
        super.onListenerConnected()
        val current = runCatching { activeNotifications }.getOrNull() ?: return
        connected = this
        JevVault.prepare(applicationContext)
        MessageTriage.current = chats
        if (triageEnabled() && essentialsActive()) current.forEach { chats.receive(it,true) }
        requests.clear()
        current.forEach { source -> reviewTarget(source)?.let { requests[source.key] = it } }
        current.forEach(::read)
        syncReview()
    }
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != MUSE_PACKAGE) return chats.receive(sbn)
        if (sbn.user != Process.myUserHandle()) return
        val request = reviewTarget(sbn)
        if (request != null) {
            requests[sbn.key] = request
            syncReview()
        } else if (requests.remove(sbn.key) != null) syncReview()
        read(sbn)
    }
    private fun read(sbn: StatusBarNotification) {
        if (sbn.packageName != MUSE_PACKAGE || sbn.user != Process.myUserHandle()) return
        if (target?.key == sbn.key) target = null
        val n = sbn.notification
        val lines = runCatching { notificationLines(n).toList() }.getOrNull() ?: return
        if (lines.isEmpty()) return
        val now = System.currentTimeMillis()
        val best = ingest(lines.asSequence(),now) ?: return
        val intent = n.contentIntent ?: return
        if (!best.incomplete && intent.isActivity && intent.creatorPackage == MUSE_PACKAGE &&
            intent.creatorUid == sbn.uid && lines.any { MuseSnapshot.parse(it,now) == best }) {
            target = Target(sbn.key,best.version,intent)
        }
    }
    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName != MUSE_PACKAGE) return chats.remove(sbn.key)
        if (requests.remove(sbn.key) != null) syncReview()
        if (target?.key == sbn.key) target = null
    }
    override fun onListenerDisconnected() {
        disconnect()
        super.onListenerDisconnected()
    }
    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }
    private fun disconnect() {
        if (connected === this) {
            connected = null
            MessageTriage.current = null
            chats.clear()
            target = null
            requests.clear()
            alerts.cancel(REVIEW_ID)
        }
    }
    private data class Target(val key: String,val version: Long,val open: PendingIntent)
    companion object {
        private var connected: MuseUpdates? = null
        // User-initiated recovery only. Re-read live Muse entries without
        // replaying other apps or asking the network to poll for updates.
        internal fun recheck(): Boolean {
            val service = connected ?: return false
            return runCatching {
                service.activeNotifications.orEmpty().forEach(service::read)
                true
            }.getOrDefault(false)
        }
        // Resolve the exact live notification on explicit tap, never an app's
        // default activity, an action button, or a saved intent from an older item.
        internal fun currentTargets(items: List<ChatItem>, pending: Boolean = false): Map<String,PendingIntent> {
            val service = connected ?: return emptyMap()
            if (Build.VERSION.SDK_INT < 35 || !service.triageEnabled() || !service.essentialsActive())
                return emptyMap()
            val byKey = items.filter {
                !it.message.redacted && (if (pending) service.chats.awaiting(it.message)
                    else service.chats.queue[it.message.key] == it)
            }
                .associateBy { it.message.key }
            if (byKey.isEmpty()) return emptyMap()
            return runCatching {
                service.getActiveNotifications(byKey.keys.toTypedArray()).orEmpty().mapNotNull { sbn ->
                    val item = byKey[sbn.key] ?: return@mapNotNull null
                    sbn.contentTarget(item.message,service.packageName)?.let { sbn.key to it }
                }.toMap()
            }.getOrDefault(emptyMap())
        }
        internal fun modeChanged() { connected?.syncReview(); triageChanged() }
        internal fun triageChanged() { connected?.restoreChats() }
        private var target: Target? = null
        @Suppress("DEPRECATION")
        internal fun review(activity: Activity, version: Long): Boolean {
            if (!activity.hasWindowFocus() || activity.isFinishing) return false
            val current = target?.takeIf { it.version == version } ?: return false
            return try {
                // Explicit user tap from a visible Home activity, only for Muse's own activity.
                val options = if (Build.VERSION.SDK_INT >= 34) {
                    val mode = if (Build.VERSION.SDK_INT >= 36)
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
                    else ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(mode).toBundle()
                } else null
                current.open.send(activity,0,null,null,null,null,options)
                true
            } catch (_: PendingIntent.CanceledException) {
                target = null
                false
            } catch (_: SecurityException) {
                false
            }
        }
    }
}

internal fun StatusBarNotification.contentTarget(shown: MessagePreview, launcher: String): PendingIntent? {
    if (Build.VERSION.SDK_INT < 35 || shown.protected || shown.key != key || shown.pkg != packageName ||
        !eligible(launcher) || preview(shown.app) != shown) return null
    return notification.contentIntent?.takeIf {
        it.isActivity && it.isImmutable && it.creatorUid == uid && it.creatorPackage == packageName
    }
}
