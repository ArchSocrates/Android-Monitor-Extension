# Voyager

Voyager is an offline productivity app for Android. It edits photos, works with PDFs and writes documents on your phone with no internet connection. Plug in a monitor and Voyager detects it, so you can send the tool you are using to the big screen and keep working on the phone.

The app works fully on the phone alone. The monitor is optional.

## Home screen

Large tiles for Photos, PDF, Make PDF, Write and Videos: two per row on a phone held upright, one row on a wider screen. Below them, **Recent files** lists what you opened or made, newest first; tap one to open it again in its tool. Voyager keeps permission to read those files (and only those) so they still open after a restart, and gives it back when a file leaves the list. A file that was moved or deleted is removed when you tap it. **Clear** empties the list.

While a monitor is connected, a banner shows its name and resolution, with a **Send to monitor** switch. On, each tool you open appears on the monitor and the phone keeps the controls. Off, tools stay on the phone; each tool's own monitor button still sends it. Without a monitor the banner is hidden and nothing asks for one.

## Tools

Each tool uses the same frosted-glass and dot-matrix design, and each one can also show its content on a connected monitor.

- **Photos**: pick photos; swipe, arrow keys or the buttons change them; pinch or double-tap to zoom (the monitor follows); slideshow with crossfade.
- **PDF**: read PDFs page by page with a page bar, zoom and arrow keys. Tap the pen to draw with a finger, or draw with a stylus. Undo, pen, highlighter, clear. "Save annotated copy" writes a new PDF; the original is not changed. (The copy currently stores pages as pictures, so its text is no longer selectable.)
- **Make PDF**: turn pictures into a PDF. Add several at once, hold and drag thumbnails to reorder, turn, crop, and pick a look (Original, Enhance, Grayscale, Black & white for documents). Page size: Fit to image, Short (8.5" × 11"), Long (8.5" × 13"), A4, Legal, A5 or B5, with orientation, fit or fill, margins and quality. Pictures are stored as JPEG, so files stay small. Saved PDFs can be opened in the PDF viewer or shared.
- **Write**: a word processor that works like Google Docs. Styles (Normal, Title, Heading 1-3), fonts, size, bold, italic, underline, strikethrough, text colour, highlight, alignment, bullet/checklist/numbered lists, indent, images, tables and page breaks. You write on paper pages (Letter, Legal, Tabloid, Statement, Executive, A3, A4, A5, B5; portrait or landscape; four margin presets) with a document outline. Saves automatically. Saves .docx (with fonts, images, tables, page breaks and page setup) and .md; opens .docx, .md and .txt. Supports the usual Docs keyboard shortcuts. On a monitor it shows the whole editor, and the phone becomes a touchpad. Table cells hold plain text, and a table taller than a page is not split.
- **Videos** (needs a monitor for now; it plays on the monitor only): a video player built on [libVLC](https://code.videolan.org/videolan/libvlcjni) (LGPL). The phone becomes a remote with glass controls; keyboard and media keys work. Settings cover monitor mode, speed, captions (tracks or .srt/.vtt), audio track, screen fit, loop, ambient backdrop and stats.
- **Diagnostics**: the original display tests (find the monitor, show different content, open another app on it), from a small link at the bottom of the home screen.

Fonts are open fonts bundled with the app (licences in `assets/fonts/licenses`). Arial, Calibri, Times New Roman, Courier New and Georgia are drawn with metric-compatible stand-ins (Arimo, Carlito, Tinos, Cousine, Gelasio), and Word files keep the real names.

## Offline

Voyager has no internet permission. Nothing you open or make leaves the phone.

## Using a monitor

Connect the monitor (USB-C or a dock) and turn on mirroring. Voyager finds the monitor and shows the open tool on it while the phone keeps its own controls.

## Install

Download `Voyager-v<version>.apk` from the latest entry under **Releases** on GitHub and open it on the phone.

Voyager uses the app ID `app.voyager`. Older builds called "Display Test" used `test.display`, so Android installs Voyager as a separate app. You can uninstall Display Test after installing Voyager. The unsaved Write draft and settings kept inside Display Test are not carried over; files you saved to your phone's storage are not affected.

## Build

Run `./build.sh`. It needs JDK 17 or newer, Gradle 8.9 or newer and the Android SDK (platform 34), and writes `Voyager-v<version>.apk`. Builds are for arm64 devices.

## Tests

`gradle testReleaseUnitTest` runs the JUnit tests in `test/` on the computer, with [Robolectric](https://robolectric.org) (MIT) standing in for Android. They write documents to Word and Markdown and read them back, and lay out the home screen at phone and tablet sizes, with and without a monitor, saving pictures to `build/screenshots/` (also kept with each GitHub run). GitHub runs them on every push, and a release is only published when they pass.

## Versions

The first release is v1. Each change after it gets the next number (v1.1, v1.2, ...): raise `versionName` and `versionCode` in `AndroidManifest.xml`. Pushing to `main` then builds and publishes that release. It needs the `SIGNING_KEY_BASE64` repository secret.

## History

Voyager started as **Display Test**, an app that checked whether a Xiaomi Pad 8 could show separate content on an external monitor (an HP P224) without root or developer mode.

- v1-v1.1: the monitor could show the app's own content; opening other apps such as Chrome on the monitor failed with a permission denial.
- v1.2-v1.7: video playback on the monitor, from pausing in the background and stuttering at 4K to 0 dropped frames on a 1080p movie with libVLC.
- v1.8-v1.10: picture placement fixed and the interface polished.
- v1.11: Videos, Photos, PDF and Write tools.
- v1.12-v1.13: Write rebuilt like Google Docs; the whole editor on the monitor with the tablet as a touchpad.
- v1.14: removed the presentation window test, which sent the monitor back to mirroring.
- v1.15: paper pages, page setup, fonts, images, tables and page breaks in Write.
- v1.16: Make PDF.
- v1.17: layout fits phone screens.
- v1.18: renamed to Voyager.
- v1.20: phone-first home screen with Recent files and a monitor banner with Send to monitor. Opening a photo or PDF without a monitor no longer shows "No monitor found".
- v1.19: Word files and the Write draft open again: since v1.11 they were read as empty pages on the device. Formats read from files no longer run on to the end of the document. No internet permission; the browser test left Diagnostics. Clearer errors, smaller memory use when adding pictures to Write on Android 8, and the newer Back and full-screen APIs.

v1.15 to v1.17 were never tested on a device.
