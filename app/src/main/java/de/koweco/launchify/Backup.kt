package de.koweco.launchify

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * Eigene Sicherung von Launchify als JSON-Datei: Einstellungen, Startbildschirm, News-Quellen, HA-Adresse.
 * Widgets werden mit ihrem Anbieter gespeichert und beim Wiederherstellen neu angelegt (wie beim Nova-Import).
 */
object Backup {
    private val KEYS = listOf("news_sources", "news_custom", "news_hidden", "ha_url")

    fun export(context: Context, uri: Uri) {
        val items = JSONArray()
        Layout.items.value.forEach { item ->
            val o = item.toJson()
            if (item.kind == Kind.WIDGET) {
                val provider = Widgets.info(item.widgetId)?.provider?.flattenToString() ?: return@forEach
                o.remove("widget"); o.put("provider", provider)
            }
            items.put(o)
        }
        val extra = JSONObject()
        KEYS.forEach { k -> Prefs.string(k)?.let { extra.put(k, it) } }
        val root = JSONObject()
            .put("app", "launchify").put("v", 1).put("time", System.currentTimeMillis())
            .put("settings", Prefs.settings.value.toJson()).put("items", items).put("extra", extra)
        context.contentResolver.openOutputStream(uri, "wt").use { out ->
            (out ?: error("Datei nicht schreibbar")).write(root.toString(1).toByteArray())
        }
    }

    /** Gibt die Zahl der neu anzulegenden Widgets zurück. */
    fun restore(context: Context, uri: Uri): Int {
        val text = context.contentResolver.openInputStream(uri).use { (it ?: error("Datei nicht lesbar")).readBytes().decodeToString() }
        val root = JSONObject(text)
        if (root.optString("app") != "launchify") error("Keine Launchify-Sicherung")
        Prefs.replace(Settings.fromJson(root.getJSONObject("settings")))
        root.optJSONObject("extra")?.let { e -> KEYS.forEach { k -> if (e.has(k)) Prefs.putString(k, e.getString(k)) } }
        val items = mutableListOf<Item>()
        val pending = JSONArray()
        val a = root.getJSONArray("items")
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            if (o.has("provider")) {
                pending.put(
                    JSONObject().put("p", o.getString("provider")).put("page", o.getInt("page"))
                        .put("x", o.getInt("x")).put("y", o.getInt("y")).put("w", o.getInt("w")).put("h", o.getInt("h"))
                        .put("pad", o.optBoolean("pad", true)),
                )
            } else Item.fromJson(o)?.let { items += it }
        }
        Layout.items.value.filter { it.kind == Kind.WIDGET }.forEach { Widgets.delete(it.widgetId) }
        Layout.replaceAll(items)
        Prefs.putString("pending_widgets", pending.toString())
        Apps.clearIcons()
        Shortcuts.pinAll(context)
        return pending.length()
    }
}
