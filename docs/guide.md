# Integration guide

Everything an app needs, format by format. Kotlin first, Java below each part. All callbacks run on the main thread.

- [Before you start](#before-you-start)
- [Start](#start)
- [Banner](#banner)
- [Interstitial](#interstitial)
- [Video and rewarded video](#video-and-rewarded-video)
- [Video ad pods](#video-ad-pods)
- [Audio](#audio)
- [Native](#native)
- ["Why this ad?" and reports](#why-this-ad-and-reports)
- [Targeting](#targeting)
- [Consent form](#consent-form)
- [Android TV](#android-tv)
- [Children's apps](#childrens-apps)
- [Logs](#logs)
- [Java](#java)

## Before you start

In the SSP admin:

1. Apps -> Add, platform Android, package name = your `applicationId`. Copy the app key.
2. Placements: one per ad slot, e.g. `home_banner` (banner), `level_end` (interstitial), `extra_life` (rewarded).
   The placement id is the string you pass to the SDK.
3. While testing, set the app to Test mode: test ads, no money. Switch it to Live before release.

## Start

Once, in `Application.onCreate()`. It returns immediately; the SDK loads its remote settings in the background.

```kotlin
DecenterAds.start(this, appKey = "my-app")
```

The SDK talks to the DecenterAds server by default. Pass `serverUrl` only to point it elsewhere,
and `trackingUrl` to send requests that carry the advertising ID to a separate host:

```kotlin
DecenterAds.start(this, appKey = "my-app", serverUrl = DecenterAds.DEFAULT_SERVER_URL,
    trackingUrl = "https://track.dcntr-ads.com")
```

A release build refuses a plain `http` server and logs `not started`. Ads then fail with `1000 NOT_STARTED`.

## Banner

```kotlin
val banner = BannerView(context, "home_banner", BannerSize.BANNER_320x50)   // or MREC_300x250, LEADERBOARD_728x90
banner.listener = object : BannerListener {
    override fun onLoaded(banner: BannerView) {}
    override fun onFailed(banner: BannerView, error: AdError) { Log.w("Ads", error.toString()) }
    override fun onImpression(banner: BannerView) {}
    override fun onClicked(banner: BannerView) {}
}
container.addView(banner)        // it measures itself to the size in dp
banner.load()
```

- Refresh: every `refreshIntervalSec` (default 30) seconds of visible time; `0` turns it off. A value set in the
  SSP admin for the app or the placement wins.
- The banner pauses when it leaves the screen and resumes when it comes back. Remove it from the layout when done.
- Every listener method is optional: override only what you need.

## Interstitial

```kotlin
val interstitial = InterstitialAd(context, "level_end")
interstitial.listener = object : InterstitialListener {
    override fun onLoaded(ad: InterstitialAd) {}
    override fun onFailed(ad: InterstitialAd, error: AdError) {}
    override fun onImpression(ad: InterstitialAd) {}
    override fun onClicked(ad: InterstitialAd) {}
    override fun onDismissed(ad: InterstitialAd) { ad.load() }   // preload the next one
}
interstitial.load()

// later, at a natural pause:
if (interstitial.isReady) interstitial.show(activity)
```

- Loaded ads expire; `show` on an old one fails with `1008 EXPIRED`. Load again.
- The SSP admin can cap full-screen ads (minimum interval, maximum per app launch). `show` then fails with
  `1010 FREQUENCY_CAPPED` and the loaded ad stays for later.
- The close button appears after the delay set in the admin (0–5 s, never more).

## Video and rewarded video

```kotlin
val video = VideoAd(context, "break_video")                        // skippable after at most 5 s
val rewarded = VideoAd(context, "extra_life", rewarded = true)

rewarded.listener = object : VideoAdListener {
    override fun onLoaded(ad: VideoAd) {}
    override fun onFailed(ad: VideoAd, error: AdError) {}
    override fun onImpression(ad: VideoAd) {}
    override fun onRewarded(ad: VideoAd) { giveReward() }          // only after the full video
    override fun onDismissed(ad: VideoAd) { ad.load() }
}
rewarded.load()
if (rewarded.isReady) rewarded.show(activity)
```

- VAST 2, 3 and 4, wrappers up to 5 levels, progressive MP4. VPAID is not supported and is not requested.
- Rewarded video has no skip. The user may still close it after confirming that the reward is lost.
- Rewarded video is not frequency-capped: the user asked for it.

## Video ad pods

```kotlin
val adBreak = VideoAd(context, "mid_roll").apply { pod = VideoPod(maxAds = 3, maxDurationSec = 60) }
```

Same calls as video; `onImpression` comes once per video, `onPodAdStarted(ad, index, count)` tells which one is
playing, a rewarded pod rewards after the last video. Details: [pods.md](pods.md).

## Audio

```kotlin
val audio = VideoAd(context, "radio_break", audioOnly = true)
```

Same calls and callbacks as video.

## Native

The SDK gives the assets; the app lays them out in its own design and must mark the view as an ad.

```kotlin
val native = NativeAd(context, "feed")
native.listener = object : NativeAdListener {
    override fun onLoaded(ad: NativeAd) {
        val a = ad.assets ?: return
        title.text = a.title
        body.text = a.body
        cta.text = a.callToAction
        sponsor.text = "Ad · ${a.sponsoredBy ?: ""}"
        loadImage(a.imageUrl, image)     // a.iconUrl too
        ad.register(adContainer)         // counts the impression, handles taps, adds the "i" button
    }
}
native.load()

// when the view is recycled:
native.unregister()
```

## "Why this ad?" and reports

Banners, interstitials and video show an i button themselves; native ads get it from `register(view)`.
It opens a sheet with the advertiser, the data used for targeting (in Russian or English, by device language) and
a Report action: the report goes to the SSP, the user sees a confirmation.

Your own button can open it too: `banner.presentAdInfo()`, `native.presentAdInfo(view)`. The data is in `adInfo`
(`advertiser`, `creativeId`, `targeting`).

## Targeting

Optional. Only what the app already has with the user's permission. Personal values are dropped when consent forbids them.

```kotlin
DecenterAds.targeting.appKeywords = listOf("puzzle", "casual")
DecenterAds.targeting.externalIds = listOf(Targeting.ExternalId("liveramp.com", "..."))
DecenterAds.targeting.location = Targeting.Location(52.52, 13.40, accuracy = 100.0)
```

## Consent form

Optional module `com.decenterads:decenterads-sdk-consent` (Google UMP): `DecenterAdsConsent.gather(activity) { ... }`
before the first ad request. Apps with their own CMP skip it. Details: [consent.md](consent.md).

## Android TV

Nothing to change: the SDK detects TVs and drives full-screen ads with the remote. Details: [tv.md](tv.md).

## Children's apps

```kotlin
DecenterAds.childDirected = true    // before the first request: the SDK requests no ads
```

Or mark the app For kids in the SSP admin. Apps in the Google Play Families programme may use only
Families-certified SDKs; this SDK is not certified.

## Logs

```kotlin
DecenterAds.debugLogging = true
```

Logcat, tag `DecenterAds`: every request and response as indented JSON, the price, tracker calls with HTTP codes.
The SSP admin can switch logs on remotely for an app that is already in users' hands.
In a debuggable build with logs on, the [SDK Doctor](doctor.md) report is printed once at start.

## Java

Every public call works from Java. Listeners are interfaces with default methods: override only what you need.

```java
DecenterAds.setDebugLogging(true);
DecenterAds.start(app, "my-app");

BannerView banner = new BannerView(activity, "home_banner", BannerSize.BANNER_320x50);
banner.setListener(new BannerListener() {
    @Override
    public void onFailed(BannerView b, AdError error) {
        Log.w("Ads", AdErrorCode.describe(error.code) + ": " + error.message);
    }
});
container.addView(banner);
banner.load();

VideoAd rewarded = new VideoAd(activity, "extra_life", true);
rewarded.setListener(new VideoAdListener() {
    @Override
    public void onRewarded(VideoAd ad) { giveReward(); }
});
rewarded.load();

DecenterAds.runDoctor(app, report -> Log.d("Doctor", report.toString()));
```

The test app compiles this code with every build: `demo/src/main/java/com/decenterads/demo/JavaUsage.java`.
