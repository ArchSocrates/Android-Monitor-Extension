package app.voyager;

import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;

/** PDF pages on the monitor, with pen and highlighter ink drawn on the tablet. */
public class PdfActivity extends GlassActivity {
    private static final int PICK = 1;
    private static final int SAVE = 2;
    private static final float PEN_WIDTH = 0.0035f;
    private static final float MARKER_WIDTH = 0.022f;
    private static final int MARKER_COLOR = 0x66FFD60A;

    private Uri doc;
    private String docName = "";
    // Only used on the worker thread.
    private ParcelFileDescriptor file;
    private PdfRenderer renderer;

    private int pageCount;
    private int index;
    private final Zoom zoom = new Zoom();
    private final HashMap<Integer, ArrayList<Stroke>> ink = new HashMap<>();
    private boolean annotating;
    private boolean highlighter;
    private int penColor = Ui.RED;
    private boolean dirty;
    private boolean wantMonitor;
    private long backArmedAt;
    private Stroke drawing;

    private StageView preview;
    private StageView monitorPage;
    private GlyphIcon penButton;
    private GlyphIcon penTool;
    private GlyphIcon markerTool;
    private View top, row, bottom, tools, empty;
    private LineText pageNow;
    private LineText pageTotal;
    private LineSeekBar pageBar;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        preview = new StageView(this, zoom);
        preview.setPageShadow(true);
        root.addView(preview, match());
        attachInput();

        empty = emptyState("OPEN A PDF", GlyphIcon.OPEN, this::open);
        top = topBar(circle(GlyphIcon.BACK, 0.5f, this::leave), circle(GlyphIcon.SETTINGS, 0.44f, () -> openSheet(settings())), null);
        title.setText("PDF");
        subtitle.setText("Open a PDF to show it on the monitor");

        penButton = circle(GlyphIcon.PEN, 0.42f, this::toggleAnnotate);
        row = fiveRow(circle(GlyphIcon.STOP, 0.4f, this::stopShowing),
                circle(GlyphIcon.PREV_PAGE, 0.4f, () -> goTo(index - 1)),
                penButton,
                circle(GlyphIcon.NEXT_PAGE, 0.4f, () -> goTo(index + 1)),
                circle(GlyphIcon.OPEN, 0.42f, this::open));
        FrameLayout.LayoutParams rp = at(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        rp.bottomMargin = Ui.dp(116);
        root.addView(row, rp);

        // Ink tools: undo, pen, highlighter, clear. Shown while annotating.
        LinearLayout t = new LinearLayout(this);
        t.setGravity(Gravity.CENTER);
        t.setBackground(new Ui.Glass(-1, Ui.GLASS));
        t.setPadding(Ui.dp(14), Ui.dp(8), Ui.dp(14), Ui.dp(8));
        int s = Ui.dp(48);
        GlyphIcon undo = new GlyphIcon(this, GlyphIcon.UNDO, false, 0.5f);
        Ui.pressable(undo, 0.88f, this::undoInk);
        penTool = new GlyphIcon(this, GlyphIcon.PEN, false, 0.5f);
        Ui.pressable(penTool, 0.88f, () -> setTool(false));
        markerTool = new GlyphIcon(this, GlyphIcon.HIGHLIGHT, false, 0.5f);
        Ui.pressable(markerTool, 0.88f, () -> setTool(true));
        GlyphIcon clear = new GlyphIcon(this, GlyphIcon.CLEAR, false, 0.5f);
        Ui.pressable(clear, 0.88f, this::clearInk);
        View[] items = {undo, penTool, markerTool, clear};
        for (int i = 0; i < items.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(s, s);
            if (i > 0) p.leftMargin = Ui.dp(i == 2 ? 8 : 20);
            t.addView(items[i], p);
        }
        tools = t;
        tools.setVisibility(View.GONE);
        FrameLayout.LayoutParams tp = at(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tp.topMargin = Ui.dp(96);
        root.addView(tools, tp);
        setTool(false);

        FrameLayout bar = new FrameLayout(this);
        bar.setBackground(new Ui.Glass(-1, Ui.GLASS));
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(Ui.dp(20), 0, Ui.dp(20), 0);
        float cell = Ui.dp(3);
        int width = (int) Math.ceil(LineText.widthFor("0000", cell)) + Ui.dp(8);
        pageNow = new LineText(this, cell, Ui.WHITE, false);
        pageTotal = new LineText(this, cell, Ui.WHITE, false);
        pageBar = new LineSeekBar(this);
        pageBar.setListener(new LineSeekBar.Listener() {
            public void onScrub(float f) { pageNow.setText(String.valueOf(pageFor(f) + 1)); }
            public void onSeek(float f) { goTo(pageFor(f)); }
        });
        line.addView(pageNow, new LinearLayout.LayoutParams(width, -1));
        line.addView(pageBar, new LinearLayout.LayoutParams(0, -1, 1));
        line.addView(pageTotal, new LinearLayout.LayoutParams(width, -1));
        bar.addView(line, match());
        bottom = bar;
        FrameLayout.LayoutParams bp = at(-1, Ui.dp(64), Gravity.BOTTOM);
        bp.leftMargin = bp.rightMargin = bp.bottomMargin = Ui.dp(28);
        root.addView(bottom, bp);

        setFading(new View[] {top, row, bottom}, new float[] {-Ui.dp(18), Ui.dp(18), Ui.dp(18)});
        finishLayout();
        updateEmpty();
        // Opened from the PDF maker with the file it just made, or from Recent files.
        if (getIntent().getData() != null) load(getIntent().getData());
    }

    private int pageFor(float f) { return Math.round(f * Math.max(0, pageCount - 1)); }

    private void updateEmpty() {
        boolean none = pageCount == 0;
        empty.setVisibility(none ? View.VISIBLE : View.GONE);
        row.setVisibility(none ? View.GONE : View.VISIBLE);
        bottom.setVisibility(none ? View.GONE : View.VISIBLE);
    }

    // ---------------------------------------------------------------- opening and pages

    private void open() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/pdf");
        startActivityForResult(i, PICK);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request == PICK) load(data.getData());
        else if (request == SAVE) saveTo(data.getData());
    }

    private void load(Uri uri) {
        String name = displayName(uri);
        worker.execute(() -> {
            try {
                closeRenderer();
                file = getContentResolver().openFileDescriptor(uri, "r");
                renderer = new PdfRenderer(file);
                int count = renderer.getPageCount();
                handler.post(() -> {
                    doc = uri;
                    docName = name;
                    pageCount = count;
                    ink.clear();
                    dirty = false;
                    title.setText(name);
                    updateEmpty();
                    Recents.add(this, Recents.PDF, name, uri);
                    if (autoMonitor()) stage();
                    goTo(0);
                });
            } catch (Exception e) {
                handler.post(() -> show("Could not open this PDF. It may be password-protected or damaged."));
            }
        });
    }

    private void closeRenderer() {
        try {
            if (renderer != null) renderer.close();
            if (file != null) file.close();
        } catch (Exception e) {
            Ui.warn("Could not close the PDF", e);
        }
        renderer = null;
        file = null;
    }

    private String displayName(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                return n.toLowerCase().endsWith(".pdf") ? n.substring(0, n.length() - 4) : n;
            }
        } catch (Exception e) {
            Ui.warn("No file name for " + u, e);
        }
        return "Document";
    }

    private ArrayList<Stroke> inkFor(int page) {
        ArrayList<Stroke> list = ink.get(page);
        if (list == null) {
            list = new ArrayList<>();
            ink.put(page, list);
        }
        return list;
    }

    private void goTo(int page) {
        if (pageCount == 0) return;
        page = Math.max(0, Math.min(pageCount - 1, page));
        index = page;
        zoom.reset();
        pageNow.setText(String.valueOf(page + 1));
        pageTotal.setText(String.valueOf(pageCount));
        pageBar.setFraction(pageCount > 1 ? (float) page / (pageCount - 1) : 0);
        subtitle.setText("Page " + (page + 1) + " of " + pageCount);
        ArrayList<Stroke> strokes = inkFor(page);
        preview.setStrokes(strokes);
        if (monitorPage != null) monitorPage.setStrokes(strokes);
        final int at = page;
        int[] box = monitorSize();
        worker.execute(() -> {
            if (renderer == null) return;
            try {
                PdfRenderer.Page p = renderer.openPage(at);
                float fit = Math.min((float) box[0] / p.getWidth(), (float) box[1] / p.getHeight()) * 1.6f;
                float cap = 3200f / Math.max(p.getWidth(), p.getHeight());
                float scale = Math.min(fit, cap);
                Bitmap b = Bitmap.createBitmap(Math.max(1, Math.round(p.getWidth() * scale)),
                        Math.max(1, Math.round(p.getHeight() * scale)), Bitmap.Config.ARGB_8888);
                b.eraseColor(0xFFFFFFFF);
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                p.close();
                handler.post(() -> {
                    if (at != index) return;
                    preview.setBitmap(b);
                    if (monitorPage != null) monitorPage.setBitmap(b);
                });
            } catch (Exception e) {
                handler.post(() -> show("Could not draw this page"));
            }
        });
    }

    private void stage() {
        if (pageCount == 0 || !ensureMonitor()) return;
        wantMonitor = true;
        StageService.show(this, PdfActivity.class, ctx -> {
            FrameLayout f = new FrameLayout(ctx);
            f.setBackgroundColor(0xFF0E0E10);
            monitorPage = new StageView(ctx, zoom);
            monitorPage.setPageShadow(true);
            monitorPage.setBitmap(preview.bitmap());
            monitorPage.setStrokes(inkFor(index));
            f.addView(monitorPage, new FrameLayout.LayoutParams(-1, -1));
            return f;
        });
    }

    private void stopShowing() {
        StageService.stop(this);
        wantMonitor = false;
        monitorPage = null;
        show("Stopped showing on the monitor");
    }

    private void refresh() {
        preview.invalidate();
        if (monitorPage != null) monitorPage.invalidate();
    }

    // ---------------------------------------------------------------- ink

    private void toggleAnnotate() {
        if (pageCount == 0) return;
        annotating = !annotating;
        penButton.setColor(annotating ? Ui.RED : Ui.WHITE);
        if (annotating) {
            zoom.reset();
            refresh();
            tools.setVisibility(View.VISIBLE);
            tools.setAlpha(0f);
            tools.setTranslationY(-Ui.dp(12));
            tools.animate().alpha(1).translationY(0).setDuration(300).setInterpolator(Ui.EASE).start();
            show("Draw with your finger or pen. Tap the pen again to stop.");
        } else {
            tools.animate().alpha(0).translationY(-Ui.dp(12)).setDuration(220)
                    .withEndAction(() -> tools.setVisibility(View.GONE)).start();
        }
    }

    private void setTool(boolean marker) {
        highlighter = marker;
        penTool.setColor(marker ? Ui.WHITE : Ui.RED);
        markerTool.setColor(marker ? Ui.RED : Ui.WHITE);
    }

    private void undoInk() {
        ArrayList<Stroke> list = inkFor(index);
        if (!list.isEmpty()) {
            list.remove(list.size() - 1);
            dirty = true;
            refresh();
        }
    }

    private void clearInk() {
        ArrayList<Stroke> list = inkFor(index);
        if (list.isEmpty()) return;
        list.clear();
        dirty = true;
        refresh();
        show("Cleared this page's ink");
    }

    private void attachInput() {
        ScaleGestureDetector pinch = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                zoom.zoomBy(d.getScaleFactor());
                refresh();
                return true;
            }
        });
        GestureDetector gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            public boolean onDown(MotionEvent e) { return true; }
            public boolean onSingleTapConfirmed(MotionEvent e) {
                setControls(!controlsShown);
                return true;
            }
            public boolean onDoubleTap(MotionEvent e) {
                if (zoom.scale > 1) {
                    zoom.reset();
                } else {
                    PointF p = preview.toImage(e.getX(), e.getY());
                    zoom.scale = 2f;
                    if (p != null) {
                        zoom.fx = Math.max(0, Math.min(1, p.x));
                        zoom.fy = Math.max(0, Math.min(1, p.y));
                    }
                }
                refresh();
                return true;
            }
            public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                Bitmap bm = preview.bitmap();
                if (zoom.scale <= 1 || bm == null) return false;
                zoom.pan(dx, dy, preview.getWidth(), preview.getHeight(), bm.getWidth(), bm.getHeight());
                refresh();
                return true;
            }
            public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (zoom.scale > 1 || Math.abs(vx) < Math.abs(vy) || Math.abs(vx) < 1200) return false;
                goTo(index + (vx < 0 ? 1 : -1));
                return true;
            }
        });
        preview.setOnTouchListener((v, e) -> {
            boolean stylus = e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS;
            if ((annotating || stylus) && preview.bitmap() != null && (drawing != null || e.getPointerCount() == 1)) {
                draw(e);
                return true;
            }
            pinch.onTouchEvent(e);
            if (!pinch.isInProgress()) gestures.onTouchEvent(e);
            return true;
        });
    }

    private void draw(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                drawing = highlighter ? new Stroke(MARKER_COLOR, MARKER_WIDTH, true) : new Stroke(penColor, PEN_WIDTH, false);
                inkFor(index).add(drawing);
                addPoint(e.getX(), e.getY());
                break;
            case MotionEvent.ACTION_MOVE:
                if (drawing == null) return;
                for (int h = 0; h < e.getHistorySize(); h++) addPoint(e.getHistoricalX(h), e.getHistoricalY(h));
                addPoint(e.getX(), e.getY());
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (drawing != null) dirty = true;
                drawing = null;
                break;
            default:
                break;
        }
        refresh();
    }

    private void addPoint(float x, float y) {
        PointF p = preview.toImage(x, y);
        if (p != null && drawing != null) drawing.add(p.x, p.y);
    }

    // ---------------------------------------------------------------- saving

    private void saveCopy() {
        if (pageCount == 0) return;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/pdf");
        i.putExtra(Intent.EXTRA_TITLE, docName + " (annotated).pdf");
        startActivityForResult(i, SAVE);
    }

    /**
     * Copies the PDF with the ink added as lines on top of each page, so its text stays text.
     * The original file is not changed. A file Voyager can't rewrite (protected or damaged) is
     * saved as pictures of its pages instead, as before.
     */
    private void saveTo(Uri target) {
        show("Saving...");
        final HashMap<Integer, ArrayList<Stroke>> snapshot = new HashMap<>();
        for (java.util.Map.Entry<Integer, ArrayList<Stroke>> en : ink.entrySet()) snapshot.put(en.getKey(), new ArrayList<>(en.getValue()));
        final Uri source = doc;
        worker.execute(() -> {
            String why;
            try {
                java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
                try (java.io.InputStream in = getContentResolver().openInputStream(source)) {
                    if (in == null) throw new java.io.IOException("could not read the PDF");
                    byte[] buf = new byte[1 << 16];
                    for (int n; (n = in.read(buf)) > 0; ) all.write(buf, 0, n);
                }
                PdfFile file = new PdfFile(all.toByteArray());
                ArrayList<PdfBuild.Part> parts = new ArrayList<>();
                for (int i = 0; i < file.pageCount(); i++) {
                    PdfBuild.Part part = new PdfBuild.Part(file, i);
                    part.ink = snapshot.get(i);
                    parts.add(part);
                }
                try (OutputStream stream = getContentResolver().openOutputStream(target, "wt")) {
                    java.io.BufferedOutputStream out = new java.io.BufferedOutputStream(stream, 1 << 16);
                    PdfBuild.write(parts, out, docName, null, null);
                    out.flush();
                }
                handler.post(() -> {
                    dirty = false;
                    show("Saved an annotated copy");
                });
                return;
            } catch (Exception | OutOfMemoryError e) {
                Ui.warn("Annotated copy as lines failed; saving pictures of the pages", e instanceof Exception ? (Exception) e : new java.io.IOException(e.toString()));
                why = e instanceof PdfFile.Protected ? "it is password-protected" : "Voyager can't rewrite this PDF";
            }
            final String reason = why;
            savePictures(target, snapshot, reason);
        });
    }

    /** The old way: every page as a picture with its ink on top. Text can no longer be selected. */
    private void savePictures(Uri target, HashMap<Integer, ArrayList<Stroke>> snapshot, String reason) {
        worker.execute(() -> {
            PdfDocument out = new PdfDocument();
            try (OutputStream stream = getContentResolver().openOutputStream(target, "wt")) {
                Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
                pen.setStyle(Paint.Style.STROKE);
                pen.setStrokeCap(Paint.Cap.ROUND);
                pen.setStrokeJoin(Paint.Join.ROUND);
                Paint image = new Paint(Paint.FILTER_BITMAP_FLAG);
                for (int i = 0; i < pageCount; i++) {
                    PdfRenderer.Page p = renderer.openPage(i);
                    int w = p.getWidth(), h = p.getHeight();
                    Bitmap b = Bitmap.createBitmap(w * 2, h * 2, Bitmap.Config.ARGB_8888);
                    b.eraseColor(0xFFFFFFFF);
                    p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                    p.close();
                    PdfDocument.Page page = out.startPage(new PdfDocument.PageInfo.Builder(w, h, i + 1).create());
                    Canvas c = page.getCanvas();
                    c.save();
                    c.scale(0.5f, 0.5f);
                    c.drawBitmap(b, 0, 0, image);
                    c.restore();
                    ArrayList<Stroke> strokes = snapshot.get(i);
                    if (strokes != null) {
                        for (Stroke s : strokes) {
                            pen.setColor(s.color);
                            pen.setStrokeWidth(s.width * w);
                            c.drawPath(s.path(w, h), pen);
                        }
                    }
                    out.finishPage(page);
                    b.recycle();
                }
                out.writeTo(stream);
                handler.post(() -> {
                    dirty = false;
                    show("Saved an annotated copy as pictures, because " + reason);
                });
            } catch (Exception e) {
                handler.post(() -> show("Could not save: " + e.getMessage()));
            } finally {
                out.close();
            }
        });
    }

    // ---------------------------------------------------------------- settings, keys, leaving

    private Page settings() {
        return new Page("PDF", list -> {
            if (pageCount > 0) {
                action(list, "Merge, split, arrange or compress", () -> {
                    closeSheet();
                    startActivity(new Intent(this, PdfToolsActivity.class).setData(doc).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                });
                action(list, "Save annotated copy", () -> {
                    closeSheet();
                    saveCopy();
                });
                row(list, "Pen colour", colourName(penColor), () -> push(new Page("PEN COLOUR", l -> {
                    int[] colours = {Ui.RED, 0xFF111111, 0xFF2F6BFF, 0xFFFFFFFF};
                    String[] names = {"Red", "Black", "Blue", "White"};
                    for (int i = 0; i < colours.length; i++) {
                        final int c = colours[i];
                        choice(l, names[i], penColor == c, () -> penColor = c);
                    }
                })));
                row(list, "Go to page", (index + 1) + " of " + pageCount, () -> push(new Page("PAGE", l -> {
                    for (int i = 0; i < pageCount; i++) {
                        final int at = i;
                        choice(l, "Page " + (i + 1), i == index, () -> goTo(at));
                    }
                })));
            }
            if (StageService.showing(PdfActivity.class)) {
                danger(list, "Stop showing on monitor", () -> {
                    stopShowing();
                    closeSheet();
                });
            }
            action(list, "Open another PDF", () -> {
                closeSheet();
                open();
            });
        });
    }

    private static String colourName(int c) {
        if (c == Ui.RED) return "Red";
        if (c == 0xFF111111) return "Black";
        if (c == 0xFF2F6BFF) return "Blue";
        return "White";
    }

    /** Leaving with unsaved ink needs a second press, so it is not lost by accident. */
    private void leave() {
        long now = System.currentTimeMillis();
        if (dirty && now - backArmedAt > 3000) {
            backArmedAt = now;
            show("Your ink isn't saved. Go back again to leave, or save from Settings.");
            return;
        }
        finish();
    }

    @Override
    protected void onBack() {
        if (!pages.isEmpty()) {
            pop();
            return;
        }
        leave();
    }

    @Override
    protected boolean onWheelZoom(float factor, MotionEvent e) {
        PointF p = inside(preview, e);
        Bitmap bm = preview.bitmap();
        if (p == null || bm == null) return false;
        zoom.zoomAt(factor, p.x, p.y, preview.getWidth(), preview.getHeight(), bm.getWidth(), bm.getHeight());
        refresh();
        return true;
    }

    private long wheelTurned;

    /** The wheel turns pages; on a zoomed page it moves the page instead. */
    @Override
    protected boolean onWheel(float down, float across, MotionEvent e) {
        Bitmap bm = preview.bitmap();
        if (bm == null || inside(preview, e) == null) return false;
        if (zoom.scale > 1) {
            float step = Ui.dp(64);
            zoom.pan(across * step, -down * step, preview.getWidth(), preview.getHeight(), bm.getWidth(), bm.getHeight());
            refresh();
            return true;
        }
        // A touchpad sends many small turns for one swipe; one page each quarter second is enough.
        if (down != 0 && e.getEventTime() - wheelTurned > 250) {
            wheelTurned = e.getEventTime();
            goTo(index + (down < 0 ? 1 : -1));
        }
        return true;
    }

    @Override
    protected boolean onKey(KeyEvent e) {
        int code = e.getKeyCode();
        boolean ctrl = e.isCtrlPressed();
        boolean used;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_PAGE_UP: case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_SPACE: case KeyEvent.KEYCODE_MOVE_HOME: case KeyEvent.KEYCODE_MOVE_END:
            case KeyEvent.KEYCODE_PLUS: case KeyEvent.KEYCODE_EQUALS: case KeyEvent.KEYCODE_MINUS: case KeyEvent.KEYCODE_0:
            case KeyEvent.KEYCODE_P: case KeyEvent.KEYCODE_O:
                used = true;
                break;
            case KeyEvent.KEYCODE_Z: case KeyEvent.KEYCODE_S:
                used = true;
                break;
            default:
                used = false;
        }
        if (!used || e.getAction() != KeyEvent.ACTION_DOWN) return used;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_PAGE_UP: goTo(index - 1); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_SPACE: goTo(index + 1); break;
            case KeyEvent.KEYCODE_MOVE_HOME: goTo(0); break;
            case KeyEvent.KEYCODE_MOVE_END: goTo(pageCount - 1); break;
            case KeyEvent.KEYCODE_PLUS: case KeyEvent.KEYCODE_EQUALS: zoom.zoomBy(1.25f); refresh(); break;
            case KeyEvent.KEYCODE_MINUS: zoom.zoomBy(0.8f); refresh(); break;
            case KeyEvent.KEYCODE_0: zoom.reset(); refresh(); break;
            case KeyEvent.KEYCODE_P: toggleAnnotate(); break;
            case KeyEvent.KEYCODE_O: open(); break;
            case KeyEvent.KEYCODE_Z: if (ctrl) undoInk(); break;
            case KeyEvent.KEYCODE_S: if (ctrl) saveCopy(); else stopShowing(); break;
            default: break;
        }
        wake();
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (wantMonitor && pageCount > 0 && !StageService.showing(PdfActivity.class)) {
            monitorPage = null;
            stage();
        }
    }

    @Override
    protected void onDestroy() {
        worker.execute(this::closeRenderer);
        super.onDestroy();
    }
}
