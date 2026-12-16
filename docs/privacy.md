# Privacy and Google Play

## Consent

The SDK does not show a consent form. The app's CMP (Google UMP or any IAB-registered CMP) writes the user's
choices to the default `SharedPreferences`; the SDK reads them before every request:

| Key | Standard |
|---|---|
| `IABTCF_gdprApplies`, `IABTCF_TCString` | IAB TCF v2 (GDPR) |
| `IABUSPrivacy_String` | IAB US Privacy (CCPA) |
| `IABGPP_HDR_GppString`, `IABGPP_GppSID` | IAB GPP |

- GDPR applies and there is no consent string: the advertising ID and all personal targeting are not sent.
- US Privacy opt-out (`1YYN`): the same.
- `DecenterAds.childDirected = true` or For kids in the admin: no ad requests at all.

Show the consent form before the first ad request.

## What the SDK sends

| Data | When |
|---|---|
| Package name, app version, SDK version | always |
| Device make, model, OS version, screen size, language, connection type, WebView user agent | always |
| Advertising ID (GAID) and the limit-ad-tracking flag | only if the user did not limit ad tracking and consent allows it |
| Keywords, external IDs, location from `DecenterAds.targeting` | only what the app sets, personal values only with consent |

IP address and coarse location are not sent by the SDK; the SSP sees the IP of the connection.

## Google Play Console

Data safety form:

| Data type | Collected | Shared | Purpose |
|---|---|---|---|
| Device or other IDs (advertising ID) | Yes | Yes | Advertising or marketing |
| App interactions (ad impressions and clicks) | Yes | Yes | Advertising or marketing, Analytics |

Data is encrypted in transit (release builds use https only). Users can reset the advertising ID in Android settings.

Advertising ID declaration: Yes, the app uses the advertising ID, for advertising. The SDK manifest declares
`com.google.android.gms.permission.AD_ID`. If the app must not use it, remove it with
`tools:node="remove"`; ads keep working with lower prices.

## Ad experience (Google Play Ads policy)

- Every ad carries an Ad label and an i button: "Why this ad?" and a report action.
- Full-screen ads: the close button works after at most 5 s; back closes them after that.
- Rewarded video: optional for the user, the reward only after the full video.
- A creative cannot open a page or the store without a real tap, and cannot redirect its slot.
- Ads are not shown in a way that interferes with the app: placement is the app's choice.
