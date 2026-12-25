package app.voyager;

import android.app.ActivityManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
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
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Draw, laid out the way Krita works: brush presets (pencils, inks, markers, paint, airbrush,
 * chalk, blenders, pixel art, erasers), layers with opacity, blend modes and alpha lock, a
 * pop-up palette with favourite brushes and a colour wheel, foreground and background colours,
 * eraser mode, shapes, fill and colour picker, smoothing, mirrored drawing, and a canvas that
 * zooms, turns and mirrors. Krita's keys work on a keyboard. Drawings are kept on the phone as
 * OpenRaster (.ora) files, and export to .ora, PNG or PDF. The picture shows on a monitor.
 */
public class DrawActivity extends GlassActivity {
    private static final int OPEN = 71, PNG = 72, PDF = 73, ORA = 74, LAYER_PICTURE = 75;
    static final int[] PALETTE = {
            0xFF1C1512, 0xFF5A5450, 0xFFA8A29E, 0xFFFFFFFF, 0xFFD0603F, 0xFFE8484D,
            0xFFF08C2E, 0xFFE3A857, 0xFFF4D03F, 0xFF6BAA4A, 0xFF3F9A88, 0xFF2E8BC0,
            0xFF4F86B8, 0xFF2D4A8A, 0xFF7A5BA8, 0xFFB04C66, 0xFFE58FB0, 0xFF8E5B3C};
    private static final int[] BACKGROUNDS = {0xFFFFFFFF, 0xFFF6EEDD, 0xFFE4E4E4, 0xFF1F2A24, 0xFF14213D, 0xFF0E0E10};
    private static final String[] BACKGROUND_NAMES = {"White", "Paper", "Grey", "Blackboard", "Navy", "Black"};
    private static final String[] DEFAULT_FAVOURITES = {"Round, hard", "Pencil, HB", "G-pen", "Brush pen", "Chisel marker",
            "Oil, bristles", "Watercolour", "Airbrush, soft", "Blender, smudge", "Eraser, hard"};

    private PaintView canvas, monitorCanvas;
    private Painting painting;
    private long id;
    private File folder;
    private final Brush.Preset[] presets = Brush.presets();
    private Brush.Preset preset, previousPreset;
    private int background = 0xFFFFFFFF;
    private final ArrayList<Integer> recent = new ArrayList<>();
    private GlyphIcon brushButton, eraserButton, shapeButton, fillButton, pickerButton, undoButton, redoButton;
    private View colorDot, sizeDot;
    private View top, row, tools;
    private boolean controlsHidden;
    private FrameLayout paletteLayer;
    private boolean unsaved;
    private final Runnable saveSoon = this::save;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        folder = new File(getFilesDir(), "drawings");
        folder.mkdirs();
        canvas = new PaintView(this, false);
        canvas.setListener(new PaintView.Listener() {
            public void onStrokeStart() {
                remember(canvas.color);
                if (monitorCanvas != null) live.run();
            }
            public void onChanged(Rect where) {
                unsaved = true;
                if (monitorCanvas != null) monitorCanvas.invalidate();
                updateUndo();
                handler.removeCallbacks(saveSoon);
                handler.postDelayed(saveSoon, 2000);
            }
            public void onColorPicked(int color) {
                setColor(color);
            }
            public void onPopup(float x, float y) {
                openPalette(x, y);
            }
            public void onView() {
                updateSubtitle();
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
        GlyphIcon layers = circle(GlyphIcon.LAYERS, 0.46f, () -> openSheet(layersPage()));
        layers.setContentDescription("Layers");
        FrameLayout colorButton = new FrameLayout(this);
        colorButton.setBackground(new Ui.Glass(-1, Ui.GLASS));
        colorButton.setContentDescription("Pop-up palette and colour");
        colorDot = new View(this);
        colorButton.addView(colorDot, at(Ui.dp(46), Ui.dp(46), Gravity.CENTER));
        Ui.pressable(colorButton, 0.9f, () -> openPalette(-1, -1));
        colorButton.setOnLongClickListener(v -> {
            openSheet(colours());
            return true;
        });
        row = fiveRow(monitor, undoButton, colorButton, redoButton, layers);
        FrameLayout.LayoutParams rp = at(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        rp.bottomMargin = Ui.dp(20);
        root.addView(row, rp);
        finishLayout();

        SharedPreferences p = prefs();
        canvas.color = p.getInt("color", PALETTE[0]);
        background = p.getInt("background", 0xFFFFFFFF);
        canvas.fingerDraws = p.getBoolean("finger", true);
        canvas.smoothing = p.getInt("smoothing", 1);
        canvas.tool = p.getInt("paintTool", PaintView.BRUSH);
        canvas.shape = p.getInt("shape2", Brush.LINE);
        canvas.shapeFilled = p.getBoolean("shapeFilled", false);
        canvas.fillWhole = p.getBoolean("fillWhole", false);
        for (String c : p.getString("recent", "").split(",")) {
            try {
                if (!c.isEmpty()) recent.add((int) Long.parseLong(c));
            } catch (NumberFormatException ignored) {
                // Skip it.
            }
        }
        long last = p.getLong("last", 0);
        if (last != 0 && (oraOf(last).exists() || jsonOf(last).exists())) load(last); else newDrawing(0);
        choosePreset(find(p.getString("preset", "Round, hard")), false);
        updateTools();
        // Opened from a file manager or from Files: an .ora file or a picture becomes a drawing.
        if (state == null && getIntent().getData() != null) openFile(getIntent().getData());
    }

    private SharedPreferences prefs() { return getSharedPreferences("draw", MODE_PRIVATE); }

    private final Runnable live = new Runnable() {
        public void run() {
            // While a stroke is painted, the monitor follows it.
            if (monitorCanvas == null) return;
            monitorCanvas.invalidate();
            if (canvas.painting() != null && canvas.wet() != null) handler.postDelayed(this, 16);
        }
    };

    /** How big new paintings are, from how much memory this phone gives an app. */
    private int longSide() {
        ActivityManager am = getSystemService(ActivityManager.class);
        int mb = am == null ? 128 : am.getMemoryClass();
        return mb >= 512 ? 2400 : mb >= 256 ? 2000 : 1600;
    }

    // ---------------------------------------------------------------- tools along the top

    private void buildTools() {
        LinearLayout t = new LinearLayout(this);
        t.setGravity(Gravity.CENTER);
        t.setBackground(new Ui.Glass(-1, Ui.GLASS));
        t.setPadding(Ui.dp(10), Ui.dp(4), Ui.dp(10), Ui.dp(4));
        brushButton = tool(t, GlyphIcon.BRUSH, "Brush; tap again for brushes", () -> {
            if (canvas.tool == PaintView.BRUSH) openSheet(presetsPage()); else setTool(PaintView.BRUSH);
        });
        eraserButton = tool(t, GlyphIcon.ERASER, "Eraser mode", this::toggleEraser);
        shapeButton = tool(t, GlyphIcon.SHAPES, "Shapes; tap again to choose", () -> {
            if (canvas.tool == PaintView.SHAPE) openSheet(shapesPage()); else setTool(PaintView.SHAPE);
        });
        fillButton = tool(t, GlyphIcon.FILL, "Fill", () -> {
            if (canvas.tool == PaintView.FILL) openSheet(fillPage()); else setTool(PaintView.FILL);
        });
        pickerButton = tool(t, GlyphIcon.PICKER, "Colour picker", () -> setTool(PaintView.PICKER));
        FrameLayout size = new FrameLayout(this);
        size.setContentDescription("Brush size and opacity");
        sizeDot = new View(this);
        size.addView(sizeDot, at(Ui.dp(10), Ui.dp(10), Gravity.CENTER));
        Ui.pressable(size, 0.88f, () -> openSheet(brushSettings()));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44));
        sp.leftMargin = Ui.dp(2);
        t.addView(size, sp);
        tools = t;
        FrameLayout.LayoutParams tp = at(-2, Ui.dp(52), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tp.topMargin = Ui.dp(92);
        root.addView(tools, tp);
    }

    private GlyphIcon tool(LinearLayout into, int icon, String name, Runnable action) {
        GlyphIcon g = new GlyphIcon(this, icon, false, 0.5f);
        g.setContentDescription(name);
        Ui.pressable(g, 0.88f, action);
        into.addView(g, new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        return g;
    }

    private void setTool(int tool) {
        canvas.tool = tool;
        prefs().edit().putInt("paintTool", tool).apply();
        updateTools();
    }

    private void toggleEraser() {
        canvas.eraser = !canvas.eraser;
        if (canvas.tool == PaintView.FILL || canvas.tool == PaintView.PICKER) canvas.tool = PaintView.BRUSH;
        updateTools();
    }

    private void updateTools() {
        brushButton.setColor(canvas.tool == PaintView.BRUSH ? Ui.OCHRE : Ui.WHITE);
        eraserButton.setColor(canvas.eraser || preset != null && preset.kind == Brush.ERASE ? Ui.OCHRE : Ui.WHITE);
        shapeButton.setColor(canvas.tool == PaintView.SHAPE ? Ui.OCHRE : Ui.WHITE);
        fillButton.setColor(canvas.tool == PaintView.FILL ? Ui.OCHRE : Ui.WHITE);
        pickerButton.setColor(canvas.tool == PaintView.PICKER ? Ui.OCHRE : Ui.WHITE);
        colorDot.setBackground(swatch(canvas.color));
        float shown = canvas.size * (painting == null ? 1 : 1600f / Math.max(painting.width, painting.height));
        float px = Math.max(Ui.dp(4), Math.min(Ui.dp(26), Ui.dp(3) + (float) Math.sqrt(shown) * Ui.dp(3)));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) sizeDot.getLayoutParams();
        lp.width = lp.height = Math.round(px);
        sizeDot.setLayoutParams(lp);
        sizeDot.setBackground(new Ui.Glass(-1, Ui.WHITE));
        sizeDot.setAlpha(0.35f + 0.65f * (preset == null ? 1 : preset.opacity));
        updateSubtitle();
        updateUndo();
    }

    private void updateSubtitle() {
        if (subtitle == null || preset == null || painting == null) return;
        String what;
        switch (canvas.tool) {
            case PaintView.FILL: what = "Fill"; break;
            case PaintView.PICKER: what = "Colour picker"; break;
            case PaintView.SHAPE: what = Brush.SHAPE_NAMES[canvas.shape] + (canvas.shapeFilled && canvas.shape != Brush.LINE ? ", filled" : "") + " · " + preset.name; break;
            default: what = preset.name; break;
        }
        if (canvas.eraser && canvas.tool != PaintView.FILL && canvas.tool != PaintView.PICKER) what += ", erasing";
        String s = what + " · " + Math.round(canvas.size) + " px · " + painting.layer().name;
        if (Math.abs(canvas.zoom() - 1) > 0.01f || canvas.rotation() != 0 || canvas.mirrored()) {
            s += " · " + Math.round(canvas.zoom() * 100) + "%";
            if (canvas.rotation() != 0) s += " " + Math.round(canvas.rotation()) + "°";
            if (canvas.mirrored()) s += " mirrored";
        }
        subtitle.setText(s);
    }

    /** A round swatch with an ivory ring, so dark ink still shows on the dark glass. */
    static android.graphics.drawable.GradientDrawable swatch(int color) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        d.setColor(color);
        d.setStroke(Math.max(2, Ui.dp(2)), 0xCCFFF1E0);
        return d;
    }

    private void updateUndo() {
        if (painting == null) return;
        undoButton.setAlpha(painting.done.isEmpty() ? 0.4f : 1f);
        redoButton.setAlpha(painting.undone.isEmpty() ? 0.4f : 1f);
    }

    private void undo() {
        if (painting.undo()) redrawAll();
    }

    private void redo() {
        if (painting.redo()) redrawAll();
    }

    private void redrawAll() {
        unsaved = true;
        canvas.invalidate();
        if (monitorCanvas != null) monitorCanvas.invalidate();
        updateTools();
        if (sheetOpen()) refreshSheet();
        handler.removeCallbacks(saveSoon);
        handler.postDelayed(saveSoon, 2000);
    }

    // ---------------------------------------------------------------- brushes and colours

    private Brush.Preset find(String name) {
        for (Brush.Preset p : presets) if (p.name.equals(name)) return p;
        return presets[0];
    }

    /** Krita keeps a brush's size and opacity as you left them; so does Voyager. */
    private JSONObject tweaks() {
        try {
            return new JSONObject(prefs().getString("tweaks", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private void choosePreset(Brush.Preset p, boolean note) {
        if (preset != null && !preset.name.equals(p.name)) previousPreset = find(preset.name);
        preset = p.copy();
        float scale = painting == null ? 1 : Math.max(painting.width, painting.height) / 1600f;
        canvas.size = Math.max(1, p.size * scale);
        JSONObject t = tweaks().optJSONObject(p.name);
        if (t != null) {
            canvas.size = (float) t.optDouble("size", canvas.size / scale) * scale;
            preset.opacity = (float) t.optDouble("opacity", preset.opacity);
            preset.flow = (float) t.optDouble("flow", preset.flow);
        }
        if (p.tip == Brush.SQUARE) canvas.size = Math.max(1, Math.round(canvas.size));
        canvas.preset = preset;
        if (p.kind != Brush.PAINT) canvas.eraser = false;
        if (canvas.tool == PaintView.FILL || canvas.tool == PaintView.PICKER) canvas.tool = PaintView.BRUSH;
        prefs().edit().putString("preset", p.name).apply();
        updateTools();
        if (note) show(p.name);
    }

    private void keepTweak() {
        float scale = Math.max(painting.width, painting.height) / 1600f;
        try {
            JSONObject all = tweaks();
            all.put(preset.name, new JSONObject().put("size", canvas.size / scale).put("opacity", preset.opacity).put("flow", preset.flow));
            prefs().edit().putString("tweaks", all.toString()).apply();
        } catch (Exception ignored) {
            // Only a preference.
        }
        updateTools();
    }

    private List<Brush.Preset> favourites() {
        String saved = prefs().getString("favourites", null);
        String[] names = saved == null ? DEFAULT_FAVOURITES : saved.split("\n");
        ArrayList<Brush.Preset> out = new ArrayList<>();
        for (String n : names) for (Brush.Preset p : presets) if (p.name.equals(n)) out.add(p);
        return out;
    }

    private void setFavourite(Brush.Preset p, boolean on) {
        ArrayList<String> names = new ArrayList<>();
        for (Brush.Preset f : favourites()) names.add(f.name);
        names.remove(p.name);
        if (on) {
            if (names.size() >= 10) {
                show("The palette holds 10 brushes; take one out first");
                return;
            }
            names.add(p.name);
        }
        prefs().edit().putString("favourites", String.join("\n", names)).apply();
    }

    private void setColor(int color) {
        canvas.color = color | 0xFF000000;
        prefs().edit().putInt("color", canvas.color).apply();
        updateTools();
    }

    private void remember(int color) {
        recent.remove(Integer.valueOf(color));
        recent.add(0, color);
        while (recent.size() > 10) recent.remove(recent.size() - 1);
        StringBuilder b = new StringBuilder();
        for (int c : recent) b.append(b.length() == 0 ? "" : ",").append(c);
        prefs().edit().putString("recent", b.toString()).apply();
    }

    private void swapColors() {
        int fg = canvas.color;
        setColor(background);
        background = fg;
        prefs().edit().putInt("background", background).apply();
    }

    private void resetColors() {
        setColor(0xFF000000);
        background = 0xFFFFFFFF;
        prefs().edit().putInt("background", background).apply();
    }

    /** Darker or lighter by a step, as Krita's K and L keys do. */
    private void shade(float by) {
        float[] hsv = new float[3];
        Color.colorToHSV(canvas.color, hsv);
        hsv[2] = Math.max(0, Math.min(1, hsv[2] + by));
        setColor(Color.HSVToColor(hsv));
    }

    // ---------------------------------------------------------------- the pop-up palette

    private void openPalette(float x, float y) {
        if (paletteLayer != null) return;
        paletteLayer = new FrameLayout(this);
        paletteLayer.setBackgroundColor(0x55000000);
        int[] loc = new int[2];
        canvas.getLocationInWindow(loc);
        int[] rootLoc = new int[2];
        root.getLocationInWindow(rootLoc);
        PopupPalette pp = new PopupPalette(this, favourites(), preset, new ArrayList<>(recent), canvas.color, new PopupPalette.Listener() {
            public void onColor(int color, boolean done) {
                setColor(color);
                if (done) remember(color);
            }
            public void onPreset(Brush.Preset p) {
                choosePreset(p, false);
                closePalette();
            }
            public void onClose() {
                closePalette();
            }
        });
        if (x >= 0) pp.openAt(x + loc[0] - rootLoc[0], y + loc[1] - rootLoc[1]);
        paletteLayer.addView(pp, match());
        root.addView(paletteLayer, match());
        paletteLayer.setAlpha(0);
        paletteLayer.animate().alpha(1).setDuration(160).start();
    }

    private void closePalette() {
        if (paletteLayer == null) return;
        root.removeView(paletteLayer);
        paletteLayer = null;
    }

    // ---------------------------------------------------------------- drawings on the phone

    private File oraOf(long which) { return new File(folder, which + ".ora"); }
    private File jsonOf(long which) { return new File(folder, which + ".json"); }

    private void newDrawing(float aspect) {
        if (painting != null) save();
        id = System.currentTimeMillis();
        if (aspect <= 0) {
            // Fills the space it has on this screen.
            int w = getResources().getDisplayMetrics().widthPixels - Ui.dp(24);
            int h = getResources().getDisplayMetrics().heightPixels - Ui.dp(150 + 118 + 24);
            aspect = Math.max(0.5f, Math.min(2.2f, w / (float) Math.max(1, h)));
        }
        Painting p = Painting.sized(longSide(), aspect);
        p.name = "Drawing, " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(id));
        p.addLayer(null);
        unsaved = false;
        prefs().edit().putLong("last", id).apply();
        attach(p);
    }

    private void attach(Painting p) {
        painting = p;
        canvas.setPainting(p);
        if (monitorCanvas != null) monitorCanvas.setPainting(p);
        title.setText(p.name);
        if (preset != null) choosePreset(find(preset.name), false);
        updateTools();
    }

    private void load(long which) {
        try {
            Painting p;
            if (oraOf(which).exists()) {
                try (InputStream in = new FileInputStream(oraOf(which))) {
                    p = Painting.readOra(in, 4096);
                }
            } else {
                p = migrate(which);
            }
            if (painting != null && id != which) save();
            id = which;
            unsaved = false;
            prefs().edit().putLong("last", id).apply();
            attach(p);
            if (!oraOf(which).exists()) {
                // A drawing from before 3.4: keep it as .ora from now on.
                unsaved = true;
                save();
            }
        } catch (Throwable e) {
            Ui.warn("Could not open drawing " + which, e);
            show(e instanceof OutOfMemoryError ? "Not enough memory to open this drawing" : "Could not open this drawing");
            if (painting == null) newDrawing(0);
        }
    }

    /** Turns a drawing of pen marks from version 3.2 into layers. The old file stays, renamed. */
    private Painting migrate(long which) throws Exception {
        String text = new String(java.nio.file.Files.readAllBytes(jsonOf(which).toPath()), StandardCharsets.UTF_8);
        Sketch s = Sketch.fromJson(new JSONObject(text));
        Bitmap photo = null;
        if (!s.backgroundImage.isEmpty()) {
            File img = new File(folder, s.backgroundImage);
            if (img.exists()) photo = BitmapFactory.decodeFile(img.getPath());
        }
        return Painting.fromSketch(s, photo, longSide());
    }

    /** Saves the drawing as .ora, and a small picture of it for the list, without holding up drawing. */
    void save() {
        if (painting == null) return;
        handler.removeCallbacks(saveSoon);
        File f = oraOf(id);
        if (!unsaved && (f.exists() || isBlank())) return;
        unsaved = false;
        try {
            final List<Painting.Layer> layers = new ArrayList<>(painting.layers);
            final Bitmap[] copies = new Bitmap[layers.size()];
            for (int i = 0; i < copies.length; i++) {
                Painting.Layer l = layers.get(i);
                if (l.dirty || l.png == null) {
                    copies[i] = l.bitmap.copy(Bitmap.Config.ARGB_8888, false);
                    l.dirty = false;
                }
            }
            final String xml = painting.stackXml();
            final Bitmap merged = painting.flatten(painting.width);
            final Bitmap thumb = painting.flatten(360);
            final long which = id;
            final String name = painting.name;
            prefs().edit().putString("name" + which, name).apply();
            worker.execute(() -> {
                try {
                    ArrayList<byte[]> pngs = new ArrayList<>();
                    for (int i = 0; i < copies.length; i++) {
                        if (copies[i] != null) {
                            layers.get(i).png = Painting.png(copies[i]);
                            copies[i].recycle();
                        }
                        pngs.add(layers.get(i).png);
                    }
                    File tmp = new File(f.getPath() + ".tmp");
                    try (OutputStream out = new FileOutputStream(tmp)) {
                        Painting.writeOra(out, xml, pngs, Painting.png(merged), Painting.png(Bitmap.createScaledBitmap(thumb, 256,
                                Math.max(1, 256 * thumb.getHeight() / thumb.getWidth()), true)));
                    }
                    if (!tmp.renameTo(f)) throw new java.io.IOException("Could not replace " + f);
                    try (FileOutputStream out = new FileOutputStream(new File(folder, which + ".png"))) {
                        thumb.compress(Bitmap.CompressFormat.PNG, 90, out);
                    }
                    File old = jsonOf(which);
                    if (old.exists()) old.renameTo(new File(folder, which + ".json.v3.2"));
                    merged.recycle();
                } catch (Throwable e) {
                    Ui.warn("Could not save the drawing", e);
                    handler.post(() -> unsaved = true);
                }
            });
        } catch (Throwable e) {
            Ui.warn("Could not save the drawing", e);
            unsaved = true;
        }
    }

    private boolean isBlank() {
        if (painting.layers.size() > 1) return false;
        return painting.done.isEmpty() && painting.undone.isEmpty();
    }

    private long[] drawings() {
        File[] files = folder.listFiles((d, n) -> n.endsWith(".ora") || n.endsWith(".json"));
        if (files == null) return new long[0];
        long[] ids = new long[files.length];
        int n = 0;
        for (File f : files) {
            try {
                String nm = f.getName();
                long v = Long.parseLong(nm.substring(0, nm.lastIndexOf('.')));
                boolean seen = false;
                for (int i = 0; i < n; i++) seen |= ids[i] == v;
                if (!seen) ids[n++] = v;
            } catch (NumberFormatException ignored) {
                // Not one of ours.
            }
        }
        ids = Arrays.copyOf(ids, n);
        Arrays.sort(ids);
        for (int i = 0; i < n / 2; i++) { long t = ids[i]; ids[i] = ids[n - 1 - i]; ids[n - 1 - i] = t; }
        return ids;
    }

    private String nameOf(long which) {
        if (which == id) return painting.name;
        String n = prefs().getString("name" + which, null);
        if (n != null) return n;
        try {
            if (jsonOf(which).exists()) {
                return new JSONObject(new String(java.nio.file.Files.readAllBytes(jsonOf(which).toPath()), StandardCharsets.UTF_8)).optString("name", "Drawing");
            }
        } catch (Exception ignored) {
            // Fall through.
        }
        return "Drawing";
    }

    private void delete(long which) {
        String img = "";
        try {
            if (jsonOf(which).exists()) img = new JSONObject(new String(java.nio.file.Files.readAllBytes(jsonOf(which).toPath()), StandardCharsets.UTF_8)).optString("image");
        } catch (Exception ignored) {
            // Gone already.
        }
        oraOf(which).delete();
        jsonOf(which).delete();
        new File(folder, which + ".json.v3.2").delete();
        new File(folder, which + ".png").delete();
        new File(folder, which + "-picture.jpg").delete();
        if (!img.isEmpty()) new File(folder, img).delete();
        prefs().edit().remove("name" + which).apply();
        if (which == id) {
            painting = null;
            long[] left = drawings();
            if (left.length > 0) load(left[0]); else newDrawing(0);
        }
    }

    // ---------------------------------------------------------------- files in and out

    /** The whole picture, this many pixels wide. */
    Bitmap render(int width) { return painting.flatten(width); }

    private void exportTo(Uri uri, int kind) {
        save();
        show(kind == PDF ? "Saving PDF…" : kind == ORA ? "Saving OpenRaster file…" : "Saving picture…");
        final Bitmap image = render(painting.width);
        final float aspect = painting.aspect();
        final String xml = painting.stackXml();
        final List<Bitmap> layers = new ArrayList<>();
        if (kind == ORA) for (Painting.Layer l : painting.layers) layers.add(l.bitmap.copy(Bitmap.Config.ARGB_8888, false));
        worker.execute(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (kind == PDF) {
                    // A page 297 mm on its longer side.
                    int w = aspect >= 1 ? 842 : Math.round(842 * aspect);
                    int h = aspect >= 1 ? Math.round(842 / aspect) : 842;
                    PdfDocument doc = new PdfDocument();
                    PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(w, h, 1).create());
                    page.getCanvas().drawBitmap(image, null, new RectF(0, 0, w, h), new Paint(Paint.FILTER_BITMAP_FLAG));
                    doc.finishPage(page);
                    doc.writeTo(out);
                    doc.close();
                } else if (kind == ORA) {
                    ArrayList<byte[]> pngs = new ArrayList<>();
                    for (Bitmap b : layers) {
                        pngs.add(Painting.png(b));
                        b.recycle();
                    }
                    Bitmap thumb = Bitmap.createScaledBitmap(image, 256, Math.max(1, Math.round(256 / aspect)), true);
                    Painting.writeOra(out, xml, pngs, Painting.png(image), Painting.png(thumb));
                } else {
                    image.compress(Bitmap.CompressFormat.PNG, 100, out);
                }
                handler.post(() -> show(kind == PDF ? "Saved as PDF" : kind == ORA ? "Saved as OpenRaster (.ora)" : "Saved as PNG"));
            } catch (Throwable e) {
                Ui.warn("Export failed", e);
                handler.post(() -> show("Could not save the file"));
            }
        });
    }

    private void pick(int request, String... types) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, types);
        startActivityForResult(i, request);
    }

    /** Opens an .ora file or a picture as a new drawing. */
    void openFile(Uri uri) {
        show("Opening…");
        int longest = Math.max(longSide(), 2400);
        worker.execute(() -> {
            try {
                byte[] head = new byte[2];
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null || in.read(head) < 2) throw new java.io.IOException("empty");
                }
                Painting p;
                if (head[0] == 'P' && head[1] == 'K') {
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        p = Painting.readOra(in, longest);
                    }
                } else {
                    Bitmap b = Images.decode(this, uri, longSide());
                    p = new Painting(b.getWidth(), b.getHeight());
                    p.addPicture(b, "Picture");
                    p.done.clear();
                }
                Painting opened = p;
                handler.post(() -> {
                    if (painting != null) save();
                    id = System.currentTimeMillis();
                    if (opened.name.equals("Drawing")) opened.name = "Opened, " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(id));
                    unsaved = true;
                    prefs().edit().putLong("last", id).apply();
                    attach(opened);
                    save();
                    show("Opened with " + opened.layers.size() + (opened.layers.size() == 1 ? " layer" : " layers"));
                });
            } catch (Throwable e) {
                Ui.warn("Could not open", e);
                handler.post(() -> show(e instanceof OutOfMemoryError ? "This picture is too big to open" : "Could not open this file"));
            }
        });
    }

    private void addPictureLayer(Uri uri) {
        if (!roomForLayer()) return;
        worker.execute(() -> {
            try {
                Bitmap b = Images.decode(this, uri, Math.max(painting.width, painting.height));
                handler.post(() -> {
                    painting.addPicture(b, "Picture");
                    redrawAll();
                    show("The picture is on a new layer");
                });
            } catch (Exception e) {
                handler.post(() -> show("Could not open this picture"));
            }
        });
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        switch (request) {
            case OPEN: openFile(uri); break;
            case LAYER_PICTURE: addPictureLayer(uri); break;
            case PNG: case PDF: case ORA: exportTo(uri, request); break;
            default: break;
        }
    }

    private void create(String type, String ext, int request) {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(type);
        i.putExtra(Intent.EXTRA_TITLE, painting.name.replaceAll("[\\\\/:*?\"<>|]", "-") + ext);
        startActivityForResult(i, request);
    }

    // ---------------------------------------------------------------- layers

    private boolean roomForLayer() {
        Runtime r = Runtime.getRuntime();
        long free = r.maxMemory() - (r.totalMemory() - r.freeMemory());
        if (Painting.layerRoom(free, painting) < 1) {
            show("Not enough memory for another layer. Merge or delete some first.");
            return false;
        }
        return true;
    }

    private Page layersPage() {
        return new Page("Layers", list -> {
            LinearLayout bar = new LinearLayout(this);
            bar.setGravity(Gravity.CENTER);
            bar.addView(layerAction("New layer", () -> { if (roomForLayer()) { painting.newLayer(); redrawAll(); } }));
            bar.addView(layerAction("Duplicate", () -> { if (roomForLayer()) { painting.duplicate(); redrawAll(); } }));
            bar.addView(layerAction("Merge down", () -> { if (!painting.mergeDown()) show("Nothing under this layer"); else redrawAll(); }));
            list.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(52)));
            for (int i = painting.layers.size() - 1; i >= 0; i--) {
                final int k = i;
                Painting.Layer l = painting.layers.get(i);
                LinearLayout r = rowShell(list);
                r.getLayoutParams().height = Ui.dp(68);
                ImageView thumb = new ImageView(this);
                thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
                thumb.setImageBitmap(layerThumb(l));
                r.addView(thumb, new LinearLayout.LayoutParams(Ui.dp(64), Ui.dp(50)));
                LinearLayout words = new LinearLayout(this);
                words.setOrientation(LinearLayout.VERTICAL);
                words.addView(label(l.name, k == painting.current ? Ui.OCHRE : Ui.WHITE));
                String info = Painting.BLEND_NAMES[l.blend] + " · " + Math.round(l.opacity * 100) + "%" + (l.alphaLock ? " · alpha locked" : "");
                TextView sub = label(info, 0x80FFF1E0);
                sub.setTextSize(12);
                words.addView(sub);
                LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, -2, 1);
                wp.leftMargin = Ui.dp(12);
                r.addView(words, wp);
                GlyphIcon eye = new GlyphIcon(this, GlyphIcon.EYE, false, 0.5f);
                eye.setAlpha(l.visible ? 1 : 0.3f);
                eye.setContentDescription(l.visible ? "Shown; tap to hide" : "Hidden; tap to show");
                Ui.pressable(eye, 0.85f, () -> {
                    painting.changeLayer(() -> l.visible = !l.visible);
                    redrawAll();
                });
                r.addView(eye, new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(40)));
                r.setAlpha(l.visible ? 1 : 0.6f);
                Ui.pressable(r, 0.97f, () -> {
                    if (painting.current == k) {
                        push(layerProperties());
                    } else {
                        painting.current = k;
                        updateTools();
                        refreshSheet();
                    }
                });
            }
            TextView hint = text(12, 0x80FFF1E0, false);
            hint.setSingleLine(false);
            hint.setText("Tap a layer to paint on it; tap it again for its settings. The top of the list is the top of the picture.");
            hint.setPadding(Ui.dp(24), Ui.dp(10), Ui.dp(24), 0);
            list.addView(hint);
        });
    }

    private View layerAction(String name, Runnable action) {
        TextView t = text(13, Ui.WHITE, true);
        t.setText(name);
        t.setGravity(Gravity.CENTER);
        t.setBackground(new Ui.Glass(-1, Ui.GLASS));
        t.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        Ui.pressable(t, 0.92f, () -> {
            action.run();
            refreshSheet();
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, Ui.dp(40));
        p.leftMargin = p.rightMargin = Ui.dp(4);
        t.setLayoutParams(p);
        return t;
    }

    private Bitmap layerThumb(Painting.Layer l) {
        int w = Ui.dp(64), h = Math.max(1, Math.round(w / painting.aspect()));
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        // A checkerboard shows what is clear.
        Paint p = new Paint();
        int cell = Math.max(2, Ui.dp(5));
        for (int y = 0; y < h; y += cell) for (int x = 0; x < w; x += cell) {
            p.setColor(((x / cell + y / cell) & 1) == 0 ? 0xFFE8E2DA : 0xFFC9C2B9);
            c.drawRect(x, y, x + cell, y + cell, p);
        }
        c.drawBitmap(l.bitmap, null, new RectF(0, 0, w, h), new Paint(Paint.FILTER_BITMAP_FLAG));
        return b;
    }

    private Page layerProperties() {
        Painting.Layer l = painting.layer();
        return new Page(l.name, list -> {
            EditText name = new EditText(this);
            name.setText(l.name);
            name.setSingleLine(true);
            name.setTextColor(Ui.WHITE);
            name.setTextSize(16);
            name.setBackground(new Ui.Glass(Ui.dp(14), Ui.GLASS));
            name.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(12));
            LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
            np.leftMargin = np.rightMargin = Ui.dp(20);
            np.topMargin = Ui.dp(8);
            list.addView(name, np);
            action(list, "Save name", () -> {
                String n = name.getText().toString().trim();
                if (!n.isEmpty() && !n.equals(l.name)) painting.changeLayer(() -> l.name = n);
                hideKeyboard(name);
                redrawAll();
                pop();
            });
            row(list, "Opacity", Math.round(l.opacity * 100) + "%", () -> push(new Page("Opacity", p -> {
                for (int v = 100; v >= 10; v -= 10) {
                    final float o = v / 100f;
                    choice(p, v + "%", Math.round(l.opacity * 100) == v, () -> { painting.changeLayer(() -> l.opacity = o); redrawAll(); });
                }
            })));
            row(list, "Blend mode", Painting.BLEND_NAMES[l.blend], () -> push(new Page("Blend mode", p -> {
                for (int i = 0; i < Painting.BLEND_NAMES.length; i++) {
                    final int m = i;
                    String n = Painting.BLEND_NAMES[i] + (Painting.blendWorksHere(i) ? "" : " (Android 10 and newer)");
                    choice(p, n, l.blend == i, () -> { painting.changeLayer(() -> l.blend = m); redrawAll(); });
                }
            })));
            toggle(list, "Shown", l.visible, on -> { painting.changeLayer(() -> l.visible = on); redrawAll(); });
            toggle(list, "Alpha lock: paint only on what is there", l.alphaLock, on -> { painting.changeLayer(() -> l.alphaLock = on); redrawAll(); });
            action(list, "Move up", () -> { if (painting.move(1)) redrawAll(); else show("This is the top layer"); });
            action(list, "Move down", () -> { if (painting.move(-1)) redrawAll(); else show("This is the bottom layer"); });
            action(list, "Duplicate layer", () -> { if (roomForLayer()) { painting.duplicate(); redrawAll(); pop(); } });
            action(list, "Merge down", () -> { if (painting.mergeDown()) { redrawAll(); pop(); } else show("Nothing under this layer"); });
            action(list, "Clear layer", () -> { painting.clearLayer(); redrawAll(); show("Cleared. Undo brings it back."); });
            danger(list, "Delete layer", () -> { painting.removeLayer(); redrawAll(); pop(); show("Deleted. Undo brings it back."); });
        });
    }

    private void hideKeyboard(View v) {
        android.view.inputmethod.InputMethodManager im = getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (im != null) im.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    // ---------------------------------------------------------------- sheets

    private Page presetsPage() {
        return new Page("Brushes", list -> {
            row(list, "Brush settings", preset.name, () -> push(brushSettings()));
            for (String group : Brush.GROUPS) {
                TextView h = text(12, Ui.OCHRE, true);
                h.setGravity(Gravity.START);
                h.setText(group.toUpperCase(Locale.getDefault()));
                h.setPadding(Ui.dp(24), Ui.dp(14), Ui.dp(24), Ui.dp(2));
                list.addView(h, new LinearLayout.LayoutParams(-1, -2));
                for (Brush.Preset p : presets) {
                    if (!p.group.equals(group)) continue;
                    LinearLayout r = rowShell(list);
                    r.getLayoutParams().height = Ui.dp(58);
                    ImageView pic = new ImageView(this);
                    pic.setImageBitmap(Brush.preview(p, 0xFF1C1512, Ui.dp(120), Ui.dp(40)));
                    pic.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    r.addView(pic, new LinearLayout.LayoutParams(Ui.dp(120), Ui.dp(40)));
                    TextView n = label(p.name, p.name.equals(preset.name) ? Ui.OCHRE : Ui.WHITE);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                    lp.leftMargin = Ui.dp(14);
                    r.addView(n, lp);
                    r.setContentDescription(p.name);
                    Ui.pressable(r, 0.97f, () -> {
                        choosePreset(p, false);
                        if (canvas.tool != PaintView.SHAPE) setTool(PaintView.BRUSH);
                        closeSheet();
                    });
                }
            }
        });
    }

    private Page brushSettings() {
        return new Page(preset.name, list -> {
            float scale = Math.max(painting.width, painting.height) / 1600f;
            row(list, "Size", Math.round(canvas.size) + " px", () -> push(new Page("Size", p -> {
                for (int v : new int[] {1, 2, 3, 4, 6, 8, 10, 14, 20, 28, 40, 60, 80, 120, 160, 240, 320}) {
                    final float px = v * scale;
                    choice(p, Math.round(px) + " px", Math.round(canvas.size) == Math.round(px), () -> { canvas.size = Math.max(1, px); keepTweak(); });
                }
            })));
            row(list, "Opacity", Math.round(preset.opacity * 100) + "%", () -> push(new Page("Opacity", p -> {
                for (int v = 100; v >= 10; v -= 10) {
                    final float o = v / 100f;
                    choice(p, v + "%", Math.round(preset.opacity * 100) == v, () -> { preset.opacity = o; keepTweak(); });
                }
            })));
            row(list, "Flow", Math.round(preset.flow * 100) + "%", () -> push(new Page("Flow", p -> {
                for (int v : new int[] {100, 80, 60, 40, 25, 15, 8}) {
                    final float o = v / 100f;
                    choice(p, v + "%", Math.round(preset.flow * 100) == v, () -> { preset.flow = o; keepTweak(); });
                }
            })));
            row(list, "Smoothing", PaintView.SMOOTHING[canvas.smoothing], () -> push(smoothingPage()));
            boolean fav = false;
            for (Brush.Preset f : favourites()) fav |= f.name.equals(preset.name);
            toggle(list, "In the pop-up palette", fav, on -> setFavourite(find(preset.name), on));
            action(list, "Reset this brush", () -> {
                JSONObject all = tweaks();
                all.remove(preset.name);
                prefs().edit().putString("tweaks", all.toString()).apply();
                choosePreset(find(preset.name), false);
                refreshSheet();
            });
            TextView about = text(12, 0x80FFF1E0, false);
            about.setSingleLine(false);
            about.setText("Pressure from a stylus changes " + (preset.pressureSize > 0 && preset.pressureOpacity > 0 ? "size and opacity"
                    : preset.pressureSize > 0 ? "size" : preset.pressureOpacity > 0 ? "opacity" : "nothing") + " with this brush. Keys: [ and ] size, I and O opacity.");
            about.setPadding(Ui.dp(24), Ui.dp(10), Ui.dp(24), 0);
            list.addView(about);
        });
    }

    private Page smoothingPage() {
        return new Page("Smoothing", p -> {
            for (int i = 0; i < PaintView.SMOOTHING.length; i++) {
                final int k = i;
                choice(p, PaintView.SMOOTHING[i], canvas.smoothing == i, () -> {
                    canvas.smoothing = k;
                    prefs().edit().putInt("smoothing", k).apply();
                });
            }
        });
    }

    private Page shapesPage() {
        return new Page("Shapes", list -> {
            for (int s = 0; s < Brush.SHAPE_NAMES.length; s++) {
                final int k = s;
                choice(list, Brush.SHAPE_NAMES[s], canvas.shape == s, () -> {
                    canvas.shape = k;
                    prefs().edit().putInt("shape2", k).apply();
                    setTool(PaintView.SHAPE);
                });
            }
            toggle(list, "Fill rectangles and ellipses", canvas.shapeFilled, on -> {
                canvas.shapeFilled = on;
                prefs().edit().putBoolean("shapeFilled", on).apply();
                updateTools();
            });
            TextView about = text(12, 0x80FFF1E0, false);
            about.setSingleLine(false);
            about.setText("Outlines are drawn with the brush you have chosen.");
            about.setPadding(Ui.dp(24), Ui.dp(10), Ui.dp(24), 0);
            list.addView(about);
        });
    }

    private Page fillPage() {
        return new Page("Fill", list -> {
            choice(list, "Fill what is on this layer", !canvas.fillWhole, () -> { canvas.fillWhole = false; prefs().edit().putBoolean("fillWhole", false).apply(); });
            choice(list, "Fill what shows, all layers", canvas.fillWhole, () -> { canvas.fillWhole = true; prefs().edit().putBoolean("fillWhole", true).apply(); });
        });
    }

    private Page colours() {
        return new Page("Colours", list -> {
            LinearLayout pair = new LinearLayout(this);
            pair.setGravity(Gravity.CENTER);
            View fg = new View(this);
            fg.setBackground(swatch(canvas.color));
            fg.setContentDescription("Foreground colour");
            pair.addView(fg, new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52)));
            View bg = new View(this);
            bg.setBackground(swatch(background));
            bg.setContentDescription("Background colour; tap to swap");
            Ui.pressable(bg, 0.9f, () -> { swapColors(); refreshSheet(); });
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(Ui.dp(38), Ui.dp(38));
            bp.leftMargin = Ui.dp(14);
            pair.addView(bg, bp);
            TextView hex = text(15, Ui.WHITE, true);
            hex.setText(String.format("#%06X", canvas.color & 0xFFFFFF));
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-2, -2);
            hp.leftMargin = Ui.dp(18);
            pair.addView(hex, hp);
            list.addView(pair, new LinearLayout.LayoutParams(-1, Ui.dp(70)));
            int per = 6;
            for (int r = 0; r * per < PALETTE.length; r++) {
                LinearLayout line = new LinearLayout(this);
                line.setGravity(Gravity.CENTER);
                for (int k = r * per; k < Math.min(PALETTE.length, (r + 1) * per); k++) line.addView(swatchCell(PALETTE[k]), new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52)));
                list.addView(line, new LinearLayout.LayoutParams(-1, -2));
            }
            if (!recent.isEmpty()) {
                TextView h = text(12, Ui.OCHRE, true);
                h.setText("RECENT");
                h.setPadding(0, Ui.dp(8), 0, Ui.dp(2));
                list.addView(h, new LinearLayout.LayoutParams(-1, -2));
                LinearLayout line = new LinearLayout(this);
                line.setGravity(Gravity.CENTER);
                for (int i = 0; i < Math.min(6, recent.size()); i++) line.addView(swatchCell(recent.get(i)), new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52)));
                list.addView(line, new LinearLayout.LayoutParams(-1, -2));
            }
            action(list, "Swap foreground and background (X)", () -> { swapColors(); refreshSheet(); });
            action(list, "Black and white (D)", () -> { resetColors(); refreshSheet(); });
            action(list, "Colour by number", () -> push(hexPage()));
        });
    }

    private View swatchCell(int c) {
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
            setColor(c);
            remember(c);
            if (canvas.eraser) toggleEraser();
            closeSheet();
        });
        return cell;
    }

    private Page hexPage() {
        return new Page("Colour by number", list -> {
            EditText t = new EditText(this);
            t.setText(String.format("%06X", canvas.color & 0xFFFFFF));
            t.setSingleLine(true);
            t.setTextColor(Ui.WHITE);
            t.setTextSize(18);
            t.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
            t.setBackground(new Ui.Glass(Ui.dp(14), Ui.GLASS));
            t.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(12));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.leftMargin = p.rightMargin = Ui.dp(20);
            p.topMargin = Ui.dp(8);
            list.addView(t, p);
            action(list, "Use this colour", () -> {
                try {
                    String s = t.getText().toString().trim().replace("#", "");
                    setColor(0xFF000000 | Integer.parseInt(s, 16));
                    remember(canvas.color);
                    hideKeyboard(t);
                    closeSheet();
                } catch (NumberFormatException e) {
                    show("Six hex digits, like E3A857");
                }
            });
        });
    }

    private Page settings() {
        return new Page("Draw", list -> {
            row(list, "New drawing", "Choose a shape", () -> push(new Page("New drawing", l -> {
                float[] aspects = {0, 16f / 9f, 4f / 3f, 1f, 210f / 297f, 297f / 210f};
                String[] names = {"Fit this screen", "Monitor, 16:9", "4:3", "Square", "A4 upright", "A4 sideways"};
                for (int i = 0; i < aspects.length; i++) {
                    final float a = aspects[i];
                    action(l, names[i], () -> {
                        closeSheet();
                        newDrawing(a);
                        show("New drawing");
                    });
                }
            })));
            row(list, "My drawings", String.valueOf(drawings().length), () -> {
                save();
                push(gallery());
            });
            row(list, "Name", painting.name, () -> push(rename()));
            row(list, "Export", "PNG, PDF, OpenRaster", () -> push(new Page("Export", l -> {
                action(l, "Save as PNG picture", () -> { closeSheet(); create("image/png", ".png", PNG); });
                action(l, "Save as PDF", () -> { closeSheet(); create("application/pdf", ".pdf", PDF); });
                action(l, "Save as OpenRaster (.ora), with layers", () -> { closeSheet(); create("image/openraster", ".ora", ORA); });
            })));
            action(list, "Open a picture or .ora file", () -> {
                closeSheet();
                pick(OPEN, "image/*", "image/openraster", "application/zip", "application/octet-stream");
            });
            action(list, "Add a picture as a layer", () -> {
                closeSheet();
                pick(LAYER_PICTURE, "image/*");
            });
            TextView h = text(12, Ui.OCHRE, true);
            h.setText("CANVAS");
            h.setGravity(Gravity.START);
            h.setPadding(Ui.dp(24), Ui.dp(14), Ui.dp(24), Ui.dp(2));
            list.addView(h, new LinearLayout.LayoutParams(-1, -2));
            row(list, "Paper colour", BACKGROUND_NAMES[indexOf(BACKGROUNDS, painting.background)], () -> push(new Page("Paper colour", l -> {
                for (int i = 0; i < BACKGROUNDS.length; i++) {
                    final int c = BACKGROUNDS[i];
                    choice(l, BACKGROUND_NAMES[i], painting.background == c, () -> {
                        painting.background = c;
                        // Dark paper gets light paint to start with.
                        if (Sketch.dark(c) == Sketch.dark(canvas.color)) setColor(Sketch.dark(c) ? 0xFFFFFFFF : PALETTE[0]);
                        redrawAll();
                    });
                }
            })));
            row(list, "Lines on the paper", Sketch.GRID_NAMES[painting.grid], () -> push(new Page("Lines on the paper", l -> {
                for (int i = 0; i < Sketch.GRID_NAMES.length; i++) {
                    final int g = i;
                    choice(l, Sketch.GRID_NAMES[i], painting.grid == g, () -> { painting.grid = g; redrawAll(); });
                }
            })));
            toggle(list, "Mirror drawing left and right", canvas.mirrorX, on -> { canvas.mirrorX = on; canvas.invalidate(); });
            toggle(list, "Mirror drawing top and bottom", canvas.mirrorY, on -> { canvas.mirrorY = on; canvas.invalidate(); });
            row(list, "Smoothing", PaintView.SMOOTHING[canvas.smoothing], () -> push(smoothingPage()));
            action(list, "Turn the canvas left (4)", () -> canvas.rotateBy(-15));
            action(list, "Turn the canvas right (6)", () -> canvas.rotateBy(15));
            action(list, "Mirror the view (M)", canvas::mirrorView);
            action(list, "Fit the page (2)", canvas::resetView);
            action(list, "Actual pixels (1)", canvas::actualPixels);
            toggle(list, "Finger draws", canvas.fingerDraws, on -> {
                canvas.fingerDraws = on;
                prefs().edit().putBoolean("finger", on).apply();
                show(on ? "Finger and stylus draw" : "Only a stylus draws; a finger moves the canvas");
            });
            if (StageService.showing(DrawActivity.class)) danger(list, "Stop showing on monitor", () -> { closeSheet(); toggleMonitor(); });
            else action(list, "Show on monitor", () -> { closeSheet(); stage(); });
            row(list, "Keyboard", "Krita's keys", () -> push(keysPage()));
            if (painting.layers.size() > 1) action(list, "Flatten image", () -> {
                painting.flattenAll();
                redrawAll();
                closeSheet();
                show("One layer now. Undo brings the layers back.");
            });
        });
    }

    private Page keysPage() {
        return new Page("Keyboard", list -> {
            TextView t = text(13, 0xDDFFF1E0, false);
            t.setSingleLine(false);
            t.setGravity(Gravity.START);
            t.setLineSpacing(Ui.dp(3), 1);
            t.setText("B brush · E eraser mode · V line · F fill · P colour picker\n"
                    + "[ ] smaller and bigger · I O less and more opacity\n"
                    + "K L darker and lighter · X swap colours · D black and white\n"
                    + "/ the brush before · F6 brushes · F5 brush settings\n"
                    + "M mirror the view · 4 6 turn the canvas · 5 upright · 1 actual pixels · 2 fit\n"
                    + "Insert new layer · Ctrl+J duplicate · Ctrl+E merge down · Ctrl+Shift+E flatten\n"
                    + "Shift+Delete delete layer · Page Up and Down choose a layer · F2 rename · F3 layer settings\n"
                    + "Ctrl+Z undo · Ctrl+Shift+Z or Ctrl+Y redo · Ctrl+S save · Ctrl+N new · Tab hide the controls\n"
                    + "Mouse: right click for the palette, the wheel zooms, Ctrl and the wheel turns.");
            t.setPadding(Ui.dp(24), Ui.dp(6), Ui.dp(24), Ui.dp(6));
            list.addView(t, new LinearLayout.LayoutParams(-1, -2));
        });
    }

    private static int indexOf(int[] list, int v) {
        for (int i = 0; i < list.length; i++) if (list[i] == v) return i;
        return 0;
    }

    private Page rename() {
        return new Page("Name", list -> {
            EditText t = new EditText(this);
            t.setText(painting.name);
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
                    painting.name = n;
                    title.setText(n);
                    unsaved = true;
                    save();
                }
                hideKeyboard(t);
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
                File f = oraOf(which).exists() ? oraOf(which) : jsonOf(which);
                TextView when = label(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(f.lastModified())), 0x80FFF1E0);
                when.setTextSize(12);
                words.addView(when);
                LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, -2, 1);
                wp.leftMargin = Ui.dp(14);
                r.addView(words, wp);
                GlyphIcon bin = new GlyphIcon(this, GlyphIcon.CLEAR, false, 0.45f);
                bin.setContentDescription("Delete drawing");
                Ui.pressable(bin, 0.85f, () -> push(new Page("Delete drawing?", l -> danger(l, "Delete \"" + nameOf(which) + "\"", () -> {
                    delete(which);
                    pop();
                    pop();
                    push(gallery());
                }))));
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
            monitorCanvas = new PaintView(ctx, true);
            monitorCanvas.wetFrom(canvas);
            monitorCanvas.setPainting(painting);
            f.addView(monitorCanvas, new FrameLayout.LayoutParams(-1, -1));
            return f;
        });
    }

    // ---------------------------------------------------------------- keys and leaving

    private void toggleControls() {
        controlsHidden = !controlsHidden;
        for (View v : new View[] {top, tools, row}) {
            v.animate().alpha(controlsHidden ? 0 : 1).setDuration(200).start();
            v.setEnabled(!controlsHidden);
            v.setVisibility(View.VISIBLE);
            if (controlsHidden) v.postDelayed(() -> { if (controlsHidden) v.setVisibility(View.INVISIBLE); }, 210);
        }
        FrameLayout.LayoutParams cp = (FrameLayout.LayoutParams) canvas.getLayoutParams();
        cp.topMargin = controlsHidden ? 0 : Ui.dp(150);
        cp.bottomMargin = controlsHidden ? 0 : Ui.dp(118);
        canvas.setLayoutParams(cp);
    }

    @Override
    protected void onBack() {
        if (paletteLayer != null) {
            closePalette();
            return;
        }
        if (controlsHidden && !sheetOpen()) {
            toggleControls();
            return;
        }
        super.onBack();
    }

    @Override
    protected boolean onKey(KeyEvent e) {
        if (getCurrentFocus() instanceof EditText) return false;
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        int k = e.getKeyCode();
        if (e.isCtrlPressed()) {
            switch (k) {
                case KeyEvent.KEYCODE_Z: if (down) { if (e.isShiftPressed()) redo(); else undo(); } return true;
                case KeyEvent.KEYCODE_Y: if (down) redo(); return true;
                case KeyEvent.KEYCODE_S: if (down) { unsaved = true; save(); show("Saved"); } return true;
                case KeyEvent.KEYCODE_N: if (down) { newDrawing(0); show("New drawing"); } return true;
                case KeyEvent.KEYCODE_J: if (down && roomForLayer()) { painting.duplicate(); redrawAll(); } return true;
                case KeyEvent.KEYCODE_E:
                    if (down) {
                        if (e.isShiftPressed()) painting.flattenAll(); else painting.mergeDown();
                        redrawAll();
                    }
                    return true;
                default: return false;
            }
        }
        if (!down) return isOurs(k);
        switch (k) {
            case KeyEvent.KEYCODE_B: setTool(PaintView.BRUSH); return true;
            case KeyEvent.KEYCODE_E: toggleEraser(); return true;
            case KeyEvent.KEYCODE_V: canvas.shape = Brush.LINE; setTool(PaintView.SHAPE); return true;
            case KeyEvent.KEYCODE_F: setTool(PaintView.FILL); return true;
            case KeyEvent.KEYCODE_P: setTool(PaintView.PICKER); return true;
            case KeyEvent.KEYCODE_LEFT_BRACKET: canvas.size = Math.max(1, canvas.size / 1.2f); keepTweak(); return true;
            case KeyEvent.KEYCODE_RIGHT_BRACKET: canvas.size = Math.min(1000, Math.max(canvas.size + 1, canvas.size * 1.2f)); keepTweak(); return true;
            case KeyEvent.KEYCODE_I: preset.opacity = Math.max(0.05f, preset.opacity - 0.1f); keepTweak(); return true;
            case KeyEvent.KEYCODE_O: preset.opacity = Math.min(1, preset.opacity + 0.1f); keepTweak(); return true;
            case KeyEvent.KEYCODE_K: shade(-0.1f); return true;
            case KeyEvent.KEYCODE_L: shade(0.1f); return true;
            case KeyEvent.KEYCODE_X: swapColors(); return true;
            case KeyEvent.KEYCODE_D: resetColors(); return true;
            case KeyEvent.KEYCODE_SLASH: if (previousPreset != null) choosePreset(previousPreset, true); return true;
            case KeyEvent.KEYCODE_M: canvas.mirrorView(); return true;
            case KeyEvent.KEYCODE_4: canvas.rotateBy(-15); return true;
            case KeyEvent.KEYCODE_6: canvas.rotateBy(15); return true;
            case KeyEvent.KEYCODE_5: canvas.rotateBy(-canvas.rotation()); return true;
            case KeyEvent.KEYCODE_1: canvas.actualPixels(); return true;
            case KeyEvent.KEYCODE_2: case KeyEvent.KEYCODE_0: canvas.resetView(); return true;
            case KeyEvent.KEYCODE_F5: openSheet(brushSettings()); return true;
            case KeyEvent.KEYCODE_F6: openSheet(presetsPage()); return true;
            case KeyEvent.KEYCODE_F2: openSheet(layersPage()); push(layerProperties()); return true;
            case KeyEvent.KEYCODE_F3: openSheet(layersPage()); push(layerProperties()); return true;
            case KeyEvent.KEYCODE_INSERT: if (roomForLayer()) { painting.newLayer(); redrawAll(); } return true;
            case KeyEvent.KEYCODE_FORWARD_DEL:
            case KeyEvent.KEYCODE_DEL:
                if (e.isShiftPressed()) { painting.removeLayer(); redrawAll(); show("Layer deleted. Ctrl+Z brings it back."); return true; }
                return false;
            case KeyEvent.KEYCODE_PAGE_UP: painting.current = Math.min(painting.layers.size() - 1, painting.current + 1); updateTools(); return true;
            case KeyEvent.KEYCODE_PAGE_DOWN: painting.current = Math.max(0, painting.current - 1); updateTools(); return true;
            case KeyEvent.KEYCODE_TAB: toggleControls(); return true;
            default: return false;
        }
    }

    private static boolean isOurs(int k) {
        switch (k) {
            case KeyEvent.KEYCODE_B: case KeyEvent.KEYCODE_E: case KeyEvent.KEYCODE_V: case KeyEvent.KEYCODE_F:
            case KeyEvent.KEYCODE_P: case KeyEvent.KEYCODE_LEFT_BRACKET: case KeyEvent.KEYCODE_RIGHT_BRACKET:
            case KeyEvent.KEYCODE_I: case KeyEvent.KEYCODE_O: case KeyEvent.KEYCODE_K: case KeyEvent.KEYCODE_L:
            case KeyEvent.KEYCODE_X: case KeyEvent.KEYCODE_D: case KeyEvent.KEYCODE_SLASH: case KeyEvent.KEYCODE_M:
            case KeyEvent.KEYCODE_TAB: case KeyEvent.KEYCODE_INSERT:
                return true;
            default:
                return false;
        }
    }

    @Override
    protected void onPause() {
        save();
        super.onPause();
    }

    // For tests.
    PaintView canvas() { return canvas; }
    Painting painting() { return painting; }
    void doUndo() { undo(); }
    void doRedo() { redo(); }
    void usePreset(String name) { choosePreset(find(name), false); }
    void useTool(int tool) { setTool(tool); }
    void eraser(boolean on) { if (canvas.eraser != on) toggleEraser(); }
    void palette() { openPalette(-1, -1); }
    boolean paletteOpen() { return paletteLayer != null; }
    String presetName() { return preset.name; }
    long drawingId() { return id; }
    void key(int code, int meta) {
        onKey(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, meta));
        onKey(new KeyEvent(0, 0, KeyEvent.ACTION_UP, code, 0, meta));
    }
}
