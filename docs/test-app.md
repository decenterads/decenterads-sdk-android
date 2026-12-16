# Test app

`demo/` shows every format on one screen with an event log: banner, interstitial, video, rewarded, native, a video
ad pod of 3, the consent form (EEA test), privacy options and Run SDK Doctor. It installs on phones and on
Android TV / Google TV (Leanback launcher).
`JavaUsage.java` in it keeps the Java API compiling with every build.

## Run against a local SSP

1. Start the platform: `npm run dev` in the SSP platform repository (SSP on `:8080`).
   The demo uses app key `android-demo-key`; on an existing database add an Android app with that key and the
   package `com.decenterads.demo` in the admin.
2. Emulator or a USB phone:

   ```bash
   adb reverse tcp:8080 tcp:8080
   ./gradlew :demo:installDebug -PsspUrl=http://127.0.0.1:8080
   ```

   Other key: `-PappKey=my-key`. A phone on the same Wi-Fi without `adb reverse`: `-PsspUrl=http://<computer IP>:8080`.

## Automated checks

```bash
adb shell am start -n com.decenterads.demo/.MainActivity --es auto interstitial   # video, rewarded, native, pod, rewarded_pod, consent, doctor
adb logcat -s DecenterAds DecenterAdsDemo
```

`--es auto doctor` prints the Doctor report as JSON under the `DecenterAdsDemo` tag.

## What to check before a release

| Check | How |
|---|---|
| Banner loads, impression after 1 s on screen, refresh | log: `banner impression`, a new request after 30 s |
| Interstitial: close button after the delay, back closes | tap, back button |
| Video: skip after ≤ 5 s | tap Skip |
| Rewarded: reward only at the end, early close asks first | `REWARD earned` in the log |
| Native: impression, click opens the browser | log |
| Ad pod: 3 videos, "Ad 2 of 3", skip moves on, one impression per video | `pod video N of 3 started` in the log |
| Consent form shows, the answer reaches the ad request | Consent form (EEA test), then `"consent"` in the `DecenterAds` log |
| TV: the remote reaches close / skip, back works | Google TV emulator, see [tv.md](tv.md) |
| "Why this ad?" and report | i button |
| Admin switch: pause the app -> `1009` within the TTL | admin, then reload |
| Doctor: no FAIL | Run SDK Doctor |
