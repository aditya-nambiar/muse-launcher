package dev.muse.home

import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.LruCache
import android.widget.ImageView
import java.text.Collator
import java.util.concurrent.Executors

data class AppEntry(val id: String, val title: String, val info: LauncherActivityInfo) {
    val personal get() = info.user == Process.myUserHandle()
    val label get() = if (personal) title else "$title · Work"
}

class Catalog(ctx: Context, private val update: (List<AppEntry>) -> Unit) : LauncherApps.Callback() {
    private val context = ctx.applicationContext
    private val service = requireNotNull(context.getSystemService(LauncherApps::class.java))
    private val users = requireNotNull(context.getSystemService(UserManager::class.java))
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val icons = LruCache<String,Drawable.ConstantState>(96)
    private var generation = 0

    fun start() {
        service.registerCallback(this,main)
        refresh()
    }
    fun stop() {
        service.unregisterCallback(this)
        generation++
        worker.shutdownNow()
    }

    private fun refresh() {
        if (worker.isShutdown) return
        val request = ++generation
        icons.evictAll()
        worker.execute {
            val order = Collator.getInstance()
            // A work profile can lock or disappear between discovery and icon loading.
            // Keep the personal drawer usable even when one profile is inaccessible.
            val profiles = try {
                (listOf(Process.myUserHandle()) + service.profiles).distinct()
            } catch (_: SecurityException) { listOf(Process.myUserHandle()) }
            val entries = profiles.flatMap { profile ->
                try {
                    val serial = users.getSerialNumberForUser(profile)
                    service.getActivityList(null,profile)
                        .filter { it.componentName.packageName != context.packageName }
                        .map { info ->
                            val title = runCatching { info.label.toString() }
                                .getOrDefault(info.componentName.packageName)
                            AppEntry("$serial/" + info.componentName.flattenToShortString(),title,info)
                        }
                } catch (_: SecurityException) { emptyList() }
                  catch (_: IllegalStateException) { emptyList() }
            }.distinctBy { it.id }.sortedWith { a,b -> order.compare(a.title,b.title) }
            main.post { if (request == generation) update(entries) }
        }
    }

    fun bind(view: ImageView, app: AppEntry) {
        val request = generation
        view.tag = app.id
        view.setImageDrawable(null)
        val cached = icons.get(app.id)
        if (cached != null) view.setImageDrawable(cached.newDrawable(context.resources))
        else if (!worker.isShutdown) worker.execute {
            val icon = runCatching { app.info.getBadgedIcon(context.resources.displayMetrics.densityDpi) }
                .getOrNull() ?: context.packageManager.defaultActivityIcon
            main.post {
                if (generation == request) {
                    icon.constantState?.let { icons.put(app.id,it) }
                    if (view.tag == app.id) view.setImageDrawable(icon)
                }
            }
        }
    }

    fun launch(app: AppEntry) = service.startMainActivity(app.info.componentName,app.info.user,null,null)

    fun shortcuts(app: AppEntry): List<android.content.pm.ShortcutInfo> {
        if (!service.hasShortcutHostPermission()) return emptyList()
        val query = LauncherApps.ShortcutQuery().setPackage(app.info.componentName.packageName)
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        return service.getShortcuts(query,app.info.user).orEmpty().filter { it.isEnabled }
    }
    fun launchShortcut(app: AppEntry, shortcut: String) =
        service.startShortcut(app.info.componentName.packageName,shortcut,null,null,app.info.user)

    override fun onPackageAdded(p: String,u: UserHandle) = refresh()
    override fun onPackageRemoved(p: String,u: UserHandle) = refresh()
    override fun onPackageChanged(p: String,u: UserHandle) = refresh()
    override fun onPackagesAvailable(p: Array<out String>,u: UserHandle,replacing: Boolean) = refresh()
    override fun onPackagesUnavailable(p: Array<out String>,u: UserHandle,replacing: Boolean) = refresh()
}
