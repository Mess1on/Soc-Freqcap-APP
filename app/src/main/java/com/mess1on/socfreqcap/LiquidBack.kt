// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.graphics.Bitmap
import android.os.Build
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import kotlin.math.min

/** Never redraw a detached page or its glass shaders onto a software canvas. */
internal class LiquidBack(private val ui: MainActivity) : OnBackPressedCallback(false) {
    // A detail and its inner editor can each have a distinct return destination.
    private val frames = linkedMapOf<String, Bitmap>()
    var committing = false
        private set
    private var underlay: ImageView? = null
    private var moving: View? = null
    private var epoch = -1L
    private var sign = 1f
    private var receivedProgress = false
    private var captureId = 0L

    fun remember(source: String, destination: String?) {
        if (destination == null) return clear()
        if (source != destination) {
            frames.keys.retainAll(setOf(destination, ui.history.first().route))
            return
        }
        reset()
        frames.keys.retainAll(setOf(ui.history.first().route, "apps"))
        frames.remove(source)
        val view = ui.container
        if (Build.VERSION.SDK_INT < 34 || !view.isLaidOut || ui.isLowRam() || ui.busy ||
            view.width < 2 || view.height < 2 || !view.isAttachedToWindow) return
        // Downsample only the transient underlay, never the live glass surface.
        val scale = min(.75f, 1600f / maxOf(view.width, view.height))
        val copy = Bitmap.createBitmap((view.width * scale).toInt().coerceAtLeast(1),
            (view.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val id = ++captureId
        try {
            PixelCopy.request(ui.window, copy, { status ->
                if (id == captureId && status == PixelCopy.SUCCESS && !ui.isDestroyed) {
                    frames[source] = copy
                    while (frames.size > 3) frames.remove(frames.keys.first())
                }
            }, ui.main)
        } catch (_: IllegalArgumentException) { frames.remove(source) }
    }

    fun popped(route: String) {
        captureId++
        frames.remove(route)
        if (ui.previewTarget == null) frames.clear()
    }

    override fun handleOnBackStarted(backEvent: BackEventCompat) {
        reset()
        epoch = ui.epoch
        if (!ui.started || !ui.motion || ui.modal?.isShowing == true || ui.busy || ui.coui || ui.localBackGuard) return
        val view = ui.container
        val host = view.parent as? ViewGroup ?: return
        ui.page.animate().cancel()
        ui.page.translationX = 0f
        sign = if (backEvent.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
        moving = view
        ui.previewTarget?.let(frames::get)?.let { image ->
            underlay = ImageView(ui).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                scaleType = ImageView.ScaleType.FIT_XY
                setImageBitmap(image)
                host.addView(this, host.indexOfChild(view), ViewGroup.LayoutParams(-1, -1))
            }
        }
        // Some system gestures only deliver a start and a final decision.
        view.postDelayed(peek, 80)
    }

    private val peek = Runnable {
        if (!receivedProgress && ui.epoch == epoch) moving?.let { view ->
            // A long hold can reveal the target even when the ROM supplies no progress.
            val travel = if (underlay != null) view.width.toFloat() else ui.dp(36).toFloat()
            view.animate().translationX(sign * travel).setDuration(550).start()
        }
    }

    override fun handleOnBackProgressed(backEvent: BackEventCompat) {
        val view = moving ?: return
        if (epoch != ui.epoch || !ui.motion) return reset()
        val p = backEvent.progress.coerceIn(0f, 1f)
        if (p == 0f && !receivedProgress) return
        if (!receivedProgress) {
            receivedProgress = true
            view.removeCallbacks(peek)
            view.animate().cancel()
        }
        // Never slide off into an empty window when there is no usable parent image.
        val travel = if (underlay != null) view.width.toFloat() else ui.dp(36).toFloat()
        view.translationX = sign * travel * p
        view.scaleX = 1f - .06f * p * (1f - p)
        view.scaleY = view.scaleX
        view.alpha = if (underlay == null) 1f - .35f * p else 1f
        underlay?.apply {
            translationX = -sign * width * .08f * (1f - p)
            alpha = .72f + .28f * p
        }
    }

    override fun handleOnBackCancelled() {
        val view = moving ?: return reset()
        view.removeCallbacks(peek)
        view.animate().cancel()
        view.animate().translationX(0f).scaleX(1f).scaleY(1f).alpha(1f).setDuration(140)
            .withEndAction { reset() }.start()
    }

    override fun handleOnBackPressed() {
        val valid = epoch == -1L || epoch == ui.epoch
        committing = moving != null && underlay != null
        reset()
        try {
            if (valid && isEnabled && ui.started && !ui.isFinishing && !ui.isDestroyed) ui.back()
        } finally {
            committing = false
        }
    }

    fun reset() {
        epoch = -1L
        receivedProgress = false
        moving?.apply {
            removeCallbacks(peek)
            animate().cancel()
            translationX = 0f
            scaleX = 1f
            scaleY = 1f
            alpha = 1f
        }
        moving = null
        underlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
        underlay = null
    }

    fun clear() {
        reset()
        captureId++
        frames.clear()
    }
}
