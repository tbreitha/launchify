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
     * Fertiges (oft rundes) Bild in die Symbolform bringen – z. B. Kontaktfotos von Verknüpfungen. Ein rundes Bild wird
     * so vergrößert, dass es die Form ganz füllt. Bei „Wie das System“ abgerundetes Quadrat wie die übrigen Symbole.
     */
    fun reshape(drawable: Drawable, px: Int, shape: String): Bitmap {
        if (drawable is AdaptiveIconDrawable) return render(drawable, px, if (shape == "system") "rounded" else shape)
        val src = drawable.toBitmap(px, px, Bitmap.Config.ARGB_8888)
        val clip = path(if (shape == "system") "rounded" else shape, px.toFloat()) ?: return src
        // Ecken durchsichtig -> rundes Bild: um √2 vergrößern, damit das Motiv die Form ausfüllt
        val inset = (px * 0.06f).toInt()
        val corners = listOf(src.getPixel(inset, inset), src.getPixel(px - 1 - inset, inset), src.getPixel(inset, px - 1 - inset), src.getPixel(px - 1 - inset, px - 1 - inset))
        val round = corners.all { android.graphics.Color.alpha(it) < 40 }
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.clipPath(clip)
        val scale = if (round) 1.42f else 1f
        val size = px * scale
        val off = (px - size) / 2
        c.drawBitmap(src, null, RectF(off, off, off + size, off + size), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG))
        return out
    }
}
