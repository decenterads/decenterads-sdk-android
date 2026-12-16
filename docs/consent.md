# Consent form (optional module)

`decenterads-sdk-consent` shows the consent form that GDPR (EEA, UK, Switzerland) and the US-state privacy laws
require, using Google's User Messaging Platform (UMP), an IAB-registered CMP. The form writes the answer to the
standard IAB keys (TCF v2, GPP); the decenterads SDK reads them before every request. No glue code.

The core SDK does not depend on it. Apps that already have a CMP (OneTrust, Didomi, Usercentrics, their own UMP)
do not need this module: the SDK reads their answer the same way.

## Add

```kotlin
implementation("com.decenterads:decenterads-sdk-consent:1.2.0")   // brings the core SDK and Google UMP 4.0.0
```

```xml
<!-- AndroidManifest.xml: UMP needs the AdMob app ID -->
<meta-data
    android:name="com.google.android.gms.ads.APPLICATION_ID"
    android:value="ca-app-pub-0000000000000000~0000000000" />
```

In the AdMob (or Ad Manager) console: Privacy & messaging -> European regulations (and US states) -> create
the message for the app and publish it. The text, languages and look are set there, no app update needed.

## Use

Every app start, before the first ad request:

```kotlin
DecenterAdsConsent.gather(activity) { result ->
    if (result.canRequestAds) loadAds()
    showPrivacyMenuItem(result.privacyOptionsRequired)
}

// the app's "Privacy settings" menu item (GDPR: the user must be able to change the answer)
DecenterAdsConsent.showPrivacyOptions(activity) { }
```

```java
DecenterAdsConsent.gather(activity, result -> { if (result.canRequestAds) loadAds(); });
```

| Call | What it does |
|---|---|
| `gather(activity, options, callback)` | updates the status, shows the form only if this user still has to answer |
| `canRequestAds(context)` | `true` once answered, or when the region needs no consent |
| `isPrivacyOptionsRequired(context)` | show a "Privacy settings" entry when `true` |
| `showPrivacyOptions(activity, callback)` | opens the form again |
| `reset(context)` | testing only: forget the answer |

`Result.error` is set when UMP could not update (offline, no AdMob app ID, no message published); the last known
answer then applies, and the [SDK Doctor](doctor.md) shows `consent.appId` FAIL when the app ID is missing.

## Test

```kotlin
DecenterAdsConsent.gather(activity, DecenterAdsConsent.Options(
    testDeviceIds = listOf("33BE2250B43518CCDA7DE426D04EE231"),    // printed by UMP in Logcat; emulators need none
    debugGeography = DecenterAdsConsent.DebugGeography.EEA,
)) { result -> }
```

The test app's Consent form (EEA test) button does this with Google's public sample app ID, which has a
sample message published.

## Note on androidx.core

UMP 4.0.0 declares `androidx.core:core:1.2.0` but needs 1.5 or later; with the declared version the form never
appears (`NoSuchMethodError` in Logcat). This module therefore depends on `androidx.core:core:1.13.1`; an app with a
newer `androidx.core` keeps its own.
