package app.voyager;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.TextPaint;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Parts to play with, on a widget or a page: a fidget spinner, a die, a coin, a counter and bubble
 * wrap; and checklists that tick on the home screen. What each shows is kept in the part itself
 * (Element.state), so every widget showing the design agrees.
 */
final class Toys {
    private Toys() { }

    static final String[] SPINNERS = {"Three arms", "Four arms", "Flower"};
    static final int[][] BUBBLE_GRIDS = {{3, 2}, {4, 3}, {5, 4}};
    static final String[] BUBBLE_SIZES = {"6 bubbles", "12 bubbles", "20 bubbles"};
    static final long PLAY_MS = 1800, WIDGET_MS = PLAY_MS;
    /** Toys moving on the home screen just now: design id and part, and when they started. */
    static final java.util.concurrent.ConcurrentHashMap<String, Long> started = new java.util.concurrent.ConcurrentHashMap<>();

    static boolean isToy(int type) {
        return type == WidgetDesign.SPINNER || type == WidgetDesign.DICE || type == WidgetDesign.COIN || type == WidgetDesign.COUNTER
                || type == WidgetDesign.BUBBLES;
    }

    /** Toys that move for a moment when played: shown on the home screen as frames that flip by. */
    static boolean moves(int type) { return type == WidgetDesign.SPINNER || type == WidgetDesign.DICE || type == WidgetDesign.COIN; }

    private static final Random random = new Random();

    /**
     * Plays with a part: part says where it was tapped (a bubble, the counter's minus or plus, a
     * checklist line). Returns true when it changed.
     */
    static boolean play(WidgetDesign.Element e, int part) {
        switch (e.type) {
            case WidgetDesign.SPINNER:
                e.state = (e.state + 720 + random.nextInt(720)) % 360;
                return true;
            case WidgetDesign.DICE:
                e.state = 1 + random.nextInt(6);
                return true;
            case WidgetDesign.COIN:
                e.state = random.nextBoolean() ? 1 : 0;
                return true;
            case WidgetDesign.COUNTER:
                if (part == 0) e.state = Math.max(0, e.state - 1);
                else if (part == 2) e.state = 0;
                else e.state = Math.min(99999, e.state + 1);
                return true;
            case WidgetDesign.BUBBLES: {
                int[] g = grid(e);
                int all = (1 << (g[0] * g[1])) - 1;
                if ((e.state & all) == all) e.state = 0;
                else if (part >= 0 && part < g[0] * g[1]) e.state |= 1 << part;
                return true;
            }
            case WidgetDesign.CHECKLIST: {
                String[] lines = e.text.split("\n", -1);
                int shown = -1;
                for (int i = 0; i < lines.length; i++) {
                    if (lines[i].trim().isEmpty()) continue;
                    shown++;
                    if (shown != part) continue;
                    String r = lines[i];
                    boolean was = r.startsWith("[x] ") || r.startsWith("[X] ");
                    String body = was || r.startsWith("[ ] ") ? r.substring(4) : r;
                    lines[i] = (was ? "[ ] " : "[x] ") + body;
                    e.text = String.join("\n", lines);
                    return true;
                }
                return false;
            }
            default:
                return false;
        }
    }

    /** Plays with a part in a saved design, from a tap on the home screen. */
    static boolean playSaved(Context c, String designId, int index, int part) {
        WidgetDesign d = WidgetDesign.load(c, designId);
        if (d == null || index < 0 || index >= d.elements.size()) return false;
        WidgetDesign.Element e = d.elements.get(index);
        if (!play(e, part)) return false;
        d.saveQuietly(c);
        return true;
    }

    static int[] grid(WidgetDesign.Element e) { return BUBBLE_GRIDS[Math.max(0, Math.min(BUBBLE_GRIDS.length - 1, e.format))]; }

    /** Places to tap on a part, in its box: left, top, right, bottom and which part of it. */
    static List<float[]> zones(Context c, WidgetDesign.Element e, RectF b, float width) {
        ArrayList<float[]> out = new ArrayList<>();
        switch (e.type) {
            case WidgetDesign.COUNTER:
                out.add(new float[] {b.left, b.top, b.left + b.width() / 3, b.bottom, 0});
                out.add(new float[] {b.right - b.width() / 3, b.top, b.right, b.bottom, 1});
                out.add(new float[] {b.left + b.width() / 3, b.top, b.right - b.width() / 3, b.bottom, 2});
                break;
            case WidgetDesign.BUBBLES: {
                int[] g = grid(e);
                float cw = b.width() / g[0], ch = b.height() / g[1];
                for (int r = 0; r < g[1]; r++) for (int k = 0; k < g[0]; k++) {
                    out.add(new float[] {b.left + k * cw, b.top + r * ch, b.left + (k + 1) * cw, b.top + (r + 1) * ch, r * g[0] + k});
                }
                break;
            }
            case WidgetDesign.CHECKLIST: {
                float line = e.size * width * 1.7f;
                int n = 0;
                for (String raw : e.text.split("\n")) {
                    if (raw.trim().isEmpty()) continue;
                    float top = b.top + n * line;
                    if (top + line > b.bottom + 1) break;
                    out.add(new float[] {b.left, top, b.right, top + line, n});
                    n++;
                }
                break;
            }
            default:
                out.add(new float[] {b.left, b.top, b.right, b.bottom, 0});
                break;
        }
        return out;
    }

    // ---------------------------------------------------------------- drawing

    /** How far through its moment of play a part is, 0 to 1; 1 when still. Only the editor plays on the page. */
    static float progress(WidgetDesign.Element e) {
        if (e.playedAt == 0) return 1;
        float f = (SystemClock.uptimeMillis() - e.playedAt) / (float) PLAY_MS;
        if (f >= 1) {
            e.playedAt = 0;
            return 1;
        }
        return Math.max(0, f);
    }

    static boolean playing(WidgetDesign.Element e) { return e.playedAt != 0 && progress(e) < 1; }

    static void draw(Canvas cv, WidgetDesign.Element e, RectF b, float width) {
        float f = progress(e);
        switch (e.type) {
            case WidgetDesign.SPINNER: {
                // Turns fast, then slows to where it stopped.
                float ease = 1 - (1 - f) * (1 - f) * (1 - f);
                spinner(cv, e, b, e.state - 1440 * (1 - ease));
                break;
            }
            case WidgetDesign.DICE: {
                int face = f < 0.6f ? 1 + (int) ((SystemClock.uptimeMillis() / 90) % 6) : e.state;
                float tilt = f < 0.6f ? (float) Math.sin(f * 30) * 12 : 0;
                dice(cv, e, b, Math.max(1, Math.min(6, face == 0 ? 1 : face)), tilt);
                break;
            }
            case WidgetDesign.COIN: {
                float turn = f < 1 ? (float) Math.cos(f * Math.PI * 7) : 1;
                boolean heads = f < 1 ? turn > 0 == (e.state == 0) : e.state == 0;
                coin(cv, e, b, heads, Math.abs(turn));
                break;
            }
            case WidgetDesign.COUNTER:
                counter(cv, e, b, width);
                break;
            case WidgetDesign.BUBBLES:
                bubbles(cv, e, b);
                break;
            default:
                break;
        }
    }

    /** A spinner: arms round a bearing, each ending in a weight. */
    static void spinner(Canvas cv, WidgetDesign.Element e, RectF b, float angle) {
        float r = Math.min(b.width(), b.height()) / 2, cx = b.centerX(), cy = b.centerY();
        int arms = e.format == 1 ? 4 : e.format == 2 ? 6 : 3;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        cv.save();
        cv.rotate(angle, cx, cy);
        float reach = e.format == 2 ? r * 0.62f : r * 0.6f, lobe = e.format == 2 ? r * 0.3f : arms == 4 ? r * 0.3f : r * 0.36f;
        Path body = new Path();
        body.addCircle(cx, cy, r * 0.34f, Path.Direction.CW);
        for (int i = 0; i < arms; i++) {
            double a = i * 2 * Math.PI / arms - Math.PI / 2;
            float x = cx + (float) Math.cos(a) * reach, y = cy + (float) Math.sin(a) * reach;
            Path l = new Path();
            l.addCircle(x, y, lobe, Path.Direction.CW);
            body.op(l, Path.Op.UNION);
            if (e.format != 2) {
                // A neck between the middle and each weight.
                Path neck = new Path();
                float nw = lobe * 0.55f;
                double side = a + Math.PI / 2;
                float sx = (float) Math.cos(side) * nw, sy = (float) Math.sin(side) * nw;
                neck.moveTo(cx + sx, cy + sy);
                neck.lineTo(x + sx, y + sy);
                neck.lineTo(x - sx, y - sy);
                neck.lineTo(cx - sx, cy - sy);
                neck.close();
                body.op(neck, Path.Op.UNION);
            }
        }
        p.setColor(WidgetDesign.withOpacity(e.fill, e.opacity));
        p.setShader(WidgetDesign.gradient(e, b, e.fill));
        p.setShadowLayer(r * 0.06f, 0, r * 0.03f, WidgetDesign.withOpacity(0x55000000, e.opacity));
        cv.drawPath(body, p);
        p.setShader(null);
        p.clearShadowLayer();
        for (int i = 0; i < arms; i++) {
            double a = i * 2 * Math.PI / arms - Math.PI / 2;
            float x = cx + (float) Math.cos(a) * reach, y = cy + (float) Math.sin(a) * reach;
            bearing(cv, e, x, y, lobe * 0.62f);
        }
        bearing(cv, e, cx, cy, r * 0.22f);
        p.setColor(WidgetDesign.withOpacity(e.stroke, e.opacity));
        cv.drawCircle(cx, cy, r * 0.1f, p);
        cv.restore();
    }

    private static void bearing(Canvas cv, WidgetDesign.Element e, float x, float y, float r) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int c = e.color;
        p.setShader(new RadialGradient(x - r * 0.3f, y - r * 0.3f, r * 1.3f, WidgetDesign.withOpacity(0xFFFFFFFF, e.opacity),
                WidgetDesign.withOpacity(c, e.opacity), Shader.TileMode.CLAMP));
        cv.drawCircle(x, y, r, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1, r * 0.12f));
        p.setColor(WidgetDesign.withOpacity(WidgetDesign.darker(c, 0.6f), e.opacity));
        cv.drawCircle(x, y, r, p);
    }

    /** A die with rounded corners, showing a face. */
    static void dice(Canvas cv, WidgetDesign.Element e, RectF b, int face, float tilt) {
        float s = Math.min(b.width(), b.height()) * 0.86f, cx = b.centerX(), cy = b.centerY();
        RectF d = new RectF(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        cv.save();
        cv.rotate(tilt, cx, cy);
        p.setColor(WidgetDesign.withOpacity(e.fill, e.opacity));
        p.setShader(WidgetDesign.gradient(e, d, e.fill));
        p.setShadowLayer(s * 0.06f, 0, s * 0.04f, WidgetDesign.withOpacity(0x66000000, e.opacity));
        cv.drawRoundRect(d, s * 0.2f, s * 0.2f, p);
        p.setShader(null);
        p.clearShadowLayer();
        p.setColor(WidgetDesign.withOpacity(0x22000000, e.opacity));
        cv.drawRoundRect(d.left + s * 0.04f, d.top + s * 0.62f, d.right - s * 0.04f, d.bottom - s * 0.03f, s * 0.18f, s * 0.18f, p);
        p.setColor(WidgetDesign.withOpacity(face == 1 ? e.stroke : e.color, e.opacity));
        float q = s * 0.26f, pr = s * 0.085f;
        int[][] spots = {{}, {4}, {0, 8}, {0, 4, 8}, {0, 2, 6, 8}, {0, 2, 4, 6, 8}, {0, 2, 3, 5, 6, 8}};
        for (int k : spots[face]) {
            float x = cx + (k % 3 - 1) * q, y = cy + (k / 3 - 1) * q;
            cv.drawCircle(x, y, face == 1 ? pr * 1.4f : pr, p);
        }
        cv.restore();
    }

    /** A coin, heads (a star) or tails (a number), squashed as it turns. */
    static void coin(Canvas cv, WidgetDesign.Element e, RectF b, boolean heads, float face) {
        float r = Math.min(b.width(), b.height()) / 2 * 0.92f, cx = b.centerX(), cy = b.centerY();
        cv.save();
        cv.scale(1, Math.max(0.08f, face), cx, cy);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(WidgetDesign.withOpacity(WidgetDesign.darker(e.fill, 0.72f), e.opacity));
        cv.drawCircle(cx, cy + r * 0.05f, r, p);
        p.setShader(new RadialGradient(cx - r * 0.3f, cy - r * 0.4f, r * 1.5f, WidgetDesign.withOpacity(0xFFFFF4C8, e.opacity),
                WidgetDesign.withOpacity(e.fill, e.opacity), Shader.TileMode.CLAMP));
        cv.drawCircle(cx, cy, r, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r * 0.05f);
        p.setColor(WidgetDesign.withOpacity(WidgetDesign.darker(e.fill, 0.8f), e.opacity));
        cv.drawCircle(cx, cy, r * 0.84f, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(WidgetDesign.withOpacity(WidgetDesign.darker(e.fill, 0.62f), e.opacity));
        if (heads) {
            WidgetDesign.Element star = new WidgetDesign.Element(WidgetDesign.SHAPE);
            star.shape = WidgetDesign.STAR;
            cv.drawPath(WidgetDesign.shapePath(star, new RectF(cx - r * 0.5f, cy - r * 0.5f, cx + r * 0.5f, cy + r * 0.5f), r * 2), p);
        } else {
            TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            t.setTypeface(Typeface.create("serif", Typeface.BOLD));
            t.setTextSize(r * 0.9f);
            t.setColor(p.getColor());
            WidgetDesign.centredText(cv, "1", cx, cy, t);
        }
        cv.restore();
    }

    /** A counter: minus, the count (and the goal), plus, and what is counted. */
    static void counter(Canvas cv, WidgetDesign.Element e, RectF b, float width) {
        float h = b.height(), w = b.width();
        boolean label = !e.text.trim().isEmpty();
        float bh = label ? h * 0.7f : h;
        float btn = Math.min(bh * 0.7f, w * 0.24f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float cy = b.top + bh / 2;
        int ink = WidgetDesign.inkOn(e.fill);
        for (int s = 0; s < 2; s++) {
            float cx = s == 0 ? b.left + btn / 2 : b.right - btn / 2;
            p.setColor(WidgetDesign.withOpacity(s == 0 ? (e.fill & 0xFFFFFF) | 0x40000000 : e.fill, e.opacity));
            p.setShader(s == 1 ? WidgetDesign.gradient(e, new RectF(cx - btn / 2, cy - btn / 2, cx + btn / 2, cy + btn / 2), e.fill) : null);
            cv.drawCircle(cx, cy, btn / 2, p);
            p.setShader(null);
            p.setColor(WidgetDesign.withOpacity(s == 0 ? e.color : ink, e.opacity));
            p.setStrokeWidth(btn * 0.09f);
            p.setStrokeCap(Paint.Cap.ROUND);
            cv.drawLine(cx - btn * 0.2f, cy, cx + btn * 0.2f, cy, p);
            if (s == 1) cv.drawLine(cx, cy - btn * 0.2f, cx, cy + btn * 0.2f, p);
        }
        String n = String.valueOf(e.state);
        TextPaint big = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        big.setTypeface(Typeface.create(WidgetDesign.FAMILIES[e.font], Typeface.BOLD));
        big.setTextSize(Math.min(bh * 0.62f, e.size * width * 2.2f));
        big.setColor(WidgetDesign.withOpacity(e.color, e.opacity));
        float room = w - btn * 2.3f;
        while (big.measureText(n + (e.days > 0 ? " / " + e.days : "")) > room && big.getTextSize() > 4) big.setTextSize(big.getTextSize() * 0.9f);
        if (e.days > 0) {
            TextPaint goal = new TextPaint(big);
            goal.setTypeface(Typeface.create(WidgetDesign.FAMILIES[e.font], Typeface.NORMAL));
            goal.setTextSize(big.getTextSize() * 0.5f);
            goal.setColor(WidgetDesign.withOpacity((e.color & 0xFFFFFF) | 0x99000000, e.opacity));
            String g = " / " + e.days;
            float total = big.measureText(n) + goal.measureText(g);
            float x = b.centerX() - total / 2;
            Paint.FontMetrics fm = big.getFontMetrics();
            float base = cy - (fm.ascent + fm.descent) / 2;
            cv.drawText(n, x, base, big);
            cv.drawText(g, x + big.measureText(n), base, goal);
            if (e.state >= e.days) {
                p.setColor(WidgetDesign.withOpacity(e.fill, e.opacity));
                cv.drawCircle(b.centerX() + total / 2 + big.getTextSize() * 0.25f, cy - big.getTextSize() * 0.3f, big.getTextSize() * 0.12f, p);
            }
        } else {
            WidgetDesign.centredText(cv, n, b.centerX(), cy, big);
        }
        if (label) {
            TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            t.setTypeface(Typeface.create(WidgetDesign.FAMILIES[e.font], Typeface.NORMAL));
            t.setTextSize(Math.min(h * 0.18f, e.size * width));
            t.setColor(WidgetDesign.withOpacity((e.color & 0xFFFFFF) | 0xB3000000, e.opacity));
            String s = e.text.trim();
            while (t.measureText(s) > w && t.getTextSize() > 4) t.setTextSize(t.getTextSize() * 0.92f);
            WidgetDesign.centredText(cv, s, b.centerX(), b.top + bh + (h - bh) / 2, t);
        }
    }

    /** Bubble wrap: round bubbles to pop, popped ones flat and creased. Pop them all and the next tap brings them back. */
    static void bubbles(Canvas cv, WidgetDesign.Element e, RectF b) {
        int[] g = grid(e);
        float cw = b.width() / g[0], ch = b.height() / g[1], r = Math.min(cw, ch) * 0.42f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int row = 0; row < g[1]; row++) {
            for (int k = 0; k < g[0]; k++) {
                int i = row * g[0] + k;
                float cx = b.left + cw * (k + 0.5f), cy = b.top + ch * (row + 0.5f);
                boolean popped = (e.state & (1 << i)) != 0;
                if (popped) {
                    p.setShader(null);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(WidgetDesign.withOpacity((e.fill & 0xFFFFFF) | 0x33000000, e.opacity));
                    cv.drawCircle(cx, cy, r * 0.95f, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(Math.max(1, r * 0.06f));
                    p.setColor(WidgetDesign.withOpacity((e.color & 0xFFFFFF) | 0x66000000, e.opacity));
                    Path crease = new Path();
                    crease.moveTo(cx - r * 0.5f, cy - r * 0.2f);
                    crease.lineTo(cx - r * 0.1f, cy + r * 0.15f);
                    crease.lineTo(cx + r * 0.2f, cy - r * 0.25f);
                    crease.lineTo(cx + r * 0.5f, cy + r * 0.2f);
                    cv.drawPath(crease, p);
                    p.setStyle(Paint.Style.FILL);
                } else {
                    p.setStyle(Paint.Style.FILL);
                    p.setShadowLayer(r * 0.12f, 0, r * 0.08f, WidgetDesign.withOpacity(0x40000000, e.opacity));
                    p.setShader(new RadialGradient(cx - r * 0.35f, cy - r * 0.35f, r * 1.4f, WidgetDesign.withOpacity(0xE6FFFFFF, e.opacity),
                            WidgetDesign.withOpacity(e.fill, e.opacity), Shader.TileMode.CLAMP));
                    cv.drawCircle(cx, cy, r, p);
                    p.setShader(null);
                    p.clearShadowLayer();
                    p.setColor(WidgetDesign.withOpacity(0xCCFFFFFF, e.opacity));
                    cv.drawOval(cx - r * 0.55f, cy - r * 0.62f, cx - r * 0.1f, cy - r * 0.3f, p);
                }
            }
        }
    }
}
