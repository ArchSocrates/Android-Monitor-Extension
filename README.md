# Android Monitor Extension

A test app that checks whether a Xiaomi Pad 8 can show separate content on an external monitor without root or developer mode. It does not provide screen extension yet.

## Test

1. Download the APK from the latest entry under Releases and install it on the tablet.
2. Connect the monitor and tap **Mirror**.
3. Close Chrome from recent apps.
4. Open **Display Test** and tap buttons 1, 2 and 3 in order.

| Button | Passes if |
|---|---|
| 1. Check for monitor | The app reports PASS |
| 2. Show different content | The monitor turns green and the tablet does not |
| 3. Open Chrome | Chrome appears on the monitor and not the tablet |

Not yet tested on a device.

## Build

See `build.sh` (Ubuntu 24.04).

## Versions

The first release is v1. Each change after it gets the next number (v1.1, v1.2, ...): raise `versionName` and `versionCode` in `AndroidManifest.xml`. Pushing to `main` then builds and publishes that release. It needs the `SIGNING_KEY_BASE64` repository secret.
