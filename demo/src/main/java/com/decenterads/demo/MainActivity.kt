package com.decenterads.demo

import android.app.Activity
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.decenterads.sdk.AdError
import com.decenterads.sdk.BannerListener
import com.decenterads.sdk.BannerView
import com.decenterads.sdk.DecenterAds
import com.decenterads.sdk.InterstitialAd
import com.decenterads.sdk.InterstitialListener
import com.decenterads.sdk.NativeAd
import com.decenterads.sdk.NativeAdListener
import com.decenterads.sdk.VideoAd
import com.decenterads.sdk.VideoAdListener
import com.decenterads.sdk.VideoPod
import com.decenterads.sdk.consent.DecenterAdsConsent
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Every format on one screen, with an event log. */
class MainActivity : Activity() {
    private lateinit var log: TextView
    private lateinit var banner: BannerView
    private lateinit var nativeBox: FrameLayout
    private val interstitial by lazy { InterstitialAd(this, "demo_interstitial") }
    private val video by lazy { VideoAd(this, "demo_video") }
    private val rewarded by lazy { VideoAd(this, "demo_rewarded", rewarded = true) }
    private val native by lazy { NativeAd(this, "demo_native") }
    // an ad break: up to 3 videos, 45 s in all (OpenRTB 2.6 ad pod)
    private val podVideo by lazy { VideoAd(this, "demo_video").apply { pod = VideoPod(maxAds = 3, maxDurationSec = 45) } }
    private val podRewarded by lazy { VideoAd(this, "demo_rewarded", rewarded = true).apply { pod = VideoPod(maxAds = 2, maxDurationSec = 30) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(36), dp(16), dp(16))
        }
        column.addView(TextView(this).apply {
            text = "decenterads SDK ${DecenterAds.VERSION}"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
        })
        column.addView(TextView(this).apply {
            text = "${BuildConfig.SSP_URL} · ${BuildConfig.APP_KEY}"
            alpha = 0.6f
            setPadding(0, 0, 0, dp(12))
        })

        banner = BannerView(this, "home_banner").apply {
            listener = object : BannerListener {
                override fun onLoaded(banner: BannerView) = note("banner loaded")
                override fun onFailed(banner: BannerView, error: AdError) = note("banner failed: $error")
                override fun onImpression(banner: BannerView) = note("banner impression")
                override fun onClicked(banner: BannerView) = note("banner click")
            }
        }
        column.addView(banner, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })

        fun button(label: String, action: () -> Unit) = column.addView(Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { action() }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        button("Reload banner") { banner.load() }
        button("Load interstitial") { interstitial.load() }
        button("Show interstitial") { interstitial.show(this) }
        button("Load video") { video.load() }
        button("Show video") { video.show(this) }
        button("Load rewarded") { rewarded.load() }
        button("Show rewarded") { rewarded.show(this) }
        button("Load native") { native.load() }
        button("Load video pod (3 ads)") { podVideo.load() }
        button("Show video pod") { podVideo.show(this) }
        button("Consent form (EEA test)") { gatherConsent() }
        button("Privacy options") { DecenterAdsConsent.showPrivacyOptions(this) { note("privacy options: $it") } }
        button("Run SDK Doctor") { DecenterAds.runDoctor(this) { report -> note(report.toString()) } }

        nativeBox = FrameLayout(this).apply {
            visibility = View.GONE
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.rgb(245, 246, 251))
                setStroke(dp(1), Color.rgb(225, 228, 238))
            }
        }
        column.addView(nativeBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        log = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setPadding(0, dp(12), 0, 0)
        }
        column.addView(log)
        setContentView(ScrollView(this).apply { addView(column) })

        interstitial.listener = object : InterstitialListener {
            override fun onLoaded(ad: InterstitialAd) = note("interstitial loaded")
            override fun onFailed(ad: InterstitialAd, error: AdError) = note("interstitial failed: $error")
            override fun onImpression(ad: InterstitialAd) = note("interstitial impression")
            override fun onDismissed(ad: InterstitialAd) = note("interstitial closed")
        }
        val videoListener = object : VideoAdListener {
            override fun onLoaded(ad: VideoAd) = note("${name(ad)} loaded")
            override fun onFailed(ad: VideoAd, error: AdError) = note("${name(ad)} failed: $error")
            override fun onImpression(ad: VideoAd) = note("${name(ad)} impression")
            override fun onRewarded(ad: VideoAd) = note("REWARD earned")
            override fun onDismissed(ad: VideoAd) = note("${name(ad)} closed")
        }
        video.listener = videoListener
        rewarded.listener = videoListener
        podRewarded.listener = object : VideoAdListener {
            override fun onLoaded(ad: VideoAd) = note("rewarded pod loaded: ${ad.adCount} videos")
            override fun onFailed(ad: VideoAd, error: AdError) = note("rewarded pod failed: $error")
            override fun onPodAdStarted(ad: VideoAd, index: Int, count: Int) = note("rewarded pod video ${index + 1} of $count started")
            override fun onRewarded(ad: VideoAd) = note("REWARD earned (whole pod)")
            override fun onDismissed(ad: VideoAd) = note("rewarded pod closed")
        }
        podVideo.listener = object : VideoAdListener {
            override fun onLoaded(ad: VideoAd) = note("pod loaded: ${ad.adCount} videos")
            override fun onFailed(ad: VideoAd, error: AdError) = note("pod failed: $error")
            override fun onPodAdStarted(ad: VideoAd, index: Int, count: Int) = note("pod video ${index + 1} of $count started")
            override fun onImpression(ad: VideoAd) = note("pod impression")
            override fun onDismissed(ad: VideoAd) = note("pod closed")
        }
        native.listener = object : NativeAdListener {
            override fun onLoaded(ad: NativeAd) {
                note("native loaded: ${ad.assets?.title}")
                showNative(ad)
            }
            override fun onFailed(ad: NativeAd, error: AdError) = note("native failed: $error")
            override fun onImpression(ad: NativeAd) = note("native impression")
            override fun onClicked(ad: NativeAd) = note("native click")
        }
        banner.load()
        when (intent.getStringExtra("auto")) {
            "interstitial" -> autoShow(interstitial::load) { interstitial.show(this) }
            "video" -> autoShow(video::load) { video.show(this) }
            "rewarded" -> autoShow(rewarded::load) { rewarded.show(this) }
            "native" -> native.load()
            "pod" -> autoShow(podVideo::load) { podVideo.show(this) }
            "rewarded_pod" -> autoShow(podRewarded::load) { podRewarded.show(this) }
            "consent" -> gatherConsent()
            "doctor" -> DecenterAds.runDoctor(this) { report -> Log.i("DecenterAdsDemo", report.toJson().toString(2)) }
        }
    }

    /** The consent form as an EEA user would see it; reset first so it shows every time in the demo. */
    private fun gatherConsent() {
        DecenterAdsConsent.reset(this)
        val testIds = BuildConfig.UMP_TEST_DEVICE.takeIf { it.isNotEmpty() }?.let { listOf(it) } ?: emptyList()
        DecenterAdsConsent.gather(this, DecenterAdsConsent.Options(testIds, DecenterAdsConsent.DebugGeography.EEA)) { result ->
            note("consent: $result")
        }
    }

    private fun autoShow(load: () -> Unit, show: () -> Unit) {
        load()
        log.postDelayed(show, 4000)
    }

    private fun name(ad: VideoAd) = if (ad.rewarded) "rewarded" else "video"

    /** The app's own layout for the native ad: it must say it is an ad. */
    private fun showNative(ad: NativeAd) {
        val a = ad.assets ?: return
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        nativeBox.removeAllViews()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
        }
        card.addView(TextView(this).apply {
            text = "Реклама · ${a.sponsoredBy ?: ""}"
            textSize = 11f
            alpha = 0.6f
        })
        card.addView(TextView(this).apply {
            text = a.title
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
        })
        a.body?.let { card.addView(TextView(this).apply { text = it }) }
        val image = ImageView(this).apply { adjustViewBounds = true }
        card.addView(image, LinearLayout.LayoutParams(-1, dp(160)).apply { topMargin = dp(8) })
        a.callToAction?.let { card.addView(TextView(this).apply { text = it; setTextColor(Color.rgb(79, 70, 229)); typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(8), 0, 0) }) }
        nativeBox.addView(card)
        nativeBox.visibility = View.VISIBLE
        ad.register(nativeBox)
        a.imageUrl?.let { url ->
            thread {
                val bmp = try {
                    URL(url).openStream().use { BitmapFactory.decodeStream(it) }
                } catch (e: Exception) {
                    null
                }
                runOnUiThread { bmp?.let { image.setImageBitmap(it) } }
            }
        }
    }

    private fun note(text: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        Log.i("DecenterAdsDemo", text)
        log.text = "$time  $text\n${log.text}"
    }
}
