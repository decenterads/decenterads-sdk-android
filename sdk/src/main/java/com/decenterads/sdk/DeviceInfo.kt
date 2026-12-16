package com.decenterads.sdk

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.webkit.WebSettings
import org.json.JSONObject
import java.util.Locale
import java.util.TimeZone

/** Collects the device data sent with every ad request. */
internal object DeviceInfo {
    @Volatile
    private var userAgent: String? = null
    @Volatile
    private var adId: AdvertisingId.Info? = null
    @Volatile
    private var adIdReadAtMs = 0L
    private val refreshing = java.util.concurrent.atomic.AtomicBoolean(false)
    private val firstRead = java.util.concurrent.CountDownLatch(1)
    private lateinit var app: Application

    fun prepare(app: Application) {
        this.app = app
        Net.io.execute {
            userAgent = try {
                WebSettings.getDefaultUserAgent(app)
            } catch (e: Exception) {
                null
            }
            refreshAdId()
        }
    }

    /** The GAID can change (reset, opt-out) while the app runs: read again at most every 10 minutes. */
    private fun refreshAdId() {
        if (!refreshing.compareAndSet(false, true)) return
        try {
            adId = AdvertisingId.read(app)
            adIdReadAtMs = System.currentTimeMillis()
        } finally {
            refreshing.set(false)
            firstRead.countDown()
        }
    }

    /** Background thread. Uses the cached GAID; a stale one is refreshed in the background, not on the request path. */
    fun snapshot(allowIdentifiers: Boolean): JSONObject {
        if (adIdReadAtMs == 0L) firstRead.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
        else if (System.currentTimeMillis() - adIdReadAtMs > 10 * 60 * 1000) Net.io.execute { refreshAdId() }
        val res = app.resources
        val metrics = res.displayMetrics
        val density = metrics.density.toDouble()
        val tablet = (res.configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) >= Configuration.SCREENLAYOUT_SIZE_LARGE
        val locale = res.configuration.locales[0] ?: Locale.getDefault()
        val ad = adId
        return JSONObject().apply {
            put("os", "Android")
            // Connected TV (OpenRTB devicetype 3): Android TV, Google TV, Fire TV
            put("type", if (Tv.isTv(app)) "tv" else if (tablet) "tablet" else "phone")
            put("make", Build.MANUFACTURER)
            put("model", Build.MODEL)
            put("osv", Build.VERSION.RELEASE)
            put("language", locale.language.ifEmpty { "en" })
            locale.country.takeIf { it.length == 2 }?.let { put("country", it) }
            put("utcOffset", TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000)
            put("screenW", Math.round(metrics.widthPixels / density))
            put("screenH", Math.round(metrics.heightPixels / density))
            put("scale", density)
            put("connection", connectionType(app))
            put("ua", userAgent ?: fallbackUserAgent())
            if (ad != null) {
                put("lmt", ad.limitAdTracking)
                if (allowIdentifiers && !ad.limitAdTracking) put("ifa", ad.id)
            }
        }
    }

    fun connectionType(context: Context): String = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        when {
            caps == null -> "none"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            else -> "unknown"
        }
    } catch (e: SecurityException) {
        "unknown"
    }

    private fun fallbackUserAgent() =
        "Mozilla/5.0 (Linux; Android ${Build.VERSION.RELEASE}; ${Build.MODEL}) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Mobile Safari/537.36"
}
