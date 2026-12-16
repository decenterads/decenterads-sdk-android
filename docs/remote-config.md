# Remote control from the SSP admin

The SDK takes its rules from the SSP admin, not from the app build. A setting changed in the admin reaches apps
already installed on users' phones within the config TTL (15 minutes by default), with no app update and no
store review.

## What the admin controls

| Setting in the admin | What the SDK does | Error in the app |
|---|---|---|
| App Paused | requests no ads at all | `1009 DISABLED_REMOTELY` |
| App Test mode | requests go on, the SSP answers with test ads only; no revenue | - |
| App For kids | no ads (same as `childDirected = true`) | `1009` |
| A format off (banner, interstitial, video, rewarded, audio, native) | does not request that format | `1009` |
| A placement off | does not request that placement | `1009` |
| Banner refresh, app or placement | overrides `refreshIntervalSec`; `0` = no refresh | - |
| Full-screen cap: minimum interval, maximum per launch | `show` refuses, the loaded ad stays | `1010 FREQUENCY_CAPPED` |
| Close button delay | interstitial close button after N s (0–5) | - |
| Request timeout | ad request timeout (1–10 s) | `1005` on timeout |
| Debug logs | Logcat logs on, without a debug build | - |
| Config TTL | how often the SDK asks for new settings (min 60 s) | - |

On the server side, without any SDK involvement, the admin also sets floors, blocked categories (`bcat`),
blocked advertiser domains (`badv`), blocked creatives and demand partners per app.

## How it works

1. `DecenterAds.start` asks `GET /v1/config?appKey=...&bundle=...&sdkVersion=...&platform=android`.
2. The answer is cached in the app's cache folder with its `ETag`. The next launch starts from the cache at once.
3. Before an ad request, once the TTL is over, the SDK asks again in the background with `If-None-Match`.
   Unchanged settings cost one `304` with no body.
4. No connection or a server error: the last good copy stays (or the defaults on a first launch); the SDK tries
   again in a minute.

Only data is downloaded, never code: Google Play's device and network abuse policy allows that.

## Example answer

```json
{
  "enabled": true,
  "testMode": false,
  "logLevel": "none",
  "ttlSec": 900,
  "requestTimeoutSec": 3,
  "formats": { "banner": true, "interstitial": true, "video": false },
  "banner": { "refreshSec": 30 },
  "fullscreen": { "minIntervalSec": 60, "maxPerSession": 5, "closeDelaySec": 3 },
  "placements": {
    "home_banner": { "enabled": true, "type": "banner", "refreshSec": 45 },
    "level_end": { "enabled": false, "type": "interstitial" }
  }
}
```

Anything missing keeps the SDK default. The [SDK Doctor](doctor.md) lists what the admin currently switches off.
