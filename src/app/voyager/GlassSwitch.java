package app.voyager;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** On/off capsule. The knob slides with a small spring; on glows ochre to rust. */
final class GlassSwitch extends View {
    private boolean on;
    private float position;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();

    GlassSwitch(Context c, boolean initial) {
        super(c);
        on = initial;
        position = initial ? 1 : 0;
        knob.setColor(Ui.WHITE);
    }

    boolean isOn() { return on; }

    void toggle() {
        on = !on;
        ValueAnimator a = ValueAnimator.ofFloat(position, on ? 1 : 0);
        a.setDuration(380);
        a.setInterpolator(Ui.SPRING);
        a.addUpdateListener(v -> {
            position = (float) v.getAnimatedValue();
            invalidate();
        });
        a.start();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        setMeasuredDimension(Ui.dp(52), Ui.dp(30));
    }

    @Override
    protected void onDraw(Canvas c) {
        float h = getHeight(), w = getWidth(), r = h / 2;
        float t = Math.max(0, Math.min(1, position));
        box.set(0, 0, w, h);
        track.setShader(null);
        track.setColor(0x33FFE6CC);
        c.drawRoundRect(box, r, r, track);
        track.setShader(new android.graphics.LinearGradient(0, 0, w, 0, Ui.OCHRE, Ui.RED, android.graphics.Shader.TileMode.CLAMP));
        track.setAlpha((int) (0xFF * t));
        c.drawRoundRect(box, r, r, track);
        track.setShader(null);
        track.setAlpha(255);
        float inset = Ui.dp(3);
        float x = r + (w - 2 * r) * position;
        c.drawCircle(x, r, r - inset, knob);
    }
}
