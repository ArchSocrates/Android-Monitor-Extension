package app.voyager;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** A seek bar drawn as a fine line with tick marks; the played part glows ochre to rust, the thumb is a ring. */
final class LineSeekBar extends View {
    interface Listener {
        void onScrub(float fraction);
        void onSeek(float fraction);
    }

    private final Paint played = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rest = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint core = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint centre = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float fraction;
    private float thumbScale = 1;
    private ValueAnimator thumbAnimator;
    private Listener listener;

    LineSeekBar(Context c) {
        super(c);
        played.setStrokeCap(Paint.Cap.ROUND);
        rest.setColor(0x40F6ECDF);
        rest.setStrokeCap(Paint.Cap.ROUND);
        tick.setColor(Ui.OCHRE);
        tick.setStrokeWidth(Ui.dp(1.2f));
        tick.setStrokeCap(Paint.Cap.ROUND);
        thumb.setColor(Ui.WHITE);
        core.setColor(0xFF1C1512);
        centre.setColor(Ui.RED);
        halo.setColor(0x33E3A857);
    }

    void setListener(Listener l) { listener = l; }

    float fraction() { return fraction; }

    void setFraction(float f) {
        f = Math.max(0, Math.min(1, f));
        if (Math.abs(f - fraction) < 0.0001f) return;
        fraction = f;
        invalidate();
    }

    private float pad() { return Ui.dp(14); }

    @Override
    protected void onDraw(Canvas c) {
        float pad = pad(), w = getWidth() - 2 * pad, cy = getHeight() / 2f;
        float x = pad + fraction * w;
        rest.setStrokeWidth(Ui.dp(1.2f));
        c.drawLine(pad, cy, pad + w, cy, rest);
        // Fine ticks along the track, taller every fifth, like a ruler.
        int count = Math.max(2, (int) (w / Ui.dp(10)) + 1);
        float step = w / (count - 1);
        for (int i = 0; i < count; i++) {
            float tx = pad + i * step, len = Ui.dp(i % 5 == 0 ? 4.5f : 2.5f);
            Paint p = tx <= x ? tick : rest;
            c.drawLine(tx, cy - len, tx, cy + len, p);
        }
        if (fraction > 0) {
            played.setShader(new android.graphics.LinearGradient(pad, 0, Math.max(pad + 1, x), 0, Ui.OCHRE, Ui.RED, android.graphics.Shader.TileMode.CLAMP));
            played.setStrokeWidth(Ui.dp(2.4f));
            c.drawLine(pad, cy, x, cy, played);
        }
        if (thumbScale > 1) c.drawCircle(x, cy, Ui.dp(14) * thumbScale, halo);
        thumb.setStyle(Paint.Style.STROKE);
        thumb.setStrokeWidth(Ui.dp(2));
        c.drawCircle(x, cy, Ui.dp(7.5f) * thumbScale, core);
        c.drawCircle(x, cy, Ui.dp(7.5f) * thumbScale, thumb);
        c.drawCircle(x, cy, Ui.dp(2.2f) * thumbScale, centre);
    }

    private void grow(float target) {
        if (thumbAnimator != null) thumbAnimator.cancel();
        thumbAnimator = ValueAnimator.ofFloat(thumbScale, target);
        thumbAnimator.setDuration(target > 1 ? 160 : 420);
        thumbAnimator.setInterpolator(target > 1 ? Ui.EASE : Ui.SPRING);
        thumbAnimator.addUpdateListener(a -> {
            thumbScale = (float) a.getAnimatedValue();
            invalidate();
        });
        thumbAnimator.start();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float f = (e.getX() - pad()) / (getWidth() - 2 * pad());
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                grow(1.45f);
                setFraction(f);
                if (listener != null) listener.onScrub(fraction);
                return true;
            case MotionEvent.ACTION_MOVE:
                setFraction(f);
                if (listener != null) listener.onScrub(fraction);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                grow(1);
                setFraction(f);
                if (listener != null) listener.onSeek(fraction);
                return true;
            default:
                return true;
        }
    }
}
