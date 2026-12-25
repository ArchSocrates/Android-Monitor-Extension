package app.voyager;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;

import java.util.ArrayList;
import java.util.List;

/**
 * Photos in Craft: cropped within their frame (zoomed and moved, as design apps do), in a shape,
 * and in a frame: a polaroid, a strip of film, a photo-booth strip, an instant camera, a stamp,
 * taped to the page, a stack of prints, or a picture frame. Voyager's own drawings.
 */
final class PhotoFrames {
    private PhotoFrames() { }

    static final String[] FRAMES = {"None", "Polaroid", "Film", "Photo strip", "Camera", "Stamp", "Taped", "Stack", "Picture frame"};
    static final int NONE = 0, POLAROID = 1, FILM = 2, STRIP = 3, CAMERA = 4, STAMP = 5, TAPED = 6, STACK = 7, PICTURE = 8;
    /** Each frame's own colour (the frame, then its words) for when it is picked. */
    static final int[][] COLOURS = {{0, 0}, {0xFFFFFDF8, 0xFF2B2118}, {0xFF151515, 0xFFFFFFFF}, {0xFFFFFDF8, 0xFF2B2118},
            {0xFF7FC4BD, 0xFF2B2118}, {0xFFFFFDF8, 0xFF2B2118}, {0xFFFFFDF8, 0xFF2B2118}, {0xFFFFFDF8, 0xFF2B2118}, {0xFF8A5A2E, 0xFF2B2118}};

    static final String[] MASKS = {"Rounded", "Circle", "Square", "Arch", "Heart", "Star", "Hexagon", "Cloud", "Blob"};

    static final String[] ASPECTS = {"As taken", "Square", "4:3", "3:4", "16:9", "9:16"};
    static final float[] ASPECT_RATIOS = {0, 1, 0.75f, 4 / 3f, 9 / 16f, 16 / 9f};

    /** Frames that hold more than one photo. */
    static boolean many(int frame) { return frame == FILM || frame == STRIP || frame == STACK; }

    /** The photos in the part: the main one, then the others. */
    static List<String> photos(WidgetDesign.Element e) {
        ArrayList<String> out = new ArrayList<>();
        out.add(e.ref);
        out.addAll(e.more);
        return out;
    }

    /** Where the main photo shows, inside the frame. */
    static RectF window(WidgetDesign.Element e, RectF b) {
        List<RectF> w = windows(e, b);
        return w.isEmpty() ? new RectF(b) : w.get(0);
    }

    static List<RectF> windows(WidgetDesign.Element e, RectF b) {
        ArrayList<RectF> out = new ArrayList<>();
        float w = b.width(), h = b.height(), m = Math.min(w, h);
        switch (e.frame) {
            case POLAROID: {
                float pad = w * 0.06f;
                out.add(new RectF(b.left + pad, b.top + pad, b.right - pad, b.bottom - Math.max(pad * 3.4f, h * 0.2f)));
                break;
            }
            case FILM: {
                float band = h * 0.14f;
                int n = Math.max(1, Math.min(4, 1 + e.more.size()));
                float gap = w * 0.025f, cw = (w - gap * (n + 1)) / n;
                for (int i = 0; i < n; i++) out.add(new RectF(b.left + gap + i * (cw + gap), b.top + band, b.left + gap + i * (cw + gap) + cw, b.bottom - band));
                break;
            }
            case STRIP: {
                int n = Math.max(3, Math.min(4, 1 + e.more.size()));
                float pad = w * 0.08f, foot = h * 0.1f, gap = pad * 0.7f;
                float ch = (h - pad - foot - gap * (n - 1)) / n;
                for (int i = 0; i < n; i++) out.add(new RectF(b.left + pad, b.top + pad + i * (ch + gap), b.right - pad, b.top + pad + i * (ch + gap) + ch));
                break;
            }
            case CAMERA: {
                float r = m * 0.3f, cx = b.left + w * 0.56f, cy = b.top + h * 0.56f;
                out.add(new RectF(cx - r, cy - r, cx + r, cy + r));
                break;
            }
            case STAMP: {
                float pad = m * 0.1f;
                out.add(new RectF(b.left + pad, b.top + pad, b.right - pad, b.bottom - pad));
                break;
            }
            case TAPED:
            case STACK: {
                float pad = m * 0.045f;
                out.add(new RectF(b.left + pad, b.top + pad, b.right - pad, b.bottom - pad));
                break;
            }
            case PICTURE: {
                float frame = m * 0.09f, mat = m * 0.07f;
                out.add(new RectF(b.left + frame + mat, b.top + frame + mat, b.right - frame - mat, b.bottom - frame - mat));
                break;
            }
            default:
                out.add(new RectF(b));
                break;
        }
        return out;
    }

    /** The shape a photo is cut to, in a box. */
    static Path mask(int shape, RectF b, float width) {
        Path p = new Path();
        float m = Math.min(b.width(), b.height());
        switch (shape) {
            case 1: p.addOval(b, Path.Direction.CW); break;
            case 2: p.addRect(b, Path.Direction.CW); break;
            case 3: {
                float r = b.width() / 2;
                p.moveTo(b.left, b.bottom);
                p.lineTo(b.left, b.top + r);
                p.arcTo(new RectF(b.left, b.top, b.right, b.top + r * 2), 180, 180);
                p.lineTo(b.right, b.bottom);
                p.close();
                break;
            }
            case 4:
            case 5:
            case 6:
            case 7: {
                WidgetDesign.Element s = new WidgetDesign.Element(WidgetDesign.SHAPE);
                s.shape = shape == 4 ? WidgetDesign.HEART : shape == 5 ? WidgetDesign.STAR : shape == 6 ? WidgetDesign.HEXAGON : WidgetDesign.CLOUD;
                return WidgetDesign.shapePath(s, b, width);
            }
            case 8: {
                // A soft, uneven round shape.
                float cx = b.centerX(), cy = b.centerY(), rx = b.width() / 2, ry = b.height() / 2;
                float[] k = {1f, 0.86f, 0.97f, 0.83f, 1f, 0.9f, 0.94f, 0.85f};
                int n = k.length;
                for (int i = 0; i <= n; i++) {
                    double a0 = (i % n) * 2 * Math.PI / n, a1 = ((i + 1) % n) * 2 * Math.PI / n;
                    float x0 = cx + (float) Math.cos(a0) * rx * k[i % n], y0 = cy + (float) Math.sin(a0) * ry * k[i % n];
                    float x1 = cx + (float) Math.cos(a1) * rx * k[(i + 1) % n], y1 = cy + (float) Math.sin(a1) * ry * k[(i + 1) % n];
                    if (i == 0) p.moveTo((x0 + x1) / 2, (y0 + y1) / 2);
                    else p.quadTo(x0, y0, (x0 + x1) / 2, (y0 + y1) / 2);
                }
                p.close();
                break;
            }
            default: {
                float r = m * 0.12f;
                p.addRoundRect(b, r, r, Path.Direction.CW);
                break;
            }
        }
        return p;
    }

    /** Where the whole photo lies, before it is cut to its window: zoomed and moved as cropped. */
    static RectF placed(Bitmap ph, RectF win, float zoom, float panX, float panY) {
        float s = Math.max(win.width() / ph.getWidth(), win.height() / ph.getHeight()) * Math.max(1, zoom);
        float pw = ph.getWidth() * s, phh = ph.getHeight() * s;
        float ox = (pw - win.width()) / 2, oy = (phh - win.height()) / 2;
        float x = win.centerX() - pw / 2 - panX * ox, y = win.centerY() - phh / 2 - panY * oy;
        return new RectF(x, y, x + pw, y + phh);
    }

    private static void photoInto(Canvas cv, String path, RectF win, Path clip, WidgetDesign.Element e, boolean main, float width) {
        Bitmap ph = path == null ? null : WidgetDesign.photo(path);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        cv.save();
        cv.clipPath(clip);
        if (ph != null) {
            RectF at = main ? placed(ph, win, e.zoom, e.panX, e.panY) : placed(ph, win, 1, 0, 0);
            Matrix m = new Matrix();
            m.setRectToRect(new RectF(0, 0, ph.getWidth(), ph.getHeight()), at, Matrix.ScaleToFit.FILL);
            p.setAlpha(Math.round(255 * e.opacity / 100f));
            cv.drawBitmap(ph, m, p);
        } else {
            placeholder(cv, win, width, e.opacity);
        }
        cv.restore();
    }

    static void placeholder(Canvas cv, RectF b, float width, int opacity) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(WidgetDesign.withOpacity(0x33FFFFFF, opacity));
        cv.drawRect(b, p);
        p.setColor(WidgetDesign.withOpacity(0x99B0A89C, opacity));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1, width * 0.006f));
        float u = Math.min(b.width(), b.height()) * 0.18f;
        cv.drawCircle(b.centerX() - u * 0.6f, b.centerY() - u * 0.5f, u * 0.35f, p);
        Path hill = new Path();
        hill.moveTo(b.centerX() - u * 1.4f, b.centerY() + u);
        hill.lineTo(b.centerX() - u * 0.2f, b.centerY() - u * 0.1f);
        hill.lineTo(b.centerX() + u * 0.5f, b.centerY() + u * 0.5f);
        hill.lineTo(b.centerX() + u * 0.9f, b.centerY() + u * 0.1f);
        hill.lineTo(b.centerX() + u * 1.4f, b.centerY() + u);
        cv.drawPath(hill, p);
    }

    private static Paint card(WidgetDesign.Element e, float m, boolean shadow) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(WidgetDesign.withOpacity(e.fill, e.opacity));
        if (shadow) p.setShadowLayer(m * 0.035f, 0, m * 0.018f, WidgetDesign.withOpacity(0x55000000, e.opacity));
        return p;
    }

    private static void caption(Canvas cv, WidgetDesign.Element e, RectF area, float width) {
        if (e.text == null || e.text.trim().isEmpty()) return;
        TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        int font = e.font == 0 ? 6 : e.font;
        t.setTypeface(Typeface.create(WidgetDesign.FAMILIES[Math.min(WidgetDesign.FAMILIES.length - 1, font)], Typeface.NORMAL));
        t.setTextSize(Math.max(4, area.height() * 0.5f));
        t.setColor(WidgetDesign.withOpacity(e.color, e.opacity));
        String s = e.text.trim();
        while (t.measureText(s) > area.width() * 0.92f && t.getTextSize() > 4) t.setTextSize(t.getTextSize() * 0.92f);
        WidgetDesign.centredText(cv, s, area.centerX(), area.centerY(), t);
    }

    /** A photo part, with its frame, shape and crop. */
    static void draw(Canvas cv, WidgetDesign.Element e, RectF b, float width, float shadowR, float shadowY) {
        float w = b.width(), h = b.height(), m = Math.min(w, h);
        List<String> pics = photos(e);
        List<RectF> wins = windows(e, b);
        switch (e.frame) {
            case POLAROID: {
                cv.drawRect(b, card(e, m, true));
                RectF win = wins.get(0);
                photoInto(cv, e.ref, win, mask(2, win, width), e, true, width);
                caption(cv, e, new RectF(b.left, win.bottom, b.right, b.bottom), width);
                return;
            }
            case FILM: {
                Paint film = card(e, m, false);
                cv.drawRect(b, film);
                Paint hole = new Paint(Paint.ANTI_ALIAS_FLAG);
                hole.setColor(WidgetDesign.withOpacity(0xE6F4EFE6, e.opacity));
                float band = h * 0.14f, hw = band * 0.42f, hh = band * 0.4f;
                int holes = Math.max(4, Math.round(w / (hw * 2.2f)));
                float step = w / holes;
                for (int i = 0; i < holes; i++) {
                    float x = b.left + step * (i + 0.5f);
                    cv.drawRoundRect(x - hw / 2, b.top + (band - hh) / 2, x + hw / 2, b.top + (band + hh) / 2, hh * 0.25f, hh * 0.25f, hole);
                    cv.drawRoundRect(x - hw / 2, b.bottom - (band + hh) / 2, x + hw / 2, b.bottom - (band - hh) / 2, hh * 0.25f, hh * 0.25f, hole);
                }
                for (int i = 0; i < wins.size(); i++) {
                    RectF win = wins.get(i);
                    photoInto(cv, pics.get(i % pics.size()), win, mask(2, win, width), e, i == 0, width);
                }
                return;
            }
            case STRIP: {
                cv.drawRect(b, card(e, m, true));
                for (int i = 0; i < wins.size(); i++) {
                    RectF win = wins.get(i);
                    photoInto(cv, pics.get(i % pics.size()), win, mask(2, win, width), e, i == 0, width);
                }
                RectF last = wins.get(wins.size() - 1);
                caption(cv, e, new RectF(b.left, last.bottom, b.right, b.bottom), width);
                return;
            }
            case CAMERA: {
                camera(cv, e, b, wins.get(0), width);
                return;
            }
            case STAMP: {
                Path paper = new Path();
                paper.addRect(b, Path.Direction.CW);
                float r = m * 0.035f;
                Path holes = new Path();
                int nx = Math.max(3, Math.round(w / (r * 3))), ny = Math.max(3, Math.round(h / (r * 3)));
                for (int i = 0; i <= nx; i++) {
                    float x = b.left + w * i / nx;
                    holes.addCircle(x, b.top, r, Path.Direction.CW);
                    holes.addCircle(x, b.bottom, r, Path.Direction.CW);
                }
                for (int i = 0; i <= ny; i++) {
                    float y = b.top + h * i / ny;
                    holes.addCircle(b.left, y, r, Path.Direction.CW);
                    holes.addCircle(b.right, y, r, Path.Direction.CW);
                }
                paper.op(holes, Path.Op.DIFFERENCE);
                cv.drawPath(paper, card(e, m, true));
                RectF win = wins.get(0);
                photoInto(cv, e.ref, win, mask(2, win, width), e, true, width);
                return;
            }
            case TAPED: {
                cv.drawRect(b, card(e, m, true));
                RectF win = wins.get(0);
                photoInto(cv, e.ref, win, mask(2, win, width), e, true, width);
                Paint tape = new Paint(Paint.ANTI_ALIAS_FLAG);
                tape.setColor(WidgetDesign.withOpacity(0xB3F2E3C2, e.opacity));
                float tw = m * 0.34f, th = m * 0.1f;
                float[][] at = {{b.left + m * 0.04f, b.top + m * 0.04f, -38}, {b.right - m * 0.04f, b.top + m * 0.04f, 38}};
                for (float[] a : at) {
                    cv.save();
                    cv.rotate(a[2], a[0], a[1]);
                    cv.drawRect(a[0] - tw / 2, a[1] - th / 2, a[0] + tw / 2, a[1] + th / 2, tape);
                    cv.restore();
                }
                return;
            }
            case STACK: {
                float[] turns = {-8, 5};
                for (int k = 0; k < turns.length; k++) {
                    cv.save();
                    cv.rotate(turns[k], b.centerX(), b.centerY());
                    cv.drawRect(b, card(e, m, true));
                    int which = 2 - k;
                    if (which < pics.size()) {
                        RectF win = wins.get(0);
                        photoInto(cv, pics.get(which), win, mask(2, win, width), e, false, width);
                    }
                    cv.restore();
                }
                cv.drawRect(b, card(e, m, true));
                RectF win = wins.get(0);
                photoInto(cv, e.ref, win, mask(2, win, width), e, true, width);
                return;
            }
            case PICTURE: {
                Paint wood = card(e, m, true);
                cv.drawRect(b, wood);
                wood.clearShadowLayer();
                float f = m * 0.09f;
                // Light from the top left: the top and left edges lighter, the others darker.
                Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
                Path top = new Path();
                top.moveTo(b.left, b.top);
                top.lineTo(b.right, b.top);
                top.lineTo(b.right - f, b.top + f);
                top.lineTo(b.left + f, b.top + f);
                top.close();
                edge.setColor(WidgetDesign.withOpacity(0x33FFFFFF, e.opacity));
                cv.drawPath(top, edge);
                Path left = new Path();
                left.moveTo(b.left, b.top);
                left.lineTo(b.left + f, b.top + f);
                left.lineTo(b.left + f, b.bottom - f);
                left.lineTo(b.left, b.bottom);
                left.close();
                edge.setColor(WidgetDesign.withOpacity(0x1FFFFFFF, e.opacity));
                cv.drawPath(left, edge);
                Path bottom = new Path();
                bottom.moveTo(b.left, b.bottom);
                bottom.lineTo(b.left + f, b.bottom - f);
                bottom.lineTo(b.right - f, b.bottom - f);
                bottom.lineTo(b.right, b.bottom);
                bottom.close();
                edge.setColor(WidgetDesign.withOpacity(0x40000000, e.opacity));
                cv.drawPath(bottom, edge);
                Paint mat = new Paint(Paint.ANTI_ALIAS_FLAG);
                mat.setColor(WidgetDesign.withOpacity(0xFFFBF7EF, e.opacity));
                cv.drawRect(b.left + f, b.top + f, b.right - f, b.bottom - f, mat);
                RectF win = wins.get(0);
                photoInto(cv, e.ref, win, mask(2, win, width), e, true, width);
                return;
            }
            default: {
                RectF win = wins.get(0);
                Path clip = mask(e.shape, win, width);
                if (e.shadow) {
                    Paint sh = new Paint(Paint.ANTI_ALIAS_FLAG);
                    sh.setShadowLayer(shadowR * 1.4f, 0, shadowY * 1.6f, 0x80000000);
                    sh.setColor(0xFF000000);
                    cv.drawPath(clip, sh);
                }
                photoInto(cv, e.ref, win, clip, e, true, width);
            }
        }
    }

    /** An instant camera, the photo in its lens. */
    private static void camera(Canvas cv, WidgetDesign.Element e, RectF b, RectF lens, float width) {
        float w = b.width(), h = b.height(), m = Math.min(w, h);
        int body = e.fill, dark = WidgetDesign.darker(e.fill, 0.7f);
        Paint p = card(e, m, true);
        RectF top = new RectF(b.left + w * 0.08f, b.top, b.right - w * 0.08f, b.top + h * 0.3f);
        cv.drawRoundRect(top, m * 0.1f, m * 0.1f, p);
        RectF main = new RectF(b.left, b.top + h * 0.14f, b.right, b.bottom);
        cv.drawRoundRect(main, m * 0.12f, m * 0.12f, p);
        p.clearShadowLayer();
        // A band across the bottom, darker.
        p.setColor(WidgetDesign.withOpacity(dark, e.opacity));
        cv.save();
        cv.clipRect(main.left, b.bottom - h * 0.2f, main.right, main.bottom);
        cv.drawRoundRect(main, m * 0.12f, m * 0.12f, p);
        cv.restore();
        // Rainbow stripe.
        int[] rainbow = {0xFFE8534A, 0xFFF39B35, 0xFFF6D04D, 0xFF5FB85A, 0xFF3D8FD1};
        float sx = b.left + w * 0.12f, sw = w * 0.035f;
        for (int i = 0; i < rainbow.length; i++) {
            p.setColor(WidgetDesign.withOpacity(rainbow[i], e.opacity));
            cv.drawRect(sx + i * sw, main.top, sx + (i + 1) * sw, b.bottom - h * 0.2f, p);
        }
        // Viewfinder, flash and shutter.
        p.setColor(WidgetDesign.withOpacity(0xFF1E1E1E, e.opacity));
        cv.drawRoundRect(b.left + w * 0.66f, top.top + h * 0.05f, b.left + w * 0.82f, top.top + h * 0.17f, m * 0.02f, m * 0.02f, p);
        p.setColor(WidgetDesign.withOpacity(0xFFF6F2EA, e.opacity));
        cv.drawRoundRect(b.left + w * 0.2f, top.top + h * 0.05f, b.left + w * 0.42f, top.top + h * 0.17f, m * 0.02f, m * 0.02f, p);
        p.setColor(WidgetDesign.withOpacity(0xFFE8534A, e.opacity));
        cv.drawCircle(b.right - w * 0.15f, main.top + h * 0.14f, m * 0.055f, p);
        // The lens: rings, then the photo.
        float r = lens.width() / 2;
        p.setColor(WidgetDesign.withOpacity(0xFF2A2A2A, e.opacity));
        cv.drawCircle(lens.centerX(), lens.centerY(), r * 1.28f, p);
        p.setColor(WidgetDesign.withOpacity(0xFF4A4A4A, e.opacity));
        cv.drawCircle(lens.centerX(), lens.centerY(), r * 1.12f, p);
        Path clip = new Path();
        clip.addOval(lens, Path.Direction.CW);
        photoInto(cv, e.ref, lens, clip, e, true, width);
        p.setColor(WidgetDesign.withOpacity(0x40FFFFFF, e.opacity));
        cv.drawCircle(lens.centerX() - r * 0.4f, lens.centerY() - r * 0.4f, r * 0.18f, p);
        if ((body >>> 24) == 0) return;
        // A slot below, where the print comes out.
        p.setColor(WidgetDesign.withOpacity(0xFF1E1E1E, e.opacity));
        cv.drawRoundRect(b.left + w * 0.3f, b.bottom - h * 0.11f, b.right - w * 0.3f, b.bottom - h * 0.07f, m * 0.02f, m * 0.02f, p);
    }
}
