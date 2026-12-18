package de.koweco.launchify

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Checkbox
import androidx.compose.material.CheckboxDefaults
import androidx.compose.material.Icon
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.RadioButton
import androidx.compose.material.RadioButtonDefaults
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.TextFieldDefaults
import androidx.compose.material.darkColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Dock
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Einstellungen wie bei Nova in Untermenüs gruppiert. */
class SettingsActivity : ComponentActivity() {
    private var refresh by mutableIntStateOf(0)
    private var status by mutableStateOf<String?>(null)

    private class Palette(dark: Boolean) {
        val bg = if (dark) Color(0xFF121417) else Color(0xFFF1F3F4)
        val card = if (dark) Color(0xFF1E2125) else Color.White
        val text = if (dark) Color.White else Color(0xFF202124)
        val sub = if (dark) Color(0xFF9AA0A6) else Color(0xFF5F6368)
        val accent = if (dark) Color(0xFF8AB4F8) else Color(0xFF1A73E8)
    }

    private lateinit var p: Palette

    // ---------- Dateien wählen ----------

    private val pickNova = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        status = "Importiere Nova-Sicherung …"
        Thread {
            var tries = 0
            while (Apps.apps.value.isEmpty() && tries++ < 50) Thread.sleep(100)
            val r = runCatching { NovaImport.run(this, uri) }
            runOnUiThread {
                r.onSuccess { res ->
                    status = null
                    val text = buildString {
                        append("Übernommen: ${res.apps} Apps, ${res.folders} Ordner, ${res.shortcuts} Verknüpfungen.\n\n")
                        if (res.widgets > 0) append("${res.widgets} Widgets werden jetzt auf dem Startbildschirm neu angelegt. Android fragt dabei einmal, ob Launchify Widgets erstellen darf – „Immer zulassen“ anhaken. Widgets mit Einstellungen öffnen ihre Einstellungsseite noch einmal.\n\n")
                        if (res.shortcuts > 0 && !Shortcuts.canUse(this@SettingsActivity)) append("Verknüpfungen funktionieren, sobald Launchify der Standard-Startbildschirm ist.\n\n")
                        if (res.missing.isNotEmpty()) append("Nicht gefunden (nicht installiert): ${res.missing.take(15).joinToString(", ")}")
                    }
                    android.app.AlertDialog.Builder(this).setTitle("Nova-Layout übernommen").setMessage(text.trim())
                        .setPositiveButton("Zum Startbildschirm") { _, _ -> goHome() }.show()
                }.onFailure { e -> status = "Import fehlgeschlagen: ${e.message ?: e.javaClass.simpleName}" }
            }
        }.start()
    }

    private val pickImage = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri ?: return@registerForActivityResult
        status = "Übernehme Bild …"
        Thread {
            val r = runCatching { WallpaperStore.importUri(this, uri) }
            runOnUiThread { status = r.fold({ "Bild übernommen – unten fest setzen oder als 3D-Bild verwenden." }, { "Fehler: ${it.message}" }) }
        }.start()
    }

    private val pickVideo = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri ?: return@registerForActivityResult
        status = "Übernehme Video …"
        Thread {
            val r = runCatching { WallpaperStore.importUri(this, uri, video = true) }
            runOnUiThread {
                r.onSuccess {
                    Prefs.update { it.copy(wpMode = "video") }; status = "Video übernommen."
                    if (!WallpaperStore.liveActive(this)) activateLive()
                }.onFailure { status = "Fehler: ${it.message}" }
            }
        }.start()
    }

    private val createBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@registerForActivityResult
        status = runCatching { Backup.export(this, uri) }.fold({ "Sicherung gespeichert." }, { "Sichern fehlgeschlagen: ${it.message}" })
    }

    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        runCatching { Backup.restore(this, uri) }.onSuccess { n ->
            status = null
            android.app.AlertDialog.Builder(this).setTitle("Sicherung wiederhergestellt")
                .setMessage(if (n > 0) "$n Widgets werden auf dem Startbildschirm neu angelegt." else "Fertig.")
                .setPositiveButton("Zum Startbildschirm") { _, _ -> goHome() }.show()
        }.onFailure { status = "Wiederherstellen fehlgeschlagen: ${it.message}" }
    }

    private fun goHome() {
        startActivity(Intent(this, LauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Prefs.init(this); Layout.init(this); Apps.init(this); News.init(this)
        setContent {
            val s by Prefs.settings.collectAsState()
            val dark = when (s.theme) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
            p = remember(dark) { Palette(dark) }
            MaterialTheme(colors = if (dark) darkColors(primary = p.accent, secondary = p.accent) else lightColors(primary = p.accent, secondary = p.accent)) {
                Screen(s)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh++
    }

    // ---------- Seiten ----------

    private class Section(val key: String, val title: String, val sub: String, val icon: ImageVector)

    private val sections = listOf(
        Section("home", "Startbildschirm", "Raster, Seiten, Ränder, Suchleiste, Sperre", Icons.Outlined.GridView),
        Section("wallpaper", "Hintergrund", "3D-Sternenhimmel, Wetter, Landschaft, eigenes Bild, Video", Icons.Outlined.Wallpaper),
        Section("icons", "Symbole & Beschriftung", "Symbolpaket, Form, Größe, Schrift", Icons.Outlined.Palette),
        Section("dock", "Dock", "Plätze, Seiten, Größe, Hintergrund", Icons.Outlined.Dock),
        Section("drawer", "App-Schublade", "Spalten, Aussehen, ausgeblendete Apps", Icons.Outlined.Apps),
        Section("folders", "Ordner", "Spalten, Deckkraft", Icons.Outlined.Folder),
        Section("gestures", "Gesten", "Wischen, Doppeltippen, Home-Taste", Icons.Outlined.Gesture),
        Section("badges", "Benachrichtigungspunkte", "Punkt oder Zahl an App-Symbolen", Icons.Outlined.NotificationsActive),
        Section("pages", "News & Home Assistant", "Seiten links, Quellen, HA-Adresse", Icons.Outlined.ViewCarousel),
        Section("general", "Allgemein", "Farbschema, Statusleiste, Ausrichtung", Icons.Outlined.Tune),
        Section("backup", "Sichern & Wiederherstellen", "Nova-Import, Launchify-Sicherung", Icons.Outlined.Backup),
        Section("about", "Über & Updates", "Version, Updates, GitHub", Icons.Outlined.Info),
    )

    @Composable
    private fun Screen(s: Settings) {
        @Suppress("UNUSED_EXPRESSION") refresh
        var page by rememberSaveable { mutableStateOf(intent.getStringExtra("page") ?: "main") }
        var sub by rememberSaveable { mutableStateOf<String?>(null) }
        BackHandler(page != "main") { if (sub != null) sub = null else page = "main" }
        val title = sections.firstOrNull { it.key == page }?.title ?: "Launchify"
        Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (page != "main") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Zurück", tint = p.text,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { if (sub != null) sub = null else page = "main" }.padding(12.dp))
                } else Spacer(Modifier.width(12.dp))
                Text(title, color = p.text, fontSize = 24.sp)
            }
            status?.let { Text(it, color = p.accent, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) }
            LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                when (page) {
                    "main" -> mainPage { page = it }
                    "home" -> homePage(s)
                    "wallpaper" -> if (sub == "search") wallpaperSearch() else wallpaperPage(s) { sub = it }
                    "icons" -> iconsPage(s)
                    "dock" -> dockPage(s)
                    "drawer" -> if (sub == "hidden") hiddenAppsPage(s) else drawerPage(s) { sub = "hidden" }
                    "folders" -> foldersPage(s)
                    "gestures" -> { val g = sub; if (g != null) actionPicker(s, g) { sub = null } else gesturesPage(s) { sub = it } }
                    "badges" -> badgesPage(s)
                    "pages" -> pagesPage(s)
                    "general" -> generalPage(s)
                    "backup" -> backupPage()
                    "about" -> aboutPage()
                }
            }
        }
    }

    private fun LazyListScope.mainPage(open: (String) -> Unit) {
        item {
            val isDefault = SystemActions.isDefaultLauncher(this@SettingsActivity)
            if (!isDefault) Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Title("Noch nicht Standard-Startbildschirm")
                        Sub("Für Verknüpfungen und die Home-Taste Launchify als Standard festlegen.")
                    }
                    TextButton({ SystemActions.requestDefaultLauncher(this@SettingsActivity) }) { Text("Festlegen") }
                }
            }
        }
        item {
            Card {
                sections.forEach { sec ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { open(sec.key) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(sec.icon, null, tint = p.accent, modifier = Modifier.padding(horizontal = 8.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(sec.title, color = p.text, fontSize = 16.sp)
                            Text(sec.sub, color = p.sub, fontSize = 13.sp)
                        }
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = p.sub)
                    }
                }
            }
        }
    }

    private val wpModes = listOf(
        "system" to ("Fest (System)" to "Dein normales Hintergrundbild aus der Android-Auswahl"),
        "stars" to ("Sternenhimmel 3D" to "Funkelnde Sterne in drei Tiefen, Sternschnuppen"),
        "weather" to ("Wetter" to "Regen, Schnee, Wolken, Nebel, Gewitter oder Sonne – je nach aktuellem Wetter"),
        "landscape" to ("Landschaft" to "Bergschichten und Wolken, Farben nach Tageszeit"),
        "gradient" to ("Farbverlauf" to "Langsam fließende Farben"),
        "image" to ("Eigenes Bild 3D" to "Foto aus Galerie oder Netz, bewegt sich beim Kippen; GIFs animiert"),
        "video" to ("Video" to "Eigenes Video als stumme Endlosschleife"),
    )

    private fun LazyListScope.wallpaperPage(s: Settings, openSub: (String) -> Unit) {
        item {
            val live = WallpaperStore.liveActive(this@SettingsActivity)
            if (s.wpMode != "system" && !live) Card {
                Title("Live-Hintergrund ist noch nicht aktiv")
                Sub("Damit die gewählte Art auf dem Startbildschirm erscheint, einmal festlegen: im Android-Fenster „Hintergrund festlegen“ antippen.")
                TextButton({ activateLive() }) { Text("Jetzt aktivieren") }
            }
            Card {
                Header("Art")
                val choose: (String) -> Unit = { k ->
                    Prefs.update { it.copy(wpMode = k) }
                    if (k == "system" && WallpaperStore.liveActive(this@SettingsActivity)) backToStatic()
                    // Bewegte Art gewählt, Live-Hintergrund aber noch nicht aktiv -> gleich das Android-Fenster zum Festlegen
                    else if (k != "system" && k != "video" && k != "image" && !WallpaperStore.liveActive(this@SettingsActivity)) activateLive()
                }
                wpModes.forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth().clickable { choose(k) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(s.wpMode == k, { choose(k) }, colors = RadioButtonDefaults.colors(selectedColor = p.accent))
                        Column(Modifier.weight(1f)) {
                            Text(v.first, color = p.text, fontSize = 15.sp)
                            Text(v.second, color = p.sub, fontSize = 12.sp)
                        }
                    }
                }
                if (s.wpMode == "system") {
                    TextButton({ SystemActions.setWallpaper(this@SettingsActivity) }) { Text("Android-Hintergrundauswahl öffnen") }
                } else if (!live) {
                    Sub("Der Live-Hintergrund von Launchify ist noch nicht aktiv. Im folgenden Fenster „Hintergrund festlegen“ antippen (Startbildschirm oder beide).")
                    TextButton({ activateLive() }) { Text("Live-Hintergrund aktivieren") }
                } else Sub("Live-Hintergrund aktiv – Änderungen wirken sofort.")
            }
        }
        if (s.wpMode != "system" && s.wpMode != "video") item {
            Card {
                Header("Bewegung")
                Percent("Tiefenwirkung beim Kippen", s.wpParallax, 0f..1f) { v -> Prefs.update { it.copy(wpParallax = v) } }
                Sub("0 % = aus (spart etwas Akku). Alles Bewegte läuft nur, solange der Startbildschirm zu sehen ist.")
            }
        }
        if (s.wpMode == "gradient") item {
            Card {
                Header("Farben")
                listOf("aurora" to "Polarlicht", "sunset" to "Sonnenuntergang", "ocean" to "Ozean", "forest" to "Wald", "mono" to "Grau").forEach { (k, l) ->
                    Radio(l, s.wpPalette == k) { Prefs.update { it.copy(wpPalette = k) } }
                }
            }
        }
        if (s.wpMode == "weather") item {
            var city by remember { mutableStateOf(s.weatherCity) }
            var entity by remember { mutableStateOf(s.haWeatherEntity) }
            var token by remember { mutableStateOf(Prefs.string("ha_token") ?: "") }
            var msg by remember { mutableStateOf<String?>(null) }
            Card {
                Header("Wetterdaten")
                Choice("Quelle", s.weatherSource, listOf("openmeteo" to "Open-Meteo", "ha" to "Home Assistant")) { v -> Prefs.update { it.copy(weatherSource = v) } }
                if (s.weatherSource == "openmeteo") {
                    OutlinedTextField(city, { city = it }, label = { Text("Ort (z. B. Frankfurt)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        colors = TextFieldDefaults.outlinedTextFieldColors(textColor = p.text))
                    TextButton({
                        msg = "Suche …"
                        Thread {
                            val r = runCatching { Weather.geocode(city) }
                            runOnUiThread {
                                val g = r.getOrNull()
                                if (g == null) msg = "Ort nicht gefunden" else {
                                    Prefs.update { it.copy(weatherCity = g.first, weatherLat = g.second, weatherLon = g.third) }
                                    city = g.first; msg = "Gespeichert: ${g.first}"; Weather.forceRefresh(this@SettingsActivity)
                                }
                            }
                        }.start()
                    }) { Text("Ort übernehmen") }
                    Sub("Open-Meteo: frei, ohne Konto; es wird nur der Ort abgefragt, kein Standort des Handys.")
                } else {
                    OutlinedTextField(entity, { entity = it }, label = { Text("Wetter-Element (z. B. weather.forecast_home)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        colors = TextFieldDefaults.outlinedTextFieldColors(textColor = p.text))
                    OutlinedTextField(token, { token = it }, label = { Text("Langlebiger Zugangsschlüssel") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        colors = TextFieldDefaults.outlinedTextFieldColors(textColor = p.text))
                    TextButton({
                        Prefs.update { it.copy(haWeatherEntity = entity.trim()) }
                        Prefs.putString("ha_token", token.trim())
                        Weather.forceRefresh(this@SettingsActivity); msg = "Gespeichert"
                    }) { Text("Speichern") }
                    Sub("Adresse aus „News & Home Assistant“. Den Schlüssel erstellst du in Home Assistant unter Profil → Sicherheit → Langlebige Zugangs-Token. Er bleibt nur auf dem Handy und kommt nicht in die Sicherungsdatei.")
                }
                msg?.let { Sub(it) }
                Sub("Aktuell: ${Weather.kind}${if (Weather.isDay) ", Tag" else ", Nacht"}")
            }
        }
        if (s.wpMode == "video") item {
            Card {
                Header("Video")
                Sub(if (WallpaperStore.hasVideo(this@SettingsActivity)) "Ein Video ist geladen." else "Noch kein Video geladen.")
                TextButton({ pickVideo.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }) { Text("Video aus der Galerie wählen") }
            }
        }
        item {
            var url by remember { mutableStateOf("") }
            Card {
                Header("Bilder")
                Sub(if (WallpaperStore.hasImage(this@SettingsActivity)) "Ein Bild ist geladen (für „Eigenes Bild 3D“ oder zum festen Setzen)." else "Noch kein Bild geladen.")
                Row {
                    TextButton({ pickImage.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Aus der Galerie") }
                    TextButton({ openSub("search") }) { Text("Online suchen") }
                }
                OutlinedTextField(url, { url = it }, label = { Text("Bildadresse aus dem Netz") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    colors = TextFieldDefaults.outlinedTextFieldColors(textColor = p.text))
                TextButton({ if (url.isNotBlank()) loadUrl(url.trim()) }) { Text("Bild laden") }
                if (WallpaperStore.hasImage(this@SettingsActivity)) {
                    Header("Geladenes Bild verwenden")
                    Row {
                        TextButton({ useImage3d() }) { Text("Als 3D-Bild") }
                        TextButton({ setStatic(android.app.WallpaperManager.FLAG_SYSTEM) }) { Text("Fest: Start") }
                    }
                    Row {
                        TextButton({ setStatic(android.app.WallpaperManager.FLAG_LOCK) }) { Text("Fest: Sperre") }
                        TextButton({ setStatic(android.app.WallpaperManager.FLAG_SYSTEM or android.app.WallpaperManager.FLAG_LOCK) }) { Text("Fest: beide") }
                    }
                }
            }
        }
    }

    /** Vor dem ersten Aktivieren warnen: Android ersetzt dabei das bisherige Bild und gibt es Apps nicht heraus. */
    private fun activateLive() {
        val go = { runCatching { startActivity(WallpaperStore.activateIntent(this)) }; Unit }
        if (Prefs.string("wp_warned") != null) return go()
        android.app.AlertDialog.Builder(this).setTitle("Live-Hintergrund aktivieren")
            .setMessage("Android ersetzt dabei dein jetziges Hintergrundbild. Später kommst du über „Fest (System)“ zu einem festen Bild zurück – dein jetziges Bild solltest du dafür in der Galerie haben (Apps dürfen das aktuelle Hintergrundbild nicht auslesen).")
            .setPositiveButton("Weiter") { _, _ -> Prefs.putString("wp_warned", "1"); go() }
            .setNegativeButton("Abbrechen", null).show()
    }

    /** Zurück zu einem festen Bild: Android-Auswahl öffnen oder geladenes Bild setzen. */
    private fun backToStatic() {
        val b = android.app.AlertDialog.Builder(this).setTitle("Festes Hintergrundbild")
            .setMessage("Wähle dein Bild in der Android-Hintergrundauswahl (z. B. „Meine Fotos“ oder die Bildersammlungen)" +
                if (WallpaperStore.hasImage(this)) " – oder setze das in Launchify geladene Bild fest." else ".")
            .setPositiveButton("Android-Auswahl") { _, _ -> SystemActions.setWallpaper(this) }
            .setNegativeButton("Abbrechen", null)
        if (WallpaperStore.hasImage(this)) b.setNeutralButton("Geladenes Bild") { _, _ -> setStatic(android.app.WallpaperManager.FLAG_SYSTEM or android.app.WallpaperManager.FLAG_LOCK) }
        b.show()
    }

    private fun loadUrl(url: String) {
        status = "Lade Bild …"
        Thread {
            val r = runCatching { WallpaperStore.download(this, url) }
            runOnUiThread { status = r.fold({ "Bild geladen – unten fest setzen oder als 3D-Bild verwenden." }, { "Laden fehlgeschlagen: ${it.message}" }) }
        }.start()
    }

    private fun useImage3d() {
        Prefs.update { it.copy(wpMode = "image") }
        if (!WallpaperStore.liveActive(this)) activateLive()
        status = "Als 3D-Bild eingestellt."
    }

    private fun setStatic(which: Int) {
        status = "Setze Hintergrund …"
        Thread {
            val r = runCatching { WallpaperStore.setStatic(this, which) }
            runOnUiThread {
                r.onSuccess { if (which and android.app.WallpaperManager.FLAG_SYSTEM != 0) Prefs.update { it.copy(wpMode = "system") } }
                status = r.fold({ "Hintergrund gesetzt." }, { "Fehler: ${it.message}" })
            }
        }.start()
    }

    private fun LazyListScope.wallpaperSearch() {
        item {
            var query by remember { mutableStateOf("") }
            var results by remember { mutableStateOf<List<WallpaperStore.Found>?>(null) }
            var error by remember { mutableStateOf<String?>(null) }
            fun run(block: () -> List<WallpaperStore.Found>) {
                results = null; error = null
                Thread {
                    val r = runCatching(block)
                    runOnUiThread { r.onSuccess { results = it }.onFailure { error = it.message ?: "Fehler" } }
                }.start()
            }
            androidx.compose.runtime.LaunchedEffect(Unit) { run { WallpaperStore.search(this@SettingsActivity, "") } }
            Card {
                OutlinedTextField(query, { query = it }, label = { Text("Suchbegriff (englisch, z. B. mountains, space)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    colors = TextFieldDefaults.outlinedTextFieldColors(textColor = p.text))
                Row {
                    TextButton({ run { WallpaperStore.search(this@SettingsActivity, query) } }) { Text("Suchen") }
                    TextButton({ run { WallpaperStore.search(this@SettingsActivity, "") } }) { Text("Beliebt") }
                    TextButton({ run { WallpaperStore.bing(this@SettingsActivity) } }) { Text("Bing der Woche") }
                }
                Sub("Quelle: wallhaven.cc (nur jugendfreie Bilder) bzw. Bing. Bilder nur privat verwenden.")
            }
            error?.let { Card { Sub("Fehler: $it") } }
            if (results == null && error == null) Card { Sub("Lade …") }
            results?.chunked(3)?.forEach { row ->
                Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { f ->
                        coil3.compose.AsyncImage(
                            model = f.thumb, contentDescription = f.info,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.weight(1f).aspectRatio(9f / 16f).clip(RoundedCornerShape(12.dp)).background(p.card).clickable { askLoad(f) },
                        )
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }

    private fun askLoad(f: WallpaperStore.Found) {
        android.app.AlertDialog.Builder(this).setTitle("Bild verwenden")
            .setMessage(f.info.ifEmpty { "Hintergrundbild" } + "\n\nNach dem Laden unter „Bilder“ fest setzen oder als 3D-Bild verwenden.")
            .setPositiveButton("Laden") { _, _ -> loadUrl(f.full) }
            .setNegativeButton("Abbrechen", null).show()
    }

    private fun LazyListScope.homePage(s: Settings) {
        item {
            Card {
                Header("Raster")
                Stepper("Spalten", s.columns, 3, 8) { v -> Prefs.update { it.copy(columns = v) } }
                Stepper("Zeilen", s.rows, 3, 10) { v -> Prefs.update { it.copy(rows = v) } }
                Stepper("Startseiten", s.homePages, 1, 7) { v -> Prefs.update { it.copy(homePages = v) } }
                Toggle("Feinraster (halbe Zellen)", s.subgrid, "Elemente auch auf halbe Felder setzen, wie Nova „Subgrid“") { v -> Prefs.update { it.copy(subgrid = v) } }
            }
        }
        item {
            Card {
                Header("Ränder")
                Stepper("Seitenrand (dp)", s.sidePadding, 0, 32, step = 4) { v -> Prefs.update { it.copy(sidePadding = v) } }
                Stepper("Rand oben/unten (dp)", s.verticalPadding, 0, 48, step = 4) { v -> Prefs.update { it.copy(verticalPadding = v) } }
            }
        }
        item {
            Card {
                Header("Anzeige")
                Toggle("Seitenpunkte", s.pageIndicator) { v -> Prefs.update { it.copy(pageIndicator = v) } }
                Toggle("Hintergrundbild scrollt mit", s.wallpaperScroll) { v -> Prefs.update { it.copy(wallpaperScroll = v) } }
                Choice("Suchleiste", s.searchBarPos, listOf("none" to "Aus", "top" to "Oben", "bottom" to "Über dem Dock")) { v -> Prefs.update { it.copy(searchBarPos = v) } }
            }
        }
        item {
            Card {
                Header("Verhalten")
                Toggle("Startbildschirm sperren", s.desktopLock, "Nichts verschieben oder entfernen; gedrückt halten zeigt nur Verknüpfungen und App-Info") { v -> Prefs.update { it.copy(desktopLock = v) } }
                Toggle("Neue Apps auf den Startbildschirm", s.addNewApps, "Frisch installierte Apps landen auf dem ersten freien Platz") { v -> Prefs.update { it.copy(addNewApps = v) } }
            }
        }
    }

    private fun LazyListScope.iconsPage(s: Settings) {
        item {
            val packs = remember { IconPacks.installed(this@SettingsActivity) }
            Card {
                Header("Symbolpaket")
                Radio("Keins (App-Symbole)", s.iconPack == null) { Prefs.update { it.copy(iconPack = null) }; Apps.clearIcons() }
                packs.forEach { pk -> Radio(pk.label, s.iconPack == pk.packageName) { Prefs.update { it.copy(iconPack = pk.packageName) }; Apps.clearIcons() } }
                if (packs.isEmpty()) Sub("Kein Symbolpaket installiert (z. B. aus dem Play Store).")
            }
        }
        item {
            Card {
                Header("Symbolform")
                IconShapes.ALL.forEach { (k, label) -> Radio(label, s.iconShape == k) { Prefs.update { it.copy(iconShape = k) }; Apps.clearIcons() } }
                Toggle(
                    "Alle Symbole in diese Form bringen", s.reshapeLegacy,
                    "Auch ältere Apps und Symbolpakete: runde Symbole werden vergrößert, freistehende bekommen eine helle Fläche.",
                ) { v -> Prefs.update { it.copy(reshapeLegacy = v) }; Apps.clearIcons() }
            }
        }
        item {
            Card {
                Header("Größe & Beschriftung")
                Percent("Symbolgröße", s.iconScale) { v -> Prefs.update { it.copy(iconScale = v) } }
                Toggle("App-Namen anzeigen", s.showLabels) { v -> Prefs.update { it.copy(showLabels = v) } }
                if (s.showLabels) {
                    Stepper("Schriftgröße (sp)", s.labelSize.toInt(), 9, 18) { v -> Prefs.update { it.copy(labelSize = v.toFloat()) } }
                    Toggle("Schatten", s.labelShadow) { v -> Prefs.update { it.copy(labelShadow = v) } }
                    Choice("Schrift", s.labelFont, listOf("normal" to "Normal", "condensed" to "Schmal", "medium" to "Kräftig")) { v -> Prefs.update { it.copy(labelFont = v) } }
                }
            }
        }
    }

    private fun LazyListScope.dockPage(s: Settings) {
        item {
            Card {
                Stepper("Plätze im Dock (0 = aus)", s.dockSize, 0, 7) { v -> Prefs.update { it.copy(dockSize = v) } }
                Stepper("Dock-Seiten", s.dockPages, 1, 3) { v -> Prefs.update { it.copy(dockPages = v) } }
                Percent("Symbolgröße im Dock", s.dockIconScale) { v -> Prefs.update { it.copy(dockIconScale = v) } }
                Toggle("App-Namen im Dock", s.dockLabels) { v -> Prefs.update { it.copy(dockLabels = v) } }
                Toggle("Hintergrund", s.dockBackground) { v -> Prefs.update { it.copy(dockBackground = v) } }
                if (s.dockBackground) Percent("Deckkraft", s.dockBgOpacity, 0f..1f) { v -> Prefs.update { it.copy(dockBgOpacity = v) } }
            }
        }
    }

    private fun LazyListScope.drawerPage(s: Settings, openHidden: () -> Unit) {
        item {
            Card {
                Stepper("Spalten", s.drawerColumns, 3, 7) { v -> Prefs.update { it.copy(drawerColumns = v) } }
                Percent("Symbolgröße", s.drawerIconScale) { v -> Prefs.update { it.copy(drawerIconScale = v) } }
                Toggle("App-Namen", s.drawerLabels) { v -> Prefs.update { it.copy(drawerLabels = v) } }
                Toggle("Dunkler Hintergrund", s.darkDrawer) { v -> Prefs.update { it.copy(darkDrawer = v) } }
                Percent("Deckkraft", s.drawerOpacity, 0.3f..1f) { v -> Prefs.update { it.copy(drawerOpacity = v) } }
                Toggle("Tastatur beim Öffnen zeigen", s.drawerKeyboard, "Gleich lostippen, um eine App zu suchen") { v -> Prefs.update { it.copy(drawerKeyboard = v) } }
            }
        }
        item {
            Card {
                Row(Modifier.fillMaxWidth().clickable(onClick = openHidden).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Title("Apps ausblenden")
                        Sub(if (s.hiddenApps.isEmpty()) "Keine ausgeblendet" else "${s.hiddenApps.size} ausgeblendet – bei der Suche weiter auffindbar")
                    }
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = p.sub)
                }
            }
        }
    }

    private fun LazyListScope.hiddenAppsPage(s: Settings) {
        val apps = Apps.apps.value
        item { Text("Angehakte Apps erscheinen nicht in der App-Schublade (die Suche findet sie weiterhin).", color = p.sub, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) }
        items(apps, key = { it.key + it.user.hashCode() }) { a ->
            Row(
                Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.card)
                    .clickable { Prefs.update { x -> x.copy(hiddenApps = if (a.key in x.hiddenApps) x.hiddenApps - a.key else x.hiddenApps + a.key) } }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(Apps.icon(a), null, Modifier.size(36.dp))
                Spacer(Modifier.width(12.dp))
                Text(a.label, color = p.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Checkbox(a.key in s.hiddenApps, null, colors = CheckboxDefaults.colors(checkedColor = p.accent))
            }
            Spacer(Modifier.size(4.dp))
        }
    }

    private fun LazyListScope.foldersPage(s: Settings) {
        item {
            Card {
                Stepper("Spalten im Ordnerfenster", s.folderColumns, 3, 6) { v -> Prefs.update { it.copy(folderColumns = v) } }
                Percent("Deckkraft des Ordnerfensters", s.folderOpacity, 0.3f..1f) { v -> Prefs.update { it.copy(folderOpacity = v) } }
                Sub("Ordner entstehen, wenn du eine App auf eine andere ziehst. Antippen öffnet, im Ordner oben den Namen antippen zum Umbenennen.")
            }
        }
    }

    private val gestureNames = listOf(
        "gestureSwipeUp" to "Nach oben wischen",
        "gestureSwipeDown" to "Nach unten wischen",
        "gestureDoubleTap" to "Doppeltippen",
        "gestureHome" to "Home-Taste auf der Startseite",
    )

    private fun gestureValue(s: Settings, key: String) = when (key) {
        "gestureSwipeUp" -> s.gestureSwipeUp; "gestureSwipeDown" -> s.gestureSwipeDown
        "gestureDoubleTap" -> s.gestureDoubleTap; else -> s.gestureHome
    }

    private fun setGesture(key: String, value: String) = Prefs.update {
        when (key) {
            "gestureSwipeUp" -> it.copy(gestureSwipeUp = value); "gestureSwipeDown" -> it.copy(gestureSwipeDown = value)
            "gestureDoubleTap" -> it.copy(gestureDoubleTap = value); else -> it.copy(gestureHome = value)
        }
    }

    private fun LazyListScope.gesturesPage(s: Settings, pick: (String) -> Unit) {
        item {
            Card {
                gestureNames.forEach { (key, name) ->
                    Row(Modifier.fillMaxWidth().clickable { pick(key) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Title(name)
                            Sub(Actions.label(gestureValue(s, key)))
                        }
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = p.sub)
                    }
                }
            }
        }
        item {
            val needs = listOf(s.gestureSwipeUp, s.gestureSwipeDown, s.gestureDoubleTap, s.gestureHome).any { it == "lock" || it == "recents" }
            if (needs && LockService.instance == null) Card {
                Title("Bedienungshilfe nötig")
                Sub("„Bildschirm sperren“ und „Letzte Apps“ gehen ohne Root nur über eine Bedienungshilfe. Bei aus einer APK installierten Apps vorher in den App-Infos über ⋮ „Eingeschränkte Einstellungen zulassen“.")
                TextButton({ startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Bedienungshilfen öffnen") }
            }
        }
    }

    private fun LazyListScope.actionPicker(s: Settings, key: String, done: () -> Unit) {
        val current = gestureValue(s, key)
        item {
            Card {
                Header(gestureNames.first { it.first == key }.second)
                Actions.ALL.forEach { (a, label) -> Radio(label, current == a) { setGesture(key, a); done() } }
            }
        }
        item { Text("App starten", color = p.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) }
        items(Apps.apps.value, key = { it.key + it.user.hashCode() }) { a ->
            Row(
                Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.card)
                    .clickable { setGesture(key, "app:" + a.key); done() }.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(Apps.icon(a), null, Modifier.size(32.dp))
                Spacer(Modifier.width(12.dp))
                Text(a.label, color = p.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                RadioButton(current == "app:" + a.key, null, colors = RadioButtonDefaults.colors(selectedColor = p.accent))
            }
            Spacer(Modifier.size(4.dp))
        }
    }

    private fun LazyListScope.badgesPage(s: Settings) {
        item {
            val access = Badges.hasAccess(this@SettingsActivity)
            Card {
                Choice("Anzeige", s.badges, listOf("off" to "Aus", "dot" to "Punkt", "count" to "Zahl")) { v -> Prefs.update { it.copy(badges = v) } }
                if (s.badges != "off" && !access) {
                    Sub("Launchify braucht dafür Zugriff auf Benachrichtigungen (nur zum Zählen je App, Inhalte werden nicht gelesen). Bei aus einer APK installierten Apps vorher in den App-Infos über ⋮ „Eingeschränkte Einstellungen zulassen“.")
                    TextButton({ Badges.requestAccess(this@SettingsActivity) }) { Text("Zugriff erlauben") }
                } else if (s.badges != "off") Sub("Zugriff erteilt.")
            }
        }
    }

    private fun LazyListScope.pagesPage(s: Settings) {
        item {
            Card {
                Header("Seiten links vom Startbildschirm")
                Toggle("News", s.newsPage) { v -> Prefs.update { it.copy(newsPage = v) } }
                Toggle("Home Assistant", s.haPage) { v -> Prefs.update { it.copy(haPage = v) } }
                if (s.newsPage && s.haPage) Toggle("Home Assistant direkt neben dem Startbildschirm", s.haFirst) { v -> Prefs.update { it.copy(haFirst = v) } }
            }
        }
        if (s.haPage) item {
            var url by remember { mutableStateOf(Ha.url() ?: "") }
            var saved by remember { mutableStateOf<String?>(null) }
            Card {
                Header("Home Assistant")
                OutlinedTextField(url, { url = it; saved = null }, label = { Text("Adresse") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    colors = TextFieldDefaults.outlinedTextFieldColors(textColor = p.text))
                Row {
                    TextButton({ saved = if (Ha.setUrl(url)) "Gespeichert" else "Ungültige Adresse" }) { Text("Speichern") }
                    TextButton({ Ha.logout(); saved = "Abgemeldet" }) { Text("Abmelden") }
                }
                saved?.let { Sub(it) }
                Sub("Anmeldung direkt auf der Home-Assistant-Seite. Seite wechseln: waagerecht wischen (nicht auf Schiebereglern).")
            }
        }
        if (s.newsPage) newsSources()
    }

    private fun LazyListScope.newsSources() {
        item { Text("News-Quellen", color = p.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) }
        item {
            var sources by remember { mutableStateOf(News.enabledIds()) }
            var custom by remember { mutableStateOf(News.customSources()) }
            (News.PRESETS + custom).groupBy { it.category }.forEach { (cat, list) ->
                Card {
                    Text(cat, color = p.accent, fontWeight = FontWeight.Medium, fontSize = 14.sp, modifier = Modifier.padding(bottom = 4.dp))
                    list.forEach { src ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                News.setEnabled(src.id, src.id !in sources); sources = News.enabledIds(); News.refresh(force = true)
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(src.id in sources, null, colors = CheckboxDefaults.colors(checkedColor = p.accent))
                            Spacer(Modifier.width(8.dp))
                            Text(src.name, color = p.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            if (src.custom) Icon(Icons.Outlined.Delete, "löschen", tint = p.sub, modifier = Modifier.clickable {
                                News.removeCustom(src.id); custom = News.customSources(); sources = News.enabledIds()
                            }.padding(8.dp))
                        }
                    }
                }
            }
            var name by remember { mutableStateOf("") }
            var url by remember { mutableStateOf("") }
            Card {
                Title("Eigene Quelle (RSS/Atom)")
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = TextFieldDefaults.outlinedTextFieldColors(textColor = p.text))
                OutlinedTextField(url, { url = it }, label = { Text("Feed-Adresse") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = TextFieldDefaults.outlinedTextFieldColors(textColor = p.text))
                TextButton({
                    val u = url.trim().let { if (it.startsWith("http")) it else "https://$it" }
                    if (url.isNotBlank()) { News.addCustom(name.trim(), u); custom = News.customSources(); sources = News.enabledIds(); name = ""; url = ""; News.refresh(force = true) }
                }) { Text("Hinzufügen") }
            }
        }
    }

    private fun LazyListScope.generalPage(s: Settings) {
        item {
            Card {
                Choice("Farbschema (Feed, Menüs, Einstellungen)", s.theme, listOf("system" to "System", "light" to "Hell", "dark" to "Dunkel")) { v -> Prefs.update { it.copy(theme = v) } }
                Toggle("Statusleiste ausblenden", s.hideStatusBar, "Auf dem Startbildschirm; vom oberen Rand wischen zeigt sie kurz") { v -> Prefs.update { it.copy(hideStatusBar = v) } }
                Toggle("Nur Hochformat", s.lockPortrait) { v -> Prefs.update { it.copy(lockPortrait = v) } }
            }
        }
    }

    private fun LazyListScope.backupPage() {
        item {
            Card {
                Header("Von Nova Launcher übernehmen")
                Sub("In Nova: Einstellungen → Sichern & Wiederherstellen → Sichern (Datei .novabackup). Übernimmt Raster, Seiten, Dock, Apps, Ordner, Verknüpfungen, Symbolpaket, Symbolform, Gesten und Widgets. Der jetzige Startbildschirm wird ersetzt.")
                TextButton({ pickNova.launch(arrayOf("*/*")) }) { Text("Nova-Sicherung importieren") }
            }
        }
        item {
            Card {
                Header("Launchify-Sicherung")
                Sub("Einstellungen, Startbildschirm, News-Quellen und HA-Adresse als Datei. Widgets werden beim Wiederherstellen neu angelegt.")
                Row {
                    TextButton({ createBackup.launch("launchify-sicherung.json") }) { Text("Sichern") }
                    TextButton({ openBackup.launch(arrayOf("application/json", "*/*")) }) { Text("Wiederherstellen") }
                }
            }
        }
    }

    private class Repo(val name: String, val description: String, val url: String)

    /** Öffentliche Repos des Autors live von GitHub (ohne Forks/Archiv), zuletzt bearbeitete zuerst. */
    private fun loadRepos(): List<Repo> {
        val c = java.net.URL("https://api.github.com/users/${Updater.AUTHOR}/repos?per_page=100&type=owner&sort=pushed").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 15_000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "Launchify")
        val a = org.json.JSONArray(c.inputStream.use { it.readBytes().decodeToString() })
        return (0 until a.length()).map { a.getJSONObject(it) }
            .filter { !it.optBoolean("fork") && !it.optBoolean("archived") && !it.optBoolean("private") }
            .map { Repo(it.getString("name"), it.optString("description").takeIf { d -> d != "null" } ?: "", it.getString("html_url")) }
    }

    private fun open(url: String) = runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    private fun LazyListScope.aboutPage() {
        item {
            Card {
                Title("Launchify ${Updater.versionName(this@SettingsActivity)}")
                Sub("Startbildschirm mit News-Feed und Home-Assistant-Seite.")
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { open(Updater.AUTHOR_URL) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Autor", color = p.sub, fontSize = 14.sp, modifier = Modifier.width(72.dp))
                    Text(Updater.AUTHOR, color = p.accent, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    Text("github.com/${Updater.AUTHOR}", color = p.sub, fontSize = 13.sp)
                }
                Row {
                    TextButton({ Updater.manualCheck(this@SettingsActivity) }) { Text("Nach Updates suchen") }
                    TextButton({ open(Updater.REPO_URL) }) { Text("Quellcode") }
                }
                val isDefault = SystemActions.isDefaultLauncher(this@SettingsActivity)
                TextButton({ SystemActions.requestDefaultLauncher(this@SettingsActivity) }) { Text(if (isDefault) "Standard-Startbildschirm ändern" else "Als Standard festlegen") }
            }
        }
        item {
            val repos by androidx.compose.runtime.produceState<Result<List<Repo>>?>(null) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { loadRepos() } }
            }
            Card {
                Header("Weitere Projekte von ${Updater.AUTHOR}")
                when (val r = repos) {
                    null -> Sub("Lade Liste von GitHub …")
                    else -> r.onFailure { Sub("Liste nicht erreichbar (${it.message ?: "offline"}).") }.onSuccess { list ->
                        list.filter { it.name != "launchify" }.forEach { repo ->
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { open(repo.url) }.padding(vertical = 8.dp)) {
                                Text(repo.name, color = p.accent, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                if (repo.description.isNotEmpty()) Text(repo.description, color = p.sub, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    // ---------- Bausteine ----------

    @Composable
    private fun Header(text: String) =
        Text(text, color = p.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))

    @Composable
    private fun Title(text: String) = Text(text, color = p.text, fontSize = 16.sp)

    @Composable
    private fun Sub(text: String) = Text(text, color = p.sub, fontSize = 13.sp, modifier = Modifier.padding(vertical = 2.dp))

    @Composable
    private fun Card(content: @Composable () -> Unit) {
        Column(
            Modifier.padding(horizontal = 12.dp, vertical = 5.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.card).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) { content() }
    }

    @Composable
    private fun Toggle(text: String, value: Boolean, sub: String? = null, set: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().clickable { set(!value) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(text, color = p.text, fontSize = 16.sp)
                sub?.let { Text(it, color = p.sub, fontSize = 13.sp) }
            }
            Switch(value, set, colors = SwitchDefaults.colors(checkedThumbColor = p.accent))
        }
    }

    @Composable
    private fun Stepper(text: String, value: Int, min: Int, max: Int, step: Int = 1, set: (Int) -> Unit) {
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, color = p.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Icon(Icons.Outlined.Remove, "weniger", tint = p.text, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { if (value > min) set((value - step).coerceAtLeast(min)) }.padding(10.dp))
            Text("$value", color = p.text, fontSize = 18.sp, modifier = Modifier.width(40.dp), textAlign = TextAlign.Center)
            Icon(Icons.Outlined.Add, "mehr", tint = p.text, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { if (value < max) set((value + step).coerceAtMost(max)) }.padding(10.dp))
        }
    }

    @Composable
    private fun Percent(text: String, value: Float, range: ClosedFloatingPointRange<Float> = 0.5f..1.5f, set: (Float) -> Unit) {
        Text("$text ${(value * 100).toInt()} %", color = p.text, fontSize = 16.sp, modifier = Modifier.padding(top = 8.dp))
        Slider(value, { v -> set(Math.round(v * 20) / 20f) }, valueRange = range, colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent))
    }

    @Composable
    private fun Radio(label: String, selected: Boolean, onClick: () -> Unit) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected, onClick, colors = RadioButtonDefaults.colors(selectedColor = p.accent))
            Text(label, color = p.text, fontSize = 15.sp)
        }
    }

    @Composable
    private fun Choice(text: String, value: String, options: List<Pair<String, String>>, set: (String) -> Unit) {
        Text(text, color = p.text, fontSize = 16.sp, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (k, label) ->
                val sel = k == value
                Box(
                    Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(50))
                        .background(if (sel) p.accent else p.bg).clickable { set(k) }.padding(horizontal = 8.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(label, color = if (sel) Color.White else p.text, fontSize = 14.sp, maxLines = 1) }
            }
        }
    }
}
