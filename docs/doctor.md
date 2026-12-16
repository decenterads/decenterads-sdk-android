# SDK Doctor

One call tells whether ads can work in this app on this device, and what to fix if not.

```kotlin
DecenterAds.runDoctor(context) { report ->
    Log.d("Doctor", report.toString())        // human-readable
    send(report.toJson().toString())          // for support
    if (!report.passed) showQaWarning()
}
```

```java
DecenterAds.runDoctor(context, report -> Log.d("Doctor", report.toString()));
```

In a debuggable build with `DecenterAds.debugLogging = true`, the report is printed to Logcat once at start.
The test app has a Run SDK Doctor button.

The Doctor sends one config request to the SSP (app key, package name, SDK version: the same as every launch).
No advertising ID, no user data.

## Example

```
decenterads SDK 1.2.0 Doctor: WARN
[PASS] SDK started, appKey=my-app
[PASS] server uses https: https://ssp.decenterads.com
[INFO] no trackingUrl: requests with the advertising ID go to serverUrl
[PASS] INTERNET and ACCESS_NETWORK_STATE declared
[PASS] AD_ID declared: the advertising ID can be used
[PASS] full-screen ad activities declared
[PASS] WebView is available
[PASS] device is online
[PASS] Google Play services present: advertising ID available
[WARN] GDPR applies but there is no TCF consent string: identifiers are not sent
       -> show the consent form of your CMP before loading ads
[PASS] settings from the SSP admin loaded
[WARN] test mode is on in the SSP admin: test ads only, no revenue
       -> switch it off in the admin before going live
[PASS] the SSP knows this app (appKey and package name match)
```

## Checks

| Id | FAIL / WARN when |
|---|---|
| `init` | `start()` not called or refused |
| `server.https` | the server is plain http (works in debug builds only) |
| `manifest.permissions` | `INTERNET` or `ACCESS_NETWORK_STATE` stripped by the manifest merger |
| `manifest.adId` | `AD_ID` removed: no advertising ID, lower bids |
| `manifest.activities` | the SDK's full-screen activities stripped |
| `webview` | no WebView on the device |
| `network` | the device is offline |
| `adId.provider` | (INFO) no Google Play services |
| `device.tv` | (INFO) a TV: requests go out as Connected TV |
| `consent.appId` | the consent module is in the app but the AdMob app ID is missing from the manifest |
| `privacy` | `childDirected` is on; GDPR applies without consent |
| `remote.config` | (INFO) admin settings not loaded yet |
| `remote.enabled` | ads switched off for the app in the admin |
| `remote.testMode` | test mode on: no revenue |
| `remote.formats`, `remote.placements` | (INFO) what the admin switched off |
| `server.app` | the SSP is unreachable, does not know the app key, or the package name does not match |

`report.status` is the worst status. `report.passed` is `false` only on `FAIL`: ads will not work until it is fixed.
