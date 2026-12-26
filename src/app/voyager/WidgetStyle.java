package app.voyager;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Random;

/**
 * How one widget looks: its colour and how see-through it is, a texture, effects, the colour of
 * its text, and stickers placed on it. Saved per widget. The background and the stickers are drawn
 * as two pictures, behind and over the widget's own text and buttons.
 */
final class WidgetStyle {
    static final String[] TEXTURES = {"Smooth", "Frosted", "Grain", "Paper", "Linen", "Carbon", "Dots", "Stripes", "Waves", "Stars", "Your photo"};
    static final int SMOOTH = 0, FROSTED = 1, GRAIN = 2, PAPER = 3, LINEN = 4, CARBON = 5, DOTS = 6, STRIPES = 7, WAVES = 8, STARS = 9, PHOTO = 10;
    static final String[] EFFECTS = {"Gradient", "Sheen", "Glow", "Shadow", "Aurora", "Outline", "Liquid glass"};
    static final int GRADIENT = 1, SHEEN = 2, GLOW = 4, SHADOW = 8, AURORA = 16, OUTLINE = 32, LIQUID = 64;

    /** Turns an effect on or off. Liquid glass is clear, so turning it on lets the home screen show through. */
    void turn(int bit, boolean on) {
        if (on) effects |= bit;
        else effects &= ~bit;
        if (bit == LIQUID && on && opacity > 55) opacity = 35;
    }
    static final String[] INKS = {"Automatic", "Light", "Dark"};
    static final int INK_AUTO = 0, INK_LIGHT = 1, INK_DARK = 2;

    /** Colours to start from: Voyager's own brown first. */
    static final int[] COLORS = {0xFF2A1B14, 0xFF101010, 0xFFF6EFE6, 0xFF1D2A44, 0xFF23382B, 0xFF4A1F2A, 0xFF3B2A5C,
            0xFFE9C46A, 0xFFF4A3B5, 0xFF9BD1E5, 0xFFB8E0B5, 0xFFFFFFFF};

    /** A sticker on a widget: where its centre is (0 to 1 across and down), its size (share of the shorter side) and turn. */
    static final class Placed {
        String id;
        float x, y, size, angle;
        Placed(String id, float x, float y, float size, float angle) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.size = size;
            this.angle = angle;
        }
        Placed copy() { return new Placed(id, x, y, size, angle); }
    }

    int color = COLORS[0];
    int opacity = 95;
    int texture = SMOOTH;
    int effects = GRADIENT;
    int ink = INK_AUTO;
    /** 0: follow Voyager's accent. */
    int accent = 0;
    String photo;
    final ArrayList<Placed> stickers = new ArrayList<>();

    WidgetStyle copy() {
        WidgetStyle s = fromJson(toJson());
        return s == null ? new WidgetStyle() : s;
    }

    // ---------------------------------------------------------------- saving

    static WidgetStyle load(Context c, int id) {
        String text = c.getSharedPreferences("widgets", Context.MODE_PRIVATE).getString("style" + id, null);
        WidgetStyle s = text == null ? null : fromJson(text);
        return s == null ? new WidgetStyle() : s;
    }

    void save(Context c, int id) {
        c.getSharedPreferences("widgets", Context.MODE_PRIVATE).edit().putString("style" + id, toJson()).apply();
    }

    static void forget(Context c, int id) {
        c.getSharedPreferences("widgets", Context.MODE_PRIVATE).edit().remove("style" + id).apply();
        new File(photoDir(c), "widget-" + id + ".jpg").delete();
    }

    static File photoDir(Context c) {
        File d = new File(c.getFilesDir(), "widget-photos");
        d.mkdirs();
        return d;
    }

    String toJson() {
        try {
            JSONArray st = new JSONArray();
            for (Placed p : stickers) st.put(new JSONObject().put("id", p.id).put("x", p.x).put("y", p.y).put("size", p.size).put("angle", p.angle));
            JSONObject o = new JSONObject().put("color", color).put("opacity", opacity).put("texture", texture)
                    .put("effects", effects).put("ink", ink).put("accent", accent).put("stickers", st);
            if (photo != null) o.put("photo", photo);
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    static WidgetStyle fromJson(String text) {
        try {
            JSONObject o = new JSONObject(text);
            WidgetStyle s = new WidgetStyle();
            s.color = o.optInt("color", s.color);
            s.opacity = Math.max(0, Math.min(100, o.optInt("opacity", s.opacity)));
            s.texture = Math.max(0, Math.min(TEXTURES.length - 1, o.optInt("texture", s.texture)));
            s.effects = o.optInt("effects", s.effects);
            s.ink = Math.max(0, Math.min(2, o.optInt("ink", s.ink)));
            s.accent = o.optInt("accent", 0);
            s.photo = o.optString("photo", null);
            JSONArray st = o.optJSONArray("stickers");
            if (st != null) for (int i = 0; i < st.length(); i++) {
                JSONObject p = st.getJSONObject(i);
                s.stickers.add(new Placed(p.getString("id"), (float) p.optDouble("x", 0.5), (float) p.optDouble("y", 0.5),
                        (float) p.optDouble("size", 0.3), (float) p.optDouble("angle", 0)));
            }
            return s;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- colours of the text

    /** True when the widget is light enough that its text should be dark. */
    boolean darkInk() {
        if (ink != INK_AUTO) return ink == INK_DARK;
        if (texture == PHOTO) return false;
        // Mostly see-through: the wallpaper shows; light text with a shadow reads best on most.
        return opacity >= 45 && Theme.lightness(color) > 0.6f;
    }

    int primary() { return darkInk() ? 0xFF22170F : 0xFFF6ECDF; }

    int secondary() { return darkInk() ? 0xB322170F : 0xB3FFF1E0; }

    int faint() { return darkInk() ? 0x8022170F : 0x80FFF1E0; }

    int accentColor() {
        int a = accent != 0 ? accent : Theme.accent;
        // On a light widget, a deeper shade keeps the accent readable.
        return darkInk() && Theme.lightness(a) > 0.55f ? Theme.strong(Theme.strong(a)) : a;
    }

    // ---------------------------------------------------------------- drawing

    /** The background: colour, texture and effects, with rounded corners, w by h pixels. */
    Bitmap background(Context c, int w, int h, float radius) {
        Bitmap b = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        RectF box = new RectF(0, 0, w, h);
        Path clip = new Path();
        clip.addRoundRect(box, radius, radius, Path.Direction.CW);
        cv.clipPath(clip);
        int alpha = Math.round(opacity * 2.55f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        if (texture == PHOTO && photo != null) {
            Bitmap pic = BitmapFactory.decodeFile(photo);
            if (pic != null) {
                float s = Math.max((float) w / pic.getWidth(), (float) h / pic.getHeight());
                Matrix m = new Matrix();
                m.setScale(s, s);
                m.postTranslate((w - pic.getWidth() * s) / 2, (h - pic.getHeight() * s) / 2);
                p.setAlpha(alpha);
                cv.drawBitmap(pic, m, p);
                p.setAlpha(255);
                // A soft wash of the colour, so text stays readable over any photo.
                p.setShader(new LinearGradient(0, 0, 0, h, (color & 0x00FFFFFF) | (alpha * 30 / 100 << 24),
                        (color & 0x00FFFFFF) | (alpha * 62 / 100 << 24), Shader.TileMode.CLAMP));
                cv.drawRect(box, p);
                p.setShader(null);
            }
        } else if ((effects & LIQUID) != 0) {
            // Clear glass: the colour as a light tint, a little milky, brighter at the top.
            int tint = Theme.mix(color | 0xFF000000, 0xFFFFFFFF, 0.3f);
            int a = Math.round(alpha * 0.7f) + 18;
            p.setShader(new LinearGradient(0, 0, 0, h, (tint & 0x00FFFFFF) | (Math.min(255, a + 22) << 24),
                    (tint & 0x00FFFFFF) | (Math.max(0, a - 8) << 24), Shader.TileMode.CLAMP));
            cv.drawRect(box, p);
            p.setShader(null);
            texture(cv, w, h, alpha);
        } else {
            int base = (color & 0x00FFFFFF) | (alpha << 24);
            if ((effects & GRADIENT) != 0) {
                int top = Theme.mix(base, (0xFFFFFFFF & 0x00FFFFFF) | (alpha << 24), 0.10f);
                int bottom = Theme.mix(base, (alpha << 24), 0.28f);
                p.setShader(new LinearGradient(0, 0, w * 0.3f, h, top, bottom, Shader.TileMode.CLAMP));
            } else {
                p.setColor(base);
            }
            cv.drawRect(box, p);
            p.setShader(null);
            texture(cv, w, h, alpha);
        }
        effects(cv, w, h, radius, alpha);
        return b;
    }

    private int over(float strength) {
        // Texture marks: darker on light colours, lighter on dark ones.
        boolean light = Theme.lightness(color) > 0.55f;
        int a = Math.round(255 * strength * Math.max(0.35f, opacity / 100f));
        return (light ? 0x000000 : 0xFFFFFF) | (a << 24);
    }

    private void texture(Canvas cv, int w, int h, int alpha) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Random r = new Random(42);
        float unit = Math.max(1, Math.min(w, h) / 160f);
        switch (texture) {
            case FROSTED: {
                p.setShader(new LinearGradient(0, 0, 0, h * 0.5f, over(0.16f), over(0f), Shader.TileMode.CLAMP));
                cv.drawRect(0, 0, w, h, p);
                p.setShader(null);
                grain(cv, w, h, 0.05f, r, Math.max(1, unit * 0.8f));
                break;
            }
            case GRAIN:
                grain(cv, w, h, 0.10f, r, Math.max(1, unit * 0.7f));
                break;
            case PAPER: {
                grain(cv, w, h, 0.06f, r, Math.max(1, unit * 0.6f));
                p.setStrokeWidth(Math.max(1, unit * 0.35f));
                for (int i = 0; i < w * h / Math.max(1, (int) (220 * unit * unit)); i++) {
                    float x = r.nextFloat() * w, y = r.nextFloat() * h, a = r.nextFloat() * 6.283f, len = unit * (2 + r.nextFloat() * 6);
                    p.setColor(over(0.05f + r.nextFloat() * 0.06f));
                    cv.drawLine(x, y, x + (float) Math.cos(a) * len, y + (float) Math.sin(a) * len, p);
                }
                break;
            }
            case LINEN: {
                p.setStrokeWidth(Math.max(1, unit * 0.45f));
                for (float x = 0; x < w; x += unit * 2.2f) {
                    p.setColor(over(0.04f + r.nextFloat() * 0.05f));
                    cv.drawLine(x, 0, x, h, p);
                }
                for (float y = 0; y < h; y += unit * 2.2f) {
                    p.setColor(over(0.04f + r.nextFloat() * 0.05f));
                    cv.drawLine(0, y, w, y, p);
                }
                break;
            }
            case CARBON: {
                float s = unit * 5;
                for (float y = 0; y < h + s; y += s) for (float x = 0; x < w + s; x += s) {
                    boolean odd = ((int) (x / s) + (int) (y / s)) % 2 == 0;
                    p.setShader(new LinearGradient(x, y, odd ? x + s : x, odd ? y : y + s, over(0.10f), over(0.0f), Shader.TileMode.CLAMP));
                    cv.drawRect(x, y, x + s, y + s, p);
                }
                p.setShader(null);
                break;
            }
            case DOTS: {
                p.setColor(over(0.14f));
                float s = unit * 9;
                for (float y = s / 2; y < h; y += s) for (float x = ((int) (y / s) % 2) * s / 2 + s / 2; x < w; x += s) cv.drawCircle(x, y, unit * 1.4f, p);
                break;
            }
            case STRIPES: {
                p.setColor(over(0.08f));
                p.setStrokeWidth(unit * 4);
                for (float x = -h; x < w + h; x += unit * 11) cv.drawLine(x, h, x + h, 0, p);
                break;
            }
            case WAVES: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1, unit * 0.9f));
                for (float y0 = 0; y0 < h + unit * 10; y0 += unit * 8) {
                    Path wave = new Path();
                    wave.moveTo(0, y0);
                    for (float x = 0; x <= w; x += unit * 2) wave.lineTo(x, y0 + (float) Math.sin(x / (unit * 14)) * unit * 3);
                    p.setColor(over(0.09f));
                    cv.drawPath(wave, p);
                }
                break;
            }
            case STARS: {
                for (int i = 0; i < w * h / Math.max(1, (int) (140 * unit * unit)); i++) {
                    float x = r.nextFloat() * w, y = r.nextFloat() * h, s = unit * (0.5f + r.nextFloat() * r.nextFloat() * 2.2f);
                    p.setColor(0xFFFFFF | (Math.round(255 * (0.25f + r.nextFloat() * 0.6f)) << 24));
                    cv.drawCircle(x, y, s, p);
                }
                break;
            }
            default:
                break;
        }
    }

    private void grain(Canvas cv, int w, int h, float strength, Random r, float dot) {
        Paint p = new Paint();
        int cells = (int) ((w / dot) * (h / dot));
        int step = Math.max(1, cells / 60000);
        for (int i = 0; i < cells; i += step) {
            float x = r.nextFloat() * w, y = r.nextFloat() * h;
            boolean lighter = r.nextBoolean();
            int a = Math.round(255 * strength * r.nextFloat() * Math.max(0.35f, opacity / 100f));
            p.setColor((lighter ? 0xFFFFFF : 0x000000) | (a << 24));
            cv.drawRect(x, y, x + dot, y + dot, p);
        }
    }

    private void effects(Canvas cv, int w, int h, float radius, int alpha) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int acc = accentColor();
        float unit = Math.min(w, h);
        if ((effects & AURORA) != 0) {
            int[] tints = {acc, Theme.mix(acc, 0xFF6FB6F0, 0.6f), Theme.mix(acc, 0xFFEE8FB0, 0.6f)};
            float[][] at = {{0.15f, 0.2f, 0.7f}, {0.85f, 0.35f, 0.6f}, {0.5f, 1.0f, 0.75f}};
            for (int i = 0; i < 3; i++) {
                float cx = at[i][0] * w, cy = at[i][1] * h, rr = at[i][2] * Math.max(w, h);
                int c = (tints[i] & 0x00FFFFFF) | (Math.round(alpha * 0.42f) << 24);
                p.setShader(new RadialGradient(cx, cy, rr, c, tints[i] & 0x00FFFFFF, Shader.TileMode.CLAMP));
                cv.drawCircle(cx, cy, rr, p);
            }
            p.setShader(null);
        }
        if ((effects & SHEEN) != 0) {
            p.setShader(new LinearGradient(0, 0, w, h, new int[] {0x00FFFFFF, 0x2EFFFFFF, 0x00FFFFFF, 0x12FFFFFF, 0x00FFFFFF},
                    new float[] {0.15f, 0.32f, 0.45f, 0.58f, 0.7f}, Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }
        if ((effects & SHADOW) != 0) {
            p.setShader(new RadialGradient(w / 2f, h / 2f, Math.max(w, h) * 0.75f, new int[] {0x00000000, 0x00000000, 0x66000000},
                    new float[] {0, 0.55f, 1}, Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }
        if ((effects & GLOW) != 0) {
            // A glow just inside the edge, in the accent colour.
            p.setStyle(Paint.Style.STROKE);
            for (int i = 6; i >= 1; i--) {
                p.setStrokeWidth(unit * 0.018f * i);
                p.setColor((acc & 0x00FFFFFF) | (Math.round(26f / i * 1.6f) << 24));
                RectF box = new RectF(0, 0, w, h);
                cv.drawRoundRect(box, radius, radius, p);
            }
            p.setStyle(Paint.Style.FILL);
        }
        if ((effects & LIQUID) != 0) {
            liquid(cv, w, h, radius);
        } else if ((effects & OUTLINE) != 0) {
            p.setStyle(Paint.Style.STROKE);
            float sw = Math.max(2, unit * 0.014f);
            p.setStrokeWidth(sw);
            p.setColor(acc);
            RectF box = new RectF(sw / 2, sw / 2, w - sw / 2, h - sw / 2);
            cv.drawRoundRect(box, Math.max(0, radius - sw / 2), Math.max(0, radius - sw / 2), p);
            p.setStyle(Paint.Style.FILL);
        } else {
            // The faint rim of Voyager's glass.
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1, unit * 0.005f));
            p.setColor(darkInk() ? 0x1F000000 : 0x33FFE3B0);
            cv.drawRoundRect(new RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f), radius, radius, p);
            p.setStyle(Paint.Style.FILL);
        }
    }

    /**
     * The edge of a thick, clear piece of glass: light caught in a band just inside the rim, bright
     * where it faces the light (top left) and its opposite corner, faint on the sides, with a crisp
     * line at the very edge and a soft shine near the top.
     */
    static void liquid(Canvas cv, int w, int h, float radius) {
        float unit = Math.min(w, h);
        float cx = w / 2f, cy = h / 2f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        // Light round the edge: two bright arcs facing each other, dim between.
        int[] around = {0xE6FFFFFF, 0x40FFFFFF, 0x26FFFFFF, 0xB3FFFFFF, 0x40FFFFFF, 0x26FFFFFF, 0xE6FFFFFF};
        float[] at = {0f, 0.17f, 0.33f, 0.5f, 0.67f, 0.83f, 1f};
        android.graphics.SweepGradient sweep = new android.graphics.SweepGradient(cx, cy, around, at);
        Matrix turn = new Matrix();
        turn.setRotate(225, cx, cy);
        sweep.setLocalMatrix(turn);
        // The thick band inside the edge, soft.
        float band = Math.max(2, unit * 0.045f);
        p.setStyle(Paint.Style.STROKE);
        p.setShader(sweep);
        p.setStrokeWidth(band);
        p.setAlpha(95);
        p.setMaskFilter(new android.graphics.BlurMaskFilter(band * 0.8f, android.graphics.BlurMaskFilter.Blur.NORMAL));
        RectF in = new RectF(band / 2, band / 2, w - band / 2, h - band / 2);
        cv.drawRoundRect(in, Math.max(0, radius - band / 2), Math.max(0, radius - band / 2), p);
        p.setMaskFilter(null);
        // The crisp edge itself.
        float line = Math.max(1.5f, unit * 0.007f);
        p.setAlpha(255);
        p.setStrokeWidth(line);
        RectF edge = new RectF(line / 2, line / 2, w - line / 2, h - line / 2);
        cv.drawRoundRect(edge, Math.max(0, radius - line / 2), Math.max(0, radius - line / 2), p);
        // A second, finer line a little inside, as light bends through the glass.
        float gap = line * 2.4f;
        p.setAlpha(90);
        p.setStrokeWidth(Math.max(1, line * 0.6f));
        cv.drawRoundRect(new RectF(gap, gap, w - gap, h - gap), Math.max(0, radius - gap), Math.max(0, radius - gap), p);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        // A soft shine near the top left.
        float rw = w * 0.42f, rh = Math.max(band * 2, h * 0.16f);
        p.setShader(new RadialGradient(0, 0, 1, 0x38FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        Matrix m = new Matrix();
        m.setScale(rw, rh);
        m.postTranslate(w * 0.3f, h * 0.06f);
        p.getShader().setLocalMatrix(m);
        cv.drawRect(0, 0, w, h * 0.4f, p);
        p.setShader(null);
        // A faint shade along the bottom, where the glass is thickest.
        p.setShader(new LinearGradient(0, h * 0.75f, 0, h, 0x00000000, 0x14000000, Shader.TileMode.CLAMP));
        cv.drawRect(0, h * 0.75f, w, h, p);
        p.setShader(null);
    }

    /** The stickers, on a clear picture of the same size; null when there are none. */
    Bitmap stickers(Context c, int w, int h) {
        if (stickers.isEmpty()) return null;
        Bitmap b = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
        drawStickers(c, new Canvas(b), w, h);
        return b;
    }

    void drawStickers(Context c, Canvas cv, int w, int h) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        for (Placed s : stickers) {
            Bitmap pic = Stickers.load(c, s.id);
            if (pic == null) continue;
            float side = s.size * Math.min(w, h);
            float scale = side / Math.max(pic.getWidth(), pic.getHeight());
            Matrix m = new Matrix();
            m.setTranslate(-pic.getWidth() / 2f, -pic.getHeight() / 2f);
            m.postScale(scale, scale);
            m.postRotate(s.angle);
            m.postTranslate(s.x * w, s.y * h);
            cv.drawBitmap(pic, m, p);
        }
    }

    /** Where a sticker sits, in pixels of a w by h widget: its box before turning. */
    static RectF bounds(Context c, Placed s, int w, int h) {
        Bitmap pic = Stickers.load(c, s.id);
        float side = s.size * Math.min(w, h);
        float aspect = pic == null ? 1 : pic.getWidth() / (float) Math.max(1, pic.getHeight());
        float bw = aspect >= 1 ? side : side * aspect, bh = aspect >= 1 ? side / aspect : side;
        return new RectF(s.x * w - bw / 2, s.y * h - bh / 2, s.x * w + bw / 2, s.y * h + bh / 2);
    }
}
