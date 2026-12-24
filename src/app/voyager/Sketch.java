package app.voyager;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * A drawing: marks (pen lines, marker, highlighter, eraser, lines, arrows, boxes and ovals)
 * on a page of a set shape. Points are fractions of the page, so it draws at any size: on the
 * phone, on a monitor, or into a PNG or PDF.
 */
final class Sketch {
    static final int PEN = 0, MARKER = 1, HIGHLIGHTER = 2, ERASER = 3, LINE = 4, ARROW = 5, BOX = 6, OVAL = 7;
    static final String[] TOOL_NAMES = {"Pen", "Marker", "Highlighter", "Eraser", "Line", "Arrow", "Rectangle", "Oval"};
    static final int GRID_NONE = 0, GRID_DOTS = 1, GRID_LINES = 2, GRID_SQUARES = 3;
    static final String[] GRID_NAMES = {"Plain", "Dots", "Lines", "Squares"};

    static final class Mark {
        final int tool, color;
        /** Line width as a fraction of the page width. */
        final float width;
        final boolean fill;
        float[] points = new float[32];
        float[] pressure = new float[16];
        int count;

        Mark(int tool, int color, float width, boolean fill) {
            this.tool = tool;
            this.color = color;
            this.width = width;
            this.fill = fill;
        }

        boolean isShape() { return tool >= LINE; }

        void add(float x, float y, float p) {
            if (count + 2 > points.length) points = Arrays.copyOf(points, points.length * 2);
            if (count / 2 + 1 > pressure.length) pressure = Arrays.copyOf(pressure, pressure.length * 2);
            pressure[count / 2] = p;
            points[count++] = x;
            points[count++] = y;
        }

        /** Shapes keep only where they start and where the finger is now. */
        void setEnd(float x, float y) {
            if (count < 2) { add(x, y, 1); return; }
            if (count < 4) add(x, y, 1);
            points[2] = x;
            points[3] = y;
            count = 4;
        }

        RectF bounds() {
            RectF r = new RectF(points[0], points[1], points[0], points[1]);
            for (int i = 2; i + 1 < count; i += 2) r.union(points[i], points[i + 1]);
            return r;
        }
    }

    float aspect = 4f / 3f;           // page width / height
    int background = 0xFFFFFFFF;
    int grid = GRID_NONE;
    String backgroundImage = "";      // a file name in the drawings folder, or ""
    String name = "";
    final ArrayList<Mark> marks = new ArrayList<>();
    final ArrayList<Mark> undone = new ArrayList<>();
    /** The mark being drawn now, drawn on top until it is finished. */
    Mark active;

    boolean isEmpty() { return marks.isEmpty() && backgroundImage.isEmpty(); }

    void finish() {
        if (active == null) return;
        if (active.count >= 2) {
            marks.add(active);
            undone.clear();
        }
        active = null;
    }

    boolean undo() {
        if (marks.isEmpty()) return false;
        undone.add(marks.remove(marks.size() - 1));
        return true;
    }

    boolean redo() {
        if (undone.isEmpty()) return false;
        marks.add(undone.remove(undone.size() - 1));
        return true;
    }

    // ---------------------------------------------------------------- drawing

    static boolean dark(int color) {
        return Color.red(color) * 0.299 + Color.green(color) * 0.587 + Color.blue(color) * 0.114 < 110;
    }

    /** The page's colour and its dots or lines. */
    void drawPaper(Canvas c, float w, float h, Paint p) {
        p.reset();
        p.setAntiAlias(true);
        p.setColor(background);
        c.drawRect(0, 0, w, h, p);
        if (grid == GRID_NONE) return;
        float step = w / 32f;
        p.setColor(dark(background) ? 0x33FFFFFF : 0x2E3A5A8C);
        p.setStrokeWidth(Math.max(1, w / 1400f));
        if (grid == GRID_DOTS) {
            for (float y = step; y < h; y += step) for (float x = step; x < w; x += step) c.drawCircle(x, y, Math.max(1.2f, w / 900f), p);
        } else {
            for (float y = step; y < h; y += step) c.drawLine(0, y, w, y, p);
            if (grid == GRID_SQUARES) for (float x = step; x < w; x += step) c.drawLine(x, 0, x, h, p);
        }
    }

    /** All the ink, on a transparent layer so the eraser shows the page through. */
    void drawInk(Canvas c, float w, float h, Paint p) {
        for (Mark m : marks) draw(c, m, w, h, p);
        if (active != null) draw(c, active, w, h, p);
    }

    static void draw(Canvas c, Mark m, float w, float h, Paint p) {
        if (m.count < 2) return;
        p.reset();
        p.setAntiAlias(true);
        p.setColor(m.color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        float sw = Math.max(1, m.width * w);
        p.setStrokeWidth(sw);
        switch (m.tool) {
            case PEN: {
                if (variesInPressure(m)) {
                    // A stylus pressing harder draws a wider line.
                    for (int i = 2; i + 1 < m.count; i += 2) {
                        float q = (m.pressure[i / 2 - 1] + m.pressure[i / 2]) / 2;
                        p.setStrokeWidth(Math.max(1, sw * (0.35f + 0.9f * Math.min(1, q))));
                        c.drawLine(m.points[i - 2] * w, m.points[i - 1] * h, m.points[i] * w, m.points[i + 1] * h, p);
                    }
                    if (m.count == 2) c.drawPoint(m.points[0] * w, m.points[1] * h, p);
                } else {
                    c.drawPath(path(m, w, h), p);
                }
                break;
            }
            case MARKER:
                c.drawPath(path(m, w, h), p);
                break;
            case HIGHLIGHTER:
                p.setColor((0x66 << 24) | (m.color & 0xFFFFFF));
                p.setStrokeCap(Paint.Cap.SQUARE);
                p.setStrokeJoin(Paint.Join.BEVEL);
                c.drawPath(path(m, w, h), p);
                break;
            case ERASER:
                p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
                c.drawPath(path(m, w, h), p);
                p.setXfermode(null);
                break;
            default: drawShape(c, m, w, h, p, sw); break;
        }
    }

    private static boolean variesInPressure(Mark m) {
        int n = m.count / 2;
        if (n < 2) return false;
        float lo = m.pressure[0], hi = lo;
        for (int i = 1; i < n; i++) {
            lo = Math.min(lo, m.pressure[i]);
            hi = Math.max(hi, m.pressure[i]);
        }
        return hi - lo > 0.08f;
    }

    private static void drawShape(Canvas c, Mark m, float w, float h, Paint p, float sw) {
        float x0 = m.points[0] * w, y0 = m.points[1] * h;
        float x1 = m.points[m.count - 2] * w, y1 = m.points[m.count - 1] * h;
        RectF r = new RectF(Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1), Math.max(y0, y1));
        switch (m.tool) {
            case LINE:
                c.drawLine(x0, y0, x1, y1, p);
                break;
            case ARROW: {
                c.drawLine(x0, y0, x1, y1, p);
                double a = Math.atan2(y1 - y0, x1 - x0);
                float len = Math.max(sw * 3.5f, Math.min(w / 18f, (float) Math.hypot(x1 - x0, y1 - y0) * 0.35f));
                Path head = new Path();
                head.moveTo((float) (x1 - len * Math.cos(a - 0.45)), (float) (y1 - len * Math.sin(a - 0.45)));
                head.lineTo(x1, y1);
                head.lineTo((float) (x1 - len * Math.cos(a + 0.45)), (float) (y1 - len * Math.sin(a + 0.45)));
                c.drawPath(head, p);
                break;
            }
            case BOX:
            case OVAL:
                if (m.fill) {
                    p.setStyle(Paint.Style.FILL);
                    if (m.tool == BOX) c.drawRect(r, p); else c.drawOval(r, p);
                } else {
                    p.setStrokeJoin(Paint.Join.MITER);
                    if (m.tool == BOX) c.drawRect(r, p); else c.drawOval(r, p);
                }
                break;
            default: break;
        }
    }

    /** A smooth line through the points, through the midpoints between samples. */
    static Path path(Mark m, float w, float h) {
        Path p = new Path();
        float[] pts = m.points;
        p.moveTo(pts[0] * w, pts[1] * h);
        if (m.count == 2) {
            p.lineTo(pts[0] * w + 0.1f, pts[1] * h);
            return p;
        }
        for (int i = 2; i + 1 < m.count; i += 2) {
            float mx = (pts[i - 2] + pts[i]) / 2 * w, my = (pts[i - 1] + pts[i + 1]) / 2 * h;
            p.quadTo(pts[i - 2] * w, pts[i - 1] * h, mx, my);
        }
        p.lineTo(pts[m.count - 2] * w, pts[m.count - 1] * h);
        return p;
    }

    // ---------------------------------------------------------------- saving

    JSONObject toJson() throws Exception {
        JSONArray a = new JSONArray();
        for (Mark m : marks) {
            JSONArray pts = new JSONArray();
            for (int i = 0; i < m.count; i++) pts.put(Math.round(m.points[i] * 100000) / 100000.0);
            JSONObject o = new JSONObject().put("t", m.tool).put("c", m.color).put("w", (double) m.width).put("p", pts);
            if (m.fill) o.put("f", true);
            if (m.tool == PEN && variesInPressure(m)) {
                JSONArray q = new JSONArray();
                for (int i = 0; i < m.count / 2; i++) q.put(Math.round(m.pressure[i] * 100) / 100.0);
                o.put("q", q);
            }
            a.put(o);
        }
        return new JSONObject().put("aspect", (double) aspect).put("background", background).put("grid", grid)
                .put("image", backgroundImage).put("name", name).put("marks", a);
    }

    static Sketch fromJson(JSONObject o) throws Exception {
        Sketch s = new Sketch();
        s.aspect = (float) o.optDouble("aspect", 4.0 / 3);
        if (!(s.aspect > 0.1f && s.aspect < 10f)) s.aspect = 4f / 3f;
        s.background = o.optInt("background", 0xFFFFFFFF);
        s.grid = o.optInt("grid", GRID_NONE);
        s.backgroundImage = o.optString("image");
        s.name = o.optString("name");
        JSONArray a = o.optJSONArray("marks");
        if (a != null) for (int i = 0; i < a.length(); i++) {
            JSONObject mo = a.getJSONObject(i);
            Mark m = new Mark(mo.getInt("t"), mo.getInt("c"), (float) mo.getDouble("w"), mo.optBoolean("f"));
            JSONArray pts = mo.getJSONArray("p");
            JSONArray q = mo.optJSONArray("q");
            for (int k = 0; k + 1 < pts.length(); k += 2) {
                float pr = q != null && k / 2 < q.length() ? (float) q.getDouble(k / 2) : 1f;
                m.add((float) pts.getDouble(k), (float) pts.getDouble(k + 1), pr);
            }
            s.marks.add(m);
        }
        return s;
    }
}
