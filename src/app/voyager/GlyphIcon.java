package app.voyager;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Icons drawn as fine ivory lines with an ochre accent line in each, like an engraved
 * instrument. Sizes are in units of s, the icon's size; most shapes fit within ±0.45 s.
 */
final class GlyphIcon extends View {
    static final int PLAY = 0, BACK10 = 1, FWD10 = 2, CC = 3, SETTINGS = 4, STATS = 5, OPEN = 6,
            STOP = 7, BACK = 8, NEXT = 9, CHECK = 10, PREV_PAGE = 11, NEXT_PAGE = 12, PHOTO = 13, DOC = 14,
            WRITE = 15, PEN = 16, HIGHLIGHT = 17, UNDO = 18, REDO = 19, SAVE = 20, BULLETS = 21, NUMBERS = 22,
            CLEAR = 23, TEXT = 24, ALIGN_LEFT = 25, ALIGN_CENTER = 26, ALIGN_RIGHT = 27, CHECKLIST = 28,
            INDENT = 29, OUTDENT = 30, CLEAR_FORMAT = 31, KEYBOARD = 32, OUTLINE = 33, MONITOR = 34,
            TABLE = 35, PAGE_BREAK = 36, ROTATE = 37, CROP = 38, ADD = 39, FILTER = 40, PAGES = 41, DOTS = 42,
            CALENDAR = 43, NOTE = 44, BRUSH = 45, ERASER = 46, SHAPES = 47, SEARCH = 48, PIN = 49,
            LAYERS = 50, FILL = 51, PICKER = 52, EYE = 53, FOLDER = 54, STAR = 55, GRID = 56, LIST = 57,
            SHARE = 58, FILES = 59, AUDIO = 60, ARCHIVE = 61, CLOCK = 62, HOME = 63, MORE = 64,
            LOCK = 65, UNLOCK = 66, COPY = 67, DELETE = 68, FULLSCREEN = 69, ADD_PAGE = 70, HIDDEN = 71;
    /** How many icons there are, for tests that draw them all. */
    static final int COUNT = 72;
    static final int DECO_NONE = 0, DECO_UNDERLINE = 1, DECO_STRIKE = 2, DECO_BAR = 3;
    private String text = "";
    private int deco;
    private int barColor = Ui.WHITE;

    private int type;
    private final float scale;
    private float morph;
    private ValueAnimator morphAnimator;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accent = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF box = new RectF();
    private float s, cx, cy;

    /** @param scale icon size as a share of the view's shorter side */
    GlyphIcon(Context c, int type, boolean glass, float scale) {
        super(c);
        this.type = type;
        this.scale = scale;
        if (glass) setBackground(new Ui.Glass(-1, Ui.GLASS));
        for (Paint p : new Paint[] {line, accent}) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }
        line.setColor(Ui.WHITE);
        accent.setColor(Ui.OCHRE);
        fill.setColor(Ui.WHITE);
    }

    /** A letter button (B, I, H1…), optionally underlined, struck through or with a colour bar. */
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

    /** Changes the icon drawn, such as the list and grid switch. */
    void setType(int t) {
        type = t;
        invalidate();
    }

    void setColor(int color) {
        line.setColor(color);
        fill.setColor(color);
        invalidate();
    }

    /** The colour of the fine accent lines, ochre unless set. */
    void setAccent(int color) {
        accent.setColor(color);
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

    // ---------------------------------------------------------------- drawing helpers, in units of s

    private float X(float u) { return cx + u * s; }
    private float Y(float u) { return cy + u * s; }

    private void ln(Canvas c, float x1, float y1, float x2, float y2) { c.drawLine(X(x1), Y(y1), X(x2), Y(y2), line); }
    private void acc(Canvas c, float x1, float y1, float x2, float y2) { c.drawLine(X(x1), Y(y1), X(x2), Y(y2), accent); }

    private void rect(Canvas c, float l, float t, float r, float b, float radius, Paint p) {
        box.set(X(l), Y(t), X(r), Y(b));
        c.drawRoundRect(box, radius * s, radius * s, p);
    }

    private void ring(Canvas c, float x, float y, float r, Paint p) { c.drawCircle(X(x), Y(y), r * s, p); }

    private void dot(Canvas c, float x, float y, float r, int color) {
        fill.setColor(color);
        c.drawCircle(X(x), Y(y), r * s, fill);
        fill.setColor(line.getColor());
    }

    private void poly(Canvas c, Paint p, boolean close, float... pts) {
        path.reset();
        path.moveTo(X(pts[0]), Y(pts[1]));
        for (int i = 2; i + 1 < pts.length; i += 2) path.lineTo(X(pts[i]), Y(pts[i + 1]));
        if (close) path.close();
        c.drawPath(path, p);
    }

    /** An arc of a circle centred at (x, y), angles in degrees clockwise from 3 o'clock. */
    private void arc(Canvas c, float x, float y, float r, float start, float sweep, Paint p) {
        box.set(X(x - r), Y(y - r), X(x + r), Y(y + r));
        c.drawArc(box, start, sweep, false, p);
    }

    /** An arrowhead at (x, y) pointing at angle degrees. */
    private void head(Canvas c, float x, float y, float angle, float size) {
        double a = Math.toRadians(angle);
        float bx = (float) Math.cos(a), by = (float) Math.sin(a);
        float px = -by, py = bx;
        poly(c, line, false, x - bx * size + px * size * 0.75f, y - by * size + py * size * 0.75f, x, y,
                x - bx * size - px * size * 0.75f, y - by * size - py * size * 0.75f);
    }

    private void word(Canvas c, String w, float x, float y, float height, Paint color) {
        float cell = height * s / 7f;
        Lettering.draw(c, w, X(x) - Lettering.width(w, cell) / 2, Y(y) - 3.5f * cell, cell, color, false);
    }

    @Override
    protected void onDraw(Canvas c) {
        s = Math.min(getWidth(), getHeight()) * scale;
        cx = getWidth() / 2f;
        cy = getHeight() / 2f;
        line.setStrokeWidth(Math.max(1.2f, s * 0.075f));
        accent.setStrokeWidth(Math.max(1f, s * 0.04f));
        fill.setColor(line.getColor());
        switch (type) {
            case PLAY: playPause(c); break;
            case BACK10: skip(c, -1); break;
            case FWD10: skip(c, 1); break;
            case CC:
                rect(c, -0.46f, -0.32f, 0.46f, 0.32f, 0.1f, line);
                acc(c, -0.3f, 0.2f, 0.3f, 0.2f);
                word(c, "CC", 0, -0.04f, 0.36f, line);
                break;
            case SETTINGS:
                // Three sliders with their knobs at different places.
                for (int i = 0; i < 3; i++) {
                    float y = -0.3f + i * 0.3f, k = new float[] {0.18f, -0.2f, 0.06f}[i];
                    ln(c, -0.44f, y, k - 0.1f, y);
                    acc(c, k + 0.1f, y, 0.44f, y);
                    ring(c, k, y, 0.1f, line);
                }
                break;
            case STATS:
                ln(c, -0.44f, 0.4f, 0.44f, 0.4f);
                ln(c, -0.26f, 0.4f, -0.26f, 0.05f);
                ln(c, 0, 0.4f, 0, -0.38f);
                ln(c, 0.26f, 0.4f, 0.26f, -0.12f);
                acc(c, -0.4f, -0.05f, -0.1f, -0.25f);
                acc(c, -0.1f, -0.25f, 0.38f, -0.42f);
                break;
            case OPEN:
                poly(c, line, true, -0.44f, -0.3f, -0.14f, -0.3f, -0.04f, -0.18f, 0.44f, -0.18f, 0.44f, 0.34f, -0.44f, 0.34f);
                acc(c, -0.32f, -0.04f, 0.32f, -0.04f);
                break;
            case STOP:
                rect(c, -0.32f, -0.32f, 0.32f, 0.32f, 0.08f, line);
                rect(c, -0.14f, -0.14f, 0.14f, 0.14f, 0.03f, accent);
                break;
            case BACK: poly(c, line, false, 0.12f, -0.32f, -0.2f, 0, 0.12f, 0.32f); break;
            case NEXT: poly(c, line, false, -0.12f, -0.32f, 0.2f, 0, -0.12f, 0.32f); break;
            case PREV_PAGE:
                poly(c, line, false, 0.18f, -0.3f, -0.12f, 0, 0.18f, 0.3f);
                acc(c, -0.3f, -0.3f, -0.3f, 0.3f);
                break;
            case NEXT_PAGE:
                poly(c, line, false, -0.18f, -0.3f, 0.12f, 0, -0.18f, 0.3f);
                acc(c, 0.3f, -0.3f, 0.3f, 0.3f);
                break;
            case CHECK: poly(c, line, false, -0.34f, 0.02f, -0.1f, 0.26f, 0.36f, -0.24f); break;
            case PHOTO:
                rect(c, -0.46f, -0.36f, 0.46f, 0.36f, 0.08f, line);
                poly(c, line, false, -0.34f, 0.24f, -0.1f, -0.04f, 0.06f, 0.12f, 0.16f, 0.02f, 0.34f, 0.24f);
                ring(c, 0.2f, -0.17f, 0.07f, accent);
                break;
            case DOC:
                poly(c, line, true, -0.32f, -0.46f, 0.12f, -0.46f, 0.32f, -0.26f, 0.32f, 0.46f, -0.32f, 0.46f);
                poly(c, accent, false, 0.12f, -0.46f, 0.12f, -0.26f, 0.32f, -0.26f);
                for (int i = 0; i < 3; i++) acc(c, -0.18f, -0.06f + i * 0.16f, i == 2 ? 0.04f : 0.18f, -0.06f + i * 0.16f);
                break;
            case PAGES:
                // Two pages, one behind the other, with arrows between: arranging pages.
                rect(c, -0.42f, -0.4f, 0.02f, 0.2f, 0.05f, accent);
                rect(c, -0.16f, -0.2f, 0.36f, 0.44f, 0.05f, line);
                acc(c, -0.04f, 0.02f, 0.24f, 0.02f);
                acc(c, -0.04f, 0.14f, 0.24f, 0.14f);
                acc(c, -0.04f, 0.26f, 0.14f, 0.26f);
                arc(c, 0.26f, -0.26f, 0.16f, 180, 90, line);
                head(c, 0.42f, -0.26f, 90, 0.07f);
                break;
            case WRITE:
                poly(c, line, true, -0.36f, -0.44f, 0.16f, -0.44f, 0.16f, 0.44f, -0.36f, 0.44f);
                for (int i = 0; i < 4; i++) acc(c, -0.24f, -0.26f + i * 0.16f, 0.04f, -0.26f + i * 0.16f);
                poly(c, line, false, 0.42f, -0.3f, 0.42f, 0.22f, 0.32f, 0.4f, 0.22f, 0.22f, 0.22f, -0.3f);
                break;
            case PEN:
                poly(c, line, true, 0.22f, -0.42f, 0.42f, -0.22f, -0.2f, 0.4f, -0.44f, 0.44f, -0.4f, 0.2f);
                acc(c, 0.1f, -0.3f, 0.3f, -0.1f);
                acc(c, -0.36f, 0.36f, -0.28f, 0.28f);
                break;
            case HIGHLIGHT:
                poly(c, line, true, 0.18f, -0.44f, 0.4f, -0.22f, -0.04f, 0.22f, -0.26f, 0.0f);
                poly(c, line, false, -0.26f, 0.0f, -0.3f, 0.18f, -0.14f, 0.18f, -0.04f, 0.22f);
                accent.setStrokeWidth(Math.max(1f, s * 0.1f));
                acc(c, -0.44f, 0.4f, 0.44f, 0.4f);
                accent.setStrokeWidth(Math.max(1f, s * 0.04f));
                break;
            case UNDO:
            case REDO: {
                float d = type == UNDO ? 1 : -1;
                path.reset();
                path.moveTo(X(-0.34f * d), Y(-0.12f));
                path.lineTo(X(0.12f * d), Y(-0.12f));
                path.quadTo(X(0.4f * d), Y(-0.12f), X(0.4f * d), Y(0.12f));
                path.quadTo(X(0.4f * d), Y(0.36f), X(0.12f * d), Y(0.36f));
                c.drawPath(path, line);
                head(c, -0.38f * d, -0.12f, type == UNDO ? 180 : 0, 0.16f);
                acc(c, -0.06f * d, 0.36f, -0.22f * d, 0.36f);
                break;
            }
            case SAVE:
                ln(c, 0, -0.44f, 0, 0.12f);
                head(c, 0, 0.14f, 90, 0.18f);
                poly(c, line, false, -0.42f, 0.12f, -0.42f, 0.42f, 0.42f, 0.42f, 0.42f, 0.12f);
                acc(c, -0.24f, 0.3f, 0.24f, 0.3f);
                break;
            case BULLETS:
            case NUMBERS:
                for (int i = 0; i < 3; i++) {
                    float y = -0.3f + i * 0.3f;
                    if (type == BULLETS) dot(c, -0.34f, y, 0.06f, Ui.OCHRE);
                    else word(c, String.valueOf(i + 1), -0.34f, y, 0.26f, accent);
                    ln(c, -0.14f, y, 0.42f, y);
                }
                break;
            case CLEAR:
                ln(c, -0.28f, -0.28f, 0.28f, 0.28f);
                ln(c, 0.28f, -0.28f, -0.28f, 0.28f);
                break;
            case TEXT: {
                boolean lowered = deco == DECO_UNDERLINE || deco == DECO_BAR;
                word(c, text, 0, lowered ? -0.08f : 0, 0.62f, line);
                if (deco == DECO_STRIKE) {
                    accent.setColor(line.getColor());
                    acc(c, -0.34f, 0, 0.34f, 0);
                    accent.setColor(Ui.OCHRE);
                } else if (deco == DECO_UNDERLINE) {
                    acc(c, -0.3f, 0.36f, 0.3f, 0.36f);
                } else if (deco == DECO_BAR) {
                    fill.setColor(barColor);
                    rect(c, -0.36f, 0.32f, 0.36f, 0.44f, 0.05f, fill);
                    fill.setColor(line.getColor());
                }
                break;
            }
            case ALIGN_LEFT:
            case ALIGN_CENTER:
            case ALIGN_RIGHT: {
                float[] widths = {0.84f, 0.52f, 0.84f, 0.52f};
                for (int i = 0; i < 4; i++) {
                    float w = widths[i], y = -0.33f + i * 0.22f;
                    float l = type == ALIGN_LEFT ? -0.42f : type == ALIGN_RIGHT ? 0.42f - w : -w / 2;
                    if (i % 2 == 0) ln(c, l, y, l + w, y);
                    else acc(c, l, y, l + w, y);
                }
                break;
            }
            case CHECKLIST:
                for (int i = 0; i < 2; i++) {
                    float y = -0.2f + i * 0.42f;
                    rect(c, -0.44f, y - 0.13f, -0.18f, y + 0.13f, 0.04f, line);
                    if (i == 0) poly(c, accent, false, -0.39f, y, -0.32f, y + 0.07f, -0.22f, y - 0.07f);
                    ln(c, -0.04f, y, 0.44f, y);
                }
                break;
            case INDENT:
            case OUTDENT: {
                for (int i = 0; i < 4; i++) {
                    float y = -0.33f + i * 0.22f;
                    if (i == 0 || i == 3) ln(c, -0.42f, y, 0.42f, y);
                    else acc(c, 0, y, 0.42f, y);
                }
                float d = type == INDENT ? 1 : -1;
                poly(c, line, false, d > 0 ? -0.42f : -0.18f, -0.18f, d > 0 ? -0.18f : -0.42f, 0, d > 0 ? -0.42f : -0.18f, 0.18f);
                break;
            }
            case CLEAR_FORMAT:
                ln(c, -0.3f, -0.34f, 0.3f, -0.34f);
                ln(c, 0, -0.34f, 0, 0.34f);
                acc(c, -0.36f, 0.36f, 0.36f, -0.36f);
                break;
            case KEYBOARD:
                rect(c, -0.46f, -0.3f, 0.46f, 0.3f, 0.08f, line);
                for (int i = 0; i < 4; i++) dot(c, -0.27f + i * 0.18f, -0.1f, 0.035f, Ui.OCHRE);
                acc(c, -0.22f, 0.12f, 0.22f, 0.12f);
                break;
            case OUTLINE:
                ln(c, -0.42f, -0.32f, 0.3f, -0.32f);
                acc(c, -0.3f, -0.32f, -0.3f, 0.3f);
                acc(c, -0.3f, 0, -0.16f, 0);
                acc(c, -0.3f, 0.3f, -0.16f, 0.3f);
                ln(c, -0.08f, 0, 0.42f, 0);
                ln(c, -0.08f, 0.3f, 0.32f, 0.3f);
                break;
            case MONITOR:
                rect(c, -0.46f, -0.36f, 0.46f, 0.22f, 0.06f, line);
                acc(c, -0.32f, -0.22f, -0.12f, -0.22f);
                ln(c, 0, 0.22f, 0, 0.38f);
                ln(c, -0.22f, 0.4f, 0.22f, 0.4f);
                break;
            case TABLE:
                rect(c, -0.44f, -0.36f, 0.44f, 0.36f, 0.06f, line);
                acc(c, -0.44f, -0.12f, 0.44f, -0.12f);
                acc(c, -0.44f, 0.12f, 0.44f, 0.12f);
                acc(c, -0.14f, -0.36f, -0.14f, 0.36f);
                acc(c, 0.14f, -0.36f, 0.14f, 0.36f);
                break;
            case PAGE_BREAK:
                poly(c, line, false, -0.32f, -0.46f, -0.32f, -0.14f, 0.32f, -0.14f, 0.32f, -0.46f);
                poly(c, line, false, -0.32f, 0.46f, -0.32f, 0.14f, 0.32f, 0.14f, 0.32f, 0.46f);
                for (int i = 0; i < 4; i++) acc(c, -0.44f + i * 0.25f, 0, -0.34f + i * 0.25f, 0);
                break;
            case ROTATE:
                arc(c, 0, 0.02f, 0.34f, -60, 290, line);
                head(c, 0.17f, -0.28f, -30, 0.15f);
                dot(c, 0, 0.02f, 0.05f, Ui.OCHRE);
                break;
            case CROP:
                poly(c, line, false, -0.24f, -0.46f, -0.24f, 0.24f, 0.46f, 0.24f);
                poly(c, line, false, -0.46f, -0.24f, 0.24f, -0.24f, 0.24f, 0.46f);
                acc(c, -0.1f, 0.1f, 0.1f, -0.1f);
                break;
            case DOTS:
                // Four dots in a square: the menu of everything else.
                dot(c, -0.17f, -0.17f, 0.085f, line.getColor());
                dot(c, 0.17f, -0.17f, 0.085f, line.getColor());
                dot(c, -0.17f, 0.17f, 0.085f, line.getColor());
                dot(c, 0.17f, 0.17f, 0.085f, Ui.OCHRE);
                break;
            case ADD:
                ln(c, 0, -0.34f, 0, 0.34f);
                ln(c, -0.34f, 0, 0.34f, 0);
                ring(c, 0, 0, 0.46f, accent);
                break;
            case FILTER:
                ring(c, 0, -0.16f, 0.24f, line);
                ring(c, -0.16f, 0.12f, 0.24f, accent);
                ring(c, 0.16f, 0.12f, 0.24f, line);
                break;
            case CALENDAR:
                // A page of a desk calendar with two rings and today marked.
                rect(c, -0.42f, -0.34f, 0.42f, 0.42f, 0.07f, line);
                ln(c, -0.42f, -0.12f, 0.42f, -0.12f);
                ln(c, -0.2f, -0.46f, -0.2f, -0.24f);
                ln(c, 0.2f, -0.46f, 0.2f, -0.24f);
                for (int r = 0; r < 2; r++) for (int k = 0; k < 3; k++) {
                    if (r == 1 && k == 2) dot(c, 0.24f, 0.24f, 0.07f, Ui.OCHRE);
                    else dot(c, -0.24f + k * 0.24f, 0.06f + r * 0.18f, 0.035f, line.getColor());
                }
                break;
            case NOTE:
                // A sticky note with its corner turned up.
                poly(c, line, true, -0.4f, -0.4f, 0.4f, -0.4f, 0.4f, 0.14f, 0.14f, 0.4f, -0.4f, 0.4f);
                poly(c, accent, false, 0.4f, 0.14f, 0.14f, 0.14f, 0.14f, 0.4f);
                acc(c, -0.24f, -0.2f, 0.24f, -0.2f);
                acc(c, -0.24f, -0.04f, 0.24f, -0.04f);
                acc(c, -0.24f, 0.12f, 0.0f, 0.12f);
                break;
            case BRUSH:
                // A paintbrush leaning right, with a stroke of paint under it.
                ln(c, 0.4f, -0.42f, 0.02f, 0.0f);
                poly(c, line, true, 0.02f, -0.06f, 0.08f, 0.0f, -0.1f, 0.2f, -0.2f, 0.16f);
                path.reset();
                path.moveTo(X(-0.2f), Y(0.16f));
                path.quadTo(X(-0.26f), Y(0.36f), X(-0.44f), Y(0.4f));
                path.quadTo(X(-0.2f), Y(0.44f), X(-0.1f), Y(0.2f));
                c.drawPath(path, line);
                acc(c, 0.1f, 0.38f, 0.42f, 0.38f);
                break;
            case ERASER:
                poly(c, line, true, -0.08f, -0.36f, 0.42f, 0.04f, 0.1f, 0.4f, -0.4f, 0.0f);
                ln(c, -0.24f, -0.18f, 0.26f, 0.22f);
                acc(c, -0.44f, 0.44f, 0.44f, 0.44f);
                break;
            case SHAPES:
                ring(c, -0.18f, -0.16f, 0.24f, line);
                rect(c, -0.04f, -0.02f, 0.42f, 0.42f, 0.04f, line);
                poly(c, accent, true, -0.3f, 0.42f, -0.12f, 0.12f, 0.06f, 0.42f);
                break;
            case SEARCH:
                ring(c, -0.08f, -0.08f, 0.28f, line);
                ln(c, 0.14f, 0.14f, 0.4f, 0.4f);
                arc(c, -0.08f, -0.08f, 0.17f, 200, 70, accent);
                break;
            case PIN:
                // A push pin.
                poly(c, line, true, -0.16f, -0.42f, 0.16f, -0.42f, 0.1f, -0.06f, 0.26f, 0.08f, -0.26f, 0.08f, -0.1f, -0.06f);
                ln(c, 0, 0.08f, 0, 0.44f);
                acc(c, -0.06f, -0.32f, -0.04f, -0.12f);
                break;
            case LAYERS:
                // Three sheets stacked, the top one lit.
                poly(c, accent, true, 0, -0.42f, 0.44f, -0.2f, 0, 0.02f, -0.44f, -0.2f);
                poly(c, line, false, -0.44f, 0.0f, 0, 0.22f, 0.44f, 0.0f);
                poly(c, line, false, -0.44f, 0.2f, 0, 0.42f, 0.44f, 0.2f);
                break;
            case FILL:
                // A paint pail with its handle, and a drop of paint beside it.
                poly(c, line, true, -0.36f, -0.12f, 0.2f, -0.12f, 0.12f, 0.42f, -0.28f, 0.42f);
                arc(c, -0.08f, -0.12f, 0.24f, 180, 180, line);
                acc(c, -0.3f, 0.08f, 0.16f, 0.08f);
                path.reset();
                path.moveTo(X(0.36f), Y(-0.02f));
                path.quadTo(X(0.5f), Y(0.22f), X(0.38f), Y(0.3f));
                path.quadTo(X(0.24f), Y(0.22f), X(0.36f), Y(-0.02f));
                c.drawPath(path, accent);
                break;
            case PICKER:
                // An eyedropper.
                poly(c, line, true, 0.1f, -0.22f, 0.22f, -0.1f, -0.3f, 0.42f, -0.42f, 0.3f);
                ring(c, 0.26f, -0.26f, 0.14f, line);
                ln(c, 0.02f, -0.3f, 0.3f, -0.02f);
                dot(c, -0.4f, 0.4f, 0.05f, accent.getColor());
                break;
            case EYE:
                // An open eye: shown.
                path.reset();
                path.moveTo(X(-0.46f), Y(0));
                path.quadTo(X(0), Y(-0.5f), X(0.46f), Y(0));
                path.quadTo(X(0), Y(0.5f), X(-0.46f), Y(0));
                c.drawPath(path, line);
                ring(c, 0, 0, 0.15f, accent);
                break;
            case FOLDER:
                // A folder with its tab.
                poly(c, line, true, -0.44f, -0.3f, -0.14f, -0.3f, -0.04f, -0.18f, 0.44f, -0.18f, 0.44f, 0.34f, -0.44f, 0.34f);
                acc(c, -0.44f, -0.06f, 0.44f, -0.06f);
                break;
            case STAR:
                path.reset();
                for (int i = 0; i < 10; i++) {
                    double a = Math.PI * (i / 5.0) - Math.PI / 2;
                    float r = i % 2 == 0 ? 0.44f : 0.19f;
                    float x = X((float) (Math.cos(a) * r)), y = Y((float) (Math.sin(a) * r) + 0.04f);
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                path.close();
                c.drawPath(path, line);
                dot(c, 0, 0.04f, 0.06f, accent.getColor());
                break;
            case GRID:
                rect(c, -0.4f, -0.4f, -0.06f, -0.06f, 0.06f, line);
                rect(c, 0.06f, -0.4f, 0.4f, -0.06f, 0.06f, line);
                rect(c, -0.4f, 0.06f, -0.06f, 0.4f, 0.06f, line);
                rect(c, 0.06f, 0.06f, 0.4f, 0.4f, 0.06f, accent);
                break;
            case LIST:
                for (int i = 0; i < 3; i++) {
                    float y = -0.3f + i * 0.3f;
                    dot(c, -0.36f, y, 0.06f, accent.getColor());
                    ln(c, -0.18f, y, 0.4f, y);
                }
                break;
            case SHARE:
                ring(c, -0.28f, 0, 0.1f, line);
                ring(c, 0.28f, -0.3f, 0.1f, line);
                ring(c, 0.28f, 0.3f, 0.1f, accent);
                ln(c, -0.19f, -0.05f, 0.19f, -0.25f);
                ln(c, -0.19f, 0.05f, 0.19f, 0.25f);
                break;
            case FILES:
                // Two folders, one behind the other: the file manager.
                poly(c, line, false, -0.34f, -0.36f, -0.08f, -0.36f, 0.0f, -0.26f, 0.44f, -0.26f, 0.44f, 0.2f);
                poly(c, line, true, -0.44f, -0.2f, -0.16f, -0.2f, -0.08f, -0.1f, 0.34f, -0.1f, 0.34f, 0.38f, -0.44f, 0.38f);
                acc(c, -0.44f, 0.06f, 0.34f, 0.06f);
                break;
            case AUDIO:
                // A note.
                ring(c, -0.18f, 0.26f, 0.13f, line);
                ln(c, -0.05f, 0.26f, -0.05f, -0.36f);
                poly(c, accent, false, -0.05f, -0.36f, 0.3f, -0.24f, 0.3f, -0.06f, -0.05f, -0.18f);
                break;
            case MORE:
                // Three dots in a column: more for this item.
                dot(c, 0, -0.3f, 0.065f, line.getColor());
                dot(c, 0, 0, 0.065f, line.getColor());
                dot(c, 0, 0.3f, 0.065f, accent.getColor());
                break;
            case CLOCK:
                ring(c, 0, 0, 0.4f, line);
                ln(c, 0, 0, 0, -0.24f);
                acc(c, 0, 0, 0.18f, 0.1f);
                break;
            case HOME:
                poly(c, line, true, -0.4f, -0.04f, 0, -0.4f, 0.4f, -0.04f, 0.3f, -0.04f, 0.3f, 0.38f, -0.3f, 0.38f, -0.3f, -0.04f);
                acc(c, -0.1f, 0.38f, -0.1f, 0.14f);
                acc(c, 0.1f, 0.14f, 0.1f, 0.38f);
                acc(c, -0.1f, 0.14f, 0.1f, 0.14f);
                break;
            case ARCHIVE:
                rect(c, -0.36f, -0.38f, 0.36f, 0.38f, 0.08f, line);
                for (int i = 0; i < 4; i++) acc(c, i % 2 == 0 ? -0.06f : 0.06f, -0.34f + i * 0.1f, i % 2 == 0 ? 0.06f : -0.06f, -0.3f + i * 0.1f);
                rect(c, -0.1f, 0.06f, 0.1f, 0.24f, 0.03f, accent);
                break;
            case LOCK:
            case UNLOCK:
                // A padlock: shut, or with its loop lifted.
                rect(c, -0.3f, -0.04f, 0.3f, 0.4f, 0.08f, line);
                if (type == LOCK) arc(c, 0, -0.14f, 0.19f, 180, 180, line);
                else arc(c, 0.1f, -0.26f, 0.19f, 180, 160, line);
                if (type == LOCK) {
                    ln(c, -0.19f, -0.14f, -0.19f, -0.04f);
                    ln(c, 0.19f, -0.14f, 0.19f, -0.04f);
                } else {
                    ln(c, -0.09f, -0.26f, -0.09f, -0.04f);
                }
                acc(c, 0, 0.12f, 0, 0.24f);
                break;
            case COPY:
                rect(c, -0.4f, -0.4f, 0.14f, 0.14f, 0.07f, line);
                rect(c, -0.14f, -0.14f, 0.4f, 0.4f, 0.07f, accent);
                break;
            case DELETE:
                ln(c, -0.38f, -0.26f, 0.38f, -0.26f);
                poly(c, line, false, -0.12f, -0.26f, -0.12f, -0.38f, 0.12f, -0.38f, 0.12f, -0.26f);
                poly(c, line, false, -0.28f, -0.26f, -0.22f, 0.4f, 0.22f, 0.4f, 0.28f, -0.26f);
                acc(c, -0.07f, -0.1f, -0.06f, 0.24f);
                acc(c, 0.07f, -0.1f, 0.06f, 0.24f);
                break;
            case FULLSCREEN:
                poly(c, line, false, -0.4f, -0.12f, -0.4f, -0.4f, -0.12f, -0.4f);
                poly(c, line, false, 0.12f, -0.4f, 0.4f, -0.4f, 0.4f, -0.12f);
                poly(c, line, false, 0.4f, 0.12f, 0.4f, 0.4f, 0.12f, 0.4f);
                poly(c, accent, false, -0.12f, 0.4f, -0.4f, 0.4f, -0.4f, 0.12f);
                break;
            case ADD_PAGE:
                poly(c, line, false, 0.1f, -0.4f, -0.34f, -0.4f, -0.34f, 0.4f, 0.34f, 0.4f, 0.34f, -0.16f);
                acc(c, 0.26f, -0.46f, 0.26f, -0.18f);
                acc(c, 0.12f, -0.32f, 0.4f, -0.32f);
                break;
            case HIDDEN:
                path.reset();
                path.moveTo(X(-0.46f), Y(0));
                path.quadTo(X(0), Y(-0.5f), X(0.46f), Y(0));
                path.quadTo(X(0), Y(0.5f), X(-0.46f), Y(0));
                c.drawPath(path, line);
                acc(c, -0.38f, 0.38f, 0.38f, -0.38f);
                break;
            default: break;
        }
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    /** Play is an outlined triangle; it folds into two pause bars. */
    private void playPause(Canvas c) {
        float t = morph;
        if (t < 0.5f) {
            float k = 1 - t * 2;
            line.setAlpha((int) (255 * k));
            accent.setAlpha((int) (255 * k));
            poly(c, line, true, -0.26f, -0.4f, 0.4f, 0, -0.26f, 0.4f);
            acc(c, -0.1f, -0.14f, -0.1f, 0.14f);
        } else {
            float k = t * 2 - 1;
            line.setAlpha((int) (255 * k));
            accent.setAlpha((int) (255 * k));
            float h = lerp(0.2f, 0.38f, k);
            rect(c, -0.3f, -h, -0.1f, h, 0.06f, line);
            rect(c, 0.1f, -h, 0.3f, h, 0.06f, line);
        }
        line.setAlpha(255);
        accent.setAlpha(255);
    }

    /** A circle open at the top with an arrow there and "10" inside; back mirrors forward. */
    private void skip(Canvas c, int dir) {
        arc(c, 0, 0.04f, 0.42f, dir > 0 ? -60 : -120, dir > 0 ? 300 : -300, line);
        float hx = dir * 0.21f, hy = 0.04f - 0.36f;
        head(c, hx, hy, dir > 0 ? -30 : 210, 0.14f);
        word(c, "10", 0, 0.05f, 0.3f, accent);
    }
}
