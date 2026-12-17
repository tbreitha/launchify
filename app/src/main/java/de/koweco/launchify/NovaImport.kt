package de.koweco.launchify

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt

/**
 * Übernimmt eine Nova-Sicherung (.novabackup = ZIP mit nova.db und nova.xml): Raster, Seiten, Dock (auch mehrere
 * Dock-Seiten), Apps, Ordner, App-Verknüpfungen, Symbolpaket, Symbolgrößen – und merkt sich die Widgets, die der
 * Startbildschirm danach nacheinander neu anlegt (Widgets gehören dem Launcher, der sie erstellt hat).
 */
object NovaImport {
    class Result(val apps: Int, val folders: Int, val shortcuts: Int, val widgets: Int, val missing: List<String>)

    private const val DESKTOP = -100
    private const val HOTSEAT = -101
    private const val KEY_PENDING = "pending_widgets"

    fun run(context: Context, uri: Uri): Result {
        val dir = File(context.cacheDir, "nova").apply { deleteRecursively(); mkdirs() }
        context.contentResolver.openInputStream(uri).use { input ->
            ZipInputStream(input ?: error("Datei nicht lesbar")).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.name == "nova.db" || e.name == "nova.xml") File(dir, e.name).outputStream().use { zip.copyTo(it) }
                }
            }
        }
        val dbFile = File(dir, "nova.db")
        if (!dbFile.exists()) error("Keine Nova-Sicherung (nova.db fehlt) – bitte in Nova „Sichern“ wählen, nicht „Einstellungen exportieren“")
        val prefs = runCatching { readPrefs(File(dir, "nova.xml")) }.getOrDefault(emptyMap())
        try {
            return import(context, dbFile, prefs)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun readPrefs(f: File): Map<String, String> {
        val map = HashMap<String, String>()
        val p = Xml.newPullParser()
        f.inputStream().use { input ->
            p.setInput(input, "UTF-8")
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType != XmlPullParser.START_TAG) continue
                val name = p.getAttributeValue(null, "name") ?: continue
                map[name] = p.getAttributeValue(null, "value") ?: if (p.name == "string") p.nextText() else ""
            }
        }
        return map
    }

    private class Row(
        val id: Long, val title: String?, val intent: String?, val container: Int, val screen: Int,
        val x: Float, val y: Float, val spanX: Float, val spanY: Float, val type: Int, val provider: String?, val rank: Int,
    )

    private fun import(context: Context, dbFile: File, prefs: Map<String, String>): Result {
        val rows = mutableListOf<Row>()
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery(
                "select _id,title,intent,container,screen,cellX,cellY,spanX,spanY,itemType,appWidgetProvider,rank from favorites", null,
            ).use { c ->
                while (c.moveToNext()) {
                    if (c.isNull(3)) continue
                    rows += Row(
                        c.getLong(0), c.getString(1), c.getString(2), c.getInt(3), c.getInt(4),
                        c.getFloat(5), c.getFloat(6), c.getFloat(7), c.getFloat(8), c.getInt(9), c.getString(10), c.getInt(11),
                    )
                }
            }
        }

        // ---- Einstellungen ----
        val grid = Regex("(\\d+)x(\\d+)").find(prefs["desktop_grid"] ?: "")
        val rowsCount = grid?.groupValues?.get(1)?.toIntOrNull() ?: 6
        val cols = grid?.groupValues?.get(2)?.toIntOrNull() ?: 5
        val subgrid = prefs["desktop_grid"]?.contains("subgrid") ?: true
        val dockCols = prefs["dock_grid_cols"]?.toIntOrNull() ?: 5
        val dockPages = maxOf(prefs["dock_pages_count"]?.toIntOrNull() ?: 1, (rows.filter { it.container == HOTSEAT }.maxOfOrNull { it.screen } ?: 0) + 1)
        val screens = maxOf(prefs["workspace_screen_count"]?.toIntOrNull() ?: 1, (rows.filter { it.container == DESKTOP }.maxOfOrNull { it.screen } ?: 0) + 1)
        val desktopSpec = prefs["desktop_cellspecs"]?.split(":")
        val dockSpec = prefs["dock_cellspecs"]?.split(":")
        val drawerCols = Regex("\\d+x(\\d+)").find(prefs["drawer_grid"] ?: "")?.groupValues?.get(1)?.toIntOrNull()
        val iconPack = prefs["theme_icon_pack"]?.split(":")?.getOrNull(2)?.takeIf { pkg ->
            runCatching { context.packageManager.getApplicationInfo(pkg, 0) }.isSuccess
        }
        Prefs.update {
            it.copy(
                columns = cols, rows = rowsCount, subgrid = subgrid, homePages = screens.coerceIn(1, 7),
                dockSize = dockCols, dockPages = dockPages.coerceIn(1, 3),
                iconScale = desktopSpec?.getOrNull(0)?.toFloatOrNull() ?: it.iconScale,
                showLabels = desktopSpec?.getOrNull(1)?.toBooleanStrictOrNull() ?: it.showLabels,
                dockIconScale = dockSpec?.getOrNull(0)?.toFloatOrNull() ?: it.dockIconScale,
                dockLabels = dockSpec?.getOrNull(1)?.toBooleanStrictOrNull() ?: it.dockLabels,
                drawerColumns = drawerCols ?: it.drawerColumns,
                iconPack = iconPack ?: it.iconPack,
                searchBarPos = when (prefs["searchbar_placement"]) { null -> it.searchBarPos; "NONE" -> "none"; "TOP", "DESKTOP_TOP" -> "top"; else -> "bottom" },
                gestureDoubleTap = prefs["gesture_double_tap"]?.let { g -> if (g.contains("SCREEN_OFF")) "lock" else if (g.isBlank()) "none" else it.gestureDoubleTap } ?: it.gestureDoubleTap,
                gestureSwipeDown = prefs["gesture_swipe_down"]?.let { g -> when { g.contains("QUICK_SETTINGS") || g.contains("Schnelleinstellungen") -> "quicksettings"; g.contains("NOTIFICATION") || g.contains("Benachrichtigungen") -> "notifications"; else -> it.gestureSwipeDown } } ?: it.gestureSwipeDown,
                lockPortrait = prefs["screen_orientation"]?.let { o -> o == "NOSENSOR" || o == "PORTRAIT" } ?: it.lockPortrait,
                pageIndicator = prefs["desktop_scroll_indicator"]?.let { v -> v != "NONE" } ?: it.pageIndicator,
                desktopLock = prefs["desktop_lock"]?.toBooleanStrictOrNull() ?: it.desktopLock,
                labelFont = if (desktopSpec?.getOrNull(5)?.contains("condensed") == true) "condensed" else it.labelFont,
                labelSize = desktopSpec?.getOrNull(2)?.toFloatOrNull() ?: it.labelSize,
                iconShape = when (prefs["adaptive_icon_shape"]) { "CIRCLE" -> "circle"; "SQUIRCLE" -> "squircle"; "ROUNDED_SQUARE" -> "rounded"; "SQUARE" -> "square"; "TEARDROP" -> "teardrop"; else -> it.iconShape },
                sidePadding = 0,
            )
        }
        Apps.clearIcons()

        // ---- Einträge ----
        val apps = Apps.apps.value
        val missing = mutableListOf<String>()
        fun parse(intent: String?): Intent? = intent?.let { runCatching { Intent.parseUri(it, 0) }.getOrNull() }
        fun appKey(r: Row): String? {
            val i = parse(r.intent) ?: return null
            val comp = i.component ?: return null
            val exact = apps.firstOrNull { it.component == comp } ?: apps.firstOrNull { it.packageName == comp.packageName }
            if (exact == null) missing += (r.title ?: comp.packageName)
            return exact?.key
        }
        fun shortcut(r: Row): Shortcuts.Ref? {
            val i = parse(r.intent) ?: return null
            val id = i.getStringExtra("shortcut_id") ?: return null
            val pkg = i.`package` ?: i.component?.packageName ?: return null
            return Shortcuts.Ref(pkg, id, r.title ?: "")
        }
        fun entry(r: Row): String? = when (r.type) {
            6 -> shortcut(r)?.let { Shortcuts.entry(it.pkg, it.id, it.label) }
            0, 1 -> appKey(r)
            else -> null
        }
        fun folderContainer(r: Row): Int =
            Regex("FOLDER%3A(-?\\d+)").find(r.intent ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: r.id.toInt()

        val u = Layout.U
        var id = 1L
        val items = mutableListOf<Item>()
        val pending = JSONArray()
        var nApps = 0; var nFolders = 0; var nShortcuts = 0
        rows.filter { it.container == DESKTOP || it.container == HOTSEAT }
            .sortedWith(compareBy({ it.container }, { it.screen }, { it.y }, { it.x }))
            .forEach { r ->
                val dock = r.container == HOTSEAT
                val page = if (dock) Item.DOCK else r.screen
                val x = if (dock) r.screen * dockCols + r.x.roundToInt() else (r.x * u).roundToInt()
                val y = if (dock) 0 else (r.y * u).roundToInt()
                when (r.type) {
                    0, 1 -> appKey(r)?.let { items += Item(id++, Kind.APP, page, x, y, app = it); nApps++ }
                    6 -> shortcut(r)?.let { items += Item(id++, Kind.SHORTCUT, page, x, y, app = it.pkg, shortcut = it.id, label = it.label); nShortcuts++ }
                    2 -> {
                        val content = rows.filter { it.container == folderContainer(r) }
                            .sortedWith(compareBy({ it.rank }, { it.screen }, { it.y }, { it.x }))
                            .mapNotNull { entry(it) }.distinct()
                        if (content.isNotEmpty()) {
                            items += Item(id++, Kind.FOLDER, page, x, y, apps = content, label = r.title ?: "Ordner"); nFolders++
                        }
                    }
                    4, 5 -> if (!dock) r.provider?.let { prov ->
                        pending.put(
                            JSONObject().put("p", prov).put("page", page).put("x", x).put("y", y)
                                .put("w", (r.spanX * u).roundToInt().coerceAtLeast(1)).put("h", (r.spanY * u).roundToInt().coerceAtLeast(1)),
                        )
                    }
                }
            }

        // Alte Widgets von Launchify freigeben, dann alles ersetzen
        Layout.items.value.filter { it.kind == Kind.WIDGET }.forEach { Widgets.delete(it.widgetId) }
        Layout.replaceAll(items)
        Prefs.putString(KEY_PENDING, pending.toString())
        Shortcuts.pinAll(context)
        return Result(nApps, nFolders, nShortcuts, pending.length(), missing.distinct())
    }

    // ---------- Widgets nach dem Import nacheinander anlegen ----------

    class PendingWidget(val provider: ComponentName, val page: Int, val x: Int, val y: Int, val w: Int, val h: Int, val pad: Boolean = true)

    fun nextPending(): PendingWidget? = runCatching {
        val a = JSONArray(Prefs.string(KEY_PENDING) ?: return null)
        if (a.length() == 0) return null
        val o = a.getJSONObject(0)
        PendingWidget(ComponentName.unflattenFromString(o.getString("p"))!!, o.getInt("page"), o.getInt("x"), o.getInt("y"), o.getInt("w"), o.getInt("h"), o.optBoolean("pad", true))
    }.getOrNull()

    fun dropPending() {
        runCatching {
            val a = JSONArray(Prefs.string(KEY_PENDING) ?: return)
            val rest = JSONArray()
            for (i in 1 until a.length()) rest.put(a.get(i))
            Prefs.putString(KEY_PENDING, rest.toString())
        }
    }

    fun pendingCount(): Int = runCatching { JSONArray(Prefs.string(KEY_PENDING) ?: "[]").length() }.getOrDefault(0)
}
