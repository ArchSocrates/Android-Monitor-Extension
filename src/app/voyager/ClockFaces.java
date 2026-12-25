package app.voyager;

import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.util.LruCache;

import java.time.LocalTime;

/**
 * Faces for the analog clock: classic ones, pixel and dithered ones, neon, and animals whose
 * nose is where the hands turn. Voyager's own drawings, made with paths here.
 */
final class ClockFaces {
    private ClockFaces() { }

    static final String[] NAMES = {"Ticks", "Numbers", "Dots", "Minimal", "Roman", "Bold", "Dithered", "Pixel", "Neon", "Retro",
            "Cat", "Bear", "Bunny", "Frog", "Panda", "Fox", "Owl", "Chick"};
    static final int MINIMAL = 3, ROMAN = 4, BOLD = 5, DITHERED = 6, PIXEL = 7, NEON = 8, RETRO = 9,
            CAT = 10, BEAR = 11, BUNNY = 12, FROG = 13, PANDA = 14, FOX = 15, OWL = 16, CHICK = 17;

    /** Colours each face looks best in: the face, the hands and marks, and the centre (or nose). */
    static final int[][] COLOURS = {
            {0xFFFFFBF4, 0xFF22170F, 0xFFD9573B}, {0xFFFFFBF4, 0xFF22170F, 0xFFD9573B}, {0xFF22303F, 0xFFFFFFFF, 0xFFE3A857},
            {0xFFF4F1EC, 0xFF1A1A1A, 0xFFD9573B}, {0xFFF6EEDC, 0xFF2B2118, 0xFF8A2A1E}, {0xFF1A1A1A, 0xFFFFFFFF, 0xFFFFC23D},
            {0xFF2D2D6E, 0xFFFFFFFF, 0xFFFF7AA8}, {0xFF1E2A1E, 0xFF8BF08B, 0xFFE8F86B}, {0xFF0B0B18, 0xFF39E8FF, 0xFFFF3DB8},
            {0xFFF2E6CC, 0xFF3A2A1E, 0xFFD9573B},
            {0xFFF2A65A, 0xFF3A2414, 0xFFE86A8A}, {0xFFA9754F, 0xFF2B1A10, 0xFF2B1A10}, {0xFFFFF4F0, 0xFF4A3038, 0xFFF49AB4},
            {0xFF7CC66B, 0xFF1F3A1A, 0xFFE8585A}, {0xFFFFFFFF, 0xFF1A1A1A, 0xFF1A1A1A}, {0xFFE8763A, 0xFF2A1408, 0xFF2A1408},
            {0xFF9A7B5A, 0xFF2A1D10, 0xFFF2B33D}, {0xFFFFD84A, 0xFF3A2A08, 0xFFF28A2A}};

    static boolean animal(int face) { return face >= CAT; }

    private static int op(int c, Element e) { return WidgetDesign.withOpacity(c, e.opacity); }

    private static final class Element {
        final WidgetDesign.Element w;
        final int opacity;
        Element(WidgetDesign.Element w) { this.w = w; this.opacity = w.opacity; }
    }

    /** Draws the clock, face and hands, in the box, at a time. */
    static void draw(Canvas cv, WidgetDesign.Element we, RectF b, LocalTime t) {
        Element e = new Element(we);
        int face = Math.max(0, Math.min(NAMES.length - 1, we.format));
        float r = Math.min(b.width(), b.height()) / 2, cx = b.centerX(), cy = b.centerY();
        if (face == PIXEL) {
            pixel(cv, e, cx, cy, r, t);
            return;
        }
        // Where the hands turn, and the face's own size: animals leave room for their ears.
        float fx = cx, fy = cy, rf = r * 0.97f;
        if (animal(face)) {
            rf = face == BUNNY ? r * 0.64f : r * 0.8f;
            fy = face == BUNNY ? cy + r * 0.34f : cy + r * 0.18f;
        }
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (animal(face)) behind(cv, e, face, fx, fy, rf);
        if ((we.fill >>> 24) > 0) {
            RectF disc = new RectF(fx - rf, fy - rf, fx + rf, fy + rf);
            if (face == DITHERED) {
                dither(cv, e, disc);
            } else {
                p.setColor(op(we.fill, e));
                p.setShader(WidgetDesign.gradient(we, disc, we.fill));
                if (face != NEON && face != MINIMAL) p.setShadowLayer(rf * 0.06f, 0, rf * 0.025f, 0x40000000);
                cv.drawCircle(fx, fy, rf, p);
                p.setShader(null);
                p.clearShadowLayer();
            }
        }
        if (animal(face)) features(cv, e, face, fx, fy, rf);
        else marks(cv, e, face, fx, fy, rf);
        hands(cv, e, face, fx, fy, rf, t);
    }

    // ---------------------------------------------------------------- marks round the edge

    private static void marks(Canvas cv, Element e, int face, float cx, float cy, float r) {
        WidgetDesign.Element w = e.w;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(op(w.color, e));
        p.setStrokeCap(Paint.Cap.ROUND);
        if (face == NEON) {
            p.setMaskFilter(new BlurMaskFilter(Math.max(1, r * 0.05f), BlurMaskFilter.Blur.SOLID));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(r * 0.03f);
            cv.drawCircle(cx, cy, r * 0.9f, p);
            p.setStyle(Paint.Style.FILL);
        }
        if (face == ROMAN || face == RETRO) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(r * (face == ROMAN ? 0.018f : 0.03f));
            if (face == RETRO) p.setColor(op(w.stroke, e));
            cv.drawCircle(cx, cy, r * 0.93f, p);
            p.setColor(op(w.color, e));
            p.setStyle(Paint.Style.FILL);
        }
        for (int i = 0; i < 60; i++) {
            double a = i * Math.PI / 30;
            float sin = (float) Math.sin(a), cos = (float) Math.cos(a);
            boolean hour = i % 5 == 0, quarter = i % 15 == 0;
            switch (face) {
                case 0:
                case NEON:
                case RETRO:
                    if (!hour && (r < 40 || face == NEON)) break;
                    p.setStrokeWidth(hour ? r * 0.035f : r * 0.012f);
                    float in = hour ? 0.78f : 0.86f;
                    if (face == RETRO && !hour) in = 0.84f;
                    cv.drawLine(cx + sin * r * in, cy - cos * r * in, cx + sin * r * 0.9f, cy - cos * r * 0.9f, p);
                    break;
                case 2:
                    if (hour) cv.drawCircle(cx + sin * r * 0.84f, cy - cos * r * 0.84f, r * (quarter ? 0.05f : 0.03f), p);
                    break;
                case MINIMAL:
                    if (!quarter) break;
                    p.setStrokeWidth(r * 0.03f);
                    cv.drawLine(cx + sin * r * 0.74f, cy - cos * r * 0.74f, cx + sin * r * 0.88f, cy - cos * r * 0.88f, p);
                    break;
                case ROMAN:
                    if (!hour) {
                        p.setStrokeWidth(r * 0.008f);
                        cv.drawLine(cx + sin * r * 0.86f, cy - cos * r * 0.86f, cx + sin * r * 0.9f, cy - cos * r * 0.9f, p);
                    }
                    break;
                case DITHERED:
                    if (hour) {
                        float s = r * (quarter ? 0.07f : 0.045f);
                        float x = cx + sin * r * 0.8f, y = cy - cos * r * 0.8f;
                        cv.drawRect(x - s / 2, y - s / 2, x + s / 2, y + s / 2, p);
                    }
                    break;
                default:
                    break;
            }
        }
        String[] numbers = null;
        float at = 0.74f, size = 0.22f;
        Typeface font = Typeface.create(WidgetDesign.FAMILIES[Math.max(0, Math.min(WidgetDesign.FAMILIES.length - 1, w.font))], Typeface.BOLD);
        if (face == 1) numbers = new String[] {"12", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11"};
        if (face == ROMAN) {
            numbers = new String[] {"XII", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI"};
            font = Typeface.create("serif", Typeface.NORMAL);
            size = 0.15f;
            at = 0.72f;
        }
        if (face == BOLD) {
            numbers = new String[] {"12", "", "", "3", "", "", "6", "", "", "9", "", ""};
            font = Typeface.create("sans-serif-black", Typeface.BOLD);
            size = 0.36f;
            at = 0.68f;
        }
        if (face == RETRO) {
            numbers = new String[] {"12", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11"};
            font = Typeface.create("sans-serif-condensed", Typeface.BOLD);
            size = 0.17f;
            at = 0.65f;
        }
        if (numbers != null) {
            TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            tp.setTypeface(font);
            tp.setTextSize(r * size);
            tp.setColor(op(w.color, e));
            for (int i = 0; i < 12; i++) {
                if (numbers[i].isEmpty()) continue;
                double a = i * Math.PI / 6;
                WidgetDesign.centredText(cv, numbers[i], cx + (float) Math.sin(a) * r * at, cy - (float) Math.cos(a) * r * at, tp);
            }
        }
        if (face == BOLD) {
            p.setStrokeWidth(r * 0.05f);
            for (int i = 0; i < 12; i++) {
                if (i % 3 == 0) continue;
                double a = i * Math.PI / 6;
                cv.drawCircle(cx + (float) Math.sin(a) * r * 0.74f, cy - (float) Math.cos(a) * r * 0.74f, r * 0.035f, p);
            }
        }
    }

    // ---------------------------------------------------------------- hands

    private static void hands(Canvas cv, Element e, int face, float cx, float cy, float r, LocalTime t) {
        WidgetDesign.Element w = e.w;
        float hourA = (t.getHour() % 12 + t.getMinute() / 60f) * 30, minA = (t.getMinute() + t.getSecond() / 60f) * 6;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(op(w.color, e));
        float hw = 0.075f, mw = 0.05f, hl = 0.5f, ml = 0.76f;
        if (face == MINIMAL || face == ROMAN) { hw = 0.04f; mw = 0.025f; }
        if (face == BOLD) { hw = 0.11f; mw = 0.075f; hl = 0.46f; ml = 0.7f; }
        if (face == DITHERED) { hw = 0.08f; mw = 0.06f; p.setStrokeCap(Paint.Cap.SQUARE); }
        if (animal(face)) { hw = 0.065f; mw = 0.045f; hl = 0.4f; ml = 0.64f; }
        if (face == NEON) p.setMaskFilter(new BlurMaskFilter(Math.max(1, r * 0.05f), BlurMaskFilter.Blur.SOLID));
        if (face == RETRO) {
            leaf(cv, p, cx, cy, r, hourA, 0.5f, 0.07f);
            leaf(cv, p, cx, cy, r, minA, 0.76f, 0.05f);
        } else {
            if (face == NEON) p.setColor(op(w.stroke, e));
            hand(cv, p, cx, cy, r, hourA, hl, hw, animal(face));
            if (face == NEON) p.setColor(op(w.color, e));
            hand(cv, p, cx, cy, r, minA, ml, mw, animal(face));
        }
        p.setMaskFilter(null);
        p.setColor(op(w.stroke, e));
        if (animal(face)) {
            nose(cv, p, face, cx, cy, r);
        } else if (face != MINIMAL) {
            cv.drawCircle(cx, cy, r * (face == BOLD ? 0.08f : 0.06f), p);
        }
    }

    private static void hand(Canvas cv, Paint p, float cx, float cy, float r, float angle, float length, float width, boolean paw) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r * width);
        cv.save();
        cv.rotate(angle, cx, cy);
        cv.drawLine(cx, cy + r * 0.1f, cx, cy - r * length, p);
        if (paw) {
            p.setStyle(Paint.Style.FILL);
            cv.drawCircle(cx, cy - r * length, r * width * 1.1f, p);
        }
        cv.restore();
        p.setStyle(Paint.Style.FILL);
    }

    /** A hand that widens and narrows again, as on old clocks. */
    private static void leaf(Canvas cv, Paint p, float cx, float cy, float r, float angle, float length, float width) {
        Path h = new Path();
        h.moveTo(cx, cy + r * 0.12f);
        h.quadTo(cx + r * width, cy - r * length * 0.35f, cx, cy - r * length);
        h.quadTo(cx - r * width, cy - r * length * 0.35f, cx, cy + r * 0.12f);
        h.close();
        cv.save();
        cv.rotate(angle, cx, cy);
        p.setStyle(Paint.Style.FILL);
        cv.drawPath(h, p);
        cv.restore();
    }

    // ---------------------------------------------------------------- dithered and pixel faces

    private static final LruCache<String, Bitmap> pixels = new LruCache<String, Bitmap>(4 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    private static final int[][] BAYER = {{0, 8, 2, 10}, {12, 4, 14, 6}, {3, 11, 1, 9}, {15, 7, 13, 5}};

    /** The face shaded from its colour to the second one in coarse ordered dots, like an old screen. */
    private static void dither(Canvas cv, Element e, RectF disc) {
        WidgetDesign.Element w = e.w;
        int n = Math.max(24, Math.min(72, Math.round(disc.width() / 5)));
        int from = w.fill, to = (w.color2 >>> 24) > 0 ? w.color2 : WidgetDesign.darker(w.fill, 0.45f);
        String key = n + "|" + from + "|" + to;
        Bitmap b = pixels.get(key);
        if (b == null) {
            b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
            float c = (n - 1) / 2f;
            for (int y = 0; y < n; y++) {
                for (int x = 0; x < n; x++) {
                    float dx = x - c, dy = y - c;
                    if (dx * dx + dy * dy > c * c) continue;
                    // From light at the top left to dark at the bottom right.
                    float shade = Math.max(0, Math.min(1, (x + y) / (2f * n) + 0.15f * (float) Math.hypot(dx, dy) / c));
                    b.setPixel(x, y, shade * 16 > BAYER[y % 4][x % 4] + 0.5f ? to : from);
                }
            }
            pixels.put(key, b);
        }
        Paint p = new Paint();
        p.setFilterBitmap(false);
        p.setAlpha(Math.round(255 * e.opacity / 100f));
        cv.drawBitmap(b, null, disc, p);
    }

    /** A clock on a coarse grid of squares, hands and all, like a handheld game's screen. */
    private static void pixel(Canvas cv, Element e, float cx, float cy, float r, LocalTime t) {
        WidgetDesign.Element w = e.w;
        int n = 25;
        Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        float c = (n - 1) / 2f;
        int face = w.fill, ink = w.color, hot = w.stroke;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                float d = (float) Math.hypot(x - c, y - c);
                if (d <= c + 0.3f && (face >>> 24) > 0) b.setPixel(x, y, face);
                if (d > c - 0.8f && d <= c + 0.3f) b.setPixel(x, y, ink);
            }
        }
        for (int i = 0; i < 12; i++) {
            double a = i * Math.PI / 6;
            int x = Math.round(c + (float) Math.sin(a) * (c - 2.5f)), y = Math.round(c - (float) Math.cos(a) * (c - 2.5f));
            set(b, x, y, i % 3 == 0 ? hot : ink);
        }
        float hourA = (float) Math.toRadians((t.getHour() % 12 + t.getMinute() / 60f) * 30), minA = (float) Math.toRadians(t.getMinute() * 6);
        line(b, c, c, c + (float) Math.sin(hourA) * c * 0.5f, c - (float) Math.cos(hourA) * c * 0.5f, ink, true);
        line(b, c, c, c + (float) Math.sin(minA) * c * 0.78f, c - (float) Math.cos(minA) * c * 0.78f, ink, false);
        set(b, Math.round(c), Math.round(c), hot);
        Paint p = new Paint();
        p.setFilterBitmap(false);
        p.setAlpha(Math.round(255 * e.opacity / 100f));
        cv.drawBitmap(b, null, new RectF(cx - r, cy - r, cx + r, cy + r), p);
    }

    private static void set(Bitmap b, int x, int y, int c) {
        if (x >= 0 && y >= 0 && x < b.getWidth() && y < b.getHeight()) b.setPixel(x, y, c);
    }

    private static void line(Bitmap b, float x0, float y0, float x1, float y1, int c, boolean thick) {
        int steps = Math.max(1, Math.round(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)) * 2));
        for (int i = 0; i <= steps; i++) {
            float f = i / (float) steps;
            int x = Math.round(x0 + (x1 - x0) * f), y = Math.round(y0 + (y1 - y0) * f);
            set(b, x, y, c);
            if (thick) {
                set(b, x + 1, y, c);
                set(b, x, y + 1, c);
            }
        }
    }

    // ---------------------------------------------------------------- animals

    /** Ears and anything else that sits behind the face. */
    private static void behind(Canvas cv, Element e, int face, float cx, float cy, float r) {
        WidgetDesign.Element w = e.w;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int fur = op(w.fill, e), inner = op(w.stroke, e), dark = op(w.color, e);
        p.setColor(fur);
        switch (face) {
            case CAT:
            case FOX: {
                float tall = face == FOX ? 1.55f : 1.38f;
                for (int s = -1; s <= 1; s += 2) {
                    Path ear = new Path();
                    ear.moveTo(cx + s * r * 0.92f, cy - r * 0.28f);
                    ear.lineTo(cx + s * r * 0.72f, cy - r * tall);
                    ear.lineTo(cx + s * r * 0.18f, cy - r * 0.86f);
                    ear.close();
                    p.setColor(fur);
                    p.setPathEffect(new android.graphics.CornerPathEffect(r * 0.12f));
                    cv.drawPath(ear, p);
                    Path in = new Path();
                    in.moveTo(cx + s * r * 0.8f, cy - r * 0.5f);
                    in.lineTo(cx + s * r * 0.7f, cy - r * (tall - 0.2f));
                    in.lineTo(cx + s * r * 0.36f, cy - r * 0.86f);
                    in.close();
                    p.setColor(face == FOX ? dark : WidgetDesign.withOpacity(0xFFF49AB4, w.opacity));
                    cv.drawPath(in, p);
                    p.setPathEffect(null);
                }
                break;
            }
            case BEAR:
            case PANDA:
                for (int s = -1; s <= 1; s += 2) {
                    p.setColor(face == PANDA ? dark : fur);
                    cv.drawCircle(cx + s * r * 0.72f, cy - r * 0.76f, r * 0.32f, p);
                    if (face == BEAR) {
                        p.setColor(op(WidgetDesign.darker(w.fill, 0.75f), e));
                        cv.drawCircle(cx + s * r * 0.72f, cy - r * 0.76f, r * 0.18f, p);
                    }
                }
                break;
            case BUNNY:
                for (int s = -1; s <= 1; s += 2) {
                    cv.save();
                    cv.rotate(s * 10, cx + s * r * 0.34f, cy - r * 0.8f);
                    p.setColor(fur);
                    cv.drawRoundRect(cx + s * r * 0.34f - r * 0.22f, cy - r * 2.05f, cx + s * r * 0.34f + r * 0.22f, cy - r * 0.5f, r * 0.22f, r * 0.22f, p);
                    p.setColor(inner);
                    cv.drawRoundRect(cx + s * r * 0.34f - r * 0.11f, cy - r * 1.9f, cx + s * r * 0.34f + r * 0.11f, cy - r * 0.7f, r * 0.11f, r * 0.11f, p);
                    cv.restore();
                }
                break;
            case FROG:
                for (int s = -1; s <= 1; s += 2) cv.drawCircle(cx + s * r * 0.5f, cy - r * 0.8f, r * 0.33f, p);
                break;
            case OWL:
                for (int s = -1; s <= 1; s += 2) {
                    Path tuft = new Path();
                    tuft.moveTo(cx + s * r * 0.86f, cy - r * 0.4f);
                    tuft.lineTo(cx + s * r * 0.9f, cy - r * 1.2f);
                    tuft.lineTo(cx + s * r * 0.4f, cy - r * 0.82f);
                    tuft.close();
                    cv.drawPath(tuft, p);
                }
                break;
            case CHICK: {
                p.setColor(fur);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(r * 0.07f);
                p.setStrokeCap(Paint.Cap.ROUND);
                for (int k = -1; k <= 1; k++) {
                    Path tuft = new Path();
                    tuft.moveTo(cx + k * r * 0.08f, cy - r * 0.95f);
                    tuft.quadTo(cx + k * r * 0.3f, cy - r * 1.2f, cx + k * r * 0.16f, cy - r * 1.32f);
                    cv.drawPath(tuft, p);
                }
                p.setStyle(Paint.Style.FILL);
                break;
            }
            default:
                break;
        }
    }

    /** Eyes, cheeks, patches and whiskers, on the face. */
    private static void features(Canvas cv, Element e, int face, float cx, float cy, float r) {
        WidgetDesign.Element w = e.w;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int dark = op(w.color, e), white = WidgetDesign.withOpacity(0xFFFFFFFF, w.opacity), pink = WidgetDesign.withOpacity(0x80F47A9A, w.opacity);
        // Dots for the hours, inside the rim.
        p.setColor(WidgetDesign.withOpacity((w.color & 0xFFFFFF) | 0x8C000000, w.opacity));
        for (int i = 0; i < 12; i++) {
            double a = i * Math.PI / 6;
            cv.drawCircle(cx + (float) Math.sin(a) * r * 0.85f, cy - (float) Math.cos(a) * r * 0.85f, r * (i % 3 == 0 ? 0.045f : 0.028f), p);
        }
        switch (face) {
            case FOX:
                p.setColor(white);
                for (int s = -1; s <= 1; s += 2) cv.drawOval(cx + s * r * 0.42f - r * 0.4f, cy + r * 0.0f, cx + s * r * 0.42f + r * 0.4f, cy + r * 0.72f, p);
                break;
            case PANDA:
                p.setColor(dark);
                for (int s = -1; s <= 1; s += 2) {
                    cv.save();
                    cv.rotate(s * -25, cx + s * r * 0.36f, cy - r * 0.12f);
                    cv.drawOval(cx + s * r * 0.36f - r * 0.17f, cy - r * 0.36f, cx + s * r * 0.36f + r * 0.17f, cy + r * 0.12f, p);
                    cv.restore();
                }
                break;
            case BEAR:
                p.setColor(op(lighter(w.fill), e));
                cv.drawOval(cx - r * 0.36f, cy - r * 0.08f, cx + r * 0.36f, cy + r * 0.44f, p);
                break;
            case OWL:
                p.setColor(op(lighter(w.fill), e));
                cv.drawOval(cx - r * 0.5f, cy + r * 0.1f, cx + r * 0.5f, cy + r * 0.8f, p);
                break;
            default:
                break;
        }
        // Eyes.
        float ex = r * 0.4f, ey = -r * 0.26f;
        for (int s = -1; s <= 1; s += 2) {
            float x = cx + s * ex, y = cy + ey;
            switch (face) {
                case FROG:
                    p.setColor(white);
                    cv.drawCircle(cx + s * r * 0.5f, cy - r * 0.8f, r * 0.22f, p);
                    p.setColor(dark);
                    cv.drawCircle(cx + s * r * 0.5f, cy - r * 0.78f, r * 0.11f, p);
                    break;
                case OWL:
                    p.setColor(white);
                    cv.drawCircle(x, y, r * 0.27f, p);
                    p.setColor(op(w.stroke, e));
                    cv.drawCircle(x, y, r * 0.17f, p);
                    p.setColor(dark);
                    cv.drawCircle(x, y, r * 0.1f, p);
                    break;
                case PANDA:
                    p.setColor(white);
                    cv.drawCircle(x, y - r * 0.02f, r * 0.07f, p);
                    break;
                case CAT:
                    p.setColor(dark);
                    cv.drawOval(x - r * 0.08f, y - r * 0.12f, x + r * 0.08f, y + r * 0.12f, p);
                    p.setColor(white);
                    cv.drawCircle(x + r * 0.025f, y - r * 0.05f, r * 0.03f, p);
                    break;
                default:
                    p.setColor(dark);
                    cv.drawCircle(x, y, r * 0.075f, p);
                    p.setColor(white);
                    cv.drawCircle(x + r * 0.025f, y - r * 0.03f, r * 0.025f, p);
                    break;
            }
        }
        // Cheeks.
        if (face == CAT || face == BUNNY || face == FROG || face == CHICK || face == BEAR) {
            p.setColor(pink);
            for (int s = -1; s <= 1; s += 2) cv.drawOval(cx + s * r * 0.55f - r * 0.12f, cy + r * 0.12f, cx + s * r * 0.55f + r * 0.12f, cy + r * 0.26f, p);
        }
        // Whiskers.
        if (face == CAT || face == FOX || face == BUNNY) {
            p.setColor(WidgetDesign.withOpacity((w.color & 0xFFFFFF) | 0x99000000, w.opacity));
            p.setStrokeWidth(Math.max(1, r * 0.018f));
            p.setStrokeCap(Paint.Cap.ROUND);
            for (int s = -1; s <= 1; s += 2) {
                for (int k = -1; k <= 1; k++) {
                    cv.drawLine(cx + s * r * 0.24f, cy + r * 0.12f + k * r * 0.07f, cx + s * r * 0.74f, cy + r * 0.08f + k * r * 0.13f, p);
                }
            }
        }
        // A smile under the nose.
        if (face != OWL && face != CHICK) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1, r * 0.03f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(dark);
            if (face == FROG) {
                cv.drawArc(new RectF(cx - r * 0.5f, cy - r * 0.05f, cx + r * 0.5f, cy + r * 0.5f), 20, 140, false, p);
            } else {
                cv.drawArc(new RectF(cx - r * 0.16f, cy + r * 0.06f, cx, cy + r * 0.22f), 0, 160, false, p);
                cv.drawArc(new RectF(cx, cy + r * 0.06f, cx + r * 0.16f, cy + r * 0.22f), 20, 160, false, p);
            }
            p.setStyle(Paint.Style.FILL);
        }
    }

    /** The nose, or beak, over the middle, where the hands turn. */
    private static void nose(Canvas cv, Paint p, int face, float cx, float cy, float r) {
        if (face == OWL || face == CHICK) {
            Path beak = new Path();
            beak.moveTo(cx - r * 0.1f, cy - r * 0.04f);
            beak.lineTo(cx + r * 0.1f, cy - r * 0.04f);
            beak.lineTo(cx, cy + r * 0.12f);
            beak.close();
            p.setPathEffect(new android.graphics.CornerPathEffect(r * 0.03f));
            cv.drawPath(beak, p);
            p.setPathEffect(null);
            return;
        }
        if (face == FROG) {
            cv.drawCircle(cx, cy, r * 0.05f, p);
            return;
        }
        cv.drawOval(cx - r * 0.09f, cy - r * 0.06f, cx + r * 0.09f, cy + r * 0.06f, p);
    }

    private static int lighter(int c) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        return (c & 0xFF000000) | ((r + (255 - r) / 2) << 16) | ((g + (255 - g) / 2) << 8) | (b + (255 - b) / 2);
    }
}
