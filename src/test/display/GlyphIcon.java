package test.display;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Icons drawn from dots and rounded strokes. Every shape is mirror-symmetric. */
final class GlyphIcon extends View {
    static final int PLAY = 0, BACK10 = 1, FWD10 = 2, CC = 3, SETTINGS = 4, STATS = 5, OPEN = 6,
            STOP = 7, BACK = 8, NEXT = 9, CHECK = 10, PREV_PAGE = 11, NEXT_PAGE = 12, PHOTO = 13, DOC = 14,
            WRITE = 15, PEN = 16, HIGHLIGHT = 17, UNDO = 18, REDO = 19, SAVE = 20, BULLETS = 21, NUMBERS = 22,
            CLEAR = 23, TEXT = 24, ALIGN_LEFT = 25, ALIGN_CENTER = 26, ALIGN_RIGHT = 27, CHECKLIST = 28,
            INDENT = 29, OUTDENT = 30, CLEAR_FORMAT = 31, KEYBOARD = 32, OUTLINE = 33, MONITOR = 34,
            TABLE = 35, PAGE_BREAK = 36, ROTATE = 37, CROP = 38, ADD = 39, FILTER = 40;
    static final int DECO_NONE = 0, DECO_UNDERLINE = 1, DECO_STRIKE = 2, DECO_BAR = 3;
    private String text = "";
    private int deco;
    private int barColor = Ui.WHITE;
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final int type;
    private final float scale;
    private float morph;
    private ValueAnimator morphAnimator;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotsOn = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF box = new RectF();

    /** @param scale icon size as a share of the view's shorter side */
    GlyphIcon(Context c, int type, boolean glass, float scale) {
        super(c);
        this.type = type;
        this.scale = scale;
        if (glass) setBackground(new Ui.Glass(-1, Ui.GLASS));
        fill.setColor(Ui.WHITE);
        stroke.setColor(Ui.WHITE);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        dotsOn.setColor(Ui.WHITE);
    }

    /** A dot-matrix letter button, optionally underlined, struck through or with a colour bar. */
    static GlyphIcon label(Context c, String text, int deco) {
        GlyphIcon g = new GlyphIcon(c, TEXT, false, 0.5f);
        g.text = text;
        g.deco = deco;
        return g;
    }

    void setBarColor(int color) {
        barColor = color;
        invalidate();
    }

    void setColor(int color) {
        fill.setColor(color);
        stroke.setColor(color);
        dotsOn.setColor(color);
        invalidate();
    }

    /** 0 shows play, 1 shows pause. */
    void animateMorph(float target) {
        if (morphAnimator != null) morphAnimator.cancel();
        morphAnimator = ValueAnimator.ofFloat(morph, target);
        morphAnimator.setDuration(320);
        morphAnimator.setInterpolator(Ui.EASE);
        morphAnimator.addUpdateListener(a -> {
            morph = (float) a.getAnimatedValue();
            invalidate();
        });
        morphAnimator.start();
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    /** The one dot size every icon uses. */
    private static float dot(float s) { return 0.075f * s; }

    @Override
    protected void onDraw(Canvas c) {
        float s = Math.min(getWidth(), getHeight()) * scale;
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        stroke.setStrokeWidth(s * 0.09f);
        switch (type) {
            case PLAY: drawPlayPause(c, s, cx, cy); break;
            case BACK10: drawSkip(c, s, cx, cy, -1); break;
            case FWD10: drawSkip(c, s, cx, cy, 1); break;
            case CC:
                drawWord(c, "CC", cx, cy, s * 0.095f);
                break;
            case SETTINGS:
                for (int i = 0; i < 8; i++) {
                    double ang = Math.PI * 2 * i / 8;
                    c.drawCircle(cx + (float) Math.cos(ang) * 0.42f * s, cy + (float) Math.sin(ang) * 0.42f * s, dot(s), dotsOn);
                }
                c.drawCircle(cx, cy, 0.14f * s, dotsOn);
                break;
            case STATS: {
                int[] heights = {3, 5, 3};
                for (int col = 0; col < 3; col++) {
                    for (int row = 0; row < heights[col]; row++) {
                        c.drawCircle(cx + (col - 1) * 0.3f * s, cy + 0.4f * s - row * 0.2f * s, dot(s), dotsOn);
                    }
                }
                break;
            }
            case OPEN:
                for (int i = -2; i <= 2; i++) {
                    c.drawCircle(cx + i * 0.2f * s, cy, dot(s), dotsOn);
                    if (i != 0) c.drawCircle(cx, cy + i * 0.2f * s, dot(s), dotsOn);
                }
                break;
            case STOP:
                box.set(cx - 0.34f * s, cy - 0.34f * s, cx + 0.34f * s, cy + 0.34f * s);
                c.drawRoundRect(box, 0.14f * s, 0.14f * s, fill);
                break;
            case PREV_PAGE:
            case NEXT_PAGE: {
                float d = type == NEXT_PAGE ? 1 : -1;
                for (int i = 0; i < 3; i++) {
                    float f = i / 2f;
                    c.drawCircle(cx + d * (0.16f - 0.32f * f) * s, cy - 0.36f * f * s, dot(s) * 1.15f, dotsOn);
                    if (i > 0) c.drawCircle(cx + d * (0.16f - 0.32f * f) * s, cy + 0.36f * f * s, dot(s) * 1.15f, dotsOn);
                }
                break;
            }
            case PHOTO:
                frame(c, s, cx, cy, 5, 4, 0.25f);
                c.drawCircle(cx, cy - 0.1f * s, dot(s), dotsOn);
                c.drawCircle(cx - 0.12f * s, cy + 0.05f * s, dot(s), dotsOn);
                c.drawCircle(cx + 0.12f * s, cy + 0.05f * s, dot(s), dotsOn);
                c.drawCircle(cx - 0.24f * s, cy + 0.2f * s, dot(s), dotsOn);
                c.drawCircle(cx, cy + 0.2f * s, dot(s), dotsOn);
                c.drawCircle(cx + 0.24f * s, cy + 0.2f * s, dot(s), dotsOn);
                break;
            case DOC:
                frame(c, s, cx, cy, 4, 5, 0.24f);
                for (int row = -1; row <= 1; row++) {
                    c.drawCircle(cx - 0.12f * s, cy + row * 0.24f * s, dot(s), dotsOn);
                    c.drawCircle(cx + 0.12f * s, cy + row * 0.24f * s, dot(s), dotsOn);
                }
                break;
            case WRITE: {
                int[] lengths = {5, 3, 5};
                for (int row = 0; row < 3; row++) {
                    int n = lengths[row];
                    for (int i = 0; i < n; i++) {
                        c.drawCircle(cx + (i - (n - 1) / 2f) * 0.2f * s, cy + (row - 1) * 0.3f * s, dot(s), dotsOn);
                    }
                }
                break;
            }
            case PEN:
            case HIGHLIGHT: {
                boolean wide = type == HIGHLIGHT;
                for (int i = 0; i < 4; i++) {
                    float y = cy + (-0.45f + i * 0.18f) * s;
                    if (wide) {
                        c.drawCircle(cx - 0.1f * s, y, dot(s), dotsOn);
                        c.drawCircle(cx + 0.1f * s, y, dot(s), dotsOn);
                    } else {
                        c.drawCircle(cx, y, dot(s), dotsOn);
                    }
                }
                path.reset();
                if (wide) {
                    box.set(cx - 0.18f * s, cy + 0.26f * s, cx + 0.18f * s, cy + 0.42f * s);
                    c.drawRoundRect(box, 0.05f * s, 0.05f * s, fill);
                } else {
                    path.moveTo(cx - 0.12f * s, cy + 0.24f * s);
                    path.lineTo(cx + 0.12f * s, cy + 0.24f * s);
                    path.lineTo(cx, cy + 0.5f * s);
                    path.close();
                    c.drawPath(path, fill);
                }
                break;
            }
            case UNDO:
            case REDO: {
                c.save();
                if (type == UNDO) c.scale(-1, 1, cx, cy);
                float r = 0.4f * s, oy = cy + 0.12f * s;
                for (int i = 0; i < 7; i++) {
                    double ang = Math.PI + Math.PI * i / 6;
                    if (i == 6) break;
                    c.drawCircle(cx + (float) Math.cos(ang) * r, oy + (float) Math.sin(ang) * r, dot(s), dotsOn);
                }
                path.reset();
                path.moveTo(cx + r, oy + 0.2f * s);
                path.lineTo(cx + r - 0.15f * s, oy - 0.04f * s);
                path.lineTo(cx + r + 0.15f * s, oy - 0.04f * s);
                path.close();
                c.drawPath(path, fill);
                c.restore();
                break;
            }
            case SAVE:
                for (int i = 0; i < 3; i++) c.drawCircle(cx, cy + (-0.45f + i * 0.18f) * s, dot(s), dotsOn);
                path.reset();
                path.moveTo(cx - 0.18f * s, cy + 0.06f * s);
                path.lineTo(cx + 0.18f * s, cy + 0.06f * s);
                path.lineTo(cx, cy + 0.28f * s);
                path.close();
                c.drawPath(path, fill);
                for (int i = -2; i <= 2; i++) c.drawCircle(cx + i * 0.2f * s, cy + 0.45f * s, dot(s), dotsOn);
                break;
            case BULLETS:
            case NUMBERS:
                for (int row = -1; row <= 1; row++) {
                    float y = cy + row * 0.32f * s;
                    if (type == BULLETS) {
                        c.drawCircle(cx - 0.4f * s, y, dot(s) * 1.4f, dotsOn);
                    } else {
                        String n = String.valueOf(row + 2);
                        float cell = 0.04f * s;
                        DotFont.draw(c, n, cx - 0.4f * s - DotFont.width(n, cell) / 2, y - 3.5f * cell, cell, dotsOn, null);
                    }
                    for (int i = 0; i < 3; i++) c.drawCircle(cx + (-0.1f + i * 0.2f) * s, y, dot(s), dotsOn);
                }
                break;
            case TEXT: {
                float cell = 0.13f * s;
                float w = DotFont.width(text, cell), top = cy - 3.5f * cell - (deco == DECO_NONE || deco == DECO_STRIKE ? 0 : 0.1f * s);
                DotFont.draw(c, text, cx - w / 2, top, cell, dotsOn, null);
                if (deco == DECO_STRIKE) {
                    for (int i = -2; i <= 2; i++) c.drawCircle(cx + i * 0.14f * s, cy, dot(s) * 0.9f, dotsOn);
                } else if (deco == DECO_UNDERLINE) {
                    for (int i = -2; i <= 2; i++) c.drawCircle(cx + i * 0.14f * s, cy + 0.5f * s, dot(s) * 0.9f, dotsOn);
                } else if (deco == DECO_BAR) {
                    barPaint.setColor(barColor);
                    box.set(cx - 0.36f * s, cy + 0.42f * s, cx + 0.36f * s, cy + 0.56f * s);
                    c.drawRoundRect(box, 0.07f * s, 0.07f * s, barPaint);
                }
                break;
            }
            case ALIGN_LEFT:
            case ALIGN_CENTER:
            case ALIGN_RIGHT: {
                int[] lengths = {5, 3, 5, 3};
                for (int row = 0; row < 4; row++) {
                    int n = lengths[row];
                    float startX = type == ALIGN_LEFT ? -0.4f : type == ALIGN_RIGHT ? 0.4f - (n - 1) * 0.2f : -(n - 1) * 0.1f;
                    for (int i = 0; i < n; i++) c.drawCircle(cx + (startX + i * 0.2f) * s, cy + (-0.3f + row * 0.2f) * s, dot(s), dotsOn);
                }
                break;
            }
            case CHECKLIST:
                for (int row = 0; row < 2; row++) {
                    float y = cy + (row == 0 ? -0.22f : 0.22f) * s;
                    box.set(cx - 0.5f * s, y - 0.13f * s, cx - 0.24f * s, y + 0.13f * s);
                    stroke.setStrokeWidth(s * 0.06f);
                    c.drawRoundRect(box, 0.05f * s, 0.05f * s, stroke);
                    for (int i = 0; i < 3; i++) c.drawCircle(cx + (-0.05f + i * 0.2f) * s, y, dot(s), dotsOn);
                }
                break;
            case INDENT:
            case OUTDENT: {
                for (int row = 0; row < 4; row++) {
                    boolean shortRow = row == 1 || row == 2;
                    for (int i = shortRow ? 2 : 0; i < 5; i++) c.drawCircle(cx + (-0.4f + i * 0.2f) * s, cy + (-0.3f + row * 0.2f) * s, dot(s), dotsOn);
                }
                float d = type == INDENT ? 1 : -1, ax = cx - 0.38f * s;
                path.reset();
                path.moveTo(ax + d * 0.1f * s, cy);
                path.lineTo(ax - d * 0.08f * s, cy - 0.12f * s);
                path.lineTo(ax - d * 0.08f * s, cy + 0.12f * s);
                path.close();
                c.drawPath(path, fill);
                break;
            }
            case CLEAR_FORMAT: {
                float cell = 0.12f * s;
                DotFont.draw(c, "T", cx - DotFont.width("T", cell) / 2, cy - 3.5f * cell, cell, dotsOn, null);
                stroke.setStrokeWidth(s * 0.08f);
                stroke.setColor(Ui.RED);
                c.drawLine(cx - 0.42f * s, cy + 0.42f * s, cx + 0.42f * s, cy - 0.42f * s, stroke);
                stroke.setColor(dotsOn.getColor());
                break;
            }
            case KEYBOARD:
                frame(c, s, cx, cy, 6, 4, 0.2f);
                for (int i = 0; i < 3; i++) c.drawCircle(cx + (i - 1) * 0.2f * s, cy + 0.1f * s, dot(s), dotsOn);
                c.drawCircle(cx - 0.1f * s, cy - 0.1f * s, dot(s), dotsOn);
                c.drawCircle(cx + 0.1f * s, cy - 0.1f * s, dot(s), dotsOn);
                break;
            case OUTLINE: {
                float[] offsets = {0, 0.2f, 0.2f, 0};
                for (int row = 0; row < 4; row++) {
                    for (int i = 0; i < 4; i++) {
                        c.drawCircle(cx + (-0.35f + offsets[row] + i * 0.18f) * s, cy + (-0.3f + row * 0.2f) * s, dot(s), dotsOn);
                    }
                }
                break;
            }
            case ROTATE: {
                // Three quarters of a ring of dots, ending in an arrow head at the top.
                float r = 0.36f * s;
                for (int i = 0; i <= 9; i++) {
                    double ang = -Math.PI / 2 + Math.PI * 0.18 + i * (Math.PI * 1.5 / 9);
                    c.drawCircle(cx + (float) Math.cos(ang) * r, cy + (float) Math.sin(ang) * r, dot(s), dotsOn);
                }
                float ax = cx + (float) Math.cos(-Math.PI / 2 + Math.PI * 0.18) * r, ay = cy + (float) Math.sin(-Math.PI / 2 + Math.PI * 0.18) * r;
                path.reset();
                path.moveTo(ax - 0.2f * s, ay);
                path.lineTo(ax + 0.04f * s, ay - 0.16f * s);
                path.lineTo(ax + 0.04f * s, ay + 0.16f * s);
                path.close();
                c.drawPath(path, fill);
                break;
            }
            case CROP:
                // Two L-shaped corners, turned half a turn from each other.
                for (int i = 0; i < 6; i++) {
                    float t = -0.45f + i * 0.15f;
                    c.drawCircle(cx - 0.3f * s, cy + Math.min(t, 0.3f) * s, dot(s), dotsOn);
                    c.drawCircle(cx + Math.max(-0.3f, -t) * s, cy + 0.3f * s, dot(s), dotsOn);
                    c.drawCircle(cx + 0.3f * s, cy - Math.min(t, 0.3f) * s, dot(s), dotsOn);
                    c.drawCircle(cx - Math.max(-0.3f, -t) * s, cy - 0.3f * s, dot(s), dotsOn);
                }
                break;
            case ADD:
                for (int i = -2; i <= 2; i++) {
                    c.drawCircle(cx + i * 0.18f * s, cy, dot(s), dotsOn);
                    if (i != 0) c.drawCircle(cx, cy + i * 0.18f * s, dot(s), dotsOn);
                }
                break;
            case FILTER: {
                // A ring with its left half filled in.
                float r = 0.38f * s;
                for (int i = 0; i < 14; i++) {
                    double ang = i * Math.PI * 2 / 14;
                    c.drawCircle(cx + (float) Math.cos(ang) * r, cy + (float) Math.sin(ang) * r, dot(s), dotsOn);
                }
                for (int gx = -2; gx <= 0; gx++) {
                    for (int gy = -2; gy <= 2; gy++) {
                        float px = gx * 0.13f, py = gy * 0.13f;
                        if (px * px + py * py < 0.26f * 0.26f) c.drawCircle(cx + px * s, cy + py * s, dot(s), dotsOn);
                    }
                }
                break;
            }
            case TABLE:
                for (int i = 0; i < 5; i++) {
                    for (int j = 0; j < 5; j++) {
                        if (i % 2 == 0 || j % 2 == 0) c.drawCircle(cx + (i - 2) * 0.19f * s, cy + (j - 2) * 0.19f * s, dot(s), dotsOn);
                    }
                }
                break;
            case PAGE_BREAK:
                for (int side = -1; side <= 1; side += 2) {
                    for (int i = 0; i < 4; i++) c.drawCircle(cx + (i - 1.5f) * 0.2f * s, cy + side * 0.22f * s, dot(s), dotsOn);
                    c.drawCircle(cx - 0.3f * s, cy + side * 0.4f * s, dot(s), dotsOn);
                    c.drawCircle(cx + 0.3f * s, cy + side * 0.4f * s, dot(s), dotsOn);
                    c.drawCircle(cx + side * 0.1f * s, cy, dot(s) * 0.7f, dotsOn);
                }
                break;
            case MONITOR:
                frame(c, s, cx, cy - 0.1f * s, 6, 4, 0.19f);
                c.drawCircle(cx, cy + 0.32f * s, dot(s), dotsOn);
                for (int i = -1; i <= 1; i++) c.drawCircle(cx + i * 0.16f * s, cy + 0.48f * s, dot(s), dotsOn);
                break;
            case CLEAR:
                for (int i = -2; i <= 2; i++) {
                    c.drawCircle(cx + i * 0.15f * s, cy + i * 0.15f * s, dot(s), dotsOn);
                    if (i != 0) c.drawCircle(cx + i * 0.15f * s, cy - i * 0.15f * s, dot(s), dotsOn);
                }
                break;
            case BACK:
            case NEXT: {
                float d = type == NEXT ? 1 : -1;
                path.reset();
                path.moveTo(cx - d * 0.14f * s, cy - 0.3f * s);
                path.lineTo(cx + d * 0.14f * s, cy);
                path.lineTo(cx - d * 0.14f * s, cy + 0.3f * s);
                c.drawPath(path, stroke);
                break;
            }
            case CHECK:
                path.reset();
                path.moveTo(cx - 0.32f * s, cy + 0.02f * s);
                path.lineTo(cx - 0.08f * s, cy + 0.24f * s);
                path.lineTo(cx + 0.32f * s, cy - 0.2f * s);
                c.drawPath(path, stroke);
                break;
            default:
                break;
        }
    }

    /** Play is a triangle split in two halves; each half slides into one pause bar. */
    private void drawPlayPause(Canvas c, float s, float cx, float cy) {
        float t = morph;
        float left = cx - 0.38f * s, right = cx + 0.46f * s, mid = (left + right) / 2;
        float top = cy - 0.5f * s, bottom = cy + 0.5f * s;
        float bt = cy - 0.44f * s, bb = cy + 0.44f * s;
        float[] a = {
                lerp(left, cx - 0.4f * s, t), lerp(top, bt, t),
                lerp(mid, cx - 0.12f * s, t), lerp(cy - 0.25f * s, bt, t),
                lerp(mid, cx - 0.12f * s, t), lerp(cy + 0.25f * s, bb, t),
                lerp(left, cx - 0.4f * s, t), lerp(bottom, bb, t)};
        float[] b = {
                lerp(mid, cx + 0.12f * s, t), lerp(cy - 0.25f * s, bt, t),
                lerp(right, cx + 0.4f * s, t), lerp(cy, bt, t),
                lerp(right, cx + 0.4f * s, t), lerp(cy, bb, t),
                lerp(mid, cx + 0.12f * s, t), lerp(cy + 0.25f * s, bb, t)};
        fill.setPathEffect(new CornerPathEffect(s * 0.08f));
        if (t < 0.02f) {
            path.reset();
            path.moveTo(left, top);
            path.lineTo(right, cy);
            path.lineTo(left, bottom);
            path.close();
            c.drawPath(path, fill);
        } else {
            // Mid-morph the halves meet edge to edge; rounding there would show a seam.
            if (t < 0.98f) fill.setPathEffect(null);
            for (float[] p : new float[][] {a, b}) {
                path.reset();
                path.moveTo(p[0], p[1]);
                path.lineTo(p[2], p[3]);
                path.lineTo(p[4], p[5]);
                path.lineTo(p[6], p[7]);
                path.close();
                c.drawPath(path, fill);
            }
        }
        fill.setPathEffect(null);
    }

    /** A ring of dots open at the top, with an arrow there; back is the exact mirror of forward. */
    private void drawSkip(Canvas c, float s, float cx, float cy, int dir) {
        float r = 0.56f * s;
        int n = 11;
        double start = Math.toRadians(-60), end = Math.toRadians(240);
        for (int i = 0; i < n; i++) {
            double ang = start + (end - start) * i / (n - 1);
            c.drawCircle(cx + (float) Math.cos(ang) * r, cy + (float) Math.sin(ang) * r, dot(s), dotsOn);
        }
        float y = cy - r;
        path.reset();
        path.moveTo(cx + dir * 0.17f * s, y);
        path.lineTo(cx - dir * 0.09f * s, y - 0.15f * s);
        path.lineTo(cx - dir * 0.09f * s, y + 0.15f * s);
        path.close();
        fill.setPathEffect(new CornerPathEffect(s * 0.04f));
        c.drawPath(path, fill);
        fill.setPathEffect(null);
        drawWord(c, "10", cx, cy, s * 0.07f);
    }

    /** A rectangle outlined with dots: columns x rows, centred. */
    private void frame(Canvas c, float s, float cx, float cy, int cols, int rows, float step) {
        for (int i = 0; i < cols; i++) {
            for (int j = 0; j < rows; j++) {
                if (i != 0 && j != 0 && i != cols - 1 && j != rows - 1) continue;
                c.drawCircle(cx + (i - (cols - 1) / 2f) * step * s, cy + (j - (rows - 1) / 2f) * step * s, dot(s), dotsOn);
            }
        }
    }

    private void drawWord(Canvas c, String word, float cx, float cy, float cell) {
        DotFont.draw(c, word, cx - DotFont.width(word, cell) / 2, cy - 3.5f * cell, cell, dotsOn, null);
    }
}
