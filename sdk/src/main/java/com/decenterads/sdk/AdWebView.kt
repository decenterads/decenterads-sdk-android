package com.decenterads.sdk

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import java.io.ByteArrayInputStream

internal interface AdWebViewListener {
    fun onAdRendered(view: AdWebView)
    fun onAdFailed(view: AdWebView)
    fun onAdClicked(view: AdWebView)
    fun onAdRequestsClose(view: AdWebView) {}
    fun onAdRequestsExpand(view: AdWebView) {}
}

/** Renders one creative. */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
internal class AdWebView(context: Context, private val placementType: String) : FrameLayout(context) {
    var listener: AdWebViewListener? = null
    /** Fired once per ad on the first click. */
    var clickTrackers: List<String> = emptyList()

    // no WebView on the device or it is being updated: the ad fails, the app keeps running
    private val webView: WebView? = try {
        WebView(context)
    } catch (e: Throwable) {
        DecenterAds.log("WebView unavailable: $e")
        null
    }
    private var lastTapMs = 0L
    private var viewable = false
    private var clickReported = false
    private var loading = false
    private var adWidth = 320
    private var adHeight = 50
    private val renderTimeout = Runnable { failRendering() }

    /** Called by the MRAID script, on a WebView thread. */
    inner class Bridge {
        @JavascriptInterface
        fun post(cmd: String, url: String) {
            Net.main.post { handle(cmd, url) }
        }
    }

    init {
        webView?.let { setUp(it) }
    }

    private fun setUp(webView: WebView) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            loadWithOverviewMode = true
            useWideViewPort = true
        }
        webView.setBackgroundColor(Color.TRANSPARENT)
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        webView.overScrollMode = View.OVER_SCROLL_NEVER
        webView.addJavascriptInterface(Bridge(), Mraid.BRIDGE)
        webView.webViewClient = Client()
        addView(webView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun load(ad: AdPayload) {
        clickReported = false
        viewable = false
        loading = true
        adWidth = if (ad.w > 0) ad.w else adWidth
        adHeight = if (ad.h > 0) ad.h else adHeight
        Net.main.removeCallbacks(renderTimeout)
        val webView = webView
        if (webView == null) {
            Net.main.post { failRendering() }
            return
        }
        Net.main.postDelayed(renderTimeout, RENDER_TIMEOUT_MS)
        // the server URL as base: relative creative URLs resolve there (mraid.js is answered below)
        webView.loadDataWithBaseURL(DecenterAds.config?.serverUrl?.plus("/"), page(ad.html ?: "", adWidth, adHeight, placementType), "text/html", "utf-8", null)
    }

    fun setViewable(value: Boolean) {
        if (value == viewable) return
        viewable = value
        evaluate("mraid._setViewable($value)")
    }

    fun setMraidState(state: String) {
        pushGeometry()
        evaluate("mraid._setState('$state')")
    }

    fun destroy() {
        Net.main.removeCallbacks(renderTimeout)
        listener = null
        webView?.stopLoading()
        webView?.destroy()
    }

    private fun pushGeometry() {
        val d = resources.displayMetrics.density
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val sw = (resources.displayMetrics.widthPixels / d).toInt()
        val sh = (resources.displayMetrics.heightPixels / d).toInt()
        val w = if (width > 0) (width / d).toInt() else adWidth
        val h = if (height > 0) (height / d).toInt() else adHeight
        evaluate("mraid._update({position:{x:${(loc[0] / d).toInt()},y:${(loc[1] / d).toInt()},width:$w,height:$h}," +
            "maxSize:{width:$sw,height:$sh},screenSize:{width:$sw,height:$sh}})")
    }

    private fun evaluate(script: String) {
        webView?.evaluateJavascript("if(window.mraid){$script};void 0", null)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) lastTapMs = SystemClock.elapsedRealtime()
        return super.dispatchTouchEvent(event)
    }

    private val hasRecentTap: Boolean
        get() = SystemClock.elapsedRealtime() - lastTapMs < TAP_WINDOW_MS

    private fun handle(cmd: String, url: String) {
        when (cmd) {
            "open" -> if (url.isNotEmpty()) openIfTapped(url)
            "close" -> listener?.onAdRequestsClose(this)
            "expand" -> if (hasRecentTap) listener?.onAdRequestsExpand(this)
        }
    }

    private fun openIfTapped(url: String): Boolean {
        if (!hasRecentTap) {
            DecenterAds.log("blocked open without a tap: $url")
            return false
        }
        lastTapMs = 0
        if (!clickReported) {
            clickReported = true
            AdClient.fire(clickTrackers, "click")
        }
        listener?.onAdClicked(this)
        return ClickRouter.open(context, url)
    }

    private fun failRendering() {
        Net.main.removeCallbacks(renderTimeout)
        if (!loading) return
        loading = false
        listener?.onAdFailed(this)
    }

    private inner class Client : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String?) {
            if (!loading) return
            loading = false
            Net.main.removeCallbacks(renderTimeout)
            DecenterAds.log("ad rendered")
            setMraidState("default")
            listener?.onAdRendered(this@AdWebView)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) failRendering()
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            loading = true
            failRendering()
            return true
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            val url = request.url.toString()
            if (request.hasGesture()) lastTapMs = SystemClock.elapsedRealtime()
            if (hasRecentTap) {
                openIfTapped(url)
            } else {
                DecenterAds.log("blocked redirect: $url")
            }
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            // <script src="mraid.js">: the bridge is already in the page
            if (request.url.lastPathSegment == "mraid.js") {
                return WebResourceResponse("text/javascript", "utf-8", ByteArrayInputStream("/* mraid ready */".toByteArray()))
            }
            return null
        }
    }

    companion object {
        private const val RENDER_TIMEOUT_MS = 10_000L
        private const val TAP_WINDOW_MS = 1000L

        /** Puts the MRAID bridge first and wraps fragments (e.g. `<script>` tags from a DSP) into a page of the slot size. */
        fun page(html: String, w: Int, h: Int, placementType: String): String {
            val bridge = "<script>${Mraid.script(placementType)}</script>"
            val head = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(html)
            if (head != null) return html.substring(0, head.range.last + 1) + bridge + html.substring(head.range.last + 1)
            if (Regex("<html", RegexOption.IGNORE_CASE).containsMatchIn(html)) return bridge + html
            return "<!DOCTYPE html><html><head><meta name=\"viewport\" content=\"width=$w,initial-scale=1,user-scalable=no\">" +
                "<style>html,body{margin:0;padding:0;width:${w}px;height:${h}px;overflow:hidden}</style>$bridge</head><body>$html</body></html>"
        }
    }
}
