package de.koweco.launchify

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.widget.Toast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Aktionen für Gesten (wie bei Nova frei belegbar). „app:<paket/klasse>“ startet eine App. */
object Actions {
    val ALL = listOf(
        "none" to "Nichts",
        "drawer" to "App-Schublade",
        "notifications" to "Benachrichtigungen",
        "quicksettings" to "Schnelleinstellungen",
        "lock" to "Bildschirm sperren",
        "recents" to "Letzte Apps",
        "search" to "Google-Suche",
        "news" to "News-Seite",
        "ha" to "Home Assistant",
        "home" to "Erste Startseite",
        "settings" to "Launchify-Einstellungen",
    )

    fun label(action: String): String =
        if (action.startsWith("app:")) "App: " + (Apps.find(action.removePrefix("app:"))?.label ?: "?")
        else ALL.firstOrNull { it.first == action }?.second ?: action

    @SuppressLint("WrongConstant")
    fun quickSettings(context: Context) {
        runCatching {
            val sbm = context.getSystemService("statusbar")
            sbm.javaClass.getMethod("expandSettingsPanel").invoke(sbm)
        }
    }

    fun recents(context: Context) {
        val s = LockService.instance
        if (s != null) s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
        else needAccessibility(context)
    }

    fun needAccessibility(context: Context) {
        Toast.makeText(context, "Dafür „Launchify“ unter Bedienungshilfen einschalten", Toast.LENGTH_LONG).show()
        runCatching { context.startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Aktionen ohne Launcher-Oberfläche; Seitenwechsel/Schublade übernimmt der Startbildschirm selbst. */
    fun runSystem(context: Context, action: String): Boolean {
        when {
            action == "notifications" -> SystemActions.expandNotifications(context)
            action == "quicksettings" -> quickSettings(context)
            action == "lock" -> SystemActions.lock(context)
            action == "recents" -> recents(context)
            action == "search" -> SystemActions.webSearch(context)
            action == "settings" -> context.startActivity(Intent(context, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            action.startsWith("app:") -> Apps.find(action.removePrefix("app:"))?.let { Apps.launch(context, it) }
            else -> return false
        }
        return true
    }
}

/**
 * Benachrichtigungspunkte: zählt die sichtbaren Benachrichtigungen je App (Dauerbenachrichtigungen und
 * Gruppen-Zusammenfassungen zählen nicht mit). Braucht den Zugriff auf Benachrichtigungen.
 */
class BadgeService : NotificationListenerService() {
    override fun onListenerConnected() { instance = this; recount() }
    override fun onListenerDisconnected() { instance = null; Badges.update(emptyMap()) }
    override fun onNotificationPosted(sbn: StatusBarNotification?) = recount()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = recount()

    private fun recount() {
        val list = runCatching { activeNotifications }.getOrNull() ?: return
        val map = HashMap<String, Int>()
        list.forEach { n ->
            val flags = n.notification.flags
            val ongoing = flags and android.app.Notification.FLAG_ONGOING_EVENT != 0 || flags and android.app.Notification.FLAG_FOREGROUND_SERVICE != 0
            val summary = flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0
            if (!ongoing && !summary && n.isClearable) map[n.packageName] = (map[n.packageName] ?: 0) + maxOf(1, n.notification.number)
        }
        Badges.update(map)
    }

    companion object {
        var instance: BadgeService? = null
    }
}

object Badges {
    private val _counts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val counts: StateFlow<Map<String, Int>> = _counts
    fun update(map: Map<String, Int>) { _counts.value = map }

    fun hasAccess(context: Context): Boolean {
        val flat = AndroidSettings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(context, BadgeService::class.java).flattenToString()
        return flat.split(":").any { it == me }
    }

    fun requestAccess(context: Context) {
        runCatching { context.startActivity(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun forEntry(map: Map<String, Int>, entry: String?): Int {
        entry ?: return 0
        val pkg = Shortcuts.parse(entry)?.pkg ?: entry.substringBefore('/')
        return map[pkg] ?: 0
    }
}
