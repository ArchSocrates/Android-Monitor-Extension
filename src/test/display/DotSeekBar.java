package test.display;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** A seek bar made of a row of dots, with a glowing thumb. */
final class DotSeekBar extends View {
    interface Listener {
        void onScrub(float fraction);
        void onSeek(float fraction);
    }

    private final Paint played = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rest = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint core = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float fraction;
    private float thumbScale = 1;
    private ValueAnimator thumbAnimator;
    private Listener listener;

    DotSeekBar(Context c) {
        super(c);
        played.setColor(Ui.WHITE);
        rest.setColor(0x40FFFFFF);
        thumb.setColor(Ui.WHITE);
        core.setColor(Ui.RED);
        halo.setColor(0x33FFFFFF);
    }

    void setListener(Listener l) { listener = l; }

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
        int count = Math.max(2, (int) (w / Ui.dp(9)) + 1);
        float step = w / (count - 1);
        float r = Ui.dp(2.2f);
        for (int i = 0; i < count; i++) {
            float at = (float) i / (count - 1);
            c.drawCircle(pad + i * step, cy, r, at <= fraction ? played : rest);
        }
        float x = pad + fraction * w;
        if (thumbScale > 1) c.drawCircle(x, cy, Ui.dp(14) * thumbScale, halo);
        c.drawCircle(x, cy, Ui.dp(7) * thumbScale, thumb);
        c.drawCircle(x, cy, Ui.dp(2.6f) * thumbScale, core);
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
