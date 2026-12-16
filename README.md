# DecenterAds Android SDK

![Platform](https://img.shields.io/badge/platform-Android%207.0%2B%20(API%2024)-lightgrey)
![Language](https://img.shields.io/badge/Kotlin%20%2F%20Java-blueviolet)
![Maven](https://img.shields.io/badge/Maven-com.decenterads%3Adecenterads--sdk%3A1.0.0-brightgreen)
![License](https://img.shields.io/badge/license-MIT-blue)

Ad SDK for Android. Banners (with refresh), interstitials, video, rewarded video, video ad
pods, audio and native ads; HTML and MRAID 2.0 creatives. Works on phones, tablets and
Android TV / Google TV / Fire TV. Ads come from the DecenterAds SSP, which runs an OpenRTB
auction. The core library has no dependencies besides kotlin-stdlib; the consent form is a
separate optional module.

## Contents

- [Features](#features)
- [Requirements](#requirements)
- [Installation](#installation)
- [Quick start](#quick-start)
- [Ad formats](#ad-formats)
- [Targeting](#targeting)
- [Consent (GDPR / US states)](#consent-gdpr--us-states)
- [Remote control from the SSP](#remote-control-from-the-ssp)
- [Privacy](#privacy)
- [Error codes](#error-codes)
- [SDK Doctor](#sdk-doctor)
- [Demo app](#demo-app)
- [Building](#building)
- [Troubleshooting](#troubleshooting)
- [Support](#support)
- [License](#license)
- [Changelog](#changelog)
- [Docs](#docs)

## Features

- Formats: banner (320x50, 300x250, 728x90), interstitial, video, rewarded video, video ad
  pods, audio, native.
- HTML and MRAID 2.0 creatives; VAST 2-4 for video.
- Phones, tablets and Connected TV (Android TV, Google TV, Fire TV) with D-pad focus.
- Remote control from the SSP admin: formats, placements, refresh and caps without a new build.
- "Why this ad?" panel and ad reporting on every ad.
- SDK Doctor: on-device integration self-check.
- Stable numeric error codes, the same on Android and iOS.
- Optional consent module (Google UMP) for GDPR and US state signals.
- Core library has no third-party dependencies.

## Requirements

- Android 7.0+ (API 24)
- Kotlin or Java
- JDK 17+ to build

## Installation

Version 1.0.0. Gradle (Maven Central):

```kotlin
repositories {
    google()
    mavenCentral()
}

dependencies {
    implementation("com.decenterads:decenterads-sdk:1.0.0")
    // consent form (Google UMP), only if you need it
    implementation("com.decenterads:decenterads-sdk-consent:1.0.0")
}
```

JitPack also works: `com.github.decenterads:decenterads-sdk-android:v1.0.0` with
`maven("https://jitpack.io")`. Or take `decenterads-sdk-1.0.0.aar` from the GitHub release and
add it with `implementation(files(...))`.

## Quick start

Create the app in the SSP admin (platform Android, your package name) and copy the app key.

```kotlin
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        DecenterAds.debugLogging = true // Logcat while integrating, tag "DecenterAds"
        DecenterAds.start(this, appKey = "my-app", serverUrl = "https://sdk.dcntr-ads.com")
    }
}
```

Release builds need an https server; plain http works only in debug builds.

## Ad formats

```kotlin
// Banner
val banner = BannerView(context, "home_banner", BannerSize.BANNER_320x50)
container.addView(banner)
banner.load()

// Interstitial
val interstitial = InterstitialAd(context, "level_end")
interstitial.load()
if (interstitial.isReady) interstitial.show(activity)

// Rewarded
val rewarded = VideoAd(context, "extra_life", rewarded = true)
rewarded.listener = object : VideoAdListener {
    override fun onRewarded(ad: VideoAd) = giveReward()
}
rewarded.load()

// Video ad pod (2-6 videos in one break)
val adBreak = VideoAd(context, "mid_roll").apply { pod = VideoPod(maxAds = 3, maxDurationSec = 60) }
```

Native ads, audio, listeners and full Java examples are in the [guide](docs/guide.md).

## Targeting

```kotlin
DecenterAds.targeting.appKeywords = listOf("party game")
```

Personal values are dropped when the user's privacy choices forbid them.

## Consent (GDPR / US states)

The optional `decenterads-sdk-consent` module wraps Google's UMP form in one call
(`DecenterAdsConsent.gather`). The core SDK also reads the standard IAB keys (TCF v2, US
Privacy, GPP) any CMP writes. See [docs/consent.md](docs/consent.md).

## Remote control from the SSP

Most settings live in the SSP admin, not in the app: ads on/off per app, format or placement,
banner refresh, frequency cap for full-screen ads, close-button delay, request timeout, debug
logs. Changes reach installed apps within the config TTL (15 min by default). Only data is
downloaded, never code. See [docs/remote-config.md](docs/remote-config.md).

## Privacy

- Impressions count after 1 s with at least 50% of the ad on screen; banners refresh only while
  visible.
- Consent from the standard IAB keys (TCF v2, US Privacy, GPP); with GDPR and no consent, or a
  US opt-out, the advertising ID is not sent. `DecenterAds.childDirected = true` means no ads.
- The advertising ID is read without the Google Play services library. See [docs/privacy.md](docs/privacy.md).

## Error codes

Numeric `AdError.code`, identical on iOS (see [docs/errors.md](docs/errors.md)): `204` no fill,
`1000` not started, `1001` http, `1002` invalid response, `1005` network, `1006` render,
`1007` not ready, `1008` expired, `1009` disabled remotely, `1010` frequency capped.

## SDK Doctor

```kotlin
DecenterAds.runDoctor(context) { report -> Log.d("DecenterAds", report.toJson().toString()) }
```

Checks the manifest, WebView, network, consent, the admin switches and whether the SSP knows the
app; human-readable and JSON report. See [docs/doctor.md](docs/doctor.md).

## Demo app

`demo/` — a sample app with a Run SDK Doctor button and Java usage compiled on every build.
`./gradlew :demo:installDebug`. See [docs/test-app.md](docs/test-app.md).

## Building

JDK 17+ (the one bundled with Android Studio is fine).

```bash
./gradlew :sdk:testDebugUnitTest
./gradlew :sdk:assembleRelease
./gradlew :demo:installDebug
python3 scripts/release_check.py
```

## Troubleshooting

- **Ad not loading** — check `DecenterAds.start` returned `true`, the `appKey` exists in the SSP
  admin, the placement is on, and the network is reachable. Turn on `DecenterAds.debugLogging` or
  run the SDK Doctor.
- **Full-screen `show` does nothing** — `isReady` is false (not loaded yet, expired, or
  frequency-capped by the admin).
- **http server refused in Release** — Release builds require https; use a debug build for a
  local server.

## Support

Send the Doctor report (`report.toJson()`) and Logcat output with `DecenterAds.debugLogging = true`
(tag `DecenterAds`). Bugs and feature requests: GitHub Issues. Questions: support@decenterads.com.

## License

MIT — see [LICENSE](LICENSE).

## Changelog

See [CHANGELOG.md](CHANGELOG.md).

## Docs

[guide](docs/guide.md), [remote config](docs/remote-config.md), [ad pods](docs/pods.md),
[TV](docs/tv.md), [consent](docs/consent.md), [errors](docs/errors.md), [doctor](docs/doctor.md),
[privacy](docs/privacy.md), [test app](docs/test-app.md), [release](RELEASE.md).
