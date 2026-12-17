package de.koweco.launchify

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AColor
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.Button
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.material.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Home-Assistant-Seite: das HA-Dashboard als Webseite (wie Homeify). Die Anmeldung macht die Login-Seite von
 * HA selbst; das Frontend legt seine Tokens im Web-Speicher ab. Die WebView bleibt erhalten, solange der
 * Launcher läuft, damit das Dashboard beim Wischen nicht jedes Mal neu lädt.
 */
object Ha {
    fun url(): String? = Prefs.string("ha_url")?.takeIf { it.isNotBlank() }

    fun setUrl(input: String): Boolean {
        val u = normalize(input) ?: return false
        Prefs.putString("ha_url", u)
        web?.loadUrl(u)
        return true
    }

    fun normalize(input: String): String? {
        var s = input.trim().trimEnd('/')
        if (s.isEmpty()) return null
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://$s"
        return s.takeIf { android.net.Uri.parse(it).host?.isNotBlank() == true }
    }

    fun logout() {
        WebStorage.getInstance().deleteAllData()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        web?.let { w -> url()?.let { w.loadUrl(it) } }
    }

    /** Von der Seite aus zum Nachbarn blättern (waagerechter Wisch, -1 = nach links, 1 = nach rechts). */
    var onEdgeSwipe: ((Int) -> Unit)? = null

    var web: EdgeSwipeWebView? = null
        private set

    @SuppressLint("SetJavaScriptEnabled")
    fun webView(context: Context): EdgeSwipeWebView {
        web?.let { w ->
            (w.parent as? ViewGroup)?.removeView(w)
            w.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            return w
        }
        val w = EdgeSwipeWebView(context)
        // Feste Größe statt „wrap_content“ (Compose-Standard): sonst rechnet die WebView 100vh/100dvh als 0 –
        // dann bleiben z. B. die Detailfenster von Home Assistant (Höhe „100dvh - 48px“) unsichtbar
        w.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        w.setBackgroundColor(AColor.BLACK)
        // Kein verschachteltes Scrollen mit dem Launcher: sonst schluckt Compose den Schwung (Fling) der Webseite
        w.isNestedScrollingEnabled = false
        w.overScrollMode = android.view.View.OVER_SCROLL_NEVER
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            setSupportZoom(false)
        }
        CookieManager.getInstance().setAcceptCookie(true)
        w.addJavascriptInterface(w.TouchBridge(), "LaunchifyTouch")
        if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
            androidx.webkit.WebViewCompat.addDocumentStartJavaScript(w, EdgeSwipeWebView.TOUCH_SCRIPT, setOf("*"))
        }
        w.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                view.evaluateJavascript(EdgeSwipeWebView.TOUCH_SCRIPT, null)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val base = url() ?: return false
                val target = request.url.toString()
                // Fremde Links (z. B. aus Karten) im Browser öffnen, HA selbst in der Seite
                if (target.startsWith(base) || request.url.host == android.net.Uri.parse(base).host) return false
                openArticle(view.context, target, true)
                return true
            }
        }
        url()?.let { w.loadUrl(it) }
        web = w
        active = true
        return w
    }

    fun back(): Boolean {
        val w = web ?: return false
        if (w.canGoBack()) { w.goBack(); return true }
        return false
    }

    fun reload() { web?.reload() }

    private var active = true

    /**
     * Seite nur rechnen lassen, solange sie zu sehen ist: sonst laufen Video-Hintergründe, Animationen und
     * Live-Diagramme des Dashboards unsichtbar weiter (gemessen ~28 s Rechenzeit pro Minute auf der Startseite).
     */
    fun setActive(on: Boolean) {
        val w = web ?: return
        if (on == active) return
        active = on
        if (on) {
            w.visibility = android.view.View.VISIBLE
            w.onResume()
        } else {
            w.onPause()
            w.visibility = android.view.View.INVISIBLE
        }
    }

    /** Beim Beenden der Launcher-Activity (WebView hängt an ihrem Kontext). */
    fun release() {
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
    }
}

/**
 * WebView, die einen deutlich waagerechten Wisch an den Launcher weitergibt (Seite wechseln) – außer der Finger
 * liegt auf etwas, das selbst waagerecht bedient wird (Schieberegler, Farbwähler, Karte, seitlich scrollende
 * Leiste). Das meldet ein kleines Skript in der Seite beim Berühren über [TouchBridge]. Der Bildschirmrand
 * gehört auf dem Pixel der Zurück-Geste und kommt hier gar nicht an.
 */
class EdgeSwipeWebView(context: Context) : WebView(context) {
    private val density = resources.displayMetrics.density
    private val slop = 10 * density
    private val distance = 56 * density
    private var startX = 0f
    private var startY = 0f
    /** 0 = noch offen, 1 = waagerecht (Launcher), 2 = Webseite (senkrecht bzw. Bedienelement) */
    private var mode = 0

    @Volatile
    var blocked = false

    inner class TouchBridge {
        @android.webkit.JavascriptInterface
        fun touch(isBlocked: Boolean) { blocked = isBlocked }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x; startY = event.y; mode = 0; blocked = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> mode = 2
            MotionEvent.ACTION_MOVE -> if (mode == 0) {
                val dx = event.x - startX
                val dy = event.y - startY
                val ax = kotlin.math.abs(dx)
                val ay = kotlin.math.abs(dy)
                when {
                    blocked -> mode = 2
                    ay > slop * 1.5f && ay > ax -> mode = 2 // senkrecht: Webseite scrollt
                    ax > distance && ax > 2.5f * ay -> {
                        mode = 1
                        Ha.onEdgeSwipe?.invoke(if (dx > 0) -1 else 1)
                        val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                        super.onTouchEvent(cancel)
                        cancel.recycle()
                        return true
                    }
                }
            }
        }
        if (mode == 1) return true
        return super.onTouchEvent(event)
    }

    companion object {
        /** Meldet beim Berühren, ob der Finger auf einem waagerecht bedienten Element liegt (auch in Shadow-DOM). */
        const val TOUCH_SCRIPT = """(function(){if(window.__lfy)return;window.__lfy=1;
var TAGS=/^(HA-CONTROL-SLIDER|HA-SLIDER|HA-CONTROL-CIRCULAR-SLIDER|ROUND-SLIDER|MWC-SLIDER|MD-SLIDER|HA-HS-COLOR-PICKER|HA-MAP|HA-LOCATIONS-EDITOR|HA-SELECTOR-NUMBER|HUI-MAP-CARD|APEXCHARTS-CARD)$/;
document.addEventListener('touchstart',function(e){var b=false;try{var p=e.composedPath();for(var i=0;i<p.length;i++){var el=p[i];if(!(el instanceof Element))continue;
if(TAGS.test(el.tagName)||(el.tagName==='INPUT'&&el.type==='range')||(el.classList&&el.classList.contains('leaflet-container'))){b=true;break;}
var st=getComputedStyle(el);var ta=st.touchAction||'';if(ta==='none'&&el.getBoundingClientRect().width<innerWidth*0.95){b=true;break;}
if((st.overflowX==='auto'||st.overflowX==='scroll')&&el.scrollWidth>el.clientWidth+4){b=true;break;}}}catch(x){}
try{LaunchifyTouch.touch(b);}catch(x){}},{capture:true,passive:true});})();"""
    }
}

@Composable
fun HaPage(dark: Boolean, onSettings: () -> Unit) {
    val c = remember(dark) { FeedColors(dark) }
    var url by remember { mutableStateOf(Ha.url()) }
    if (url == null) {
        var input by remember { mutableStateOf("") }
        var error by remember { mutableStateOf(false) }
        Column(
            Modifier.fillMaxSize().background(c.background).systemBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("Home Assistant", color = c.text, fontSize = 26.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                "Adresse deiner Home-Assistant-Instanz eingeben. Die Anmeldung erfolgt danach direkt auf der Login-Seite von Home Assistant; dein Dashboard erscheint dann auf dieser Seite.",
                color = c.secondary, fontSize = 14.sp,
            )
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = input, onValueChange = { input = it; error = false },
                label = { Text("z. B. https://ha.example.de") }, singleLine = true, isError = error,
                modifier = Modifier.fillMaxWidth(),
                colors = TextFieldDefaults.outlinedTextFieldColors(textColor = c.text, unfocusedLabelColor = c.secondary, unfocusedBorderColor = c.secondary),
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = { if (Ha.setUrl(input)) url = Ha.url() else error = true }) { Text("Verbinden") }
        }
        return
    }
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).statusBarsPadding()) {
        AndroidView(factory = { ctx -> Ha.webView(ctx) }, modifier = Modifier.fillMaxSize())
    }
}
