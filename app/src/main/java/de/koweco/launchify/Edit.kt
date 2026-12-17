package de.koweco.launchify

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** „Bearbeiten“ wie bei Nova: Name ändern und Symbol aus Symbolpaketen oder von einer anderen App wählen. */
@Composable
fun EditSheet(item: Item, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val app = item.app?.let { Apps.find(it) }
    val original = when (item.kind) {
        Kind.APP -> app?.label ?: ""
        else -> item.label
    }
    var label by remember(item.id) { mutableStateOf(item.label.ifEmpty { original }) }
    var icon by remember(item.id) { mutableStateOf(item.icon) }
    var picking by remember { mutableStateOf(false) }
    val preview: ImageBitmap? = remember(icon) {
        icon?.let { CustomIcons.load(context, it) }
            ?: when (item.kind) {
                Kind.APP -> app?.let { Apps.icon(it) }
                Kind.SHORTCUT -> if (item.app != null && item.shortcut != null) Shortcuts.icon(context, item.app, item.shortcut) else null
                else -> null
            }
    }
    if (picking) {
        IconPicker(item, onDismiss = { picking = false }) { spec -> icon = spec; picking = false }
        return
    }
    Sheet(onDismiss) {
        SheetTitle("Bearbeiten")
        Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x22FFFFFF)).clickable { picking = true },
                contentAlignment = Alignment.Center,
            ) { if (preview != null) Image(preview, null, Modifier.size(52.dp)) }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("Name", color = sheetSecondary, fontSize = 13.sp)
                BasicTextField(
                    value = label, onValueChange = { label = it }, singleLine = true,
                    textStyle = TextStyle(color = sheetText, fontSize = 18.sp),
                    cursorBrush = SolidColor(sheetText),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                )
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x44FFFFFF)))
            }
        }
        SheetRow(null, "Symbol wählen …") { picking = true }
        SheetRow(null, "Zurücksetzen (Originalname und -symbol)") { label = original; icon = null }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
            Text("Abbrechen", color = sheetSecondary, fontSize = 16.sp, modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onDismiss).padding(14.dp))
            Text("Speichern", color = Color(0xFF8AB4F8), fontSize = 16.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                    val keep = if (item.kind == Kind.APP && label == original) "" else label
                    Layout.edit(item.id, keep, icon)
                    onDismiss()
                }.padding(14.dp))
        }
    }
}

/** Auswahl eines Symbols: Vorschläge aus allen Paketen, ganzes Paket mit Suche, Symbole anderer Apps. */
@Composable
fun IconPicker(item: Item, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val packs = remember { IconPacks.installed(context) }
    var source by remember { mutableStateOf<String?>(null) } // null = Übersicht, Paketname oder "apps"
    var query by remember { mutableStateOf("") }
    val component = item.app?.let { Apps.find(it)?.component }
        ?: item.app?.let { pkg -> Apps.apps.value.firstOrNull { it.packageName == pkg }?.component }
    val suggestions = remember(component) {
        if (component == null) emptyList()
        else packs.mapNotNull { p -> IconPacks.suggestion(context, p.packageName, component)?.let { p to it } }
    }
    Box(Modifier.fillMaxSize().background(Color(0xF7121417)).clickable(MutableInteractionSource(), null) {}) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (source) { null -> "Symbol wählen"; "apps" -> "Symbol einer App"; else -> packs.firstOrNull { it.packageName == source }?.label ?: "Symbolpaket" },
                    color = sheetText, fontSize = 22.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(if (source == null) "Schließen" else "Zurück", color = Color(0xFF8AB4F8), fontSize = 16.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { if (source == null) onDismiss() else { source = null; query = "" } }.padding(10.dp))
            }
            if (source != null) {
                Row(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF)).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("Suchen", color = sheetSecondary, fontSize = 15.sp)
                        BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(color = sheetText, fontSize = 15.sp), cursorBrush = SolidColor(sheetText), modifier = Modifier.fillMaxWidth())
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            when (source) {
                null -> LazyVerticalGrid(GridCells.Fixed(4), contentPadding = PaddingValues(12.dp)) {
                    if (suggestions.isNotEmpty()) {
                        item(span = { GridItemSpan(4) }) { PickerHeader("Vorschläge") }
                        items(suggestions, key = { "s" + it.first.packageName }) { (p, name) ->
                            PickerIcon(CustomIcons.pack(p.packageName, name), p.label, onPick)
                        }
                    }
                    item(span = { GridItemSpan(4) }) { PickerHeader("Symbolpakete") }
                    if (packs.isEmpty()) item(span = { GridItemSpan(4) }) {
                        Text("Kein Symbolpaket installiert.", color = sheetSecondary, fontSize = 14.sp, modifier = Modifier.padding(8.dp))
                    }
                    items(packs, span = { GridItemSpan(4) }, key = { "p" + it.packageName }) { p ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { source = p.packageName }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Apps.apps.value.firstOrNull { it.packageName == p.packageName }?.let { Image(Apps.icon(it), null, Modifier.size(36.dp)); Spacer(Modifier.width(12.dp)) }
                            Text(p.label, color = sheetText, fontSize = 16.sp)
                        }
                    }
                    item(span = { GridItemSpan(4) }) {
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { source = "apps" }.padding(12.dp)) {
                            Text("Symbol einer anderen App …", color = sheetText, fontSize = 16.sp)
                        }
                    }
                }
                "apps" -> {
                    val apps = Apps.apps.value.filter { query.isBlank() || it.label.contains(query, ignoreCase = true) }
                    LazyVerticalGrid(GridCells.Fixed(5), contentPadding = PaddingValues(12.dp)) {
                        items(apps, key = { it.key + it.user.hashCode() }) { a -> PickerIcon(CustomIcons.app(a.key), a.label, onPick) }
                    }
                }
                else -> {
                    val pkg = source!!
                    val all by produceState(emptyList<String>(), pkg) { value = withContext(Dispatchers.IO) { IconPacks.allIcons(context, pkg) } }
                    val shown = if (query.isBlank()) all else all.filter { it.contains(query.trim().replace(' ', '_'), ignoreCase = true) }
                    if (all.isEmpty()) Text("Lade Symbole …", color = sheetSecondary, modifier = Modifier.padding(20.dp))
                    LazyVerticalGrid(GridCells.Fixed(5), contentPadding = PaddingValues(12.dp)) {
                        items(shown, key = { it }) { name -> PickerIcon(CustomIcons.pack(pkg, name), name.replace('_', ' '), onPick) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerHeader(text: String) =
    Text(text, color = sheetSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 6.dp))

/** Symbol im Raster, wird im Hintergrund geladen. */
@Composable
private fun PickerIcon(spec: String, label: String, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, spec) { value = withContext(Dispatchers.IO) { CustomIcons.load(context, spec) } }
    Column(
        Modifier.padding(4.dp).clip(RoundedCornerShape(12.dp)).clickable { onPick(spec) }.padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            bmp?.let { Image(it, null, Modifier.fillMaxSize()) }
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = sheetSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
