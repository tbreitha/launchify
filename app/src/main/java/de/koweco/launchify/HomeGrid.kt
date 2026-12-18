package de.koweco.launchify

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

val labelStyle = TextStyle(
    color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center,
    shadow = Shadow(Color(0xCC000000), Offset(0f, 1.5f), 4f),
)

private val condensed = androidx.compose.ui.text.font.FontFamily(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL))

fun labelStyleFor(s: Settings) = TextStyle(
    color = Color.White, fontSize = s.labelSize.sp, textAlign = TextAlign.Center,
    shadow = if (s.labelShadow) Shadow(Color(0xCC000000), Offset(0f, 1.5f), 4f) else null,
    fontFamily = if (s.labelFont == "condensed") condensed else null,
    fontWeight = if (s.labelFont == "medium") androidx.compose.ui.text.font.FontWeight.Medium else null,
)

/** Benachrichtigungspunkt bzw. -zahl oben rechts am Symbol. */
@Composable
fun BadgeDot(count: Int, mode: String, iconSize: Dp, modifier: Modifier = Modifier) {
    if (count <= 0 || mode == "off") return
    if (mode == "count") {
        Box(
            modifier.size(maxOf(iconSize * 0.34f, 16.dp)).clip(RoundedCornerShape(50)).background(Color(0xFFE53935)),
            contentAlignment = Alignment.Center,
        ) { Text(if (count > 99) "99+" else "$count", color = Color.White, fontSize = 10.sp, maxLines = 1) }
    } else {
        Box(modifier.size(iconSize * 0.22f).clip(RoundedCornerShape(50)).background(Color(0xFFE53935)))
    }
}

// ---------- Ordnereinträge: App oder Verknüpfung ----------

fun entryIcon(context: Context, entry: String): ImageBitmap? =
    Shortcuts.parse(entry)?.let { Shortcuts.icon(context, it.pkg, it.id) } ?: Apps.find(entry)?.let { Apps.icon(it) }

fun entryLabel(entry: String): String = Shortcuts.parse(entry)?.label ?: Apps.find(entry)?.label ?: "…"

fun launchEntry(context: Context, entry: String, bounds: android.graphics.Rect? = null) {
    val sc = Shortcuts.parse(entry)
    if (sc != null) Shortcuts.launch(context, sc.pkg, sc.id, bounds) else Apps.find(entry)?.let { Apps.launch(context, it, bounds) }
}

/** Laufendes Ziehen eines Elements (vom Startbildschirm oder neu aus der Schublade). */
class DragState {
    var item by mutableStateOf<Item?>(null)
    var newApp by mutableStateOf<String?>(null)
    var pointer by mutableStateOf(Offset.Zero)
    var grab by mutableStateOf(Offset.Zero)
    var size by mutableStateOf(Size.Zero)
    var start = Offset.Zero
    val active get() = item != null || newApp != null

    /** Vorschau beim Ziehen: Symbole weichen aus (id -> neue Stelle auf [planPage]); [hoverId] = Ordnerziel. */
    var plan by mutableStateOf<Map<Long, Pair<Int, Int>>>(emptyMap())
    var planPage by mutableIntStateOf(Int.MIN_VALUE)
    var hoverId by mutableStateOf<Long?>(null)
    /** true, solange innerhalb eines offenen Ordners gezogen wird. */
    var suspended by mutableStateOf(false)

    fun begin(item: Item?, app: String?, rootPos: Offset, local: Offset, size: Size) {
        this.item = item
        this.newApp = app
        this.grab = local
        this.size = size
        this.pointer = rootPos + local
        this.start = this.pointer
    }

    fun end() {
        item = null
        newApp = null
        plan = emptyMap()
        planPage = Int.MIN_VALUE
        hoverId = null
        suspended = false
    }
}

/** Lage der Raster (pro Seite) und des Docks in Bildschirmkoordinaten – für das Ablegen. */
class Geometry {
    val grids = HashMap<Int, Rect>()
    var dock by mutableStateOf(Rect.Zero)
    var dockPage by mutableIntStateOf(0)
    var dockVertical = false
    var iconSize by mutableStateOf(80.dp)

    /** Dock-Platz (mit Seite) und Lage innerhalb des Platzes (0..1) unter einem Punkt, sonst null. */
    fun dockSlot(p: Offset, size: Int): Pair<Int, Float>? {
        if (size <= 0 || !dock.contains(p)) return null
        val f = if (dockVertical) (p.y - dock.top) / (dock.height / size) else (p.x - dock.left) / (dock.width / size)
        return (dockPage * size + f.toInt().coerceIn(0, size - 1)) to (f - f.toInt())
    }
    var removeZone = Rect.Zero
    var uninstallZone = Rect.Zero
}

@Composable
fun AppIconView(
    icon: ImageBitmap?, label: String, iconSize: Dp, showLabel: Boolean, modifier: Modifier = Modifier,
    style: TextStyle = labelStyle, badge: Int = 0, badgeMode: String = "off",
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box {
            if (icon != null) Image(icon, label, Modifier.size(iconSize))
            else Box(Modifier.size(iconSize).clip(RoundedCornerShape(30)).background(Color(0x55FFFFFF)))
            BadgeDot(badge, badgeMode, iconSize, Modifier.align(Alignment.TopEnd))
        }
        if (showLabel) {
            Spacer(Modifier.height(4.dp))
            Text(label, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
        }
    }
}

@Composable
fun FolderIconView(
    item: Item, iconSize: Dp, showLabel: Boolean, modifier: Modifier = Modifier,
    style: TextStyle = labelStyle, badge: Int = 0, badgeMode: String = "off",
) {
    val context = LocalContext.current
    // auf App-Liste/Symbole reagieren (beim Start noch leer, nach Import neu)
    val apps by Apps.apps.collectAsState()
    val iconVersion by Apps.iconVersion.collectAsState()
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(
            Modifier.size(iconSize).clip(RoundedCornerShape(26)).background(Color(0x66FFFFFF)).padding(iconSize * 0.09f),
        ) {
            val icons = remember(item.apps, apps, iconVersion) { item.apps.asSequence().mapNotNull { entryIcon(context, it) }.take(4).toList() }
            val mini = iconSize * 0.39f
            icons.forEachIndexed { i, ic ->
                Image(
                    ic, null,
                    Modifier.size(mini).align(
                        when (i) { 0 -> Alignment.TopStart; 1 -> Alignment.TopEnd; 2 -> Alignment.BottomStart; else -> Alignment.BottomEnd },
                    ),
                )
            }
            BadgeDot(badge, badgeMode, iconSize * 0.82f, Modifier.align(Alignment.TopEnd))
        }
        if (showLabel) {
            Spacer(Modifier.height(4.dp))
            Text(item.label.ifEmpty { "Ordner" }, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Ein Element (App/Verknüpfung/Ordner) mit Tippen und Halten-und-Ziehen. */
@Composable
fun ItemView(
    item: Item,
    iconSize: Dp,
    showLabel: Boolean,
    drag: DragState,
    onTap: (Item, Rect) -> Unit,
    onDrop: () -> Unit,
    modifier: Modifier = Modifier,
    settings: Settings = Prefs.settings.value,
    onLockedLongPress: (Item) -> Unit = {},
) {
    val context = LocalContext.current
    val style = remember(settings.labelSize, settings.labelShadow, settings.labelFont) { labelStyleFor(settings) }
    val badges by Badges.counts.collectAsState()
    val badge = when (item.kind) {
        Kind.FOLDER -> item.apps.sumOf { Badges.forEntry(badges, it) }
        else -> Badges.forEntry(badges, item.app)
    }
    var pos by remember { mutableStateOf(Offset.Zero) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val dragging = drag.item?.id == item.id
    val iconVersion by Apps.iconVersion.collectAsState()
    // Gesten bleiben über Neuaufbauten bestehen -> immer den aktuellen Stand und die aktuelle Ablege-Funktion nutzen
    val cur by rememberUpdatedState(item)
    val dropNow by rememberUpdatedState(onDrop)
    val tapNow by rememberUpdatedState(onTap)
    val hovered = drag.hoverId == item.id
    val scale by animateFloatAsState(if (hovered) 1.18f else 1f, label = "hover")
    Box(
        modifier
            .alpha(if (dragging) 0.25f else 1f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (hovered) Modifier.clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.28f)) else Modifier)
            .onGloballyPositioned { pos = it.positionInRoot(); bounds = it.boundsInRoot() }
            .pointerInput(item.id, settings.desktopLock) {
                if (settings.desktopLock) detectTapGestures(onTap = { tapNow(cur, bounds) }, onLongPress = { onLockedLongPress(cur) })
                else detectTapGestures(onTap = { tapNow(cur, bounds) })
            }
            .pointerInput(item.id, "drag", settings.desktopLock) {
                if (settings.desktopLock) return@pointerInput
                detectDragGesturesAfterLongPress(
                    onDragStart = { o -> drag.begin(cur, null, pos, o, Size(size.width.toFloat(), size.height.toFloat())) },
                    onDrag = { change, amount -> change.consume(); drag.pointer += amount },
                    onDragEnd = { dropNow() },
                    onDragCancel = { dropNow() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        @Suppress("UNUSED_EXPRESSION") iconVersion
        when (item.kind) {
            Kind.APP -> {
                val app = item.app?.let { Apps.find(it) }
                val custom = item.icon?.let { spec -> remember(spec, iconVersion) { CustomIcons.load(context, spec) } }
                AppIconView(custom ?: app?.let { Apps.icon(it) }, item.label.ifEmpty { app?.label ?: "…" }, iconSize, showLabel, style = style, badge = badge, badgeMode = settings.badges)
            }
            Kind.SHORTCUT -> {
                val icon = remember(item.app, item.shortcut, item.icon, iconVersion) {
                    item.icon?.let { CustomIcons.load(context, it) }
                        ?: if (item.app != null && item.shortcut != null) Shortcuts.icon(context, item.app, item.shortcut) else null
                }
                AppIconView(icon, item.label, iconSize, showLabel, style = style)
            }
            Kind.FOLDER -> FolderIconView(item, iconSize, showLabel, style = style, badge = badge, badgeMode = settings.badges)
            Kind.WIDGET -> {}
        }
    }
}

/**
 * Langes Drücken auf einem Widget erkennen, bevor das Widget selbst die Berührung bekommt (Initial-Durchgang).
 * Danach werden die restlichen Ereignisse verbraucht – das Widget erhält ein Abbrechen und öffnet keine App.
 */
fun Modifier.widgetLongPress(key: Any, onLongPress: () -> Unit): Modifier = composed {
    val current by androidx.compose.runtime.rememberUpdatedState(onLongPress)
    pointerInput(key) { detectWidgetLongPress { current() } }
}

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.detectWidgetLongPress(onLongPress: () -> Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val c = ev.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull true
                if (!c.pressed) return@withTimeoutOrNull true
                if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull true
            }
            @Suppress("UNREACHABLE_CODE") true
        }
        if (released == null) {
            onLongPress()
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                ev.changes.forEach { it.consume() }
                if (ev.changes.none { it.pressed }) break
            }
        }
    }
}

@Composable
fun WidgetView(item: Item, widthDp: Float, heightDp: Float, onLongPress: (Item) -> Unit, modifier: Modifier = Modifier) {
    val info = remember(item.widgetId) { Widgets.info(item.widgetId) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val m = modifier.widgetLongPress(item.id) {
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        onLongPress(item)
    }
    if (info == null) {
        Box(m.clip(RoundedCornerShape(16.dp)).background(Color(0x44000000)), contentAlignment = Alignment.Center) {
            Text("Widget nicht verfügbar", style = labelStyle)
        }
        return
    }
    Box(m) {
        AndroidView(
            factory = { ctx -> Widgets.host.createView(ctx, item.widgetId, info) },
            update = { v ->
                // Füllung aus: auch den Standard-Innenabstand von Android entfernen
                if (!item.pad) v.setPadding(0, 0, 0, 0)
                Widgets.updateSize(v, widthDp, heightDp)
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Symbolgröße für eine Zelle (wie Nova: 100 % ≈ 60 % der Zellbreite). */
fun iconSizeFor(cellW: Dp, cellH: Dp, labels: Boolean, scale: Float): Dp =
    (minOf(cellW * 0.6f, (cellH - if (labels) 22.dp else 0.dp) * 0.72f) * scale).coerceAtMost(84.dp)

/** Beschriftung nur, wenn die Zelle hoch genug ist (Querformat auf dem Handy). */
fun labelsFit(cellH: Dp, settings: Settings) = settings.showLabels && cellH >= 64.dp

/** Eine Startseite: Raster (in halben Zellen) mit Apps, Ordnern, Verknüpfungen und Widgets. */
@Composable
fun HomeGridPage(
    page: Int,
    items: List<Item>,
    settings: Settings,
    drag: DragState,
    geometry: Geometry,
    onTap: (Item, Rect) -> Unit,
    onDrop: () -> Unit,
    onEmptyTap: (Int, Int) -> Unit,
    onEmptyLongPress: () -> Unit,
    onDoubleTap: () -> Unit,
    onWidgetLongPress: (Item) -> Unit,
    resizeId: Long?,
    onResizeDone: () -> Unit,
    onLockedLongPress: (Item) -> Unit = {},
    onResizeDropRoot: (Item, Offset) -> Boolean = { _, _ -> false },
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val unitH = maxHeight / (settings.rows * Layout.U)
        val unitW = maxWidth / (settings.columns * Layout.U)
        val labels = labelsFit(unitH * Layout.U, settings)
        val iconSize = iconSizeFor(unitW * Layout.U, unitH * Layout.U, labels, settings.iconScale)
        SideEffect { geometry.iconSize = iconSize / settings.iconScale.coerceAtLeast(0.1f) }
        val density = LocalDensity.current
        Box(
            Modifier.align(Alignment.Center).size(unitW * settings.columns * Layout.U, maxHeight)
                .onGloballyPositioned { geometry.grids[page] = it.boundsInRoot() },
        ) {
        Box(
            Modifier.fillMaxSize().pointerInput(settings.columns, settings.rows) {
                detectTapGestures(
                    onTap = { o ->
                        onEmptyTap(
                            (o.x / (size.width / (settings.columns * Layout.U).toFloat())).toInt(),
                            (o.y / (size.height / (settings.rows * Layout.U).toFloat())).toInt(),
                        )
                    },
                    onDoubleTap = { onDoubleTap() },
                    onLongPress = { onEmptyLongPress() },
                )
            },
        )
        val onPage = items.filter { it.page == page }
        // Widgets unten, Symbole darüber (Nova erlaubt Überlappen)
        (onPage.filter { it.kind == Kind.WIDGET } + onPage.filter { it.kind != Kind.WIDGET }).forEach { item -> key(item.id) {
            // Beim Ziehen: ausweichende Symbole an ihre Vorschau-Stelle gleiten lassen
            val p = if (drag.planPage == page) drag.plan[item.id] else null
            val px = p?.first ?: item.x
            val py = p?.second ?: item.y
            val target = with(density) { IntOffset((unitW * px).roundToPx(), (unitH * py).roundToPx()) }
            val off by animateIntOffsetAsState(target, label = "reflow")
            if (item.kind == Kind.WIDGET) {
                WidgetView(
                    item, (unitW * item.w).value, (unitH * item.h).value, onWidgetLongPress,
                    Modifier.offset { off }.size(unitW * item.w, unitH * item.h).padding(if (item.pad) 6.dp else 0.dp),
                )
            } else {
                ItemView(item, iconSize, labels, drag, onTap, onDrop, Modifier.offset { off }.size(unitW * item.w, unitH * item.h), settings, onLockedLongPress)
            }
        } }
        onPage.firstOrNull { it.id == resizeId && it.kind == Kind.WIDGET }?.let { w ->
            ResizeFrame(w, settings, unitW, unitH, onResizeDone, onResizeDropRoot)
        }
        }
    }
}

@Composable
fun Dock(
    items: List<Item>,
    settings: Settings,
    drag: DragState,
    geometry: Geometry,
    onTap: (Item, Rect) -> Unit,
    onDrop: () -> Unit,
    modifier: Modifier = Modifier,
    onLockedLongPress: (Item) -> Unit = {},
    onEmptyLongPress: (Int) -> Unit = {},
    onWidgetLongPress: (Item) -> Unit = {},
    vertical: Boolean = false,
    maxIcon: Dp = 80.dp,
) {
    if (settings.dockSize == 0) return
    val bg = if (settings.dockBackground) Modifier.clip(RoundedCornerShape(24.dp)).background(Color.Black.copy(alpha = settings.dockBgOpacity)) else Modifier
    geometry.dockVertical = vertical
    BoxWithConstraints(if (vertical) modifier.fillMaxHeight() else modifier.fillMaxWidth()) {
        val labels = settings.dockLabels && !vertical
        // Platz je Symbol: entlang des Docks aufgeteilt, aber nie breiter als nötig (Querformat/Tablet)
        val along = if (vertical) maxHeight else maxWidth
        val iconSize = minOf(along / settings.dockSize * 0.6f * settings.dockIconScale, maxIcon * settings.dockIconScale, 80.dp)
        val slot = minOf(along / settings.dockSize, iconSize / 0.55f)
        val cross = iconSize + if (labels) 26.dp else 14.dp
        val slotW = if (vertical) cross else slot
        val slotH = if (vertical) slot else cross

        @Composable
        fun Slot(x: Int) {
            val item = items.firstOrNull { it.page == Item.DOCK && (if (drag.planPage == Item.DOCK) drag.plan[it.id]?.first ?: it.x else it.x) == x }
            Box(
                Modifier.size(slotW, slotH).then(
                    if (item == null) Modifier.pointerInput(x) { detectTapGestures(onLongPress = { onEmptyLongPress(x) }) } else Modifier,
                ),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    item == null -> {}
                    item.kind == Kind.WIDGET -> WidgetView(item, slotW.value, slotH.value, onWidgetLongPress, Modifier.fillMaxSize().padding(2.dp))
                    else -> ItemView(item, iconSize, labels, drag, onTap, onDrop, Modifier.fillMaxSize(), settings, onLockedLongPress)
                }
            }
        }

        @Composable
        fun Page(p: Int) {
            if (vertical) Column { for (i in 0 until settings.dockSize) Slot(p * settings.dockSize + i) }
            else Row { for (i in 0 until settings.dockSize) Slot(p * settings.dockSize + i) }
        }
        val total = if (vertical) Modifier.size(slotW, slot * settings.dockSize) else Modifier.size(slot * settings.dockSize, slotH)
        Box(
            Modifier.align(Alignment.Center).then(bg).then(total)
                .onGloballyPositioned { geometry.dock = it.boundsInRoot() },
        ) {
            if (settings.dockPages <= 1) {
                geometry.dockPage = 0
                Page(0)
            } else {
                val state = rememberPagerState { settings.dockPages }
                LaunchedEffect(state.currentPage) { geometry.dockPage = state.currentPage }
                if (vertical) VerticalPager(state, userScrollEnabled = !drag.active, modifier = Modifier.fillMaxSize()) { p -> Page(p) }
                else HorizontalPager(state, userScrollEnabled = !drag.active, modifier = Modifier.fillMaxSize()) { p -> Page(p) }
            }
        }
    }
}

@Composable
fun PageDots(count: Int, current: Int, feedPages: Int, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until feedPages + count) {
            val sel = i == current
            Box(
                Modifier.padding(horizontal = 3.dp)
                    .size(if (sel) 8.dp else 6.dp)
                    .clip(if (i < feedPages) RoundedCornerShape(2.dp) else RoundedCornerShape(50))
                    .background(if (sel) Color.White else Color(0x88FFFFFF)),
            )
        }
    }
}

@Composable
fun DragGhost(drag: DragState) {
    if (!drag.active) return
    val context = LocalContext.current
    val density = LocalDensity.current
    val topLeft = drag.pointer - drag.grab
    val sizeDp = with(density) { androidx.compose.ui.unit.DpSize(drag.size.width.toDp(), drag.size.height.toDp()) }
    Box(
        Modifier.offset { IntOffset(topLeft.x.toInt(), topLeft.y.toInt()) }.size(sizeDp).alpha(0.9f),
        contentAlignment = Alignment.Center,
    ) {
        val iconSize = minOf(sizeDp.width, sizeDp.height) * 0.6f
        val item = drag.item
        when {
            item?.kind == Kind.FOLDER -> FolderIconView(item, iconSize, false)
            item?.kind == Kind.SHORTCUT && item.app != null && item.shortcut != null ->
                AppIconView(Shortcuts.icon(context, item.app, item.shortcut), "", iconSize, false)
            item == null && drag.newApp != null -> {
                val e = drag.newApp!!
                AppIconView(remember(e) { entryIcon(context, e) }, "", iconSize, false)
            }
            else -> {
                val app = item?.app?.let { Apps.find(it) }
                AppIconView(app?.let { Apps.icon(it) }, app?.label ?: "", iconSize, false)
            }
        }
    }
}


/**
 * Rahmen zum Größe-Ändern wie bei Nova: vier Griffpunkte an den Kanten ziehen, in der Mitte verschieben.
 * Rastet auf halbe (Feinraster) bzw. ganze Zellen ein; Tippen daneben beendet.
 */
@Composable
fun ResizeFrame(item: Item, settings: Settings, unitW: Dp, unitH: Dp, onDone: () -> Unit, onDropRoot: (Item, Offset) -> Boolean = { _, _ -> false }) {
    var frameRoot by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current
    val step = if (settings.subgrid) 1 else Layout.U
    val maxX = settings.columns * Layout.U
    val maxY = settings.rows * Layout.U
    var x by remember(item.id) { mutableIntStateOf(item.x) }
    var y by remember(item.id) { mutableIntStateOf(item.y) }
    var w by remember(item.id) { mutableIntStateOf(item.w) }
    var h by remember(item.id) { mutableIntStateOf(item.h) }
    val uw = with(density) { unitW.toPx() }
    val uh = with(density) { unitH.toPx() }
    fun snap(v: Float, unit: Float) = (Math.round(v / (unit * step)) * step)
    fun commit() = Layout.setBounds(item.id, x, y, w, h)

    // Tippen außerhalb beendet
    Box(Modifier.fillMaxSize().pointerInput(item.id) { detectTapGestures { commit(); onDone() } })

    val accent = Color(0xFF8AB4F8)
    Box(
        Modifier
            .offset { IntOffset((uw * x).toInt(), (uh * y).toInt()) }
            .size(unitW * w, unitH * h)
            .border(2.dp, accent, RoundedCornerShape(12.dp))
            .background(Color(0x228AB4F8), RoundedCornerShape(12.dp))
            .onGloballyPositioned { frameRoot = it.positionInRoot() }
            .pointerInput(item.id, "move") {
                var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
                var finger = Offset.Zero
                detectDragGestures(
                    onDragStart = { o -> sx = 0f; sy = 0f; ox = x; oy = y; finger = frameRoot + o },
                    onDrag = { c, d ->
                        c.consume(); sx += d.x; sy += d.y; finger += d
                        x = (ox + snap(sx, uw)).coerceIn(0, maxX - w)
                        y = (oy + snap(sy, uh)).coerceIn(0, maxY - h)
                    },
                    // kleine Widgets lassen sich ins Dock ziehen
                    onDragEnd = { if (!onDropRoot(item.copy(w = w, h = h), finger)) commit() },
                )
            },
    ) {
        @Composable
        fun Handle(align: Alignment, onDrag: (Float, Float) -> Unit) {
            Box(
                Modifier.align(align).size(36.dp).pointerInput(item.id, align) {
                    var acc = Offset.Zero
                    detectDragGestures(
                        onDragStart = { acc = Offset.Zero },
                        onDrag = { c, d -> c.consume(); acc += d; onDrag(acc.x, acc.y) },
                        onDragEnd = { commit() },
                    )
                },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(16.dp).clip(RoundedCornerShape(50)).background(Color.White).border(3.dp, accent, RoundedCornerShape(50)))
            }
        }
        val start = remember(item.id) { mutableListOf(0, 0, 0, 0) }
        fun remember4() { start[0] = x; start[1] = y; start[2] = w; start[3] = h }
        Handle(Alignment.CenterStart) { dx, _ ->
            if (dx == 0f) return@Handle
            if (start[2] == 0) remember4()
            val nx = (start[0] + snap(dx, uw)).coerceIn(0, start[0] + start[2] - 1)
            w = start[2] + (start[0] - nx); x = nx
        }
        Handle(Alignment.CenterEnd) { dx, _ ->
            if (start[2] == 0) remember4()
            w = (start[2] + snap(dx, uw)).coerceIn(1, maxX - x)
        }
        Handle(Alignment.TopCenter) { _, dy ->
            if (start[3] == 0) remember4()
            val ny = (start[1] + snap(dy, uh)).coerceIn(0, start[1] + start[3] - 1)
            h = start[3] + (start[1] - ny); y = ny
        }
        Handle(Alignment.BottomCenter) { _, dy ->
            if (start[3] == 0) remember4()
            h = (start[3] + snap(dy, uh)).coerceIn(1, maxY - y)
        }
        // nach jedem Ziehen eines Griffs neu verankern
        LaunchedEffect(x, y, w, h) { }
        androidx.compose.runtime.DisposableEffect(item.x, item.y, item.w, item.h) {
            start[0] = 0; start[1] = 0; start[2] = 0; start[3] = 0
            onDispose { }
        }
    }
}
