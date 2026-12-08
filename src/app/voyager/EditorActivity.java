package app.voyager;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The photo editor: crop, turn and flip; brightness, contrast, saturation, warmth and filters;
 * text and shapes on top; undo and redo; then save as JPG, PNG, PDF, PowerPoint or Word.
 * Edits are kept as values (PhotoEdit) and drawn from a downsampled copy while editing; saving
 * reads the photo again at the size asked for.
 */
public class EditorActivity extends GlassActivity implements PhotoEdit.Faces {
    private static final int PICK = 1, SAVE = 2;
    /** Longest side of the copy edited on screen. */
    static final int WORK = 2048;
    private static final int PREVIEW = 1600;
    static final String[] TABS = {"CROP", "ADJUST", "FILTER", "TEXT", "SHAPES"};
    static final int CROP = 0, ADJUST = 1, FILTER = 2, TEXT = 3, SHAPES = 4;
    private static final String[] RATIO_NAMES = {"FREE", "ORIGINAL", "1:1", "4:5", "3:2", "16:9", "9:16"};
    private static final float[] RATIOS = {0, -1, 1, 4 / 5f, 3 / 2f, 16 / 9f, 9 / 16f};
    static final String[] SIZE_NAMES = {"Original", "Large (3840 px)", "Medium (2400 px)", "Small (1600 px)", "For messages (1080 px)"};
    static final int[] SIZES = {0, 3840, 2400, 1600, 1080};
    static final String[] QUALITY_NAMES = {"Best (95)", "High (90)", "Standard (80)", "Small file (70)"};
    static final int[] QUALITIES = {95, 90, 80, 70};
    private static final String[] SHAPE_NAMES = {"BOX", "CIRCLE", "LINE", "ARROW"};
    private static final int[] SHAPE_KINDS = {PhotoEdit.RECT, PhotoEdit.OVAL, PhotoEdit.LINE, PhotoEdit.ARROW};

    private SharedPreferences prefs;
    private Uri uri;
    private String name = "Photo";
    /** The photo at editing size, and the original's upright size. */
    Bitmap work;
    private int fullW, fullH;

    /** What is on screen now, and the state as of the last finished step (for undo). */
    PhotoEdit edit = new PhotoEdit();
    private PhotoEdit committed = edit.copy();
    private final ArrayDeque<PhotoEdit> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    PhotoEdit.Layer selected;

    int tab = -1;
    private int adjusting = PhotoEdit.BRIGHTNESS;
    private int ratio;

    private EditorView canvas, monitorCanvas;
    private PdfMakerActivity.CropView cropper;
    private LinearLayout tabBar, panel;
    private View top, empty, undoButton, redoButton, tools;
    boolean busy;
    private boolean wantMonitor;

    private final ExecutorService renderer = Executors.newSingleThreadExecutor();
    private PhotoEdit queued;
    private boolean rendering;
    private Bitmap[] filterThumbs;

    // ---------------------------------------------------------------- set-up

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("editor", MODE_PRIVATE);
        wantMonitor = Ui.sendToMonitor(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {0xFF15151A, 0xFF050506, 0xFF1A1416}));

        canvas = new EditorView(this, true);
        canvas.setPadding(Ui.dp(20), Ui.dp(148), Ui.dp(20), Ui.dp(264));
        root.addView(canvas, match());
        cropper = new PdfMakerActivity.CropView(this, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), new float[] {0, 0, 1, 1});
        cropper.setPadding(Ui.dp(32), Ui.dp(148), Ui.dp(32), Ui.dp(264));
        cropper.setVisibility(View.GONE);
        cropper.changed = () -> {
            edit.crop = cropper.crop.clone();
            commit();
        };
        root.addView(cropper, match());

        empty = emptyState("OPEN A PHOTO", GlyphIcon.PHOTO, this::pick);
        top = topBar(circle(GlyphIcon.BACK, 0.5f, this::onBack), circle(GlyphIcon.SAVE, 0.44f, this::openSave), null);
        title.setText("Edit photo");
        subtitle.setText("Open a photo to edit");

        // Undo and redo sit just under the top bar, out of the photo's way.
        LinearLayout history = new LinearLayout(this);
        history.setGravity(Gravity.CENTER);
        undoButton = circle(GlyphIcon.UNDO, 0.42f, this::undo);
        redoButton = circle(GlyphIcon.REDO, 0.42f, this::redo);
        history.addView(undoButton, new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44));
        rp.leftMargin = Ui.dp(20);
        history.addView(redoButton, rp);
        FrameLayout.LayoutParams hp = at(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hp.topMargin = Ui.dp(92);
        root.addView(history, hp);

        // The tool's own controls above a row of tool names.
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        bottom.addView(panel, new LinearLayout.LayoutParams(-1, Ui.dp(140)));
        FrameLayout capsule = new FrameLayout(this);
        capsule.setBackground(new Ui.Glass(-1, Ui.GLASS));
        HorizontalScrollView tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.setFillViewport(true);
        tabBar = new LinearLayout(this);
        tabBar.setGravity(Gravity.CENTER);
        tabBar.setPadding(Ui.dp(12), 0, Ui.dp(12), 0);
        tabScroll.addView(tabBar, new FrameLayout.LayoutParams(-1, -1));
        capsule.addView(tabScroll, match());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, Ui.dp(60));
        cp.topMargin = Ui.dp(8);
        bottom.addView(capsule, cp);
        FrameLayout.LayoutParams bp = at(-1, -2, Gravity.BOTTOM);
        bp.leftMargin = bp.rightMargin = Ui.dp(20);
        bp.bottomMargin = Ui.dp(28);
        root.addView(bottom, bp);
        tools = bottom;

        finishLayout();
        buildTabs();
        updateEmpty();

        ArrayList<Uri> given = Recents.uris(getIntent());
        if (!given.isEmpty()) open(given.get(0));
    }

    private void updateEmpty() {
        boolean none = work == null;
        empty.setVisibility(none ? View.VISIBLE : View.GONE);
        canvas.setVisibility(none ? View.INVISIBLE : View.VISIBLE);
        tools.setVisibility(none ? View.GONE : View.VISIBLE);
        undoButton.setAlpha(undo.isEmpty() ? 0.35f : 1f);
        redoButton.setAlpha(redo.isEmpty() ? 0.35f : 1f);
        ((View) undoButton.getParent()).setVisibility(none ? View.GONE : View.VISIBLE);
    }

    @Override
    public Typeface face(int font, boolean bold, boolean italic) { return Fonts.get(this).variant(font, bold, italic); }

    // ---------------------------------------------------------------- opening

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        startActivityForResult(i, PICK);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request == PICK) {
            open(data.getData());
        } else if (request == SAVE) {
            write(data.getData(), pending);
        }
    }

    void open(Uri u) {
        subtitle.setText("Opening…");
        worker.execute(() -> {
            int[] size = new int[2];
            Bitmap b;
            try {
                b = Images.decode(this, u, (w, h) -> {
                    size[0] = w;
                    size[1] = h;
                    return Math.min(1f, WORK / (float) Math.max(w, h));
                });
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Ui.warn("Could not open " + u, e);
                b = null;
            }
            String n = displayName(u);
            Bitmap opened = b;
            handler.post(() -> {
                if (opened == null) {
                    show("Could not open that photo");
                    subtitle.setText("Open a photo to edit");
                    return;
                }
                uri = u;
                name = n.isEmpty() ? "Photo" : n.replaceAll("\\.[A-Za-z0-9]+$", "");
                work = opened;
                fullW = size[0] > 0 ? size[0] : opened.getWidth();
                fullH = size[1] > 0 ? size[1] : opened.getHeight();
                edit = new PhotoEdit();
                committed = edit.copy();
                undo.clear();
                redo.clear();
                selected = null;
                filterThumbs = null;
                title.setText(name);
                Recents.add(this, Recents.PHOTOS, n, u);
                updateEmpty();
                setTab(ADJUST);
                requestRender();
                if (autoMonitor()) stage();
            });
        });
    }

    private String displayName(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (Exception e) {
            Ui.warn("No file name for " + u, e);
        }
        String last = u.getLastPathSegment();
        return last == null ? "" : last.substring(last.lastIndexOf('/') + 1);
    }

    // ---------------------------------------------------------------- undo

    /** Ends a step: what changed since the last one can now be undone. */
    void commit() {
        if (edit.same(committed)) return;
        undo.push(committed);
        if (undo.size() > 60) undo.removeLast();
        committed = edit.copy();
        redo.clear();
        updateEmpty();
        updateSubtitle();
    }

    void undo() {
        if (undo.isEmpty()) return;
        redo.push(edit.copy());
        restore(undo.pop());
    }

    void redo() {
        if (redo.isEmpty()) return;
        undo.push(edit.copy());
        restore(redo.pop());
    }

    private void restore(PhotoEdit e) {
        edit = e;
        committed = e.copy();
        selected = null;
        updateEmpty();
        if (tab == CROP) showCropper();
        buildPanel();
        requestRender();
    }

    // ---------------------------------------------------------------- drawing

    /** Draws the photo again from the newest edit; drags that come quicker than drawing skip frames. */
    void requestRender() {
        if (work == null) return;
        queued = edit.copy();
        if (!rendering) nextRender();
        updateSubtitle();
    }

    private void nextRender() {
        final PhotoEdit e = queued;
        queued = null;
        if (e == null) return;
        rendering = true;
        renderer.execute(() -> {
            Bitmap b = null;
            try {
                b = e.render(work, PREVIEW, this, false);
            } catch (OutOfMemoryError oom) {
                Ui.warn("Out of memory drawing the preview", oom);
            }
            final Bitmap done = b;
            handler.post(() -> {
                rendering = false;
                if (done != null) {
                    canvas.setBase(done);
                    if (monitorCanvas != null) monitorCanvas.setBase(done);
                }
                if (queued != null) nextRender();
            });
        });
    }

    void redraw() {
        canvas.invalidate();
        if (monitorCanvas != null) monitorCanvas.invalidate();
    }

    private void updateSubtitle() {
        if (work == null) return;
        int[] px = finalSize(0);
        subtitle.setText(px[0] + " × " + px[1] + (undo.isEmpty() ? "" : " · edited"));
    }

    /** The saved picture's pixels for a size choice (0 = the original's own). */
    int[] finalSize(int longest) {
        int[] c = edit.cropSize(fullW, fullH);
        float s = Math.min(1f, (longest > 0 ? longest : Export.MAX_SIDE) / (float) Math.max(c[0], c[1]));
        return new int[] {Math.max(1, Math.round(c[0] * s)), Math.max(1, Math.round(c[1] * s))};
    }

    // ---------------------------------------------------------------- tools

    private void buildTabs() {
        tabBar.removeAllViews();
        // The names shrink to fit narrow phones; all five always show.
        float letters = 0;
        for (String t : TABS) letters += DotFont.width(t, 1);
        int room = getResources().getDisplayMetrics().widthPixels - Ui.dp(40 + 24) - TABS.length * Ui.dp(14);
        float cell = Math.max(Ui.dp(1.2f), Math.min(Ui.dp(2.4f), room / letters));
        for (int i = 0; i < TABS.length; i++) {
            final int t = i;
            FrameLayout f = new FrameLayout(this);
            DotText label = new DotText(this, cell, i == tab ? Ui.WHITE : 0x80FFFFFF, false);
            label.setText(TABS[i]);
            f.addView(label, at(-2, -2, Gravity.CENTER));
            if (i == tab) f.setBackground(new Ui.Glass(-1, 0x33FFFFFF));
            f.setContentDescription(TABS[i].charAt(0) + TABS[i].substring(1).toLowerCase(Locale.ROOT));
            Ui.pressable(f, 0.92f, () -> setTab(t == tab ? -1 : t));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, Ui.dp(44), 1);
            f.setPadding(Ui.dp(7), 0, Ui.dp(7), 0);
            tabBar.addView(f, p);
        }
    }

    void setTab(int t) {
        if (tab == CROP && t != CROP) hideCropper();
        tab = t;
        if (t != TEXT && t != SHAPES && selected != null) {
            selected = null;
            redraw();
        }
        if (t == CROP) showCropper();
        buildTabs();
        buildPanel();
    }

    private void showCropper() {
        PhotoEdit whole = edit.copy();
        whole.crop = new float[] {0, 0, 1, 1};
        whole.layers.clear();
        cropper.setImage(whole.render(work, PREVIEW, this, false), edit.crop.clone());
        cropper.ratio = 0;
        if (ratio != 0) cropper.setRatio(ratioValue(ratio));
        cropper.setVisibility(View.VISIBLE);
        canvas.setVisibility(View.INVISIBLE);
    }

    private void hideCropper() {
        cropper.setVisibility(View.GONE);
        canvas.setVisibility(View.VISIBLE);
        requestRender();
    }

    private float ratioValue(int i) {
        if (RATIOS[i] >= 0) return RATIOS[i];
        boolean side = edit.rotation % 2 == 1;
        return side ? (float) fullH / fullW : (float) fullW / fullH;
    }

    void buildPanel() {
        panel.removeAllViews();
        if (work == null || tab < 0) return;
        switch (tab) {
            case CROP: cropPanel(); break;
            case ADJUST: adjustPanel(); break;
            case FILTER: filterPanel(); break;
            case TEXT: textPanel(); break;
            case SHAPES: shapePanel(); break;
            default: break;
        }
    }

    /** A scrolling row of controls, centred when they fit. */
    private LinearLayout strip() {
        HorizontalScrollView s = new HorizontalScrollView(this);
        s.setHorizontalScrollBarEnabled(false);
        s.setFillViewport(true);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        s.addView(row, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = Ui.dp(6);
        panel.addView(s, p);
        return row;
    }

    /** A glass pill with a dot-matrix label; lit when on. */
    private View chip(LinearLayout row, String label, boolean on, Runnable action) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(new Ui.Glass(-1, on ? 0x55FFFFFF : Ui.GLASS));
        DotText t = new DotText(this, Ui.dp(2.2f), on ? Ui.WHITE : 0xCCFFFFFF, false);
        t.setText(label);
        f.addView(t, at(-2, -2, Gravity.CENTER));
        f.setPadding(Ui.dp(16), 0, Ui.dp(16), 0);
        f.setContentDescription(label.toLowerCase(Locale.ROOT));
        Ui.pressable(f, 0.9f, action);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, Ui.dp(42));
        p.leftMargin = p.rightMargin = Ui.dp(4);
        row.addView(f, p);
        return f;
    }

    private void iconChip(LinearLayout row, int icon, String description, Runnable action) {
        View v = circle(icon, 0.42f, action);
        v.setContentDescription(description);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48));
        p.leftMargin = p.rightMargin = Ui.dp(6);
        row.addView(v, p);
    }

    private void cropPanel() {
        LinearLayout ratios = strip();
        for (int i = 0; i < RATIO_NAMES.length; i++) {
            final int r = i;
            chip(ratios, RATIO_NAMES[i], ratio == i, () -> {
                ratio = r;
                cropper.ratio = 0;
                if (r != 0) cropper.setRatio(ratioValue(r));
                edit.crop = cropper.crop.clone();
                commit();
                buildPanel();
            });
        }
        LinearLayout actions = strip();
        iconChip(actions, GlyphIcon.ROTATE, "Turn right", () -> {
            edit.turn();
            commit();
            showCropper();
        });
        chip(actions, "FLIP H", false, () -> {
            edit.flip(true);
            commit();
            showCropper();
        }).setContentDescription("flip left to right");
        chip(actions, "FLIP V", false, () -> {
            edit.flip(false);
            commit();
            showCropper();
        }).setContentDescription("flip top to bottom");
        chip(actions, "RESET", false, () -> {
            edit.crop = new float[] {0, 0, 1, 1};
            ratio = 0;
            commit();
            showCropper();
            buildPanel();
        });
        iconChip(actions, GlyphIcon.CHECK, "Done", () -> setTab(-1));
    }

    private void adjustPanel() {
        LinearLayout names = strip();
        for (int i = 0; i < PhotoEdit.ADJUSTMENTS.length; i++) {
            final int a = i;
            chip(names, PhotoEdit.ADJUSTMENTS[i].toUpperCase(Locale.ROOT), adjusting == i, () -> {
                adjusting = a;
                buildPanel();
            });
        }
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        DotSeekBar bar = new DotSeekBar(this);
        DotText value = new DotText(this, Ui.dp(2.2f), Ui.WHITE, false);
        value.setText(signed(edit.adjust[adjusting]));
        bar.setFraction((edit.adjust[adjusting] + 1) / 2);
        bar.setContentDescription(PhotoEdit.ADJUSTMENTS[adjusting]);
        bar.setListener(new DotSeekBar.Listener() {
            public void onScrub(float f) {
                float v = Math.abs(f - 0.5f) < 0.02f ? 0 : f * 2 - 1;
                edit.adjust[adjusting] = v;
                value.setText(signed(v));
                requestRender();
            }
            public void onSeek(float f) {
                onScrub(f);
                commit();
            }
        });
        row.addView(bar, new LinearLayout.LayoutParams(0, Ui.dp(44), 1));
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(Ui.dp(44), -2);
        vp.leftMargin = Ui.dp(6);
        row.addView(value, vp);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = Ui.dp(10);
        panel.addView(row, p);
    }

    static String signed(float v) {
        int n = Math.round(v * 100);
        return n > 0 ? "+" + n : String.valueOf(n);
    }

    private void filterPanel() {
        LinearLayout row = strip();
        int size = Ui.dp(64);
        for (int i = 0; i < PhotoEdit.FILTERS.length; i++) {
            final int f = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            ImageView pic = new ImageView(this);
            pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
            pic.setClipToOutline(true);
            pic.setBackground(new Ui.Glass(Ui.dp(12), Ui.GLASS));
            pic.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(View view, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), Ui.dp(12));
                }
            });
            if (filterThumbs != null && filterThumbs[i] != null) pic.setImageBitmap(filterThumbs[i]);
            if (edit.filter == i) pic.setForeground(rim(Ui.dp(12)));
            cell.addView(pic, new LinearLayout.LayoutParams(size, size));
            DotText label = new DotText(this, Ui.dp(1.8f), edit.filter == i ? Ui.WHITE : 0xAAFFFFFF, false);
            label.setText(PhotoEdit.FILTERS[i].toUpperCase(Locale.ROOT));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = Ui.dp(6);
            cell.addView(label, lp);
            cell.setContentDescription(PhotoEdit.FILTERS[i] + " filter");
            Ui.pressable(cell, 0.92f, () -> {
                edit.filter = f;
                commit();
                requestRender();
                buildPanel();
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.leftMargin = p.rightMargin = Ui.dp(5);
            row.addView(cell, p);
        }
        if (filterThumbs == null) makeFilterThumbs();
    }

    private void makeFilterThumbs() {
        final PhotoEdit base = edit.copy();
        base.layers.clear();
        final Bitmap small = Bitmap.createScaledBitmap(work, Math.max(1, work.getWidth() * Ui.dp(64) * 2 / Math.min(work.getWidth(), work.getHeight())),
                Math.max(1, work.getHeight() * Ui.dp(64) * 2 / Math.min(work.getWidth(), work.getHeight())), true);
        worker.execute(() -> {
            Bitmap[] thumbs = new Bitmap[PhotoEdit.FILTERS.length];
            for (int i = 0; i < thumbs.length; i++) {
                PhotoEdit e = base.copy();
                e.filter = i;
                e.adjust = new float[4];
                thumbs[i] = e.render(small, Ui.dp(64) * 2, null, false);
            }
            handler.post(() -> {
                filterThumbs = thumbs;
                if (tab == FILTER) buildPanel();
            });
        });
    }

    private static GradientDrawable rim(int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(radius);
        g.setStroke(Ui.dp(2), Ui.WHITE);
        return g;
    }

    private void textPanel() {
        LinearLayout row = strip();
        boolean text = selected != null && selected.kind == PhotoEdit.TEXT;
        chip(row, "ADD TEXT", false, () -> {
            PhotoEdit.Layer l = new PhotoEdit.Layer(PhotoEdit.TEXT);
            l.text = "Your text";
            l.size = 0.1f;
            l.bold = true;
            l.font = prefs.getInt("font", 0);
            l.color = lastColor();
            l.y = 0.5f + 0.06f * (edit.layers.size() % 5);
            edit.layers.add(l);
            selected = l;
            commit();
            redraw();
            buildPanel();
            editText(l);
        });
        if (text) {
            chip(row, "EDIT", false, () -> editText(selected));
            chip(row, "FONT", false, this::pickFont);
            chip(row, "B", selected.bold, () -> {
                selected.bold = !selected.bold;
                commit();
                redraw();
                buildPanel();
            }).setContentDescription("bold");
            chip(row, "I", selected.italic, () -> {
                selected.italic = !selected.italic;
                commit();
                redraw();
                buildPanel();
            }).setContentDescription("italic");
            layerActions(row);
            colors();
        } else {
            hint("Tap text on the photo to change it");
        }
    }

    private void shapePanel() {
        LinearLayout row = strip();
        boolean shape = selected != null && selected.kind != PhotoEdit.TEXT;
        for (int i = 0; i < SHAPE_NAMES.length; i++) {
            final int kind = SHAPE_KINDS[i];
            chip(row, SHAPE_NAMES[i], shape && selected.kind == kind, () -> {
                PhotoEdit.Layer l = new PhotoEdit.Layer(kind);
                l.size = kind == PhotoEdit.LINE || kind == PhotoEdit.ARROW ? 0.45f : 0.35f;
                l.aspect = kind == PhotoEdit.RECT ? 0.7f : 1;
                l.color = lastColor();
                edit.layers.add(l);
                selected = l;
                commit();
                redraw();
                buildPanel();
            });
        }
        if (shape) {
            LinearLayout second = strip();
            if (selected.kind == PhotoEdit.RECT || selected.kind == PhotoEdit.OVAL) chip(second, "FILL", selected.filled, () -> {
                selected.filled = !selected.filled;
                commit();
                redraw();
                buildPanel();
            });
            layerActions(second);
            colors();
        } else {
            hint("Add a shape, then drag it; pull the dot to size it");
        }
    }

    /** Bring forward, copy and delete, for the selected text or shape. */
    private void layerActions(LinearLayout row) {
        chip(row, "FRONT", false, () -> {
            edit.layers.remove(selected);
            edit.layers.add(selected);
            commit();
            redraw();
        }).setContentDescription("bring to front");
        chip(row, "COPY", false, () -> {
            PhotoEdit.Layer l = selected.copy();
            l.x = Math.min(0.95f, l.x + 0.04f);
            l.y = Math.min(0.95f, l.y + 0.04f);
            edit.layers.add(l);
            selected = l;
            commit();
            redraw();
        });
        chip(row, "DELETE", false, this::deleteSelected);
    }

    void deleteSelected() {
        if (selected == null) return;
        edit.layers.remove(selected);
        selected = null;
        commit();
        redraw();
        buildPanel();
    }

    private void colors() {
        LinearLayout row = strip();
        for (int color : PhotoEdit.COLORS) {
            View dot = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(color);
            boolean on = selected != null && selected.color == color;
            g.setStroke(Ui.dp(on ? 3 : 1), on ? Ui.WHITE : 0x55FFFFFF);
            dot.setBackground(g);
            dot.setContentDescription(String.format(Locale.ROOT, "colour #%06X", color & 0xFFFFFF));
            Ui.pressable(dot, 0.85f, () -> {
                if (selected == null) return;
                selected.color = color;
                prefs.edit().putInt("color", color).apply();
                commit();
                redraw();
                buildPanel();
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(30), Ui.dp(30));
            p.leftMargin = p.rightMargin = Ui.dp(5);
            row.addView(dot, p);
        }
    }

    private int lastColor() { return prefs.getInt("color", 0xFFFFFFFF); }

    private void hint(String s) {
        android.widget.TextView t = text(12, 0x99FFFFFF, false);
        t.setText(s);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = Ui.dp(12);
        panel.addView(t, p);
    }

    void editText(PhotoEdit.Layer l) {
        if (l == null || l.kind != PhotoEdit.TEXT) return;
        EditText field = new EditText(this);
        field.setText(l.text);
        field.setSelectAllOnFocus(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setTypeface(face(l.font, l.bold, l.italic));
        FrameLayout box = new FrameLayout(this);
        box.setPadding(Ui.dp(20), Ui.dp(8), Ui.dp(20), 0);
        box.addView(field);
        AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Text")
                .setView(box)
                .setPositiveButton("Done", (dialog, which) -> {
                    String s = field.getText().toString();
                    if (s.trim().isEmpty()) {
                        selected = l;
                        deleteSelected();
                        return;
                    }
                    l.text = s;
                    commit();
                    redraw();
                })
                .setNegativeButton("Cancel", null)
                .create();
        d.setOnShowListener(x -> {
            field.requestFocus();
            if (d.getWindow() != null) d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        });
        d.show();
    }

    private void pickFont() {
        PhotoEdit.Layer l = selected;
        if (l == null) return;
        openSheet(new Page("FONT", list -> {
            for (int i = 0; i < RichText.FONT_NAMES.length; i++) {
                final int f = i;
                choice(list, RichText.FONT_NAMES[i], l.font == i, () -> {
                    l.font = f;
                    prefs.edit().putInt("font", f).apply();
                    commit();
                    redraw();
                });
            }
        }));
    }

    // ---------------------------------------------------------------- the photo with things on top

    /** Shows the photo and draws text and shapes over it; on the phone they can be moved and sized. */
    final class EditorView extends View {
        private final boolean interactive;
        Bitmap base;
        final RectF shown = new RectF();
        private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG), outline = new Paint(Paint.ANTI_ALIAS_FLAG),
                handle = new Paint(Paint.ANTI_ALIAS_FLAG), shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private static final int NONE = 0, MOVE = 1, SIZE = 2, TURN = 3;
        private int mode = NONE;
        private float downX, downY, lastX, lastY, startSize, startDistance;
        private boolean moved;
        private long lastTap;
        private PhotoEdit.Layer lastTapped;

        EditorView(Context c, boolean interactive) {
            super(c);
            this.interactive = interactive;
            outline.setStyle(Paint.Style.STROKE);
            outline.setStrokeWidth(Ui.dp(1.5f));
            outline.setColor(Ui.WHITE);
            outline.setPathEffect(new android.graphics.DashPathEffect(new float[] {Ui.dp(6), Ui.dp(4)}, 0));
            handle.setColor(Ui.RED);
            shadow.setColor(0xFF000000);
            shadow.setShadowLayer(Ui.dp(14), 0, Ui.dp(4), 0x66000000);
        }

        void setBase(Bitmap b) {
            base = b;
            invalidate();
        }

        private void measureShown() {
            if (base == null) return;
            float aw = getWidth() - getPaddingLeft() - getPaddingRight(), ah = getHeight() - getPaddingTop() - getPaddingBottom();
            float s = Math.min(aw / base.getWidth(), ah / base.getHeight());
            float w = base.getWidth() * s, h = base.getHeight() * s;
            float x = getPaddingLeft() + (aw - w) / 2, y = getPaddingTop() + (ah - h) / 2;
            shown.set(x, y, x + w, y + h);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (base == null) return;
            measureShown();
            c.drawRect(shown, shadow);
            c.drawBitmap(base, null, shown, pic);
            c.save();
            c.clipRect(shown);
            c.translate(shown.left, shown.top);
            for (PhotoEdit.Layer l : edit.layers) PhotoEdit.drawLayer(c, l, shown.width(), shown.height(), EditorActivity.this);
            c.restore();
            if (interactive && selected != null && edit.layers.contains(selected)) drawSelection(c, selected);
        }

        private void drawSelection(Canvas c, PhotoEdit.Layer l) {
            float w = shown.width(), h = shown.height();
            float[] b = PhotoEdit.box(l, w, h, EditorActivity.this);
            float pad = Ui.dp(8);
            c.save();
            c.translate(shown.left + l.x * w, shown.top + l.y * h);
            c.rotate(l.angle);
            c.drawRect(-b[0] / 2 - pad, -b[1] / 2 - pad, b[0] / 2 + pad, b[1] / 2 + pad, outline);
            c.restore();
            float[] s = sizeHandle(l), t = turnHandle(l);
            c.drawCircle(s[0], s[1], Ui.dp(9), handle);
            if (t != null) {
                c.drawCircle(t[0], t[1], Ui.dp(8), handle);
            }
        }

        /** The dot that sizes the layer, in view pixels. */
        private float[] sizeHandle(PhotoEdit.Layer l) {
            float w = shown.width(), h = shown.height();
            float[] b = PhotoEdit.box(l, w, h, EditorActivity.this);
            float pad = Ui.dp(8);
            boolean line = l.kind == PhotoEdit.LINE || l.kind == PhotoEdit.ARROW;
            float[] p = PhotoEdit.fromLocal(l, b[0] / 2 + (line ? 0 : pad), line ? 0 : b[1] / 2 + pad, w, h);
            return new float[] {p[0] + shown.left, p[1] + shown.top};
        }

        /** The dot that turns it (lines turn with their size dot). */
        private float[] turnHandle(PhotoEdit.Layer l) {
            if (l.kind == PhotoEdit.LINE || l.kind == PhotoEdit.ARROW) return null;
            float w = shown.width(), h = shown.height();
            float[] b = PhotoEdit.box(l, w, h, EditorActivity.this);
            float[] p = PhotoEdit.fromLocal(l, 0, -b[1] / 2 - Ui.dp(30), w, h);
            return new float[] {p[0] + shown.left, p[1] + shown.top};
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (!interactive || base == null) return false;
            measureShown();
            float x = e.getX(), y = e.getY();
            float w = shown.width(), h = shown.height();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    downX = lastX = x;
                    downY = lastY = y;
                    moved = false;
                    mode = NONE;
                    float reach = Ui.dp(26);
                    if (selected != null) {
                        float[] s = sizeHandle(selected), t = turnHandle(selected);
                        if (Math.hypot(x - s[0], y - s[1]) < reach) mode = SIZE;
                        else if (t != null && Math.hypot(x - t[0], y - t[1]) < reach) mode = TURN;
                        if (mode == SIZE) {
                            startSize = selected.size;
                            startDistance = Math.max(1, (float) Math.hypot(x - (shown.left + selected.x * w), y - (shown.top + selected.y * h)));
                        }
                    }
                    if (mode == NONE) {
                        PhotoEdit.Layer hit = edit.hit(x - shown.left, y - shown.top, w, h, Ui.dp(12), EditorActivity.this);
                        if (hit != null) {
                            boolean changedTab = selected != hit;
                            selected = hit;
                            mode = MOVE;
                            int want = hit.kind == PhotoEdit.TEXT ? TEXT : SHAPES;
                            if (tab != want) setTab(want);
                            else if (changedTab) buildPanel();
                        }
                    }
                    if (getParent() != null && mode != NONE) getParent().requestDisallowInterceptTouchEvent(true);
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (Math.hypot(x - downX, y - downY) > Ui.dp(6)) moved = true;
                    PhotoEdit.Layer l = selected;
                    if (l == null || mode == NONE) return true;
                    float unit = Math.min(w, h);
                    if (mode == MOVE) {
                        l.x = Math.max(0, Math.min(1, l.x + (x - lastX) / w));
                        l.y = Math.max(0, Math.min(1, l.y + (y - lastY) / h));
                    } else if (mode == SIZE) {
                        float px = x - shown.left, py = y - shown.top;
                        if (l.kind == PhotoEdit.TEXT) {
                            float d = (float) Math.hypot(x - (shown.left + l.x * w), y - (shown.top + l.y * h));
                            l.size = Math.max(0.02f, Math.min(1.5f, startSize * d / startDistance));
                        } else if (l.kind == PhotoEdit.LINE || l.kind == PhotoEdit.ARROW) {
                            float dx = px - l.x * w, dy = py - l.y * h;
                            l.size = Math.max(0.03f, 2 * (float) Math.hypot(dx, dy) / unit);
                            l.angle = snap((float) Math.toDegrees(Math.atan2(dy, dx)));
                        } else {
                            float[] local = PhotoEdit.toLocal(l, px, py, w, h);
                            float pad = Ui.dp(8);
                            float bw = Math.max(unit * 0.03f, 2 * (Math.abs(local[0]) - pad)), bh = Math.max(unit * 0.03f, 2 * (Math.abs(local[1]) - pad));
                            l.size = bw / unit;
                            l.aspect = bh / bw;
                        }
                    } else if (mode == TURN) {
                        float cx = shown.left + l.x * w, cy = shown.top + l.y * h;
                        l.angle = snap((float) Math.toDegrees(Math.atan2(y - cy, x - cx)) + 90);
                    }
                    lastX = x;
                    lastY = y;
                    redraw();
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    if (!moved) {
                        long now = System.currentTimeMillis();
                        if (mode == MOVE && selected != null && selected == lastTapped && now - lastTap < 350) editText(selected);
                        else if (mode == NONE && selected != null) {
                            selected = null;
                            buildPanel();
                        }
                        lastTap = now;
                        lastTapped = selected;
                    }
                    mode = NONE;
                    commit();
                    invalidate();
                    return true;
                }
                default:
                    mode = NONE;
                    commit();
                    return true;
            }
        }
    }

    /** Snaps an angle to the nearest quarter turn when within 4 degrees. */
    static float snap(float degrees) {
        float a = ((degrees % 360) + 360) % 360;
        for (int q = 0; q <= 360; q += 90) if (Math.abs(a - q) < 4) return q % 360;
        return a;
    }

    // ---------------------------------------------------------------- saving

    Export.Format pending = Export.Format.JPG;

    private void openSave() {
        if (work == null) {
            pick();
            return;
        }
        if (busy) return;
        if (selected != null) {
            selected = null;
            redraw();
        }
        openSheet(saveSheet());
    }

    private Page saveSheet() {
        return new Page("SAVE AS", list -> {
            int size = Math.min(prefs.getInt("size", 0), SIZES.length - 1), quality = Math.min(prefs.getInt("quality", 1), QUALITIES.length - 1);
            int[] px = finalSize(SIZES[size]);
            row(list, "Picture size", (size == 0 ? "Original" : SIZE_NAMES[size].replaceAll(" \\(.*", "")) + " · " + px[0] + " × " + px[1],
                    () -> push(new Page("PICTURE SIZE", l -> {
                        for (int i = 0; i < SIZES.length; i++) {
                            final int s = i;
                            int[] p = finalSize(SIZES[i]);
                            choice(l, SIZE_NAMES[i].replaceAll(" \\(.*", "") + "  ·  " + p[0] + " × " + p[1], prefs.getInt("size", 0) == i,
                                    () -> prefs.edit().putInt("size", s).apply());
                        }
                    })));
            row(list, "JPG quality", QUALITY_NAMES[quality], () -> push(new Page("JPG QUALITY", l -> {
                for (int i = 0; i < QUALITIES.length; i++) {
                    final int q = i;
                    choice(l, QUALITY_NAMES[i], prefs.getInt("quality", 1) == i, () -> prefs.edit().putInt("quality", q).apply());
                }
            })));
            Export.Format[] order = {Export.Format.JPG, Export.Format.PNG, Export.Format.PDF, Export.Format.PRINT_PDF, Export.Format.PPTX, Export.Format.DOCX};
            for (Export.Format f : order) {
                String note = f == Export.Format.JPG ? "Photo, small file" : f == Export.Format.PNG ? "Every pixel kept, larger file" : f.note;
                row(list, f.label, note, () -> {
                    closeSheet();
                    pending = f;
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType(f.mime);
                    i.putExtra(Intent.EXTRA_TITLE, name + " edited" + (f == Export.Format.PRINT_PDF ? " (print)" : "") + "." + f.extension);
                    startActivityForResult(i, SAVE);
                });
            }
        });
    }

    /** Reads the original again, as large as the chosen size needs, and draws the edit on it. */
    Bitmap renderFull(PhotoEdit e, int longest) throws IOException {
        int[] c = e.cropSize(fullW, fullH);
        int target = longest > 0 ? Math.min(longest, Math.max(c[0], c[1])) : Math.min(Export.MAX_SIDE, Math.max(c[0], c[1]));
        // How much of the original's long side the crop keeps, to read just enough pixels.
        float kept = Math.max(c[0], c[1]) / (float) Math.max(fullW, fullH);
        int read = Math.min(Math.max(fullW, fullH), Math.round(target / Math.max(0.05f, kept)) + 2);
        Bitmap src = uri == null ? work : Images.decode(this, uri, Math.min(read, 8000));
        try {
            return e.render(src, target, this, true);
        } finally {
            if (src != work) src.recycle();
        }
    }

    void write(Uri out, Export.Format f) {
        if (work == null || busy) return;
        busy = true;
        final PhotoEdit e = edit.copy();
        final int size = SIZES[Math.min(prefs.getInt("size", 0), SIZES.length - 1)];
        final int quality = QUALITIES[Math.min(prefs.getInt("quality", 1), QUALITIES.length - 1)];
        subtitle.setText("Saving…");
        worker.execute(() -> {
            String error = null;
            try (OutputStream raw = getContentResolver().openOutputStream(out, "wt")) {
                if (raw == null) throw new IOException("could not open the file");
                BufferedOutputStream o = new BufferedOutputStream(raw, 1 << 16);
                if (f.picture()) {
                    Bitmap b = renderFull(e, size);
                    if (f == Export.Format.JPG) {
                        Bitmap white = PhotoEdit.onWhite(b);
                        b.recycle();
                        b = white;
                    }
                    b.compress(f == Export.Format.PNG ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, quality, o);
                    b.recycle();
                } else {
                    Export.write(f, Collections.singletonList(page(e)), o, name, null);
                }
                o.flush();
            } catch (Exception | OutOfMemoryError x) {
                Ui.warn("Could not save " + out, x);
                error = x instanceof OutOfMemoryError ? "not enough memory; choose a smaller picture size" : x.getMessage() == null ? x.getClass().getSimpleName() : x.getMessage();
            }
            long bytes = 0;
            try (Cursor c = getContentResolver().query(out, new String[] {OpenableColumns.SIZE}, null, null, null)) {
                if (c != null && c.moveToFirst()) bytes = c.getLong(0);
            } catch (Exception x) {
                Ui.warn("No file size for " + out, x);
            }
            final String failed = error;
            final long length = bytes;
            handler.post(() -> {
                busy = false;
                updateSubtitle();
                if (failed != null) {
                    show("Could not save: " + failed);
                    return;
                }
                // Recent files open in Voyager's own viewers, which show PDFs and pictures.
                if (f == Export.Format.PDF || f == Export.Format.PRINT_PDF) Recents.add(this, Recents.PDF, displayName(out), out);
                else if (f.picture()) Recents.add(this, Recents.PHOTOS, displayName(out), out);
                openSheet(donePage(out, f, length));
            });
        });
    }

    /** The edited photo as a page whose long side is 11 inches, for PDF, PowerPoint and Word. */
    private Export.Page page(PhotoEdit e) {
        int[] c = e.cropSize(fullW, fullH);
        float s = 792f / Math.max(c[0], c[1]);
        final float wPt = c[0] * s, hPt = c[1] * s;
        return new Export.Page() {
            public float widthPt() { return wPt; }
            public float heightPt() { return hPt; }
            public Bitmap render(int w, int h) throws IOException {
                Bitmap b = renderFull(e, Math.max(w, h));
                Bitmap white = PhotoEdit.onWhite(b);
                b.recycle();
                if (white.getWidth() == w && white.getHeight() == h) return white;
                Bitmap exact = Bitmap.createScaledBitmap(white, w, h, true);
                white.recycle();
                return exact;
            }
        };
    }

    private Page donePage(Uri out, Export.Format f, long bytes) {
        return new Page("SAVED", list -> {
            String size = bytes <= 0 ? "" : bytes < 1 << 20 ? Math.max(1, bytes >> 10) + " KB" : String.format(Locale.ROOT, "%.1f MB", bytes / 1048576f);
            LinearLayout info = rowShell(list);
            info.addView(label(displayName(out), Ui.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
            info.addView(label(f.label.replaceAll(" \\(.*", "") + (size.isEmpty() ? "" : " · " + size), 0x99FFFFFF));
            action(list, "Open", () -> {
                closeSheet();
                if (f == Export.Format.PDF || f == Export.Format.PRINT_PDF) {
                    startActivity(new Intent(this, PdfActivity.class).setData(out).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                    return;
                }
                try {
                    startActivity(Intent.createChooser(new Intent(Intent.ACTION_VIEW).setDataAndType(out, f.mime)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Open with"));
                } catch (Exception x) {
                    show("No app here opens " + f.label);
                }
            });
            action(list, "Share", () -> {
                Intent send = new Intent(Intent.ACTION_SEND).setType(f.mime).putExtra(Intent.EXTRA_STREAM, out)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(send, "Share"));
            });
            action(list, "Keep editing", this::closeSheet);
        });
    }

    // ---------------------------------------------------------------- monitor

    private void stage() {
        if (work == null || PlayerService.monitor(this) == null || !Settings.canDrawOverlays(this) || !wantMonitor) return;
        StageService.show(this, EditorActivity.class, ctx -> {
            FrameLayout f = new FrameLayout(ctx);
            f.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {0xFF1A1A1F, 0xFF0A0A0C}));
            monitorCanvas = new EditorView(ctx, false);
            int pad = Math.round(monitorSize()[1] * 0.05f);
            monitorCanvas.setPadding(pad, pad, pad, pad);
            f.addView(monitorCanvas, new FrameLayout.LayoutParams(-1, -1));
            handler.post(this::requestRender);
            return f;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (work != null && autoMonitor() && !StageService.showing(EditorActivity.class)) stage();
    }

    @Override
    protected void onDestroy() {
        if (StageService.showing(EditorActivity.class)) StageService.stop(this);
        renderer.shutdownNow();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- keys and leaving

    @Override
    protected void onBack() {
        if (!pages.isEmpty()) {
            super.onBack();
            return;
        }
        if (tab == CROP) {
            setTab(-1);
            return;
        }
        if (!undo.isEmpty()) {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Leave without saving?")
                    .setMessage("Your edits to this photo will be lost. The original is not changed.")
                    .setPositiveButton("Leave", (d, w) -> {
                        undo.clear();
                        finish();
                    })
                    .setNegativeButton("Keep editing", null)
                    .show();
            return;
        }
        finish();
    }

    @Override
    protected boolean onKey(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN || work == null) return false;
        boolean ctrl = e.isCtrlPressed();
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_Z:
                if (!ctrl) return false;
                if (e.isShiftPressed()) redo(); else undo();
                return true;
            case KeyEvent.KEYCODE_Y: if (ctrl) { redo(); return true; } return false;
            case KeyEvent.KEYCODE_S: if (ctrl) { openSave(); return true; } return false;
            case KeyEvent.KEYCODE_FORWARD_DEL: case KeyEvent.KEYCODE_DEL:
                if (selected == null) return false;
                deleteSelected();
                return true;
            default: return false;
        }
    }

    /** For tests: whether a preview is still being drawn, and whether the filter previews are ready. */
    boolean rendering() { return rendering || queued != null || canvas.base == null; }
    boolean filtersReady() { return filterThumbs != null; }
    EditorView canvas() { return canvas; }

    /** For tests: the views a person would tap. */
    ViewGroup tabBar() { return tabBar; }
    ViewGroup panel() { return panel; }
}
