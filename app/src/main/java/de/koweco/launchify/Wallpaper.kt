package de.koweco.launchify

import android.app.WallpaperColors
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.AnimatedImageDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Live-Hintergrund von Launchify: Sternenhimmel, Wetter, Landschaft, Farbverlauf, eigenes Bild (auch GIF) oder Video –
 * mit Tiefenwirkung beim Kippen des Handys. Gezeichnet wird nur, solange der Hintergrund sichtbar ist
 * (Bildschirm an, keine App davor); dann höchstens 30 Bilder pro Sekunde.
 */
class LiveWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine {
        Prefs.init(this)
        return LiveEngine()
    }

    inner class LiveEngine : Engine(), SensorEventListener {
        private val thread = HandlerThread("launchify-wallpaper").apply { start() }
        private val handler = Handler(thread.looper)
        private val main = Handler(Looper.getMainLooper())
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        private var visible = false
        private var width = 1
        private var height = 1
        private var scene: Scene? = null
        private var mode = ""
        private var scrollX = 0.5f
        private var player: MediaPlayer? = null

        // Neigung (geglättet, Ruhelage gleitet langsam nach -> zentriert sich wieder)
        private val sensors = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        private var tiltX = 0f
        private var tiltY = 0f
        private var baseX = Float.NaN
        private var baseY = 0f
        private var rawX = 0f
        private var rawY = 0f

        private val frame = object : Runnable {
            override fun run() {
                drawFrame()
                val s = scene
                if (visible && s != null && (s.animated || parallax() > 0f)) handler.postDelayed(this, 33)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setOffsetNotificationsEnabled(true)
            // Moduswechsel in den Einstellungen sofort übernehmen
            scope.launch {
                Prefs.settings.map { Triple(it.wpMode, it.wpPalette, it.wpImageVersion) }.distinctUntilChanged().collect {
                    handler.post { reload() }
                }
            }
        }

        private fun parallax() = Prefs.settings.value.wpParallax

        private fun reload() {
            val s = Prefs.settings.value
            mode = s.wpMode
            stopVideo()
            scene = when (s.wpMode) {
                "stars" -> StarsScene()
                "weather" -> WeatherScene(this@LiveWallpaper)
                "landscape" -> LandscapeScene()
                "gradient" -> GradientScene(s.wpPalette)
                "image" -> ImageScene(this@LiveWallpaper)
                "video" -> null
                else -> StarsScene()
            }
            scene?.resize(width, height)
            if (s.wpMode == "video") main.post { startVideo() }
            restart()
            main.post { runCatching { notifyColorsChanged() } }
        }

        private fun restart() {
            handler.removeCallbacks(frame)
            if (visible) handler.post(frame)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
            super.onSurfaceChanged(holder, format, w, h)
            width = max(1, w); height = max(1, h)
            handler.post {
                if (scene == null && mode != "video") reload() else scene?.resize(width, height)
                drawFrame()
            }
        }

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            if (v) {
                baseX = Float.NaN
                if (parallax() > 0f && mode != "video") {
                    sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler) }
                }
                if (scene == null && mode != "video") handler.post { reload() }
                player?.start()
                scene?.onVisible()
                restart()
            } else {
                sensors.unregisterListener(this)
                handler.removeCallbacks(frame)
                player?.pause()
                scene?.onHidden()
            }
        }

        override fun onOffsetsChanged(xOffset: Float, yOffset: Float, xStep: Float, yStep: Float, xPx: Int, yPx: Int) {
            scrollX = xOffset
            val s = scene
            if (s != null && !s.animated && parallax() == 0f) handler.post { drawFrame() }
        }

        override fun onSensorChanged(e: SensorEvent) {
            val rot = FloatArray(9)
            val ori = FloatArray(3)
            SensorManager.getRotationMatrixFromVector(rot, e.values)
            SensorManager.getOrientation(rot, ori)
            rawX = ori[2] // Rollen (links/rechts)
            rawY = ori[1] // Nicken (vor/zurück)
            if (baseX.isNaN()) { baseX = rawX; baseY = rawY }
            baseX += (rawX - baseX) * 0.01f
            baseY += (rawY - baseY) * 0.01f
            val tx = ((rawX - baseX) / 0.35f).coerceIn(-1f, 1f)
            val ty = ((rawY - baseY) / 0.35f).coerceIn(-1f, 1f)
            tiltX += (tx - tiltX) * 0.2f
            tiltY += (ty - tiltY) * 0.2f
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

        private fun drawFrame() {
            val s = scene ?: return
            val holder = surfaceHolder ?: return
            val canvas = runCatching { holder.lockHardwareCanvas() }.getOrNull() ?: return
            try {
                val p = parallax()
                s.draw(canvas, System.currentTimeMillis(), tiltX * p, tiltY * p, (if (Prefs.settings.value.wallpaperScroll) scrollX else 0.5f) - 0.5f)
            } finally {
                runCatching { holder.unlockCanvasAndPost(canvas) }
            }
        }

        // ---------- Video ----------

        private fun startVideo() {
            val file = File(filesDir, WallpaperStore.VIDEO)
            if (!file.exists()) return
            runCatching {
                player = MediaPlayer().apply {
                    setSurface(surfaceHolder.surface)
                    setDataSource(file.path)
                    isLooping = true
                    setVolume(0f, 0f)
                    setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
                    setOnPreparedListener { if (visible) it.start() }
                    prepareAsync()
                }
            }
        }

        private fun stopVideo() {
            val p = player ?: return
            player = null
            main.post { runCatching { p.stop() }; runCatching { p.release() } }
        }

        override fun onComputeColors(): WallpaperColors? = scene?.colors()

        override fun onDestroy() {
            scope.cancel()
            sensors.unregisterListener(this)
            handler.removeCallbacksAndMessages(null)
            stopVideo()
            scene?.onHidden()
            thread.quitSafely()
            super.onDestroy()
        }
    }
}

/** Eine Szene des Live-Hintergrunds. [tx]/[ty] = Neigung (-1…1, schon mit Stärke multipliziert), [scroll] = Seitenposition (-0,5…0,5). */
interface Scene {
    val animated: Boolean
    fun resize(w: Int, h: Int)
    fun draw(c: Canvas, now: Long, tx: Float, ty: Float, scroll: Float)
    fun colors(): WallpaperColors? = null
    fun onVisible() {}
    fun onHidden() {}
}

private fun colorsOf(vararg c: Int) = WallpaperColors(
    android.graphics.Color.valueOf(c[0]), c.getOrNull(1)?.let { android.graphics.Color.valueOf(it) }, c.getOrNull(2)?.let { android.graphics.Color.valueOf(it) },
)

// ---------------------------------------------------------------------------------------------------------------
// Sternenhimmel mit drei Tiefenebenen, Funkeln und Sternschnuppen

class StarsScene : Scene {
    override val animated = true
    private class Star(val x: Float, val y: Float, val r: Float, val phase: Float, val speed: Float, val layer: Int, val tint: Int)
    private var stars = emptyList<Star>()
    private var w = 1; private var h = 1
    private val bg = Paint()
    private val band = Paint()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(6f, BlurMaskFilter.Blur.NORMAL) }
    private val shoot = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var nextShoot = 0L
    private var shootStart = 0L
    private var shootX = 0f; private var shootY = 0f; private var shootA = 0f

    override fun resize(w: Int, h: Int) {
        this.w = w; this.h = h
        val rnd = Random(42)
        val margin = 0.15f
        val list = mutableListOf<Star>()
        val counts = intArrayOf(260, 140, 50)
        for (layer in 0..2) repeat(counts[layer]) {
            val tint = when (rnd.nextInt(10)) { 0 -> 0xFFBFD4FF.toInt(); 1 -> 0xFFFFE2B8.toInt(); else -> 0xFFFFFFFF.toInt() }
            list += Star(
                (rnd.nextFloat() * (1 + 2 * margin) - margin) * w, (rnd.nextFloat() * (1 + 2 * margin) - margin) * h,
                (0.6f + layer * 0.7f + rnd.nextFloat() * 0.8f) * (w / 1080f).coerceAtLeast(0.6f),
                rnd.nextFloat() * 6.28f, 0.5f + rnd.nextFloat() * 1.5f, layer, tint,
            )
        }
        stars = list
        bg.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0xFF03050D.toInt(), 0xFF0A1430.toInt(), 0xFF1A2650.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        band.shader = RadialGradient(w * 0.6f, h * 0.35f, w * 0.9f, intArrayOf(0x3A6A7FD0, 0x14302860, 0x00000000), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
    }

    override fun draw(c: Canvas, now: Long, tx: Float, ty: Float, scroll: Float) {
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        c.save(); c.translate(-tx * w * 0.02f - scroll * w * 0.05f, -ty * h * 0.015f)
        c.drawRect(-w * 0.2f, -h * 0.2f, w * 1.2f, h * 1.2f, band)
        c.restore()
        val t = now / 1000f
        val depth = floatArrayOf(0.025f, 0.06f, 0.12f)
        for (s in stars) {
            val dx = -tx * w * depth[s.layer] - scroll * w * depth[s.layer] * 2
            val dy = -ty * h * depth[s.layer] * 0.8f
            val tw = 0.55f + 0.45f * sin(t * s.speed + s.phase)
            p.color = s.tint
            p.alpha = (tw * (140 + s.layer * 50)).toInt().coerceIn(0, 255)
            c.drawCircle(s.x + dx, s.y + dy, s.r, p)
            if (s.layer == 2) {
                glow.color = s.tint; glow.alpha = (tw * 70).toInt()
                c.drawCircle(s.x + dx, s.y + dy, s.r * 3f, glow)
            }
        }
        // Sternschnuppe alle 6–14 s
        if (now > nextShoot && shootStart == 0L) {
            shootStart = now
            shootX = Random.nextFloat() * w; shootY = Random.nextFloat() * h * 0.5f
            shootA = (PI * (0.15 + Random.nextDouble() * 0.2)).toFloat()
        }
        if (shootStart > 0) {
            val k = (now - shootStart) / 900f
            if (k >= 1f) { shootStart = 0; nextShoot = now + 6000 + Random.nextLong(8000) }
            else {
                val len = w * 0.35f
                val hx = shootX + cos(shootA) * len * k; val hy = shootY + sin(shootA) * len * k
                shoot.shader = LinearGradient(hx, hy, hx - cos(shootA) * len * 0.4f, hy - sin(shootA) * len * 0.4f, Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
                shoot.strokeWidth = 3f * (w / 1080f).coerceAtLeast(0.6f)
                shoot.alpha = ((1 - k) * 255).toInt()
                c.drawLine(hx, hy, hx - cos(shootA) * len * 0.4f, hy - sin(shootA) * len * 0.4f, shoot)
            }
        }
    }

    override fun colors() = colorsOf(0xFF0A1430.toInt(), 0xFF1A2650.toInt(), 0xFFBFD4FF.toInt())
}

// ---------------------------------------------------------------------------------------------------------------
// Landschaft: Bergschichten mit Tiefe, Himmel nach Tageszeit, ziehende Wolken

class LandscapeScene : Scene {
    override val animated = true
    private var w = 1; private var h = 1
    var ridges = emptyList<Path>()
        private set
    private val sky = Paint()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cloud = Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(30f, BlurMaskFilter.Blur.NORMAL) }
    private var lastHour = -1
    private var stars: StarsScene? = null

    override fun resize(w: Int, h: Int) {
        this.w = w; this.h = h
        val rnd = Random(7)
        ridges = (0 until 4).map { layer ->
            val base = h * (0.55f + layer * 0.1f)
            val amp = h * (0.16f - layer * 0.025f)
            val path = Path()
            val n = 64
            val pts = FloatArray(n + 1) { rnd.nextFloat() }
            // glätten (Bergkämme)
            repeat(3) { for (i in 1 until n) pts[i] = (pts[i - 1] + pts[i] * 2 + pts[i + 1]) / 4 }
            path.moveTo(-w * 0.3f, h.toFloat())
            for (i in 0..n) path.lineTo(-w * 0.3f + w * 1.6f * i / n, base - pts[i] * amp)
            path.lineTo(w * 1.3f, h.toFloat()); path.close()
            path
        }
        lastHour = -1
        stars = StarsScene().also { it.resize(w, (h * 0.7f).toInt()) }
    }

    private fun palette(hour: Float): IntArray = when {
        hour < 5 || hour >= 21.5 -> intArrayOf(0xFF050814.toInt(), 0xFF0E1A38.toInt(), 0xFF1D2A4D.toInt(), 0xFF141E38.toInt(), 0xFF0E1628.toInt(), 0xFF090F1C.toInt(), 0xFF060A12.toInt())
        hour < 7.5 -> intArrayOf(0xFF2B2A5C.toInt(), 0xFFB45A7A.toInt(), 0xFFF6A66A.toInt(), 0xFF5B3D63.toInt(), 0xFF43304F.toInt(), 0xFF2E2238.toInt(), 0xFF1E1626.toInt())
        hour < 18 -> intArrayOf(0xFF2F7BD8.toInt(), 0xFF6FB1F0.toInt(), 0xFFBFE0FA.toInt(), 0xFF6C8FB0.toInt(), 0xFF4D6E8F.toInt(), 0xFF35526E.toInt(), 0xFF23384D.toInt())
        else -> intArrayOf(0xFF27295E.toInt(), 0xFFC4577A.toInt(), 0xFFF8A35F.toInt(), 0xFF573A5F.toInt(), 0xFF3E2C4B.toInt(), 0xFF2A1F35.toInt(), 0xFF1B1422.toInt())
    }

    override fun draw(c: Canvas, now: Long, tx: Float, ty: Float, scroll: Float) {
        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60f
        val pal = palette(hour)
        if (lastHour != cal.get(Calendar.HOUR_OF_DAY)) {
            lastHour = cal.get(Calendar.HOUR_OF_DAY)
            sky.shader = LinearGradient(0f, 0f, 0f, h * 0.75f, intArrayOf(pal[0], pal[1], pal[2]), floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), sky)
        val night = hour < 5 || hour >= 21.5
        if (night) stars?.draw(c, now, tx * 0.5f, ty * 0.5f, scroll)
        // Sonne/Mond
        val dayK = ((hour - 6) / 14f).coerceIn(0f, 1f)
        p.color = if (night) 0xFFE8EEF8.toInt() else 0xFFFFF3C4.toInt()
        val sx = w * (0.15f + 0.7f * (if (night) 0.6f else dayK)) - tx * w * 0.02f - scroll * w * 0.04f
        val sy = h * (0.18f + 0.22f * abs(dayK - 0.5f) * 2) - ty * h * 0.01f
        cloud.color = p.color; cloud.alpha = 90
        c.drawCircle(sx, sy, w * 0.11f, cloud)
        c.drawCircle(sx, sy, w * 0.055f, p)
        // Wolken
        val t = now / 1000f
        cloud.color = if (night) 0x33AAB4C8 else 0x66FFFFFF
        for (i in 0 until 4) {
            val cx = ((t * (8 + i * 3) + i * 400) % (w * 1.6f)) - w * 0.3f - tx * w * 0.03f
            val cy = h * (0.12f + i * 0.08f)
            c.drawOval(RectF(cx, cy, cx + w * 0.45f, cy + h * 0.05f), cloud)
        }
        // Berge (weiter hinten = weniger Bewegung)
        ridges.forEachIndexed { i, path ->
            p.color = pal[3 + i]
            val d = 0.02f + i * 0.035f
            c.save(); c.translate(-tx * w * d - scroll * w * d * 2, -ty * h * d * 0.6f)
            c.drawPath(path, p)
            c.restore()
        }
    }

    override fun colors() = colorsOf(0xFF4D6E8F.toInt(), 0xFF2F7BD8.toInt(), 0xFFF6A66A.toInt())
}

// ---------------------------------------------------------------------------------------------------------------
// Farbverlauf: weich fließende Farbflecken

class GradientScene(palette: String) : Scene {
    override val animated = true
    private var w = 1; private var h = 1
    private val colors = when (palette) {
        "sunset" -> intArrayOf(0xFF2B1055.toInt(), 0xFFD53369.toInt(), 0xFFFF8C42.toInt(), 0xFF7A2E8E.toInt())
        "ocean" -> intArrayOf(0xFF021B33.toInt(), 0xFF0F6FA8.toInt(), 0xFF00B4DB.toInt(), 0xFF2E3F9E.toInt())
        "forest" -> intArrayOf(0xFF0B1F14.toInt(), 0xFF1E6B47.toInt(), 0xFF6FBF73.toInt(), 0xFF2F4F3A.toInt())
        "mono" -> intArrayOf(0xFF0E0E10.toInt(), 0xFF2C2F36.toInt(), 0xFF575C66.toInt(), 0xFF1B1D22.toInt())
        else -> intArrayOf(0xFF0B0F2A.toInt(), 0xFF1FA2A6.toInt(), 0xFF7B3FD9.toInt(), 0xFF27C281.toInt()) // Polarlicht
    }
    private val bg = Paint()
    private val blob = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun resize(w: Int, h: Int) {
        this.w = w; this.h = h
        bg.color = colors[0]
    }

    override fun draw(c: Canvas, now: Long, tx: Float, ty: Float, scroll: Float) {
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        val t = now / 1000.0
        for (i in 1 until colors.size) {
            val fx = 0.5 + 0.35 * sin(t * (0.05 + i * 0.017) + i * 2.1)
            val fy = 0.5 + 0.35 * cos(t * (0.04 + i * 0.013) + i * 1.3)
            val x = (fx * w).toFloat() - tx * w * 0.05f * i - scroll * w * 0.06f
            val y = (fy * h).toFloat() - ty * h * 0.04f * i
            val r = max(w, h) * (0.55f + 0.1f * sin(t * 0.1 + i).toFloat())
            blob.shader = RadialGradient(x, y, r, intArrayOf(colors[i] and 0xCCFFFFFF.toInt(), colors[i] and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            c.drawCircle(x, y, r, blob)
        }
    }

    override fun colors() = colorsOf(colors[1], colors[2], colors[3])
}

// ---------------------------------------------------------------------------------------------------------------
// Eigenes Bild mit Tiefenwirkung beim Kippen; GIF/animiertes WebP laufen animiert

class ImageScene(private val context: Context) : Scene {
    private var bmp: Bitmap? = null
    private var anim: AnimatedImageDrawable? = null
    override val animated get() = anim != null
    private var w = 1; private var h = 1
    private val p = Paint(Paint.FILTER_BITMAP_FLAG)

    override fun resize(w: Int, h: Int) {
        this.w = w; this.h = h
        val file = File(context.filesDir, WallpaperStore.IMAGE)
        if (!file.exists()) return
        anim = null; bmp = null
        runCatching {
            val d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(file))
            if (d is AnimatedImageDrawable) { anim = d; d.start() }
        }
        if (anim == null) {
            // passend groß laden (Speicher sparen)
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, o)
            var sample = 1
            while (o.outWidth / (sample * 2) >= w * 1.2 && o.outHeight / (sample * 2) >= h * 1.2) sample *= 2
            bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }

    override fun draw(c: Canvas, now: Long, tx: Float, ty: Float, scroll: Float) {
        c.drawColor(Color.BLACK)
        val zoom = 1.12f
        val iw: Int; val ih: Int
        val b = bmp; val a = anim
        if (b != null) { iw = b.width; ih = b.height } else if (a != null) { iw = a.intrinsicWidth; ih = a.intrinsicHeight } else return
        val scale = max(w / iw.toFloat(), h / ih.toFloat()) * zoom
        val dw = iw * scale; val dh = ih * scale
        val extraX = dw - w; val extraY = dh - h
        val left = -extraX / 2 - (tx * 0.9f + scroll * 0.6f).coerceIn(-1f, 1f) * extraX / 2
        val top = -extraY / 2 - ty.coerceIn(-1f, 1f) * extraY / 2
        if (b != null) c.drawBitmap(b, null, RectF(left, top, left + dw, top + dh), p)
        else if (a != null) {
            a.setBounds(left.toInt(), top.toInt(), (left + dw).toInt(), (top + dh).toInt())
            a.draw(c)
        }
    }

    override fun colors(): WallpaperColors? = bmp?.let { runCatching { WallpaperColors.fromBitmap(Bitmap.createScaledBitmap(it, 64, 64 * it.height / max(1, it.width), true)) }.getOrNull() }
    override fun onVisible() { anim?.start() }
    override fun onHidden() { anim?.stop() }
}

// ---------------------------------------------------------------------------------------------------------------
// Wetter: Himmel und Teilchen je nach aktuellem Wetter (Open-Meteo oder Home Assistant)

class WeatherScene(private val context: Context) : Scene {
    override val animated = true
    private var w = 1; private var h = 1
    private val sky = Paint()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val soft = Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(40f, BlurMaskFilter.Blur.NORMAL) }
    private var stars: StarsScene? = null
    private var landscape: LandscapeScene? = null
    private class Drop(var x: Float, var y: Float, val speed: Float, val len: Float, val layer: Int)
    private var drops = mutableListOf<Drop>()
    private var lastKind = ""
    private var flash = 0L

    override fun resize(w: Int, h: Int) {
        this.w = w; this.h = h
        stars = StarsScene().also { it.resize(w, h) }
        landscape = LandscapeScene().also { it.resize(w, h) }
        lastKind = ""
        Weather.refreshIfOld(context)
    }

    private fun setup(kind: String, night: Boolean) {
        lastKind = kind + night
        val colors = when {
            kind == "storm" -> intArrayOf(0xFF151821.toInt(), 0xFF2A2F3D.toInt(), 0xFF3C4252.toInt())
            kind == "rain" || kind == "drizzle" -> if (night) intArrayOf(0xFF0B0F18.toInt(), 0xFF1B2333.toInt(), 0xFF283245.toInt()) else intArrayOf(0xFF4A5566.toInt(), 0xFF6B7789.toInt(), 0xFF8E99A8.toInt())
            kind == "snow" -> if (night) intArrayOf(0xFF161C2A.toInt(), 0xFF2B3446.toInt(), 0xFF3E485C.toInt()) else intArrayOf(0xFF9AA8BA.toInt(), 0xFFC6D0DC.toInt(), 0xFFE7ECF2.toInt())
            kind == "fog" -> intArrayOf(0xFF7E8690.toInt(), 0xFFA2A9B1.toInt(), 0xFFC3C8CD.toInt())
            kind == "cloudy" -> if (night) intArrayOf(0xFF0E131E.toInt(), 0xFF1E2636.toInt(), 0xFF2C3547.toInt()) else intArrayOf(0xFF5D7088.toInt(), 0xFF8798AD.toInt(), 0xFFB3C0CF.toInt())
            else -> if (night) intArrayOf(0xFF03050D.toInt(), 0xFF0A1430.toInt(), 0xFF1A2650.toInt()) else intArrayOf(0xFF2F7BD8.toInt(), 0xFF6FB1F0.toInt(), 0xFFBFE0FA.toInt())
        }
        sky.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), colors, floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        val n = when (kind) { "rain" -> 260; "storm" -> 320; "drizzle" -> 120; "snow" -> 180; else -> 0 }
        val rnd = Random(3)
        drops = MutableList(n) {
            val layer = rnd.nextInt(3)
            Drop(rnd.nextFloat() * w, rnd.nextFloat() * h, (if (kind == "snow") 1.2f else 14f) * (0.6f + layer * 0.4f + rnd.nextFloat() * 0.3f), (18f + layer * 12f) * (w / 1080f), layer)
        }
    }

    override fun draw(c: Canvas, now: Long, tx: Float, ty: Float, scroll: Float) {
        Weather.refreshIfOld(context)
        val kind = Weather.kind
        val night = !Weather.isDay
        if (lastKind != kind + night) setup(kind, night)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), sky)
        val t = now / 1000f
        when (kind) {
            "clear" -> if (night) stars?.draw(c, now, tx, ty, scroll) else {
                // Sonne mit Schein
                val sx = w * 0.75f - tx * w * 0.03f; val sy = h * 0.16f - ty * h * 0.02f
                soft.color = 0xAAFFF0B0.toInt(); c.drawCircle(sx, sy, w * 0.2f + 6 * sin(t), soft)
                p.color = 0xFFFFF6D5.toInt(); c.drawCircle(sx, sy, w * 0.07f, p)
            }
            "partly" -> {
                if (night) stars?.draw(c, now, tx, ty, scroll) else { p.color = 0xFFFFF6D5.toInt(); c.drawCircle(w * 0.72f - tx * w * 0.03f, h * 0.18f, w * 0.07f, p) }
                clouds(c, t, tx, 3, if (night) 0x55606C80 else 0xCCFFFFFF.toInt())
            }
            "cloudy", "rain", "drizzle", "storm", "snow" -> clouds(c, t, tx, 5, if (night || kind == "storm") 0x88303848.toInt() else 0x99E8ECF0.toInt())
            "fog" -> for (i in 0 until 5) {
                soft.color = 0x55FFFFFF
                val y = h * (0.3f + i * 0.14f); val x = (t * (10 + i * 4)) % (w * 0.6f) - w * 0.3f - tx * w * 0.04f
                c.drawRect(x - w * 0.2f, y, x + w * 1.4f, y + h * 0.06f, soft)
            }
        }
        // Teilchen
        if (drops.isNotEmpty()) {
            val wind = Weather.wind.coerceIn(0f, 60f) / 60f
            for (d in drops) {
                val depth = 0.3f + d.layer * 0.35f
                if (kind == "snow") {
                    d.y += d.speed * (1 + d.layer * 0.6f)
                    d.x += sin(t * 1.3f + d.len) * 0.8f + wind * 2
                    p.color = Color.WHITE; p.alpha = 130 + d.layer * 40
                    c.drawCircle(d.x - tx * w * 0.04f * depth, d.y - ty * h * 0.03f * depth, (2f + d.layer * 1.6f) * (w / 1080f), p)
                } else {
                    d.y += d.speed * (1 + d.layer * 0.4f); d.x += wind * d.speed * 0.4f
                    p.color = 0xFFCFD8E6.toInt(); p.alpha = 70 + d.layer * 45; p.strokeWidth = (1.2f + d.layer * 0.8f) * (w / 1080f)
                    val x = d.x - tx * w * 0.04f * depth
                    c.drawLine(x, d.y, x - wind * d.len * 0.4f, d.y - d.len, p)
                }
                if (d.y > h + 20) { d.y = -20f; d.x = Random.nextFloat() * w }
                if (d.x > w + 20) d.x = -20f
            }
        }
        if (kind == "storm") {
            if (flash == 0L && Random.nextInt(260) == 0) flash = now
            if (flash > 0) {
                val k = (now - flash) / 350f
                if (k > 1) flash = 0 else c.drawColor(Color.argb(((1 - k) * 150).toInt(), 230, 235, 255))
            }
        }
        // Landschaft im Vordergrund für Tiefe
        landscape?.let { l ->
            c.save(); c.translate(0f, h * 0.18f)
            l.drawRidgesOnly(c, tx, ty, scroll, night || kind == "storm")
            c.restore()
        }
    }

    private fun clouds(c: Canvas, t: Float, tx: Float, n: Int, color: Int) {
        soft.color = color
        for (i in 0 until n) {
            val cx = ((t * (6 + i * 2.5f) + i * 333) % (w * 1.8f)) - w * 0.4f - tx * w * (0.02f + i * 0.01f)
            val cy = h * (0.06f + i * 0.07f)
            c.drawOval(RectF(cx, cy, cx + w * 0.6f, cy + h * 0.07f), soft)
        }
    }

    override fun colors() = colorsOf(0xFF4A5566.toInt(), 0xFF2F7BD8.toInt(), 0xFFBFE0FA.toInt())
}

/** Nur die Berge der Landschaft zeichnen (Vordergrund der Wetter-Szene). */
fun LandscapeScene.drawRidgesOnly(c: Canvas, tx: Float, ty: Float, scroll: Float, dark: Boolean) {
    val w = c.width.toFloat(); val h = c.height.toFloat()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val cols = if (dark) intArrayOf(0xFF161C28.toInt(), 0xFF111621.toInt(), 0xFF0C1018.toInt(), 0xFF080B11.toInt())
    else intArrayOf(0xFF5E6F80.toInt(), 0xFF46566A.toInt(), 0xFF334152.toInt(), 0xFF222D3A.toInt())
    ridges.forEachIndexed { i, path ->
        paint.color = cols[i]
        val d = 0.02f + i * 0.035f
        c.save(); c.translate(-tx * w * d - scroll * w * d * 2, -ty * h * d * 0.6f); c.drawPath(path, paint); c.restore()
    }
}

/**
 * Aktuelles Wetter für die Wetter-Szene: Open-Meteo (Ort aus den Einstellungen, ohne Konto) oder ein Wetter-Element aus
 * Home Assistant (Adresse + langlebiger Zugangsschlüssel). Höchstens alle 30 Minuten.
 */
object Weather {
    @Volatile var kind = "clear"
    @Volatile var isDay = true
    @Volatile var wind = 0f
    @Volatile var lastFetch = 0L
    @Volatile private var fetching = false

    fun refreshIfOld(context: Context) {
        if (fetching || System.currentTimeMillis() - lastFetch < 30 * 60 * 1000) return
        fetching = true
        Thread {
            runCatching { fetch(context) }
            lastFetch = System.currentTimeMillis()
            fetching = false
        }.start()
    }

    fun forceRefresh(context: Context) { lastFetch = 0; refreshIfOld(context) }

    private fun get(url: String, auth: String? = null): String {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "Launchify")
        auth?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        return c.inputStream.use { it.readBytes().decodeToString() }
    }

    private fun fetch(context: Context) {
        Prefs.init(context)
        val s = Prefs.settings.value
        val haUrl = Ha.url(); val token = Prefs.string("ha_token")
        if (s.weatherSource == "ha" && haUrl != null && !token.isNullOrBlank() && s.haWeatherEntity.isNotBlank()) {
            val o = org.json.JSONObject(get("$haUrl/api/states/${s.haWeatherEntity}", token))
            val state = o.getString("state")
            kind = when (state) {
                "sunny" -> "clear"; "clear-night" -> "clear"; "partlycloudy" -> "partly"; "cloudy" -> "cloudy"
                "rainy" -> "rain"; "pouring" -> "rain"; "lightning", "lightning-rainy" -> "storm"
                "snowy", "snowy-rainy", "hail" -> "snow"; "fog" -> "fog"; else -> "cloudy"
            }
            wind = o.optJSONObject("attributes")?.optDouble("wind_speed", 0.0)?.toFloat() ?: 0f
            val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            isDay = state != "clear-night" && h in 7..18
            return
        }
        if (s.weatherLat == 0.0 && s.weatherLon == 0.0) return
        val o = org.json.JSONObject(get("https://api.open-meteo.com/v1/forecast?latitude=${s.weatherLat}&longitude=${s.weatherLon}&current=weather_code,is_day,wind_speed_10m"))
        val cur = o.getJSONObject("current")
        val code = cur.getInt("weather_code")
        kind = when (code) {
            0, 1 -> "clear"; 2 -> "partly"; 3 -> "cloudy"; 45, 48 -> "fog"
            in 51..57 -> "drizzle"; in 61..67, in 80..82 -> "rain"; in 71..77, 85, 86 -> "snow"; in 95..99 -> "storm"
            else -> "cloudy"
        }
        isDay = cur.optInt("is_day", 1) == 1
        wind = cur.optDouble("wind_speed_10m", 0.0).toFloat()
    }

    /** Ort suchen (Open-Meteo Geocoding): Name, Breite, Länge. */
    fun geocode(name: String): Triple<String, Double, Double>? {
        val o = org.json.JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=1&language=de&name=" + java.net.URLEncoder.encode(name, "UTF-8")))
        val r = o.optJSONArray("results")?.optJSONObject(0) ?: return null
        val label = listOfNotNull(r.optString("name"), r.optString("admin1").takeIf { it.isNotEmpty() }).joinToString(", ")
        return Triple(label, r.getDouble("latitude"), r.getDouble("longitude"))
    }

}
