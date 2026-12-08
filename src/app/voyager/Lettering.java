package app.voyager;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;

import java.util.Locale;

/**
 * Voyager's lettering: clean capitals with wide spacing, sized by a "cell" so labels keep the
 * size the old dot-matrix ones had (a line of text is 7 cells tall).
 */
final class Lettering {
    private Lettering() { }

    private static final ThreadLocal<Paint> PAINT = new ThreadLocal<Paint>() {
        @Override protected Paint initialValue() {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
            p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            p.setLetterSpacing(0.14f);
            return p;
        }
    };

    static Paint paint(float cell, boolean display) {
        Paint p = PAINT.get();
        p.setTypeface(display ? Typeface.create("sans-serif-light", Typeface.NORMAL) : Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setLetterSpacing(display ? 0.32f : 0.14f);
        p.setTextSize(cell * (display ? 6.6f : 6.2f));
        return p;
    }

    /** Width in pixels of the text in capitals. */
    static float width(String text, float cell) { return width(text, cell, false); }

    static float width(String text, float cell, boolean display) {
        if (text.isEmpty()) return 0;
        Paint p = paint(cell, display);
        String t = text.toUpperCase(Locale.ROOT);
        // Letter spacing pads half a space before and after each letter; measureText counts it all.
        return p.measureText(t);
    }

    /** Draws the text in capitals with its top at `top`, centred in a 7-cell line, in the paint's colour. */
    static void draw(Canvas c, String text, float x, float top, float cell, Paint color, Paint unused) {
        draw(c, text, x, top, cell, color, false);
    }

    static void draw(Canvas c, String text, float x, float top, float cell, Paint color, boolean display) {
        Paint p = paint(cell, display);
        p.setColor(color.getColor());
        p.setAlpha(color.getAlpha());
        p.setTextAlign(Paint.Align.LEFT);
        Paint.FontMetrics fm = p.getFontMetrics();
        float cap = -fm.ascent * 0.72f;
        c.drawText(text.toUpperCase(Locale.ROOT), x, top + 3.5f * cell + cap / 2, p);
    }
}
