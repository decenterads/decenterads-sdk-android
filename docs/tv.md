# Android TV, Google TV, Fire TV

The same SDK and the same calls work on TVs. Nothing extra to add: the SDK notices it runs on a TV
(TV UI mode, the Leanback feature, or a Fire TV) and adapts.

## What changes on a TV

| | Phone | TV |
|---|---|---|
| OpenRTB `device.devicetype` | 4 phone / 5 tablet | 3 Connected TV, `sua.mobile = 0`; buyers price CTV separately |
| Full-screen ads | touch | D-pad: the close / skip button takes the focus as soon as it may be used, OK presses it; a focused button has a white outline |
| Back button | closes when the ad may be closed | same: before that it does nothing; rewarded video asks first |
| "Learn more" on video | shown | shown only if the TV has a browser; most TVs have none |
| HTML interstitial | the creative takes taps | the creative cannot take the focus, the close button can |
| Rewarded "close?" dialog | touch | D-pad, "Keep watching" is the default |
| Banners, native | - | work as on a tablet; a banner is not focusable, a native view registered with `register(view)` is |

The SDK manifest marks the touch screen and Leanback as not required, so the SDK never hides a TV app from
Google Play or the Amazon Appstore.

## TV app checklist

- The app's own manifest needs the `LEANBACK_LAUNCHER` category and an `android:banner` (Google Play TV rules); the
  test app shows how.
- Prefer full-screen video, rewarded video and [ad pods](pods.md): TV buyers bid mostly on video.
- Show full-screen ads at natural breaks (between episodes, levels, channel changes), never over playing content.
- Run the [SDK Doctor](doctor.md): on a TV it adds `device.tv` to the report.

## Test

```bash
sdkmanager "system-images;android-34;google-tv;arm64-v8a"      # or android-tv
avdmanager create avd -n GoogleTV -k "system-images;android-34;google-tv;arm64-v8a" -d tv_1080p
emulator -avd GoogleTV
adb reverse tcp:8080 tcp:8080
./gradlew :demo:installDebug -PsspUrl=http://127.0.0.1:8080
adb shell am start -n com.decenterads.demo/.MainActivity --es auto pod
```

Use the arrow keys and Enter of the emulator (or `adb shell input keyevent DPAD_CENTER`) as the remote.
