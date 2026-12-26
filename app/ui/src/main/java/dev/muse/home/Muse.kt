package dev.muse.home

import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings as SystemSettings

internal const val MUSE_PACKAGE = "com.facebook.aura"
internal const val CALL = "$MUSE_PACKAGE.action.START_VOICE_CALL"
internal const val CHAT = "$MUSE_PACKAGE.action.OPEN_CHAT"

internal fun HomePanel.museApp() = byId(prefs.museId) ?: apps.firstOrNull {
    it.personal && it.info.componentName.packageName == MUSE_PACKAGE
}

// Resolve only the installed, personal-profile Muse app. Never broadcast the prompt.
internal fun HomePanel.museIntent(action: String, question: String? = null): Intent? {
    val app = museApp() ?: return null
    if (!app.personal || app.info.componentName.packageName != MUSE_PACKAGE) return null
    val intent = Intent(action).setPackage(MUSE_PACKAGE)
    if (action == Intent.ACTION_SEND) {
        intent.type = "text/plain"
        if (question != null) intent.putExtra(Intent.EXTRA_TEXT,question)
    }
    val activity = host.packageManager.resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY)
        ?.activityInfo ?: return null
    if (!activity.exported || activity.packageName != MUSE_PACKAGE) return null
    if (activity.permission?.let { host.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED } == true)
        return null
    return intent
}

internal fun HomePanel.launchMuse(intent: Intent) {
    host.guardLaunch(MUSE_PACKAGE,"Muse") { startMuse(intent) }
}

private fun HomePanel.startMuse(intent: Intent) {
    try {
        host.startActivity(intent)
        home()
    } catch (_: RuntimeException) {
        notice("Muse couldn't open that action. Check Muse shortcuts.")
    }
}

fun HomePanel.openMuse(voice: Boolean = false) {
    val app = museApp() ?: return museSetup()
    if (voice && prefs.voiceShortcut.isNotEmpty()) return open(app,prefs.voiceShortcut)
    val intent = museIntent(if (voice) CALL else CHAT)
    if (intent != null) launchMuse(intent)
    else if (voice) notice("Call unavailable. Hold the button to check Muse shortcuts.")
    else open(app)
}

internal fun HomePanel.isHomeApp(): Boolean =
    host.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_HOME) == true

// RequestRoleActivity needs the calling package from startActivityForResult.
@Suppress("DEPRECATION")
internal fun HomePanel.chooseHome() {
    val role = host.getSystemService(RoleManager::class.java)
    if (role != null && !isHomeApp() && role.isRoleAvailable(RoleManager.ROLE_HOME)) {
        if (runCatching { host.startActivityForResult(role.createRequestRoleIntent(RoleManager.ROLE_HOME),0x4D55) }.isSuccess) return
    }
    runCatching { host.startActivity(Intent(SystemSettings.ACTION_HOME_SETTINGS)) }
        .onFailure { notice("Open Default apps in Android settings.") }
}

internal fun HomePanel.pinnedSpaces(): List<android.content.pm.ShortcutInfo> {
    val app = apps.firstOrNull { it.personal && it.info.componentName.packageName == MUSE_PACKAGE }
        ?: return emptyList()
    return shortcuts(app).filter {
        it.isPinned && it.isEnabled && it.id.startsWith("aura_space_")
    }
}

// Store a shortcut actually published by Muse. Never infer a launch URI from a title.
internal fun HomePanel.spaceShortcuts(): Map<Int,String> {
    val pinned = pinnedSpaces()
    val bindings = host.getSharedPreferences("muse_space_shortcuts",0)
    return briefing.pinned.mapNotNull { pin ->
        val key = pin.id.toString()
        val previous = bindings.getString(key,null)
        val shortcut = matchPinnedSpace(pin.name,previous,pinned.map {
            SpaceTarget(it.id,it.shortLabel?.toString(),it.longLabel?.toString())
        }) ?: return@mapNotNull null
        if (previous != shortcut) bindings.edit().putString(key,shortcut).apply()
        pin.id to shortcut
    }.toMap()
}

internal fun HomePanel.launchSpacePin(pin: WidgetPin, shortcut: String?) {
    if (shortcut != null) host.guardLaunch(MUSE_PACKAGE,"Muse") { showPin(pin,shortcut) }
    else showPin(pin,null)
}

private fun HomePanel.showPin(pin: WidgetPin, shortcut: String?) {
    val app = apps.firstOrNull { it.personal && it.info.componentName.packageName == MUSE_PACKAGE }
    if (shortcut != null && app != null) {
        try {
            host.getSystemService(android.content.pm.LauncherApps::class.java)!!
                .startShortcut(MUSE_PACKAGE,shortcut,null,null,app.info.user)
            return
        } catch (_: RuntimeException) {
            notice("Shortcut unavailable. Showing its snapshot.")
        }
    }
    if (briefing.spaceMode || briefing.isOff || briefing.hasPrimary || briefing.dashboardTarget != null) {
        val preview = briefing.preview(pin.id) ?: return notice("Space unavailable. Check Favorite Spaces.")
        page(pin.name,::home).put(preview,h=briefing.height)
    } else briefing.select(pin.id)
}
