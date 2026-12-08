package app.voyager;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.ArrayList;

/**
 * Everything done to a photo in the editor, as plain values: turn, flip, crop, colour and the
 * text and shapes on top. Nothing is applied to the pixels until render(), so any step can be
 * undone and the same edit can be drawn small on screen or full size for saving.
 */
final class PhotoEdit {
    static final String[] FILTERS = {"Original", "Vivid", "Mono", "Noir", "Sepia", "Warm", "Cool", "Fade", "Vintage"};
    static final String[] ADJUSTMENTS = {"Brightness", "Contrast", "Saturation", "Warmth"};
    static final int BRIGHTNESS = 0, CONTRAST = 1, SATURATION = 2, WARMTH = 3;
    static final int TEXT = 0, RECT = 1, OVAL = 2, LINE = 3, ARROW = 4;
    static final int[] COLORS = {0xFFFFFFFF, 0xFF111111, 0xFFE5342B, 0xFFFF8A00, 0xFFFFD23F, 0xFF2BB673,
            0xFF2D9CDB, 0xFF3D5AFE, 0xFF9B51E0, 0xFFFF5FA2};

    /** Quarter turns clockwise. */
    int rotation;
    boolean flipH, flipV;
    /** Left, top, right, bottom, as fractions of the turned and flipped photo. */
    float[] crop = {0, 0, 1, 1};
    /** Brightness, contrast, saturation and warmth, each from -1 to 1. */
    float[] adjust = new float[4];
    int filter;
    ArrayList<Layer> layers = new ArrayList<>();

    /** Text or a shape. Positions are fractions of the finished picture; sizes are fractions of its shorter side. */
    static final class Layer {
        int kind;
        float x = 0.5f, y = 0.5f;
        /** Text: the height of a line. Shapes: the width (a line's length). */
        float size = 0.12f;
        /** Shapes: height ÷ width. */
        float aspect = 1;
        /** Degrees clockwise. */
        float angle;
        String text = "";
        int font;
        boolean bold, italic, filled;
        int color = 0xFFFFFFFF;

        Layer(int kind) { this.kind = kind; }

        Layer copy() {
            Layer l = new Layer(kind);
            l.x = x; l.y = y; l.size = size; l.aspect = aspect; l.angle = angle;
            l.text = text; l.font = font; l.bold = bold; l.italic = italic; l.filled = filled; l.color = color;
            return l;
        }

        boolean same(Layer o) {
            return o.kind == kind && o.x == x && o.y == y && o.size == size && o.aspect == aspect && o.angle == angle
                    && o.text.equals(text) && o.font == font && o.bold == bold && o.italic == italic && o.filled == filled && o.color == color;
        }
    }

    PhotoEdit copy() {
        PhotoEdit e = new PhotoEdit();
        e.rotation = rotation;
        e.flipH = flipH;
        e.flipV = flipV;
        e.crop = crop.clone();
        e.adjust = adjust.clone();
        e.filter = filter;
        for (Layer l : layers) e.layers.add(l.copy());
        return e;
    }

    boolean same(PhotoEdit o) {
        if (o.rotation != rotation || o.flipH != flipH || o.flipV != flipV || o.filter != filter) return false;
        if (!java.util.Arrays.equals(o.crop, crop) || !java.util.Arrays.equals(o.adjust, adjust)) return false;
        if (o.layers.size() != layers.size()) return false;
        for (int i = 0; i < layers.size(); i++) if (!layers.get(i).same(o.layers.get(i))) return false;
        return true;
    }

    // ---------------------------------------------------------------- turning and flipping

    /** A quarter turn clockwise; the crop and everything on top turn with the photo. */
    void turn() {
        rotation = (rotation + 1) % 4;
        float[] c = crop;
        crop = new float[] {1 - c[3], c[0], 1 - c[1], c[2]};
        for (Layer l : layers) {
            float x = l.x;
            l.x = 1 - l.y;
            l.y = x;
            l.angle = (l.angle + 90) % 360;
        }
    }

    /** Mirrors left to right (or top to bottom); text on top moves but stays readable. */
    void flip(boolean horizontal) {
        // A flip of the turned photo is a flip of the original across the other axis when turned sideways.
        if (horizontal == (rotation % 2 == 0)) flipH = !flipH;
        else flipV = !flipV;
        float[] c = crop;
        crop = horizontal ? new float[] {1 - c[2], c[1], 1 - c[0], c[3]} : new float[] {c[0], 1 - c[3], c[2], 1 - c[1]};
        for (Layer l : layers) {
            if (horizontal) l.x = 1 - l.x;
            else l.y = 1 - l.y;
            l.angle = -l.angle;
        }
    }

    // ---------------------------------------------------------------- sizes

    /** The finished picture's size for a photo of srcW × srcH, before any scaling. */
    int[] cropSize(int srcW, int srcH) {
        boolean side = rotation % 2 == 1;
        float rw = side ? srcH : srcW, rh = side ? srcW : srcH;
        return new int[] {Math.max(1, Math.round((crop[2] - crop[0]) * rw)), Math.max(1, Math.round((crop[3] - crop[1]) * rh))};
    }

    /** Maps the original photo onto the turned and flipped one. */
    Matrix geometry(int srcW, int srcH) {
        Matrix m = new Matrix();
        m.setRotate(90 * rotation);
        RectF r = new RectF(0, 0, srcW, srcH);
        m.mapRect(r);
        m.postTranslate(-r.left, -r.top);
        // Flips are of the original, so they come before the turn.
        Matrix f = new Matrix();
        f.setScale(flipH ? -1 : 1, flipV ? -1 : 1, srcW / 2f, srcH / 2f);
        m.preConcat(f);
        return m;
    }

    // ---------------------------------------------------------------- colour

    ColorMatrix colors() {
        ColorMatrix m = filterMatrix(filter);
        float b = adjust[BRIGHTNESS] * 70, c = 1 + adjust[CONTRAST] * (adjust[CONTRAST] > 0 ? 0.8f : 0.6f);
        float s = 1 + adjust[SATURATION], w = adjust[WARMTH] * 28;
        ColorMatrix sat = new ColorMatrix();
        sat.setSaturation(Math.max(0, s));
        m.postConcat(sat);
        float t = 128 * (1 - c) + b;
        m.postConcat(new ColorMatrix(new float[] {
                c, 0, 0, 0, t + w,
                0, c, 0, 0, t + w * 0.25f,
                0, 0, c, 0, t - w,
                0, 0, 0, 1, 0}));
        return m;
    }

    static ColorMatrix filterMatrix(int filter) {
        ColorMatrix m = new ColorMatrix();
        switch (filter) {
            case 1: { // Vivid
                m.setSaturation(1.45f);
                m.postConcat(contrast(1.12f, 0));
                break;
            }
            case 2: m.setSaturation(0); break;
            case 3: { // Noir
                m.setSaturation(0);
                m.postConcat(contrast(1.55f, -8));
                break;
            }
            case 4: m.set(new float[] { // Sepia
                    0.393f, 0.769f, 0.189f, 0, 0,
                    0.349f, 0.686f, 0.168f, 0, 0,
                    0.272f, 0.534f, 0.131f, 0, 0,
                    0, 0, 0, 1, 0});
                break;
            case 5: m.set(new float[] {1.08f, 0, 0, 0, 12, 0, 1.02f, 0, 0, 4, 0, 0, 0.88f, 0, -6, 0, 0, 0, 1, 0}); break;
            case 6: m.set(new float[] {0.9f, 0, 0, 0, -4, 0, 1.0f, 0, 0, 2, 0, 0, 1.1f, 0, 14, 0, 0, 0, 1, 0}); break;
            case 7: { // Fade
                m.setSaturation(0.75f);
                m.postConcat(contrast(0.8f, 22));
                break;
            }
            case 8: { // Vintage: half sepia, faded
                ColorMatrix sepia = filterMatrix(4);
                float[] a = sepia.getArray();
                float[] id = {1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0};
                float[] mix = new float[20];
                for (int i = 0; i < 20; i++) mix[i] = (a[i] + id[i]) / 2;
                m.set(mix);
                m.postConcat(contrast(0.85f, 18));
                break;
            }
            default: break;
        }
        return m;
    }

    private static ColorMatrix contrast(float c, float lift) {
        float t = 128 * (1 - c) + lift;
        return new ColorMatrix(new float[] {c, 0, 0, 0, t, 0, c, 0, 0, t, 0, 0, c, 0, t, 0, 0, 0, 1, 0});
    }

    // ---------------------------------------------------------------- drawing

    /** Gives the editor's fonts; null draws text in the system's sans-serif. */
    interface Faces { Typeface face(int font, boolean bold, boolean italic); }

    /**
     * The finished picture at most `longest` pixels on its long side (0 for the photo's own
     * size), with everything on top unless `withLayers` is false. Transparent where the photo is.
     */
    Bitmap render(Bitmap src, int longest, Faces faces, boolean withLayers) {
        int sw = src.getWidth(), sh = src.getHeight();
        boolean side = rotation % 2 == 1;
        float rw = side ? sh : sw, rh = side ? sw : sh;
        float cl = crop[0] * rw, ct = crop[1] * rh, cw = Math.max(1, (crop[2] - crop[0]) * rw), ch = Math.max(1, (crop[3] - crop[1]) * rh);
        float s = longest <= 0 ? 1 : longest / Math.max(cw, ch);
        int ow = Math.max(1, Math.round(cw * s)), oh = Math.max(1, Math.round(ch * s));
        Bitmap out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Matrix m = geometry(sw, sh);
        m.postTranslate(-cl, -ct);
        m.postScale(s, s);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        p.setColorFilter(new ColorMatrixColorFilter(colors()));
        c.drawBitmap(src, m, p);
        if (withLayers) for (Layer l : layers) drawLayer(c, l, ow, oh, faces);
        return out;
    }

    static Paint textPaint(Layer l, float unit, Faces faces) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setColor(l.color);
        p.setTextAlign(Paint.Align.CENTER);
        Typeface t = faces == null ? null : faces.face(l.font, l.bold, l.italic);
        if (t == null) t = Typeface.create(Typeface.SANS_SERIF, (l.bold ? Typeface.BOLD : 0) | (l.italic ? Typeface.ITALIC : 0));
        p.setTypeface(t);
        // The line height is `size`; the font size that gives it.
        p.setTextSize(100);
        float spacing = p.getFontSpacing();
        p.setTextSize(Math.max(1, l.size * unit * 100 / spacing));
        return p;
    }

    static float stroke(float unit) { return Math.max(1.5f, unit * 0.012f); }

    /** The layer's box, unturned, centred on its position: width and height in pixels. */
    static float[] box(Layer l, float w, float h, Faces faces) {
        float unit = Math.min(w, h);
        if (l.kind == TEXT) {
            Paint p = textPaint(l, unit, faces);
            String[] lines = l.text.split("\n", -1);
            float widest = 0;
            for (String line : lines) widest = Math.max(widest, p.measureText(line));
            return new float[] {Math.max(widest, unit * 0.05f), lines.length * p.getFontSpacing()};
        }
        float bw = l.size * unit;
        if (l.kind == LINE || l.kind == ARROW) return new float[] {bw, stroke(unit) * (l.kind == ARROW ? 5 : 1)};
        return new float[] {bw, bw * l.aspect};
    }

    /** Draws one layer on a picture w × h pixels. */
    static void drawLayer(Canvas c, Layer l, float w, float h, Faces faces) {
        float unit = Math.min(w, h);
        c.save();
        c.translate(l.x * w, l.y * h);
        c.rotate(l.angle);
        if (l.kind == TEXT) {
            Paint p = textPaint(l, unit, faces);
            String[] lines = l.text.split("\n", -1);
            float spacing = p.getFontSpacing(), top = -lines.length * spacing / 2;
            Paint.FontMetrics fm = p.getFontMetrics();
            // A soft shadow keeps text readable on any photo.
            p.setShadowLayer(Math.max(1, spacing * 0.06f), 0, spacing * 0.02f, brightness(l.color) > 0.5f ? 0x66000000 : 0x33FFFFFF);
            for (int i = 0; i < lines.length; i++) c.drawText(lines[i], 0, top + i * spacing - fm.ascent + (spacing - (fm.descent - fm.ascent)) / 2, p);
        } else {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(l.color);
            p.setStrokeWidth(stroke(unit));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStyle(l.filled && (l.kind == RECT || l.kind == OVAL) ? Paint.Style.FILL : Paint.Style.STROKE);
            float bw = l.size * unit, bh = bw * l.aspect;
            RectF r = new RectF(-bw / 2, -bh / 2, bw / 2, bh / 2);
            switch (l.kind) {
                case RECT: c.drawRoundRect(r, stroke(unit), stroke(unit), p); break;
                case OVAL: c.drawOval(r, p); break;
                case LINE: c.drawLine(-bw / 2, 0, bw / 2, 0, p); break;
                case ARROW: {
                    float head = stroke(unit) * 4;
                    c.drawLine(-bw / 2, 0, bw / 2 - head * 0.6f, 0, p);
                    Path tip = new Path();
                    tip.moveTo(bw / 2, 0);
                    tip.lineTo(bw / 2 - head * 1.5f, -head);
                    tip.lineTo(bw / 2 - head * 1.5f, head);
                    tip.close();
                    p.setStyle(Paint.Style.FILL);
                    c.drawPath(tip, p);
                    break;
                }
                default: break;
            }
        }
        c.restore();
    }

    static float brightness(int color) {
        return (0.299f * ((color >> 16) & 255) + 0.587f * ((color >> 8) & 255) + 0.114f * (color & 255)) / 255f;
    }

    /** The topmost layer under a point (pixels on a w × h picture), or null. */
    Layer hit(float px, float py, float w, float h, float slop, Faces faces) {
        for (int i = layers.size() - 1; i >= 0; i--) {
            Layer l = layers.get(i);
            float[] local = toLocal(l, px, py, w, h);
            float[] b = box(l, w, h, faces);
            if (Math.abs(local[0]) <= b[0] / 2 + slop && Math.abs(local[1]) <= b[1] / 2 + slop) return l;
        }
        return null;
    }

    /** A point in the layer's own unturned frame, centred on it. */
    static float[] toLocal(Layer l, float px, float py, float w, float h) {
        double a = Math.toRadians(-l.angle);
        float dx = px - l.x * w, dy = py - l.y * h;
        return new float[] {(float) (dx * Math.cos(a) - dy * Math.sin(a)), (float) (dx * Math.sin(a) + dy * Math.cos(a))};
    }

    /** A point in the layer's frame back on the picture. */
    static float[] fromLocal(Layer l, float lx, float ly, float w, float h) {
        double a = Math.toRadians(l.angle);
        return new float[] {(float) (l.x * w + lx * Math.cos(a) - ly * Math.sin(a)), (float) (l.y * h + lx * Math.sin(a) + ly * Math.cos(a))};
    }

    /** Draws a finished picture on white, for formats without transparency. */
    static Bitmap onWhite(Bitmap b) {
        Bitmap out = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(0xFFFFFFFF);
        c.drawBitmap(b, 0, 0, null);
        return out;
    }
}
