# Error codes

Every `onFailed(..., error: AdError)` carries a stable numeric `error.code` and an English `error.message` that is
safe to log. Codes never change meaning between versions. Constants: `com.decenterads.sdk.AdErrorCode`;
`AdErrorCode.describe(code)` gives the short name.

```kotlin
override fun onFailed(ad: InterstitialAd, error: AdError) {
    when (error.code) {
        AdErrorCode.NO_FILL -> {}                                   // normal: try later
        AdErrorCode.FREQUENCY_CAPPED -> {}                          // the admin's cap, the ad stays loaded
        else -> Log.w("Ads", "${AdErrorCode.describe(error.code)}: ${error.message}")
    }
}
```

| Code | Name | Kotlin type | Meaning | What to do |
|---|---|---|---|---|
| 204 | `NO_FILL` | `AdError.NoFill` | No demand for this request (SSP answered HTTP 204) | Normal. Retry later, not in a loop |
| 1000 | `NOT_STARTED` | `AdError.NotStarted` | `start()` not called, or refused (http server in a release build) | Call `start` in `Application.onCreate()` with an https server |
| 1001 | `HTTP_ERROR` | `AdError.BadResponse(status)` | SSP answered with an error status, or an ad without markup | Check app key and server; run the [Doctor](doctor.md) |
| 1002 | `INVALID_RESPONSE` | `AdError.Decoding(cause)` | The answer could not be read | Check the server URL points at the SSP |
| 1005 | `NETWORK_ERROR` | `AdError.Network(cause)` | Timeout, no connection, DNS, TLS | Retry when online |
| 1006 | `RENDER_ERROR` | `AdError.Rendering` | The creative or video could not be played | Nothing; the SDK skips it. Frequent: report the creative id |
| 1007 | `NOT_READY` | `AdError.NotReady` | `show` without a loaded ad, or while one is showing | Check `isReady` before `show` |
| 1008 | `EXPIRED` | `AdError.Expired` | The loaded ad is too old to show | `load()` again |
| 1009 | `DISABLED_REMOTELY` | `AdError.Disabled(reason)` | Switched off in the SSP admin (app, format or placement), or `childDirected` is on | Switch it on in the admin; no app update needed |
| 1010 | `FREQUENCY_CAPPED` | `AdError.FrequencyCapped(reason)` | The admin's full-screen cap does not allow another one yet | Show it later; the ad stays loaded |

`204` follows HTTP, like most ad SDKs, so dashboards and support scripts can treat it the same everywhere.
