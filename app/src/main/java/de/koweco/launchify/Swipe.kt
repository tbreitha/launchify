package de.koweco.launchify

import android.app.Activity
import android.appwidget.AppWidgetHostView
import android.graphics.Rect
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import kotlin.math.abs

/**
 * Senkrechtes Wischen auf dem Startbildschirm, erkannt ganz oben in der Activity – bevor Seiten-Pager oder Widgets
 * den Wisch bekommen. Überwiegend senkrecht (> 45°) = Schublade/Geste, überwiegend waagerecht = Seitenwechsel.
 * Kann ein Widget unter dem Finger in diese Richtung selbst scrollen (z. B. Kalenderliste), scrollt das Widget.
 */
class VerticalSwipe(activity: Activity) {
    interface Handler {
        fun enabled(): Boolean
        fun start(up: Boolean)
        /** [total] = Strecke seit dem Aufsetzen (negativ = nach oben). */
        fun move(total: Float)
        /** [velocity] in px/s (negativ = nach oben). */
        fun end(total: Float, velocity: Float)
    }

    var handler: Handler? = null
    private val slop = ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
    private val longPress = ViewConfiguration.getLongPressTimeout().toLong()
    private val root: () -> View = { activity.window.decorView }
    private var state = IDLE
    private var downX = 0f
    private var downY = 0f
    private var widgetCanUp = false
    private var widgetCanDown = false
    private var tracker: VelocityTracker? = null

    fun dispatch(ev: MotionEvent, pass: (MotionEvent) -> Boolean): Boolean {
        val h = handler
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                state = if (h != null && h.enabled()) UNDECIDED else OTHER
                downX = ev.rawX; downY = ev.rawY
                tracker?.recycle(); tracker = VelocityTracker.obtain()
                if (state == UNDECIDED) scrollableUnder(ev.rawX.toInt(), ev.rawY.toInt())
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (state == UNDECIDED) state = OTHER
        }
        tracker?.addMovement(ev)
        if (state == MINE && h != null) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> h.move(ev.rawY - downY)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val v = tracker?.let { it.computeCurrentVelocity(1000); it.yVelocity } ?: 0f
                    h.end(ev.rawY - downY, if (ev.actionMasked == MotionEvent.ACTION_CANCEL) 0f else v)
                    state = IDLE
                }
            }
            return true
        }
        // Finger lag länger still (Langdruck -> Ziehen/Menü) oder Ziehen läuft schon: kein Wisch mehr
        if (state == UNDECIDED && ev.actionMasked == MotionEvent.ACTION_MOVE &&
            (h == null || !h.enabled() || ev.eventTime - ev.downTime >= longPress)
        ) state = OTHER
        if (state == UNDECIDED && ev.actionMasked == MotionEvent.ACTION_MOVE && h != null) {
            val dx = ev.rawX - downX
            val dy = ev.rawY - downY
            if (abs(dy) > slop && abs(dy) > abs(dx)) {
                val up = dy < 0
                if (if (up) widgetCanDown else widgetCanUp) state = OTHER
                else {
                    state = MINE
                    // Pager/Widgets bekommen einen Abbruch, ab jetzt gehört der Wisch der Schublade/Geste
                    val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                    pass(cancel); cancel.recycle()
                    h.start(up)
                    h.move(dy)
                    return true
                }
            } else if (abs(dx) > slop) state = OTHER
        }
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) state = IDLE
        return pass(ev)
    }

    /** Kann ein Widget-Inhalt unter (x, y) senkrecht scrollen? */
    private fun scrollableUnder(x: Int, y: Int) {
        widgetCanUp = false; widgetCanDown = false
        val r = Rect()
        fun walk(v: View, inWidget: Boolean) {
            if (v.visibility != View.VISIBLE || !v.getGlobalVisibleRect(r) || !r.contains(x, y)) return
            val w = inWidget || v is AppWidgetHostView
            // Nur echte Listen zählen – Textfelder melden „kann scrollen“, sobald der Text etwas zu hoch ist
            if (w && (v is android.widget.AbsListView || v is android.widget.ScrollView)) {
                if (v.canScrollVertically(-1)) widgetCanUp = true
                if (v.canScrollVertically(1)) widgetCanDown = true
            }
            // Kartenstapel (StackView) blättern selbst nach oben/unten
            if (w && v is android.widget.AdapterViewAnimator) { widgetCanUp = true; widgetCanDown = true }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), w)
        }
        runCatching { walk(root(), false) }
    }

    private companion object {
        const val IDLE = 0
        const val UNDECIDED = 1
        const val MINE = 2
        const val OTHER = 3
    }
}
