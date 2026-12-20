package de.koweco.launchify

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Process
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.PhotoSizeSelectLarge
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.outlined.HomeWork
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap

val sheetBg = Color(0xFF202327)
val sheetText = Color(0xFFE8EAED)
val sheetSecondary = Color(0xFF9AA0A6)

/** Abgedunkelter Hintergrund; Tippen daneben schließt. */
@Composable
fun Scrim(onDismiss: () -> Unit, dim: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().background(if (dim) Color(0x99000000) else Color.Transparent).pointerInput(Unit) { detectTapGestures { onDismiss() } },
        content = content,
    )
}

@Composable
fun Sheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Scrim(onDismiss) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(sheetBg)
                .clickable(MutableInteractionSource(), null) {}
                .padding(vertical = 12.dp),
        ) { content() }
    }
}

@Composable
fun SheetRow(icon: ImageVector?, text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = sheetSecondary)
            Spacer(Modifier.width(16.dp))
        }
        Text(text, color = sheetText, fontSize = 16.sp)
    }
}

@Composable
fun SheetTitle(text: String) {
    Text(text, color = sheetText, fontSize = 18.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

// ---------- App-Verknüpfungen (wie Nova: lange drücken zeigt „Neue Nachricht“ usw.) ----------

fun shortcuts(context: Context, app: AppInfo): List<ShortcutInfo> = runCatching {
    val la = context.getSystemService(LauncherApps::class.java)
    if (!la.hasShortcutHostPermission()) return emptyList()
    val q = LauncherApps.ShortcutQuery()
        .setPackage(app.packageName)
        .setActivity(app.component)
        .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
    la.getShortcuts(q, app.user).orEmpty().sortedBy { it.rank }.take(5)
}.getOrDefault(emptyList())

@Composable
fun AppMenu(
    app: AppInfo,
    item: Item?,
    onDismiss: () -> Unit,
    onAddHome: (() -> Unit)?,
    onRemove: (() -> Unit)?,
    onEdit: (() -> Unit)? = null,
    onAddShortcut: ((ShortcutInfo) -> Unit)? = null,
) {
    val context = LocalContext.current
    val list = remember(app.key) { shortcuts(context, app) }
    val la = remember { context.getSystemService(LauncherApps::class.java) }
    Sheet(onDismiss) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(Apps.icon(app), null, Modifier.size(36.dp))
            Spacer(Modifier.width(12.dp))
            Text(app.label, color = sheetText, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        }
        list.forEach { si ->
            val icon = remember(si.id) {
                runCatching { la.getShortcutIconDrawable(si, context.resources.displayMetrics.densityDpi)?.toBitmap(96, 96)?.asImageBitmap() }.getOrNull()
            }
            Row(
                Modifier.fillMaxWidth().clickable {
                    onDismiss()
                    runCatching { la.startShortcut(si, null, null) }
                }.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) Image(icon, null, Modifier.size(24.dp)) else Spacer(Modifier.size(24.dp))
                Spacer(Modifier.width(16.dp))
                Text((si.shortLabel ?: si.longLabel ?: "").toString(), color = sheetText, fontSize = 16.sp, modifier = Modifier.weight(1f))
                // Verknüpfung als eigenes Symbol auf den Startbildschirm (danach per Ziehen an den Wunschplatz, auch ins Dock)
                onAddShortcut?.let { add ->
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).clickable { onDismiss(); add(si) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.Add, "Zum Startbildschirm", tint = sheetSecondary) }
                }
            }
        }
        if (list.isNotEmpty()) Spacer(Modifier.height(4.dp).fillMaxWidth().background(Color(0x22FFFFFF)))
        onAddHome?.let { SheetRow(Icons.Outlined.HomeWork, "Zum Startbildschirm") { onDismiss(); it() } }
        if (item == null) {
            val hidden = app.key in Prefs.settings.value.hiddenApps
            SheetRow(Icons.Outlined.Remove, if (hidden) "In der App-Schublade wieder zeigen" else "In der App-Schublade ausblenden") {
                onDismiss()
                Prefs.update { s -> s.copy(hiddenApps = if (hidden) s.hiddenApps - app.key else s.hiddenApps + app.key) }
            }
        }
        onEdit?.let { SheetRow(Icons.Outlined.Edit, "Bearbeiten (Name, Symbol)") { onDismiss(); it() } }
        SheetRow(Icons.Outlined.Info, "App-Info") { onDismiss(); Apps.appInfo(context, app) }
        if (!Apps.isSystemApp(context, app)) SheetRow(Icons.Outlined.Delete, "Deinstallieren") { onDismiss(); Apps.uninstall(context, app) }
        if (!Prefs.settings.value.desktopLock) onRemove?.let { SheetRow(Icons.Outlined.Remove, if (item?.page == Item.DOCK) "Aus dem Dock entfernen" else "Vom Startbildschirm entfernen") { onDismiss(); it() } }
    }
}

@Composable
fun HomeMenu(onDismiss: () -> Unit, onWidgets: () -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    Sheet(onDismiss) {
        SheetRow(Icons.Outlined.Widgets, "Widgets") { onDismiss(); onWidgets() }
        SheetRow(Icons.Outlined.Wallpaper, "Hintergrund") {
            onDismiss()
            context.startActivity(android.content.Intent(context, SettingsActivity::class.java).putExtra("page", "wallpaper"))
        }
        SheetRow(Icons.Outlined.Settings, "Launchify-Einstellungen") { onDismiss(); onSettings() }
    }
}

@Composable
fun WidgetMenu(item: Item, onDismiss: () -> Unit, onResize: () -> Unit) {
    val info = remember(item.widgetId) { Widgets.info(item.widgetId) }
    val context = LocalContext.current
    // immer den aktuellen Stand aus dem Layout lesen
    val items by Layout.items.collectAsState()
    val live = items.firstOrNull { it.id == item.id } ?: item
    val fill = !live.pad
    Sheet(onDismiss) {
        SheetTitle(info?.loadLabel(context.packageManager) ?: "Widget")
        if (live.page == Item.DOCK) SheetRow(Icons.Outlined.OpenWith, "Auf die Startseite") { onDismiss(); Layout.moveToHome(live.id, 0) }
        else SheetRow(Icons.Outlined.PhotoSizeSelectLarge, "Größe ändern / verschieben") { onDismiss(); onResize() }
        Row(
            Modifier.fillMaxWidth().clickable { Layout.setPad(live.id, fill) }.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.OpenWith, null, tint = sheetSecondary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("Füllung", color = sheetText, fontSize = 16.sp)
                Text(if (fill) "An: Widget reicht bis an den Rand" else "Aus: mit Innenabstand", color = sheetSecondary, fontSize = 13.sp)
            }
            androidx.compose.material.Switch(fill, { on -> Layout.setPad(live.id, !on) })
        }
        if (info?.configure != null) SheetRow(Icons.Outlined.Settings, "Widget einstellen") {
            onDismiss()
            (context as? LauncherActivity)?.reconfigureWidget(live.widgetId)
        }
        SheetRow(Icons.Outlined.Delete, "Entfernen") {
            onDismiss()
            Layout.remove(live.id)
            Widgets.delete(live.widgetId)
        }
    }
}

/** Geöffneter Ordner: Name zum Umbenennen, Apps/Verknüpfungen im Raster. */
@Composable
fun FolderSheet(item: Item, drag: DragState, onDismiss: () -> Unit, onLaunch: (String) -> Unit, onDropOutside: (String) -> Unit = {}) {
    val context = LocalContext.current
    var name by remember(item.id) { mutableStateOf(item.label) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    val badges by Badges.counts.collectAsState()
    // Ziehen: im Ordner umsortieren, aus dem Fenster hinaus = auf den Startbildschirm
    var panel by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val cells = remember { HashMap<String, androidx.compose.ui.geometry.Rect>() }
    val dragging = drag.newApp?.takeIf { drag.suspended || drag.active }
    val outside = dragging != null && !drag.suspended
    val cur by androidx.compose.runtime.rememberUpdatedState(item)
    val outsideNow by androidx.compose.runtime.rememberUpdatedState(onDropOutside)
    LaunchedEffect(dragging) {
        while (drag.active && drag.newApp != null) {
            val p = drag.pointer
            val inside = panel.contains(p)
            if (drag.suspended && !inside) drag.suspended = false
            if (drag.suspended) {
                val e = drag.newApp ?: break
                val target = cells.entries.firstOrNull { it.key != e && it.value.contains(p) }?.key
                if (target != null) Layout.reorderFolder(cur.id, e, cur.apps.indexOf(target))
            }
            kotlinx.coroutines.delay(50)
        }
    }
    Scrim({ Layout.renameFolder(item.id, name.ifBlank { "Ordner" }); onDismiss() }, dim = !outside) {
        // Ordnerfenster so hoch wie nötig, bis fast zur Bildschirmhöhe – Scrollen erst, wenn es wirklich nicht passt
        val maxGrid = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp - 220.dp).coerceAtLeast(240.dp)
        Column(
            Modifier
                .align(Alignment.Center)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .alpha(if (outside) 0f else 1f)
                .onGloballyPositioned { panel = it.boundsInRoot() }
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xFF202327).copy(alpha = Prefs.settings.value.folderOpacity))
                .clickable(MutableInteractionSource(), null) {}
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    textStyle = TextStyle(color = sheetText, fontSize = 20.sp, fontWeight = FontWeight.Medium),
                    cursorBrush = SolidColor(sheetText), modifier = Modifier.weight(1f),
                )
                Icon(Icons.Outlined.Edit, null, tint = sheetSecondary, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(12.dp))
            val entries = item.apps.filter { Shortcuts.parse(it) != null || Apps.find(it) != null }
            LazyVerticalGrid(GridCells.Fixed(Prefs.settings.value.folderColumns), modifier = Modifier.heightIn(max = maxGrid)) {
                itemsIndexed(entries, key = { _, e -> e }) { _, e ->
                    var pos by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                    Column(
                        Modifier
                            .animateItem()
                            .alpha(if (drag.newApp == e) 0.25f else 1f)
                            .onGloballyPositioned { pos = it.positionInRoot(); cells[e] = it.boundsInRoot() }
                            .padding(vertical = 8.dp)
                            .pointerInput(e) { detectTapGestures(onTap = { onLaunch(e) }) }
                            .pointerInput(e, "drag") {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { o ->
                                        drag.begin(null, e, pos, o, androidx.compose.ui.geometry.Size(size.width.toFloat(), size.height.toFloat()))
                                        drag.suspended = true
                                    },
                                    onDrag = { c, d -> c.consume(); drag.pointer += d },
                                    onDragEnd = {
                                        val moved = (drag.pointer - drag.start).getDistance() > 24f
                                        when {
                                            !moved -> { drag.end(); menuFor = e }
                                            drag.suspended -> drag.end()
                                            else -> outsideNow(e)
                                        }
                                    },
                                    onDragCancel = { drag.end() },
                                )
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val icon = remember(e) { entryIcon(context, e) }
                        // Benachrichtigungspunkt wie auf dem Startbildschirm, damit man sieht, welche App Neuigkeiten hat
                        Box {
                            if (icon != null) Image(icon, null, Modifier.size(52.dp)) else Spacer(Modifier.size(52.dp))
                            BadgeDot(Badges.forEntry(badges, e), Prefs.settings.value.badges, 52.dp, Modifier.align(Alignment.TopEnd))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(entryLabel(e), color = sheetText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    menuFor?.let { e ->
        Sheet({ menuFor = null }) {
            SheetTitle(entryLabel(e))
            SheetRow(Icons.Outlined.HomeWork, "Aus dem Ordner auf den Startbildschirm") {
                menuFor = null
                Layout.removeFromFolder(item.id, e)
                Layout.addEntry(e, maxOf(0, item.page))
                if (item.apps.size <= 2) onDismiss()
            }
            SheetRow(Icons.Outlined.Remove, "Aus dem Ordner entfernen") {
                menuFor = null
                Layout.removeFromFolder(item.id, e)
                if (item.apps.size <= 2) onDismiss()
            }
            Apps.find(e)?.let { a -> SheetRow(Icons.Outlined.Info, "App-Info") { menuFor = null; Apps.appInfo(context, a) } }
        }
    }
}

/** Auswahl aller Widgets und Verknüpfungs-Widgets (z. B. Direktwahl), nach App gruppiert. */
@Composable
fun WidgetPicker(
    cellW: Float, cellH: Float, title: String = "Widgets",
    onDismiss: () -> Unit, onPick: (AppWidgetProviderInfo) -> Unit, onPickShortcut: (android.content.pm.LauncherActivityInfo) -> Unit,
) {
    val context = LocalContext.current
    class Group(val label: String, val widgets: List<AppWidgetProviderInfo>, val shortcuts: List<android.content.pm.LauncherActivityInfo>)
    val groups = remember {
        val widgets = Widgets.providers(context).filter { it.profile == Process.myUserHandle() }.groupBy { it.provider.packageName }
        val shortcuts = runCatching {
            context.getSystemService(LauncherApps::class.java).getShortcutConfigActivityList(null, Process.myUserHandle())
        }.getOrDefault(emptyList()).groupBy { it.componentName.packageName }
        (widgets.keys + shortcuts.keys).distinct().map { pkg ->
            val label = runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            Group(label, widgets[pkg].orEmpty(), shortcuts[pkg].orEmpty())
        }.sortedBy { it.label.lowercase() }
    }
    Box(Modifier.fillMaxSize().background(Color(0xF5121417)).clickable(MutableInteractionSource(), null) {}) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = sheetText, fontSize = 24.sp, modifier = Modifier.weight(1f))
                Text("Schließen", color = Color(0xFF8AB4F8), fontSize = 16.sp, modifier = Modifier.clickable(onClick = onDismiss).padding(8.dp))
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                groups.forEach { g ->
                    item(key = "h" + g.label) {
                        Text(g.label, color = sheetSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp))
                    }
                    items(g.shortcuts, key = { "s" + it.componentName.flattenToShortString() }) { info ->
                        val icon = remember(info.componentName) { runCatching { info.getIcon(0)?.toBitmap(96, 96)?.asImageBitmap() }.getOrNull() }
                        Row(
                            Modifier.fillMaxWidth().clickable { onPickShortcut(info) }.padding(horizontal = 20.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(width = 120.dp, height = 80.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x22FFFFFF)), contentAlignment = Alignment.Center) {
                                if (icon != null) Image(icon, null, Modifier.size(48.dp))
                            }
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(info.label.toString(), color = sheetText, fontSize = 16.sp)
                                Text("Verknüpfung · 1 × 1", color = sheetSecondary, fontSize = 13.sp)
                            }
                        }
                    }
                    items(g.widgets, key = { it.provider.flattenToShortString() }) { info ->
                        val preview = remember(info.provider) {
                            runCatching {
                                (info.loadPreviewImage(context, 0) ?: info.loadIcon(context, 0))?.let { d ->
                                    val w = d.intrinsicWidth.coerceIn(48, 600)
                                    val h = d.intrinsicHeight.coerceIn(48, 400)
                                    d.toBitmap(w, h).asImageBitmap()
                                }
                            }.getOrNull()
                        }
                        val span = Widgets.cellSpan(context, info, cellW, cellH)
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(info) }.padding(horizontal = 20.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(width = 120.dp, height = 80.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x22FFFFFF)), contentAlignment = Alignment.Center) {
                                if (preview != null) Image(preview, null, Modifier.fillMaxSize().padding(6.dp))
                            }
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(info.loadLabel(context.packageManager), color = sheetText, fontSize = 16.sp)
                                Text("Widget · ${span.first} × ${span.second}", color = sheetSecondary, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Banner(text: String, action: String?, onAction: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xE6202327)).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text, color = sheetText, fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (action != null) Text(action, color = Color(0xFF8AB4F8), fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onAction).padding(10.dp))
        Text("✕", color = sheetSecondary, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onDismiss).padding(10.dp))
    }
}
