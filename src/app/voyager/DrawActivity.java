package app.voyager;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;

/**
 * Draw: pen, marker, highlighter, eraser and shapes on a page, with any colour and size, undo
 * and redo, zoom with two fingers, a stylus that presses harder for a wider line, and a picture
 * to draw on. Drawings are kept on the phone and saved as you go; export makes a PNG or PDF.
 * The page shows on a monitor as you draw.
 */
public class DrawActivity extends GlassActivity {
    private static final int PICTURE = 71, PNG = 72, PDF = 73;
    static final int[] PALETTE = {
            0xFF1C1512, 0xFF5A5450, 0xFFA8A29E, 0xFFFFFFFF, 0xFFD0603F, 0xFFE8484D,
            0xFFF08C2E, 0xFFE3A857, 0xFFF4D03F, 0xFF6BAA4A, 0xFF3F9A88, 0xFF2E8BC0,
            0xFF4F86B8, 0xFF2D4A8A, 0xFF7A5BA8, 0xFFB04C66, 0xFFE58FB0, 0xFF8E5B3C};
    static final float[] SIZES = {0.0015f, 0.003f, 0.005f, 0.008f, 0.013f, 0.022f};
    static final String[] SIZE_NAMES = {"Fine", "Thin", "Medium", "Thick", "Bold", "Heavy"};
    private static final int[] BACKGROUNDS = {0xFFFFFFFF, 0xFFF6EEDD, 0xFFE4E4E4, 0xFF1F2A24, 0xFF14213D, 0xFF0E0E10};
    private static final String[] BACKGROUND_NAMES = {"White", "Paper", "Grey", "Blackboard", "Navy", "Black"};

    private DrawView canvas, monitorCanvas;
    private Sketch sketch;
    private long id;
    private Bitmap picture;
    private File folder;
    private GlyphIcon[] toolButtons;
    private GlyphIcon shapeButton, undoButton, redoButton;
    private FrameLayout colorButton;
    private View colorDot, sizeDot;
    private View top, row, tools;
    private int shape = Sketch.BOX;
    private ArrayList<Sketch.Mark> cleared;
    private final Runnable saveSoon = this::save;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        folder = new File(getFilesDir(), "drawings");
        folder.mkdirs();
        canvas = new DrawView(this, false);
        canvas.setListener(new DrawView.Listener() {
            public void onMark() {
                cleared = null;
                if (monitorCanvas != null) monitorCanvas.changed(false);
                updateUndo();
                handler.removeCallbacks(saveSoon);
                handler.postDelayed(saveSoon, 1500);
            }
            public void onStart() {
                if (monitorCanvas != null) monitorCanvas.invalidate();
                live.run();
            }
        });
        FrameLayout.LayoutParams cp = match();
        cp.topMargin = Ui.dp(150);
        cp.bottomMargin = Ui.dp(118);
        root.addView(canvas, cp);

        top = topBar(circle(GlyphIcon.BACK, 0.5f, this::onBack), circle(GlyphIcon.SETTINGS, 0.44f, () -> openSheet(settings())), null);
        buildTools();
        GlyphIcon monitor = circle(GlyphIcon.MONITOR, 0.44f, this::toggleMonitor);
        monitor.setContentDescription("Show on monitor");
        undoButton = circle(GlyphIcon.UNDO, 0.44f, this::undo);
        undoButton.setContentDescription("Undo");
        redoButton = circle(GlyphIcon.REDO, 0.44f, this::redo);
        redoButton.setContentDescription("Redo");
        GlyphIcon export = circle(GlyphIcon.SAVE, 0.44f, () -> openSheet(exportPage()));
        export.setContentDescription("Export");
        colorButton = new FrameLayout(this);
        colorButton.setBackground(new Ui.Glass(-1, Ui.GLASS));
        colorButton.setContentDescription("Colour");
        colorDot = new View(this);
        colorButton.addView(colorDot, at(Ui.dp(46), Ui.dp(46), Gravity.CENTER));
        Ui.pressable(colorButton, 0.9f, () -> openSheet(colours()));
        row = fiveRow(monitor, undoButton, colorButton, redoButton, export);
        FrameLayout.LayoutParams rp = at(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        rp.bottomMargin = Ui.dp(20);
        root.addView(row, rp);
        finishLayout();

        SharedPreferences p = prefs();
        canvas.color = p.getInt("color", PALETTE[0]);
        canvas.width = p.getFloat("width", SIZES[2]);
        canvas.tool = p.getInt("tool", Sketch.PEN);
        shape = p.getInt("shape", Sketch.BOX);
        canvas.fill = p.getBoolean("fill", false);
        canvas.fingerDraws = p.getBoolean("finger", true);
        long last = p.getLong("last", 0);
        if (last != 0 && new File(folder, last + ".json").exists()) load(last); else newDrawing(0);
        updateTools();
    }

    private SharedPreferences prefs() { return getSharedPreferences("draw", MODE_PRIVATE); }

    private final Runnable live = new Runnable() {
        public void run() {
            // While a mark is being drawn, the monitor follows it.
            if (monitorCanvas == null || sketch == null || sketch.active == null) return;
            monitorCanvas.invalidate();
            handler.postDelayed(this, 16);
        }
    };

    private void buildTools() {
        LinearLayout t = new LinearLayout(this);
        t.setGravity(Gravity.CENTER);
        t.setBackground(new Ui.Glass(-1, Ui.GLASS));
        t.setPadding(Ui.dp(12), Ui.dp(4), Ui.dp(12), Ui.dp(4));
        int[] icons = {GlyphIcon.PEN, GlyphIcon.BRUSH, GlyphIcon.HIGHLIGHT, GlyphIcon.ERASER};
        toolButtons = new GlyphIcon[icons.length];
        for (int i = 0; i < icons.length; i++) {
            final int tool = i;
            toolButtons[i] = new GlyphIcon(this, icons[i], false, 0.5f);
            toolButtons[i].setContentDescription(Sketch.TOOL_NAMES[i]);
            Ui.pressable(toolButtons[i], 0.88f, () -> setTool(tool));
            t.addView(toolButtons[i], new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        }
        shapeButton = new GlyphIcon(this, GlyphIcon.SHAPES, false, 0.5f);
        shapeButton.setContentDescription("Shapes");
        Ui.pressable(shapeButton, 0.88f, () -> {
            if (canvas.tool >= Sketch.LINE) openSheet(shapes()); else setTool(shape);
        });
        t.addView(shapeButton, new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        FrameLayout size = new FrameLayout(this);
        size.setContentDescription("Size");
        sizeDot = new View(this);
        size.addView(sizeDot, at(Ui.dp(10), Ui.dp(10), Gravity.CENTER));
        Ui.pressable(size, 0.88f, () -> openSheet(sizes()));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44));
        sp.leftMargin = Ui.dp(4);
        t.addView(size, sp);
        tools = t;
        FrameLayout.LayoutParams tp = at(-2, Ui.dp(52), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tp.topMargin = Ui.dp(92);
        root.addView(tools, tp);
    }

    private void setTool(int tool) {
        canvas.tool = tool;
        if (tool >= Sketch.LINE) shape = tool;
        prefs().edit().putInt("tool", tool).putInt("shape", shape).apply();
        updateTools();
    }

    private void updateTools() {
        for (int i = 0; i < toolButtons.length; i++) toolButtons[i].setColor(canvas.tool == i ? Ui.OCHRE : Ui.WHITE);
        shapeButton.setColor(canvas.tool >= Sketch.LINE ? Ui.OCHRE : Ui.WHITE);
        colorDot.setBackground(swatch(canvas.color));
        float px = Math.max(Ui.dp(4), Math.min(Ui.dp(26), canvas.width * Ui.dp(1100)));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) sizeDot.getLayoutParams();
        lp.width = lp.height = Math.round(px);
        sizeDot.setLayoutParams(lp);
        sizeDot.setBackground(new Ui.Glass(-1, Ui.WHITE));
        if (subtitle != null) {
            String name = Sketch.TOOL_NAMES[canvas.tool];
            if (canvas.tool == Sketch.BOX || canvas.tool == Sketch.OVAL) name += canvas.fill ? ", filled" : ", outline";
            subtitle.setText(name + " · " + SIZE_NAMES[nearestSize()]);
        }
        updateUndo();
    }

    /** A round swatch with an ivory ring, so dark ink still shows on the dark glass. */
    static android.graphics.drawable.GradientDrawable swatch(int color) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        d.setColor(color);
        d.setStroke(Math.max(2, Ui.dp(2)), 0xCCFFF1E0);
        return d;
    }

    private int nearestSize() {
        int best = 0;
        for (int i = 1; i < SIZES.length; i++) if (Math.abs(SIZES[i] - canvas.width) < Math.abs(SIZES[best] - canvas.width)) best = i;
        return best;
    }

    private void updateUndo() {
        if (sketch == null) return;
        undoButton.setAlpha(sketch.marks.isEmpty() && cleared == null ? 0.4f : 1f);
        redoButton.setAlpha(sketch.undone.isEmpty() ? 0.4f : 1f);
    }

    private void undo() {
        if (sketch.marks.isEmpty() && cleared != null) {
            sketch.marks.addAll(cleared);
            cleared = null;
        } else if (!sketch.undo()) {
            return;
        }
        redrawAll();
    }

    private void redo() {
        if (sketch.redo()) redrawAll();
    }

    private void redrawAll() {
        canvas.changed(true);
        if (monitorCanvas != null) monitorCanvas.changed(true);
        updateUndo();
        handler.removeCallbacks(saveSoon);
        handler.postDelayed(saveSoon, 1500);
    }

    // ---------------------------------------------------------------- drawings on the phone

    private File fileOf(long id) { return new File(folder, id + ".json"); }

    private void newDrawing(float aspect) {
        if (sketch != null) save();
        id = System.currentTimeMillis();
        sketch = new Sketch();
        sketch.name = "Drawing, " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(id));
        if (aspect > 0) {
            sketch.aspect = aspect;
        } else {
            // Fills the space it has on this screen.
            int w = getResources().getDisplayMetrics().widthPixels - Ui.dp(24);
            int h = getResources().getDisplayMetrics().heightPixels - Ui.dp(150 + 118 + 24);
            sketch.aspect = Math.max(0.5f, Math.min(2.2f, w / (float) Math.max(1, h)));
        }
        picture = null;
        cleared = null;
        prefs().edit().putLong("last", id).apply();
        attach();
    }

    private void attach() {
        canvas.setSketch(sketch);
        canvas.setImage(picture);
        if (monitorCanvas != null) {
            monitorCanvas.setSketch(sketch);
            monitorCanvas.setImage(picture);
        }
        title.setText(sketch.name);
        updateTools();
    }

    private void load(long which) {
        try {
            String text = new String(java.nio.file.Files.readAllBytes(fileOf(which).toPath()), StandardCharsets.UTF_8);
            Sketch s = Sketch.fromJson(new JSONObject(text));
            if (sketch != null && id != which) save();
            sketch = s;
            id = which;
            picture = null;
            if (!s.backgroundImage.isEmpty()) {
                File img = new File(folder, s.backgroundImage);
                if (img.exists()) picture = BitmapFactory.decodeFile(img.getPath());
            }
            cleared = null;
            prefs().edit().putLong("last", id).apply();
            attach();
        } catch (Exception e) {
            Ui.warn("Could not open drawing " + which, e);
            show("Could not open this drawing");
            if (sketch == null) newDrawing(0);
        }
    }

    /** Saves the drawing and a small picture of it for the list. */
    void save() {
        if (sketch == null) return;
        handler.removeCallbacks(saveSoon);
        File f = fileOf(id);
        if (sketch.isEmpty() && !f.exists()) return;
        try {
            String json = sketch.toJson().toString();
            Bitmap thumb = render(360);
            long which = id;
            worker.execute(() -> {
                try {
                    File tmp = new File(f.getPath() + ".tmp");
                    try (FileOutputStream out = new FileOutputStream(tmp)) {
                        out.write(json.getBytes(StandardCharsets.UTF_8));
                    }
                    if (!tmp.renameTo(f)) throw new java.io.IOException("Could not replace " + f);
                    try (FileOutputStream out = new FileOutputStream(new File(folder, which + ".png"))) {
                        thumb.compress(Bitmap.CompressFormat.PNG, 90, out);
                    }
                } catch (Exception e) {
                    Ui.warn("Could not save the drawing", e);
                }
            });
        } catch (Exception e) {
            Ui.warn("Could not save the drawing", e);
        }
    }

    private long[] drawings() {
        File[] files = folder.listFiles((d, n) -> n.endsWith(".json"));
        if (files == null) return new long[0];
        long[] ids = new long[files.length];
        int n = 0;
        for (File f : files) {
            try {
                ids[n++] = Long.parseLong(f.getName().substring(0, f.getName().length() - 5));
            } catch (NumberFormatException ignored) {
                // Not one of ours.
            }
        }
        ids = Arrays.copyOf(ids, n);
        Arrays.sort(ids);
        // Newest first.
        for (int i = 0; i < n / 2; i++) { long t = ids[i]; ids[i] = ids[n - 1 - i]; ids[n - 1 - i] = t; }
        return ids;
    }

    private String nameOf(long which) {
        if (which == id) return sketch.name;
        try {
            String text = new String(java.nio.file.Files.readAllBytes(fileOf(which).toPath()), StandardCharsets.UTF_8);
            return new JSONObject(text).optString("name", "Drawing");
        } catch (Exception e) {
            return "Drawing";
        }
    }

    private void delete(long which) {
        File f = fileOf(which);
        String img = "";
        try {
            img = new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)).optString("image");
        } catch (Exception ignored) {
            // Gone already.
        }
        f.delete();
        new File(folder, which + ".png").delete();
        if (!img.isEmpty()) new File(folder, img).delete();
        if (which == id) {
            sketch = null;
            long[] left = drawings();
            if (left.length > 0) load(left[0]); else newDrawing(0);
        }
    }

    // ---------------------------------------------------------------- pictures out

    /** The page as a picture this many pixels wide. */
    Bitmap render(int width) {
        int height = Math.max(1, Math.round(width / sketch.aspect));
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        sketch.drawPaper(c, width, height, p);
        if (picture != null) c.drawBitmap(picture, null, new RectF(0, 0, width, height), new Paint(Paint.FILTER_BITMAP_FLAG));
        Bitmap ink = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas ic = new Canvas(ink);
        for (Sketch.Mark m : sketch.marks) Sketch.draw(ic, m, width, height, p);
        c.drawBitmap(ink, 0, 0, null);
        ink.recycle();
        return b;
    }

    private void exportTo(Uri uri, boolean pdf) {
        save();
        show(pdf ? "Saving PDF…" : "Saving picture…");
        final Bitmap image = render(pdf ? 2480 : 3000);
        final float aspect = sketch.aspect;
        worker.execute(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (pdf) {
                    // A page 297 mm on its longer side, the picture filling it at 300 dpi or so.
                    int w = aspect >= 1 ? 842 : Math.round(842 * aspect);
                    int h = aspect >= 1 ? Math.round(842 / aspect) : 842;
                    PdfDocument doc = new PdfDocument();
                    PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(w, h, 1).create());
                    page.getCanvas().drawBitmap(image, null, new RectF(0, 0, w, h), new Paint(Paint.FILTER_BITMAP_FLAG));
                    doc.finishPage(page);
                    doc.writeTo(out);
                    doc.close();
                } else {
                    image.compress(Bitmap.CompressFormat.PNG, 100, out);
                }
                handler.post(() -> show(pdf ? "Saved as PDF" : "Saved as PNG"));
            } catch (Exception e) {
                handler.post(() -> show("Could not save the file"));
            }
        });
    }

    private void pickPicture() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        startActivityForResult(i, PICTURE);
    }

    /** Puts a photo under the ink; the page takes the photo's shape. */
    private void usePicture(Uri uri) {
        worker.execute(() -> {
            try {
                Bitmap b = Images.decode(this, uri, 2400);
                String name = id + "-picture.jpg";
                try (FileOutputStream out = new FileOutputStream(new File(folder, name))) {
                    b.compress(Bitmap.CompressFormat.JPEG, 92, out);
                }
                Bitmap done = b;
                handler.post(() -> {
                    sketch.backgroundImage = name;
                    sketch.aspect = done.getWidth() / (float) done.getHeight();
                    picture = done;
                    attach();
                    save();
                });
            } catch (Exception e) {
                handler.post(() -> show("Could not open this picture"));
            }
        });
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request == PICTURE) usePicture(data.getData());
        else if (request == PNG) exportTo(data.getData(), false);
        else if (request == PDF) exportTo(data.getData(), true);
    }

    // ---------------------------------------------------------------- sheets

    private Page colours() {
        return new Page("Colour", list -> {
            int per = 6;
            for (int r = 0; r * per < PALETTE.length; r++) {
                LinearLayout line = new LinearLayout(this);
                line.setGravity(Gravity.CENTER);
                for (int k = r * per; k < Math.min(PALETTE.length, (r + 1) * per); k++) {
                    final int c = PALETTE[k];
                    FrameLayout cell = new FrameLayout(this);
                    View sw = new View(this);
                    sw.setBackground(swatch(c));
                    cell.addView(sw, at(Ui.dp(38), Ui.dp(38), Gravity.CENTER));
                    if (c == canvas.color) {
                        GlyphIcon tick = new GlyphIcon(this, GlyphIcon.CHECK, false, 0.5f);
                        tick.setColor(Sketch.dark(c) ? Ui.WHITE : 0xFF1C1512);
                        cell.addView(tick, at(Ui.dp(38), Ui.dp(38), Gravity.CENTER));
                    }
                    cell.setContentDescription(String.format("Colour #%06X", c & 0xFFFFFF));
                    Ui.pressable(cell, 0.85f, () -> {
                        canvas.color = c;
                        if (canvas.tool == Sketch.ERASER) setTool(Sketch.PEN);
                        prefs().edit().putInt("color", c).apply();
                        updateTools();
                        closeSheet();
                    });
                    line.addView(cell, new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52)));
                }
                list.addView(line, new LinearLayout.LayoutParams(-1, -2));
            }
            row(list, "Size", SIZE_NAMES[nearestSize()], () -> push(sizes()));
        });
    }

    private Page sizes() {
        return new Page("Size", list -> {
            for (int i = 0; i < SIZES.length; i++) {
                final int k = i;
                choice(list, SIZE_NAMES[i], nearestSize() == i, () -> {
                    canvas.width = SIZES[k];
                    prefs().edit().putFloat("width", SIZES[k]).apply();
                    updateTools();
                });
                LinearLayout r = (LinearLayout) list.getChildAt(list.getChildCount() - 1);
                FrameLayout box = new FrameLayout(this);
                View dot = new View(this);
                int d = Math.round(Math.max(Ui.dp(3), Math.min(Ui.dp(28), SIZES[i] * Ui.dp(1100))));
                dot.setBackground(new Ui.Glass(-1, Ui.WHITE));
                box.addView(dot, at(d, d, Gravity.CENTER));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(32), Ui.dp(32));
                p.rightMargin = Ui.dp(14);
                r.addView(box, 0, p);
            }
        });
    }

    private Page shapes() {
        return new Page("Shapes", list -> {
            for (int t = Sketch.LINE; t <= Sketch.OVAL; t++) {
                final int k = t;
                choice(list, Sketch.TOOL_NAMES[t], canvas.tool == t, () -> setTool(k));
            }
            toggle(list, "Fill rectangles and ovals", canvas.fill, on -> {
                canvas.fill = on;
                prefs().edit().putBoolean("fill", on).apply();
                updateTools();
            });
        });
    }

    private Page exportPage() {
        return new Page("Export", list -> {
            action(list, "Save as PNG picture", () -> {
                closeSheet();
                create("image/png", ".png", PNG);
            });
            action(list, "Save as PDF", () -> {
                closeSheet();
                create("application/pdf", ".pdf", PDF);
            });
        });
    }

    private void create(String type, String ext, int request) {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(type);
        i.putExtra(Intent.EXTRA_TITLE, sketch.name.replaceAll("[\\\\/:*?\"<>|]", "-") + ext);
        startActivityForResult(i, request);
    }

    private Page settings() {
        return new Page("Draw", list -> {
            action(list, "New drawing", () -> {
                closeSheet();
                newDrawing(0);
                show("New drawing");
            });
            row(list, "My drawings", String.valueOf(drawings().length), () -> {
                save();
                push(gallery());
            });
            row(list, "Name", sketch.name, () -> push(rename()));
            row(list, "Page colour", BACKGROUND_NAMES[indexOf(BACKGROUNDS, sketch.background)], () -> push(new Page("Page colour", l -> {
                for (int i = 0; i < BACKGROUNDS.length; i++) {
                    final int c = BACKGROUNDS[i];
                    choice(l, BACKGROUND_NAMES[i], sketch.background == c, () -> {
                        sketch.background = c;
                        // Dark pages get light ink to start with.
                        if (Sketch.dark(c) == Sketch.dark(canvas.color)) {
                            canvas.color = Sketch.dark(c) ? 0xFFFFFFFF : PALETTE[0];
                            updateTools();
                        }
                        redrawAll();
                    });
                }
            })));
            row(list, "Lines on the page", Sketch.GRID_NAMES[sketch.grid], () -> push(new Page("Lines on the page", l -> {
                for (int i = 0; i < Sketch.GRID_NAMES.length; i++) {
                    final int g = i;
                    choice(l, Sketch.GRID_NAMES[i], sketch.grid == g, () -> {
                        sketch.grid = g;
                        redrawAll();
                    });
                }
            })));
            if (sketch.marks.isEmpty() && sketch.backgroundImage.isEmpty()) {
                row(list, "Page shape", shapeName(sketch.aspect), () -> push(new Page("Page shape", l -> {
                    float[] aspects = {0, 16f / 9f, 4f / 3f, 1f, 210f / 297f, 297f / 210f};
                    String[] names = {"Fit this screen", "Monitor, 16:9", "4:3", "Square", "A4 upright", "A4 sideways"};
                    for (int i = 0; i < aspects.length; i++) {
                        final float a = aspects[i];
                        choice(l, names[i], i > 0 && Math.abs(sketch.aspect - a) < 0.01f, () -> newDrawingKeepingName(a));
                    }
                })));
            }
            if (sketch.backgroundImage.isEmpty()) {
                action(list, "Draw on a picture", () -> {
                    closeSheet();
                    if (!sketch.marks.isEmpty()) show("The picture goes under your drawing; the page takes its shape");
                    pickPicture();
                });
            } else {
                action(list, "Remove the picture", () -> {
                    new File(folder, sketch.backgroundImage).delete();
                    sketch.backgroundImage = "";
                    picture = null;
                    canvas.setImage(null);
                    if (monitorCanvas != null) monitorCanvas.setImage(null);
                    save();
                    closeSheet();
                });
            }
            toggle(list, "Finger draws", canvas.fingerDraws, on -> {
                canvas.fingerDraws = on;
                prefs().edit().putBoolean("finger", on).apply();
                show(on ? "Finger and stylus draw" : "Only a stylus draws; fingers move the page");
            });
            if (StageService.showing(DrawActivity.class)) danger(list, "Stop showing on monitor", () -> {
                closeSheet();
                toggleMonitor();
            });
            else action(list, "Show on monitor", () -> {
                closeSheet();
                stage();
            });
            if (!sketch.marks.isEmpty()) danger(list, "Clear the page", () -> {
                cleared = new ArrayList<>(sketch.marks);
                sketch.marks.clear();
                sketch.undone.clear();
                redrawAll();
                closeSheet();
                show("Cleared. Undo brings it back.");
            });
        });
    }

    private void newDrawingKeepingName(float aspect) {
        String name = sketch.name;
        long keep = id;
        sketch = null;
        newDrawing(aspect);
        id = keep;
        sketch.name = name;
        prefs().edit().putLong("last", id).apply();
        attach();
    }

    private static String shapeName(float a) {
        if (Math.abs(a - 16f / 9f) < 0.01f) return "16:9";
        if (Math.abs(a - 4f / 3f) < 0.01f) return "4:3";
        if (Math.abs(a - 1f) < 0.01f) return "Square";
        if (Math.abs(a - 210f / 297f) < 0.01f) return "A4 upright";
        if (Math.abs(a - 297f / 210f) < 0.01f) return "A4 sideways";
        return "This screen";
    }

    private static int indexOf(int[] list, int v) {
        for (int i = 0; i < list.length; i++) if (list[i] == v) return i;
        return 0;
    }

    private Page rename() {
        return new Page("Name", list -> {
            EditText t = new EditText(this);
            t.setText(sketch.name);
            t.setSelectAllOnFocus(true);
            t.setSingleLine(true);
            t.setTextColor(Ui.WHITE);
            t.setTextSize(16);
            t.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            t.setBackground(new Ui.Glass(Ui.dp(14), Ui.GLASS));
            t.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(12));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.leftMargin = p.rightMargin = Ui.dp(20);
            p.topMargin = Ui.dp(8);
            list.addView(t, p);
            action(list, "Save name", () -> {
                String n = t.getText().toString().trim();
                if (!n.isEmpty()) {
                    sketch.name = n;
                    title.setText(n);
                    save();
                }
                android.view.inputmethod.InputMethodManager im = getSystemService(android.view.inputmethod.InputMethodManager.class);
                if (im != null) im.hideSoftInputFromWindow(t.getWindowToken(), 0);
                pop();
            });
        });
    }

    private Page gallery() {
        return new Page("My drawings", list -> {
            long[] ids = drawings();
            if (ids.length == 0) {
                TextView none = text(14, 0x99FFF1E0, false);
                none.setText("Nothing saved yet. Drawings are saved as you draw.");
                none.setPadding(Ui.dp(24), Ui.dp(8), Ui.dp(24), Ui.dp(8));
                list.addView(none);
            }
            for (long which : ids) {
                LinearLayout r = rowShell(list);
                r.getLayoutParams().height = Ui.dp(76);
                ImageView thumb = new ImageView(this);
                thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
                File png = new File(folder, which + ".png");
                if (png.exists()) thumb.setImageBitmap(BitmapFactory.decodeFile(png.getPath()));
                r.addView(thumb, new LinearLayout.LayoutParams(Ui.dp(84), Ui.dp(60)));
                LinearLayout words = new LinearLayout(this);
                words.setOrientation(LinearLayout.VERTICAL);
                words.addView(label(nameOf(which), which == id ? Ui.OCHRE : Ui.WHITE));
                TextView when = label(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                        .format(new Date(fileOf(which).lastModified())), 0x80FFF1E0);
                when.setTextSize(12);
                words.addView(when);
                LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, -2, 1);
                wp.leftMargin = Ui.dp(14);
                r.addView(words, wp);
                GlyphIcon bin = new GlyphIcon(this, GlyphIcon.CLEAR, false, 0.45f);
                bin.setContentDescription("Delete drawing");
                Ui.pressable(bin, 0.85f, () -> push(new Page("Delete drawing?", l -> {
                    danger(l, "Delete \"" + nameOf(which) + "\"", () -> {
                        delete(which);
                        pop();
                        pop();
                        push(gallery());
                    });
                })));
                r.addView(bin, new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(40)));
                Ui.pressable(r, 0.97f, () -> {
                    closeSheet();
                    if (which != id) load(which);
                });
            }
        });
    }

    // ---------------------------------------------------------------- the monitor

    private void toggleMonitor() {
        if (StageService.showing(DrawActivity.class)) {
            StageService.stop(this);
            monitorCanvas = null;
            show("Stopped showing on the monitor");
        } else {
            stage();
        }
    }

    private void stage() {
        if (!ensureMonitor()) return;
        StageService.show(this, DrawActivity.class, ctx -> {
            FrameLayout f = new FrameLayout(ctx);
            f.setBackgroundColor(0xFF0E0E10);
            monitorCanvas = new DrawView(ctx, true);
            monitorCanvas.setSketch(sketch);
            monitorCanvas.setImage(picture);
            f.addView(monitorCanvas, new FrameLayout.LayoutParams(-1, -1));
            return f;
        });
    }

    // ---------------------------------------------------------------- keys and leaving

    @Override
    protected boolean onKey(KeyEvent e) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        int k = e.getKeyCode();
        if (e.isCtrlPressed()) {
            if (k == KeyEvent.KEYCODE_Z) { if (down) { if (e.isShiftPressed()) redo(); else undo(); } return true; }
            if (k == KeyEvent.KEYCODE_Y) { if (down) redo(); return true; }
            if (k == KeyEvent.KEYCODE_S) { if (down) { save(); show("Saved"); } return true; }
            return false;
        }
        int tool = -1;
        switch (k) {
            case KeyEvent.KEYCODE_P: tool = Sketch.PEN; break;
            case KeyEvent.KEYCODE_M: tool = Sketch.MARKER; break;
            case KeyEvent.KEYCODE_H: tool = Sketch.HIGHLIGHTER; break;
            case KeyEvent.KEYCODE_E: tool = Sketch.ERASER; break;
            case KeyEvent.KEYCODE_L: tool = Sketch.LINE; break;
            case KeyEvent.KEYCODE_A: tool = Sketch.ARROW; break;
            case KeyEvent.KEYCODE_R: tool = Sketch.BOX; break;
            case KeyEvent.KEYCODE_O: tool = Sketch.OVAL; break;
            case KeyEvent.KEYCODE_LEFT_BRACKET:
            case KeyEvent.KEYCODE_RIGHT_BRACKET:
                if (down) {
                    int i = Math.max(0, Math.min(SIZES.length - 1, nearestSize() + (k == KeyEvent.KEYCODE_RIGHT_BRACKET ? 1 : -1)));
                    canvas.width = SIZES[i];
                    updateTools();
                }
                return true;
            case KeyEvent.KEYCODE_0:
                if (down) canvas.resetZoom();
                return true;
            default: return false;
        }
        if (down) setTool(tool);
        return true;
    }

    @Override
    protected void onPause() {
        save();
        super.onPause();
    }

    // For tests.
    DrawView canvas() { return canvas; }
    Sketch sketch() { return sketch; }
    void doUndo() { undo(); }
    void choose(int tool) { setTool(tool); }
}
