package com.decenterads.sdk

import android.graphics.Rect
import android.view.View

/** Continuous on-screen time, measured by the clock rather than by counting timer ticks. */
internal class VisibleClock {
    private var sinceMs: Long? = null
    private var lastMs: Long? = null

    fun reset() {
        sinceMs = null
        lastMs = null
    }

    /** Call while the view is visible. Returns how long, in ms, it has been visible without a break. */
    fun tick(nowMs: Long = android.os.SystemClock.elapsedRealtime()): Long {
        val last = lastMs
        val since = sinceMs
        if (last != null && since != null && nowMs - last <= MAX_GAP_MS) {
            lastMs = nowMs
            return nowMs - since
        }
        sinceMs = nowMs
        lastMs = nowMs
        return 0
    }

    companion object {
        const val MAX_GAP_MS = 750L
    }
}

/** At least 50% of the view is on screen, in a window that has focus or is visible to the user. */
internal fun View.isHalfVisible(): Boolean {
    if (!isAttachedToWindow || !isShown || alpha < 0.01f || width <= 0 || height <= 0) return false
    if (windowVisibility != View.VISIBLE) return false
    val rect = Rect()
    if (!getGlobalVisibleRect(rect)) return false
    val visible = rect.width().toLong() * rect.height()
    return visible * 2 >= width.toLong() * height
}
