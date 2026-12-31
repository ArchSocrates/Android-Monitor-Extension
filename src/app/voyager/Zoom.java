package app.voyager;

/**
 * Zoom shared by the tablet preview and the monitor: a scale on top of "fit" (or "fill")
 * and the point of the image shown in the middle, as fractions of its width and height.
 * Each view applies it to its own size, so both always show the same part of the image.
 */
final class Zoom {
    float scale = 1;
    float fx = 0.5f;
    float fy = 0.5f;
    boolean fill;

    void reset() {
        scale = 1;
        fx = fy = 0.5f;
    }

    private float base(int vw, int vh, int bw, int bh) {
        float across = (float) vw / bw, down = (float) vh / bh;
        return fill ? Math.max(across, down) : Math.min(across, down);
    }

    private static float clamp(float f, float size, int view) {
        if (size <= view) return 0.5f;
        float half = view / (2f * size);
        return Math.max(half, Math.min(1 - half, f));
    }

    /** Writes scale, x offset and y offset for drawing a bw x bh image in a vw x vh view. */
    void layout(int vw, int vh, int bw, int bh, float[] out) {
        float s = base(vw, vh, bw, bh) * scale;
        float cx = clamp(fx, bw * s, vw), cy = clamp(fy, bh * s, vh);
        out[0] = s;
        out[1] = vw / 2f - cx * bw * s;
        out[2] = vh / 2f - cy * bh * s;
    }

    /** Moves the view by a finger drag measured in the given view's pixels. */
    void pan(float dx, float dy, int vw, int vh, int bw, int bh) {
        float s = base(vw, vh, bw, bh) * scale;
        fx = clamp(fx + dx / (bw * s), bw * s, vw);
        fy = clamp(fy + dy / (bh * s), bh * s, vh);
    }

    void zoomBy(float factor) {
        scale = Math.max(1, Math.min(6, scale * factor));
        if (scale == 1) fx = fy = 0.5f;
    }

    /** Zooms while the point of the image under (px, py) of the view stays there, for a mouse wheel. */
    void zoomAt(float factor, float px, float py, int vw, int vh, int bw, int bh) {
        float[] at = new float[3];
        layout(vw, vh, bw, bh, at);
        float u = (px - at[1]) / (bw * at[0]), v = (py - at[2]) / (bh * at[0]);
        zoomBy(factor);
        if (scale == 1) return;
        float s = base(vw, vh, bw, bh) * scale;
        fx = clamp(u + (vw / 2f - px) / (bw * s), bw * s, vw);
        fy = clamp(v + (vh / 2f - py) / (bh * s), bh * s, vh);
    }
}
