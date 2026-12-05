# Android Monitor Extension

A test app that checks whether a Xiaomi Pad 8 can show separate content on an external monitor without root or developer mode. It does not provide screen extension yet.

## Video player (v1.7)

Playback uses VLC's engine, [libVLC](https://code.videolan.org/videolan/libvlcjni) (LGPL).

Open **Video player**, then **Open** and allow **Display over other apps** the first time. The video keeps playing on the monitor after you leave the app.

- Tap the screen to show or hide controls; double-tap the left or right side to skip 10 seconds.
- **CC**: choose a subtitle track, or load an `.srt` or `.vtt` file.
- **Settings**: monitor resolution and refresh rate, speed, screen fit, audio track, loop.
- **Stats**: frames shown, decoded and dropped per second, monitor mode and modes, app and battery state.
- **Settings → Diagnostics**: switches for stutter tests (presentation window, software decoding, frame rate hint, stereo audio). All off is the v1.6 behaviour.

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

v1 on a Xiaomi Pad 8 with an HP P224: 1 and 2 passed; 3 failed with a permission denial. v1.1: 4 failed with the same denial; 5 showed the page on the monitor. v1.2 played video but paused on leaving the app. v1.3 played in the background but lagged with a 4K video. v1.4 still lagged, also with the preview off. VLC plays the same scene smoothly. v1.5 still stuttered. v1.6 stuttered on a 1080p 23.976 fps H.264 movie. v1.7 adds measurements; not yet tested.

## Build

See `build.sh` (JDK 17, Gradle, Android SDK). Builds are for arm64 devices.

## Versions

The first release is v1. Each change after it gets the next number (v1.1, v1.2, ...): raise `versionName` and `versionCode` in `AndroidManifest.xml`. Pushing to `main` then builds and publishes that release. It needs the `SIGNING_KEY_BASE64` repository secret.
