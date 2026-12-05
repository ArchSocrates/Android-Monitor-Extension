package test.display;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import java.util.Locale;

/** A line of dot-matrix text, centred in its box. */
final class DotText extends View {
    private String text = "";
    private final float cell;
    private final Paint on = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint off;

    DotText(Context c, float cell, int color, boolean showUnlitDots) {
        super(c);
        this.cell = cell;
        on.setColor(color);
        if (showUnlitDots) {
            off = new Paint(Paint.ANTI_ALIAS_FLAG);
            off.setColor((color & 0x00FFFFFF) | 0x1A000000);
        } else {
            off = null;
        }
    }

    void setText(String value) {
        value = value.toUpperCase(Locale.ROOT);
        if (value.equals(text)) return;
        boolean resize = DotFont.width(value, cell) != DotFont.width(text, cell);
        text = value;
        if (resize) requestLayout();
        invalidate();
    }

    void setColor(int color) {
        on.setColor(color);
        invalidate();
    }

    static float widthFor(String text, float cell) { return DotFont.width(text, cell); }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = (int) Math.ceil(DotFont.width(text, cell)) + getPaddingLeft() + getPaddingRight();
        int h = (int) Math.ceil(7 * cell) + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(resolveSize(Math.max(w, getSuggestedMinimumWidth()), wSpec), resolveSize(h, hSpec));
    }

    @Override
    protected void onDraw(Canvas c) {
        float x = (getWidth() - DotFont.width(text, cell)) / 2f;
        float y = (getHeight() - 7 * cell) / 2f;
        DotFont.draw(c, text, x, y, cell, on, off);
    }
}
