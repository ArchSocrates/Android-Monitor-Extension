package app.voyager;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

/**
 * A round palette that opens where you are painting, like Krita's pop-up palette: favourite
 * brushes around the edge, recent colours inside them, then a hue ring around a square of
 * saturation and brightness. Tap outside it to close.
 */
final class PopupPalette extends View {
    interface Listener {
        void onColor(int color, boolean done);
        void onPreset(Brush.Preset p);
        void onClose();
    }

    private final List<Brush.Preset> favourites;
    private final List<Integer> recent;
    private final Listener listener;
    private final Bitmap[] icons;
    private Brush.Preset selected;
    private final float[] hsv = new float[3];
    private float cx, cy, radius;
    private int dragging = -1;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint name = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private float atX = -1, atY = -1;

    PopupPalette(Context c, List<Brush.Preset> favourites, Brush.Preset selected, List<Integer> recent, int color, Listener l) {
        super(c);
        this.favourites = favourites;
        this.selected = selected;
        this.recent = recent;
        this.listener = l;
        icons = new Bitmap[favourites.size()];
        Color.colorToHSV(color, hsv);
        ring.setStyle(Paint.Style.STROKE);
        name.setColor(Ui.WHITE);
        name.setTextAlign(Paint.Align.CENTER);
        name.setTypeface(Ui.face(c, "Montserrat-Bold"));
        setContentDescription("Pop-up palette");
    }

    /** Opens centred on a point, kept on the screen. */
    void openAt(float x, float y) {
        atX = x;
        atY = y;
        requestLayout();
        invalidate();
    }

    int color() { return Color.HSVToColor(hsv); }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        radius = Math.min(Math.min(w, h) * 0.46f, Ui.dp(200));
        cx = atX < 0 ? w / 2f : Math.max(radius + Ui.dp(8), Math.min(w - radius - Ui.dp(8), atX));
        cy = atY < 0 ? h / 2f : Math.max(radius + Ui.dp(8), Math.min(h - radius - Ui.dp(8), atY));
    }

    private float button() { return radius * 0.3f; }
    private float presetRing() { return radius - button() / 2; }
    private float recentRing() { return presetRing() - button() / 2 - radius * 0.09f; }
    private float hueOuter() { return recentRing() - radius * 0.07f; }
    private float hueWidth() { return radius * 0.13f; }
    private float square() { return (hueOuter() - hueWidth() - radius * 0.04f) * 1.4142f / 2; }

    private Bitmap icon(int i) {
        if (icons[i] == null) {
            int s = Math.max(8, Math.round(button()));
            Bitmap b = Brush.preview(favourites.get(i), 0xFF1C1512, s * 2, s);
            Bitmap round = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(round);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix m = new Matrix();
            m.setTranslate(-s / 2f, 0);
            sh.setLocalMatrix(m);
            p.setShader(sh);
            c.drawCircle(s / 2f, s / 2f, s / 2f, p);
            icons[i] = round;
        }
        return icons[i];
    }

    @Override
    protected void onDraw(Canvas c) {
        // The dark round plate.
        paint.setShader(null);
        paint.setColor(0xF0151214);
        c.drawCircle(cx, cy, radius, paint);
        ring.setStrokeWidth(Math.max(1, Ui.dp(1)));
        ring.setColor(0x33FFE6CC);
        c.drawCircle(cx, cy, radius, ring);

        // Favourite brushes around the edge.
        int n = favourites.size();
        for (int i = 0; i < n; i++) {
            float[] p = presetAt(i);
            Bitmap b = icon(i);
            c.drawBitmap(b, p[0] - b.getWidth() / 2f, p[1] - b.getHeight() / 2f, null);
            boolean on = selected != null && favourites.get(i).name.equals(selected.name);
            ring.setColor(on ? Ui.OCHRE : 0x55FFE6CC);
            ring.setStrokeWidth(on ? Ui.dp(3) : Math.max(1, Ui.dp(1)));
            c.drawCircle(p[0], p[1], button() / 2, ring);
        }

        // Recent colours.
        for (int i = 0; i < recent.size(); i++) {
            float[] p = recentAt(i);
            paint.setColor(recent.get(i));
            c.drawCircle(p[0], p[1], radius * 0.045f, paint);
            ring.setColor(0x66FFF1E0);
            ring.setStrokeWidth(Math.max(1, Ui.dp(1)));
            c.drawCircle(p[0], p[1], radius * 0.045f, ring);
        }

        // The hue ring.
        float hr = hueOuter() - hueWidth() / 2;
        int[] hues = new int[13];
        for (int i = 0; i < hues.length; i++) hues[i] = Color.HSVToColor(new float[] {i * 30f % 360, 1, 1});
        ring.setShader(new SweepGradient(cx, cy, hues, null));
        ring.setStrokeWidth(hueWidth());
        c.drawCircle(cx, cy, hr, ring);
        ring.setShader(null);
        double a = Math.toRadians(hsv[0]);
        float mx = cx + (float) Math.cos(a) * hr, my = cy + (float) Math.sin(a) * hr;
        marker(c, mx, my, hueWidth() * 0.42f, Color.HSVToColor(new float[] {hsv[0], 1, 1}));

        // Saturation across, brightness up.
        float s = square();
        Shader across = new LinearGradient(cx - s, 0, cx + s, 0, Ui.WHITE, Color.HSVToColor(new float[] {hsv[0], 1, 1}), Shader.TileMode.CLAMP);
        Shader down = new LinearGradient(0, cy - s, 0, cy + s, 0x00000000, 0xFF000000, Shader.TileMode.CLAMP);
        paint.setShader(new ComposeShader(across, down, PorterDuff.Mode.SRC_OVER));
        c.drawRect(cx - s, cy - s, cx + s, cy + s, paint);
        paint.setShader(null);
        marker(c, cx - s + hsv[1] * 2 * s, cy + s - hsv[2] * 2 * s, radius * 0.05f, color());

        // The brush's name under the square.
        if (selected != null) {
            name.setTextSize(Math.max(Ui.dp(10), radius * 0.07f));
            c.drawText(selected.name, cx, cy + s + (hueOuter() - hueWidth() - s) / 2 + name.getTextSize() * 0.1f, name);
        }
    }

    private void marker(Canvas c, float x, float y, float r, int fill) {
        paint.setColor(fill);
        c.drawCircle(x, y, r, paint);
        ring.setStrokeWidth(Math.max(2, Ui.dp(2)));
        ring.setColor(Ui.WHITE);
        c.drawCircle(x, y, r, ring);
    }

    private float[] presetAt(int i) {
        double a = Math.toRadians(-90 + i * 360.0 / Math.max(1, favourites.size()));
        return new float[] {cx + (float) Math.cos(a) * presetRing(), cy + (float) Math.sin(a) * presetRing()};
    }

    private float[] recentAt(int i) {
        // Along the bottom, between the brushes and the hue ring.
        int n = Math.max(1, recent.size());
        double a = Math.toRadians(90 + (i - (n - 1) / 2.0) * 13);
        return new float[] {cx + (float) Math.cos(a) * recentRing(), cy + (float) Math.sin(a) * recentRing()};
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        float d = (float) Math.hypot(x - cx, y - cy);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = -1;
                if (d > radius) {
                    listener.onClose();
                    return true;
                }
                for (int i = 0; i < favourites.size(); i++) {
                    float[] p = presetAt(i);
                    if (Math.hypot(x - p[0], y - p[1]) < button() / 2) {
                        selected = favourites.get(i);
                        listener.onPreset(selected);
                        invalidate();
                        return true;
                    }
                }
                for (int i = 0; i < recent.size(); i++) {
                    float[] p = recentAt(i);
                    if (Math.hypot(x - p[0], y - p[1]) < radius * 0.07f) {
                        Color.colorToHSV(recent.get(i), hsv);
                        listener.onColor(recent.get(i), true);
                        invalidate();
                        return true;
                    }
                }
                if (d > hueOuter() - hueWidth() * 1.3f && d < hueOuter() + hueWidth() * 0.4f) dragging = 0;
                else if (Math.abs(x - cx) <= square() * 1.08f && Math.abs(y - cy) <= square() * 1.08f) dragging = 1;
                drag(x, y, false);
                return true;
            case MotionEvent.ACTION_MOVE:
                drag(x, y, false);
                return true;
            case MotionEvent.ACTION_UP:
                drag(x, y, true);
                dragging = -1;
                return true;
            default:
                return true;
        }
    }

    private void drag(float x, float y, boolean done) {
        if (dragging == 0) {
            hsv[0] = (float) ((Math.toDegrees(Math.atan2(y - cy, x - cx)) + 360) % 360);
        } else if (dragging == 1) {
            float s = square();
            hsv[1] = Math.max(0, Math.min(1, (x - (cx - s)) / (2 * s)));
            hsv[2] = Math.max(0, Math.min(1, ((cy + s) - y) / (2 * s)));
        } else {
            return;
        }
        listener.onColor(color(), done);
        invalidate();
    }

    // For tests.
    void tapHue(float degrees) {
        hsv[0] = degrees;
        if (hsv[1] < 0.2f) hsv[1] = 1;
        if (hsv[2] < 0.2f) hsv[2] = 1;
        listener.onColor(color(), true);
        invalidate();
    }
}
