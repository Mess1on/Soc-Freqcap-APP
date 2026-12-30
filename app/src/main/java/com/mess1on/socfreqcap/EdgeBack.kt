// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.accessibility.AccessibilityManager
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import kotlin.math.abs

// Leave enough travel to drag back from a full preview without committing.
internal fun edgeProgress(distance: Float, slop: Int, width: Int): Float =
    ((distance - slop) / (width.coerceAtLeast(1) * .80f)).coerceIn(0f, 1f)

/** Some ColorOS builds send start/commit but only zero-valued progress frames.
 * Use a bounded thumb area, never the home gesture, and route through the same
 * dispatcher as system back so COUI, search and dialogs retain their priority. */
internal class EdgeBack(private val ui: MainActivity) {
    private val input = DirectNavigationEventInput()
    private val decor = ui.window.decorView
    private val slop = ViewConfiguration.get(ui).scaledTouchSlop
    private var enabled = false
    private var zones = emptyList<Rect>()
    private var down: MotionEvent? = null
    private var tracking = false
    private var side = 1
    private var generation = 0L
    private val supported = Build.VERSION.SDK_INT >= 34 &&
        listOf("OnePlus", "OPPO", "realme").any { it.equals(Build.BRAND, true) } &&
        runCatching { Settings.Global.getInt(ui.contentResolver, "enable_back_animation", -1) != 1 }
            .getOrDefault(true)

    fun update(requested: Boolean) {
        if (!supported || Build.VERSION.SDK_INT < 34) return
        val insets = decor.rootWindowInsets
        val gestures = insets?.getInsets(WindowInsets.Type.systemGestures())
        val available = requested && gestures != null && gestures.left > 0 && gestures.right > 0 &&
            !insets.isVisible(WindowInsets.Type.ime()) &&
            ui.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled != true
        if (available != enabled) {
            // A vendor key may be hidden from normal applications. Honour explicit opt-out.
            if (available && runCatching {
                Settings.Secure.getInt(ui.contentResolver, "oplus_third_part_apps_predictive_back", -1) == 0
            }.getOrDefault(false)) return
            enabled = available
            if (enabled) ui.navigationEventDispatcher.addInput(input) else {
                cancel()
                ui.navigationEventDispatcher.removeInput(input)
            }
        }
        val w = decor.width
        val h = decor.height
        val next = if (!enabled || gestures == null || w == 0 || h == 0) emptyList() else {
            val half = minOf(ui.dp(100), h / 4)
            val center = (h * .55f).toInt()
            val edge = minOf(ui.dp(19), gestures.left, gestures.right)
            listOf(Rect(0, center - half, edge, center + half), Rect(w - edge, center - half, w, center + half))
        }
        if (zones != next) {
            zones = next
            ui.window.systemGestureExclusionRects = next
        }
    }

    fun cancel() {
        down?.recycle()
        down = null
        if (tracking) {
            tracking = false
            input.backCancelled()
        }
    }

    fun dispatch(e: MotionEvent): Boolean {
        if (!enabled || Build.VERSION.SDK_INT < 34) return false
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            cancel()
            if (ui.busy || ui.couiHost?.showing == true || !ui.motion || ui.sliderGate.active ||
                !e.isFromSource(android.view.InputDevice.SOURCE_TOUCHSCREEN) ||
                decor.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true ||
                zones.none { it.contains(e.x.toInt(), e.y.toInt()) }) return false
            side = if (e.x < decor.width / 2f) 1 else -1
            generation = ui.epoch
            down = MotionEvent.obtain(e)
            return false
        }
        val start = down ?: return false
        if (e.actionMasked == MotionEvent.ACTION_CANCEL || e.pointerCount != 1 || generation != ui.epoch ||
            ui.busy || ui.sliderGate.active || ui.couiHost?.showing == true) {
            val consumed = tracking
            cancel()
            return consumed
        }
        val distance = (e.x - start.x) * side
        val vertical = abs(e.y - start.y)
        val edge = if (side > 0) NavigationEvent.EDGE_LEFT else NavigationEvent.EDGE_RIGHT
        if (!tracking) {
            if (e.actionMasked == MotionEvent.ACTION_UP || vertical > slop && vertical >= distance || distance < -slop) {
                cancel()
                return false
            }
            if (distance <= slop || distance <= vertical * 1.4f) return false
            val cancelTouch = MotionEvent.obtain(e)
            cancelTouch.action = MotionEvent.ACTION_CANCEL
            ui.cancelChildTouch(cancelTouch)
            cancelTouch.recycle()
            if (down !== start || ui.epoch != generation) return true
            tracking = true
            input.backStarted(NavigationEvent(edge, 0f, start.x, start.y, start.eventTime))
        }
        val progress = edgeProgress(distance, slop, decor.width)
        input.backProgressed(NavigationEvent(edge, progress, e.x, e.y, e.eventTime))
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val commit = distance >= ui.dp(56) || (distance >= ui.dp(24) && e.eventTime - start.eventTime < 180)
            tracking = false
            down = null
            start.recycle()
            if (commit) input.backCompleted() else input.backCancelled()
        }
        return true
    }
}
