package app.voyager;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * Shows a Sketch fitted in the view on a soft shadow, and draws on it. One finger or a stylus
 * draws; two fingers move and zoom the page. On a monitor it only shows, always fitted.
 */
final class DrawView extends View {
    interface Listener {
        /** A mark was finished and added. */
        void onMark();
        /** The first touch of a new mark, for hiding the controls. */
        void onStart();
    }

    private Sketch sketch;
    private Bitmap image;
    private final boolean showOnly;
    private Listener listener;
    int tool = Sketch.PEN, color = 0xFF1C1512;
    float width = 0.004f;
    boolean fill, fingerDraws = true;

    // Page placement: fit, then the user's zoom and pan.
    private final RectF page = new RectF();
    private float zoom = 1, panX, panY;
    private final Matrix toView = new Matrix(), toPage = new Matrix();
    // The finished ink, drawn once at the current placement.
    private Bitmap cache;
    private final Matrix cacheMatrix = new Matrix();
    private boolean cacheValid;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

    // Two-finger moves.
    private boolean pinching;
    private float startSpan, startZoom, startMidX, startMidY, startPanX, startPanY;
    private long markStarted;

    DrawView(Context c, boolean showOnly) {
        super(c);
        this.showOnly = showOnly;
        shadow.setColor(0x66000000);
        shadow.setShadowLayer(Ui.dp(14), 0, Ui.dp(4), 0x99000000);
    }

    void setListener(Listener l) { listener = l; }

    void setSketch(Sketch s) {
        sketch = s;
        resetZoom();
    }

    void setImage(Bitmap b) {
        image = b;
        invalidate();
    }

    Sketch sketch() { return sketch; }

    void resetZoom() {
        zoom = 1;
        panX = panY = 0;
        place();
        changed(true);
    }

    float zoom() { return zoom; }

    /** Call after the sketch changes: full after undo, redo or clearing; otherwise one more mark. */
    void changed(boolean full) {
        if (full || !cacheValid || cache == null) {
            cacheValid = false;
        } else if (!sketch.marks.isEmpty()) {
            Canvas c = new Canvas(cache);
            c.concat(cacheMatrix);
            Sketch.draw(c, sketch.marks.get(sketch.marks.size() - 1), base(), base() / sketch.aspect, paint);
        }
        invalidate();
    }

    /** The page's size in view pixels at zoom 1. */
    private float base() { return page.width(); }

    private void place() {
        if (sketch == null || getWidth() == 0) return;
        float padH = showOnly ? 0 : Ui.dp(12), padV = showOnly ? 0 : Ui.dp(12);
        float aw = getWidth() - 2 * padH, ah = getHeight() - 2 * padV;
        float pw = aw, ph = aw / sketch.aspect;
        if (ph > ah) { ph = ah; pw = ah * sketch.aspect; }
        page.set((getWidth() - pw) / 2, (getHeight() - ph) / 2, (getWidth() + pw) / 2, (getHeight() + ph) / 2);
        clampPan();
        toView.reset();
        toView.postTranslate(page.left, page.top);
        toView.postScale(zoom, zoom, getWidth() / 2f, getHeight() / 2f);
        toView.postTranslate(panX, panY);
        toView.invert(toPage);
    }

    private void clampPan() {
        float maxX = Math.max(0, (page.width() * zoom - getWidth()) / 2 + Ui.dp(40));
        float maxY = Math.max(0, (page.height() * zoom - getHeight()) / 2 + Ui.dp(40));
        if (zoom <= 1) { panX = panY = 0; return; }
        panX = Math.max(-maxX, Math.min(maxX, panX));
        panY = Math.max(-maxY, Math.min(maxY, panY));
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (cache != null) cache.recycle();
        cache = w > 0 && h > 0 ? Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) : null;
        cacheValid = false;
        place();
    }

    private void renderCache() {
        if (cache == null || sketch == null) return;
        cache.eraseColor(0);
        Canvas c = new Canvas(cache);
        cacheMatrix.set(toView);
        c.concat(cacheMatrix);
        for (Sketch.Mark m : sketch.marks) Sketch.draw(c, m, base(), base() / sketch.aspect, paint);
        cacheValid = true;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (sketch == null || page.isEmpty()) return;
        float w = base(), h = w / sketch.aspect;
        // The page and its shadow.
        c.save();
        c.concat(toView);
        if (!showOnly) c.drawRect(0, 0, w, h, shadow);
        c.clipRect(0, 0, w, h);
        sketch.drawPaper(c, w, h, paint);
        if (image != null) {
            RectF dst = new RectF(0, 0, w, h);
            c.drawBitmap(image, null, dst, bitmapPaint);
        }
        c.restore();
        if (!cacheValid) renderCache();
        boolean erasing = sketch.active != null && sketch.active.tool == Sketch.ERASER;
        if (erasing) {
            int layer = c.saveLayer(0, 0, getWidth(), getHeight(), null);
            c.drawBitmap(cache, 0, 0, bitmapPaint);
            c.save();
            c.concat(toView);
            Sketch.draw(c, sketch.active, w, h, paint);
            c.restore();
            c.restoreToCount(layer);
        } else {
            c.drawBitmap(cache, 0, 0, bitmapPaint);
            if (sketch.active != null) {
                c.save();
                c.concat(toView);
                c.clipRect(0, 0, w, h);
                Sketch.draw(c, sketch.active, w, h, paint);
                c.restore();
            }
        }
    }

    // ---------------------------------------------------------------- touch

    private float[] toPage(float x, float y) {
        float[] p = {x, y};
        toPage.mapPoints(p);
        float w = base(), h = w / sketch.aspect;
        return new float[] {p[0] / w, p[1] / h};
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (showOnly || sketch == null) return false;
        int action = e.getActionMasked();
        boolean stylus = e.getToolType(e.getActionIndex()) == MotionEvent.TOOL_TYPE_STYLUS
                || e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS;
        if (e.getPointerCount() >= 2 && !stylus) {
            if (!pinching) {
                // A second finger: this was a pinch, not a line. Drop a short start.
                if (sketch.active != null) {
                    boolean shortStart = sketch.active.count < 24 || e.getEventTime() - markStarted < 250;
                    if (shortStart) sketch.active = null; else finishMark();
                }
                pinching = true;
                startSpan = span(e);
                startZoom = zoom;
                startMidX = (e.getX(0) + e.getX(1)) / 2;
                startMidY = (e.getY(0) + e.getY(1)) / 2;
                startPanX = panX;
                startPanY = panY;
                getParent().requestDisallowInterceptTouchEvent(true);
            } else if (action == MotionEvent.ACTION_MOVE) {
                float s = span(e);
                zoom = Math.max(1, Math.min(8, startZoom * s / Math.max(1, startSpan)));
                float mx = (e.getX(0) + e.getX(1)) / 2, my = (e.getY(0) + e.getY(1)) / 2;
                panX = startPanX + (mx - startMidX);
                panY = startPanY + (my - startMidY);
                place();
                invalidate();
            }
            return true;
        }
        if (pinching) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                pinching = false;
                // Sharp ink at the new zoom.
                cacheValid = false;
                invalidate();
            }
            return true;
        }
        if (!stylus && !fingerDraws) {
            // Finger moves the page instead.
            return true;
        }
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                getParent().requestDisallowInterceptTouchEvent(true);
                float w = tool == Sketch.ERASER ? Math.max(width * 4, 0.02f) : width;
                sketch.active = new Sketch.Mark(tool, color, w, fill && (tool == Sketch.BOX || tool == Sketch.OVAL));
                markStarted = e.getEventTime();
                float[] p = toPage(e.getX(), e.getY());
                sketch.active.add(p[0], p[1], stylus ? e.getPressure() : 1);
                if (listener != null) listener.onStart();
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                Sketch.Mark m = sketch.active;
                if (m == null) return true;
                if (m.isShape()) {
                    float[] p = toPage(e.getX(), e.getY());
                    m.setEnd(p[0], p[1]);
                } else {
                    for (int i = 0; i < e.getHistorySize(); i++) {
                        float[] p = toPage(e.getHistoricalX(i), e.getHistoricalY(i));
                        m.add(p[0], p[1], stylus ? e.getHistoricalPressure(i) : 1);
                    }
                    float[] p = toPage(e.getX(), e.getY());
                    m.add(p[0], p[1], stylus ? e.getPressure() : 1);
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
                if (sketch.active != null && sketch.active.isShape() && sketch.active.count < 4) {
                    // A tap with a shape tool: nothing to draw.
                    sketch.active = null;
                    invalidate();
                    return true;
                }
                finishMark();
                return true;
            case MotionEvent.ACTION_CANCEL:
                sketch.active = null;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    private void finishMark() {
        if (sketch.active == null) return;
        int before = sketch.marks.size();
        sketch.finish();
        if (sketch.marks.size() > before) {
            changed(false);
            if (listener != null) listener.onMark();
        }
        invalidate();
    }

    private static float span(MotionEvent e) {
        return (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
    }

    /** For tests: draws a line through page fractions as if with a finger. */
    void drawThrough(float... xy) {
        sketch.active = new Sketch.Mark(tool, color, tool == Sketch.ERASER ? Math.max(width * 4, 0.02f) : width,
                fill && (tool == Sketch.BOX || tool == Sketch.OVAL));
        if (sketch.active.isShape()) {
            sketch.active.add(xy[0], xy[1], 1);
            sketch.active.setEnd(xy[xy.length - 2], xy[xy.length - 1]);
        } else {
            for (int i = 0; i + 1 < xy.length; i += 2) sketch.active.add(xy[i], xy[i + 1], 1);
        }
        finishMark();
    }
}
