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
