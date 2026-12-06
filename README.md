# Android Monitor Extension

A test app that checks whether a Xiaomi Pad 8 can show separate content on an external monitor without root or developer mode. It does not provide screen extension yet.

## Tools (v1.11)

The app opens on a home screen with four tools. Each shows its content on the monitor, keeps showing it while you use other apps, and uses the same glass and dot-matrix design.

- **Videos**: the video player below.
- **Photos**: pick photos; swipe, arrow keys or the buttons change them; pinch or double-tap to zoom (the monitor follows); slideshow with crossfade.
- **PDF**: pages on the monitor; page bar, zoom, arrow keys. Tap the pen to draw with a finger, or just draw with a stylus. Undo, pen, highlighter, clear. "Save annotated copy" writes a new PDF with pages as pictures; the original is not changed.
- **Make PDF**: turn pictures into a PDF. Add several at once (add more any time), hold and drag thumbnails to reorder, turn, crop, and pick a look (Original, Enhance, Grayscale, Black & white for documents). Page size: Fit to image (each page is the picture's shape) or Short (8.5" × 11"), Long (8.5" × 13"), A4, Legal, A5 or B5, with orientation (auto per picture, portrait or landscape), fit or fill, margins and quality. The preview shows each page as it will come out, also on the monitor. Pictures are stored as JPEG in the PDF, so files stay small. Saved PDFs can be opened in the PDF viewer or shared.
- **Write**: works like Google Docs. Title and save status at the top (tap to rename), a toolbar with undo/redo, styles (Normal, Title, Heading 1-3), fonts, font size, bold, italic, underline, strikethrough, text colour, highlight, alignment, bullet/checklist/numbered lists, indent, clear formatting, insert image, insert table (drag across a grid to pick its size; tap a table to edit its cells), page break (Ctrl+Enter) and page setup. You write on white pages like Docs' print layout: Letter, Legal, Tabloid, Statement, Executive, A3, A4, A5 or B5, portrait or landscape, with Normal, Narrow, Moderate or Wide margins. Left rail: keyboard and document outline. Saves automatically on the tablet, and to your file if this app created it. Docs keyboard shortcuts (Ctrl+B/I/U, Alt+Shift+5, Ctrl+Alt+0-3, Ctrl+Shift+7/8/9, Ctrl+Shift+L/E/R, Ctrl+[ and ], Ctrl+\\, Tab in lists). On the monitor it shows the whole editor: title, toolbar (showing what is active), heading outline and page, with your selection and a red caret. While it is on the monitor, the tablet becomes a touchpad: tap to place the cursor, drag to select, two fingers to scroll; type on the keyboard. Saves .docx (with fonts, images, tables, page breaks and page setup) and .md; opens .docx, .md and .txt. Table cells hold plain text, and a table taller than a page is not split. Fonts are open fonts bundled with the app (licences in assets/fonts/licenses); Arial, Calibri, Times New Roman, Courier New and Georgia are drawn with metric-compatible stand-ins (Arimo, Carlito, Tinos, Cousine, Gelasio), and Word files keep the real names.

## Video player (v1.8)

Playback uses VLC's engine, [libVLC](https://code.videolan.org/videolan/libvlcjni) (LGPL). The tablet screen is a remote with frosted-glass controls, dot-matrix type and mirror-symmetric layouts.

- **Top**: Back and Captions on the left, Stats and Settings on the right, title in the middle.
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

v1 on a Xiaomi Pad 8 with an HP P224: 1 and 2 passed; 3 failed with a permission denial. v1.1: 4 failed with the same denial; 5 showed the page on the monitor. v1.2 played video but paused on leaving the app. v1.3 played in the background but lagged with a 4K video. v1.4 still lagged, also with the preview off. VLC plays the same scene smoothly. v1.5 still stuttered. v1.6 stuttered on a 1080p 23.976 fps H.264 movie. v1.7 measured 0 dropped frames. v1.8 drew the picture at the bottom of the monitor and Screen fit had no effect. v1.9 placed the picture correctly. v1.10 polished the interface. v1.11 added the tools. v1.12 rebuilt Write like Google Docs. v1.13 showed the whole editor on the monitor with the tablet as a touchpad. With the presentation window test on, the monitor went back to mirroring whenever the app came to the front; v1.14 removes that test and turns off switches left on from earlier versions. v1.15 adds paper pages, page setup, fonts, images, tables and page breaks to Write; not yet tested on a device. v1.16 adds Make PDF; not yet tested on a device. v1.17 fits phones: the layout scales down on small screens and the home tiles wrap into rows.

## Build

See `build.sh` (JDK 17, Gradle, Android SDK). Builds are for arm64 devices.

## Versions

The first release is v1. Each change after it gets the next number (v1.1, v1.2, ...): raise `versionName` and `versionCode` in `AndroidManifest.xml`. Pushing to `main` then builds and publishes that release. It needs the `SIGNING_KEY_BASE64` repository secret.
