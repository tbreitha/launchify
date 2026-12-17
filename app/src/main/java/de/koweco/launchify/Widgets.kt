package de.koweco.launchify

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.Bundle
import android.util.SizeF

/** Widgets: ein AppWidgetHost für den ganzen Launcher. */
object Widgets {
    private const val HOST_ID = 4711
    lateinit var host: AppWidgetHost
        private set
    lateinit var manager: AppWidgetManager
        private set

    fun init(context: Context) {
        if (::host.isInitialized) return
        val app = context.applicationContext
        manager = AppWidgetManager.getInstance(app)
        host = object : AppWidgetHost(app, HOST_ID) {
            override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
                LongPressHostView(context)
        }
    }

    fun providers(context: Context): List<AppWidgetProviderInfo> =
        manager.installedProviders
            .sortedWith(compareBy({ it.loadLabel(context.packageManager).lowercase() }))

    fun info(id: Int): AppWidgetProviderInfo? = manager.getAppWidgetInfo(id)

    fun delete(id: Int) = runCatching { host.deleteAppWidgetId(id) }

    /** Größe in Zellen aus den Mindestmaßen des Widgets. */
    fun cellSpan(context: Context, info: AppWidgetProviderInfo, cellW: Float, cellH: Float): Pair<Int, Int> {
        if (info.targetCellWidth > 0 && info.targetCellHeight > 0) return info.targetCellWidth to info.targetCellHeight
        val d = context.resources.displayMetrics.density
        val w = info.minWidth / d
        val h = info.minHeight / d
        return maxOf(1, kotlin.math.ceil(w / cellW).toInt()) to maxOf(1, kotlin.math.ceil(h / cellH).toInt())
    }

    fun updateSize(view: AppWidgetHostView, widthDp: Float, heightDp: Float) {
        runCatching {
            view.updateAppWidgetSize(Bundle(), listOf(SizeF(widthDp, heightDp)))
        }
    }

    /** Host-Ansicht der Widgets (langes Drücken erkennt der Startbildschirm selbst, siehe widgetLongPress). */
    class LongPressHostView(context: Context) : AppWidgetHostView(context)
}
