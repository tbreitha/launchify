package de.koweco.launchify

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Einstellungen des Launchers als beobachtbarer Zustand (Compose zeichnet bei Änderungen neu). */
data class Settings(
    // ---- Startbildschirm ----
    val columns: Int = 5,
    val rows: Int = 6,
    val homePages: Int = 2,
    /** Feinraster: Elemente auch auf halbe Zellen setzen (wie Nova „subgrid“). */
    val subgrid: Boolean = true,
    /** Seitenrand in dp (Nova „Abstand horizontal“: keiner = 0). */
    val sidePadding: Int = 0,
    val verticalPadding: Int = 0,
    val pageIndicator: Boolean = true,
    val wallpaperScroll: Boolean = true,
    /** Layout sperren: nichts verschieben oder entfernen. */
    val desktopLock: Boolean = false,
    val addNewApps: Boolean = false,
    /** Suchleiste: "none", "top", "bottom" (über dem Dock). */
    val searchBarPos: String = "bottom",
    // ---- Symbole & Beschriftung ----
    val iconPack: String? = null,
    /** Form für adaptive Symbole: system, circle, squircle, rounded, square, teardrop. */
    val iconShape: String = "system",
    /** Auch ältere (nicht adaptive) Symbole und Symbolpakete in die Form bringen. */
    val reshapeLegacy: Boolean = true,
    val iconScale: Float = 1f,
    val showLabels: Boolean = true,
    val labelSize: Float = 12f,
    val labelShadow: Boolean = true,
    /** Schrift der Beschriftung: normal, condensed, medium. */
    val labelFont: String = "normal",
    // ---- Dock ----
    val dockSize: Int = 5,
    val dockPages: Int = 1,
    val dockIconScale: Float = 1f,
    val dockLabels: Boolean = false,
    val dockBackground: Boolean = false,
    val dockBgOpacity: Float = 0.3f,
    // ---- App-Schublade ----
    val drawerColumns: Int = 5,
    val drawerIconScale: Float = 1f,
    val drawerLabels: Boolean = true,
    val darkDrawer: Boolean = true,
    val drawerOpacity: Float = 0.93f,
    val drawerKeyboard: Boolean = false,
    val hiddenApps: Set<String> = emptySet(),
    // ---- Ordner ----
    val folderColumns: Int = 4,
    val folderOpacity: Float = 0.94f,
    // ---- Gesten (Aktionen siehe [Actions]) ----
    val gestureSwipeUp: String = "drawer",
    val gestureSwipeDown: String = "notifications",
    val gestureDoubleTap: String = "lock",
    val gestureHome: String = "none",
    // ---- Benachrichtigungspunkte: off, dot, count ----
    val badges: String = "off",
    // ---- Seiten links ----
    val newsPage: Boolean = true,
    val haPage: Boolean = true,
    /** true = Home Assistant direkt links neben dem Startbildschirm, News eine Seite weiter. */
    val haFirst: Boolean = false,
    // ---- Allgemein ----
    /** Farbschema von Feed, Menüs und Einstellungen: system, light, dark. */
    val theme: String = "system",
    val hideStatusBar: Boolean = false,
    val lockPortrait: Boolean = false,
    // ---- Hintergrund (Live-Hintergrund von Launchify) ----
    /** system (fest), stars, weather, landscape, gradient, image, video */
    val wpMode: String = "stars",
    /** Stärke der Tiefenwirkung beim Kippen (0 = aus). */
    val wpParallax: Float = 0.6f,
    val wpPalette: String = "aurora",
    /** Zähler: neues Bild/Video geladen -> Hintergrund lädt neu. */
    val wpImageVersion: Int = 0,
    /** Wetterquelle: openmeteo oder ha */
    val weatherSource: String = "openmeteo",
    val weatherCity: String = "",
    val weatherLat: Double = 0.0,
    val weatherLon: Double = 0.0,
    val haWeatherEntity: String = "",
) {
    val searchBar: Boolean get() = searchBarPos != "none"

    fun toJson(): JSONObject = JSONObject().apply {
        put("columns", columns); put("rows", rows); put("homePages", homePages); put("subgrid", subgrid)
        put("sidePadding", sidePadding); put("verticalPadding", verticalPadding); put("pageIndicator", pageIndicator)
        put("wallpaperScroll", wallpaperScroll); put("desktopLock", desktopLock); put("addNewApps", addNewApps)
        put("searchBarPos", searchBarPos)
        put("iconPack", iconPack ?: "")
        put("iconShape", iconShape); put("reshapeLegacy", reshapeLegacy); put("iconScale", iconScale.toDouble()); put("showLabels", showLabels)
        put("labelSize", labelSize.toDouble()); put("labelShadow", labelShadow); put("labelFont", labelFont)
        put("dockSize", dockSize); put("dockPages", dockPages); put("dockIconScale", dockIconScale.toDouble())
        put("dockLabels", dockLabels); put("dockBackground", dockBackground); put("dockBgOpacity", dockBgOpacity.toDouble())
        put("drawerColumns", drawerColumns); put("drawerIconScale", drawerIconScale.toDouble()); put("drawerLabels", drawerLabels)
        put("darkDrawer", darkDrawer); put("drawerOpacity", drawerOpacity.toDouble()); put("drawerKeyboard", drawerKeyboard)
        put("hiddenApps", JSONArray(hiddenApps.toList()))
        put("folderColumns", folderColumns); put("folderOpacity", folderOpacity.toDouble())
        put("gestureSwipeUp", gestureSwipeUp); put("gestureSwipeDown", gestureSwipeDown)
        put("gestureDoubleTap", gestureDoubleTap); put("gestureHome", gestureHome)
        put("badges", badges); put("newsPage", newsPage); put("haPage", haPage); put("haFirst", haFirst)
        put("theme", theme); put("hideStatusBar", hideStatusBar); put("lockPortrait", lockPortrait)
        put("wpMode", wpMode); put("wpParallax", wpParallax.toDouble()); put("wpPalette", wpPalette); put("wpImageVersion", wpImageVersion)
        put("weatherSource", weatherSource); put("weatherCity", weatherCity); put("weatherLat", weatherLat); put("weatherLon", weatherLon)
        put("haWeatherEntity", haWeatherEntity)
    }

    /** Werte in erlaubte Bereiche bringen. */
    fun clamped() = copy(
        columns = columns.coerceIn(3, 8), rows = rows.coerceIn(3, 10), homePages = homePages.coerceIn(1, 7),
        sidePadding = sidePadding.coerceIn(0, 32), verticalPadding = verticalPadding.coerceIn(0, 48),
        iconScale = iconScale.coerceIn(0.5f, 1.5f), labelSize = labelSize.coerceIn(9f, 18f),
        dockSize = dockSize.coerceIn(0, 7), dockPages = dockPages.coerceIn(1, 3), dockIconScale = dockIconScale.coerceIn(0.5f, 1.5f),
        dockBgOpacity = dockBgOpacity.coerceIn(0f, 1f),
        drawerColumns = drawerColumns.coerceIn(3, 7), drawerIconScale = drawerIconScale.coerceIn(0.5f, 1.5f),
        drawerOpacity = drawerOpacity.coerceIn(0.3f, 1f), folderColumns = folderColumns.coerceIn(3, 6),
        folderOpacity = folderOpacity.coerceIn(0.3f, 1f), wpParallax = wpParallax.coerceIn(0f, 1f),
    )

    companion object {
        fun fromJson(o: JSONObject, d: Settings = Settings()) = Settings(
            columns = o.optInt("columns", d.columns), rows = o.optInt("rows", d.rows), homePages = o.optInt("homePages", d.homePages),
            subgrid = o.optBoolean("subgrid", d.subgrid), sidePadding = o.optInt("sidePadding", d.sidePadding),
            verticalPadding = o.optInt("verticalPadding", d.verticalPadding), pageIndicator = o.optBoolean("pageIndicator", d.pageIndicator),
            wallpaperScroll = o.optBoolean("wallpaperScroll", d.wallpaperScroll), desktopLock = o.optBoolean("desktopLock", d.desktopLock),
            addNewApps = o.optBoolean("addNewApps", d.addNewApps), searchBarPos = o.optString("searchBarPos", d.searchBarPos),
            iconPack = if (o.has("iconPack")) o.optString("iconPack").takeIf { it.isNotEmpty() } else d.iconPack,
            iconShape = o.optString("iconShape", d.iconShape), reshapeLegacy = o.optBoolean("reshapeLegacy", d.reshapeLegacy), iconScale = o.optDouble("iconScale", d.iconScale.toDouble()).toFloat(),
            showLabels = o.optBoolean("showLabels", d.showLabels), labelSize = o.optDouble("labelSize", d.labelSize.toDouble()).toFloat(),
            labelShadow = o.optBoolean("labelShadow", d.labelShadow), labelFont = o.optString("labelFont", d.labelFont),
            dockSize = o.optInt("dockSize", d.dockSize), dockPages = o.optInt("dockPages", d.dockPages),
            dockIconScale = o.optDouble("dockIconScale", d.dockIconScale.toDouble()).toFloat(), dockLabels = o.optBoolean("dockLabels", d.dockLabels),
            dockBackground = o.optBoolean("dockBackground", d.dockBackground), dockBgOpacity = o.optDouble("dockBgOpacity", d.dockBgOpacity.toDouble()).toFloat(),
            drawerColumns = o.optInt("drawerColumns", d.drawerColumns), drawerIconScale = o.optDouble("drawerIconScale", d.drawerIconScale.toDouble()).toFloat(),
            drawerLabels = o.optBoolean("drawerLabels", d.drawerLabels), darkDrawer = o.optBoolean("darkDrawer", d.darkDrawer),
            drawerOpacity = o.optDouble("drawerOpacity", d.drawerOpacity.toDouble()).toFloat(), drawerKeyboard = o.optBoolean("drawerKeyboard", d.drawerKeyboard),
            hiddenApps = o.optJSONArray("hiddenApps")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: d.hiddenApps,
            folderColumns = o.optInt("folderColumns", d.folderColumns), folderOpacity = o.optDouble("folderOpacity", d.folderOpacity.toDouble()).toFloat(),
            gestureSwipeUp = o.optString("gestureSwipeUp", d.gestureSwipeUp), gestureSwipeDown = o.optString("gestureSwipeDown", d.gestureSwipeDown),
            gestureDoubleTap = o.optString("gestureDoubleTap", d.gestureDoubleTap), gestureHome = o.optString("gestureHome", d.gestureHome),
            badges = o.optString("badges", d.badges), newsPage = o.optBoolean("newsPage", d.newsPage), haPage = o.optBoolean("haPage", d.haPage),
            haFirst = o.optBoolean("haFirst", d.haFirst), theme = o.optString("theme", d.theme),
            hideStatusBar = o.optBoolean("hideStatusBar", d.hideStatusBar), lockPortrait = o.optBoolean("lockPortrait", d.lockPortrait),
            wpMode = o.optString("wpMode", d.wpMode), wpParallax = o.optDouble("wpParallax", d.wpParallax.toDouble()).toFloat(),
            wpPalette = o.optString("wpPalette", d.wpPalette), wpImageVersion = o.optInt("wpImageVersion", d.wpImageVersion),
            weatherSource = o.optString("weatherSource", d.weatherSource), weatherCity = o.optString("weatherCity", d.weatherCity),
            weatherLat = o.optDouble("weatherLat", d.weatherLat), weatherLon = o.optDouble("weatherLon", d.weatherLon),
            haWeatherEntity = o.optString("haWeatherEntity", d.haWeatherEntity),
        ).clamped()
    }
}

object Prefs {
    private const val NAME = "launchify"
    private const val KEY_SETTINGS = "settings_json"
    private lateinit var prefs: SharedPreferences
    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        _settings.value = prefs.getString(KEY_SETTINGS, null)
            ?.let { runCatching { Settings.fromJson(JSONObject(it)) }.getOrNull() }
            ?: migrate()
    }

    /** Einstellungen von 0.1.1–0.1.12 (einzelne Schlüssel) übernehmen. */
    private fun migrate(): Settings {
        val d = Settings()
        val s = Settings(
            columns = prefs.getInt("columns", d.columns), rows = prefs.getInt("rows", d.rows),
            dockSize = prefs.getInt("dock_size", d.dockSize), dockPages = prefs.getInt("dock_pages", d.dockPages),
            drawerColumns = prefs.getInt("drawer_columns", d.drawerColumns), subgrid = prefs.getBoolean("subgrid", d.subgrid),
            homePages = prefs.getInt("home_pages", d.homePages), iconScale = prefs.getFloat("icon_scale", d.iconScale),
            dockIconScale = prefs.getFloat("dock_icon_scale", d.dockIconScale), sidePadding = prefs.getInt("side_padding", d.sidePadding),
            showLabels = prefs.getBoolean("show_labels", d.showLabels), dockLabels = prefs.getBoolean("dock_labels", d.dockLabels),
            newsPage = prefs.getBoolean("news_page", d.newsPage), haPage = prefs.getBoolean("ha_page", d.haPage),
            haFirst = prefs.getBoolean("ha_first", d.haFirst), iconPack = prefs.getString("icon_pack", null),
            gestureDoubleTap = if (prefs.getBoolean("double_tap_lock", true)) "lock" else "none",
            gestureSwipeDown = if (prefs.getBoolean("swipe_down", true)) "notifications" else "none",
            searchBarPos = if (prefs.getBoolean("search_bar", true)) "bottom" else "none",
            darkDrawer = prefs.getBoolean("dark_drawer", d.darkDrawer),
        ).clamped()
        prefs.edit().putString(KEY_SETTINGS, s.toJson().toString()).apply()
        return s
    }

    fun update(change: (Settings) -> Settings) {
        val s = change(_settings.value).clamped()
        prefs.edit().putString(KEY_SETTINGS, s.toJson().toString()).apply()
        _settings.value = s
    }

    fun replace(s: Settings) = update { s }

    /** Einfache Einzelwerte (News-Quellen, HA-Adresse …). */
    fun string(key: String): String? = prefs.getString(key, null)
    fun putString(key: String, value: String?) = prefs.edit().putString(key, value).apply()
    fun long(key: String): Long = prefs.getLong(key, 0)
    fun putLong(key: String, value: Long) = prefs.edit().putLong(key, value).apply()
}
