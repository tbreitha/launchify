package de.koweco.launchify

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * App-Schublade: alle Apps alphabetisch mit Suche. Nach unten ziehen (Liste ganz oben) schließt sie;
 * Halten und Ziehen legt eine App auf den Startbildschirm.
 */
@Composable
fun AppDrawer(
    settings: Settings,
    drag: DragState,
    gridState: LazyGridState,
    closeScroll: NestedScrollConnection,
    query: String,
    onQuery: (String) -> Unit,
    onLaunch: (AppInfo) -> Unit,
    onMenu: (AppInfo) -> Unit,
    onDragStarted: () -> Unit,
    onDrop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val apps by Apps.apps.collectAsState()
    val iconVersion by Apps.iconVersion.collectAsState()
    val focus = LocalFocusManager.current
    // Ausgeblendete Apps nur bei der Suche zeigen (wie Nova)
    val filtered = remember(apps, query, settings.hiddenApps) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) apps.filter { it.key !in settings.hiddenApps }
        else apps.filter { it.label.lowercase().contains(q) }
            .sortedBy { if (it.label.lowercase().startsWith(q)) 0 else 1 }
    }
    val focus2 = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(settings.drawerKeyboard) {
        if (settings.drawerKeyboard) runCatching { kotlinx.coroutines.delay(250); focus2.requestFocus() }
    }
    Column(
        modifier
            .fillMaxSize()
            .background((if (settings.darkDrawer) Color(0xFF101215) else Color(0xFFF2F3F5)).copy(alpha = settings.drawerOpacity))
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        val textColor = if (settings.darkDrawer) Color.White else Color(0xFF202124)
        Row(
            Modifier
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(50))
                .background(if (settings.darkDrawer) Color(0x33FFFFFF) else Color(0x14000000))
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Search, null, tint = textColor.copy(alpha = 0.7f))
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Apps durchsuchen", color = textColor.copy(alpha = 0.6f), fontSize = 16.sp)
                BasicTextField(
                    value = query, onValueChange = onQuery, singleLine = true,
                    textStyle = TextStyle(color = textColor, fontSize = 16.sp),
                    cursorBrush = SolidColor(textColor),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = {
                        filtered.firstOrNull()?.let(onLaunch) ?: if (query.isNotBlank()) SystemActions.webSearch(context, query) else Unit
                        focus.clearFocus()
                    }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus2),
                )
            }
        }
        if (filtered.isEmpty() && query.isNotBlank()) {
            Text(
                "„$query“ im Web suchen",
                color = Color(0xFF8AB4F8), fontSize = 16.sp,
                modifier = Modifier.padding(24.dp).pointerInput(query) { detectTapGestures { SystemActions.webSearch(context, query) } },
            )
        }
        @Suppress("UNUSED_EXPRESSION") iconVersion
        LazyVerticalGrid(
            // Querformat: mehr Spalten statt weit auseinandergezogener Symbole
            columns = GridCells.Fixed(
                androidx.compose.ui.platform.LocalConfiguration.current.let { c ->
                    if (c.screenWidthDp > c.screenHeightDp) maxOf(settings.drawerColumns, c.screenWidthDp / 110) else settings.drawerColumns
                },
            ),
            state = gridState,
            contentPadding = PaddingValues(bottom = 24.dp, start = 8.dp, end = 8.dp),
            modifier = Modifier.weight(1f).nestedScroll(closeScroll),
        ) {
            items(filtered, key = { it.key + it.user.hashCode() }) { app ->
                DrawerIcon(app, settings, textColor, drag, onLaunch, onMenu, onDragStarted, onDrop)
            }
        }
    }
}

@Composable
private fun DrawerIcon(
    app: AppInfo,
    settings: Settings,
    textColor: Color,
    drag: DragState,
    onLaunch: (AppInfo) -> Unit,
    onMenu: (AppInfo) -> Unit,
    onDragStarted: () -> Unit,
    onDrop: () -> Unit,
) {
    var pos by remember { mutableStateOf(Offset.Zero) }
    val iconSize = (52 * settings.drawerIconScale).dp
    val dropNow by androidx.compose.runtime.rememberUpdatedState(onDrop)
    Column(
        Modifier
            .padding(vertical = 10.dp)
            .onGloballyPositioned { pos = it.positionInRoot() }
            .pointerInput(app.key) { detectTapGestures(onTap = { onLaunch(app) }) }
            .pointerInput(app.key, "drag") {
                // Erst beim echten Ziehen die Schublade ausblenden; nur halten + loslassen = Menü über der Schublade
                var grab = Offset.Zero
                var moved = Offset.Zero
                var started = false
                detectDragGesturesAfterLongPress(
                    onDragStart = { o -> grab = o; moved = Offset.Zero; started = false },
                    onDrag = { change, amount ->
                        change.consume()
                        moved += amount
                        if (!started && moved.getDistance() > 24f) {
                            started = true
                            drag.begin(null, app.key, pos, grab, Size(size.width.toFloat(), size.height.toFloat()))
                            drag.pointer += moved
                            onDragStarted()
                        } else if (started) drag.pointer += amount
                    },
                    onDragEnd = { if (started) dropNow() else onMenu(app) },
                    onDragCancel = { if (started) drag.end() },
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        androidx.compose.foundation.Image(Apps.icon(app), app.label, Modifier.size(iconSize))
        if (settings.drawerLabels) {
            Spacer(Modifier.height(6.dp))
            Text(
                app.label, color = textColor, fontSize = 12.sp, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}
