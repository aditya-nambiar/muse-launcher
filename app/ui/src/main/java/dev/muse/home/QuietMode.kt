package dev.muse.home

import android.annotation.SuppressLint
import android.app.AutomaticZenRule
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AndroidSettings
import android.service.notification.Condition
import android.service.notification.StatusBarNotification
import android.service.notification.ZenPolicy

private const val MODE = "Eclipse essentials"
internal const val REVIEW_CHANNEL = "eclipse_muse_review"
internal const val REVIEW_ID = 728201
internal val Context.alerts get() = requireNotNull(getSystemService(NotificationManager::class.java))

internal fun essentialsPolicy(): ZenPolicy = ZenPolicy.Builder()
    .disallowAllSounds()
    .allowMedia(true)
    .allowAlarms(true)
    .allowCalls(ZenPolicy.PEOPLE_TYPE_ANYONE)
    .allowConversations(ZenPolicy.CONVERSATION_SENDERS_NONE)
    .apply { if (Build.VERSION.SDK_INT >= 35) allowPriorityChannels(true) }
    .hideAllVisualEffects()
    .build()

private fun Context.conditionId() = Condition.newId(this).appendPath("essentials").build()

private fun Context.ourRule() = alerts.automaticZenRules.entries.firstOrNull {
    it.value.conditionId == conditionId()
}

internal fun Context.essentialsActive(): Boolean {
    if (Build.VERSION.SDK_INT < 35 || !alerts.isNotificationPolicyAccessGranted) return false
    return runCatching {
        val id = ourRule()?.key ?: return false
        alerts.getAutomaticZenRuleState(id) == Condition.STATE_TRUE
    }.getOrDefault(false)
}

internal fun Context.reviewAllowed() = alerts.areNotificationsEnabled() &&
    alerts.getNotificationChannel(REVIEW_CHANNEL)?.let {
        it.canBypassDnd() && it.importance >= NotificationManager.IMPORTANCE_DEFAULT
    } == true

private val Context.modePrefs get() = getSharedPreferences("eclipse_essentials", Context.MODE_PRIVATE)

// Only change the app-owned rule. Keep the phone's manual DND policy untouched.
internal fun Context.setEssentials(enable: Boolean, componentName: ComponentName, restoring: Boolean = false) {
    check(Build.VERSION.SDK_INT >= 35)
    val existing = ourRule()
    if (!enable) {
        modePrefs.edit().clear().apply()
        existing?.let { check(alerts.removeAutomaticZenRule(it.key)) }
        alerts.cancel(REVIEW_ID)
        return
    }
    if (restoring && (existing != null || !reviewAllowed())) return
    check(hasUpdates() && alerts.areNotificationsEnabled())
    alerts.createNotificationChannel(NotificationChannel(REVIEW_CHANNEL, "Muse review",
        NotificationManager.IMPORTANCE_HIGH).apply {
        setBypassDnd(true)
        setShowBadge(false)
        lockscreenVisibility = Notification.VISIBILITY_PRIVATE
    })
    check(reviewAllowed()) { "Allow Muse review during Do Not Disturb first" }
    val uri = conditionId()
    val rule = AutomaticZenRule.Builder(MODE,uri)
        .setConfigurationActivity(componentName)
        .setEnabled(true)
        .setType(AutomaticZenRule.TYPE_OTHER)
        .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        .setZenPolicy(essentialsPolicy())
        .setTriggerDescription("Turned on in Eclipse")
        .build()
    val id = existing?.key?.also { check(alerts.updateAutomaticZenRule(it,rule)) }
        ?: checkNotNull(alerts.addAutomaticZenRule(rule))
    try {
        val source = if (restoring) Condition.SOURCE_CONTEXT else Condition.SOURCE_USER_ACTION
        alerts.setAutomaticZenRuleState(id,Condition(uri,MODE,Condition.STATE_TRUE,source))
        modePrefs.edit().putString("rule",id).putString("component",componentName.flattenToString()).apply()
    } catch (ex: RuntimeException) {
        if (existing == null) alerts.removeAutomaticZenRule(id)
        throw ex
    }
    MuseUpdates.modeChanged()
}

// One UI removes the mode a few seconds after replacing an APK. Check once per
// package update, only for an existing opt-in. Never override an inactive rule.
class EssentialsUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT < 35) return
        val app = context.applicationContext
        val saved = app.modePrefs.getString("rule",null) ?: return
        when (intent.action) {
            NotificationManager.ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED -> {
                if (intent.getStringExtra(NotificationManager.EXTRA_AUTOMATIC_ZEN_RULE_ID) != saved) return
                when (intent.getIntExtra(NotificationManager.EXTRA_AUTOMATIC_ZEN_RULE_STATUS,-1)) {
                    NotificationManager.AUTOMATIC_RULE_STATUS_DISABLED,
                    NotificationManager.AUTOMATIC_RULE_STATUS_DEACTIVATED -> app.modePrefs.edit().clear().apply()
                    NotificationManager.AUTOMATIC_RULE_STATUS_REMOVED -> {
                        val replaced = app.packageManager.getPackageInfo(app.packageName,0).lastUpdateTime
                        if (System.currentTimeMillis()-replaced !in 0L..10_000L)
                            app.modePrefs.edit().clear().apply()
                    }
                }
            }
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                val component = app.modePrefs.getString("component",null)
                    ?.let(ComponentName::unflattenFromString) ?: return
                if (component.packageName != app.packageName) return
                val result = goAsync()
                Handler(Looper.getMainLooper()).postDelayed({
                    try {
                        if (app.modePrefs.getString("rule",null) == saved && app.hasUpdates() &&
                            app.alerts.isNotificationPolicyAccessGranted && app.reviewAllowed())
                            app.setEssentials(true,component,restoring = true)
                    } catch (_: RuntimeException) {
                        // Failure leaves notifications visible until a fresh manual opt-in.
                        app.modePrefs.edit().clear().apply()
                    } finally { result.finish() }
                },6000)
            }
        }
    }
}

// Use Android's live exception list. A private allowlist cannot unhide an
// intercepted notification or reproduce the original actions and grouping.
internal fun HomePanel.bypassApps() {
    val dnd = Intent("android.settings.ZEN_MODE_SETTINGS")
    runCatching { host.startActivity(dnd) }.onFailure {
        runCatching { host.startActivity(Intent(AndroidSettings.ACTION_SETTINGS)) }
            .onFailure { notice("Open Do Not Disturb in Android Settings") }
    }
}

internal fun HomePanel.essentials() {
    val c = page("Notifications",::edit)
    val active = host.essentialsActive()
    c.put(caption(if (active) "Essentials  ·  On" else "Essentials  ·  Off"))
    c.put(text("Calls, alarms and Muse requests",20,ink,600),top=16)
    c.put(text("Calls, alarms, emergency alerts and allowed apps can interrupt. Turn off Essentials to see other active notifications.",15,muted),top=10)
    c.put(text("Review Muse approvals in Muse. The attention filter sorts other notifications into priority alerts, Catch up or hidden items.",15,muted),top=14)
    fun change(on: Boolean) {
        runCatching { host.setEssentials(on,host.componentName) }.onFailure {
            notice(if (on && !host.reviewAllowed()) "Check the Muse review exception in Do Not Disturb"
                else "Couldn’t change Essentials. Check Do Not Disturb.")
        }
        postDelayed({ if (isAttachedToWindow && c.isAttachedToWindow) essentials() },350)
    }
    fun settings(intent: Intent) {
        runCatching { host.startActivity(intent) }.onFailure { notice("Open Android Settings") }
    }
    if (active) c.put(button("Turn off Essentials",true) { change(false) },top=20)
    when {
        !host.hasUpdates() -> c.put(button("Connect Muse updates",true,::updateSettings),top=16)
        !host.alerts.isNotificationPolicyAccessGranted -> c.put(button("Allow Do Not Disturb access",true) {
            settings(Intent(AndroidSettings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        },top=16)
        !host.alerts.areNotificationsEnabled() -> c.put(button("Allow review alerts",true) {
            settings(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(AndroidSettings.EXTRA_APP_PACKAGE,host.packageName))
        },top=16)
        !active -> c.put(button("Turn on Essentials",true) { change(true) },top=20)
        !host.reviewAllowed() -> c.put(text("Muse review alerts are blocked. Check Do Not Disturb exceptions."),top=12)
    }
    c.put(button(if (host.triageEnabled()) "Attention filter · On" else "Attention filter · Off",false,::messageSettings),top=12)
    c.put(caption("Always visible"),top=22)
    c.put(text("Allowed apps keep their original alerts and skip the filter. Muted chats stay muted.",15,muted),top=8)
    c.put(button("Manage bypass apps",false,::bypassApps),top=12)
    val guide = if (Build.MANUFACTURER.equals("samsung",true))
        "Choose App notifications → Add apps in Do not disturb. Samsung shares this list across modes. Keep Eclipse selected for priority alerts."
    else "Choose Apps in Do Not Disturb. Keep Eclipse allowed for priority alerts."
    c.put(text(guide,14,muted),top=8)
    c.put(button("Done",false,::home),top=10)
    updateScreen = ::essentials
}

// Only inspect routing metadata. Never copy notification bodies, forward actions or invoke
// RemoteInput. Android retains the original and is solely responsible for hiding it.
internal fun StatusBarNotification.isReview() = packageName == MUSE_PACKAGE &&
    user == android.os.Process.myUserHandle() && notification.channelId == "aura_action_required" &&
    notification.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_FOREGROUND_SERVICE) == 0

internal data class ReviewTarget(val posted: Long, val open: PendingIntent)

internal fun Context.reviewTarget(source: StatusBarNotification): ReviewTarget? {
    if (Build.VERSION.SDK_INT < 35 || !source.isReview()) return null
    val open = source.notification.contentIntent?.takeIf {
        it.isActivity && it.creatorPackage == MUSE_PACKAGE && it.creatorUid == source.uid && it.isImmutable
    } ?: packageManager.getLaunchIntentForPackage(MUSE_PACKAGE)?.let {
        PendingIntent.getActivity(this,REVIEW_ID,it,PendingIntent.FLAG_IMMUTABLE)
    } ?: return null
    return ReviewTarget(source.postTime,open)
}

internal fun Context.reviewAlert(target: ReviewTarget) = Notification.Builder(this,REVIEW_CHANNEL)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("Review in Muse")
        .setContentText("Muse needs your attention")
        .setContentIntent(target.open)
        .setOnlyAlertOnce(true)
        .setVisibility(Notification.VISIBILITY_PRIVATE)
        .setAutoCancel(true)
        .build()

@SuppressLint("MissingPermission")
internal fun Context.postReview(target: ReviewTarget) {
    if (reviewAllowed()) alerts.notify(REVIEW_ID,reviewAlert(target))
}
