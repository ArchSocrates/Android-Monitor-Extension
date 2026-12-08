package app.voyager;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

import java.util.Locale;

/**
 * A line of Voyager lettering, centred in its box. Display text (titles and empty screens) is
 * lighter and wider, with fine ruled lines on each side ending in a small dot.
 */
final class LineText extends View {
    private String text = "";
    private final float cell;
    private final boolean display;
    private final Paint on = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rule = new Paint(Paint.ANTI_ALIAS_FLAG);

    LineText(Context c, float cell, int color, boolean display) {
        super(c);
        this.cell = cell;
        this.display = display;
        on.setColor(color);
        rule.setStyle(Paint.Style.STROKE);
        rule.setStrokeCap(Paint.Cap.ROUND);
    }

    void setText(String value) {
        value = value.toUpperCase(Locale.ROOT);
        if (value.equals(text)) return;
        boolean resize = Lettering.width(value, cell, display) != Lettering.width(text, cell, display);
        text = value;
        setContentDescription(value.charAt(0) + value.substring(1).toLowerCase(Locale.ROOT));
        if (resize) requestLayout();
        invalidate();
    }

    void setColor(int color) {
        on.setColor(color);
        invalidate();
    }

    static float widthFor(String text, float cell) { return Lettering.width(text, cell); }

    /** Room on each side for a display title's ruled lines. */
    private float wing() { return display ? cell * 9 : 0; }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = (int) Math.ceil(Lettering.width(text, cell, display) + 2 * wing()) + getPaddingLeft() + getPaddingRight();
        int h = (int) Math.ceil(7 * cell) + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(resolveSize(Math.max(w, getSuggestedMinimumWidth()), wSpec), resolveSize(h, hSpec));
    }

    @Override
    protected void onDraw(Canvas c) {
        float tw = Lettering.width(text, cell, display);
        float x = (getWidth() - tw) / 2f;
        float y = (getHeight() - 7 * cell) / 2f;
        Lettering.draw(c, text, x, y, cell, on, display);
        if (!display) return;
        float cy = getHeight() / 2f, gap = cell * 2.2f, len = wing() - gap;
        rule.setStrokeWidth(Math.max(1f, cell * 0.22f));
        // Two fine lines each side, fading out away from the word, like an engraved title.
        for (int side = -1; side <= 1; side += 2) {
            float near = side < 0 ? x - gap : x + tw + gap, far = near + side * len;
            rule.setShader(new LinearGradient(near, 0, far, 0, Ui.OCHRE, Ui.OCHRE & 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawLine(near, cy - cell * 0.6f, far, cy - cell * 0.6f, rule);
            rule.setShader(new LinearGradient(near, 0, far, 0, Ui.RED, Ui.RED & 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawLine(near - side * cell * 1.5f, cy + cell * 0.6f, far + side * cell * -1.5f, cy + cell * 0.6f, rule);
            rule.setShader(null);
            rule.setColor(Ui.OCHRE);
            rule.setStyle(Paint.Style.FILL);
            c.drawCircle(near, cy - cell * 0.6f, cell * 0.45f, rule);
            rule.setStyle(Paint.Style.STROKE);
        }
    }
}
