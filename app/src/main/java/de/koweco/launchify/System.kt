package de.koweco.launchify

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/** Bildschirm sperren per Doppeltipp – geht ohne Root nur über eine Bedienungshilfe. */
class LockService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }

    companion object {
        var instance: LockService? = null
    }
}

object SystemActions {
    fun lock(context: Context) {
        val s = LockService.instance
        if (s != null) {
            s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            Toast.makeText(context, "Zum Sperren per Doppeltipp „Launchify“ unter Bedienungshilfen einschalten", Toast.LENGTH_LONG).show()
            runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    @SuppressLint("WrongConstant")
    fun expandNotifications(context: Context) {
        runCatching {
            val sbm = context.getSystemService("statusbar")
            sbm.javaClass.getMethod("expandNotificationsPanel").invoke(sbm)
        }
    }

    fun webSearch(context: Context) {
        val tries = listOf(
            Intent("android.search.action.GLOBAL_SEARCH").setPackage("com.google.android.googlequicksearchbox"),
            Intent(Intent.ACTION_WEB_SEARCH),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")),
        )
        for (i in tries) {
            if (runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }

    fun webSearch(context: Context, query: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, query).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            openArticle(context, "https://www.google.com/search?q=" + Uri.encode(query), true)
        }
    }

    fun isDefaultLauncher(context: Context): Boolean =
        context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_HOME) == true

    fun requestDefaultLauncher(activity: Activity) {
        val rm = activity.getSystemService(RoleManager::class.java)
        if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
            runCatching { activity.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 77) }
                .onFailure { activity.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
        } else {
            runCatching { activity.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
        }
    }

    fun setWallpaper(context: Context) {
        runCatching {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Hintergrund wählen").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Beim allerersten Start: Dock mit Telefon, Nachrichten, Browser, Kamera; erste Seite mit üblichen Apps. */
    fun fillDefaults(context: Context) {
        if (!Layout.firstStart || Apps.apps.value.isEmpty()) return
        val pm = context.packageManager
        fun pkgFor(i: Intent) = runCatching { pm.resolveActivity(i, 0)?.activityInfo?.packageName }.getOrNull()
            ?.takeIf { it != "android" }
        fun appFor(pkg: String?) = pkg?.let { p -> Apps.apps.value.firstOrNull { it.packageName == p } }
        val dock = listOfNotNull(
            appFor(pkgFor(Intent(Intent.ACTION_DIAL))),
            appFor(pkgFor(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")))),
            appFor(pkgFor(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org")))),
            appFor(pkgFor(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))),
            appFor("com.android.vending"),
        ).distinctBy { it.key }
        val home = listOf(
            "com.google.android.gm", "com.google.android.apps.maps", "com.google.android.youtube", "com.google.android.apps.photos",
            "com.google.android.calendar", "com.google.android.deskclock", "com.android.settings", "com.google.android.apps.docs",
        ).mapNotNull { appFor(it) }.filter { a -> dock.none { it.key == a.key } }
        val s = Prefs.settings.value
        val items = mutableListOf<Item>()
        var id = 1L
        dock.take(s.dockSize).forEachIndexed { i, a -> items += Item(id++, Kind.APP, Item.DOCK, i, 0, app = a.key) }
        home.take(s.columns * 2).forEachIndexed { i, a -> items += Item(id++, Kind.APP, 0, (i % s.columns) * Layout.U, (s.rows - 2 + i / s.columns) * Layout.U, app = a.key) }
        Layout.replaceAll(items)
    }
}
