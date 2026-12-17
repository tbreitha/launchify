package de.koweco.launchify

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.os.Process
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.ConcurrentHashMap

/**
 * Angeheftete App-Verknüpfungen (z. B. „Anrufen: …“ aus Kontakte, Sprachmodus in ChatGPT). Starten und
 * Anheften geht nur, solange Launchify der Standard-Launcher ist.
 */
object Shortcuts {
    class Ref(val pkg: String, val id: String, val label: String)

    private const val PREFIX = "s:"
    private val icons = ConcurrentHashMap<String, ImageBitmap>()

    /** Ordnereintrag für eine Verknüpfung: „s:paket/id<Tab>Name“. */
    fun entry(pkg: String, id: String, label: String) = "$PREFIX$pkg/$id\t$label"

    fun parse(entry: String): Ref? {
        if (!entry.startsWith(PREFIX)) return null
        val body = entry.removePrefix(PREFIX)
        val label = body.substringAfter('\t', "")
        val ref = body.substringBefore('\t')
        val slash = ref.indexOf('/')
        if (slash <= 0) return null
        return Ref(ref.substring(0, slash), ref.substring(slash + 1), label)
    }

    private fun la(context: Context) = context.getSystemService(LauncherApps::class.java)

    fun canUse(context: Context) = runCatching { la(context).hasShortcutHostPermission() }.getOrDefault(false)

    private fun query(context: Context, pkg: String, ids: List<String>): List<ShortcutInfo> = runCatching {
        val q = LauncherApps.ShortcutQuery().setPackage(pkg).setShortcutIds(ids).setQueryFlags(
            LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED_BY_ANY_LAUNCHER,
        )
        la(context).getShortcuts(q, Process.myUserHandle()).orEmpty()
    }.getOrDefault(emptyList())

    fun icon(context: Context, pkg: String, id: String): ImageBitmap? {
        val key = "$pkg/$id"
        icons[key]?.let { return it }
        val info = query(context, pkg, listOf(id)).firstOrNull()
        val px = (context.resources.displayMetrics.density * 72).toInt().coerceIn(96, 256)
        // Gewählte Symbolform auch für Verknüpfungen (sonst Systemform, auf dem Pixel rund)
        val bmp = info?.let { runCatching { la(context).getShortcutIconDrawable(it, context.resources.displayMetrics.densityDpi) }.getOrNull() }
            ?.let { IconShapes.reshape(it, px, Prefs.settings.value.iconShape).asImageBitmap() }
            ?: Apps.apps.value.firstOrNull { it.packageName == pkg }?.let { Apps.icon(it) }
            ?: return null
        if (info != null) icons[key] = bmp
        return bmp
    }

    fun launch(context: Context, pkg: String, id: String, bounds: Rect? = null) {
        val ok = runCatching { la(context).startShortcut(pkg, id, bounds, null, Process.myUserHandle()) }.isSuccess
        if (!ok) {
            android.widget.Toast.makeText(
                context,
                if (canUse(context)) "Verknüpfung nicht mehr vorhanden" else "Verknüpfungen gehen erst, wenn Launchify der Standard-Startbildschirm ist",
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    fun clearIcons() = icons.clear()

    /** Alle Verknüpfungen des Startbildschirms für Launchify anheften (nötig nach dem Nova-Import). */
    fun pinAll(context: Context) {
        if (!canUse(context)) return
        val wanted = HashMap<String, MutableSet<String>>()
        Layout.items.value.forEach { item ->
            if (item.kind == Kind.SHORTCUT && item.app != null && item.shortcut != null) wanted.getOrPut(item.app) { mutableSetOf() } += item.shortcut
            item.apps.mapNotNull { parse(it) }.forEach { wanted.getOrPut(it.pkg) { mutableSetOf() } += it.id }
        }
        val la = la(context)
        wanted.forEach { (pkg, ids) ->
            runCatching { la.pinShortcuts(pkg, ids.toList(), Process.myUserHandle()) }
        }
        icons.clear()
    }
}
