package de.koweco.launchify

import android.content.Context
import android.util.Xml
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okio.Path.Companion.toOkioPath
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Eine Nachrichtenquelle (RSS oder Atom). */
data class Source(val id: String, val name: String, val url: String, val category: String, val custom: Boolean = false)

data class Article(
    val title: String,
    val link: String,
    val source: String,
    val sourceId: String,
    val category: String,
    val time: Long,
    val image: String?,
    val summary: String,
) {
    fun toJson(): JSONObject = JSONObject().put("t", title).put("l", link).put("s", source).put("sid", sourceId)
        .put("c", category).put("time", time).put("i", image ?: "").put("sum", summary)

    companion object {
        fun fromJson(o: JSONObject) = Article(
            o.getString("t"), o.getString("l"), o.getString("s"), o.optString("sid"), o.optString("c"),
            o.optLong("time"), o.optString("i").takeIf { it.isNotEmpty() }, o.optString("sum"),
        )
    }
}

/**
 * News-Seite: holt die gewählten Feeds, führt sie nach Zeit zusammen und merkt sich das Ergebnis
 * (so ist die Seite beim Öffnen sofort gefüllt). Artikel ohne Bild bekommen – falls möglich – das
 * Vorschaubild der Artikelseite (og:image).
 */
object News {
    private const val GN = "https://news.google.com/rss"
    private const val GN_Q = "hl=de&gl=DE&ceid=DE:de"
    private const val MAX_ARTICLES = 400
    private const val MAX_AGE_MS = 3L * 24 * 60 * 60 * 1000

    val PRESETS = listOf(
        Source("tagesschau", "tagesschau", "https://www.tagesschau.de/index~rss2.xml", "Nachrichten"),
        Source("spiegel", "DER SPIEGEL", "https://www.spiegel.de/schlagzeilen/index.rss", "Nachrichten"),
        Source("zeit", "ZEIT ONLINE", "https://newsfeed.zeit.de/index", "Nachrichten"),
        Source("faz", "FAZ", "https://www.faz.net/rss/aktuell/", "Nachrichten"),
        Source("sz", "Süddeutsche Zeitung", "https://rss.sueddeutsche.de/rss/Topthemen", "Nachrichten"),
        Source("zdf", "ZDFheute", "https://www.zdf.de/rss/zdf/nachrichten", "Nachrichten"),
        Source("dlf", "Deutschlandfunk", "https://www.deutschlandfunk.de/nachrichten-100.rss", "Nachrichten"),
        Source("ntv", "n-tv", "https://www.n-tv.de/rss", "Nachrichten"),
        Source("welt", "WELT", "https://www.welt.de/feeds/latest.rss", "Nachrichten"),
        Source("stern", "stern", "https://www.stern.de/feed/standard/alle-nachrichten/", "Nachrichten"),
        Source("tagesspiegel", "Tagesspiegel", "https://www.tagesspiegel.de/contentexport/feed/home", "Nachrichten"),
        Source("focus", "FOCUS online", "https://www.focus.de/rss", "Nachrichten"),
        Source("tonline", "t-online", "https://www.t-online.de/feed.rss", "Nachrichten"),
        Source("heise", "heise online", "https://www.heise.de/rss/heise-atom.xml", "Technik"),
        Source("t3n", "t3n", "https://t3n.de/rss.xml", "Technik"),
        Source("computerbase", "ComputerBase", "https://www.computerbase.de/rss/news.xml", "Technik"),
        Source("netzpolitik", "netzpolitik.org", "https://netzpolitik.org/feed/", "Technik"),
        Source("caschy", "Caschys Blog", "https://stadt-bremerhaven.de/feed/", "Technik"),
        Source("mobiflip", "Mobiflip", "https://www.mobiflip.de/feed/", "Technik"),
        Source("ts_wirtschaft", "tagesschau Wirtschaft", "https://www.tagesschau.de/wirtschaft/index~rss2.xml", "Wirtschaft"),
        Source("handelsblatt", "Handelsblatt", "https://www.handelsblatt.com/contentexport/feed/top-themen", "Wirtschaft"),
        Source("ts_wissen", "tagesschau Wissen", "https://www.tagesschau.de/wissen/index~rss2.xml", "Wissen"),
        Source("spektrum", "Spektrum", "https://www.spektrum.de/alias/rss/spektrum-de-rss-feed/996406", "Wissen"),
        Source("sportschau", "sportschau", "https://www.sportschau.de/index~rss2.xml", "Sport"),
        Source("kicker", "kicker", "https://newsfeed.kicker.de/news/aktuell", "Sport"),
        Source("hessenschau", "hessenschau", "https://www.hessenschau.de/index.rss", "Regional"),
        Source("mdr", "MDR", "https://www.mdr.de/nachrichten/index-rss.xml", "Regional"),
        Source("wdr", "WDR", "https://www1.wdr.de/uebersicht-100.feed", "Regional"),
        Source("rbb", "rbb24", "https://www.rbb24.de/aktuell/index.xml/feed=rss.xml", "Regional"),
        Source("gn_top", "Google News: Schlagzeilen", "$GN?$GN_Q", "Google News"),
        Source("gn_nation", "Google News: Deutschland", "$GN/headlines/section/topic/NATION?$GN_Q", "Google News"),
        Source("gn_world", "Google News: Welt", "$GN/headlines/section/topic/WORLD?$GN_Q", "Google News"),
        Source("gn_business", "Google News: Wirtschaft", "$GN/headlines/section/topic/BUSINESS?$GN_Q", "Google News"),
        Source("gn_tech", "Google News: Technik", "$GN/headlines/section/topic/TECHNOLOGY?$GN_Q", "Google News"),
        Source("gn_science", "Google News: Wissenschaft", "$GN/headlines/section/topic/SCIENCE?$GN_Q", "Google News"),
        Source("gn_sports", "Google News: Sport", "$GN/headlines/section/topic/SPORTS?$GN_Q", "Google News"),
        Source("gn_entertainment", "Google News: Unterhaltung", "$GN/headlines/section/topic/ENTERTAINMENT?$GN_Q", "Google News"),
        Source("gn_health", "Google News: Gesundheit", "$GN/headlines/section/topic/HEALTH?$GN_Q", "Google News"),
    )
    private val DEFAULT_ON = setOf("tagesschau", "spiegel", "zeit", "heise", "t3n", "computerbase", "sportschau", "spektrum")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _articles = MutableStateFlow<List<Article>>(emptyList())
    val articles: StateFlow<List<Article>> = _articles
    val loading = MutableStateFlow(false)
    val lastUpdate = MutableStateFlow(0L)
    val error = MutableStateFlow<String?>(null)

    private lateinit var cacheFile: File
    lateinit var http: OkHttpClient
        private set

    fun init(context: Context) {
        if (::cacheFile.isInitialized) return
        cacheFile = File(context.filesDir, "news.json")
        // Bilder-Zwischenspeicher begrenzen (Coil nähme sonst bis zu 2 % des Speichers)
        val app = context.applicationContext
        coil3.SingletonImageLoader.setSafe {
            coil3.ImageLoader.Builder(app)
                .diskCache {
                    coil3.disk.DiskCache.Builder()
                        .directory(File(app.cacheDir, "image_cache").toOkioPath())
                        .maxSizeBytes(40L * 1024 * 1024)
                        .build()
                }
                .build()
        }
        http = OkHttpClient.Builder()
            .cache(Cache(File(context.cacheDir, "http"), 10L * 1024 * 1024))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
        scope.launch {
            runCatching {
                val o = JSONObject(cacheFile.readText())
                val a = o.getJSONArray("a")
                _articles.value = (0 until a.length()).map { Article.fromJson(a.getJSONObject(it)) }
                lastUpdate.value = o.optLong("time")
            }
        }
    }

    // ---------- Quellen ----------

    fun customSources(): List<Source> = runCatching {
        val a = JSONArray(Prefs.string("news_custom") ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it) }.map { Source(it.getString("id"), it.getString("name"), it.getString("url"), "Eigene", true) }
    }.getOrDefault(emptyList())

    fun allSources(): List<Source> = PRESETS + customSources()

    fun enabledIds(): Set<String> =
        Prefs.string("news_sources")?.split(",")?.filter { it.isNotBlank() }?.toSet() ?: DEFAULT_ON

    fun setEnabled(id: String, on: Boolean) {
        val set = enabledIds().toMutableSet()
        if (on) set += id else set -= id
        Prefs.putString("news_sources", set.joinToString(","))
    }

    fun enabledSources(): List<Source> = enabledIds().let { ids -> allSources().filter { it.id in ids } }

    fun addCustom(name: String, url: String) {
        val list = customSources() + Source("c" + System.currentTimeMillis(), name.ifBlank { url }, url, "Eigene", true)
        saveCustom(list)
        setEnabled(list.last().id, true)
    }

    fun removeCustom(id: String) {
        saveCustom(customSources().filter { it.id != id })
        setEnabled(id, false)
    }

    private fun saveCustom(list: List<Source>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("url", it.url)) }
        Prefs.putString("news_custom", a.toString())
    }

    // ---------- Laden ----------

    /** Neu laden, wenn [force] oder der letzte Stand älter als 15 Minuten ist. */
    fun refresh(force: Boolean = false) {
        if (loading.value) return
        if (!force && System.currentTimeMillis() - lastUpdate.value < 15 * 60 * 1000 && _articles.value.isNotEmpty()) return
        loading.value = true
        scope.launch {
            val sources = enabledSources()
            val results = sources.map { s -> async { runCatching { fetch(s) } } }.awaitAll()
            val ok = results.mapNotNull { it.getOrNull() }.flatten()
            val failed = results.count { it.isFailure }
            val now = System.currentTimeMillis()
            val known = _articles.value.associateBy { it.link }
            val merged = ok
                .filter { now - it.time < MAX_AGE_MS }
                .map { a -> if (a.image == null) known[a.link]?.image?.let { a.copy(image = it) } ?: a else a }
                .distinctBy { it.link }
                .distinctBy { it.title.lowercase().take(60) }
                .sortedByDescending { it.time }
                .take(MAX_ARTICLES)
            if (merged.isNotEmpty() || sources.isEmpty()) {
                _articles.value = merged
                lastUpdate.value = now
                save()
            }
            error.value = when {
                sources.isEmpty() -> null
                failed == sources.size -> "Keine Verbindung"
                failed > 0 -> "$failed von ${sources.size} Quellen nicht erreichbar"
                else -> null
            }
            loading.value = false
            fillImages()
        }
    }

    private fun save() {
        runCatching {
            val a = JSONArray()
            _articles.value.forEach { a.put(it.toJson()) }
            cacheFile.writeText(JSONObject().put("time", lastUpdate.value).put("a", a).toString())
        }
    }

    private fun fetch(s: Source): List<Article> {
        val req = Request.Builder().url(s.url).header("User-Agent", "Launchify/1.0 (Android; RSS)").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            return parse(resp.body.byteStream(), s)
        }
    }

    // ---------- RSS/Atom ----------

    private fun parse(input: InputStream, s: Source): List<Article> {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(input, null)
        val out = mutableListOf<Article>()
        var inItem = false
        var title = ""; var link = ""; var date = ""; var image: String? = null; var desc = ""; var source = ""
        while (true) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.lowercase()
            if (ev == XmlPullParser.START_TAG) {
                if (name == "item" || name == "entry") {
                    inItem = true
                    title = ""; link = ""; date = ""; image = null; desc = ""; source = ""
                    continue
                }
                if (!inItem) continue
                when (name) {
                    "title" -> title = text(p)
                    "link" -> {
                        val href = p.getAttributeValue(null, "href")
                        val rel = p.getAttributeValue(null, "rel")
                        if (href != null) { if (rel == null || rel == "alternate") link = href.takeIf { link.isEmpty() || rel == "alternate" } ?: link }
                        else link = text(p).ifEmpty { link }
                    }
                    "guid" -> if (link.isEmpty()) text(p).takeIf { it.startsWith("http") }?.let { link = it }
                    "pubdate", "published", "updated", "dc:date" -> if (date.isEmpty() || name == "published" || name == "pubdate") date = text(p)
                    "media:content", "media:thumbnail" -> {
                        val url = p.getAttributeValue(null, "url")
                        val type = p.getAttributeValue(null, "type") ?: ""
                        val medium = p.getAttributeValue(null, "medium") ?: ""
                        if (url != null && (type.startsWith("image") || medium == "image" || name == "media:thumbnail" || type.isEmpty()) && image == null) image = url
                    }
                    "enclosure" -> {
                        val type = p.getAttributeValue(null, "type") ?: ""
                        if (type.startsWith("image") && image == null) image = p.getAttributeValue(null, "url")
                    }
                    "description", "summary", "content", "content:encoded" -> {
                        val html = text(p)
                        if (image == null) image = IMG.find(html)?.groupValues?.get(1)
                        if (desc.isEmpty()) desc = html
                    }
                    "source" -> source = text(p)
                }
            } else if (ev == XmlPullParser.END_TAG && (name == "item" || name == "entry")) {
                inItem = false
                val clean = clean(title)
                if (clean.isEmpty() || link.isEmpty()) continue
                // Google News: „Titel - Quelle“
                val google = s.id.startsWith("gn_")
                val shown = if (google && source.isNotEmpty()) clean.removeSuffix(" - $source").trim() else clean
                out += Article(
                    title = shown,
                    link = link.trim(),
                    source = if (google && source.isNotEmpty()) source else s.name,
                    sourceId = s.id,
                    category = s.category,
                    time = parseDate(date),
                    image = image?.let { fixImage(it.replace("&amp;", "&")) },
                    summary = clean(desc).take(280),
                )
            }
        }
        return out
    }

    private fun text(p: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (p.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> sb.append(p.text)
                XmlPullParser.ENTITY_REF -> sb.append(p.text ?: "")
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return sb.toString().trim()
    }

    private val IMG = Regex("<img[^>]+src=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val TAGS = Regex("<[^>]*>")
    private val SPACES = Regex("\\s+")

    private fun clean(html: String): String =
        android.text.Html.fromHtml(TAGS.replace(html, " "), android.text.Html.FROM_HTML_MODE_LEGACY).toString()
            .replace(SPACES, " ").trim()

    /** Kleine Vorschaubilder einiger Quellen gegen größere tauschen. */
    private fun fixImage(url: String): String = when {
        url.startsWith("//") -> "https:$url"
        url.contains("images.tagesschau.de") -> url.replace(Regex("width=\\d+"), "width=960")
        else -> url
    }

    private val RFC822 = listOf("EEE, dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz", "EEE, d MMM yyyy HH:mm:ss Z", "dd MMM yyyy HH:mm:ss Z")

    private fun parseDate(s: String): Long {
        val t = s.trim()
        if (t.isEmpty()) return System.currentTimeMillis()
        runCatching { return OffsetDateTime.parse(t).toInstant().toEpochMilli() }
        runCatching { return ZonedDateTime.parse(t, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        for (f in RFC822) runCatching { return SimpleDateFormat(f, Locale.US).parse(t)!!.time }
        return System.currentTimeMillis()
    }

    // ---------- Vorschaubilder nachladen ----------

    private val OG = Regex("<meta[^>]+(?:property|name)=[\"'](?:og:image|twitter:image)[\"'][^>]*content=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val OG2 = Regex("<meta[^>]+content=[\"']([^\"']+)[\"'][^>]*(?:property|name)=[\"'](?:og:image|twitter:image)[\"']", RegexOption.IGNORE_CASE)
    private val tried = HashSet<String>()

    private fun fillImages() {
        val todo = _articles.value.filter { it.image == null && !it.link.contains("news.google.com") && tried.add(it.link) }.take(60)
        if (todo.isEmpty()) return
        scope.launch {
            val gate = Semaphore(4)
            val found = todo.map { a ->
                async { gate.withPermit { runCatching { a.link to ogImage(a.link) }.getOrNull() } }
            }.awaitAll().filterNotNull().filter { it.second != null }.toMap()
            if (found.isEmpty()) return@launch
            withContext(Dispatchers.Main) {
                _articles.value = _articles.value.map { a -> found[a.link]?.let { a.copy(image = it) } ?: a }
            }
            save()
        }
    }

    private fun ogImage(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", "Launchify/1.0 (Android)").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val head = resp.body.source().let { src ->
                src.request(256 * 1024)
                src.buffer.snapshot().utf8().take(256 * 1024)
            }
            val m = OG.find(head) ?: OG2.find(head) ?: return null
            return fixImage(m.groupValues[1].replace("&amp;", "&"))
        }
    }
}
