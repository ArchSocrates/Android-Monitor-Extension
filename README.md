# Android Monitor Extension

A test app that checks whether a Xiaomi Pad 8 can show separate content on an external monitor without root or developer mode. It does not provide screen extension yet.

## Video player (v1.8)

Playback uses VLC's engine, [libVLC](https://code.videolan.org/videolan/libvlcjni) (LGPL). The tablet screen is a remote with frosted-glass controls, dot-matrix type and mirror-symmetric layouts.

- **Top**: Captions on the left, Settings on the right, title in the middle.
- **Keyboard**: Space or K play/pause, J or Left back 10 s, L or Right forward 10 s, S stop, C captions, O open, Esc closes menus. Media keys work from other apps too.
- **Centre**: stop, back 10 s, play/pause, forward 10 s, open. Double-tap either side to skip; tap to show or hide controls.
- **Bottom**: dotted seek bar between elapsed and remaining time.
- **Settings sheet**: monitor mode, speed, captions (tracks or .srt/.vtt), audio track, screen fit, loop, ambient backdrop, stats, diagnostics, stop.
- **Ambient backdrop**: one still frame every 10 seconds, blurred behind the controls. Turn it off in Settings if playback stutters.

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

v1 on a Xiaomi Pad 8 with an HP P224: 1 and 2 passed; 3 failed with a permission denial. v1.1: 4 failed with the same denial; 5 showed the page on the monitor. v1.2 played video but paused on leaving the app. v1.3 played in the background but lagged with a 4K video. v1.4 still lagged, also with the preview off. VLC plays the same scene smoothly. v1.5 still stuttered. v1.6 stuttered on a 1080p 23.976 fps H.264 movie. v1.7 measured 0 dropped frames. v1.8 drew the picture at the bottom of the monitor and Screen fit had no effect. v1.9 placed the picture correctly. v1.10 polishes the interface and reads the video size from the track; not yet tested.

## Build

See `build.sh` (JDK 17, Gradle, Android SDK). Builds are for arm64 devices.

## Versions

The first release is v1. Each change after it gets the next number (v1.1, v1.2, ...): raise `versionName` and `versionCode` in `AndroidManifest.xml`. Pushing to `main` then builds and publishes that release. It needs the `SIGNING_KEY_BASE64` repository secret.
