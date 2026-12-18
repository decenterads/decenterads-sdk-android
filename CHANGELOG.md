# Changelog

Versions follow [Semantic Versioning](https://semver.org). Error codes never change meaning.

## [1.0.1] - 2026-12-18

### Added
- `DecenterAds.isStarted` reports whether the SDK has been initialized.

### Changed
- `start` no longer requires a `serverUrl`. It defaults to the DecenterAds server
  (`https://sdk.dcntr-ads.com`); pass one only to point the SDK elsewhere.

## [1.0.0] - 2026-12-01

First public release.

### Added
- Ad formats: banner (320x50, 300x250, 728x90) with visible-time refresh, interstitial, video,
  rewarded video, video ad pods (2-6 videos per break), audio, native.
- HTML and MRAID 2.0 creatives; VAST 2-4 with wrappers.
- Phones, tablets and Connected TV (Android TV, Google TV, Fire TV) with D-pad focus.
- Remote control from the SSP admin: ads, formats and placements on/off, banner refresh,
  full-screen frequency cap, close-button delay, request timeout, debug logs.
- "Why this ad?" with a report action, "Ad" label, 44 dp close button after at most 5 s.
- SDK Doctor (`DecenterAds.runDoctor`) and stable numeric error codes (204, 1000-1010), the same
  numbers as on iOS.
- Optional `decenterads-sdk-consent` module: Google UMP consent form for GDPR and US states.
- IAB TCF v2, US Privacy and GPP signals; `childDirected`. Advertising ID read without the
  Google Play services library.
- Maven publication `com.decenterads:decenterads-sdk` (sources and javadoc), JitPack support.
