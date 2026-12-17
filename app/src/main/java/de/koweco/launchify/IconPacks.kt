package de.koweco.launchify

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Symbolpakete im üblichen Format (ADW/Nova/Lawnchair): appfilter.xml ordnet „ComponentInfo{paket/klasse}“
 * einem Bild im Paket zu. Apps ohne Eintrag behalten ihr eigenes Symbol.
 */
object IconPacks {
    class Pack(val packageName: String, val label: String)

    private val ACTIONS = listOf(
        "org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.gau.go.launcherex.theme",
        "org.adw.launcher.icons.ACTION_PICK_ICON", "com.anddoes.launcher.THEME",
    )

    private var loadedPack: String? = null
    private var map: Map<String, String> = emptyMap()
    private var res: Resources? = null

    fun installed(context: Context): List<Pack> {
        val pm = context.packageManager
        return ACTIONS.flatMap { action -> pm.queryIntentActivities(Intent(action), PackageManager.GET_META_DATA) }
            .map { it.activityInfo.packageName }
            .distinct()
            .map { Pack(it, runCatching { pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString() }.getOrDefault(it)) }
            .sortedBy { it.label.lowercase() }
    }

    @Synchronized
    private fun ensure(context: Context) {
        val wanted = Prefs.settings.value.iconPack
        if (wanted == loadedPack) return
        loadedPack = wanted
        map = emptyMap()
        res = null
        if (wanted == null) return
        runCatching {
            val r = context.packageManager.getResourcesForApplication(wanted)
            res = r
            map = parse(r, wanted)
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun parse(r: Resources, pkg: String): Map<String, String> {
        val result = HashMap<String, String>()
        val parser: XmlPullParser = run {
            val id = r.getIdentifier("appfilter", "xml", pkg)
            if (id != 0) r.getXml(id)
            else XmlPullParserFactory.newInstance().newPullParser().apply { setInput(r.assets.open("appfilter.xml"), "UTF-8") }
        }
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG || parser.name != "item") continue
            val component = parser.getAttributeValue(null, "component") ?: continue
            val drawable = parser.getAttributeValue(null, "drawable") ?: continue
            val key = component.removePrefix("ComponentInfo{").removeSuffix("}")
            if (key.isNotEmpty()) result.putIfAbsent(key, drawable)
        }
        return result
    }

    @SuppressLint("DiscouragedApi")
    fun icon(context: Context, component: ComponentName): Drawable? {
        ensure(context)
        val r = res ?: return null
        val pkg = loadedPack ?: return null
        val name = map["${component.packageName}/${component.className}"]
            ?: map["${component.packageName}/${component.className.removePrefix(component.packageName)}"]
            ?: return null
        val id = r.getIdentifier(name, "drawable", pkg).takeIf { it != 0 } ?: r.getIdentifier(name, "mipmap", pkg)
        if (id == 0) return null
        return runCatching { r.getDrawable(id, null) }.getOrNull()
    }

    // ---------- Für „Bearbeiten“: beliebige Symbole aus beliebigen Paketen ----------

    private val packMaps = HashMap<String, Map<String, String>>()
    private val packLists = HashMap<String, List<String>>()

    @Synchronized
    private fun mapFor(context: Context, pkg: String): Map<String, String> = packMaps.getOrPut(pkg) {
        runCatching { parse(context.packageManager.getResourcesForApplication(pkg), pkg) }.getOrDefault(emptyMap())
    }

    /** Alle Symbolnamen eines Pakets (drawable.xml, sonst aus appfilter.xml), alphabetisch. */
    @SuppressLint("DiscouragedApi")
    @Synchronized
    fun allIcons(context: Context, pkg: String): List<String> = packLists.getOrPut(pkg) {
        val names = LinkedHashSet<String>()
        runCatching {
            val r = context.packageManager.getResourcesForApplication(pkg)
            val parser: XmlPullParser? = run {
                val id = r.getIdentifier("drawable", "xml", pkg)
                if (id != 0) r.getXml(id)
                else runCatching { XmlPullParserFactory.newInstance().newPullParser().apply { setInput(r.assets.open("drawable.xml"), "UTF-8") } }.getOrNull()
            }
            if (parser != null) {
                while (parser.next() != XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType == XmlPullParser.START_TAG && parser.name == "item") parser.getAttributeValue(null, "drawable")?.let { names += it }
                }
            }
        }
        if (names.isEmpty()) names += mapFor(context, pkg).values
        names.toList().sorted()
    }

    /** Passendes Symbol für die App aus einem bestimmten Paket (für Vorschläge). */
    fun suggestion(context: Context, pkg: String, component: ComponentName): String? {
        val m = mapFor(context, pkg)
        return m["${component.packageName}/${component.className}"]
            ?: m.entries.firstOrNull { it.key.startsWith(component.packageName + "/") }?.value
    }

    @SuppressLint("DiscouragedApi")
    fun load(context: Context, pkg: String, name: String): Drawable? = runCatching {
        val r = context.packageManager.getResourcesForApplication(pkg)
        val id = r.getIdentifier(name, "drawable", pkg).takeIf { it != 0 } ?: r.getIdentifier(name, "mipmap", pkg)
        if (id == 0) null else r.getDrawable(id, null)
    }.getOrNull()
}
