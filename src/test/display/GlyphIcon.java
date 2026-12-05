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
            STOP = 7, BACK = 8, NEXT = 9, CHECK = 10;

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
                box.set(cx - 0.55f * s, cy - 0.4f * s, cx + 0.55f * s, cy + 0.4f * s);
                c.drawRoundRect(box, 0.18f * s, 0.18f * s, stroke);
                drawWord(c, "CC", cx, cy, s * 0.062f);
                break;
            case SETTINGS:
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * 2 * i / 8;
                    c.drawCircle(cx + (float) Math.cos(a) * 0.46f * s, cy + (float) Math.sin(a) * 0.46f * s, 0.085f * s, dotsOn);
                }
                c.drawCircle(cx, cy, 0.2f * s, stroke);
                break;
            case STATS: {
                int[] heights = {3, 5, 3};
                for (int col = 0; col < 3; col++) {
                    for (int row = 0; row < heights[col]; row++) {
                        c.drawCircle(cx + (col - 1) * 0.3f * s, cy + 0.4f * s - row * 0.2f * s, 0.07f * s, dotsOn);
                    }
                }
                break;
            }
            case OPEN:
                for (int i = -2; i <= 2; i++) {
                    c.drawCircle(cx + i * 0.2f * s, cy, 0.075f * s, dotsOn);
                    if (i != 0) c.drawCircle(cx, cy + i * 0.2f * s, 0.075f * s, dotsOn);
                }
                break;
            case STOP:
                box.set(cx - 0.34f * s, cy - 0.34f * s, cx + 0.34f * s, cy + 0.34f * s);
                c.drawRoundRect(box, 0.14f * s, 0.14f * s, fill);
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
        for (float[] p : new float[][] {a, b}) {
            path.reset();
            path.moveTo(p[0], p[1]);
            path.lineTo(p[2], p[3]);
            path.lineTo(p[4], p[5]);
            path.lineTo(p[6], p[7]);
            path.close();
            c.drawPath(path, fill);
        }
        fill.setPathEffect(null);
    }

    /** A ring of dots with an arrowhead; back is the exact mirror of forward. */
    private void drawSkip(Canvas c, float s, float cx, float cy, int dir) {
        c.save();
        if (dir < 0) c.scale(-1, 1, cx, cy);
        float r = 0.56f * s;
        int n = 12;
        double start = Math.toRadians(-55), end = Math.toRadians(235);
        for (int i = 0; i < n - 1; i++) {
            double a = start + (end - start) * i / (n - 1);
            c.drawCircle(cx + (float) Math.cos(a) * r, cy + (float) Math.sin(a) * r, 0.065f * s, dotsOn);
        }
        float px = cx + (float) Math.cos(end) * r, py = cy + (float) Math.sin(end) * r;
        float tx = (float) -Math.sin(end), ty = (float) Math.cos(end);
        float nx = (float) Math.cos(end), ny = (float) Math.sin(end);
        path.reset();
        path.moveTo(px + tx * 0.2f * s, py + ty * 0.2f * s);
        path.lineTo(px + nx * 0.15f * s, py + ny * 0.15f * s);
        path.lineTo(px - nx * 0.15f * s, py - ny * 0.15f * s);
        path.close();
        c.drawPath(path, fill);
        c.restore();
        drawWord(c, "10", cx, cy, s * 0.062f);
    }

    private void drawWord(Canvas c, String word, float cx, float cy, float cell) {
        DotFont.draw(c, word, cx - DotFont.width(word, cell) / 2, cy - 3.5f * cell, cell, dotsOn, null);
    }
}
