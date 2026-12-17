package dev.muse.home

import android.app.Activity
import android.content.Intent
import android.os.Bundle

class MainActivity : Activity() {
    private lateinit var panel: HomePanel
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (android.os.Build.VERSION.SDK_INT < 35) {
            @Suppress("DEPRECATION")
            window.setDecorFitsSystemWindows(false)
        }
        window.isNavigationBarContrastEnforced = false
        panel = HomePanel(this)
        setContentView(panel)
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        panel.home()
    }
    @Deprecated("Preview host uses the legacy back callback")
    override fun onBackPressed() {
        if (!panel.back() && !intent.hasCategory(Intent.CATEGORY_HOME)) finish()
    }
}
