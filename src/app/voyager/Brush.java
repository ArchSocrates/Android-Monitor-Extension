package app.voyager;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.HashMap;
import java.util.Random;

/**
 * A brush engine that paints with dabs, the way Krita's pixel brush does: a tip stamped along
 * the stroke, with size, opacity, flow, spacing, hardness, a paper grain, scatter, a flat tip
 * turned to an angle or along the stroke, and pressure changing size and opacity. Some brushes
 * smudge or blur what is already painted, and any brush can erase. The presets are Voyager's
 * own, in the families Krita ships with.
 */
final class Brush {
    static final int PAINT = 0, ERASE = 1, SMUDGE = 2, BLUR = 3;
    static final int ROUND = 0, RIM = 1, BRISTLES = 2, SQUARE = 3;

    static final class Preset {
        final String name, group;
        /** Size in pixels on a painting 1600 pixels on its longer side. */
        float size;
        float opacity = 1, flow = 1, spacing = 0.08f, hardness = 0.8f, grain, scatter;
        float roundness = 1, angle;
        boolean followStroke;
        /** How much pressure changes the size and the opacity, 0 to 1, and the smallest size it can give. */
        float pressureSize, pressureOpacity, minSize = 0.15f;
        int kind = PAINT, tip = ROUND;
        /** Smudge: how far colour is dragged, 0 to 1. */
        float smear = 0.8f;

        Preset(String group, String name, float size) {
            this.group = group;
            this.name = name;
            this.size = size;
        }

        Preset o(float opacity, float flow) { this.opacity = opacity; this.flow = flow; return this; }
        Preset hard(float h) { hardness = h; return this; }
        Preset space(float s) { spacing = s; return this; }
        Preset grain(float g) { grain = g; return this; }
        Preset scatter(float s) { scatter = s; return this; }
        Preset flat(float roundness, float angle, boolean follow) { this.roundness = roundness; this.angle = angle; followStroke = follow; return this; }
        Preset press(float size, float opacity, float min) { pressureSize = size; pressureOpacity = opacity; minSize = min; return this; }
        Preset kind(int k) { kind = k; return this; }
        Preset tip(int t) { tip = t; return this; }
        Preset smear(float s) { smear = s; return this; }

        Preset copy() {
            Preset p = new Preset(group, name, size);
            p.opacity = opacity; p.flow = flow; p.spacing = spacing; p.hardness = hardness; p.grain = grain; p.scatter = scatter;
            p.roundness = roundness; p.angle = angle; p.followStroke = followStroke;
            p.pressureSize = pressureSize; p.pressureOpacity = pressureOpacity; p.minSize = minSize;
            p.kind = kind; p.tip = tip; p.smear = smear;
            return p;
        }
    }

    static final String[] GROUPS = {"Basic", "Pencils", "Ink", "Markers", "Paint", "Airbrush", "Chalk and charcoal", "Blend", "Pixel art", "Erasers"};

    static Preset[] presets() {
        return new Preset[] {
                new Preset("Basic", "Round, hard", 14).hard(0.92f).press(0.6f, 0, 0.3f),
                new Preset("Basic", "Round, soft opacity", 30).hard(0.45f).press(0, 1, 0.3f),
                new Preset("Basic", "Round, flow", 36).hard(0.6f).o(1, 0.35f).press(0.3f, 0.6f, 0.4f),
                new Preset("Pencils", "Pencil, HB", 4).hard(0.85f).grain(0.55f).o(0.9f, 1).press(0.3f, 0.8f, 0.5f).space(0.05f),
                new Preset("Pencils", "Pencil, soft 6B", 10).hard(0.7f).grain(0.75f).o(0.95f, 1).press(0.4f, 0.9f, 0.4f).space(0.05f),
                new Preset("Pencils", "Sketching pencil", 3).hard(0.9f).grain(0.35f).o(0.7f, 1).press(0.2f, 0.8f, 0.5f).space(0.05f),
                new Preset("Ink", "Fineliner", 5).hard(1).space(0.04f),
                new Preset("Ink", "G-pen", 12).hard(1).press(1, 0, 0.05f).space(0.04f),
                new Preset("Ink", "Brush pen", 26).hard(0.95f).flat(0.55f, 30, false).press(1, 0, 0.08f).space(0.04f),
                new Preset("Ink", "Rough ink", 16).hard(1).grain(0.35f).press(0.8f, 0, 0.2f).space(0.05f),
                new Preset("Ink", "Sumi brush", 44).tip(BRISTLES).press(0.8f, 0.3f, 0.2f).space(0.04f),
                new Preset("Markers", "Chisel marker", 30).hard(0.95f).flat(0.25f, 45, false).o(0.75f, 1).space(0.04f),
                new Preset("Markers", "Felt-tip", 14).hard(0.85f).o(0.85f, 1).space(0.05f),
                new Preset("Markers", "Dry marker", 24).hard(0.8f).grain(0.5f).o(0.8f, 1).space(0.05f),
                new Preset("Paint", "Oil, bristles", 40).tip(BRISTLES).o(1, 0.9f).press(0.4f, 0, 0.4f).flat(1, 0, true).space(0.05f),
                new Preset("Paint", "Gouache, flat", 36).hard(0.85f).flat(0.4f, 0, true).press(0.4f, 0, 0.4f).space(0.05f),
                new Preset("Paint", "Watercolour", 60).tip(RIM).o(0.45f, 0.6f).press(0.5f, 0, 0.3f).space(0.06f),
                new Preset("Paint", "Wet wash", 120).hard(0).o(0.35f, 0.7f).space(0.06f),
                new Preset("Airbrush", "Airbrush, soft", 80).hard(0).o(1, 0.3f).press(0, 1, 0.3f).space(0.05f),
                new Preset("Airbrush", "Splatter", 50).hard(0.9f).scatter(1.4f).o(1, 0.9f).space(0.12f),
                new Preset("Chalk and charcoal", "Chalk", 30).hard(0.75f).grain(0.85f).press(0.3f, 0.5f, 0.5f).space(0.06f),
                new Preset("Chalk and charcoal", "Charcoal", 22).hard(0.7f).grain(0.7f).flat(0.5f, 0, true).press(0.4f, 0.6f, 0.4f).space(0.05f),
                new Preset("Chalk and charcoal", "Pastel", 40).hard(0.6f).grain(0.6f).o(0.9f, 1).press(0.3f, 0.4f, 0.5f).space(0.06f),
                new Preset("Blend", "Blender, smudge", 40).hard(0.5f).kind(SMUDGE).smear(0.75f).space(0.06f),
                new Preset("Blend", "Blender, soft blur", 50).hard(0.2f).kind(BLUR).o(0.8f, 1).space(0.1f),
                new Preset("Blend", "Finger smear", 60).hard(0.3f).kind(SMUDGE).smear(0.93f).space(0.05f),
                new Preset("Pixel art", "Pixel, 1 px", 1).tip(SQUARE).hard(1).space(0.5f),
                new Preset("Pixel art", "Pixel, 4 px", 4).tip(SQUARE).hard(1).space(0.25f),
                new Preset("Erasers", "Eraser, hard", 30).hard(0.95f).kind(ERASE),
                new Preset("Erasers", "Eraser, soft", 70).hard(0).o(1, 0.5f).kind(ERASE),
                new Preset("Erasers", "Eraser, small", 8).hard(0.9f).kind(ERASE).space(0.05f),
        };
    }

    // ---------------------------------------------------------------- tips and grain

    private static final int TIP = 128;
    private static final HashMap<String, Bitmap> TIPS = new HashMap<>();
    private static final HashMap<Integer, Bitmap> GRAINS = new HashMap<>();

    /** A white brush tip, its strength in the alpha. */
    static synchronized Bitmap tip(Preset p) {
        String key = p.tip + ":" + Math.round(p.hardness * 20);
        Bitmap b = TIPS.get(key);
        if (b != null) return b;
        int[] px = new int[TIP * TIP];
        float r = TIP / 2f;
        Random rnd = new Random(7);
        float[] dots = new float[90];
        for (int i = 0; i < dots.length; i += 3) {
            double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * 0.82;
            dots[i] = (float) (Math.cos(a) * d);
            dots[i + 1] = (float) (Math.sin(a) * d);
            dots[i + 2] = 0.06f + rnd.nextFloat() * 0.1f;
        }
        for (int y = 0; y < TIP; y++) {
            for (int x = 0; x < TIP; x++) {
                float dx = (x + 0.5f - r) / r, dy = (y + 0.5f - r) / r;
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                float a;
                switch (p.tip) {
                    case RIM: {
                        // Watercolour: thin in the middle, the paint gathered at the edge.
                        float edge = smooth(1f, 0.82f, d);
                        a = edge * (0.45f + 0.55f * smooth(0.55f, 0.95f, d));
                        break;
                    }
                    case BRISTLES: {
                        a = 0;
                        for (int i = 0; i < dots.length; i += 3) {
                            float ex = dx - dots[i], ey = dy - dots[i + 1];
                            float e = (float) Math.sqrt(ex * ex + ey * ey);
                            a = Math.max(a, smooth(dots[i + 2], dots[i + 2] * 0.5f, e) * (0.6f + 0.4f * ((i / 3) % 3) / 2f));
                        }
                        break;
                    }
                    case SQUARE: a = 1; break;
                    default: {
                        float h = Math.min(0.98f, p.hardness);
                        a = d >= 1 ? 0 : d <= h ? 1 : smooth(1f, h, d);
                        // A little softness at the very edge, so hard tips stay smooth.
                        if (p.hardness >= 0.9f) a = Math.min(a, smooth(1f, 0.94f, d));
                        break;
                    }
                }
                px[y * TIP + x] = (Math.round(Math.max(0, Math.min(1, a)) * 255) << 24) | 0xFFFFFF;
            }
        }
        b = Bitmap.createBitmap(px, TIP, TIP, Bitmap.Config.ARGB_8888);
        TIPS.put(key, b);
        return b;
    }

    /** 1 at a, 0 at b, smooth between. */
    private static float smooth(float a, float b, float x) {
        float t = Math.max(0, Math.min(1, (x - b) / (a - b)));
        t = 1 - t;
        return t * t * (3 - 2 * t);
    }

    /** A paper texture that stays put on the page, so grainy strokes look drawn on paper. */
    static synchronized Bitmap grain(float amount) {
        int key = Math.round(amount * 20);
        Bitmap b = GRAINS.get(key);
        if (b != null) return b;
        int n = 128;
        Random rnd = new Random(11);
        float[] v = new float[n * n];
        for (int i = 0; i < v.length; i++) v[i] = rnd.nextFloat();
        // A little blur, so it reads as tooth and not as noise.
        float[] s = new float[n * n];
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            float t = 0;
            for (int k = -1; k <= 1; k++) t += v[y * n + (x + k + n) % n] * (k == 0 ? 2 : 1) + v[((y + k + n) % n) * n + x] * (k == 0 ? 0 : 1);
            s[y * n + x] = t / 6f;
        }
        int[] px = new int[n * n];
        float g = key / 20f;
        for (int i = 0; i < px.length; i++) {
            float tooth = Math.max(0, Math.min(1, (s[i] - 0.3f) * 2.6f));
            float a = 1 - g * (1 - tooth);
            px[i] = (Math.round(Math.max(0, Math.min(1, a)) * 255) << 24) | 0xFFFFFF;
        }
        b = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
        GRAINS.put(key, b);
        return b;
    }

    // ---------------------------------------------------------------- a stroke

    private final Painting painting;
    private Preset preset;
    private int color, mode;
    private float size;
    private boolean mirrorX, mirrorY;
    private final Painting.Wet wet = new Painting.Wet();
    private Canvas wetCanvas;
    private Bitmap before;
    private final Rect dirty = new Rect();
    private final Random random = new Random();
    private float lastX, lastY, lastP, leftover;
    private boolean started, moved;
    private final Paint tipPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private Bitmap dab;
    private Canvas dabCanvas;
    private final Bitmap[] smudge = new Bitmap[4];
    private float strokeAngle;

    Brush(Painting painting) { this.painting = painting; }

    /** Starts a stroke. Size is in painting pixels. */
    void begin(Preset p, int color, float size, boolean eraser, boolean mirrorX, boolean mirrorY) {
        preset = p;
        this.color = color | 0xFF000000;
        this.size = Math.max(1, size);
        mode = eraser && p.kind == PAINT ? ERASE : p.kind;
        this.mirrorX = mirrorX;
        this.mirrorY = mirrorY;
        started = false;
        moved = false;
        leftover = 0;
        dirty.setEmpty();
        random.setSeed(System.nanoTime());
        if (mode == PAINT || mode == ERASE) {
            if (wet.bitmap == null || wet.bitmap.getWidth() != painting.width || wet.bitmap.getHeight() != painting.height) {
                wet.bitmap = painting.blank();
            } else {
                wet.bitmap.eraseColor(0);
            }
            wetCanvas = new Canvas(wet.bitmap);
            wet.alpha = p.opacity;
            wet.erase = mode == ERASE;
        } else {
            wetCanvas = null;
            // Smudging works on the layer itself; keep it as it was, to undo.
            before = painting.layer().bitmap.copy(Bitmap.Config.ARGB_8888, false);
            for (int i = 0; i < smudge.length; i++) smudge[i] = null;
        }
        tipPaint.setColorFilter(new PorterDuffColorFilter(mode == ERASE ? 0xFF000000 : this.color, PorterDuff.Mode.SRC_IN));
        int ds = (int) Math.ceil(this.size * 1.5f) + 4;
        if (p.grain > 0 && (dab == null || dab.getWidth() < ds)) {
            dab = Bitmap.createBitmap(ds, ds, Bitmap.Config.ARGB_8888);
            dabCanvas = new Canvas(dab);
        }
    }

    /** The stroke as it is painted, shown over its layer until it ends; null when it paints on the layer itself. */
    Painting.Wet wet() { return wetCanvas == null ? null : wet; }

    boolean painting() { return preset != null; }

    /** The stroke moves on to a point, at a pressure from 0 to 1. */
    void to(float x, float y, float pressure) {
        if (preset == null) return;
        pressure = Math.max(0.02f, Math.min(1, pressure));
        if (!started) {
            started = true;
            lastX = x;
            lastY = y;
            lastP = pressure;
            stamp(x, y, pressure);
            return;
        }
        float dx = x - lastX, dy = y - lastY;
        float dist = (float) Math.hypot(dx, dy);
        if (dist < 0.01f) return;
        moved = true;
        strokeAngle = (float) Math.toDegrees(Math.atan2(dy, dx));
        float t = 0;
        while (true) {
            float d = diameter(lerp(lastP, pressure, t));
            float step = preset.tip == SQUARE ? Math.max(0.5f, Math.min(1, d * preset.spacing)) : Math.max(0.5f, d * preset.spacing);
            float need = step - leftover;
            if (t * dist + need > dist) {
                leftover += dist - t * dist;
                break;
            }
            t += need / dist;
            leftover = 0;
            stamp(lastX + dx * t, lastY + dy * t, lerp(lastP, pressure, t));
        }
        lastX = x;
        lastY = y;
        lastP = pressure;
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    private float diameter(float pressure) {
        float k = 1 - preset.pressureSize * (1 - (preset.minSize + (1 - preset.minSize) * pressure));
        return Math.max(preset.tip == SQUARE ? 1 : 0.6f, size * k);
    }

    /** One dab, and its mirror images. */
    private void stamp(float x, float y, float pressure) {
        float d = diameter(pressure);
        float angle = preset.followStroke ? strokeAngle + preset.angle : preset.angle;
        if (preset.scatter > 0) {
            // A spray: small drops thrown around the stroke.
            float area = d;
            for (int i = 0; i < 4; i++) {
                float a = random.nextFloat() * 6.2832f, r = (float) Math.sqrt(random.nextFloat()) * preset.scatter * area / 2;
                float dx = x + (float) Math.cos(a) * r, dy = y + (float) Math.sin(a) * r;
                float drop = area * (0.04f + random.nextFloat() * random.nextFloat() * 0.22f);
                stampAll(dx, dy, drop, angle, pressure);
            }
            return;
        }
        stampAll(x, y, d, angle, pressure);
    }

    private void stampAll(float x, float y, float d, float angle, float pressure) {
        if (preset.tip == BRISTLES) angle += random.nextFloat() * 30 - 15;
        else if (preset.grain > 0 && preset.roundness >= 1) angle += random.nextFloat() * 360;
        float opacity = 1 - preset.pressureOpacity * (1 - pressure);
        // Flow as how much one pass covers, whatever the spacing, so pressure still shows.
        float cover = Math.max(0, Math.min(1, preset.flow * opacity));
        float per = preset.tip == SQUARE || preset.scatter > 0 ? cover : (float) (1 - Math.pow(1 - Math.min(0.999f, cover), Math.max(0.02f, preset.spacing * 1.6f)));
        float w = painting.width, h = painting.height;
        int copies = 0;
        stampOne(x, y, d, angle, per, cover, copies++);
        if (mirrorX) stampOne(w - x, y, d, 180 - angle, per, cover, copies++);
        if (mirrorY) stampOne(x, h - y, d, -angle, per, cover, copies++);
        if (mirrorX && mirrorY) stampOne(w - x, h - y, d, 180 + angle, per, cover, copies);
    }

    private void stampOne(float x, float y, float d, float angle, float alpha, float cover, int copy) {
        float r = d * 0.75f + 2;
        dirty.union((int) Math.floor(x - r), (int) Math.floor(y - r), (int) Math.ceil(x + r), (int) Math.ceil(y + r));
        if (mode == SMUDGE || mode == BLUR) {
            direct(x, y, d, angle, copy);
            return;
        }
        if (preset.tip == SQUARE) {
            Paint p = new Paint();
            p.setColor(mode == ERASE ? 0xFF000000 : color);
            p.setAlpha(Math.round(Math.max(alpha, 0.02f) * 255));
            int s = Math.max(1, Math.round(d));
            int left = (int) Math.floor(x - s / 2f + 0.5f), top = (int) Math.floor(y - s / 2f + 0.5f);
            wetCanvas.drawRect(left, top, left + s, top + s, p);
            return;
        }
        Bitmap t = tip(preset);
        matrix.reset();
        matrix.postTranslate(-TIP / 2f, -TIP / 2f);
        matrix.postScale(d / TIP, d * preset.roundness / TIP);
        matrix.postRotate(angle);
        if (preset.grain <= 0) {
            matrix.postTranslate(x, y);
            tipPaint.setAlpha(Math.round(alpha * 255));
            wetCanvas.drawBitmap(t, matrix, tipPaint);
            return;
        }
        // Grain: the dab is cut by the paper's tooth where it lands.
        int s = dab.getWidth();
        float half = s / 2f;
        dab.eraseColor(0);
        matrix.postTranslate(half, half);
        tipPaint.setAlpha(255);
        dabCanvas.drawBitmap(t, matrix, tipPaint);
        Paint g = new Paint();
        BitmapShader shader = new BitmapShader(grain(preset.grain), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        Matrix local = new Matrix();
        local.setTranslate(-(x - half), -(y - half));
        shader.setLocalMatrix(local);
        g.setShader(shader);
        g.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        dabCanvas.drawRect(0, 0, s, s, g);
        Paint put = new Paint(Paint.FILTER_BITMAP_FLAG);
        put.setAlpha(Math.round(alpha * 255));
        wetCanvas.drawBitmap(dab, x - half, y - half, put);
    }

    /** Smudge and blur paint straight onto the layer. */
    private void direct(float x, float y, float d, float angle, int copy) {
        Painting.Layer layer = painting.layer();
        int s = Math.max(2, (int) Math.ceil(d));
        int left = Math.round(x - s / 2f), top = Math.round(y - s / 2f);
        Rect src = new Rect(left, top, left + s, top + s);
        Bitmap here = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas hc = new Canvas(here);
        hc.drawBitmap(layer.bitmap, src, new Rect(0, 0, s, s), null);
        Bitmap put;
        if (mode == BLUR) {
            // Small then large again: a soft blur.
            int k = Math.max(1, s / 6);
            Bitmap small = Bitmap.createScaledBitmap(here, k, k, true);
            put = Bitmap.createScaledBitmap(small, s, s, true);
            small.recycle();
        } else {
            Bitmap carried = smudge[copy];
            if (carried == null || carried.getWidth() != s) {
                // The paint picked up where the stroke starts.
                smudge[copy] = here.copy(Bitmap.Config.ARGB_8888, true);
                here.recycle();
                return;
            }
            put = carried.copy(Bitmap.Config.ARGB_8888, true);
            // Picks up a little of what is under it for the next dab, clear places too, so the
            // paint thins out as it is dragged: carried = carried × smear + here × (1 − smear).
            Bitmap next = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            Canvas nc = new Canvas(next);
            Paint keep = new Paint();
            keep.setAlpha(Math.round(preset.smear * 255));
            nc.drawBitmap(carried, 0, 0, keep);
            Paint add = new Paint();
            add.setAlpha(Math.round((1 - preset.smear) * 255));
            add.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
            nc.drawBitmap(here, 0, 0, add);
            carried.recycle();
            smudge[copy] = next;
        }
        // Shaped by the tip.
        Canvas pc = new Canvas(put);
        Paint mask = new Paint(Paint.FILTER_BITMAP_FLAG);
        mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        matrix.reset();
        matrix.postTranslate(-TIP / 2f, -TIP / 2f);
        matrix.postScale(s / (float) TIP, s * preset.roundness / TIP);
        matrix.postRotate(angle);
        matrix.postTranslate(s / 2f, s / 2f);
        pc.drawBitmap(tip(preset), matrix, mask);
        // Mixing: what was under it gives way to what is carried.
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setAlpha(Math.round(preset.opacity * 255));
        Canvas lc = new Canvas(layer.bitmap);
        if (layer.alphaLock) p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        else if (mode == SMUDGE) {
            // Clears what it covers first, so smudging into empty space thins the paint out.
            Paint clear = new Paint(Paint.FILTER_BITMAP_FLAG);
            clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            clear.setAlpha(Math.round(preset.opacity * 255));
            Bitmap shape = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            new Canvas(shape).drawBitmap(tip(preset), matrix, new Paint(Paint.FILTER_BITMAP_FLAG));
            lc.drawBitmap(shape, left, top, clear);
            shape.recycle();
            // What was cleared plus what is carried: an even mix, with no paint lost at the edges.
            p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        }
        lc.drawBitmap(put, left, top, p);
        layer.dirty = true;
        put.recycle();
        here.recycle();
    }

    /** Ends the stroke and puts it on the layer; it can be undone. Returns the painted area. */
    Rect end() {
        if (preset == null) return null;
        Painting.Layer layer = painting.layer();
        Rect r = new Rect(dirty);
        boolean any = r.intersect(0, 0, painting.width, painting.height);
        if (wetCanvas != null) {
            if (any) {
                Painting.PixelStep step = Painting.PixelStep.before(layer, r);
                Paint p = new Paint();
                p.setAlpha(Math.round(wet.alpha * 255));
                if (mode == ERASE) p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
                else if (layer.alphaLock) p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
                new Canvas(layer.bitmap).drawBitmap(wet.bitmap, r, r, p);
                layer.dirty = true;
                painting.push(step);
            }
            wet.bitmap.eraseColor(0);
            wetCanvas = null;
        } else if (before != null) {
            if (any) painting.push(new Painting.PixelStep(layer, r, Bitmap.createBitmap(before, r.left, r.top, r.width(), r.height())));
            before.recycle();
            before = null;
        }
        preset = null;
        return any ? r : null;
    }

    void cancel() {
        if (preset == null) return;
        if (wetCanvas != null) {
            wet.bitmap.eraseColor(0);
            wetCanvas = null;
        } else if (before != null) {
            Paint p = new Paint();
            p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
            new Canvas(painting.layer().bitmap).drawBitmap(before, 0, 0, p);
            before.recycle();
            before = null;
        }
        preset = null;
    }

    // ---------------------------------------------------------------- shapes, drawn with the brush

    static final int LINE = 0, RECT = 1, ELLIPSE = 2;
    static final String[] SHAPE_NAMES = {"Line", "Rectangle", "Ellipse"};

    /** Paints a shape's outline with the brush, or fills it with the colour. */
    Rect shape(int shape, float x0, float y0, float x1, float y1, boolean filled, Preset p, int color, float size,
               boolean eraser, boolean mirrorX, boolean mirrorY) {
        Path path = path(shape, x0, y0, x1, y1);
        begin(p, color, size, eraser, mirrorX, mirrorY);
        if (filled && shape != LINE && (mode == PAINT || mode == ERASE)) {
            Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
            f.setColor(mode == ERASE ? 0xFF000000 : this.color);
            RectF b = new RectF();
            path.computeBounds(b, true);
            draw(wetCanvas, path, f);
            if (mirrorX || mirrorY) {
                Matrix m = new Matrix();
                if (mirrorX) { m.setScale(-1, 1, painting.width / 2f, 0); Path q = new Path(path); q.transform(m); draw(wetCanvas, q, f); }
                if (mirrorY) { m.setScale(1, -1, 0, painting.height / 2f); Path q = new Path(path); q.transform(m); draw(wetCanvas, q, f); }
                if (mirrorX && mirrorY) { m.setScale(-1, -1, painting.width / 2f, painting.height / 2f); Path q = new Path(path); q.transform(m); draw(wetCanvas, q, f); }
            }
            if (mirrorX || mirrorY) dirty.set(0, 0, painting.width, painting.height);
            else dirty.set((int) Math.floor(b.left) - 2, (int) Math.floor(b.top) - 2, (int) Math.ceil(b.right) + 2, (int) Math.ceil(b.bottom) + 2);
            return end();
        }
        PathMeasure pm = new PathMeasure(path, false);
        do {
            float len = pm.getLength();
            float[] pos = new float[2];
            float step = Math.max(1, size * 0.25f);
            started = false;
            leftover = 0;
            for (float d = 0; d <= len + 0.01f; d += step) {
                pm.getPosTan(Math.min(len, d), pos, null);
                to(pos[0], pos[1], 1);
            }
        } while (pm.nextContour());
        return end();
    }

    private static void draw(Canvas c, Path p, Paint f) { c.drawPath(p, f); }

    static Path path(int shape, float x0, float y0, float x1, float y1) {
        Path path = new Path();
        RectF r = new RectF(Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1), Math.max(y0, y1));
        switch (shape) {
            case RECT: path.addRect(r, Path.Direction.CW); break;
            case ELLIPSE: path.addOval(r, Path.Direction.CW); break;
            default: path.moveTo(x0, y0); path.lineTo(x1, y1); break;
        }
        return path;
    }

    // ---------------------------------------------------------------- pictures of the presets

    /** A short S-shaped stroke with the preset, thin to thick, on a light card. */
    static Bitmap preview(Preset p, int color, int w, int h) {
        Painting pic = new Painting(w, h);
        pic.background = 0xFFF6EEDD;
        pic.addLayer("Under");
        Painting.Layer under = pic.layer();
        if (p.kind != PAINT) {
            // Something to erase, smudge or blur.
            Canvas c = new Canvas(under.bitmap);
            Paint band = new Paint(Paint.ANTI_ALIAS_FLAG);
            band.setColor(0xFF4F86B8);
            c.drawRect(0, h * 0.3f, w * 0.5f, h * 0.7f, band);
            band.setColor(0xFFD0603F);
            c.drawRect(w * 0.5f, h * 0.3f, w, h * 0.7f, band);
        }
        Brush b = new Brush(pic);
        float size = Math.max(1.5f, Math.min(h * 0.45f, p.size * h / 70f));
        if (p.tip == SQUARE) size = Math.max(2, Math.round(h / 14f * (p.size > 1 ? 2 : 1)));
        b.begin(p, color, size, false, false, false);
        int n = 60;
        for (int i = 0; i <= n; i++) {
            float t = i / (float) n;
            float x = w * (0.08f + 0.84f * t);
            float y = h * (0.5f + 0.26f * (float) Math.sin(t * Math.PI * 2));
            b.to(x, y, 0.15f + 0.85f * (float) Math.sin(t * Math.PI));
        }
        b.end();
        return pic.flatten(w);
    }
}
