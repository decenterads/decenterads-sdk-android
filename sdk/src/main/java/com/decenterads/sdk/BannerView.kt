package com.decenterads.sdk

import android.annotation.SuppressLint
import android.content.Context
import android.widget.FrameLayout

/** Banner size in dp. */
data class BannerSize(val width: Int, val height: Int) {
    companion object {
        @JvmField val BANNER_320x50 = BannerSize(320, 50)
        @JvmField val MREC_300x250 = BannerSize(300, 250)
        @JvmField val LEADERBOARD_728x90 = BannerSize(728, 90)
    }
}

interface BannerListener {
    fun onLoaded(banner: BannerView) {}
    fun onFailed(banner: BannerView, error: AdError) {}
    fun onImpression(banner: BannerView) {}
    fun onClicked(banner: BannerView) {}
}

/** Banner. */
@SuppressLint("ViewConstructor")
class BannerView @JvmOverloads constructor(
    context: Context,
    val placementId: String,
    val size: BannerSize = BannerSize.BANNER_320x50,
) : FrameLayout(context) {
    var listener: BannerListener? = null

    /** Seconds of visible time between ads, 30 or more. 0 turns refresh off. A refresh set in the SSP admin wins. */
    var refreshIntervalSec: Int = 30
        set(value) {
            field = if (value > 0) maxOf(value, MIN_REFRESH_SEC) else 0
        }

    private var adView = AdWebView(context, "inline")
    private val infoButton = AdInfoButton(context)
    private var current: AdResponse? = null
    private var impressionRecorded = false
    private var isLoading = false
    private var loadRequested = false
    private var destroyed = false
    private var rendered = false
    private var expanded = false
    private val clock = VisibleClock()
    private var sinceImpressionMs = 0L
    private val ticker = object : Runnable {
        override fun run() {
            onTick()
            Net.main.postDelayed(this, TICK_MS)
        }
    }

    /** WebView events, kept off the public API */
    private val webListener = object : AdWebViewListener {
        override fun onAdRendered(view: AdWebView) = this@BannerView.onAdRendered(view)
        override fun onAdFailed(view: AdWebView) = this@BannerView.onAdFailed(view)
        override fun onAdClicked(view: AdWebView) = this@BannerView.onAdClicked(view)
        override fun onAdRequestsClose(view: AdWebView) = this@BannerView.onAdRequestsClose(view)
        override fun onAdRequestsExpand(view: AdWebView) = this@BannerView.onAdRequestsExpand(view)
    }

    init {
        adView.listener = webListener
        attachAdView()
        infoButton.visibility = GONE
        infoButton.setOnClickListener { presentAdInfo() }
        infoButton.pin(this)
    }

    /** "Why this ad?" for the ad on screen. */
    val adInfo: AdInfo? get() = current?.info

    /** Opens "Why this ad?" yourself (the banner's own info button does the same). */
    fun presentAdInfo() {
        AdInfoDialog.show(context.activity(), current?.info, placementId) { load() }
    }

    internal val effectiveRefreshSec: Int
        get() {
            val remote = RemoteConfigStore.current.bannerRefreshSec(placementId) ?: return refreshIntervalSec
            return if (remote > 0) maxOf(remote, MIN_REFRESH_SEC) else 0
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(context.dp(size.width), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(context.dp(size.height), MeasureSpec.EXACTLY),
        )
    }

    private fun attachAdView() {
        (adView.parent as? FrameLayout)?.removeView(adView)
        addView(adView, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** Requests a new ad. Calls the listener with onLoaded or onFailed. */
    fun load() {
        if (destroyed || isLoading || expanded) return
        loadRequested = true
        isLoading = true
        AdClient.loadAd(placementId, "banner", size.width, size.height) { result ->
            isLoading = false
            if (destroyed) return@loadAd
            when (result) {
                is Result.Ok -> {
                    val response = result.value
                    if (response.ad.html == null) {
                        listener?.onFailed(this, AdError.BadResponse(200))
                        return@loadAd
                    }
                    current = response
                    infoButton.visibility = if (response.info != null) VISIBLE else GONE
                    resetCounters()
                    adView.clickTrackers = response.trackers.click
                    adView.load(response.ad)
                }
                is Result.Fail -> {
                    DecenterAds.log("load failed: ${result.error}")
                    sinceImpressionMs = 0
                    listener?.onFailed(this, result.error)
                }
            }
        }
    }

    /** Stops the banner for good: call from your Activity's onDestroy if the banner lives longer than the screen. */
    fun destroy() {
        destroyed = true
        loadRequested = false
        Net.main.removeCallbacks(ticker)
        adView.destroy()
        current = null
    }

    private fun resetCounters() {
        impressionRecorded = false
        rendered = false
        clock.reset()
        sinceImpressionMs = 0
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (destroyed) return
        Net.main.removeCallbacks(ticker)
        Net.main.postDelayed(ticker, TICK_MS)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        if (expanded) return
        Net.main.removeCallbacks(ticker)
        clock.reset()
        adView.setViewable(false)
    }

    private fun onTick() {
        if (expanded) {
            clock.reset()
            return
        }
        val visible = isHalfVisible() && hasWindowFocus()
        if (current == null) {
            retryEmptySlot(visible)
            return
        }
        adView.setViewable(visible)
        if (!visible) {
            clock.reset()
            return
        }
        if (!impressionRecorded) {
            if (rendered && clock.tick() >= REQUIRED_VISIBLE_MS) recordImpression()
        } else if (effectiveRefreshSec > 0) {
            sinceImpressionMs += TICK_MS
            if (sinceImpressionMs >= effectiveRefreshSec * 1000L) {
                sinceImpressionMs = 0
                load()
            }
        }
    }

    /** No ad yet (no fill, a network error): the slot asks again after a full interval. */
    private fun retryEmptySlot(visible: Boolean) {
        if (!loadRequested || !visible || isLoading || effectiveRefreshSec <= 0) return
        sinceImpressionMs += TICK_MS
        if (sinceImpressionMs >= effectiveRefreshSec * 1000L) {
            sinceImpressionMs = 0
            load()
        }
    }

    private fun recordImpression() {
        val response = current ?: return
        impressionRecorded = true
        AdClient.fire(response.trackers.win, "win")
        AdClient.fire(response.trackers.billing, "billing")
        AdClient.fire(response.trackers.impression, "impression")
        listener?.onImpression(this)
    }

    private fun onAdRendered(view: AdWebView) {
        rendered = true
        listener?.onLoaded(this)
    }

    private fun onAdFailed(view: AdWebView) {
        current = null
        infoButton.visibility = GONE
        listener?.onFailed(this, AdError.Rendering)
    }

    private fun onAdClicked(view: AdWebView) {
        listener?.onClicked(this)
    }

    /** An inline banner closes only from its expanded state. */
    private fun onAdRequestsClose(view: AdWebView) {
        if (expanded) AdActivity.closeCurrent()
    }

    private fun onAdRequestsExpand(view: AdWebView) {
        val activity = context.activity() ?: return
        if (expanded) return
        expanded = true
        AdActivity.show(activity, AdActivity.Session(
            adView = adView, closeDelaySec = 0, creativeW = 0, creativeH = 0, info = current?.info, placementId = placementId,
            onAppear = { adView.setMraidState("expanded") },
            onClose = {
                expanded = false
                attachAdView()
                adView.setMraidState("default")
            },
        ))
    }

    companion object {
        private const val TICK_MS = 250L
        private const val REQUIRED_VISIBLE_MS = 1000L
        private const val MIN_REFRESH_SEC = 30
    }
}
