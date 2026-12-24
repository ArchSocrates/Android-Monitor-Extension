package app.voyager;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;

/**
 * The canvas: shows a Painting and paints on it with the brush, as in Krita. One finger or a
 * stylus paints; two fingers move, zoom and turn the canvas. The canvas can also be shown
 * mirrored. A stylus button or a right click opens the pop-up palette, and a stylus's eraser
 * end erases. On a monitor it only shows, fitted and upright.
 */
final class PaintView extends View {
    static final int BRUSH = 0, SHAPE = 1, FILL = 2, PICKER = 3;
    static final String[] TOOL_NAMES = {"Brush", "Shape", "Fill", "Colour picker"};
    static final String[] SMOOTHING = {"None", "Light", "Medium", "Strong"};
    private static final float[] SMOOTH = {0, 0.4f, 0.65f, 0.82f};

    interface Listener {
        void onStrokeStart();
        /** The painting changed and can be undone. */
        void onChanged(Rect where);
        void onColorPicked(int color);
        void onPopup(float x, float y);
        void onView();
    }

    private Painting painting;
    private Brush brush;
    private final boolean showOnly;
    private Listener listener;
    // What paints.
    Brush.Preset preset;
    int color = 0xFF1C1512;
    float size = 14;
    boolean eraser, mirrorX, mirrorY, shapeFilled, fingerDraws = true, fillWhole;
    int tool = BRUSH, shape = Brush.LINE, smoothing = 1;
    float fillTolerance = 0.12f;

    // How the canvas is shown.
    private float zoom = 1, rotation, panX, panY;
    private boolean mirrorView;
    private final Matrix toView = new Matrix(), toPainting = new Matrix();
    private float fit = 1;
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG), guide = new Paint(Paint.ANTI_ALIAS_FLAG), outline = new Paint(Paint.ANTI_ALIAS_FLAG);

    // Touch.
    private boolean pinching, stroking, stylusErasing;
    private float startSpan, startAngle, startZoom, startRotation, startMidX, startMidY, startPanX, startPanY;
    private float sx, sy, rawX, rawY, shapeX, shapeY, shapeEndX, shapeEndY;
    private long strokeStarted;
    private int strokeDabs;

    PaintView(Context c, boolean showOnly) {
        super(c);
        this.showOnly = showOnly;
        shadow.setColor(0x66000000);
        shadow.setShadowLayer(Ui.dp(14), 0, Ui.dp(4), 0x99000000);
        guide.setStyle(Paint.Style.STROKE);
        guide.setStrokeWidth(Math.max(1, Ui.dp(1.2f)));
        guide.setColor(0xCCE3A857);
        guide.setPathEffect(new DashPathEffect(new float[] {Ui.dp(6), Ui.dp(5)}, 0));
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeCap(Paint.Cap.ROUND);
        outline.setStrokeJoin(Paint.Join.ROUND);
    }

    void setListener(Listener l) { listener = l; }

    void setPainting(Painting p) {
        painting = p;
        brush = new Brush(p);
        resetView();
    }

    Painting painting() { return painting; }

    private PaintView wetSource;

    /** On the monitor: shows the stroke being painted on the phone. */
    void wetFrom(PaintView v) { wetSource = v; }

    /** The stroke being painted, or null. */
    Painting.Wet wet() { return brush == null || !brush.painting() ? null : brush.wet(); }

    // ---------------------------------------------------------------- the view

    void resetView() {
        zoom = 1;
        rotation = 0;
        panX = panY = 0;
        mirrorView = false;
        place();
    }

    float zoom() { return zoom; }
    float rotation() { return rotation; }
    boolean mirrored() { return mirrorView; }

    void rotateBy(float degrees) {
        rotation = ((rotation + degrees) % 360 + 360) % 360;
        place();
    }

    void zoomBy(float k) {
        zoom = Math.max(0.25f, Math.min(32, zoom * k));
        place();
    }

    void mirrorView() {
        mirrorView = !mirrorView;
        place();
    }

    /** One painting pixel to one screen pixel. */
    void actualPixels() {
        if (painting == null) return;
        zoom = 1 / Math.max(0.0001f, fit);
        place();
    }

    private void place() {
        if (painting == null || getWidth() == 0) {
            invalidate();
            return;
        }
        float pad = showOnly ? 0 : Ui.dp(12);
        fit = Math.min((getWidth() - 2 * pad) / painting.width, (getHeight() - 2 * pad) / painting.height);
        if (showOnly) {
            zoom = 1;
            rotation = 0;
            panX = panY = 0;
            mirrorView = false;
        }
        toView.reset();
        toView.postTranslate(-painting.width / 2f, -painting.height / 2f);
        toView.postScale(fit * zoom * (mirrorView ? -1 : 1), fit * zoom);
        toView.postRotate(rotation);
        toView.postTranslate(getWidth() / 2f + panX, getHeight() / 2f + panY);
        toView.invert(toPainting);
        invalidate();
        if (listener != null) listener.onView();
    }

    /** Painting pixels to screen pixels, for the brush outline. */
    float scale() { return fit * zoom; }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        place();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (painting == null) return;
        c.save();
        c.concat(toView);
        if (!showOnly) c.drawRect(0, 0, painting.width, painting.height, shadow);
        c.clipRect(0, 0, painting.width, painting.height);
        // Sharp pixels when zoomed in, for pixel art; smooth when smaller.
        painting.compose(c, showOnly ? (wetSource != null ? wetSource.wet() : null) : wet(), scale() < 2);
        if (!showOnly && (mirrorX || mirrorY)) {
            float k = 1 / scale();
            guide.setStrokeWidth(Math.max(1, Ui.dp(1.2f)) * k);
            guide.setPathEffect(new DashPathEffect(new float[] {Ui.dp(6) * k, Ui.dp(5) * k}, 0));
            if (mirrorX) c.drawLine(painting.width / 2f, 0, painting.width / 2f, painting.height, guide);
            if (mirrorY) c.drawLine(0, painting.height / 2f, painting.width, painting.height / 2f, guide);
        }
        if (stroking && tool == SHAPE) {
            outline.setColor(eraser ? 0x99FFFFFF : color);
            outline.setStrokeWidth(Math.max(1, size));
            outline.setStyle(shapeFilled && shape != Brush.LINE ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
            Path p = Brush.path(shape, shapeX, shapeY, shapeEndX, shapeEndY);
            c.drawPath(p, outline);
            Matrix m = new Matrix();
            if (mirrorX) { m.setScale(-1, 1, painting.width / 2f, 0); Path q = new Path(p); q.transform(m); c.drawPath(q, outline); }
            if (mirrorY) { m.setScale(1, -1, 0, painting.height / 2f); Path q = new Path(p); q.transform(m); c.drawPath(q, outline); }
            if (mirrorX && mirrorY) { m.setScale(-1, -1, painting.width / 2f, painting.height / 2f); Path q = new Path(p); q.transform(m); c.drawPath(q, outline); }
        }
        c.restore();
    }

    // ---------------------------------------------------------------- touch

    private float[] toPainting(float x, float y) {
        float[] p = {x, y};
        toPainting.mapPoints(p);
        return p;
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent e) {
        if (showOnly || painting == null) return false;
        // A mouse wheel zooms; with Ctrl it turns the canvas.
        if (e.getActionMasked() == MotionEvent.ACTION_SCROLL) {
            float v = e.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if ((e.getMetaState() & android.view.KeyEvent.META_CTRL_ON) != 0) rotateBy(v > 0 ? -15 : 15);
            else zoomBy(v > 0 ? 1.15f : 1 / 1.15f);
            return true;
        }
        return super.onGenericMotionEvent(e);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (showOnly || painting == null) return false;
        int action = e.getActionMasked();
        int type = e.getToolType(0);
        boolean stylus = type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER;
        boolean mouse = type == MotionEvent.TOOL_TYPE_MOUSE;
        // The pop-up palette: a right click or the stylus's button.
        if (action == MotionEvent.ACTION_DOWN && ((e.getButtonState() & (MotionEvent.BUTTON_SECONDARY | MotionEvent.BUTTON_STYLUS_PRIMARY)) != 0)) {
            if (listener != null) listener.onPopup(e.getX(), e.getY());
            return true;
        }
        if (e.getPointerCount() >= 2 && !stylus) {
            twoFingers(e, action);
            return true;
        }
        if (pinching) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) pinching = false;
            return true;
        }
        if (!stylus && !mouse && !fingerDraws) {
            // Fingers only move the canvas.
            oneFingerPan(e, action);
            return true;
        }
        float pressure = stylus ? e.getPressure() : 1;
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                stylusErasing = type == MotionEvent.TOOL_TYPE_ERASER;
                begin(e.getX(), e.getY(), pressure, e.getEventTime());
                return true;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getHistorySize(); i++) {
                    move(e.getHistoricalX(i), e.getHistoricalY(i), stylus ? e.getHistoricalPressure(i) : 1);
                }
                move(e.getX(), e.getY(), pressure);
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                finish(e.getX(), e.getY(), pressure);
                return true;
            case MotionEvent.ACTION_CANCEL:
                cancel();
                return true;
            default:
                return true;
        }
    }

    private void twoFingers(MotionEvent e, int action) {
        if (!pinching) {
            // A second finger: this was a move of the canvas, not a stroke. Drop a short start.
            if (stroking) {
                boolean shortStart = strokeDabs < 12 || e.getEventTime() - strokeStarted < 250;
                if (shortStart || tool != BRUSH) cancel(); else finish(rawX, rawY, 1);
            }
            pinching = true;
            startSpan = span(e);
            startAngle = angle(e);
            startZoom = zoom;
            startRotation = rotation;
            startMidX = (e.getX(0) + e.getX(1)) / 2;
            startMidY = (e.getY(0) + e.getY(1)) / 2;
            startPanX = panX;
            startPanY = panY;
            getParent().requestDisallowInterceptTouchEvent(true);
        } else if (action == MotionEvent.ACTION_MOVE) {
            zoom = Math.max(0.25f, Math.min(32, startZoom * span(e) / Math.max(1, startSpan)));
            float turn = angle(e) - startAngle;
            float r = startRotation + turn;
            // Snaps upright when close.
            float near = ((r % 90) + 90) % 90;
            if (near < 4 || near > 86) r = Math.round(r / 90f) * 90f;
            rotation = ((r % 360) + 360) % 360;
            float mx = (e.getX(0) + e.getX(1)) / 2, my = (e.getY(0) + e.getY(1)) / 2;
            panX = startPanX + (mx - startMidX);
            panY = startPanY + (my - startMidY);
            place();
        }
    }

    private float lastPanX, lastPanY;

    private void oneFingerPan(MotionEvent e, int action) {
        if (action == MotionEvent.ACTION_DOWN) {
            lastPanX = e.getX();
            lastPanY = e.getY();
        } else if (action == MotionEvent.ACTION_MOVE) {
            panX += e.getX() - lastPanX;
            panY += e.getY() - lastPanY;
            lastPanX = e.getX();
            lastPanY = e.getY();
            place();
        }
    }

    private static float span(MotionEvent e) {
        return (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
    }

    private static float angle(MotionEvent e) {
        return (float) Math.toDegrees(Math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0)));
    }

    private boolean erasing() { return eraser || stylusErasing; }

    private void begin(float vx, float vy, float pressure, long time) {
        float[] p = toPainting(vx, vy);
        rawX = vx;
        rawY = vy;
        strokeStarted = time;
        strokeDabs = 0;
        switch (tool) {
            case PICKER:
                pick(p);
                return;
            case FILL:
                return;
            case SHAPE:
                stroking = true;
                shapeX = shapeEndX = p[0];
                shapeY = shapeEndY = p[1];
                if (listener != null) listener.onStrokeStart();
                invalidate();
                return;
            default:
                stroking = true;
                sx = p[0];
                sy = p[1];
                brush.begin(preset, color, size, erasing(), mirrorX, mirrorY);
                brush.to(sx, sy, pressure);
                if (listener != null) listener.onStrokeStart();
                invalidate();
        }
    }

    private void move(float vx, float vy, float pressure) {
        rawX = vx;
        rawY = vy;
        float[] p = toPainting(vx, vy);
        if (tool == PICKER) {
            pick(p);
            return;
        }
        if (!stroking) return;
        if (tool == SHAPE) {
            shapeEndX = p[0];
            shapeEndY = p[1];
            return;
        }
        // Smoothing: the brush follows the finger a little behind, which steadies the line.
        float k = SMOOTH[Math.max(0, Math.min(SMOOTH.length - 1, smoothing))];
        sx += (p[0] - sx) * (1 - k);
        sy += (p[1] - sy) * (1 - k);
        brush.to(sx, sy, pressure);
        strokeDabs++;
    }

    private void finish(float vx, float vy, float pressure) {
        float[] p = toPainting(vx, vy);
        if (tool == FILL) {
            if (painting.fill((int) p[0], (int) p[1], color, fillTolerance, fillWhole)) changed(new Rect(0, 0, painting.width, painting.height));
            return;
        }
        if (tool == PICKER || !stroking) return;
        stroking = false;
        Rect r;
        if (tool == SHAPE) {
            shapeEndX = p[0];
            shapeEndY = p[1];
            if (Math.hypot(shapeEndX - shapeX, shapeEndY - shapeY) * scale() < Ui.dp(4)) {
                invalidate();
                return;
            }
            r = brush.shape(shape, shapeX, shapeY, shapeEndX, shapeEndY, shapeFilled, preset, color, size, erasing(), mirrorX, mirrorY);
        } else {
            // The line ends where the finger lifted, however much it was smoothed.
            brush.to(p[0], p[1], pressure);
            r = brush.end();
        }
        stylusErasing = false;
        if (r != null) changed(r);
        invalidate();
    }

    private void cancel() {
        if (stroking && tool == BRUSH) brush.cancel();
        stroking = false;
        stylusErasing = false;
        invalidate();
    }

    private void pick(float[] p) {
        int x = (int) p[0], y = (int) p[1];
        if (x < 0 || y < 0 || x >= painting.width || y >= painting.height) return;
        color = painting.pick(x, y);
        if (listener != null) listener.onColorPicked(color);
    }

    private void changed(Rect r) {
        invalidate();
        if (listener != null) listener.onChanged(r);
    }

    // ---------------------------------------------------------------- for tests

    /** Paints through points given as fractions of the painting, as a finger would. */
    void strokeThrough(float... xy) {
        float[] v = new float[2];
        for (int i = 0; i + 1 < xy.length; i += 2) {
            v[0] = xy[i] * painting.width;
            v[1] = xy[i + 1] * painting.height;
            toView.mapPoints(v);
            if (i == 0) begin(v[0], v[1], 1, 0);
            else if (i + 2 < xy.length) move(v[0], v[1], 1);
            else finish(v[0], v[1], 1);
        }
        if (xy.length == 2) finish(v[0], v[1], 1);
    }
}
