package com.decenterads.sdk

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.window.OnBackInvokedDispatcher

/** Shows an ad over the whole screen. */
class AdActivity : Activity() {
    internal class Session(
        val adView: AdWebView,
        val closeDelaySec: Int,
        /** fixed-size creative in dp, centered and scaled to the screen; 0: the ad fills the screen (expanded MRAID) */
        val creativeW: Int,
        val creativeH: Int,
        val info: AdInfo?,
        val placementId: String,
        val onAppear: () -> Unit = {},
        val onClose: () -> Unit = {},
        val onReported: () -> Unit = {},
    )

    private var session: Session? = null
    private lateinit var closeButton: android.widget.TextView
    private var remaining = 0
    private var appeared = false
    private var closed = false
    private val countdown = object : Runnable {
        override fun run() {
            remaining--
            updateCloseButton()
            if (remaining > 0) Net.main.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val s = pending
        pending = null
        if (s == null) {
            finish()
            return
        }
        session = s
        current = this
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        (s.adView.parent as? ViewGroup)?.removeView(s.adView)
        root.addView(s.adView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // TV: a creative cannot be tapped, so it must not take the D-pad focus from the buttons
        if (Tv.isTv(this)) s.adView.isFocusable = false
        if (s.creativeW > 0 && s.creativeH > 0) {
            root.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> fitCreative(v, s) }
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(adLabel(this@AdActivity))
            if (s.info != null) {
                addView(AdInfoButton(this@AdActivity).apply { setOnClickListener { showInfo() } },
                    LinearLayout.LayoutParams(dp(40), dp(40)).apply { leftMargin = dp(6) })
            }
        }
        root.addView(bar, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(12), dp(14), 0, 0) })

        closeButton = roundButton(this, "✕").apply {
            contentDescription = SdkText.t("close")
            setOnClickListener { if (remaining <= 0) close() }
        }
        root.addView(closeButton, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(12), dp(12), 0) })
        root.setOnApplyWindowInsetsListener { v, insets -> padForCutout(v, insets) }
        setContentView(root)

        remaining = minOf(maxOf(s.closeDelaySec, 0), MAX_CLOSE_DELAY_SEC)
        updateCloseButton()
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { if (remaining <= 0) close() }
        }
    }

    private fun padForCutout(v: View, insets: WindowInsets): WindowInsets {
        val cutout = if (Build.VERSION.SDK_INT >= 28) insets.displayCutout else null
        v.setPadding(cutout?.safeInsetLeft ?: 0, cutout?.safeInsetTop ?: 0, cutout?.safeInsetRight ?: 0, cutout?.safeInsetBottom ?: 0)
        return insets
    }

    /** Scales the fixed-size creative to the screen, keeping its proportions. */
    private fun fitCreative(root: View, s: Session) {
        val w = root.width - root.paddingLeft - root.paddingRight
        val h = root.height - root.paddingTop - root.paddingBottom
        if (w <= 0 || h <= 0) return
        val cw = dp(s.creativeW)
        val ch = dp(s.creativeH)
        val scale = minOf(w.toFloat() / cw, h.toFloat() / ch)
        val lp = s.adView.layoutParams as FrameLayout.LayoutParams
        if (lp.width != cw || lp.height != ch || lp.gravity != Gravity.CENTER) {
            lp.width = cw
            lp.height = ch
            lp.gravity = Gravity.CENTER
            s.adView.post { s.adView.layoutParams = lp }
        }
        s.adView.scaleX = scale
        s.adView.scaleY = scale
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !appeared) {
            appeared = true
            session?.onAppear?.invoke()
            if (remaining > 0) Net.main.postDelayed(countdown, 1000)
        }
    }

    private fun updateCloseButton() {
        val ready = remaining <= 0
        closeButton.text = if (ready) "✕" else remaining.toString()
        closeButton.alpha = if (ready) 1f else 0.85f
        if (ready && Tv.isTv(this)) closeButton.requestFocus()
    }

    private fun showInfo() {
        val s = session ?: return
        AdInfoDialog.show(this, s.info, s.placementId) {
            close()
            s.onReported()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (remaining <= 0) close()
    }

    /** Also called for mraid.close(). */
    internal fun close() {
        if (closed) return
        closed = true
        Net.main.removeCallbacks(countdown)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        Net.main.removeCallbacks(countdown)
        if (current === this) current = null
        val s = session ?: return
        session = null
        (s.adView.parent as? ViewGroup)?.removeView(s.adView)
        s.onClose()
    }

    internal companion object {
        const val MAX_CLOSE_DELAY_SEC = 5
        private var pending: Session? = null
        private var current: AdActivity? = null

        fun show(from: Activity, session: Session) {
            pending = session
            from.startActivity(Intent(from, AdActivity::class.java))
            @Suppress("DEPRECATION")
            from.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }

        fun closeCurrent() {
            current?.close()
        }
    }
}
