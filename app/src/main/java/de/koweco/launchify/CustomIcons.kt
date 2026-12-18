package de.koweco.launchify

import android.content.ComponentName
import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.ConcurrentHashMap

/** Eigene Symbole aus „Bearbeiten“: aus einem Symbolpaket oder das Symbol einer anderen App. */
object CustomIcons {
    private val cache = ConcurrentHashMap<String, ImageBitmap>()

    fun pack(pkg: String, name: String) = "pack:$pkg/$name"
    fun app(key: String) = "app:$key"

    fun load(context: Context, spec: String): ImageBitmap? {
        cache[spec]?.let { return it }
        val px = (context.resources.displayMetrics.density * 72).toInt().coerceIn(96, 256)
        val bmp = when {
            spec.startsWith("pack:") -> {
                val body = spec.removePrefix("pack:")
                val pkg = body.substringBefore('/')
                val name = body.substringAfter('/')
                IconPacks.load(context, pkg, name)?.let { d -> Prefs.settings.value.let { st -> (if (st.reshapeLegacy) IconShapes.reshape(d, px, st.iconShape) else IconShapes.render(d, px, st.iconShape)).asImageBitmap() } }
            }
            spec.startsWith("app:") -> Apps.find(spec.removePrefix("app:"))?.let { Apps.icon(it) }
            else -> null
        } ?: return null
        cache[spec] = bmp
        return bmp
    }

    fun clear() = cache.clear()

    @Suppress("unused")
    fun componentOf(spec: String): ComponentName? = if (spec.startsWith("app:")) ComponentName.unflattenFromString(spec.removePrefix("app:")) else null
}
