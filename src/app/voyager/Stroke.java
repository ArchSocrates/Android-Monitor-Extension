package app.voyager;

import android.graphics.Path;

/** One pen or highlighter line, in fractions of the page size so it fits any view. */
final class Stroke {
    final int color;
    final float width;
    final boolean highlight;
    private float[] points = new float[64];
    private int count;

    Stroke(int color, float width, boolean highlight) {
        this.color = color;
        this.width = width;
        this.highlight = highlight;
    }

    /** x, y pairs in fractions of the page; only the first count() values are used. */
    float[] points() { return points; }
    int count() { return count; }

    void add(float x, float y) {
        if (count + 2 > points.length) points = java.util.Arrays.copyOf(points, points.length * 2);
        points[count++] = x;
        points[count++] = y;
    }

    Path path(float w, float h) {
        Path p = new Path();
        if (count < 2) return p;
        p.moveTo(points[0] * w, points[1] * h);
        if (count == 2) p.lineTo(points[0] * w + 0.1f, points[1] * h);
        for (int i = 2; i + 1 < count; i += 2) {
            // Smooth the line through the midpoints between samples.
            float mx = (points[i - 2] + points[i]) / 2 * w, my = (points[i - 1] + points[i + 1]) / 2 * h;
            p.quadTo(points[i - 2] * w, points[i - 1] * h, mx, my);
        }
        p.lineTo(points[count - 2] * w, points[count - 1] * h);
        return p;
    }
}
