package de.koweco.launchify

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Kind { APP, WIDGET, FOLDER, SHORTCUT }

/**
 * Ein Element auf dem Startbildschirm. Positionen und Größen in **halben Zellen** ([Layout.U] = 2 je Zelle),
 * damit auch Nova-Layouts mit Feinraster passen; eine App ist 2×2 groß.
 * [page] = Startseite (0 …) oder [DOCK]; im Dock ist [x] der Platz (über alle Dock-Seiten durchgezählt).
 * App: [app] = „paket/klasse“. Verknüpfung: [app] = Paket, [shortcut] = ID, [label]. Widget: [widgetId].
 * Ordner: [apps] (App-Schlüssel oder [Shortcuts.entry]) + [label].
 */
data class Item(
    val id: Long,
    val kind: Kind,
    val page: Int,
    val x: Int,
    val y: Int,
    val w: Int = Layout.U,
    val h: Int = Layout.U,
    val app: String? = null,
    val widgetId: Int = -1,
    val apps: List<String> = emptyList(),
    val label: String = "",
    val shortcut: String? = null,
    /** Widget mit Innenabstand („Füllung“ aus = bis an den Rand). */
    val pad: Boolean = true,
    /** Eigenes Symbol (Bearbeiten): „pack:<paket>/<name>“ oder „app:<paket/klasse>“. */
    val icon: String? = null,
) {
    fun covers(cx: Int, cy: Int) = cx in x until x + w && cy in y until y + h
    fun overlaps(ox: Int, oy: Int, ow: Int, oh: Int) = ox < x + w && ox + ow > x && oy < y + h && oy + oh > y

    /** Als Ordnereintrag (App-Schlüssel oder Verknüpfung). */
    fun asEntry(): String? = when (kind) {
        Kind.APP -> app
        Kind.SHORTCUT -> if (app != null && shortcut != null) Shortcuts.entry(app, shortcut, label) else null
        else -> null
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("kind", kind.name).put("page", page).put("x", x).put("y", y).put("w", w).put("h", h)
        .apply {
            app?.let { put("app", it) }
            shortcut?.let { put("sc", it) }
            if (widgetId >= 0) put("widget", widgetId)
            if (apps.isNotEmpty()) put("apps", JSONArray(apps))
            if (label.isNotEmpty()) put("label", label)
            if (!pad) put("pad", false)
            icon?.let { put("icon", it) }
        }

    companion object {
        const val DOCK = -1

        fun fromJson(o: JSONObject): Item? = runCatching {
            Item(
                id = o.getLong("id"),
                kind = Kind.valueOf(o.getString("kind")),
                page = o.getInt("page"),
                x = o.getInt("x"), y = o.getInt("y"), w = o.optInt("w", Layout.U), h = o.optInt("h", Layout.U),
                app = o.optString("app").takeIf { it.isNotEmpty() },
                widgetId = o.optInt("widget", -1),
                apps = o.optJSONArray("apps")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
                label = o.optString("label"),
                shortcut = o.optString("sc").takeIf { it.isNotEmpty() },
                pad = o.optBoolean("pad", true),
                icon = o.optString("icon").takeIf { it.isNotEmpty() },
            )
        }.getOrNull()
    }
}

/** Belegung des Startbildschirms; gespeichert als JSON-Datei im App-Ordner. */
object Layout {
    /** Rastereinheiten je Zelle (Feinraster: Elemente auch auf halben Zellen). */
    const val U = 2

    private lateinit var file: File
    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items: StateFlow<List<Item>> = _items
    private var nextId = 1L

    /** Noch nie gespeichert: Startbildschirm beim ersten Start mit üblichen Apps füllen. */
    var firstStart = false
        private set

    fun init(context: Context) {
        if (::file.isInitialized) return
        file = File(context.filesDir, "layout2.json")
        val list = runCatching {
            val o = JSONObject(file.readText())
            val a = o.getJSONArray("items")
            (0 until a.length()).mapNotNull { Item.fromJson(a.getJSONObject(it)) }
        }.getOrNull() ?: migrateV1(File(context.filesDir, "layout.json"))
        if (list == null) firstStart = true
        _items.value = list ?: emptyList()
        nextId = (_items.value.maxOfOrNull { it.id } ?: 0) + 1
    }

    /** Alte Version (0.1.1–0.1.4) zählte in ganzen Zellen. */
    private fun migrateV1(old: File): List<Item>? = runCatching {
        val a = JSONArray(old.readText())
        (0 until a.length()).mapNotNull { Item.fromJson(a.getJSONObject(it)) }.map {
            if (it.page == Item.DOCK) it.copy(w = U, h = U)
            else it.copy(x = it.x * U, y = it.y * U, w = it.w.coerceAtLeast(1) * U, h = it.h.coerceAtLeast(1) * U)
        }
    }.getOrNull()?.also { save(it); old.delete() }

    private fun save(list: List<Item>) {
        _items.value = list
        runCatching {
            val a = JSONArray()
            list.forEach { a.put(it.toJson()) }
            val tmp = File(file.parentFile, "layout2.json.tmp")
            tmp.writeText(JSONObject().put("v", 2).put("items", a).toString())
            tmp.renameTo(file)
        }
        firstStart = false
    }

    fun newId() = nextId++

    private fun cols() = Prefs.settings.value.columns * U
    private fun rows() = Prefs.settings.value.rows * U
    fun dockSlots() = Prefs.settings.value.let { it.dockSize * it.dockPages }

    fun isFree(page: Int, x: Int, y: Int, w: Int, h: Int, ignore: Long = -1): Boolean {
        if (page == Item.DOCK) return x in 0 until dockSlots() && _items.value.none { it.page == Item.DOCK && it.x == x && it.id != ignore }
        if (x < 0 || y < 0 || x + w > cols() || y + h > rows()) return false
        return _items.value.none { it.page == page && it.id != ignore && it.overlaps(x, y, w, h) }
    }

    /** Freier Platz; zuerst auf ganzen Zellen, dann im Feinraster. */
    fun findFree(page: Int, w: Int = U, h: Int = U): Pair<Int, Int>? {
        for (y in 0..rows() - h step U) for (x in 0..cols() - w step U) if (isFree(page, x, y, w, h)) return x to y
        for (y in 0..rows() - h) for (x in 0..cols() - w) if (isFree(page, x, y, w, h)) return x to y
        return null
    }

    /** Oberstes Element an der Rasterstelle (bei Überlappung das zuletzt gezeichnete). */
    fun itemAt(page: Int, x: Int, y: Int): Item? =
        if (page == Item.DOCK) _items.value.firstOrNull { it.page == Item.DOCK && it.x == x }
        else _items.value.lastOrNull { it.page == page && it.covers(x, y) }

    private fun addFirstFree(item: Item, page: Int): Boolean {
        val pages = Prefs.settings.value.homePages
        for (p in (page until pages) + (0 until page)) {
            val spot = findFree(p, item.w, item.h) ?: continue
            save(_items.value + item.copy(page = p, x = spot.first, y = spot.second))
            return true
        }
        return false
    }

    fun addApp(key: String, page: Int): Boolean = addFirstFree(Item(newId(), Kind.APP, page, 0, 0, app = key), page)

    fun addAppAt(key: String, page: Int, x: Int, y: Int): Boolean {
        if (!isFree(page, x, y, U, U)) return false
        save(_items.value + Item(newId(), Kind.APP, page, x, y, app = key))
        return true
    }

    /** Ordnereintrag (App oder Verknüpfung) als eigenes Element auf den Startbildschirm. */
    fun addEntry(entry: String, page: Int): Boolean {
        val sc = Shortcuts.parse(entry)
        val item = if (sc != null) Item(newId(), Kind.SHORTCUT, page, 0, 0, app = sc.pkg, shortcut = sc.id, label = sc.label)
        else Item(newId(), Kind.APP, page, 0, 0, app = entry)
        return addFirstFree(item, page)
    }

    /** Element aus dem Dock auf den ersten freien Platz einer Startseite. */
    fun moveToHome(id: Long, page: Int): Boolean {
        val item = _items.value.firstOrNull { it.id == id } ?: return false
        save(_items.value.filter { it.id != id })
        return addFirstFree(item.copy(w = U, h = U), page) || run { save(_items.value + item); false }
    }

    /** Verknüpfung (z. B. Direktwahl) auf eine Seite oder einen Dock-Platz. */
    fun addShortcut(pkg: String, id: String, label: String, page: Int, dockSlot: Int? = null): Boolean {
        val item = Item(newId(), Kind.SHORTCUT, page, 0, 0, app = pkg, shortcut = id, label = label)
        if (dockSlot != null && isFree(Item.DOCK, dockSlot, 0, U, U)) {
            save(_items.value + item.copy(page = Item.DOCK, x = dockSlot, y = 0)); return true
        }
        return addFirstFree(item, page)
    }

    fun addWidgetToDock(widgetId: Int, slot: Int): Boolean {
        if (!isFree(Item.DOCK, slot, 0, U, U)) return false
        save(_items.value + Item(newId(), Kind.WIDGET, Item.DOCK, slot, 0, U, U, widgetId = widgetId))
        return true
    }

    fun addWidget(widgetId: Int, page: Int, w: Int, h: Int): Boolean {
        val ww = w.coerceIn(1, cols())
        val hh = h.coerceIn(1, rows())
        return addFirstFree(Item(newId(), Kind.WIDGET, page, 0, 0, ww, hh, widgetId = widgetId), page)
    }

    /** Widget genau an diese Stelle (Import; Überlappung wie in Nova erlaubt). */
    fun addWidgetAt(widgetId: Int, page: Int, x: Int, y: Int, w: Int, h: Int, pad: Boolean = true, z: Int = -1) {
        val item = Item(newId(), Kind.WIDGET, page, x, y, w, h, widgetId = widgetId, pad = pad)
        val list = _items.value.toMutableList()
        if (z in 0..list.size) list.add(z, item) else list.add(item)
        save(list)
    }

    fun move(id: Long, page: Int, x: Int, y: Int): Boolean {
        val item = _items.value.firstOrNull { it.id == id } ?: return false
        // Ins Dock passen nur Widgets bis zu einer Zelle
        if (page == Item.DOCK && item.kind == Kind.WIDGET && (item.w > U || item.h > U)) return false
        val (w, h) = if (page == Item.DOCK || item.page == Item.DOCK) U to U else item.w to item.h
        if (!isFree(page, x, y, w, h, ignore = id)) return false
        save(_items.value.map { if (it.id == id) it.copy(page = page, x = x, y = if (page == Item.DOCK) 0 else y, w = w, h = h) else it })
        return true
    }

    /**
     * Wer muss ausweichen, damit ein Element (w×h) an (x, y) passt? Ergebnis id -> neue Stelle; leer = Platz ist frei,
     * null = geht nicht (z. B. Widget im Weg, Seite voll). [ignore] = das gezogene Element (sein alter Platz gilt als frei).
     */
    fun plan(ignore: Long?, page: Int, x: Int, y: Int, w: Int, h: Int): Map<Long, Pair<Int, Int>>? {
        val others = _items.value.filter { it.page == page && it.id != ignore }
        if (page == Item.DOCK) {
            if (x !in 0 until dockSlots()) return null
            val occ = others.firstOrNull { it.x == x } ?: return emptyMap()
            val used = others.map { it.x }.toSet() + x
            val per = Prefs.settings.value.dockSize.coerceAtLeast(1)
            val free = (0 until dockSlots()).filter { it !in used }
                .minByOrNull { (if (it / per == x / per) 0 else 1000) + kotlin.math.abs(it - x) } ?: return null
            return mapOf(occ.id to (free to 0))
        }
        if (x < 0 || y < 0 || x + w > cols() || y + h > rows()) return null
        // Widgets bleiben liegen; Symbole dürfen wie bei Nova darüber liegen
        val hit = others.filter { it.kind != Kind.WIDGET && it.overlaps(x, y, w, h) }
        if (hit.isEmpty()) return emptyMap()
        // Belegung nachbilden: alles außer den Verdrängten + das abgelegte Element
        val taken = (others.filter { it !in hit }.map { intArrayOf(it.x, it.y, it.w, it.h) } + listOf(intArrayOf(x, y, w, h))).toMutableList()
        fun free(px: Int, py: Int, pw: Int, ph: Int) = taken.none { r -> px < r[0] + r[2] && px + pw > r[0] && py < r[1] + r[3] && py + ph > r[1] }
        val result = HashMap<Long, Pair<Int, Int>>()
        for (o in hit.sortedBy { it.y * 1000 + it.x }) {
            // nächster freier Platz, gleiche Zeile bevorzugt; erst ganze Zellen, dann Feinraster
            val spots = ArrayList<Pair<Int, Int>>()
            for (step in listOf(U, 1)) {
                for (py in 0..rows() - o.h) for (px in 0..cols() - o.w) {
                    if (step == U && (px % U != o.x % U || py % U != o.y % U)) continue
                    if (free(px, py, o.w, o.h)) spots += px to py
                }
                if (spots.isNotEmpty()) break
            }
            val best = spots.minByOrNull { (px, py) -> val dx = px - o.x; val dy = py - o.y; dx * dx + 4 * dy * dy } ?: return null
            result[o.id] = best
            taken += intArrayOf(best.first, best.second, o.w, o.h)
        }
        return result
    }

    /** Neues Element aus einem Ordnereintrag bzw. App-Schlüssel. */
    private fun entryItem(entry: String, page: Int): Item {
        val sc = Shortcuts.parse(entry)
        return if (sc != null) Item(newId(), Kind.SHORTCUT, page, 0, 0, app = sc.pkg, shortcut = sc.id, label = sc.label)
        else Item(newId(), Kind.APP, page, 0, 0, app = entry)
    }

    /** Eintrag im Ordner an eine andere Stelle schieben. */
    fun reorderFolder(id: Long, entry: String, index: Int) = save(_items.value.map { f ->
        if (f.id != id || entry !in f.apps) f
        else f.copy(apps = (f.apps - entry).toMutableList().apply { add(index.coerceIn(0, size), entry) })
    })

    /** Ablegen mit Ausweichen: vorhandenes Element [id] oder neue App [newApp] an (x, y); andere rücken wie in [plan]. */
    fun place(id: Long?, newApp: String?, page: Int, x: Int, y: Int): Boolean {
        val item = id?.let { i -> _items.value.firstOrNull { it.id == i } }
            ?: newApp?.let { entryItem(it, page) } ?: return false
        if (page == Item.DOCK && item.kind == Kind.WIDGET && (item.w > U || item.h > U)) return false
        val (w, h) = if (page == Item.DOCK || item.page == Item.DOCK) U to U else item.w to item.h
        val plan = plan(id, page, x, y, w, h) ?: return false
        val moved = item.copy(page = page, x = x, y = if (page == Item.DOCK) 0 else y, w = w, h = h)
        val list = _items.value.map { o ->
            when {
                o.id == item.id -> moved
                o.page == page && plan[o.id] != null -> plan.getValue(o.id).let { (nx, ny) -> o.copy(x = nx, y = ny) }
                else -> o
            }
        }
        save(if (id == null) list + moved else list)
        return true
    }

    /** Element [id] auf das Element [targetId] fallen lassen: neuer Ordner bzw. in den Ordner. */
    fun dropOnto(id: Long, targetId: Long): Boolean {
        val item = _items.value.firstOrNull { it.id == id } ?: return false
        val target = _items.value.firstOrNull { it.id == targetId } ?: return false
        if (item.id == target.id || item.kind == Kind.WIDGET || item.kind == Kind.FOLDER || target.kind == Kind.WIDGET) return false
        val moving = if (item.kind == Kind.FOLDER) item.apps else listOfNotNull(item.asEntry())
        val merged = when (target.kind) {
            Kind.FOLDER -> target.copy(apps = (target.apps + moving).distinct())
            Kind.APP, Kind.SHORTCUT -> target.copy(
                kind = Kind.FOLDER, apps = (listOfNotNull(target.asEntry()) + moving).distinct(),
                app = null, shortcut = null, label = "Ordner",
            )
            else -> return false
        }
        save(_items.value.filter { it.id != id }.map { if (it.id == targetId) merged else it })
        return true
    }

    /** Neue App aus der Schublade auf eine vorhandene App/einen Ordner fallen lassen. */
    fun dropAppOnto(key: String, targetId: Long): Boolean {
        val target = _items.value.firstOrNull { it.id == targetId } ?: return false
        val merged = when (target.kind) {
            Kind.FOLDER -> target.copy(apps = (target.apps + key).distinct())
            Kind.APP, Kind.SHORTCUT -> if (target.app == key) return false
            else target.copy(kind = Kind.FOLDER, apps = listOfNotNull(target.asEntry(), key), app = null, shortcut = null, label = "Ordner")
            else -> return false
        }
        save(_items.value.map { if (it.id == targetId) merged else it })
        return true
    }

    fun remove(id: Long) = save(_items.value.filter { it.id != id })

    fun resize(id: Long, w: Int, h: Int): Boolean {
        val item = _items.value.firstOrNull { it.id == id } ?: return false
        if (!isFree(item.page, item.x, item.y, w, h, ignore = id)) return false
        save(_items.value.map { if (it.id == id) it.copy(w = w, h = h) else it })
        return true
    }

    /** Widget frei setzen (Rahmen zum Größe-Ändern); Überlappen erlaubt wie in Nova, nur Rastergrenzen gelten. */
    fun setBounds(id: Long, x: Int, y: Int, w: Int, h: Int) {
        val ww = w.coerceIn(1, cols())
        val hh = h.coerceIn(1, rows())
        val xx = x.coerceIn(0, cols() - ww)
        val yy = y.coerceIn(0, rows() - hh)
        save(_items.value.map { if (it.id == id) it.copy(x = xx, y = yy, w = ww, h = hh) else it })
    }

    fun setPad(id: Long, pad: Boolean) = save(_items.value.map { if (it.id == id) it.copy(pad = pad) else it })

    /** Bearbeiten: eigener Name (leer = Originalname) und eigenes Symbol (null = Original). */
    fun edit(id: Long, label: String, icon: String?) = save(_items.value.map { if (it.id == id) it.copy(label = label, icon = icon) else it })

    fun renameFolder(id: Long, label: String) = save(_items.value.map { if (it.id == id) it.copy(label = label) else it })

    /** Eintrag aus einem Ordner nehmen; bleibt nur einer übrig, wird der Ordner wieder zum Einzelelement. */
    fun removeFromFolder(id: Long, entry: String) {
        save(_items.value.mapNotNull { item -> if (item.id != id) item else shrink(item, item.apps - entry) })
    }

    private fun shrink(item: Item, rest: List<String>): Item? = when (rest.size) {
        0 -> null
        1 -> Shortcuts.parse(rest[0])?.let { sc -> item.copy(kind = Kind.SHORTCUT, app = sc.pkg, shortcut = sc.id, label = sc.label, apps = emptyList()) }
            ?: item.copy(kind = Kind.APP, app = rest[0], apps = emptyList(), label = "")
        else -> item.copy(apps = rest)
    }

    /** Nach Paket-Deinstallation: verwaiste Apps entfernen (auch in Ordnern). */
    fun prune(validApps: Set<String>, validPackages: Set<String>) {
        if (validApps.isEmpty()) return
        fun ok(entry: String) = Shortcuts.parse(entry)?.let { it.pkg in validPackages } ?: (entry in validApps)
        val list = _items.value.mapNotNull { item ->
            when (item.kind) {
                Kind.APP -> item.takeIf { it.app in validApps }
                Kind.SHORTCUT -> item.takeIf { it.app in validPackages }
                Kind.FOLDER -> item.apps.filter { ok(it) }.let { rest -> if (rest == item.apps) item else shrink(item, rest) }
                Kind.WIDGET -> item
            }
        }
        if (list != _items.value) save(list)
    }

    /** Elemente außerhalb des (verkleinerten) Rasters auf freie Plätze schieben. */
    fun fitToGrid() {
        val keep = mutableListOf<Item>()
        val misfit = mutableListOf<Item>()
        val pages = Prefs.settings.value.homePages
        _items.value.forEach { item ->
            val ok = if (item.page == Item.DOCK) item.x < dockSlots()
            else item.page < pages && item.x + item.w <= cols() && item.y + item.h <= rows()
            if (ok) keep += item else misfit += item
        }
        if (misfit.isEmpty()) return
        save(keep)
        misfit.forEach { item ->
            val w = item.w.coerceAtMost(cols())
            val h = item.h.coerceAtMost(rows())
            val fitted = item.copy(page = 0, w = if (item.page == Item.DOCK) U else w, h = if (item.page == Item.DOCK) U else h)
            if (!addFirstFree(fitted, 0) && item.kind == Kind.WIDGET) Widgets.delete(item.widgetId)
        }
    }

    fun replaceAll(list: List<Item>) {
        nextId = (list.maxOfOrNull { it.id } ?: 0) + 1
        save(list)
    }
}
