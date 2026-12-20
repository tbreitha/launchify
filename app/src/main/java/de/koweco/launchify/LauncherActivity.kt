package de.koweco.launchify

import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.Color as AColor
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

class LauncherActivity : ComponentActivity() {
    /** Home-Taste gedrückt, während der Launcher schon vorne ist. */
    private val homePressed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Launcher im Vordergrund (sonst HA-Seite pausieren). */
    private val resumedState = kotlinx.coroutines.flow.MutableStateFlow(false)
    private var pendingWidget: Int = -1
    private var pendingPage = 0
    private var pendingCellW = 80f
    private var pendingCellH = 100f

    private val swipe by lazy { VerticalSwipe(this) }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean = swipe.dispatch(ev) { super.dispatchTouchEvent(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        Layout.init(this)
        Apps.init(this)
        Widgets.init(this)
        News.init(this)
        setContent { LauncherRoot() }
        Updater.autoCheck(this)
    }

    override fun onStart() {
        super.onStart()
        runCatching { Widgets.host.startListening() }
    }

    override fun onStop() {
        super.onStop()
        runCatching { Widgets.host.stopListening() }
    }

    override fun onDestroy() {
        Ha.release()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) homePressed.tryEmit(Unit)
    }

    // ---------- Widgets hinzufügen ----------

    /** Widget aus dem Nova-Import, das gerade angelegt wird (genaue Position). */
    private var importing: NovaImport.PendingWidget? = null
    /** Ziel-Platz im Dock für das nächste Widget bzw. die nächste Verknüpfung (null = Startseite). */
    private var pendingDockSlot: Int? = null

    /** Verknüpfungs-Widget (z. B. Direktwahl aus Kontakte): Einstellungsseite der App öffnen, Ergebnis anheften. */
    fun pickShortcutConfig(info: android.content.pm.LauncherActivityInfo, page: Int, dockSlot: Int?) {
        pendingPage = page
        pendingDockSlot = dockSlot
        val la = getSystemService(android.content.pm.LauncherApps::class.java)
        runCatching {
            val sender = la.getShortcutConfigActivityIntent(info) ?: error("keine Einstellungsseite")
            @Suppress("DEPRECATION") startIntentSenderForResult(sender, REQ_SHORTCUT, null, 0, 0, 0)
        }.onFailure { Toast.makeText(this, "Verknüpfung nicht möglich: ${it.message}", Toast.LENGTH_LONG).show() }
    }

    private fun acceptPinned(data: Intent?) {
        val la = getSystemService(android.content.pm.LauncherApps::class.java)
        val req = data?.let { runCatching { la.getPinItemRequest(it) }.getOrNull() } ?: return
        if (req.requestType != android.content.pm.LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT || !req.isValid) return
        val si = req.shortcutInfo ?: return
        if (!runCatching { req.accept() }.getOrDefault(false)) return
        Layout.addShortcut(si.`package`, si.id, (si.shortLabel ?: si.longLabel ?: "").toString(), pendingPage, pendingDockSlot)
        pendingDockSlot = null
    }

    fun pickWidget(info: AppWidgetProviderInfo, page: Int, cellW: Float, cellH: Float, dockSlot: Int? = null) {
        importing = null
        pendingDockSlot = dockSlot
        pendingPage = page
        pendingCellW = cellW
        pendingCellH = cellH
        bind(info.provider, info.profile)
    }

    private fun bind(provider: android.content.ComponentName, profile: android.os.UserHandle) {
        val id = Widgets.host.allocateAppWidgetId()
        pendingWidget = id
        if (Widgets.manager.bindAppWidgetIdIfAllowed(id, profile, provider, null)) {
            configureOrPlace(id)
        } else {
            val i = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, profile)
            @Suppress("DEPRECATION") startActivityForResult(i, REQ_BIND)
        }
    }

    /** Nach dem Nova-Import: gemerkte Widgets eins nach dem anderen anlegen. */
    fun processWidgetQueue() {
        if (pendingWidget >= 0) return
        while (true) {
            val next = NovaImport.nextPending() ?: return
            val installed = Widgets.manager.installedProviders.any { it.provider == next.provider }
            if (!installed) {
                NovaImport.dropPending()
                Toast.makeText(this, "Widget nicht mehr installiert: ${next.provider.packageName}", Toast.LENGTH_SHORT).show()
                continue
            }
            importing = next
            pendingPage = next.page
            bind(next.provider, android.os.Process.myUserHandle())
            return
        }
    }

    private fun configureOrPlace(id: Int) {
        val info = Widgets.info(id) ?: return cancelWidget()
        if (info.configure != null && (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) == 0) {
            runCatching { Widgets.host.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIGURE, null) }
                .onFailure { place(id) }
        } else {
            place(id)
        }
    }

    fun reconfigureWidget(id: Int) {
        runCatching { Widgets.host.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_RECONFIGURE, null) }
    }

    private fun place(id: Int) {
        val info = Widgets.info(id) ?: return cancelWidget()
        val imp = importing
        if (imp != null) {
            Layout.addWidgetAt(id, imp.page, imp.x, imp.y, imp.w, imp.h, imp.pad)
            NovaImport.dropPending()
            importing = null
            pendingWidget = -1
            window.decorView.post { processWidgetQueue() }
            return
        }
        val (cw, ch) = Widgets.cellSpan(this, info, pendingCellW, pendingCellH)
        val slot = pendingDockSlot
        pendingDockSlot = null
        if (slot != null) {
            if (cw <= 1 && ch <= 1 && Layout.addWidgetToDock(id, slot)) { pendingWidget = -1; return }
            Toast.makeText(this, "Ins Dock passen nur Widgets mit 1 × 1 – kommt auf die Startseite", Toast.LENGTH_LONG).show()
        }
        if (!Layout.addWidget(id, pendingPage, cw * Layout.U, ch * Layout.U)) {
            Toast.makeText(this, "Kein Platz für das Widget ($cw × $ch) – Startseite hinzufügen oder Platz schaffen", Toast.LENGTH_LONG).show()
            Widgets.delete(id)
        }
        pendingWidget = -1
    }

    private fun cancelWidget() {
        if (pendingWidget >= 0) Widgets.delete(pendingWidget)
        pendingWidget = -1
        if (importing != null) {
            // abgelehnt/abgebrochen: dieses Widget überspringen, mit dem nächsten weiter
            importing = null
            NovaImport.dropPending()
            window.decorView.post { processWidgetQueue() }
        }
    }

    override fun onPause() {
        resumedState.value = false
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        resumedState.value = true
        if (Apps.apps.value.isNotEmpty()) {
            Shortcuts.pinAll(this)
            processWidgetQueue()
        }
    }

    @Deprecated("Activity-API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_BIND -> if (resultCode == RESULT_OK && pendingWidget >= 0) configureOrPlace(pendingWidget) else cancelWidget()
            REQ_CONFIGURE -> if (resultCode == RESULT_OK && pendingWidget >= 0) place(pendingWidget) else cancelWidget()
            REQ_SHORTCUT -> if (resultCode == RESULT_OK) acceptPinned(data) else pendingDockSlot = null
        }
    }

    fun openSettings() = startActivity(Intent(this, SettingsActivity::class.java))

    // ---------- Oberfläche ----------

    @Composable
    private fun LauncherRoot() {
        val settings by Prefs.settings.collectAsState()
        val items by Layout.items.collectAsState()
        val apps by Apps.apps.collectAsState()
        val systemDark = isSystemInDarkTheme()
        val dark = when (settings.theme) { "light" -> false; "dark" -> true; else -> systemDark }
        val scope = rememberCoroutineScope()
        val density = LocalDensity.current

        // Seiten links vom Startbildschirm; weiter links = weiter weg vom Startbildschirm
        val left = if (settings.haFirst) listOfNotNull("news".takeIf { settings.newsPage }, "ha".takeIf { settings.haPage })
        else listOfNotNull("ha".takeIf { settings.haPage }, "news".takeIf { settings.newsPage })
        val homeStart = left.size
        val pageCount = left.size + settings.homePages
        val pager = rememberPagerState(initialPage = homeStart) { pageCount }

        val drag = remember { DragState() }
        val geometry = remember { Geometry() }
        var drawer by remember { mutableStateOf(false) }
        val drawerPos = remember { Animatable(0f) } // 0 = zu, 1 = offen
        var query by remember { mutableStateOf("") }
        var menuItem by remember { mutableStateOf<Item?>(null) }
        var menuApp by remember { mutableStateOf<AppInfo?>(null) }
        var folder by remember { mutableStateOf<Item?>(null) }
        var homeMenu by remember { mutableStateOf(false) }
        var picker by remember { mutableStateOf(false) }
        var pickerDock by remember { mutableStateOf<Int?>(null) }
        var widgetMenu by remember { mutableStateOf<Item?>(null) }
        var resize by remember { mutableStateOf<Item?>(null) }
        var editItem by remember { mutableStateOf<Item?>(null) }
        var moveWidget by remember { mutableStateOf<Item?>(null) }
        var hideDrawerForDrag by remember { mutableStateOf(false) }
        // Schublade nur während eines laufenden Ziehens ausblenden – sonst läge sie unsichtbar über allem
        // (z. B. langes Drücken -> Menü -> Deinstallieren) und finge jede Berührung ab
        LaunchedEffect(drag.active) { if (!drag.active) hideDrawerForDrag = false }
        var defaultBanner by remember { mutableStateOf(!SystemActions.isDefaultLauncher(this) && Prefs.string("banner_default") == null) }
        var screenH by remember { mutableIntStateOf(1) }
        var bottomBarH by remember { mutableIntStateOf(0) }
        var sideDockW by remember { mutableIntStateOf(0) }
        val gridState = rememberLazyGridState()
        val currentHome = (pager.currentPage - homeStart).coerceIn(0, settings.homePages - 1)

        fun closeDrawer() { scope.launch { drawerPos.animateTo(0f, spring(stiffness = 600f)); drawer = false; query = "" } }
        fun openDrawer() { drawer = true; scope.launch { drawerPos.animateTo(1f, spring(stiffness = 600f)) } }

        fun runAction(action: String) {
            when (action) {
                "none" -> {}
                "drawer" -> openDrawer()
                "news" -> left.indexOf("news").takeIf { it >= 0 }?.let { scope.launch { pager.animateScrollToPage(it) } }
                "ha" -> left.indexOf("ha").takeIf { it >= 0 }?.let { scope.launch { pager.animateScrollToPage(it) } }
                "home" -> scope.launch { pager.animateScrollToPage(homeStart) }
                else -> Actions.runSystem(this@LauncherActivity, action)
            }
        }

        // Erster Start, Apps geladen: Startbildschirm füllen; verwaiste Einträge aufräumen
        LaunchedEffect(apps) {
            if (apps.isNotEmpty()) {
                SystemActions.fillDefaults(this@LauncherActivity)
                Layout.prune(apps.map { it.key }.toSet(), apps.map { it.packageName }.toSet())
                Shortcuts.pinAll(this@LauncherActivity)
                processWidgetQueue()
                // Neu installierte Apps auf den Startbildschirm (falls eingeschaltet und noch nirgends vorhanden)
                val fresh = Apps.takeNewApps()
                if (settings.addNewApps) fresh.forEach { a ->
                    val present = Layout.items.value.any { it.app == a.key || a.key in it.apps }
                    if (!present) Layout.addApp(a.key, currentHome)
                }
            }
        }
        LaunchedEffect(settings.columns, settings.rows, settings.homePages, settings.dockSize, settings.dockPages) { Layout.fitToGrid() }
        LaunchedEffect(pageCount) { if (pager.currentPage >= pageCount) pager.scrollToPage(homeStart) }

        // Home-Taste: alles schließen bzw. zur ersten Startseite
        LaunchedEffect(Unit) {
            homePressed.collect {
                val overlay = menuItem != null || menuApp != null || folder != null || homeMenu || picker || widgetMenu != null || resize != null || moveWidget != null
                menuItem = null; menuApp = null; folder = null; homeMenu = false; picker = false; widgetMenu = null; resize = null; moveWidget = null
                if (drawer) closeDrawer()
                else if (!overlay && pager.currentPage != homeStart) pager.animateScrollToPage(homeStart)
                else if (!overlay && pager.currentPage == homeStart) runAction(settings.gestureHome)
            }
        }
        // Hintergrundbild mitscrollen (wie bei jedem Launcher)
        LaunchedEffect(pageCount) {
            val wm = WallpaperManager.getInstance(this@LauncherActivity)
            snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }.collect { pos ->
                val token = window.decorView.windowToken ?: return@collect
                val steps = (pageCount - 1).coerceAtLeast(1)
                runCatching {
                    wm.setWallpaperOffsetSteps(1f / steps, 1f)
                    val x = if (Prefs.settings.value.wallpaperScroll) (pos / steps).coerceIn(0f, 1f) else 0.5f
                    wm.setWallpaperOffsets(token, x, 0.5f)
                }
            }
        }
        LaunchedEffect(settings.hideStatusBar) {
            val c = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (settings.hideStatusBar) c.hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
            else c.show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        }
        LaunchedEffect(settings.lockPortrait) {
            requestedOrientation = if (settings.lockPortrait) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        // HA-Seite nur aktiv, wenn sie sichtbar ist bzw. gerade angesteuert wird und der Launcher vorne ist
        val resumedNow by resumedState.collectAsState()
        LaunchedEffect(left, resumedNow) {
            val haIndex = left.indexOf("ha")
            snapshotFlow {
                haIndex >= 0 && resumedNow && (pager.currentPage == haIndex || pager.targetPage == haIndex ||
                    (pager.isScrollInProgress && abs(pager.currentPage - haIndex) <= 1))
            }.collect { Ha.setActive(it) }
        }
        // Widgets: langes Drücken -> Menü
        DisposableEffect(Unit) {
            Ha.onEdgeSwipe = { dir -> scope.launch { pager.animateScrollToPage((pager.currentPage + dir).coerceIn(0, pageCount - 1)) } }
            onDispose { Ha.onEdgeSwipe = null }
        }
        // Beim Ziehen an den Rand: zur Nachbarseite blättern
        LaunchedEffect(drag.active) {
            val edge = with(density) { 24.dp.toPx() }
            val width = resources.displayMetrics.widthPixels
            while (drag.active) {
                delay(450)
                val x = drag.pointer.x
                val p = pager.currentPage
                if (x < edge && p > homeStart) pager.animateScrollToPage(p - 1)
                else if (x > width - edge && p < pageCount - 1) pager.animateScrollToPage(p + 1)
            }
        }

        /** Ziel unter dem gezogenen Symbol: Seite/Stelle (halbe Zellen bzw. Dock-Platz) und ggf. Ordnerziel. */
        class Target(val page: Int, val x: Int, val y: Int, val folder: Item?)

        fun dropTarget(): Target? {
            val st = Prefs.settings.value
            val item = drag.item
            val u = Layout.U
            val center = drag.pointer - drag.grab + Offset(drag.size.width / 2, drag.size.height / 2)
            val all = Layout.items.value
            // Ordner werden nie in andere gelegt (wie Nova) – ein gezogener Ordner macht nur Platz
            fun folderOk(o: Item?) = o?.takeIf { it.kind != Kind.WIDGET && it.id != item?.id && item?.kind != Kind.WIDGET && item?.kind != Kind.FOLDER }
            val ds = geometry.dockSlot(center, st.dockSize)
            if (ds != null) {
                val (slot, frac) = ds
                val occ = folderOk(all.firstOrNull { it.page == Item.DOCK && it.x == slot })
                return Target(Item.DOCK, slot, 0, occ?.takeIf { frac in 0.22f..0.78f })
            }
            val page = (pager.currentPage - homeStart).coerceIn(0, st.homePages - 1)
            val g = geometry.grids[page] ?: return null
            if (!g.contains(center)) return null
            val uw = g.width / (st.columns * u)
            val uh = g.height / (st.rows * u)
            val w = if (item != null && item.page != Item.DOCK) item.w else u
            val h = if (item != null && item.page != Item.DOCK) item.h else u
            val step = if (st.subgrid) 1 else u
            val tx = (Math.round((center.x - g.left - w * uw / 2) / (uw * step)) * step).coerceIn(0, st.columns * u - w)
            val ty = (Math.round((center.y - g.top - h * uh / 2) / (uh * step)) * step).coerceIn(0, st.rows * u - h)
            // Ordner bilden/hinein nur, wenn die Mitte des Symbols über der Mitte des Ziels liegt
            val fx = (center.x - g.left) / uw
            val fy = (center.y - g.top) / uh
            val under = all.lastOrNull { it.page == page && it.kind != Kind.WIDGET && it.id != item?.id && it.covers(fx.toInt(), fy.toInt()) }
            val inner = folderOk(under)?.takeIf { abs(fx - (it.x + it.w / 2f)) < it.w * 0.25f && abs(fy - (it.y + it.h / 2f)) < it.h * 0.25f }
            // Über einem gleich großen Symbol: genau auf dessen Platz einrasten (nicht halb versetzt), damit es ausweicht
            if (under != null && under.w == w && under.h == h) return Target(page, under.x, under.y, inner)
            return Target(page, tx, ty, inner)
        }

        // Vorschau beim Ziehen: Ordnerziel hervorheben, nach kurzem Verweilen weichen Symbole aus (wie Nova)
        LaunchedEffect(drag.active) {
            var last: Triple<Int, Int, Int>? = null
            var since = 0L
            while (drag.active) {
                if (drag.suspended) {
                    // Ziehen innerhalb eines offenen Ordners: Startseite unberührt lassen
                    drag.hoverId = null; drag.plan = emptyMap(); drag.planPage = Int.MIN_VALUE; last = null
                    delay(60); continue
                }
                val t = dropTarget()
                drag.hoverId = t?.folder?.id
                val key = if (t == null || t.folder != null) null else Triple(t.page, t.x, t.y)
                val now = System.currentTimeMillis()
                if (key != last) {
                    // Stelle gewechselt -> alte Vorschau verwerfen
                    last = key; since = now
                    drag.plan = emptyMap(); drag.planPage = Int.MIN_VALUE
                } else if (t != null && key != null && drag.planPage == Int.MIN_VALUE && now - since > 220) {
                    val di = drag.item
                    val u = Layout.U
                    val (w, h) = if (di == null || di.page == Item.DOCK || t.page == Item.DOCK) u to u else di.w to di.h
                    drag.plan = Layout.plan(di?.id, t.page, t.x, t.y, w, h) ?: emptyMap()
                    drag.planPage = t.page
                }
                delay(60)
            }
        }

        // Senkrechtes Wischen auf den Startseiten (Erkennung in dispatchTouchEvent, siehe VerticalSwipe)
        DisposableEffect(Unit) {
            var toDrawer = false
            var startPos = 0f
            swipe.handler = object : VerticalSwipe.Handler {
                override fun enabled() = pager.currentPage >= homeStart && !pager.isScrollInProgress && !drawer &&
                    drawerPos.value == 0f && !drag.active && menuItem == null && menuApp == null && folder == null &&
                    !homeMenu && !picker && widgetMenu == null && resize == null && editItem == null && moveWidget == null

                override fun start(up: Boolean) {
                    toDrawer = up && settings.gestureSwipeUp == "drawer"
                    startPos = drawerPos.value
                    if (toDrawer) drawer = true
                }

                override fun move(total: Float) {
                    if (toDrawer) scope.launch { drawerPos.snapTo((startPos - total / screenH).coerceIn(0f, 1f)) }
                }

                override fun end(total: Float, velocity: Float) {
                    val limit = 60 * density.density
                    val fast = 900 * density.density / 2.6f
                    if (toDrawer) {
                        // Schwung nach oben oder ein Viertel der Strecke öffnet; Schwung nach unten schließt
                        if (velocity < -fast || (drawerPos.value > 0.25f && velocity < fast)) openDrawer() else closeDrawer()
                    } else if (total > 0 && (total > limit || velocity > fast)) runAction(settings.gestureSwipeDown)
                    else if (total < 0 && (total < -limit || velocity < -fast)) runAction(settings.gestureSwipeUp)
                }
            }
            onDispose { swipe.handler = null }
        }

        fun drop() {
            // Zweiter Aufruf (z. B. Abbruch der Geste, wenn das Symbol schon ins Dock gewandert ist): nichts mehr zu tun
            if (!drag.active) return
            val item = drag.item
            val newApp = drag.newApp
            val moved = (drag.pointer - drag.start).getDistance() > with(density) { 12.dp.toPx() }
            val finger = drag.pointer
            val t = if (moved || newApp != null) dropTarget() else null
            drag.end()
            hideDrawerForDrag = false
            if (item != null && !moved) {
                when (item.kind) {
                    Kind.FOLDER -> folder = item
                    Kind.SHORTCUT -> menuItem = item
                    else -> { menuItem = item; menuApp = item.app?.let { Apps.find(it) } }
                }
                return
            }
            if (item != null && (geometry.removeZone.contains(finger) || geometry.uninstallZone.contains(finger))) {
                if (geometry.uninstallZone.contains(finger) && item.kind == Kind.APP) item.app?.let { Apps.find(it) }?.let { Apps.uninstall(this, it) }
                else Layout.remove(item.id)
                return
            }
            t ?: return
            val ok = when {
                t.folder != null && item != null -> Layout.dropOnto(item.id, t.folder.id)
                t.folder != null && newApp != null -> Layout.dropAppOnto(newApp, t.folder.id)
                else -> Layout.place(item?.id, newApp, t.page, t.x, t.y)
            }
            if (!ok) {
                if (newApp != null) Layout.addEntry(newApp, t.page.coerceAtLeast(0))
                else Toast.makeText(this, "Dort ist kein Platz", Toast.LENGTH_SHORT).show()
            }
        }

        val onTap: (Item, Rect) -> Unit = { item, bounds ->
            when (item.kind) {
                Kind.APP -> item.app?.let { Apps.find(it) }?.let {
                    Apps.launch(this, it, android.graphics.Rect(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt()))
                }
                Kind.SHORTCUT -> if (item.app != null && item.shortcut != null) Shortcuts.launch(
                    this, item.app, item.shortcut,
                    android.graphics.Rect(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt()),
                )
                Kind.FOLDER -> folder = item
                Kind.WIDGET -> {}
            }
        }

        // Schublade: Liste ganz oben + nach unten ziehen = schließen
        val closeScroll = remember {
            object : NestedScrollConnection {
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (available.y > 0 && source == NestedScrollSource.UserInput) {
                        scope.launch { drawerPos.snapTo((drawerPos.value - available.y / screenH).coerceIn(0f, 1f)) }
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y < 0 && drawerPos.value < 1f && source == NestedScrollSource.UserInput) {
                        scope.launch { drawerPos.snapTo((drawerPos.value - available.y / screenH).coerceIn(0f, 1f)) }
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (drawerPos.value < 1f) {
                        if (drawerPos.value < 0.75f || available.y > 1500f) closeDrawer() else drawerPos.animateTo(1f)
                        return available
                    }
                    return Velocity.Zero
                }
            }
        }

        BackHandler(enabled = true) {
            when {
                editItem != null -> editItem = null
                resize != null -> resize = null
                widgetMenu != null -> widgetMenu = null
                moveWidget != null -> moveWidget = null
                menuItem != null || menuApp != null -> { menuItem = null; menuApp = null }
                folder != null -> folder = null
                picker -> picker = false
                homeMenu -> homeMenu = false
                drawer -> closeDrawer()
                left.getOrNull(pager.currentPage) == "ha" && Ha.back() -> {}
                pager.currentPage != homeStart -> scope.launch { pager.animateScrollToPage(homeStart) }
            }
        }

        BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { screenH = it.size.height.coerceAtLeast(1) }) {
            // Querformat: auf dem Handy (wenig Höhe) Dock als Spalte rechts, keine Suchleiste; auf dem Tablet Dock unten, alles mittig begrenzt
            val landscape = maxWidth > maxHeight
            val sideDock = landscape && maxHeight < 600.dp && settings.dockSize > 0
            val showSearch = settings.searchBarPos == "bottom" && !(landscape && maxHeight < 600.dp)
            val showTopSearch = settings.searchBarPos == "top" && !(landscape && maxHeight < 600.dp)
            if (!sideDock && sideDockW != 0) sideDockW = 0
            // ---------- Seiten ----------
            HorizontalPager(
                state = pager,
                beyondViewportPageCount = pageCount,
                // Auf der HA-Seite gehört jede Berührung der Webseite (schräge Daumenwische würden sonst blättern);
                // Seitenwechsel dort per Wisch vom Bildschirmrand (EdgeSwipeWebView)
                userScrollEnabled = !drag.active && moveWidget == null && resize == null &&
                    !(left.getOrNull(pager.currentPage) == "ha" && Ha.url() != null && !pager.isScrollInProgress),
                modifier = Modifier.fillMaxSize(),
                key = { i -> left.getOrNull(i) ?: "home${i - homeStart}" },
            ) { i ->
                when (left.getOrNull(i)) {
                    "news" -> NewsPage(dark, visible = pager.currentPage == i, onSettings = ::openSettings)
                    "ha" -> HaPage(dark, onSettings = ::openSettings)
                    else -> {
                        val page = i - homeStart
                        Column(
                            Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .padding(
                                    top = settings.verticalPadding.dp,
                                    bottom = with(density) { bottomBarH.toDp() } + settings.verticalPadding.dp,
                                    end = with(density) { sideDockW.toDp() },
                                ),
                        ) {
                            if (page == 0 && defaultBanner) {
                                Banner(
                                    "Launchify als Standard-Startbildschirm festlegen?", "Festlegen",
                                    onAction = { SystemActions.requestDefaultLauncher(this@LauncherActivity); defaultBanner = false },
                                    onDismiss = { defaultBanner = false; Prefs.putString("banner_default", "1") },
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                            if (showTopSearch) SearchPill(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp, bottom = 4.dp))
                            HomeGridPage(
                                page = page, items = items, settings = settings, drag = drag, geometry = geometry,
                                onTap = onTap, onDrop = ::drop,
                                onEmptyTap = { x, y ->
                                    moveWidget?.let { w ->
                                        if (Layout.move(w.id, page, x, y)) moveWidget = null
                                        else Toast.makeText(this@LauncherActivity, "Dort ist kein Platz für ${w.w} × ${w.h}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onEmptyLongPress = { homeMenu = true },
                                onDoubleTap = { runAction(settings.gestureDoubleTap) },
                                onLockedLongPress = { it2 -> menuItem = it2; menuApp = it2.app?.let { k -> Apps.find(k) } },
                                onWidgetLongPress = { w -> widgetMenu = Layout.items.value.firstOrNull { it.id == w.id } ?: w },
                                resizeId = resize?.id,
                                onResizeDone = { resize = null },
                                onResizeDropRoot = { w, root ->
                                    val slot = geometry.dockSlot(root, settings.dockSize)?.first
                                    if (slot != null && w.w <= Layout.U && w.h <= Layout.U) {
                                        if (Layout.move(w.id, Item.DOCK, slot, 0)) { resize = null; true } else false
                                    } else false
                                },
                                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = settings.sidePadding.dp),
                            )
                        }
                    }
                }
            }

            // ---------- unten: Punkte, Suche, Dock (nur auf Startseiten) ----------
            val onHome = pager.currentPage >= homeStart || (pager.currentPage == homeStart - 1 && pager.currentPageOffsetFraction > 0.5f)
            val bottomAlpha = if (pager.currentPage >= homeStart) 1f else (pager.currentPageOffsetFraction * 2 - 1).coerceIn(0f, 1f)
            if (onHome) {
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().alpha(bottomAlpha)
                        .onGloballyPositioned { bottomBarH = (screenH - it.boundsInRoot().top).toInt().coerceAtLeast(0) }
                        .navigationBarsPadding().padding(bottom = 4.dp),
                ) {
                    if (settings.pageIndicator) PageDots(settings.homePages, pager.currentPage, homeStart, Modifier.fillMaxWidth().padding(bottom = if (sideDock) 2.dp else 8.dp))
                    if (showSearch) {
                        SearchPill(Modifier.align(Alignment.CenterHorizontally))
                        Spacer(Modifier.height(10.dp))
                    }
                    if (!sideDock) Dock(
                        items, settings, drag, geometry, onTap, ::drop, Modifier.padding(horizontal = 8.dp),
                        onLockedLongPress = { it2 -> menuItem = it2; menuApp = it2.app?.let { k -> Apps.find(k) } },
                        onEmptyLongPress = { slot -> if (!settings.desktopLock) { pickerDock = slot; picker = true } },
                        onWidgetLongPress = { w -> widgetMenu = Layout.items.value.firstOrNull { it.id == w.id } ?: w },
                        maxIcon = geometry.iconSize,
                    )
                }
                if (sideDock) Dock(
                    items, settings, drag, geometry, onTap, ::drop,
                    Modifier.align(Alignment.CenterEnd).alpha(bottomAlpha)
                        .onGloballyPositioned { sideDockW = it.size.width }
                        .statusBarsPadding().navigationBarsPadding()
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    onLockedLongPress = { it2 -> menuItem = it2; menuApp = it2.app?.let { k -> Apps.find(k) } },
                    onEmptyLongPress = { slot -> if (!settings.desktopLock) { pickerDock = slot; picker = true } },
                    onWidgetLongPress = { w -> widgetMenu = Layout.items.value.firstOrNull { it.id == w.id } ?: w },
                    vertical = true,
                    maxIcon = geometry.iconSize,
                )
            }

            // ---------- Schublade ----------
            if (drawer || drawerPos.value > 0f) {
                val offsetPx = ((1f - drawerPos.value) * screenH).toInt()
                AppDrawer(
                    settings = settings, drag = drag, gridState = gridState, closeScroll = closeScroll,
                    query = query, onQuery = { query = it },
                    onLaunch = { a -> Apps.launch(this@LauncherActivity, a); scope.launch { delay(300); drawerPos.snapTo(0f); drawer = false; query = "" } },
                    onMenu = { a -> menuApp = a; menuItem = null },
                    onDragStarted = { hideDrawerForDrag = true },
                    onDrop = { drop(); scope.launch { drawerPos.snapTo(0f); drawer = false; query = "" } },
                    modifier = Modifier.offset { IntOffset(0, offsetPx) }.alpha(if (hideDrawerForDrag) 0f else drawerPos.value.coerceIn(0.3f, 1f)),
                )
            }

            // ---------- Ziehen: Ablagezonen oben ----------
            if (drag.active && drag.item != null) {
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(8.dp).height(56.dp),
                ) {
                    Box(
                        Modifier.weight(1f).fillMaxWidth().height(56.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xCC202327))
                            .onGloballyPositioned { geometry.removeZone = it.boundsInRoot().copy(top = 0f) },
                        contentAlignment = Alignment.Center,
                    ) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.Delete, null, tint = Color.White); Spacer(Modifier.width(8.dp)); Text("Entfernen", color = Color.White) } }
                    if (drag.item?.kind == Kind.APP) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.weight(1f).fillMaxWidth().height(56.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xCC5F2120))
                                .onGloballyPositioned { geometry.uninstallZone = it.boundsInRoot().copy(top = 0f) },
                            contentAlignment = Alignment.Center,
                        ) { Text("Deinstallieren", color = Color.White) }
                    } else geometry.uninstallZone = Rect.Zero
                }
            } else {
                geometry.removeZone = Rect.Zero
                geometry.uninstallZone = Rect.Zero
            }

            if (moveWidget != null) {
                Banner("Tippe auf den neuen Platz (obere linke Ecke des Widgets)", "Abbrechen", { moveWidget = null }, { moveWidget = null },
                    Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp))
            }

            // ---------- Menüs ----------
            val ma = menuApp
            if (ma != null) {
                AppMenu(
                    app = ma, item = menuItem,
                    onDismiss = { menuApp = null; menuItem = null },
                    onAddHome = if (menuItem == null) ({ Layout.addApp(ma.key, currentHome) }) else null,
                    onRemove = menuItem?.let { it2 -> { Layout.remove(it2.id) } },
                    onEdit = menuItem?.let { it2 -> { editItem = it2 } },
                    onAddShortcut = if (settings.desktopLock) null else ({ si ->
                        val label = (si.shortLabel ?: si.longLabel ?: "").toString()
                        if (Layout.addShortcut(si.`package`, si.id, label, currentHome)) {
                            Shortcuts.pinAll(this@LauncherActivity)
                            Toast.makeText(this@LauncherActivity, "„$label“ zum Startbildschirm hinzugefügt", Toast.LENGTH_SHORT).show()
                        } else Toast.makeText(this@LauncherActivity, "Auf dieser Seite ist kein Platz", Toast.LENGTH_SHORT).show()
                    }),
                )
            } else menuItem?.let { mi ->
                // Verknüpfung bzw. App nicht mehr installiert
                Sheet({ menuItem = null }) {
                    SheetTitle(mi.label.ifEmpty { "Element" })
                    if (mi.kind == Kind.SHORTCUT) SheetRow(Icons.Outlined.Edit, "Bearbeiten (Name, Symbol)") { editItem = mi; menuItem = null }
                    if (!settings.desktopLock) SheetRow(Icons.Outlined.Delete, "Vom Startbildschirm entfernen") { Layout.remove(mi.id); menuItem = null }
                }
            }
            editItem?.let { e ->
                val live = items.firstOrNull { it.id == e.id }
                if (live == null) editItem = null else EditSheet(live) { editItem = null }
            }
            folder?.let { f ->
                val live = items.firstOrNull { it.id == f.id }
                if (live == null || live.kind != Kind.FOLDER) folder = null
                else FolderSheet(
                    live, drag, onDismiss = { folder = null },
                    onLaunch = { e -> folder = null; launchEntry(this@LauncherActivity, e) },
                    onDropOutside = { e ->
                        // aus dem Ordner auf den Startbildschirm gezogen
                        Layout.removeFromFolder(live.id, e)
                        folder = null
                        drop()
                    },
                )
            }
            DragGhost(drag)
            if (homeMenu) HomeMenu({ homeMenu = false }, onWidgets = { picker = true }, onSettings = ::openSettings)
            widgetMenu?.let { wm -> WidgetMenu(wm, { widgetMenu = null }, onResize = { resize = wm }) }
            if (picker) {
                val g = geometry.grids[currentHome]
                val cellW = with(density) { ((g?.width ?: 1000f) / settings.columns).toDp().value }
                val cellH = with(density) { ((g?.height ?: 1600f) / settings.rows).toDp().value }
                pendingCellW = cellW; pendingCellH = cellH
                val slot = pickerDock
                WidgetPicker(
                    cellW, cellH, title = if (slot != null) "Fürs Dock" else "Widgets",
                    onDismiss = { picker = false; pickerDock = null },
                    onPick = { info -> picker = false; pickerDock = null; pickWidget(info, currentHome, cellW, cellH, slot) },
                    onPickShortcut = { info -> picker = false; pickerDock = null; pickShortcutConfig(info, currentHome, slot) },
                )
            }
        }
    }

    @Composable
    private fun SearchPill(modifier: Modifier = Modifier) {
        Row(
            modifier.padding(horizontal = 20.dp).widthIn(max = 560.dp).fillMaxWidth().height(46.dp).clip(RoundedCornerShape(50))
                .background(Color(0x40FFFFFF))
                .pointerInput(Unit) { detectTapGestures { SystemActions.webSearch(this@LauncherActivity) } }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("G", color = Color.White, fontSize = 20.sp)
            Spacer(Modifier.width(12.dp))
            Text("Suchen", color = Color(0xDDFFFFFF), fontSize = 15.sp, modifier = Modifier.weight(1f))
            Icon(Icons.Outlined.Search, null, tint = Color.White)
        }
    }

    companion object {
        private const val REQ_BIND = 11
        private const val REQ_CONFIGURE = 12
        private const val REQ_RECONFIGURE = 13
        private const val REQ_SHORTCUT = 14
    }
}

@Suppress("unused")
private fun PagerState.isSettled() = abs(currentPageOffsetFraction) < 0.01f
