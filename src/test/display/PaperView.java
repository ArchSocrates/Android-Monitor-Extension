package test.display;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.Layout;
import android.text.Spanned;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * White pages with a soft shadow behind a text view, like Docs' print layout. The text view is
 * as wide as a page; its padding is the page margins, and RichText.PageSpan moves lines that
 * would cross a margin onto the next page.
 */
final class PaperView extends FrameLayout {
    final TextView text;
    private int pageWidth = 1, pageHeight = 1, gap, shadow;
    private final Paint sheet = new Paint(Paint.ANTI_ALIAS_FLAG);

    PaperView(Context c, TextView text, int shadow) {
        super(c);
        this.text = text;
        this.shadow = shadow;
        setWillNotDraw(false);
        setClipChildren(false);
        sheet.setColor(0xFFFFFFFF);
        sheet.setShadowLayer(shadow * 0.8f, 0, shadow * 0.2f, 0x59000000);
        addView(text, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    void setGeometry(int width, int height, int gap) {
        pageWidth = Math.max(1, width);
        pageHeight = Math.max(1, height);
        this.gap = gap;
        requestLayout();
        invalidate();
    }

    int stride() { return pageHeight + gap; }

    private int pages() {
        Layout l = text.getLayout();
        int h = l == null ? 0 : l.getHeight();
        return h <= 0 ? 1 : (h - 1) / stride() + 1;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.makeMeasureSpec(pageWidth, MeasureSpec.EXACTLY);
        text.measure(w, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int h = pages() * stride() - gap;
        text.measure(w, MeasureSpec.makeMeasureSpec(Math.max(h, text.getMeasuredHeight()), MeasureSpec.EXACTLY));
        setMeasuredDimension(pageWidth + 2 * shadow, text.getMeasuredHeight() + 2 * shadow);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        text.layout(shadow, shadow, shadow + text.getMeasuredWidth(), shadow + text.getMeasuredHeight());
    }

    @Override
    protected void onDraw(Canvas c) {
        int n = pages();
        for (int k = 0; k < n; k++) {
            int top = shadow + k * stride();
            c.drawRect(shadow, top, shadow + pageWidth, top + pageHeight, sheet);
        }
    }

    // ---------------------------------------------------------------- caret and selection

    static RichText.PageSpan pageSpan(CharSequence s) {
        if (!(s instanceof Spanned)) return null;
        RichText.PageSpan[] g = ((Spanned) s).getSpans(0, s.length(), RichText.PageSpan.class);
        return g.length == 0 ? null : g[0];
    }

    /** Top of a line's text, below any space that moved it onto a new page. */
    static int lineTop(Layout l, RichText.PageSpan g, int line) {
        int top = l.getLineTop(line);
        return g == null ? top : g.drawTop(top, l.getLineBottom(line));
    }

    /** The selection, line by line, so it never covers the space between pages. */
    static void drawSelection(Canvas c, TextView v, int a, int b, Paint paint, Path path) {
        Layout l = v.getLayout();
        if (l == null || a == b) return;
        int s = Math.max(0, Math.min(a, b)), e = Math.min(Math.max(a, b), v.length());
        RichText.PageSpan g = pageSpan(v.getText());
        c.save();
        c.translate(v.getTotalPaddingLeft(), v.getTotalPaddingTop());
        for (int line = l.getLineForOffset(s), last = l.getLineForOffset(e); line <= last; line++) {
            int from = Math.max(s, l.getLineStart(line)), to = Math.min(e, l.getLineEnd(line));
            if (to < from) continue;
            path.reset();
            l.getSelectionPath(from, to, path);
            c.save();
            c.clipRect(0, lineTop(l, g, line), l.getWidth() + 1, l.getLineBottom(line));
            c.drawPath(path, paint);
            c.restore();
        }
        c.restore();
    }

    /** A text caret at the offset, as tall as its line's text. */
    static void drawCaret(Canvas c, TextView v, int offset, float width, Paint paint) {
        Layout l = v.getLayout();
        if (l == null || offset < 0 || offset > v.length()) return;
        int line = l.getLineForOffset(offset);
        float x = l.getPrimaryHorizontal(offset) + v.getTotalPaddingLeft();
        int top = lineTop(l, pageSpan(v.getText()), line) + v.getTotalPaddingTop();
        int bottom = l.getLineBottom(line) + v.getTotalPaddingTop();
        c.drawRect(x - width / 2, top, x + width / 2, bottom, paint);
    }
}
