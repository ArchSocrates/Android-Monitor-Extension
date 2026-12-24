# Voyager

Voyager is an offline productivity app for Android. It edits photos, works with PDFs and writes documents on your phone with no internet connection. Plug in a monitor and Voyager detects it, so you can send the tool you are using to the big screen and keep working on the phone.

The app works fully on the phone alone. The monitor is optional.

## Home screen

A big title, filters (All, Photos, PDFs, Documents, Videos, Plans) and a coloured card for each tool: Photos, Edit photo, Draw, PDF, PDF tools, Make PDF, Write, Videos, Calendar and Notes, two per row on a phone held upright and more on a wider screen. The **+** button at the bottom opens quick actions (new document, open a file, photos to PDF, combine PDFs, edit a photo, show photos, play a video); the folder button beside it opens any file in the right tool. The dots at the top open Diagnostics, Clear recent files and About. Below them, **Recent** lists what you opened or made, newest first, with the date; the filters apply to it too; tap one to open it again in its tool. Voyager keeps permission to read those files (and only those) so they still open after a restart, and gives it back when a file leaves the list. A file that was moved or deleted is removed when you tap it. **Clear** empties the list.

While a monitor is connected, a banner shows its name and resolution, with a **Send to monitor** switch. On, each tool you open appears on the monitor and the phone keeps the controls. Off, tools stay on the phone; each tool's own monitor button still sends it. Without a monitor the banner is hidden and nothing asks for one.

## Tools

Each tool uses the same design, and each one can also show its content on a connected monitor.

## Design

Since v2 Voyager has a Jupiter look: frosted glass over a dark background where a banded planet, its Great Red Spot and two thin orbits are drawn in fine lines. Colours are ivory, ochre, tan and the rust red of the Great Red Spot. Icons are line drawings with ochre accents, labels are spaced capitals, sliders are fine rulers, and titles sit between ruled lines. The app icon is the Voyager spacecraft in silhouette on black (an adaptive icon, with a one-colour version for Android 13 themed icons).

- **Photos**: pick photos; swipe, arrow keys or the buttons change them; pinch or double-tap to zoom (the monitor follows); slideshow with crossfade.
- **Edit photo**: open a photo (or tap **Edit this photo** in Photos' settings, or press E). Tools along the bottom:
  - **Crop**: free, or Original, 1:1, 4:5, 3:2, 16:9 and 9:16; turn; flip left-right or top-bottom.
  - **Adjust**: brightness, contrast, saturation and warmth.
  - **Filter**: Vivid, Mono, Noir, Sepia, Warm, Cool, Fade and Vintage, each with a preview.
  - **Text**: in the bundled fonts, bold or italic, in ten colours. Drag to move, pull the corner dot to size, the top dot to turn; double-tap to change the words.
  - **Shapes**: box, circle, line and arrow, outlined or filled. Bring to front, copy, delete.

  Undo and redo every step (Ctrl+Z, Ctrl+Y). **Save** as JPG (quality 70 to 95), PNG, PDF, PDF for printing (300 dpi), PowerPoint or Word, at the original size or smaller (3840, 2400, 1600 or 1080 px). The original photo is never changed. Editing uses a copy at most 2048 px across, so large photos stay quick; saving reads the original again at the size you chose (up to 4800 px).
- **PDF**: read PDFs page by page with a page bar, zoom and arrow keys. Tap the pen to draw with a finger, or draw with a stylus. Undo, pen, highlighter, clear. "Save annotated copy" writes a new PDF with the ink drawn as lines on top of each page, so the text stays selectable and the file stays small; the original is not changed. Password-protected or badly damaged PDFs are saved as pictures of their pages instead, and Voyager says so.
- **PDF tools**: open one or more PDFs; their pages appear as a grid, each in its own shape. Tap pages to select them, then turn, move earlier or later, move to the start or end, copy or delete them (with undo); **Add PDF** puts another file's pages at the end. **Save** writes one PDF in the new order (merge, reorder, rotate, delete), just the selected pages, or several PDFs into a folder (split: every page, every 2, 5 or 10 pages, or a new file at each selected page). **Compress** makes the pictures inside smaller (light, recommended or strong) while the text stays text. **Save as pictures** writes JPG or PNG pages at 150 or 300 dpi. Pages are copied as they are, without being redrawn, by Voyager's own PDF reader and writer (no library). Bookmarks, form fields and links to other pages are not carried into the new file. Password-protected PDFs can't be changed.
- **Make PDF**: turn pictures into a PDF. Add several at once, hold and drag thumbnails to reorder, turn, crop, and pick a look (Original, Enhance, Grayscale, Black & white for documents). Page size: Fit to image, Short (8.5" × 11"), Long (8.5" × 13"), A4, Legal, A5 or B5, with orientation, fit or fill, margins and quality. Each page has its own shape: with Fit to image, a portrait picture makes a portrait page and a landscape one a landscape page; with a paper size and Auto orientation, each page turns to suit its picture. The thumbnails show each page's shape before you save. **Save** offers PDF, PDF for printing (300 dpi), JPG or PNG (one picture per page, into a folder you choose), PowerPoint (one slide per page) and Word (one page per page, each with its own size and orientation). PowerPoint has one slide size per file, so slides take the first page's shape and other pages are fitted inside. Pictures are stored as JPEG, so files stay small. Saved files can be opened or shared.
- **Write**: a word processor that works like Google Docs. Styles (Normal, Title, Heading 1-3), fonts, size, bold, italic, underline, strikethrough, text colour, highlight, alignment, bullet/checklist/numbered lists, indent, images, tables and page breaks. You write on paper pages (Letter, Legal, Tabloid, Statement, Executive, A3, A4, A5, B5; portrait or landscape; four margin presets) with a document outline. Saves automatically. Saves .docx (with fonts, images, tables, page breaks and page setup) and .md; opens .docx, .md and .txt. Supports the usual Docs keyboard shortcuts. On a monitor it shows the whole editor, and the phone becomes a touchpad.

  **Tables, like Word:** tap a table to edit it on the page. Tap a cell and type; drag across cells to select them. Like Google Docs, a ruler appears above the table and another beside it: drag a mark on the top ruler to move the line between two columns (the last mark changes the table's width), drag a mark on the side ruler to make a row taller, tap part of a ruler to select that column or row, and tap the corner square to select the whole table. Hold a cell for a menu (insert, delete, merge, split, borders, properties).

  The toolbar stays as it is while you are in a table, and its buttons work on the cells: bold, italic, underline, strikethrough, text colour, highlight, font and size format the selected text in the cell you are typing in, or all the text of every selected cell, and the alignment buttons move text across the cell. Styles, lists and indents don't apply in cells and are dimmed. **Edit table** appears at the start of the toolbar; it opens Word's table tools in a panel on the right, so the toolbar doesn't get crowded:
  - **Select** a cell, row, column or the whole table.
  - **Insert** a row above or below, a column left or right. **Delete** cells (shift cells left or up), rows, columns or the table.
  - **Merge** the selected cells or unmerge them; **Split cells** into a number of columns and rows; **Draw lines** turns on a pencil: draw across a cell to divide it into two rows, or down to divide it into two columns.
  - **Cell size:** even rows, even columns, and AutoFit to contents, to the window or fixed column widths.
  - **Alignment:** nine places for text in its cell, text direction (turned down or up), wrap text, cell margins.
  - **Design:** table styles (border colour, shaded header row and banded rows), style options (header row, total row, banded rows, first column, last column, banded columns), shading, and borders (all, outside, inside, none, top, bottom, left, right, inside horizontal, inside vertical) with a pen colour and weight from ¼ to 3 pt.
  - **Data:** sort by a column, A to Z or Z to A (numbers by value), with or without a header row; formulas like Word's: =SUM(ABOVE), =AVERAGE(LEFT), cell names (A1) and ranges (A1:B3), + − × ÷ ^ and %, SUM, AVERAGE, COUNT, MAX, MIN, PRODUCT, ABS, INT, ROUND, MOD and SIGN, with a number format; they are worked out again when the cells change. Repeat header rows at the top of each page. Convert to text (cells split by paragraphs, tabs, commas or semicolons).
  - **Properties:** the table's width and alignment on the line; a row's height (automatic, at least or exactly); a column's width in inches; a cell's vertical alignment, wrapping and margins.
  - Save as PDF; Done.

  The insert table menu has Docs' grid, **Insert table…** for an exact number of rows and columns with AutoFit, **Draw table** (a one-cell table with the pencil on) and, when text is selected, **Convert text to table** (split at tabs, commas, semicolons or one cell per paragraph).

  All of it is saved in .docx and read back from Word files, including borders cell by cell, row heights, header rows, text direction, cell margins, table width and alignment, and formula fields. Like Word, a table that reaches the bottom of a page carries on at the top of the next one, a whole row at a time, and the header rows are repeated at the top of each page it carries on to; a merged cell that crosses a page end is split too. Cells hold formatted text but not lists, headings, pictures or tables; a single row taller than a page is cut off at the page end; Word's own table styles (colours from a style sheet) are not read, only the colours set in the cells; and spacing between cells is not supported.

  **Save → PDF** writes the pages exactly as Write lays them out on screen: same line breaks, same page breaks, same margins. Text stays real text (you can select and search it, and its fonts are embedded), so it is sharp at any zoom; pictures are kept at up to 300 dpi of their size on the page. The PDF opens in Voyager's PDF tool or can be shared.

  **Word to PDF:** open the .docx in Write, then Save as PDF (in the settings menu, the table tools, or Save as → PDF). This works offline, but it is a conversion through Write, not Word itself, so the PDF has what Write can show: text with its styles, fonts, sizes, colours and highlights, alignment, lists, indents, pictures in line with the text, tables (with merged and shaded cells, borders, cell alignment, text direction, row heights and formulas), page breaks, page size and margins. When a Word file has things Write can't show, Write names them when it opens the file and again under the saved PDF: headers and footers (with page numbers), footnotes and endnotes, text boxes, charts, equations, shapes, pictures placed beside the text (shown in line), columns (shown as one), tracked changes (shown as accepted), comments, Word's table styles, and different page setups per section. Spacing between paragraphs and Word's exact line spacing are not kept either (Write spaces lines 1.15 apart with no gap between paragraphs), so pages can break in different places than in Word. A copy that matches Word exactly would need a full Office layout engine such as LibreOffice's, which adds well over 100 MB to the app; Voyager doesn't include one.
- **Videos** (needs a monitor for now; it plays on the monitor only): a video player built on [libVLC](https://code.videolan.org/videolan/libvlcjni) (LGPL). The phone becomes a remote with glass controls; keyboard and media keys work. Settings cover monitor mode, speed, captions (tracks or .srt/.vtt), audio track, audio delay (moves the sound against the picture in steps from 50 ms to 1 second, up to 5 seconds each way, and is remembered; useful on a TV cast screen, which often plays the sound and picture a little apart), screen fit, loop, ambient backdrop and stats.
- **Draw**: a page to draw on with a pen, marker, highlighter and eraser, and lines, arrows, rectangles and ovals (outlined or filled), in 18 colours and six sizes. The bar under the title picks the tool and size; the big button picks the colour; undo and redo sit beside it. Two fingers move and zoom the page. A stylus draws a wider line the harder it presses, and **Finger draws** can be turned off so only the stylus draws while fingers move the page. Settings start a new drawing, open **My drawings** (with a picture of each, to open or delete), rename it, change the page colour (white, paper, grey, blackboard, navy, black) and its lines (dots, lines, squares), choose the page shape for a new page (this screen, 16:9 for a monitor, 4:3, square, A4), put a photo under the drawing to draw on, and clear the page (undo brings it back). Drawings are saved on the phone as you draw. Export saves a PNG picture (3000 pixels wide) or a PDF. On a monitor the page shows full size and follows each line as you draw it. Keys: P pen, M marker, H highlighter, E eraser, L line, A arrow, R rectangle, O oval, [ and ] size, 0 fit the page, Ctrl+Z and Ctrl+Y undo and redo.
- **Calendar**: a calendar kept on the phone, with Month, Week, Day and Agenda views. Swipe sideways or use the arrows to move on; the calendar button goes back to today. Tap a day in the month to see its events below (beside the month when the screen is wide), and tap it again to add one; in Week and Day, tap an empty hour to add an event there and tap an event to change it. Events have a title, a start and end (or all day, over one or more days), a place, notes, a colour, a repeat (every day, week, month or year; the 31st falls on the last day of shorter months) and a reminder (from when it starts to a day before), shown as a notification even when Voyager is closed and set again after the phone restarts. Overlapping events share the hour side by side. Settings change the view and the first day of the week, go to any date, and import or export **.ics** files, so events move to and from Google Calendar, Outlook or another phone without a network. The monitor button shows the month, or the week or day timeline, large on a monitor or TV. Keys: arrows or Page Up/Down move on, T today, N new event, M/W/D/A the views. Editing a repeating event changes every repeat, and deleting it deletes them all; Voyager does not read or change the phone's other calendars.
- **Notes**: notes and checklists, laid out as cards in columns, pinned ones first. Search finds words in titles, text and list items. In a note, the bar at the bottom turns it into a checklist (a line per item) and back, pins it, colours it, shows it on the monitor or deletes it. In a checklist, Enter starts the next item, Backspace in an empty item removes it, and ticked items move under the list, where **Remove ticked** clears them. Every change is saved as you type. Deleted notes wait 30 days in **Recently deleted** (the bin button) to be brought back. Settings share a note, save it as a .txt file, or import a text file as a note ("[ ]" lines become a checklist). Ctrl+N makes a note, Ctrl+F searches, Esc goes back.
- **Diagnostics**: the original display tests (find the monitor, show different content, open another app on it), from a small link at the bottom of the home screen.

Fonts are open fonts bundled with the app (licences in `assets/fonts/licenses`). Arial, Calibri, Times New Roman, Courier New and Georgia are drawn with metric-compatible stand-ins (Arimo, Carlito, Tinos, Cousine, Gelasio), and Word files keep the real names.

## Offline

Voyager has no internet permission. Nothing you open or make leaves the phone.

## Using a monitor

Connect the monitor (USB-C or a dock) and turn on mirroring. Voyager finds the monitor and shows the open tool on it while the phone keeps its own controls.

**Cast to TV:** a TV that supports wireless casting (Miracast, Smart View, Screen mirroring) works the same way. Choose **Cast to TV** in the home screen's menu (the dots), under the monitor banner, or press any tool's monitor button while nothing is connected: Voyager opens Android's own cast screen, where you pick the TV. Once it connects, Android treats it as a second display, so Voyager shows the open tool on it like on a cable monitor. Voyager does not send anything itself, so it still needs no internet permission and works offline. It does not find Chromecast or DLNA devices by itself the way VLC does, because that needs network access; to put the whole screen on a Chromecast, use Android's Cast option in the quick settings.

## Install

Download `Voyager-v<version>.apk` from the latest entry under **Releases** on GitHub and open it on the phone.

Voyager uses the app ID `app.voyager`. Older builds called "Display Test" used `test.display`, so Android installs Voyager as a separate app. You can uninstall Display Test after installing Voyager. The unsaved Write draft and settings kept inside Display Test are not carried over; files you saved to your phone's storage are not affected.

## Build

Run `./build.sh`. It needs JDK 17 or newer, Gradle 8.9 or newer and the Android SDK (platform 34), and writes `Voyager-v<version>.apk`. Builds are for arm64 devices.

## Tests

`gradle testReleaseUnitTest` runs the JUnit tests in `test/` on the computer, with [Robolectric](https://robolectric.org) (MIT) standing in for Android. They write documents to Word and Markdown and read them back; save pages in every format and check their sizes; turn, flip, crop, colour and draw on photos and check the pixels; read PDFs made by other programs (cross-reference streams, object streams, incremental updates, damaged and protected files, from `test/fixtures/make.py`), then merge, split, turn, compress and annotate them; open a Word file made by another program in Write and check every line of its PDF pages is where the editor shows it; edit a table on the page through its rulers, the toolbar and the table tools, and check its merged cells, colours, alignment, header rows, borders, row heights, text direction, formulas and formatted cell text survive a .docx round trip; split, draw, sort and work out formulas in tables; split a long table across pages and check nothing is drawn in the margins; drive Make PDF, PDF tools and the photo editor from opening to saving; and lay out the home screen at phone and tablet sizes, with and without a monitor, saving pictures to `build/screenshots/` (also kept with each GitHub run). GitHub runs them on every push, and a release is only published when they pass.

## Versions

The first release is v1. Each change after it gets the next number (v1.1, v1.2, ..., then v2): raise `versionName` and `versionCode` in `AndroidManifest.xml`. Pushing to `main` then builds and publishes that release. It needs the `SIGNING_KEY_BASE64` repository secret.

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
- v1.19: Word files and the Write draft open again: since v1.11 they were read as empty pages on the device. Formats read from files no longer run on to the end of the document. No internet permission; the browser test left Diagnostics. Clearer errors, smaller memory use when adding pictures to Write on Android 8, and the newer Back and full-screen APIs.
- v1.20: phone-first home screen with Recent files and a monitor banner with Send to monitor. Opening a photo or PDF without a monitor no longer shows "No monitor found".
- v1.21: Edit photo (crop, adjust, filters, text, shapes, undo, save as JPG, PNG, PDF, PowerPoint or Word). Make PDF saves in the same formats, and its thumbnails show each page's shape.
- v2: PDF tools (merge, split, reorder, turn, delete, compress, save as pictures). Save annotated copy keeps the text, with the ink as lines. New Jupiter design with line icons and lettering instead of dot-matrix, and a Voyager app icon.

- v2.1: Write saves PDFs that match its pages, with real text. Opening a Word file names what Write can't show from it. Long paragraphs in Write no longer spread their lines further apart line by line, and an opened document gets its line spacing straight away.
- v2.2: cleaner home screen with filters, coloured tool cards, a + menu of quick actions, a menu behind the dots, and soft, springy press and entrance animations throughout.
- v2.3: Word-like tables in Write: edit cells on the page, a table toolbar, merged cells, nine cell alignments, cell colours, table styles, header rows and column resizing, all saved in .docx; Save as PDF straight from the settings menu.
- v2.4: formatted text in table cells (bold, italic, underline, strikethrough, colour, highlight, font, size); tables carry on across pages a row at a time, with the header row repeated.
- v2.5: Word's table tools: rulers above and beside a table like Google Docs, Edit table with the tools in a panel on the right, split cells, draw lines, delete cells, borders cell by cell, sort, formulas, AutoFit, row heights, table width and alignment, text direction, cell margins, style options, convert text to table and back, and an Insert Table dialog.
- v2.6: in Write, a drag over a table scrolls the page (hold a cell, then drag, to select cells); pinch to zoom the page from 40% to 300% with sideways scrolling; arrow keys and Tab move between cells.
- v2.7: Cast to TV: opens Android's cast screen to pick a TV that supports wireless casting; the tools then show on it like on a monitor.
- v2.8: Videos on a cast TV: an audio delay setting to line up sound and picture; seeking jumps to the nearest keyframe, which is much quicker in a 4K film than an exact seek; the Stats card also shows how long the picture took to start.
- v2.9: audio delay reaches 5 seconds, with 1 second steps: a cast TV can show the picture 1-2 seconds after the sound.
- v3.0: Calendar: month, week, day and agenda views, repeating events, reminders, .ics import and export, and the monitor.
- v3.1: Notes: notes and checklists with search, pins, colours, Recently deleted and the monitor. A screen's title capsule now widens when its title gets longer (it cut long PDF and document names short).
- v3.2: Draw: pen, marker, highlighter, eraser and shapes, colours and sizes, zoom, stylus pressure, a photo to draw on, saved drawings, PNG and PDF export, and the monitor.

v1.15 to v1.17, v1.21 and v2 to v3.2 were never tested on a device.
