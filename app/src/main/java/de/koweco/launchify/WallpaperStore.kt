package de.koweco.launchify

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * Bilder für den Hintergrund: aus der Galerie, von einer Adresse, aus der Online-Suche (Wallhaven, nur jugendfrei)
 * oder die Bing-Bilder der Woche. Ein Bild wird entweder fest gesetzt (System-Hintergrund) oder als 3D-Bild im
 * Live-Hintergrund von Launchify benutzt.
 */
object WallpaperStore {
    const val IMAGE = "wallpaper_image"
    const val VIDEO = "wallpaper_video"

    class Found(val thumb: String, val full: String, val info: String)

    private fun file(context: Context, name: String) = File(context.filesDir, name)

    /** Bild (oder Video) aus einer Datei der Galerie übernehmen. */
    fun importUri(context: Context, uri: Uri, video: Boolean = false) {
        val tmp = file(context, (if (video) VIDEO else IMAGE) + ".tmp")
        context.contentResolver.openInputStream(uri).use { input -> tmp.outputStream().use { (input ?: error("Datei nicht lesbar")).copyTo(it) } }
        tmp.renameTo(file(context, if (video) VIDEO else IMAGE))
        Prefs.update { it.copy(wpImageVersion = it.wpImageVersion + 1) }
    }

    /** Bild von einer Adresse laden. */
    fun download(context: Context, url: String) {
        News.init(context)
        val req = Request.Builder().url(url).header("User-Agent", "Launchify/1.0 (Android)").build()
        News.http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val type = resp.header("Content-Type") ?: ""
            if (!type.startsWith("image/") && !type.contains("octet-stream")) error("Keine Bilddatei ($type)")
            val tmp = file(context, "$IMAGE.tmp")
            tmp.outputStream().use { resp.body.byteStream().copyTo(it) }
            tmp.renameTo(file(context, IMAGE))
        }
        Prefs.update { it.copy(wpImageVersion = it.wpImageVersion + 1) }
    }

    fun hasImage(context: Context) = file(context, IMAGE).exists()
    fun hasVideo(context: Context) = file(context, VIDEO).exists()

    /** Das geladene Bild fest als Hintergrund setzen: [which] = WallpaperManager.FLAG_SYSTEM und/oder FLAG_LOCK. */
    fun setStatic(context: Context, which: Int) {
        file(context, IMAGE).inputStream().use { WallpaperManager.getInstance(context).setStream(it, null, true, which) }
    }

    /** Ist der Live-Hintergrund von Launchify gerade aktiv? */
    fun liveActive(context: Context): Boolean =
        WallpaperManager.getInstance(context).wallpaperInfo?.component == ComponentName(context, LiveWallpaper::class.java)

    /** Systemdialog zum Aktivieren des Live-Hintergrunds (setzen darf nur der Nutzer selbst). */
    fun activateIntent(context: Context): Intent =
        Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(context, LiveWallpaper::class.java))

    private fun getJson(context: Context, url: String): JSONObject {
        News.init(context)
        val req = Request.Builder().url(url).header("User-Agent", "Launchify/1.0 (Android)").build()
        News.http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            return JSONObject(resp.body.string())
        }
    }

    /** Online-Suche (Wallhaven, nur jugendfreie Bilder im Hochformat); leer = beliebteste des Monats. */
    fun search(context: Context, query: String, page: Int = 1): List<Found> {
        val q = query.trim()
        val url = "https://wallhaven.cc/api/v1/search?purity=100&categories=110&ratios=portrait&atleast=1080x1920&page=$page" +
            if (q.isEmpty()) "&sorting=toplist&topRange=1M" else "&sorting=relevance&q=" + Uri.encode(q)
        val a = getJson(context, url).getJSONArray("data")
        return (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            Found(o.getJSONObject("thumbs").getString("large"), o.getString("path"), o.optString("resolution"))
        }
    }

    /** Bing-Bilder der letzten 8 Tage (Querformat, werden beim Setzen zugeschnitten). */
    fun bing(context: Context): List<Found> {
        val a = getJson(context, "https://www.bing.com/HPImageArchive.aspx?format=js&idx=0&n=8&mkt=de-DE").getJSONArray("images")
        return (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            val base = "https://www.bing.com" + o.getString("urlbase")
            Found("${base}_1080x1920.jpg", "${base}_1080x1920.jpg", o.optString("title"))
        }
    }
}
