package de.koweco.launchify

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.drawable.toBitmap

/** Symbolformen für adaptive App-Symbole (wie Nova „Symbolform“). */
object IconShapes {
    val ALL = listOf(
        "system" to "Wie das System",
        "circle" to "Kreis",
        "squircle" to "Squircle",
        "rounded" to "Abgerundetes Quadrat",
        "square" to "Quadrat",
        "teardrop" to "Tropfen",
    )

    fun path(shape: String, size: Float): Path? {
        val p = Path()
        val r = RectF(0f, 0f, size, size)
        when (shape) {
            "circle" -> p.addOval(r, Path.Direction.CW)
            "rounded" -> p.addRoundRect(r, size * 0.22f, size * 0.22f, Path.Direction.CW)
            "square" -> p.addRoundRect(r, size * 0.06f, size * 0.06f, Path.Direction.CW)
            "teardrop" -> {
                val c = size * 0.5f
                p.addRoundRect(r, floatArrayOf(c, c, c, c, size * 0.12f, size * 0.12f, c, c), Path.Direction.CW)
            }
            "squircle" -> {
                // Superellipse (n = 5)
                val n = 5.0
                val c = size / 2.0
                for (i in 0..360 step 3) {
                    val t = Math.toRadians(i.toDouble())
                    val ct = Math.cos(t); val st = Math.sin(t)
                    val x = c + c * Math.signum(ct) * Math.pow(Math.abs(ct), 2.0 / n)
                    val y = c + c * Math.signum(st) * Math.pow(Math.abs(st), 2.0 / n)
                    if (i == 0) p.moveTo(x.toFloat(), y.toFloat()) else p.lineTo(x.toFloat(), y.toFloat())
                }
                p.close()
            }
            else -> return null
        }
        return p
    }

    /** Adaptives Symbol selbst in der gewählten Form zeichnen; andere Symbole unverändert. */
    fun render(drawable: Drawable, px: Int, shape: String): Bitmap {
        val clip = if (drawable is AdaptiveIconDrawable) path(shape, px.toFloat()) else null
        if (clip == null) return drawable.toBitmap(px, px, Bitmap.Config.ARGB_8888)
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.clipPath(clip)
        // Ebenen sind 108 dp groß, sichtbar sind die inneren 72 dp -> um 1/6 nach außen versetzt zeichnen
        val inset = px / 4
        val adaptive = drawable as AdaptiveIconDrawable
        listOfNotNull(adaptive.background, adaptive.foreground).forEach { layer ->
            layer.setBounds(-inset, -inset, px + inset, px + inset)
            layer.draw(canvas)
        }
        return bmp
    }

    /**
     * Umriss der gewählten Form. „Wie das System“ = abgerundetes Quadrat (passend zu Symbolpaketen); die
     * Android-Grundmaske ist auf dem Pixel ein Kreis und machte sonst alle Symbole rund.
     */
    private fun clipFor(shape: String, px: Int): Path? = path(if (shape == "system") "rounded" else shape, px.toFloat())

    /** Wie groß muss ein Kreis (Durchmesser relativ zur Symbolgröße) sein, damit er die Form ganz abdeckt? */
    private fun coverFactor(clip: Path, px: Int): Float {
        val m = android.graphics.PathMeasure(clip, true)
        val pos = FloatArray(2)
        var max = 0f
        val c = px / 2f
        do {
            val len = m.length
            var d = 0f
            while (d <= len) {
                m.getPosTan(d, pos, null)
                max = maxOf(max, Math.hypot((pos[0] - c).toDouble(), (pos[1] - c).toDouble()).toFloat())
                d += len / 120f
            }
        } while (m.nextContour())
        return (2 * max / px).coerceIn(1f, 1.5f)
    }

    /**
     * Nicht-adaptives Symbol (ältere Apps, Symbolpakete, Kontaktfotos von Verknüpfungen) in die gewählte Form bringen:
     * - rundes Symbol -> so weit vergrößert, dass es die Form ganz ausfüllt
     * - bereits eckiges/abgerundetes Symbol -> auf volle Größe und in die Form geschnitten
     * - freistehendes Motiv (durchsichtiger Rand) -> verkleinert auf eine helle Fläche in der Form
     */
    fun reshape(drawable: Drawable, px: Int, shape: String): Bitmap {
        if (drawable is AdaptiveIconDrawable) return render(drawable, px, if (shape == "system") "rounded" else shape)
        val src = drawable.toBitmap(px, px, Bitmap.Config.ARGB_8888)
        val clip = clipFor(shape, px) ?: return src
        // sichtbarer Bereich des Motivs
        var l = px; var t = px; var r = -1; var b = -1
        val row = IntArray(px)
        for (y in 0 until px) {
            src.getPixels(row, 0, px, 0, y, px, 1)
            for (x in 0 until px) if (android.graphics.Color.alpha(row[x]) > 40) {
                if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y
            }
        }
        if (r < l || b < t) return src
        val bw = r - l + 1; val bh = b - t + 1
        fun opaque(fx: Float, fy: Float) = android.graphics.Color.alpha(src.getPixel((l + fx * (bw - 1)).toInt(), (t + fy * (bh - 1)).toInt())) > 200
        val square = bw > px * 0.6f && kotlin.math.abs(bw - bh) < px * 0.08f
        val edges = listOf(opaque(0.5f, 0.02f), opaque(0.5f, 0.98f), opaque(0.02f, 0.5f), opaque(0.98f, 0.5f)).count { it } >= 3
        val corners = listOf(opaque(0.03f, 0.03f), opaque(0.97f, 0.03f), opaque(0.03f, 0.97f), opaque(0.97f, 0.97f)).count { it }
        val diag = listOf(opaque(0.1f, 0.1f), opaque(0.9f, 0.1f), opaque(0.1f, 0.9f), opaque(0.9f, 0.9f)).count { it }
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.clipPath(clip)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)
        val from = android.graphics.Rect(l, t, r + 1, b + 1)
        fun draw(size: Float) {
            val off = (px - size) / 2
            c.drawBitmap(src, from, RectF(off, off, off + size, off + size), paint)
        }
        when {
            // volle Fläche (eckig bzw. abgerundet): auf ganze Größe ziehen
            square && edges && (corners >= 3 || diag >= 3) -> draw(px.toFloat())
            // Kreis: so groß, dass er die Form abdeckt
            square && edges -> draw(px * coverFactor(clip, px))
            // freistehendes Motiv: helle Fläche, Motiv verkleinert in die Mitte
            else -> {
                c.drawColor(android.graphics.Color.WHITE)
                val k = px * 0.66f / maxOf(bw, bh)
                val w = bw * k; val h = bh * k
                c.drawBitmap(src, from, RectF((px - w) / 2, (px - h) / 2, (px + w) / 2, (px + h) / 2), paint)
            }
        }
        return out
    }
}
