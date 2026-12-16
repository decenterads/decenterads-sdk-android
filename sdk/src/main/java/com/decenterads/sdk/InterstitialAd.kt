package com.decenterads.sdk

import android.app.Activity
import android.content.Context

interface InterstitialListener {
    fun onLoaded(ad: InterstitialAd) {}
    fun onFailed(ad: InterstitialAd, error: AdError) {}
    fun onImpression(ad: InterstitialAd) {}
    fun onClicked(ad: InterstitialAd) {}
    fun onDismissed(ad: InterstitialAd) {}
}

/** Full-screen ad. */
class InterstitialAd(context: Context, val placementId: String) {
    private val appContext = context.applicationContext
    var listener: InterstitialListener? = null

    private var adView: AdWebView? = null
    private var response: AdResponse? = null
    private var expiresAtMs = 0L
    private var rendered = false
    private var isLoading = false
    private var showing = false

    /** WebView events, kept off the public API */
    private val webListener = object : AdWebViewListener {
        override fun onAdRendered(view: AdWebView) = this@InterstitialAd.onAdRendered(view)
        override fun onAdFailed(view: AdWebView) = this@InterstitialAd.onAdFailed(view)
        override fun onAdClicked(view: AdWebView) = this@InterstitialAd.onAdClicked(view)
        override fun onAdRequestsClose(view: AdWebView) = this@InterstitialAd.onAdRequestsClose(view)
    }

    /** Loaded, not expired, and the admin's frequency cap allows a show now. */
    val isReady: Boolean
        get() = rendered && !showing && System.currentTimeMillis() < expiresAtMs &&
            RemoteConfigStore.pacing.blockReason(System.currentTimeMillis(), RemoteConfigStore.current.fullscreen) == null

    private val closeDelaySec: Int
        get() = minOf(maxOf(RemoteConfigStore.current.fullscreen?.closeDelaySec ?: DEFAULT_CLOSE_DELAY_SEC, 0), AdActivity.MAX_CLOSE_DELAY_SEC)

    fun load() {
        if (isLoading || showing) return
        if (rendered && System.currentTimeMillis() < expiresAtMs) {
            Net.main.post { listener?.onLoaded(this) }
            return
        }
        isLoading = true
        rendered = false
        AdClient.loadAd(placementId, "interstitial", SIZE.width, SIZE.height) { result ->
            isLoading = false
            when (result) {
                is Result.Ok -> {
                    val r = result.value
                    if (r.ad.html == null) return@loadAd fail(AdError.BadResponse(200))
                    response = r
                    expiresAtMs = System.currentTimeMillis() + (r.ttl ?: DEFAULT_TTL_SEC) * 1000L
                    adView?.destroy()
                    adView = AdWebView(appContext, "interstitial").also {
                        it.listener = webListener
                        it.clickTrackers = r.trackers.click
                        it.load(r.ad)
                    }
                }
                is Result.Fail -> fail(result.error)
            }
        }
    }

    private fun fail(error: AdError) {
        DecenterAds.log("interstitial failed: $error")
        listener?.onFailed(this, error)
    }

    fun show(activity: Activity) {
        val view = adView
        val r = response
        if (!rendered || view == null || r == null || showing) return listener?.onFailed(this, AdError.NotReady) ?: Unit
        if (System.currentTimeMillis() >= expiresAtMs) {
            reset()
            return listener?.onFailed(this, AdError.Expired) ?: Unit
        }
        RemoteConfigStore.pacing.blockReason(System.currentTimeMillis(), RemoteConfigStore.current.fullscreen)?.let {
            DecenterAds.log("interstitial not shown: $it")
            return listener?.onFailed(this, AdError.FrequencyCapped(it)) ?: Unit
        }
        showing = true
        AdActivity.show(activity, AdActivity.Session(
            adView = view, closeDelaySec = closeDelaySec, creativeW = if (r.ad.w > 0) r.ad.w else SIZE.width,
            creativeH = if (r.ad.h > 0) r.ad.h else SIZE.height, info = r.info, placementId = placementId,
            onAppear = {
                RemoteConfigStore.pacing.recordShow(System.currentTimeMillis())
                view.setViewable(true)
                AdClient.fire(r.trackers.win, "win")
                AdClient.fire(r.trackers.billing, "billing")
                AdClient.fire(r.trackers.impression, "impression")
                listener?.onImpression(this)
            },
            onClose = {
                reset()
                listener?.onDismissed(this)
            },
        ))
    }

    private fun reset() {
        adView?.destroy()
        adView = null
        response = null
        rendered = false
        showing = false
    }

    private fun onAdRendered(view: AdWebView) {
        rendered = true
        listener?.onLoaded(this)
    }

    private fun onAdFailed(view: AdWebView) {
        // the user must not be left on a dead full-screen page
        if (showing) return AdActivity.closeCurrent()
        reset()
        fail(AdError.Rendering)
    }

    private fun onAdClicked(view: AdWebView) {
        listener?.onClicked(this)
    }

    private fun onAdRequestsClose(view: AdWebView) {
        AdActivity.closeCurrent()
    }

    private companion object {
        const val DEFAULT_CLOSE_DELAY_SEC = 3
        const val DEFAULT_TTL_SEC = 1800
        val SIZE = BannerSize(320, 480)
    }
}
