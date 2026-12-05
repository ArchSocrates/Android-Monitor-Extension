# Android Monitor Extension

A test app that checks whether a Xiaomi Pad 8 can show separate content on an external monitor without root or developer mode. It does not provide screen extension yet.

## Video player (v1.3)

Open **Video player**, tap **Open video** and allow **Display over other apps** the first time. The video keeps playing on the monitor after you leave the app; control it from the player screen or the notification. The tablet preview is muted and follows the monitor.

## Test

1. Download the APK from the latest entry under Releases and install it on the tablet.
2. Connect the monitor and tap **Mirror**.
3. Close Chrome from recent apps.
4. Open **Display Test** and tap buttons 1 to 5 in order.

| Button | Passes if |
|---|---|
| 1. Check for monitor | The app reports PASS |
| 2. Show different content | The monitor turns green and the tablet does not |
| 3. Open Chrome | Chrome appears on the monitor and not the tablet |
| 4. Open our own screen | A blue screen appears on the monitor and not the tablet |
| 5. Browse | The page shows on the monitor and the touchpad controls it |

v1 on a Xiaomi Pad 8 with an HP P224: 1 and 2 passed; 3 failed with a permission denial. v1.1: 4 failed with the same denial; 5 showed the page on the monitor. v1.2 played video but paused on leaving the app. v1.3 is not yet tested.

## Build

See `build.sh` (Ubuntu 24.04).

## Versions

The first release is v1. Each change after it gets the next number (v1.1, v1.2, ...): raise `versionName` and `versionCode` in `AndroidManifest.xml`. Pushing to `main` then builds and publishes that release. It needs the `SIGNING_KEY_BASE64` repository secret.
