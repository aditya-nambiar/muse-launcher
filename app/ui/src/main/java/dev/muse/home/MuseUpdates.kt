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
// No network, polling, ranking callbacks, notification dismissal or RemoteInput.
class MuseUpdates : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        val current = runCatching { activeNotifications }.getOrNull() ?: return
        current.forEach(::read)
    }
    override fun onNotificationPosted(sbn: StatusBarNotification) = read(sbn)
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
        if (target?.key == sbn.key) target = null
    }
    override fun onListenerDisconnected() {
        target = null
        super.onListenerDisconnected()
    }
    override fun onDestroy() {
        target = null
        super.onDestroy()
    }
    private data class Target(val key: String,val version: Long,val open: PendingIntent)
    companion object {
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
