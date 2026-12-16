package com.decenterads.sdk

import android.content.Context
import android.view.View
import android.widget.FrameLayout

/** The parts of a native ad. The app lays them out in its own design and must mark it as an ad. */
class NativeAssets internal constructor(
    val title: String,
    val body: String?,
    val callToAction: String?,
    val sponsoredBy: String?,
    val imageUrl: String?,
    val iconUrl: String?,
    /** AdChoices / privacy page of the buyer; show a link to it when set. */
    val privacyUrl: String?,
)

interface NativeAdListener {
    fun onLoaded(ad: NativeAd) {}
    fun onFailed(ad: NativeAd, error: AdError) {}
    fun onImpression(ad: NativeAd) {}
    fun onClicked(ad: NativeAd) {}
}

/** [load], read [assets] in onLoaded, fill your view, then [register]. */
class NativeAd(context: Context, val placementId: String) {
    private val appContext = context.applicationContext
    var listener: NativeAdListener? = null
    var assets: NativeAssets? = null
        private set

    private var response: AdResponse? = null
    private var isLoading = false
    private var view: View? = null
    private var infoButton: AdInfoButton? = null
    private val clock = VisibleClock()
    private var impressionRecorded = false
    private var clickRecorded = false
    private val ticker = object : Runnable {
        override fun run() {
            if (onTick()) Net.main.postDelayed(this, TICK_MS)
        }
    }
    // the ticker runs only while the view is on screen, so a closed screen is not kept in memory
    private val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            Net.main.removeCallbacks(ticker)
            if (!impressionRecorded) Net.main.postDelayed(ticker, TICK_MS)
        }

        override fun onViewDetachedFromWindow(v: View) {
            Net.main.removeCallbacks(ticker)
            clock.reset()
        }
    }

    fun load() {
        if (isLoading) return
        isLoading = true
        unregister()
        AdClient.loadAd(placementId, "native") { result ->
            isLoading = false
            when (result) {
                is Result.Ok -> {
                    val r = result.value
                    val n = r.ad.native ?: return@loadAd listener?.onFailed(this, AdError.BadResponse(200)) ?: Unit
                    response = r
                    impressionRecorded = false
                    clickRecorded = false
                    assets = NativeAssets(n.title, n.body, n.callToAction, n.sponsoredBy, n.imageUrl, n.iconUrl, n.privacyUrl)
                    listener?.onLoaded(this)
                }
                is Result.Fail -> {
                    DecenterAds.log("native failed: ${result.error}")
                    listener?.onFailed(this, result.error)
                }
            }
        }
    }

    /** "Why this ad?" data. [register] adds an info button to the ad view (when it is a FrameLayout) that opens it. */
    val adInfo: AdInfo? get() = response?.info

    /** Opens "Why this ad?" yourself, e.g. from your own AdChoices button. */
    fun presentAdInfo(from: View) {
        AdInfoDialog.show(from.context.activity(), response?.info, placementId) { load() }
    }

    /** Call once the view shows this ad. */
    fun register(view: View) {
        unregister()
        this.view = view
        if (response?.info != null && view is FrameLayout) {
            infoButton = AdInfoButton(view.context).also {
                it.setOnClickListener { presentAdInfo(view) }
                it.pin(view)
            }
        }
        view.setOnClickListener { onClick(it) }
        view.isFocusable = true
        view.addOnAttachStateChangeListener(attachListener)
        if (view.isAttachedToWindow) Net.main.postDelayed(ticker, TICK_MS)
    }

    /** Call when the view is reused for something else. */
    fun unregister() {
        Net.main.removeCallbacks(ticker)
        view?.removeOnAttachStateChangeListener(attachListener)
        view?.setOnClickListener(null)
        infoButton?.let { (it.parent as? FrameLayout)?.removeView(it) }
        infoButton = null
        view = null
        clock.reset()
    }

    /** false: stop ticking */
    private fun onTick(): Boolean {
        val v = view ?: return false
        val r = response ?: return false
        if (impressionRecorded) return false
        if (!v.isHalfVisible() || !v.hasWindowFocus()) {
            clock.reset()
            return true
        }
        if (clock.tick() < REQUIRED_VISIBLE_MS) return true
        impressionRecorded = true
        AdClient.fire(r.ad.native?.impressionTrackers, "native impression")
        AdClient.fire(r.trackers.win, "win")
        AdClient.fire(r.trackers.billing, "billing")
        AdClient.fire(r.trackers.impression, "impression")
        listener?.onImpression(this)
        return false
    }

    private fun onClick(v: View) {
        val r = response ?: return
        val link = r.ad.native?.link ?: return
        if (!clickRecorded) {
            clickRecorded = true
            AdClient.fire(r.ad.native?.linkTrackers, "native click")
            AdClient.fire(r.trackers.click, "click")
            listener?.onClicked(this)
        }
        ClickRouter.open(v.context, link)
    }

    private companion object {
        const val TICK_MS = 250L
        const val REQUIRED_VISIBLE_MS = 1000L
    }
}
