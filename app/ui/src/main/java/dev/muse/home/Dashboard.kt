package dev.muse.home

import android.content.Intent
import android.net.Uri

internal fun HomePanel.openDashboard(target: String) {
    val app = apps.firstOrNull { it.personal && it.info.componentName.packageName == MUSE_PACKAGE }
    if (app == null || pinnedSpaces().none { it.id == target }) {
        notice("Choose a dashboard shortcut in Home widget")
        briefingSetup()
    } else open(app,target)
}

internal fun HomePanel.openAllSpaces() {
    // Muse owns the library. Keep this intent inside the personal Muse app.
    val library = Intent(Intent.ACTION_VIEW,Uri.parse("https://muse.ai/library")).setPackage(MUSE_PACKAGE)
    if (apps.none { it.personal && it.info.componentName.packageName == MUSE_PACKAGE }) {
        spacesEditor()
        return
    }
    try {
        host.startActivity(library)
    } catch (_: RuntimeException) {
        notice("Open Library in Muse to see all Spaces")
        openMuse()
    }
}
