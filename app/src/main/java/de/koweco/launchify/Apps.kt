package de.koweco.launchify

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.concurrent.ConcurrentHashMap

/** Eine startbare App (Activity mit Launcher-Eintrag). [key] = „paket/klasse“. */
class AppInfo(val component: ComponentName, val label: String, val user: UserHandle) {
    val key: String get() = component.flattenToShortString()
    val packageName: String get() = component.packageName
}

/**
 * Alle startbaren Apps über LauncherApps (wie jeder Launcher), samt Symbolen. Hält sich bei Installation,
 * Update und Deinstallation selbst aktuell.
 */
object Apps {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _apps = MutableStateFlow<List<AppInfo>>(emptyList())
    val apps: StateFlow<List<AppInfo>> = _apps

    /** Zähler, der bei jeder Änderung an Symbolen steigt (Compose zeichnet dann neu). */
    val iconVersion = MutableStateFlow(0)

    private val icons = ConcurrentHashMap<String, ImageBitmap>()
    /** Frisch installierte Pakete (für „Neue Apps auf den Startbildschirm“). */
    private val newPackages = java.util.Collections.synchronizedSet(HashSet<String>())

    /** Neu installierte Apps abholen (einmalig). */
    fun takeNewApps(): List<AppInfo> {
        if (newPackages.isEmpty()) return emptyList()
        val pk = synchronized(newPackages) { newPackages.toSet().also { newPackages.clear() } }
        return _apps.value.filter { it.packageName in pk }
    }
    private lateinit var app: Context
    private lateinit var launcherApps: LauncherApps
    private var iconPx = 192

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        launcherApps = app.getSystemService(LauncherApps::class.java)
        iconPx = (app.resources.displayMetrics.density * 72).toInt().coerceIn(96, 256)
        launcherApps.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackageAdded(packageName: String, user: UserHandle) {
                newPackages += packageName
                changed(packageName)
            }
            override fun onPackageChanged(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
            override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        })
        reload()
    }

    private fun changed(packageName: String) {
        icons.keys.filter { it.startsWith("$packageName/") }.forEach { icons.remove(it) }
        reload()
    }

    fun reload() {
        scope.launch {
            val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
            val list = launcherApps.profiles.flatMap { user ->
                runCatching { launcherApps.getActivityList(null, user) }.getOrDefault(emptyList())
            }
                .filter { it.componentName.packageName != app.packageName }
                .map { AppInfo(it.componentName, it.label.toString().trim(), it.user) }
                .sortedWith { a, b -> collator.compare(a.label, b.label) }
            _apps.value = list
            iconVersion.value++
        }
    }

    fun find(key: String): AppInfo? = _apps.value.firstOrNull { it.key == key }
        ?: ComponentName.unflattenFromString(key)?.let { c -> _apps.value.firstOrNull { it.packageName == c.packageName && it.component.className == c.className } }

    private fun activityInfo(app: AppInfo): LauncherActivityInfo? =
        runCatching { launcherApps.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(app.component), app.user) }.getOrNull()

    /** Symbol der App (wird beim ersten Mal erzeugt und dann zwischengespeichert). */
    fun icon(app: AppInfo): ImageBitmap {
        icons[app.key]?.let { return it }
        val drawable = IconPacks.icon(this.app, app.component)
            ?: activityInfo(app)?.getIcon(0)
            ?: this.app.packageManager.defaultActivityIcon
        val st = Prefs.settings.value
        val bmp = (if (st.reshapeLegacy) IconShapes.reshape(drawable, iconPx, st.iconShape) else IconShapes.render(drawable, iconPx, st.iconShape)).asImageBitmap()
        icons[app.key] = bmp
        return bmp
    }

    fun clearIcons() {
        icons.clear()
        Shortcuts.clearIcons()
        CustomIcons.clear()
        iconVersion.value++
    }

    fun launch(context: Context, app: AppInfo, bounds: Rect? = null) {
        runCatching { launcherApps.startMainActivity(app.component, app.user, bounds, null) }
            .onFailure { android.widget.Toast.makeText(context, "Start nicht möglich: ${app.label}", android.widget.Toast.LENGTH_SHORT).show() }
    }

    fun appInfo(context: Context, app: AppInfo) {
        runCatching { launcherApps.startAppDetailsActivity(app.component, app.user, null, null) }.onFailure {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun uninstall(context: Context, app: AppInfo) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun isSystemApp(context: Context, app: AppInfo): Boolean = runCatching {
        val flags = context.packageManager.getApplicationInfo(app.packageName, 0).flags
        flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0 && flags and android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP == 0
    }.getOrDefault(false)

    val isMainUser: (AppInfo) -> Boolean = { it.user == Process.myUserHandle() }
}
