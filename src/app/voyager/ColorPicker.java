package app.voyager;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import java.util.function.IntConsumer;

/**
 * Picks any colour: a square of saturation and brightness, a hue bar under it, and, when asked
 * for, a bar for how see-through it is. Used by Personalise, the widget styles and the widget
 * maker.
 */
final class ColorPicker extends View {
    private final float[] hsv = new float[3];
    private int alpha = 255;
    private final boolean withAlpha;
    private IntConsumer listener;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF square = new RectF(), hue = new RectF(), see = new RectF();
    private Shader hueShader, checks;
    private int dragging = -1;

    ColorPicker(Context c, int color, boolean withAlpha) {
        super(c);
        this.withAlpha = withAlpha;
        ring.setStyle(Paint.Style.STROKE);
        setColor(color);
        setContentDescription("Colour");
    }

    void setListener(IntConsumer l) { listener = l; }

    void setColor(int color) {
        Color.colorToHSV(color | 0xFF000000, hsv);
        alpha = withAlpha ? Color.alpha(color) : 255;
        invalidate();
    }

    int color() { return (Color.HSVToColor(hsv) & 0x00FFFFFF) | (alpha << 24); }

    @Override
    protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        int height = Math.round(width * 0.62f) + Ui.dp(withAlpha ? 96 : 52);
        setMeasuredDimension(width, MeasureSpec.getMode(h) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(h) : height);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        float bar = Ui.dp(30), gap = Ui.dp(16), pad = Ui.dp(4);
        float bottom = h - pad;
        if (withAlpha) {
            see.set(pad, bottom - bar, w - pad, bottom);
            bottom -= bar + gap;
        }
        hue.set(pad, bottom - bar, w - pad, bottom);
        square.set(pad, pad, w - pad, bottom - bar - gap);
        int[] colors = new int[7];
        for (int i = 0; i < 7; i++) colors[i] = Color.HSVToColor(new float[] {i * 60f, 1, 1});
        hueShader = new LinearGradient(hue.left, 0, hue.right, 0, colors, null, Shader.TileMode.CLAMP);
        Bitmap b = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        b.setPixel(0, 0, 0xFF8A8A8A);
        b.setPixel(1, 1, 0xFF8A8A8A);
        b.setPixel(1, 0, 0xFFCFCFCF);
        b.setPixel(0, 1, 0xFFCFCFCF);
        checks = new BitmapShader(Bitmap.createScaledBitmap(b, Ui.dp(12), Ui.dp(12), false), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
    }

    @Override
    protected void onDraw(Canvas c) {
        float r = Ui.dp(14);
        int pure = Color.HSVToColor(new float[] {hsv[0], 1, 1});
        Shader across = new LinearGradient(square.left, 0, square.right, 0, 0xFFFFFFFF, pure, Shader.TileMode.CLAMP);
        Shader down = new LinearGradient(0, square.top, 0, square.bottom, 0x00000000, 0xFF000000, Shader.TileMode.CLAMP);
        paint.setShader(new ComposeShader(across, down, PorterDuff.Mode.SRC_OVER));
        c.drawRoundRect(square, r, r, paint);
        paint.setShader(hueShader);
        c.drawRoundRect(hue, hue.height() / 2, hue.height() / 2, paint);
        if (withAlpha) {
            paint.setShader(checks);
            c.drawRoundRect(see, see.height() / 2, see.height() / 2, paint);
            int solid = Color.HSVToColor(hsv);
            paint.setShader(new LinearGradient(see.left, 0, see.right, 0, solid & 0x00FFFFFF, solid, Shader.TileMode.CLAMP));
            c.drawRoundRect(see, see.height() / 2, see.height() / 2, paint);
        }
        paint.setShader(null);
        marker(c, square.left + hsv[1] * square.width(), square.top + (1 - hsv[2]) * square.height(), Color.HSVToColor(hsv));
        marker(c, hue.left + hsv[0] / 360f * hue.width(), hue.centerY(), pure);
        if (withAlpha) marker(c, see.left + alpha / 255f * see.width(), see.centerY(), color());
    }

    private void marker(Canvas c, float x, float y, int fill) {
        float r = Ui.dp(11);
        paint.setColor(fill | 0xFF000000);
        c.drawCircle(x, y, r, paint);
        ring.setStrokeWidth(Ui.dp(3));
        ring.setColor(0xFFFFFFFF);
        c.drawCircle(x, y, r, ring);
        ring.setStrokeWidth(Ui.dp(1));
        ring.setColor(0x66000000);
        c.drawCircle(x, y, r + Ui.dp(2), ring);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            float slop = Ui.dp(14);
            if (withAlpha && y >= see.top - slop && y <= see.bottom + slop) dragging = 2;
            else if (y >= hue.top - slop && y <= hue.bottom + slop) dragging = 1;
            else if (square.contains(x, y)) dragging = 0;
            else return false;
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (dragging < 0) return false;
        drag(x, y);
        if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) dragging = -1;
        return true;
    }

    /** Moves the marker being dragged; for tests too. */
    void drag(float x, float y) {
        if (dragging == 0 || (dragging < 0 && square.contains(x, y))) {
            hsv[1] = clamp((x - square.left) / square.width());
            hsv[2] = 1 - clamp((y - square.top) / square.height());
        } else if (dragging == 1) {
            hsv[0] = clamp((x - hue.left) / hue.width()) * 359.9f;
        } else if (dragging == 2) {
            alpha = Math.round(clamp((x - see.left) / see.width()) * 255);
        }
        invalidate();
        if (listener != null) listener.accept(color());
    }

    private static float clamp(float v) { return Math.max(0, Math.min(1, v)); }
}
