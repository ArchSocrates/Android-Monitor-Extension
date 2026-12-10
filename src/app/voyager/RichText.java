package app.voyager;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.StaticLayout;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.AlignmentSpan;
import android.text.style.CharacterStyle;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.LineHeightSpan;
import android.text.style.MetricAffectingSpan;
import android.text.style.ReplacementSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The writing app's document: plain text plus spans.
 * Paragraph attributes (style or list, alignment, indent) are one span per paragraph each.
 * Character formats (bold, italic, underline, strikethrough, colour, highlight, size) are
 * ordinary spans. Reads and writes Word (.docx) and Markdown.
 */
final class RichText {
    // Paragraph styles and list kinds share one slot, as in the toolbar.
    static final int NORMAL = 0, TITLE = 1, H1 = 2, H2 = 3, H3 = 4, BULLET = 5, NUMBER = 6, CHECK = 7;
    static final String[] STYLE_NAMES = {"Normal text", "Title", "Heading 1", "Heading 2", "Heading 3"};
    static final int[] STYLE_PT = {11, 26, 20, 16, 14};
    static final int BASE_PT = 11;
    // Character formats.
    static final int BOLD = 0, ITALIC = 1, UNDERLINE = 2, STRIKE = 3, COLOR = 4, HIGHLIGHT = 5, SIZE = 6, FONT = 7, LAST = FONT;
    /** Stands in for an image, a table or a page break; its span draws it. */
    static final char OBJ = '￼';
    /** Fonts as Docs names them, and the bundled open font drawn for each (same metrics where one exists). */
    static final String[] FONT_NAMES = {"Arial", "Calibri", "Times New Roman", "Georgia", "Courier New", "Comic Sans MS",
            "Roboto", "Roboto Mono", "Lora", "Montserrat", "Playfair Display", "EB Garamond", "Oswald", "Caveat", "Pacifico", "Lobster"};
    static final String[] FONT_FILES = {"Arimo", "Carlito", "Tinos", "Gelasio", "Cousine", "ComicNeue",
            "Roboto", "RobotoMono", "Lora", "Montserrat", "PlayfairDisplay", "EBGaramond", "Oswald", "Caveat", "Pacifico", "Lobster"};

    /** Font index for a font name from a file, or -1. */
    static int fontIndex(String name) {
        if (name == null) return -1;
        String n = name.toLowerCase(Locale.ROOT).replace(" ", "");
        for (int i = 0; i < FONT_NAMES.length; i++) {
            if (n.equals(FONT_NAMES[i].toLowerCase(Locale.ROOT).replace(" ", "")) || n.equals(FONT_FILES[i].toLowerCase(Locale.ROOT))) return i;
        }
        switch (n) {
            case "helvetica": case "liberationsans": case "arialmt": return 0;
            case "times": case "liberationserif": case "timesnewromanpsmt": return 2;
            case "courier": case "liberationmono": return 4;
            default: return -1;
        }
    }

    /** Supplies the bundled typefaces; set by the app (null in tests). */
    interface Faces {
        /** The given font, keeping the bold and italic of the current typeface. */
        Typeface font(int index, Typeface current);
        /** The current typeface with bold or italic added, or null if it is not a bundled font. */
        Typeface style(Typeface current, int style);
    }
    static Faces faces;
    static final int LEFT = 0, CENTER = 1, RIGHT = 2;
    private static final int CAT_BLOCK = 0, CAT_ALIGN = 1, CAT_INDENT = 2;

    /** Width of one indent or list level, in pixels of the editor. Set by the editor. */
    static int margin = 40;
    /** Pixels per point in the editor. Set by the editor. */
    static float pxPerPt = 2;

    // ---------------------------------------------------------------- span types

    /** Title or heading: size relative to normal text, bold for headings. */
    static final class HeadingSpan extends MetricAffectingSpan {
        final int style;
        HeadingSpan(int style) { this.style = style; }
        private void apply(TextPaint p) {
            p.setTextSize(p.getTextSize() * STYLE_PT[style] / BASE_PT);
            if (style != TITLE) {
                Typeface t = faces == null ? null : faces.style(p.getTypeface(), Typeface.BOLD);
                p.setTypeface(t != null ? t : Typeface.create(p.getTypeface(), Typeface.BOLD));
            }
        }
        @Override public void updateMeasureState(TextPaint p) { apply(p); }
        @Override public void updateDrawState(TextPaint p) { apply(p); }
    }

    /** Bullet, number or checkbox in the margin. A ticked item is struck through and dimmed. */
    static final class ListSpan extends CharacterStyle implements LeadingMarginSpan {
        final int kind;
        final boolean checked;
        final int width;
        ListSpan(int kind, boolean checked, int width) {
            this.kind = kind;
            this.checked = checked;
            this.width = width;
        }
        @Override
        public void updateDrawState(TextPaint p) {
            if (kind == CHECK && checked) {
                p.setStrikeThruText(true);
                p.setColor((p.getColor() & 0x00FFFFFF) | 0x80000000);
            }
        }
        @Override public int getLeadingMargin(boolean first) { return width; }
        @Override
        public void drawLeadingMargin(Canvas c, Paint p, int x, int dir, int top, int baseline, int bottom,
                CharSequence text, int start, int end, boolean first, Layout layout) {
            if (!first || !(text instanceof Spanned)) return;
            Spanned s = (Spanned) text;
            if (start != paragraph(s, start)[0]) return;
            int level = indentAt(s, start);
            Paint.Style was = p.getStyle();
            float size = p.getTextSize(), cx = x + dir * width * 0.45f, cy = baseline - size * 0.33f;
            if (kind == NUMBER) {
                p.setStyle(Paint.Style.FILL);
                String label = label(number(s, start), level) + ".";
                c.drawText(label, x + dir * width * 0.78f - (dir > 0 ? p.measureText(label) : 0), baseline, p);
            } else if (kind == BULLET) {
                float r = size * 0.14f;
                if (level % 3 == 1) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(size * 0.06f);
                    c.drawCircle(cx, cy, r, p);
                } else if (level % 3 == 2) {
                    p.setStyle(Paint.Style.FILL);
                    c.drawRect(cx - r, cy - r, cx + r, cy + r, p);
                } else {
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(cx, cy, r, p);
                }
            } else {
                float h = size * 0.36f;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(size * 0.07f);
                c.drawRoundRect(new RectF(cx - h, cy - h, cx + h, cy + h), h * 0.3f, h * 0.3f, p);
                if (checked) {
                    c.drawLine(cx - h * 0.5f, cy, cx - h * 0.1f, cy + h * 0.45f, p);
                    c.drawLine(cx - h * 0.1f, cy + h * 0.45f, cx + h * 0.55f, cy - h * 0.45f, p);
                }
            }
            p.setStyle(was);
        }
    }

    static final class AlignSpan implements AlignmentSpan {
        final int align;
        AlignSpan(int align) { this.align = align; }
        @Override
        public Layout.Alignment getAlignment() {
            return align == CENTER ? Layout.Alignment.ALIGN_CENTER
                    : align == RIGHT ? Layout.Alignment.ALIGN_OPPOSITE : Layout.Alignment.ALIGN_NORMAL;
        }
    }

    static final class IndentSpan implements LeadingMarginSpan {
        final int level;
        final int width;
        IndentSpan(int level, int width) {
            this.level = level;
            this.width = width;
        }
        @Override public int getLeadingMargin(boolean first) { return level * width; }
        @Override
        public void drawLeadingMargin(Canvas c, Paint p, int x, int dir, int top, int baseline, int bottom,
                CharSequence text, int start, int end, boolean first, Layout layout) { }
    }

    /** A font size in points, independent of the paragraph style, like Docs. */
    static final class SizeSpan extends MetricAffectingSpan {
        final int pt;
        final float pxPerPoint;
        SizeSpan(int pt, float pxPerPoint) {
            this.pt = pt;
            this.pxPerPoint = pxPerPoint;
        }
        @Override public void updateMeasureState(TextPaint p) { p.setTextSize(pt * pxPerPoint); }
        @Override public void updateDrawState(TextPaint p) { p.setTextSize(pt * pxPerPoint); }
    }

    /** Highlight colour behind the text; highlighted text is drawn dark so it stays readable. */
    static final class HighlightSpan extends CharacterStyle {
        final int color;
        HighlightSpan(int color) { this.color = color; }
        @Override
        public void updateDrawState(TextPaint p) {
            p.bgColor = color;
            p.setColor(0xFF111111);
        }
    }


    /** Bold or italic that switches to the font's real bold face when there is one. */
    static final class FaceSpan extends StyleSpan {
        FaceSpan(int style) { super(style); }
        private boolean face(TextPaint p) {
            Typeface t = faces == null ? null : faces.style(p.getTypeface(), getStyle());
            if (t == null) return false;
            p.setTypeface(t);
            return true;
        }
        @Override public void updateDrawState(TextPaint p) { if (!face(p)) super.updateDrawState(p); }
        @Override public void updateMeasureState(TextPaint p) { if (!face(p)) super.updateMeasureState(p); }
    }

    /** A font from the font menu. Index 0 (Arial) is the default and has no span. */
    static final class FontSpan extends MetricAffectingSpan {
        final int font;
        FontSpan(int font) { this.font = font; }
        private void apply(TextPaint p) { if (faces != null) p.setTypeface(faces.font(font, p.getTypeface())); }
        @Override public void updateMeasureState(TextPaint p) { apply(p); }
        @Override public void updateDrawState(TextPaint p) { apply(p); }
    }

    /** Places a character format; fonts go before bold and italic so those pick the font's bold face. */
    static void place(Spannable s, Object span, int a, int b, int flags) {
        if (span instanceof FontSpan) flags |= 50 << Spanned.SPAN_PRIORITY_SHIFT;
        s.setSpan(span, a, b, flags);
    }

    /**
     * Lays the text out on pages: spaces lines 1.15 apart like Docs, and moves a line that would
     * cross the bottom margin to the top of the next page. Positions are in layout pixels, where
     * page k's writing area runs from k * stride to k * stride + content. It is an UpdateLayout
     * span, so adding or removing it lays the whole text out again; without that, the editor kept
     * lines laid out before it was added, unspaced.
     */
    static final class PageSpan implements LineHeightSpan, android.text.style.UpdateLayout {
        final int stride, content, cap;
        final float spacing;
        /** For the editor: where an already laid-out line starts, as the layout redoes only part of the text. */
        interface Tops { int topOf(int offset); }
        Tops tops;
        private int base;
        PageSpan(int stride, int content, float spacing, int cap) {
            this.stride = Math.max(1, stride);
            this.content = Math.max(1, content);
            this.spacing = spacing;
            this.cap = cap;
        }
        PageSpan scaled(float f) {
            return new PageSpan(Math.round(stride * f), Math.round(content * f), spacing, Math.round(cap * f));
        }
        // Android hands the next line of a paragraph the metrics this span returned for the line
        // before, so the spacing would pile up down a long paragraph. The last line's metrics, as
        // given and as returned, let the next line start again from its own.
        private int lastEnd = -1, inAscent, inDescent, inTop, inBottom, outAscent, outDescent, outTop, outBottom;
        @Override
        public void chooseHeight(CharSequence text, int start, int end, int spanstartv, int v, Paint.FontMetricsInt fm) {
            if (start == lastEnd && fm.ascent == outAscent && fm.descent == outDescent && fm.top == outTop && fm.bottom == outBottom) {
                fm.ascent = inAscent;
                fm.descent = inDescent;
                fm.top = inTop;
                fm.bottom = inBottom;
            }
            inAscent = fm.ascent;
            inDescent = fm.descent;
            inTop = fm.top;
            inBottom = fm.bottom;
            choose(text, start, end, v, fm);
            lastEnd = end;
            outAscent = fm.ascent;
            outDescent = fm.descent;
            outTop = fm.top;
            outBottom = fm.bottom;
        }
        private void choose(CharSequence text, int start, int end, int v, Paint.FontMetricsInt fm) {
            // A layout pass starts at v = 0; when it starts mid-text, it is redoing part of the editor's layout.
            if (v == 0) base = start == 0 || tops == null ? 0 : tops.topOf(start);
            int abs = base + v;
            int h = fm.descent - fm.ascent;
            fm.descent += Math.round(Math.min(h, cap) * spacing);
            fm.bottom = fm.descent;
            fm.top = fm.ascent;
            int k = abs / stride, off = abs - k * stride;
            TableSpan table = tableIn(text, start, end);
            if (table != null) {
                // A table carries on onto the next pages a row at a time.
                int[] split = table.paginate(this, abs, stride, content);
                fm.ascent -= split[0];
                fm.top = fm.ascent;
                fm.descent += split[1];
                fm.bottom = fm.descent;
            } else if (hasBreak(text, start, end)) {
                // A page break: this line runs to the top of the next page.
                fm.descent = fm.ascent + (k + 1) * stride - abs;
                fm.bottom = fm.descent;
            } else if (off > 0 && off + fm.descent - fm.ascent > content) {
                fm.ascent -= (k + 1) * stride - abs;
                fm.top = fm.ascent;
            }
        }
        static boolean hasBreak(CharSequence text, int start, int end) {
            if (!(text instanceof Spanned)) return false;
            Spanned s = (Spanned) text;
            for (Object o : s.getSpans(start, end, PageBreakSpan.class)) {
                int a = s.getSpanStart(o);
                if (a >= start && a < end) return true;
            }
            return false;
        }
        /** Top of a line's own content: below the space that moved it to a new page. */
        int drawTop(int top, int bottom) {
            int k = top / stride;
            return top % stride != 0 && bottom > (k + 1) * stride ? (k + 1) * stride : top;
        }
        /** Top of a laid-out line's own content, tables included. */
        int drawTop(Layout l, int line) {
            int top = l.getLineTop(line);
            TableSpan t = tableIn(l.getText(), l.getLineStart(line), l.getLineEnd(line));
            if (t != null && t.pagedAt(this, top)) return top + t.pushedBy();
            return drawTop(top, l.getLineBottom(line));
        }
        /** Whether a laid-out line sits where this span would put it now. */
        boolean placed(Layout l, int line, boolean pageBreak) {
            TableSpan t = tableIn(l.getText(), l.getLineStart(line), l.getLineEnd(line));
            if (t != null) return t.pagedAt(this, l.getLineTop(line));
            return placed(l.getLineTop(line), l.getLineBottom(line), pageBreak);
        }
        /** Whether a laid-out line sits where this span would put it now. */
        boolean placed(int top, int bottom, boolean pageBreak) {
            int k = top / stride, off = top - k * stride;
            if (pageBreak) return bottom == (k + 1) * stride;
            int own = drawTop(top, bottom);
            if (own != top) return off + bottom - own > content;
            return off == 0 || off + bottom - top <= content;
        }
    }

    /** Ends the page: what follows starts on the next one. Draws nothing, like Docs. */
    static final class PageBreakSpan extends ReplacementSpan {
        @Override public int getSize(Paint p, CharSequence t, int s, int e, Paint.FontMetricsInt fm) { return 0; }
        @Override public void draw(Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, Paint p) { }
    }

    /** An image's file bytes and its decoded picture, shared by every copy of its span. */
    static final class Picture {
        final byte[] data;
        final String type;
        Bitmap bitmap;
        Picture(byte[] data, String type, Bitmap bitmap) {
            this.data = data;
            this.type = type;
            this.bitmap = bitmap;
        }
        Bitmap bitmap() {
            if (bitmap == null && data != null) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(data, 0, data.length, o);
                int sample = 1;
                while (Math.max(o.outWidth, o.outHeight) / sample > 2048) sample *= 2;
                o = new BitmapFactory.Options();
                o.inSampleSize = sample;
                bitmap = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            }
            return bitmap;
        }
    }

    /** An image in the text, sized in points like Docs. */
    static final class PictureSpan extends ReplacementSpan {
        final Picture picture;
        final float widthPt, heightPt, pxPerPoint;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        PictureSpan(Picture picture, float widthPt, float heightPt, float pxPerPoint) {
            this.picture = picture;
            this.widthPt = widthPt;
            this.heightPt = heightPt;
            this.pxPerPoint = pxPerPoint;
        }
        int width() { return Math.max(1, Math.round(widthPt * pxPerPoint)); }
        int height() { return Math.max(1, Math.round(heightPt * pxPerPoint)); }
        @Override
        public int getSize(Paint p, CharSequence t, int s, int e, Paint.FontMetricsInt fm) {
            if (fm != null) {
                fm.ascent = fm.top = -height();
            }
            return width();
        }
        @Override
        public void draw(Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, Paint p) {
            Bitmap b = picture.bitmap();
            if (b != null) c.drawBitmap(b, null, new RectF(x, y - height(), x + width(), y), paint);
        }
    }

    /**
     * A table drawn in the text. It keeps Word's formatting: text with its own fonts, sizes and
     * colours in each cell, merged cells, shading, borders cell by cell, where text sits in each
     * cell, text direction and wrapping, row heights, header rows, the table's width, alignment,
     * cell margins and AutoFit. Like Word, a table that reaches the bottom of a page carries on at
     * the top of the next one, a whole row at a time, with its header rows repeated (see paginate).
     */
    static final class TableSpan extends ReplacementSpan {
        final Table table;
        /** Each cell's text without formatting. */
        final String[][] cells;
        final float[] cols;
        /** The writing width: the line the table sits on. */
        final int width;
        final float pxPerPoint;
        private float laidSize = -1;
        private Typeface laidFace;
        private StaticLayout[][] layouts;
        private int[] rowHeights, rowTops;
        private int total;
        /** The table's own width, its left edge on the line, and the column widths it is drawn with. */
        private int tableW, ox;
        private float[] eff;
        /** Space added above each row to move it onto a later page; set by the page layout. */
        private int[] shift;
        /** The page layout that set shift, where the line started, and how far the whole table moved down. */
        private Object pagedBy;
        private int pagedTop, pushed;
        /** Where the header rows are drawn again, at the top of each page the table carries on to. */
        private int[] repeats = new int[0];
        TableSpan(String[][] cells, float[] cols, int width, float pxPerPoint) {
            this(new Table(cells, cols), width, pxPerPoint);
        }
        TableSpan(Table table, int width, float pxPerPoint) {
            this.table = table;
            this.cells = table.plain();
            this.cols = table.cols;
            this.width = Math.max(1, width);
            this.pxPerPoint = pxPerPoint;
            this.eff = table.cols;
            this.tableW = Math.max(1, Math.round(this.width * table.widthPct / 100f));
            this.ox = table.tableAlign == 1 ? (this.width - tableW) / 2 : table.tableAlign == 2 ? this.width - tableW : 0;
        }
        int rows() { return table.rows(); }
        int columns() { return table.columns(); }
        /** Cell margins in pixels: left and right, top and bottom. */
        int padX() { return Math.max(1, Math.round(table.padH * pxPerPoint)); }
        int padY() { return Math.max(0, Math.round(table.padV * pxPerPoint)); }
        int pad() { return padX(); }
        float line() { return Math.max(1f, 0.75f * pxPerPoint); }
        /** Where column c starts, from the line's left edge (c == columns() is the table's right edge). */
        int colX(int c) {
            float f = 0;
            for (int i = 0; i < c && i < eff.length; i++) f += eff[i];
            return ox + Math.round(f * tableW);
        }
        /** The table's own width on the line. */
        int tableWidth() { return tableW; }
        private int moved(int r) { return shift == null || r >= shift.length || r < 0 ? 0 : shift[r]; }
        /** Where row r starts on the page, from the table's top, page gaps included. */
        int rowY(Paint p, int r) {
            layout(p);
            return r >= rows() ? rowTops[r] + moved(r - 1) : rowTops[r] + moved(r);
        }
        /** Row heights in points, as drawn. */
        float[] rowHeightsPt(Paint p) {
            layout(p);
            float[] out = new float[rows()];
            for (int r = 0; r < out.length; r++) out[r] = rowHeights[r] / pxPerPoint;
            return out;
        }
        /** Column widths as drawn, as shares of the table's width (they differ from the table's own with AutoFit to contents). */
        float[] drawnColumns(Paint p) {
            layout(p);
            return eff.clone();
        }
        private int rowBottom(int r) { return rowTops[r + 1] + moved(r); }
        /** The box of a cell's whole area, from the line's left and the table's top (across a page gap if it is split). */
        android.graphics.Rect cellBox(Paint p, int r, int c) {
            layout(p);
            int[] e = table.extent(r, c);
            return new android.graphics.Rect(colX(e[1]), rowTops[e[0]] + moved(e[0]), colX(e[3] + 1), rowBottom(e[2]));
        }
        /** The cell under a point measured from the line's left and the table's top, or null outside it. */
        int[] cellAt(Paint p, float x, float y) {
            layout(p);
            if (x < colX(0) || y < 0 || x > colX(columns()) || y > drawnHeight()) return null;
            int r = rows() - 1, c = columns() - 1;
            for (int i = 0; i < rows(); i++) if (y < rowBottom(i)) { r = i; break; }
            for (int i = 0; i < columns(); i++) if (x < colX(i + 1)) { c = i; break; }
            return new int[] {r, c};
        }
        private static Layout.Alignment alignment(int position) {
            switch (position % 3) {
                case 1: return Layout.Alignment.ALIGN_CENTER;
                case 2: return Layout.Alignment.ALIGN_OPPOSITE;
                default: return Layout.Alignment.ALIGN_NORMAL;
            }
        }
        private TextPaint paint(Paint p, boolean bold) {
            TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            tp.setTextSize(p.getTextSize());
            Typeface face = p.getTypeface();
            if (bold) {
                Typeface real = faces == null ? null : faces.style(face, Typeface.BOLD);
                face = real != null ? real : Typeface.create(face, Typeface.BOLD);
            }
            tp.setTypeface(face);
            tp.setColor(0xFF1F1F1F);
            return tp;
        }
        private StaticLayout build(CharSequence text, TextPaint tp, int w, int position) {
            return StaticLayout.Builder.obtain(text, 0, text.length(), tp, Math.max(1, w))
                    .setAlignment(alignment(position))
                    .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                    .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                    .setIncludePad(false).setLineSpacing(0, 1.15f).build();
        }
        private void layout(Paint p) {
            if (layouts != null && laidSize == p.getTextSize() && laidFace == p.getTypeface()) return;
            laidSize = p.getTextSize();
            laidFace = p.getTypeface();
            TextPaint plain = paint(p, false), bold = paint(p, true);
            int n = rows(), w = columns(), px = padX(), py = padY();
            int[] before = rowHeights;
            float[] beforeEff = eff;
            // AutoFit to contents: each column as wide as its widest line, the table no wider than the line.
            eff = table.cols;
            tableW = Math.max(1, Math.round(width * table.widthPct / 100f));
            if (table.autofit == Table.CONTENTS && w > 0) {
                float[] natural = new float[w];
                for (int r = 0; r < n; r++) {
                    for (int c = 0; c < w; c++) {
                        if (!table.anchor(r, c) || table.extent(r, c)[3] != c || table.dir[r][c] != Table.HORIZONTAL) continue;
                        float d = Layout.getDesiredWidth(table.rich(r, c), table.boldAt(r, c) ? bold : plain);
                        natural[c] = Math.max(natural[c], d + 2 * px + 2);
                    }
                }
                float sum = 0, least = 0.4f * 72 * pxPerPoint;
                for (int c = 0; c < w; c++) {
                    natural[c] = Math.max(natural[c], least);
                    sum += natural[c];
                }
                tableW = Math.max(1, Math.round(Math.min(sum, width)));
                eff = new float[w];
                for (int c = 0; c < w; c++) eff[c] = natural[c] / sum;
            }
            ox = table.tableAlign == 1 ? (width - tableW) / 2 : table.tableAlign == 2 ? width - tableW : 0;
            layouts = new StaticLayout[n][w];
            rowHeights = new int[n];
            int least = Math.round(laidSize * 1.15f) + 2 * py;
            // Rows first take the height of their single-row cells ...
            int[] need = new int[n];
            for (int r = 0; r < n; r++) {
                need[r] = least;
                for (int c = 0; c < w; c++) {
                    if (!table.anchor(r, c)) continue;
                    int[] e = table.extent(r, c);
                    int cw = Math.max(1, colX(e[3] + 1) - colX(e[1]) - 2 * px);
                    CharSequence text = table.rich(r, c);
                    TextPaint tp = table.boldAt(r, c) ? bold : plain;
                    int d = table.dir[r][c];
                    StaticLayout l;
                    int h;
                    if (d != Table.HORIZONTAL) {
                        // Turned text: a line as long as the text, standing in the cell.
                        int len = (int) Math.ceil(Layout.getDesiredWidth(text, tp)) + 1;
                        l = build(text, tp, len, table.align[r][c]);
                        h = len + 2 * py;
                    } else {
                        int lw = table.nowrap[r][c] ? Math.max(cw, (int) Math.ceil(Layout.getDesiredWidth(text, tp)) + 1) : cw;
                        l = build(text, tp, lw, table.align[r][c]);
                        h = l.getHeight() + 2 * py;
                    }
                    layouts[r][c] = l;
                    if (e[0] == e[2]) need[r] = Math.max(need[r], h);
                }
            }
            for (int r = 0; r < n; r++) {
                float set = table.rowPt[r] * pxPerPoint;
                switch (table.rowRule[r]) {
                    case Table.EXACTLY: rowHeights[r] = Math.max(1, Math.round(set)); break;
                    case Table.AT_LEAST: rowHeights[r] = Math.max(need[r], Math.round(set)); break;
                    default: rowHeights[r] = need[r];
                }
            }
            // ... then a merged cell that still needs room makes its last row taller.
            for (int r = 0; r < n; r++) {
                for (int c = 0; c < w; c++) {
                    if (layouts[r][c] == null) continue;
                    int[] e = table.extent(r, c);
                    if (e[0] == e[2] || table.rowRule[e[2]] == Table.EXACTLY) continue;
                    int have = 0;
                    for (int i = e[0]; i <= e[2]; i++) have += rowHeights[i];
                    int want = table.dir[r][c] != Table.HORIZONTAL ? layouts[r][c].getWidth() + 2 * py : layouts[r][c].getHeight() + 2 * py;
                    if (want > have) rowHeights[e[2]] += want - have;
                }
            }
            rowTops = new int[n + 1];
            for (int r = 0; r < n; r++) rowTops[r + 1] = rowTops[r] + rowHeights[r];
            total = rowTops[n];
            // The page split holds as long as the rows keep their heights.
            if (!Arrays.equals(before, rowHeights) || !Arrays.equals(beforeEff, eff)) {
                shift = null;
                pagedBy = null;
            }
        }
        /** Height without page gaps. */
        int height(Paint p) {
            layout(p);
            return total;
        }
        /** Height on the page, with the gaps where it carries on onto the next page. */
        int drawnHeight() { return total + moved(rows() - 1); }

        /**
         * Splits the table between rows where pages end, like Word: a row that would cross the
         * bottom of the writing area starts at the top of the next page instead, below the header
         * rows drawn again. If even the first row doesn't fit, the whole table starts on the next
         * page. Positions are those of RichText.PageSpan. Returns how far the table's top moves
         * down and the space the page gaps add below it.
         */
        int[] paginate(Object by, int top, int stride, int content) {
            int n = rows();
            shift = new int[n];
            pushed = 0;
            int k = top / stride, off = top - k * stride;
            if (n > 0 && off > 0 && off + rowHeights[0] > content) pushed = (k + 1) * stride - top;
            int y = top + pushed;
            int head = Math.min(table.headerRows, n);
            boolean repeat = head > 0 && head < n && rowTops[head] < content / 2 && !table.mergedDown(0, head);
            ArrayList<Integer> again = new ArrayList<>();
            for (int r = 0; r < n; r++) {
                int page = y / stride, at = y - page * stride;
                if (r > 0 && at > 0 && at + rowHeights[r] > content) {
                    y = (page + 1) * stride;
                    if (repeat && r >= head) {
                        again.add(y - (top + pushed));
                        y += rowTops[head];
                    }
                }
                shift[r] = y - (top + pushed + rowTops[r]);
                y += rowHeights[r];
            }
            repeats = new int[again.size()];
            for (int i = 0; i < repeats.length; i++) repeats[i] = again.get(i);
            pagedBy = by;
            pagedTop = top;
            return new int[] {pushed, n == 0 ? 0 : shift[n - 1]};
        }
        /** Whether the given page layout split this table for a line starting at top. */
        boolean pagedAt(Object by, int top) { return pagedBy == by && pagedTop == top; }
        int pushedBy() { return pushed; }

        @Override
        public int getSize(Paint p, CharSequence t, int s, int e, Paint.FontMetricsInt fm) {
            layout(p);
            if (fm != null) fm.ascent = fm.top = -total;
            return width;
        }

        @Override
        public void draw(Canvas c, CharSequence t, int s, int e, float x, int top, int y, int bottom, Paint p) {
            layout(p);
            float y0 = y - total;
            for (int r = 0; r < rows(); r++) {
                for (int col = 0; col < columns(); col++) {
                    if (layouts[r][col] != null) drawArea(c, x, y0, r, col, true, 0);
                }
            }
            // The header rows again at the top of each later page.
            if (shift != null) {
                for (int at : repeats) {
                    for (int r = 0; r < Math.min(table.headerRows, rows()); r++) {
                        for (int col = 0; col < columns(); col++) {
                            if (layouts[r][col] != null) drawArea(c, x, y0, r, col, false, at);
                        }
                    }
                }
            }
        }

        /**
         * Draws one cell's area: shading, text, then borders. When paged, each run of rows on one
         * page is a box of its own; otherwise the area is drawn whole, `offset` below the table's top.
         */
        private void drawArea(Canvas c, float x, float y0, int r, int col, boolean paged, int offset) {
            StaticLayout l = layouts[r][col];
            int[] ex = table.extent(r, col);
            int left = colX(ex[1]), right = colX(ex[3] + 1);
            ArrayList<float[]> pieces = new ArrayList<>();
            for (int a = ex[0]; a <= ex[2]; ) {
                int b = a;
                if (paged) while (b < ex[2] && moved(b + 1) == moved(a)) b++;
                else b = ex[2];
                pieces.add(paged ? new float[] {rowTops[a] + moved(a), rowBottom(b), a, b} : new float[] {offset + rowTops[a], offset + rowTops[b + 1], a, b});
                a = b + 1;
            }
            int shade = table.fill[r][col];
            Paint fill = new Paint();
            for (float[] piece : pieces) {
                if (shade != 0) {
                    fill.setColor(shade);
                    c.drawRect(x + left, y0 + piece[0], x + right, y0 + piece[1], fill);
                }
            }
            drawText(c, x, y0, r, col, l, ex, left, right, paged, offset, pieces);
            int[] sides = table.edges[r][col];
            int n = rows();
            for (float[] piece : pieces) {
                int a = (int) piece[2], b = (int) piece[3];
                boolean top = a == 0 || paged && moved(a) != moved(a - 1);
                boolean bottom = b == n - 1 || (paged ? moved(b + 1) != moved(b) : b == table.headerRows - 1);
                drawSides(c, x + left, y0 + piece[0], x + right, y0 + piece[1], sides, top, bottom, x + colX(0), x + colX(columns()));
            }
        }

        private void drawText(Canvas c, float x, float y0, int r, int col, StaticLayout l, int[] ex, int left, int right,
                boolean paged, int offset, ArrayList<float[]> pieces) {
            int px = padX(), py = padY();
            int boxTop = rowTops[ex[0]], boxH = rowTops[ex[2] + 1] - boxTop;
            int d = table.dir[r][col], position = table.align[r][col];
            if (d != Table.HORIZONTAL) {
                // Turned text, clipped to each piece of the cell.
                int innerW = right - left - 2 * px, free = innerW - l.getHeight();
                int h = position % 3;
                float across = h == 0 ? 0 : h == 1 ? free / 2f : free;
                int v = position / 3, along = boxH - 2 * py - l.getWidth();
                float down = Math.max(0, v == 0 ? 0 : v == 1 ? along / 2f : along);
                for (float[] piece : pieces) {
                    c.save();
                    c.clipRect(x + left, y0 + piece[0], x + right, y0 + piece[1]);
                    float baseTop = y0 + (paged ? boxTop + moved(ex[0]) : offset + boxTop);
                    if (d == Table.DOWN) {
                        c.translate(x + right - px - across, baseTop + py + down);
                        c.rotate(90);
                    } else {
                        c.translate(x + left + px + across, baseTop + boxH - py - down);
                        c.rotate(-90);
                    }
                    l.draw(c);
                    c.restore();
                }
                return;
            }
            int free = boxH - 2 * py - l.getHeight();
            int v = position / 3;
            float dy = Math.max(0, v == 1 ? free / 2f : v == 2 ? free : 0);
            float textTop = boxTop + py + dy;
            if (!paged || moved(ex[2]) == moved(ex[0])) {
                float shiftNow = paged ? moved(ex[0]) : offset;
                c.save();
                c.clipRect(x + left, y0 + boxTop + shiftNow, x + right, y0 + boxTop + boxH + shiftNow);
                c.translate(x + left + px, y0 + textTop + shiftNow);
                l.draw(c);
                c.restore();
                return;
            }
            // Lines of a split cell follow the row they fall in onto the next page; a line that
            // would cross the end of a page starts the next page instead, and the lines after it
            // move down with it.
            float extra = 0, areaEnd = rowTops[ex[2] + 1];
            for (int i = 0; i < l.getLineCount(); i++) {
                float ly = textTop + l.getLineTop(i) + extra, lh = l.getLineBottom(i) - l.getLineTop(i);
                int rr = ex[0];
                while (rr < ex[2] && ly >= rowTops[rr + 1]) rr++;
                int last = rr;
                while (last < ex[2] && moved(last + 1) == moved(rr)) last++;
                if (last < ex[2] && ly + lh > rowTops[last + 1]) {
                    extra += rowTops[last + 1] + py - ly;
                    ly = rowTops[last + 1] + py;
                    rr = last + 1;
                }
                if (ly + lh > areaEnd + 1) break; // no room left in the cell
                float dyLine = moved(rr);
                c.save();
                c.clipRect(x + left, y0 + ly + dyLine, x + right, y0 + ly + lh + dyLine);
                c.translate(x + left + px, y0 + textTop + extra + dyLine);
                l.draw(c);
                c.restore();
            }
        }

        /**
         * A cell's four borders, each in its own weight and colour. Lines between cells sit on the
         * boundary (both cells draw the same line); lines at the table's edge, or where it breaks
         * across a page, stay inside it.
         */
        private void drawSides(Canvas c, float l, float t, float r, float b, int[] sides, boolean outerTop, boolean outerBottom,
                float leftEdge, float rightEdge) {
            Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeCap(Paint.Cap.SQUARE);
            boolean outerLeft = l <= leftEdge + 0.5f, outerRight = r >= rightEdge - 0.5f;
            for (int side = 0; side < 4; side++) {
                int v = sides[side];
                if (v == 0) continue;
                float w = Math.max(1f, Table.weight(v) / 8f * pxPerPoint);
                pen.setStrokeWidth(w);
                pen.setColor(Table.color(v));
                float h = w / 2;
                float ll = outerLeft ? l + h : l, rr = outerRight ? r - h : r;
                float tt = outerTop ? t + h : t, bb = outerBottom ? b - h : b;
                switch (side) {
                    case Table.TOP: c.drawLine(ll, tt, rr, tt, pen); break;
                    case Table.BOTTOM: c.drawLine(ll, bb, rr, bb, pen); break;
                    case Table.LEFT: c.drawLine(ll, tt, ll, bb, pen); break;
                    default: c.drawLine(rr, tt, rr, bb, pen); break;
                }
            }
        }
        TableSpan with(String[][] newCells, float[] newCols) { return new TableSpan(newCells, newCols, width, pxPerPoint); }
        TableSpan with(Table t) { return new TableSpan(t, width, pxPerPoint); }
    }

    /** The table on a line, if any. */
    static TableSpan tableIn(CharSequence text, int start, int end) {
        if (!(text instanceof Spanned)) return null;
        Spanned s = (Spanned) text;
        for (TableSpan t : s.getSpans(start, end, TableSpan.class)) {
            int a = s.getSpanStart(t);
            if (a >= start && a < end) return t;
        }
        return null;
    }

    /** A cell's text, keeping only character formats (no spelling marks or words being typed). */
    static CharSequence cellText(CharSequence s) {
        if (!(s instanceof Spanned)) return s == null ? "" : s.toString();
        Spanned in = (Spanned) s;
        android.text.SpannableString out = new android.text.SpannableString(in.toString());
        boolean any = false;
        for (Object span : in.getSpans(0, in.length(), Object.class)) {
            boolean keep = false;
            for (int k = BOLD; k <= LAST; k++) if (isKind(span, k)) keep = true;
            if (!keep) continue;
            int a = in.getSpanStart(span), b = in.getSpanEnd(span);
            if (a < 0 || (a == b && a != in.length())) continue;
            int flags = in.getSpanFlags(span) & ~Spanned.SPAN_COMPOSING;
            out.setSpan(span, a, b, flags);
            any = true;
        }
        return any ? out : in.toString();
    }

    static float[] equalColumns(int n) {
        float[] f = new float[n];
        Arrays.fill(f, 1f / n);
        return f;
    }

    /** Puts an image, table or page break in its own paragraph at the caret. Returns where the caret goes. */
    static int insertBlock(Editable e, int at, Object span) {
        int[] para = paragraph(e, at);
        int obj = at;
        StringBuilder add = new StringBuilder();
        if (at > para[0]) {
            add.append('\n');
            obj++;
        }
        add.append(OBJ).append('\n');
        e.insert(at, add);
        e.setSpan(span, obj, obj + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        normalize(e);
        // The object's own paragraph is plain: no list, heading or indent.
        setBlock(e, obj, NORMAL, false);
        setIndent(e, obj, 0);
        return obj + 2;
    }

    /** Images no wider or taller than the writing area, and tables as wide as it. */
    static void fitBlocks(Editable e, float pxPerPoint, int contentWidth, int contentHeight) {
        for (PictureSpan p : e.getSpans(0, e.length(), PictureSpan.class)) {
            float w = p.widthPt, h = p.heightPt;
            float maxW = contentWidth / pxPerPoint, maxH = contentHeight * 0.95f / pxPerPoint;
            float f = Math.min(1, Math.min(maxW / w, maxH / h));
            replace(e, p, new PictureSpan(p.picture, w * f, h * f, pxPerPoint));
        }
        for (TableSpan t : e.getSpans(0, e.length(), TableSpan.class)) {
            replace(e, t, new TableSpan(t.table, contentWidth, pxPerPoint));
        }
    }

    static void replace(Spannable e, Object old, Object span) {
        int a = e.getSpanStart(old), b = e.getSpanEnd(old), f = e.getSpanFlags(old);
        if (a < 0) return;
        e.removeSpan(old);
        e.setSpan(span, a, b, f);
    }

    // ---------------------------------------------------------------- paragraphs

    private static int lastNewline(CharSequence s, int from) {
        for (int i = Math.min(from, s.length() - 1); i >= 0; i--) if (s.charAt(i) == '\n') return i;
        return -1;
    }

    private static int nextNewline(CharSequence s, int from) {
        for (int i = from; i < s.length(); i++) if (s.charAt(i) == '\n') return i;
        return s.length();
    }

    /** Start and end (before the newline) of the paragraph holding position pos. */
    static int[] paragraph(CharSequence s, int pos) {
        int start = lastNewline(s, pos - 1) + 1;
        return new int[] {start, nextNewline(s, start)};
    }

    private static int category(Object span) {
        if (span instanceof HeadingSpan || span instanceof ListSpan) return CAT_BLOCK;
        if (span instanceof AlignSpan) return CAT_ALIGN;
        if (span instanceof IndentSpan) return CAT_INDENT;
        return -1;
    }

    private static String key(Object span) {
        if (span instanceof HeadingSpan) return "H" + ((HeadingSpan) span).style;
        if (span instanceof ListSpan) {
            ListSpan l = (ListSpan) span;
            return "L" + l.kind + l.checked + l.width;
        }
        if (span instanceof AlignSpan) return "A" + ((AlignSpan) span).align;
        IndentSpan i = (IndentSpan) span;
        return "I" + i.level + "/" + i.width;
    }

    private static Object copy(Object span) {
        if (span instanceof HeadingSpan) return new HeadingSpan(((HeadingSpan) span).style);
        if (span instanceof ListSpan) {
            ListSpan l = (ListSpan) span;
            return new ListSpan(l.kind, l.checked, l.width);
        }
        if (span instanceof AlignSpan) return new AlignSpan(((AlignSpan) span).align);
        IndentSpan i = (IndentSpan) span;
        return new IndentSpan(i.level, i.width);
    }

    /** Headings are applied before character sizes, so a chosen size wins. */
    private static int flags(Object span) {
        int f = Spanned.SPAN_INCLUSIVE_INCLUSIVE;
        if (span instanceof HeadingSpan) f |= 100 << Spanned.SPAN_PRIORITY_SHIFT;
        return f;
    }

    private static Object paragraphSpan(Spanned s, int ps, int cat) {
        for (Object span : s.getSpans(ps, ps, Object.class)) {
            if (category(span) == cat && s.getSpanStart(span) <= ps && ps <= s.getSpanEnd(span)) return span;
        }
        return null;
    }

    static int blockAt(Spanned s, int ps) {
        Object span = paragraphSpan(s, ps, CAT_BLOCK);
        if (span instanceof HeadingSpan) return ((HeadingSpan) span).style;
        if (span instanceof ListSpan) return ((ListSpan) span).kind;
        return NORMAL;
    }

    static boolean checkedAt(Spanned s, int ps) {
        Object span = paragraphSpan(s, ps, CAT_BLOCK);
        return span instanceof ListSpan && ((ListSpan) span).checked;
    }

    static int alignAt(Spanned s, int ps) {
        Object span = paragraphSpan(s, ps, CAT_ALIGN);
        return span == null ? LEFT : ((AlignSpan) span).align;
    }

    static int indentAt(Spanned s, int ps) {
        Object span = paragraphSpan(s, ps, CAT_INDENT);
        return span == null ? 0 : ((IndentSpan) span).level;
    }

    static boolean isList(int type) { return type == BULLET || type == NUMBER || type == CHECK; }

    static Object blockSpan(int type, boolean checked) {
        if (type == NORMAL) return null;
        if (isList(type)) return new ListSpan(type, checked, margin);
        return new HeadingSpan(type);
    }

    private static void set(Editable e, int ps, int cat, Object span) {
        int pe = nextNewline(e, ps);
        for (Object old : e.getSpans(ps, pe, Object.class)) {
            if (category(old) == cat && e.getSpanStart(old) <= ps && ps <= e.getSpanEnd(old)) e.removeSpan(old);
        }
        if (span != null) e.setSpan(span, ps, pe, flags(span));
    }

    static void setBlock(Editable e, int ps, int type, boolean checked) { set(e, ps, CAT_BLOCK, blockSpan(type, checked)); }

    static void setAlign(Editable e, int ps, int align) { set(e, ps, CAT_ALIGN, align == LEFT ? null : new AlignSpan(align)); }

    static void setIndent(Editable e, int ps, int level) {
        level = Math.max(0, Math.min(8, level));
        set(e, ps, CAT_INDENT, level == 0 ? null : new IndentSpan(level, margin));
    }

    /** Starts of every paragraph touched by the selection. */
    static ArrayList<Integer> paragraphs(CharSequence s, int selStart, int selEnd) {
        ArrayList<Integer> out = new ArrayList<>();
        int ps = paragraph(s, selStart)[0], last = paragraph(s, selEnd)[0];
        while (true) {
            out.add(ps);
            int pe = nextNewline(s, ps);
            if (ps >= last || pe >= s.length()) break;
            ps = pe + 1;
        }
        return out;
    }

    /** Turns a list kind on for the selected paragraphs, or off if they all have it. */
    static void toggleList(Editable e, int selStart, int selEnd, int kind) {
        ArrayList<Integer> list = paragraphs(e, selStart, selEnd);
        boolean all = true;
        for (int ps : list) if (blockAt(e, ps) != kind) all = false;
        for (int ps : list) setBlock(e, ps, all ? NORMAL : kind, false);
    }

    static void setStyle(Editable e, int selStart, int selEnd, int style) {
        for (int ps : paragraphs(e, selStart, selEnd)) setBlock(e, ps, style, false);
    }

    static void setAlign(Editable e, int selStart, int selEnd, int align) {
        for (int ps : paragraphs(e, selStart, selEnd)) setAlign(e, ps, align);
    }

    static void changeIndent(Editable e, int selStart, int selEnd, int delta) {
        for (int ps : paragraphs(e, selStart, selEnd)) setIndent(e, ps, indentAt(e, ps) + delta);
    }

    static void toggleChecked(Editable e, int ps) {
        if (blockAt(e, ps) == CHECK) setBlock(e, ps, CHECK, !checkedAt(e, ps));
    }

    /**
     * Gives every paragraph exactly one span per attribute. A span that grew over several
     * paragraphs (by pressing Enter inside it) is handed to each of them. Does nothing when
     * nothing changed, so typing does not re-lay out the whole document.
     */
    static void normalize(Editable e) {
        ArrayList<Object> spans = new ArrayList<>();
        for (Object span : e.getSpans(0, e.length(), Object.class)) if (category(span) >= 0) spans.add(span);
        ArrayList<Object[]> wanted = new ArrayList<>();
        int ps = 0;
        while (true) {
            int pe = nextNewline(e, ps);
            for (int cat = 0; cat < 3; cat++) {
                for (Object span : spans) {
                    if (category(span) == cat && e.getSpanStart(span) <= ps && ps <= e.getSpanEnd(span)) {
                        wanted.add(new Object[] {span, ps, pe});
                        break;
                    }
                }
            }
            if (pe >= e.length()) break;
            ps = pe + 1;
        }
        if (wanted.size() == spans.size()) {
            boolean same = true;
            for (Object[] w : wanted) {
                Object span = w[0];
                if (e.getSpanStart(span) != (int) w[1] || e.getSpanEnd(span) != (int) w[2]) {
                    same = false;
                    break;
                }
            }
            // Each span also has to be used for exactly one paragraph.
            if (same) {
                java.util.IdentityHashMap<Object, Boolean> used = new java.util.IdentityHashMap<>();
                for (Object[] w : wanted) if (used.put(w[0], true) != null) same = false;
            }
            if (same) return;
        }
        for (Object span : spans) e.removeSpan(span);
        for (Object[] w : wanted) {
            Object span = copy(w[0]);
            e.setSpan(span, (int) w[1], (int) w[2], flags(span));
        }
    }

    /** Number shown for a numbered item: counts numbered items above at the same level. */
    static int number(Spanned s, int start) {
        int level = indentAt(s, start), n = 1, pos = start;
        while (pos > 0) {
            int prev = lastNewline(s, pos - 2) + 1;
            int type = blockAt(s, prev), lv = indentAt(s, prev);
            if (isList(type) && lv > level) { pos = prev; continue; }
            if (type != NUMBER || lv != level) break;
            n++;
            pos = prev;
        }
        return n;
    }

    /** 1, a, i for levels 0, 1, 2, then repeating, as in Docs. */
    static String label(int n, int level) {
        if (level % 3 == 1) {
            StringBuilder b = new StringBuilder();
            for (int v = n; v > 0; v = (v - 1) / 26) b.insert(0, (char) ('a' + (v - 1) % 26));
            return b.toString();
        }
        if (level % 3 == 2) return roman(n);
        return String.valueOf(n);
    }

    private static String roman(int n) {
        int[] v = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
        String[] r = {"m", "cm", "d", "cd", "c", "xc", "l", "xl", "x", "ix", "v", "iv", "i"};
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length; i++) while (n >= v[i]) { b.append(r[i]); n -= v[i]; }
        return b.toString();
    }

    // ---------------------------------------------------------------- character formats

    static boolean isKind(Object o, int kind) {
        switch (kind) {
            case BOLD: return o instanceof StyleSpan && ((StyleSpan) o).getStyle() == Typeface.BOLD;
            case ITALIC: return o instanceof StyleSpan && ((StyleSpan) o).getStyle() == Typeface.ITALIC;
            case UNDERLINE: return o instanceof UnderlineSpan;
            case STRIKE: return o instanceof StrikethroughSpan;
            case COLOR: return o instanceof ForegroundColorSpan;
            case HIGHLIGHT: return o instanceof HighlightSpan;
            case SIZE: return o instanceof SizeSpan;
            case FONT: return o instanceof FontSpan;
            default: return false;
        }
    }

    static Object inlineSpan(int kind, int value) {
        switch (kind) {
            case BOLD: return new FaceSpan(Typeface.BOLD);
            case ITALIC: return new FaceSpan(Typeface.ITALIC);
            case UNDERLINE: return new UnderlineSpan();
            case STRIKE: return new StrikethroughSpan();
            case COLOR: return new ForegroundColorSpan(value);
            case HIGHLIGHT: return new HighlightSpan(value);
            case FONT: return new FontSpan(value);
            default: return new SizeSpan(value, pxPerPt);
        }
    }

    static int valueOf(Object o) {
        if (o instanceof ForegroundColorSpan) return ((ForegroundColorSpan) o).getForegroundColor();
        if (o instanceof HighlightSpan) return ((HighlightSpan) o).color;
        if (o instanceof SizeSpan) return ((SizeSpan) o).pt;
        if (o instanceof FontSpan) return ((FontSpan) o).font;
        return 1;
    }

    private static boolean endInclusive(Spanned s, Object span) {
        int f = s.getSpanFlags(span) & Spanned.SPAN_POINT_MARK_MASK;
        return f == Spanned.SPAN_INCLUSIVE_INCLUSIVE || f == Spanned.SPAN_EXCLUSIVE_INCLUSIVE;
    }

    /** The span of this kind on the character at i, or null. */
    static Object spanAt(Spanned s, int i, int kind) {
        for (Object span : s.getSpans(i, i + 1, Object.class)) {
            if (isKind(span, kind) && s.getSpanStart(span) <= i && i < s.getSpanEnd(span)) return span;
        }
        return null;
    }

    /** The span text typed at the caret would get, or null. */
    static Object activeAt(Spanned s, int pos, int kind) {
        Object best = null;
        for (Object span : s.getSpans(pos, pos, Object.class)) {
            if (!isKind(span, kind)) continue;
            int a = s.getSpanStart(span), b = s.getSpanEnd(span);
            if ((a < pos && pos < b) || (a == b && a == pos) || (b == pos && a < pos && endInclusive(s, span))) {
                // A zero-length span at the caret is the most recent choice; prefer it.
                if (a == b) return span;
                best = span;
            }
        }
        return best;
    }

    /** Removes this kind from [start, end), keeping the parts outside. At a caret, splits there. */
    private static void cut(Editable e, int start, int end, int kind) {
        for (Object span : e.getSpans(start, end, Object.class)) {
            if (!isKind(span, kind)) continue;
            int a = e.getSpanStart(span), b = e.getSpanEnd(span);
            if (start == end ? !(a <= start && start <= b) : (b <= start || a >= end) && a != b) continue;
            int value = valueOf(span);
            e.removeSpan(span);
            if (a < start) place(e, inlineSpan(kind, value), a, start, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (end < b) place(e, inlineSpan(kind, value), end, b, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
        }
    }

    /** Bold, italic, underline or strikethrough on or off, like the toolbar buttons. */
    static void toggle(Editable e, int start, int end, int kind) {
        if (start == end) {
            boolean on = activeAt(e, start, kind) != null;
            cut(e, start, start, kind);
            if (!on) place(e, inlineSpan(kind, 1), start, start, Spanned.SPAN_INCLUSIVE_INCLUSIVE);
            return;
        }
        boolean all = true;
        for (int i = start; i < end && all; i++) if (e.charAt(i) != '\n' && spanAt(e, i, kind) == null) all = false;
        cut(e, start, end, kind);
        if (!all) place(e, inlineSpan(kind, 1), start, end, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
    }

    /** Sets colour, highlight or size on the selection (or for typing at the caret); null clears it. */
    static void setValue(Editable e, int start, int end, int kind, Integer value) {
        cut(e, start, end, kind);
        if (value == null) return;
        if (start == end) place(e, inlineSpan(kind, value), start, start, Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        else place(e, inlineSpan(kind, value), start, end, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
    }

    /** Current value for the toolbar: at the caret, or at the start of a selection. */
    static Integer valueAt(Spanned s, int start, int end, int kind) {
        Object span = start == end ? activeAt(s, start, kind) : spanAt(s, start, kind);
        return span == null ? null : valueOf(span);
    }

    static void clearFormatting(Editable e, int start, int end) {
        for (int kind = BOLD; kind <= LAST; kind++) cut(e, start, end, kind);
        for (int ps : paragraphs(e, start, end)) if (!isList(blockAt(e, ps))) setBlock(e, ps, NORMAL, false);
    }

    /** A copy for another view: margins and sizes rescaled by the given factor. */
    static SpannableStringBuilder scaledCopy(Spanned s, float factor) {
        SpannableStringBuilder copy = new SpannableStringBuilder(s);
        for (Object span : copy.getSpans(0, copy.length(), Object.class)) {
            Object replacement = null;
            if (span instanceof ListSpan) {
                ListSpan l = (ListSpan) span;
                replacement = new ListSpan(l.kind, l.checked, Math.round(l.width * factor));
            } else if (span instanceof IndentSpan) {
                IndentSpan i = (IndentSpan) span;
                replacement = new IndentSpan(i.level, Math.round(i.width * factor));
            } else if (span instanceof SizeSpan) {
                SizeSpan z = (SizeSpan) span;
                replacement = new SizeSpan(z.pt, z.pxPerPoint * factor);
            } else if (span instanceof PictureSpan) {
                PictureSpan p = (PictureSpan) span;
                replacement = new PictureSpan(p.picture, p.widthPt, p.heightPt, p.pxPerPoint * factor);
            } else if (span instanceof TableSpan) {
                TableSpan t = (TableSpan) span;
                replacement = new TableSpan(factor == 1 ? t.table : t.table.scaled(factor), Math.round(t.width * factor), t.pxPerPoint * factor);
            } else if (span instanceof PageSpan) {
                replacement = ((PageSpan) span).scaled(factor);
            }
            if (replacement == null) continue;
            int a = copy.getSpanStart(span), b = copy.getSpanEnd(span), f = copy.getSpanFlags(span);
            copy.removeSpan(span);
            copy.setSpan(replacement, a, b, f);
        }
        return copy;
    }

    /** Compact description of text and formatting, to tell whether anything changed. */
    static String signature(Spanned s) {
        StringBuilder b = new StringBuilder(s.toString()).append('\u0000');
        ArrayList<String> parts = new ArrayList<>();
        for (Object span : s.getSpans(0, s.length(), Object.class)) {
            int a = s.getSpanStart(span), e = s.getSpanEnd(span);
            if (category(span) >= 0) parts.add(key(span) + "@" + a + "-" + e);
            else if (span instanceof PictureSpan) {
                PictureSpan p = (PictureSpan) span;
                parts.add("P" + System.identityHashCode(p.picture) + ":" + Math.round(p.widthPt) + "x" + Math.round(p.heightPt) + "@" + a);
            } else if (span instanceof TableSpan) {
                TableSpan t = (TableSpan) span;
                parts.add("T" + t.table.key() + "@" + a);
            } else if (span instanceof PageBreakSpan) parts.add("B@" + a);
            else for (int k = BOLD; k <= LAST; k++) if (isKind(span, k) && a < e) parts.add(k + ":" + valueOf(span) + "@" + a + "-" + e);
        }
        java.util.Collections.sort(parts);
        for (String p : parts) b.append(p).append(';');
        return b.toString();
    }

    /** Character formats at i: bold, italic, underline, strike as 0/1; colour, highlight, size or 0. */
    static int[] attrs(Spanned s, int i) {
        int[] a = new int[LAST + 1];
        for (Object span : s.getSpans(i, i + 1, Object.class)) {
            if (s.getSpanStart(span) > i || s.getSpanEnd(span) <= i) continue;
            for (int k = BOLD; k <= LAST; k++) if (isKind(span, k)) a[k] = valueOf(span);
        }
        return a;
    }

    // ---------------------------------------------------------------- Markdown

    /** @param blankLines separate paragraphs with blank lines (normal Markdown) or single newlines */
    static String toMarkdown(Spanned s, boolean blankLines) {
        StringBuilder out = new StringBuilder();
        int ps = 0;
        boolean prevList = false;
        while (true) {
            int pe = nextNewline(s, ps), type = blockAt(s, ps), level = indentAt(s, ps);
            boolean list = isList(type);
            if (ps > 0) out.append(blankLines && !(list && prevList) ? "\n\n" : "\n");
            TableSpan[] tables = s.getSpans(ps, pe, TableSpan.class);
            if (tables.length > 0) {
                // Tables as GitHub-style Markdown tables; cell line breaks become <br>.
                TableSpan t = tables[0];
                for (int r = 0; r < t.rows(); r++) {
                    if (r > 0) out.append('\n');
                    out.append('|');
                    for (int c = 0; c < t.columns(); c++) {
                        String cell = t.cells[r][c] == null ? "" : t.cells[r][c];
                        out.append(' ').append(cell.replace("\\", "\\\\").replace("|", "\\|").replace("\n", "<br>")).append(" |");
                    }
                    if (r == 0) {
                        out.append("\n|");
                        for (int c = 0; c < t.columns(); c++) out.append(" --- |");
                    }
                }
                prevList = false;
                if (pe >= s.length()) break;
                ps = pe + 1;
                continue;
            }
            StringBuilder pad = new StringBuilder();
            if (list) for (int k = 0; k < level; k++) pad.append("  ");
            if (type == TITLE || type == H1) out.append("# ");
            else if (type == H2) out.append("## ");
            else if (type == H3) out.append("### ");
            else if (type == BULLET) out.append(pad).append("- ");
            else if (type == NUMBER) out.append(pad).append(number(s, ps)).append(". ");
            else if (type == CHECK) out.append(pad).append(checkedAt(s, ps) ? "- [x] " : "- [ ] ");
            boolean bold = false, italic = false, strike = false;
            for (int i = ps; i < pe; i++) {
                int[] a = attrs(s, i);
                boolean b = a[BOLD] != 0, it = a[ITALIC] != 0, st = a[STRIKE] != 0;
                if (strike && !st) { out.append("~~"); strike = false; }
                if (italic && !it) { out.append('*'); italic = false; }
                if (bold && !b) {
                    if (italic) { out.append('*'); italic = false; }
                    if (strike) { out.append("~~"); strike = false; }
                    out.append("**");
                    bold = false;
                }
                if (b && !bold) { out.append("**"); bold = true; }
                if (it && !italic) { out.append('*'); italic = true; }
                if (st && !strike) { out.append("~~"); strike = true; }
                char c = s.charAt(i);
                if (c == OBJ) continue;
                if (c == '*' || c == '_' || c == '\\' || c == '~' || (i == ps && (c == '#' || c == '-' || c == '+'))) out.append('\\');
                out.append(c);
            }
            if (strike) out.append("~~");
            if (italic) out.append('*');
            if (bold) out.append("**");
            prevList = list;
            if (pe >= s.length()) break;
            ps = pe + 1;
        }
        return out.toString();
    }

    /** @param blankLines treat blank lines as paragraph breaks (normal Markdown) rather than empty paragraphs */
    static SpannableStringBuilder fromMarkdown(String md, boolean blankLines) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        ArrayList<int[]> paras = new ArrayList<>();
        String[] lines = md.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        java.util.regex.Pattern listItem = java.util.regex.Pattern.compile("^( *)(?:([-*+]) (\\[[ xX]\\] )?|(\\d+)[.)] )");
        boolean first = true;
        for (int li = 0; li < lines.length; li++) {
            String raw = lines[li];
            if (blankLines && raw.trim().isEmpty()) continue;
            if (raw.trim().startsWith("|") && li + 1 < lines.length && lines[li + 1].trim().matches("\\|?\\s*:?-{3,}:?\\s*(\\|\\s*:?-{3,}:?\\s*)*\\|?")) {
                ArrayList<String[]> rows = new ArrayList<>();
                rows.add(tableRow(raw));
                li += 2;
                while (li < lines.length && lines[li].trim().startsWith("|")) rows.add(tableRow(lines[li++]));
                li--;
                int cols = 0;
                for (String[] r : rows) cols = Math.max(cols, r.length);
                String[][] cells = new String[rows.size()][cols];
                for (int r = 0; r < rows.size(); r++) for (int c = 0; c < cols; c++) cells[r][c] = c < rows.get(r).length ? rows.get(r)[c] : "";
                if (!first) out.append('\n');
                first = false;
                int at = out.length();
                out.append(OBJ);
                out.setSpan(new TableSpan(cells, equalColumns(cols), Math.round(6.5f * 72 * pxPerPt), pxPerPt), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }
            String line = raw.replace("\t", "    ");
            int type = NORMAL, level = 0;
            boolean checked = false;
            String body = line;
            java.util.regex.Matcher m = listItem.matcher(line);
            if (line.startsWith("# ")) { type = H1; body = line.substring(2); }
            else if (line.startsWith("## ")) { type = H2; body = line.substring(3); }
            else if (line.matches("^#{3,6} .*")) { type = H3; body = line.substring(line.indexOf(' ') + 1); }
            else if (m.find()) {
                level = Math.min(8, m.group(1).length() / 2);
                if (m.group(4) != null) type = NUMBER;
                else if (m.group(3) != null) {
                    type = CHECK;
                    checked = m.group(3).charAt(1) != ' ';
                } else type = BULLET;
                body = line.substring(m.end());
            }
            if (!first) out.append('\n');
            first = false;
            int ps = out.length();
            inline(out, body);
            paras.add(new int[] {type, ps, out.length(), level, checked ? 1 : 0});
        }
        for (int[] p : paras) {
            Object block = blockSpan(p[0], p[4] == 1);
            if (block != null) out.setSpan(block, p[1], p[2], flags(block));
            if (p[3] > 0) out.setSpan(new IndentSpan(p[3], margin), p[1], p[2], Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        }
        extendInline(out);
        return out;
    }

    /**
     * Readers place character formats with fixed ends, because appending text would otherwise
     * stretch every format to the end of the document. Once the text is complete, formats extend
     * at their end again, as the editor's own do, so typing after a bold word stays bold.
     */
    private static void extendInline(Spannable out) {
        for (Object span : out.getSpans(0, out.length(), Object.class)) {
            boolean inline = false;
            for (int k = BOLD; k <= LAST && !inline; k++) inline = isKind(span, k);
            if (!inline) continue;
            int a = out.getSpanStart(span), b = out.getSpanEnd(span);
            int priority = out.getSpanFlags(span) & Spanned.SPAN_PRIORITY;
            out.removeSpan(span);
            out.setSpan(span, a, b, Spanned.SPAN_EXCLUSIVE_INCLUSIVE | priority);
        }
    }

    private static String[] tableRow(String line) {
        String t = line.trim();
        if (t.startsWith("|")) t = t.substring(1);
        if (t.endsWith("|") && !t.endsWith("\\|")) t = t.substring(0, t.length() - 1);
        ArrayList<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '\\' && i + 1 < t.length()) cell.append(t.charAt(++i));
            else if (c == '|') {
                cells.add(cell.toString().trim().replace("<br>", "\n"));
                cell.setLength(0);
            } else cell.append(c);
        }
        cells.add(cell.toString().trim().replace("<br>", "\n"));
        return cells.toArray(new String[0]);
    }

    private static void inline(SpannableStringBuilder out, String s) {
        int bold = -1, italic = -1, strike = -1;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                out.append(s.charAt(++i));
            } else if (s.startsWith("**", i) || s.startsWith("__", i)) {
                if (bold < 0) bold = out.length();
                else {
                    if (out.length() > bold) out.setSpan(new FaceSpan(Typeface.BOLD), bold, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    bold = -1;
                }
                i++;
            } else if (s.startsWith("~~", i)) {
                if (strike < 0) strike = out.length();
                else {
                    if (out.length() > strike) out.setSpan(new StrikethroughSpan(), strike, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    strike = -1;
                }
                i++;
            } else if (c == '*' || (c == '_' && (italic >= 0
                    ? i + 1 >= s.length() || !Character.isLetterOrDigit(s.charAt(i + 1))
                    : i == 0 || !Character.isLetterOrDigit(s.charAt(i - 1))))) {
                if (italic < 0) italic = out.length();
                else {
                    if (out.length() > italic) out.setSpan(new FaceSpan(Typeface.ITALIC), italic, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    italic = -1;
                }
            } else {
                out.append(c);
            }
        }
    }

    // ---------------------------------------------------------------- Word (.docx)

    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String[] STYLE_IDS = {"Normal", "Title", "Heading1", "Heading2", "Heading3"};

    private static String xml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String hex(int color) { return String.format(Locale.ROOT, "%06X", color & 0xFFFFFF); }

    /** Letter with 1 inch margins: width, height, top, right, bottom, left in twips. */
    static final int[] LETTER = {12240, 15840, 1440, 1440, 1440, 1440};

    static void toDocx(Spanned s, OutputStream stream) throws IOException { toDocx(s, stream, null); }

    /** @param page width, height, top, right, bottom and left margins in twips; null for Letter */
    static void toDocx(Spanned s, OutputStream stream, int[] page) throws IOException {
        if (page == null) page = LETTER;
        int contentTwips = Math.max(1440, page[0] - page[3] - page[5]);
        StringBuilder body = new StringBuilder(), nums = new StringBuilder();
        ArrayList<Picture> pictures = new ArrayList<>();
        int nextNum = 3, numberedList = 0;
        boolean prevList = false, prevTable = false;
        int ps = 0;
        while (true) {
            int pe = nextNewline(s, ps), type = blockAt(s, ps), level = indentAt(s, ps), align = alignAt(s, ps);
            boolean list = isList(type);
            TableSpan[] tables = s.getSpans(ps, pe, TableSpan.class);
            if (tables.length > 0) {
                for (TableSpan t : tables) {
                    // Word joins tables that touch, so keep an empty paragraph between them.
                    if (prevTable) body.append("<w:p/>");
                    tableXml(body, t, contentTwips);
                    prevTable = true;
                }
                boolean rest = false;
                for (int i = ps; i < pe; i++) if (s.charAt(i) != OBJ) rest = true;
                if (!rest) {
                    prevList = false;
                    numberedList = 0;
                    if (pe >= s.length()) break;
                    ps = pe + 1;
                    continue;
                }
            }
            prevTable = false;
            body.append("<w:p><w:pPr>");
            if (type >= TITLE && type <= H3) body.append("<w:pStyle w:val=\"").append(STYLE_IDS[type]).append("\"/>");
            if (type == BULLET || type == NUMBER) {
                int numId = 1;
                if (type == NUMBER) {
                    // A numbered list continues through nested items and restarts after other text.
                    if (!prevList || numberedList == 0) {
                        numberedList = nextNum++;
                        nums.append("<w:num w:numId=\"").append(numberedList).append("\"><w:abstractNumId w:val=\"1\"/>")
                                .append("<w:lvlOverride w:ilvl=\"0\"><w:startOverride w:val=\"1\"/></w:lvlOverride></w:num>");
                    }
                    numId = numberedList;
                }
                body.append("<w:pStyle w:val=\"ListParagraph\"/><w:numPr><w:ilvl w:val=\"").append(level)
                        .append("\"/><w:numId w:val=\"").append(numId).append("\"/></w:numPr>");
            } else if (type == CHECK) {
                body.append("<w:ind w:left=\"").append(720 * level + 360).append("\"/>");
            } else if (level > 0) {
                body.append("<w:ind w:left=\"").append(720 * level).append("\"/>");
            }
            if (align != LEFT) body.append("<w:jc w:val=\"").append(align == CENTER ? "center" : "right").append("\"/>");
            body.append("</w:pPr>");
            if (!list) numberedList = 0;
            if (type == CHECK) body.append("<w:r><w:t xml:space=\"preserve\">").append(checkedAt(s, ps) ? "☒ " : "☐ ").append("</w:t></w:r>");
            int i = ps;
            while (i < pe) {
                if (s.charAt(i) == OBJ) {
                    PictureSpan[] pic = s.getSpans(i, i + 1, PictureSpan.class);
                    if (pic.length > 0) {
                        int n = pictures.indexOf(pic[0].picture);
                        if (n < 0) {
                            pictures.add(pic[0].picture);
                            n = pictures.size() - 1;
                        }
                        drawingXml(body, n + 1, pictures.size() + body.length(), pic[0].widthPt, pic[0].heightPt);
                    } else if (s.getSpans(i, i + 1, PageBreakSpan.class).length > 0) {
                        body.append("<w:r><w:br w:type=\"page\"/></w:r>");
                    }
                    i++;
                    continue;
                }
                i = run(body, s, i, pe, false);
            }
            body.append("</w:p>");
            prevList = list;
            if (pe >= s.length()) break;
            ps = pe + 1;
        }
        ZipOutputStream zip = new ZipOutputStream(stream);
        put(zip, "[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + imageTypes(pictures)
                + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                + "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>"
                + "<Override PartName=\"/word/numbering.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml\"/>"
                + "</Types>");
        put(zip, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>"
                + "</Relationships>");
        put(zip, "word/_rels/document.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering\" Target=\"numbering.xml\"/>"
                + imageRels(pictures) + "</Relationships>");
        for (int n = 0; n < pictures.size(); n++) {
            zip.putNextEntry(new ZipEntry("word/media/image" + (n + 1) + "." + pictures.get(n).type));
            zip.write(pictures.get(n).data);
            zip.closeEntry();
        }
        StringBuilder styles = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:styles xmlns:w=\"" + W + "\">"
                + "<w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Arial\" w:hAnsi=\"Arial\" w:cs=\"Arial\"/><w:sz w:val=\"22\"/></w:rPr></w:rPrDefault></w:docDefaults>"
                + "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/>"
                + "<w:pPr><w:spacing w:after=\"120\" w:line=\"276\" w:lineRule=\"auto\"/></w:pPr></w:style>");
        String[] names = {"", "Title", "heading 1", "heading 2", "heading 3"};
        int[] before = {0, 0, 400, 360, 320}, after = {0, 60, 120, 120, 80};
        for (int st = TITLE; st <= H3; st++) {
            styles.append("<w:style w:type=\"paragraph\" w:styleId=\"").append(STYLE_IDS[st]).append("\"><w:name w:val=\"")
                    .append(names[st]).append("\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:qFormat/>")
                    .append("<w:pPr><w:keepNext/><w:spacing w:before=\"").append(before[st]).append("\" w:after=\"").append(after[st]).append("\"/>")
                    .append(st == TITLE ? "" : "<w:outlineLvl w:val=\"" + (st - H1) + "\"/>").append("</w:pPr><w:rPr>")
                    .append(st == TITLE ? "" : "<w:b/>").append("<w:sz w:val=\"").append(STYLE_PT[st] * 2).append("\"/></w:rPr></w:style>");
        }
        styles.append("<w:style w:type=\"paragraph\" w:styleId=\"ListParagraph\"><w:name w:val=\"List Paragraph\"/>")
                .append("<w:basedOn w:val=\"Normal\"/><w:pPr><w:spacing w:after=\"40\"/></w:pPr></w:style></w:styles>");
        put(zip, "word/styles.xml", styles.toString());
        StringBuilder numbering = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:numbering xmlns:w=\"" + W + "\">");
        String[] bullets = {"●", "○", "■"}, formats = {"decimal", "lowerLetter", "lowerRoman"};
        for (int abs = 0; abs < 2; abs++) {
            numbering.append("<w:abstractNum w:abstractNumId=\"").append(abs).append("\">");
            for (int lv = 0; lv < 9; lv++) {
                numbering.append("<w:lvl w:ilvl=\"").append(lv).append("\"><w:start w:val=\"1\"/><w:numFmt w:val=\"")
                        .append(abs == 0 ? "bullet" : formats[lv % 3]).append("\"/><w:lvlText w:val=\"")
                        .append(abs == 0 ? bullets[lv % 3] : "%" + (lv + 1) + ".").append("\"/><w:lvlJc w:val=\"left\"/>")
                        .append("<w:pPr><w:ind w:left=\"").append(720 * (lv + 1)).append("\" w:hanging=\"360\"/></w:pPr></w:lvl>");
            }
            numbering.append("</w:abstractNum>");
        }
        numbering.append("<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num><w:num w:numId=\"2\"><w:abstractNumId w:val=\"1\"/></w:num>")
                .append(nums).append("</w:numbering>");
        put(zip, "word/numbering.xml", numbering.toString());
        put(zip, "word/document.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<w:document xmlns:w=\"" + W + "\" xmlns:r=\"" + R + "\" xmlns:wp=\"" + WP + "\" xmlns:a=\"" + A + "\" xmlns:pic=\"" + PIC + "\"><w:body>" + body
                + "<w:sectPr><w:pgSz w:w=\"" + page[0] + "\" w:h=\"" + page[1] + "\"" + (page[0] > page[1] ? " w:orient=\"landscape\"" : "") + "/>"
                + "<w:pgMar w:top=\"" + page[2] + "\" w:right=\"" + page[3] + "\" w:bottom=\"" + page[4] + "\" w:left=\"" + page[5]
                + "\" w:header=\"720\" w:footer=\"720\" w:gutter=\"0\"/></w:sectPr>"
                + "</w:body></w:document>");
        zip.finish();
        zip.flush();
    }

    private static final String R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String WP = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing";
    private static final String A = "http://schemas.openxmlformats.org/drawingml/2006/main";
    private static final String PIC = "http://schemas.openxmlformats.org/drawingml/2006/picture";

    private static String imageTypes(ArrayList<Picture> pictures) {
        java.util.TreeSet<String> types = new java.util.TreeSet<>();
        for (Picture p : pictures) types.add(p.type);
        StringBuilder b = new StringBuilder();
        for (String t : types) b.append("<Default Extension=\"").append(t).append("\" ContentType=\"image/").append(t).append("\"/>");
        return b.toString();
    }

    private static String imageRels(ArrayList<Picture> pictures) {
        StringBuilder b = new StringBuilder();
        for (int n = 1; n <= pictures.size(); n++) {
            b.append("<Relationship Id=\"rIdImg").append(n).append("\" Type=\"").append(R).append("/image\" Target=\"media/image")
                    .append(n).append('.').append(pictures.get(n - 1).type).append("\"/>");
        }
        return b.toString();
    }

    /** An inline picture: 12700 EMU per point. */
    private static void drawingXml(StringBuilder b, int n, int id, float widthPt, float heightPt) {
        long cx = Math.round(widthPt * 12700), cy = Math.round(heightPt * 12700);
        b.append("<w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent cx=\"").append(cx).append("\" cy=\"").append(cy)
                .append("\"/><wp:docPr id=\"").append(id).append("\" name=\"Picture ").append(n).append("\"/>")
                .append("<a:graphic><a:graphicData uri=\"").append(PIC).append("\"><pic:pic><pic:nvPicPr><pic:cNvPr id=\"").append(n)
                .append("\" name=\"image").append(n).append("\"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed=\"rIdImg").append(n)
                .append("\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"").append(cx)
                .append("\" cy=\"").append(cy).append("\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>")
                .append("</a:graphicData></a:graphic></wp:inline></w:drawing></w:r>");
    }

    /** Writes one run of text with the same formatting, from i up to pe at most; returns where it ended. */
    private static int run(StringBuilder body, Spanned s, int i, int pe, boolean bold) {
        int[] a = attrs(s, i);
        int j = i + 1;
        while (j < pe && s.charAt(j) != OBJ && Arrays.equals(attrs(s, j), a)) j++;
        body.append("<w:r><w:rPr>");
        if (a[FONT] > 0 && a[FONT] < FONT_NAMES.length) {
            String f = xml(FONT_NAMES[a[FONT]]);
            body.append("<w:rFonts w:ascii=\"").append(f).append("\" w:hAnsi=\"").append(f).append("\" w:cs=\"").append(f).append("\"/>");
        }
        // Bold from the table's look (header rows, total row, first or last column) is written as
        // w:val="true", so reading it back can tell it from bold the text has itself.
        if (a[BOLD] != 0) body.append("<w:b/>");
        else if (bold) body.append("<w:b w:val=\"true\"/>");
        if (a[ITALIC] != 0) body.append("<w:i/>");
        if (a[STRIKE] != 0) body.append("<w:strike/>");
        if (a[COLOR] != 0) body.append("<w:color w:val=\"").append(hex(a[COLOR])).append("\"/>");
        if (a[SIZE] != 0) body.append("<w:sz w:val=\"").append(a[SIZE] * 2).append("\"/>");
        if (a[UNDERLINE] != 0) body.append("<w:u w:val=\"single\"/>");
        if (a[HIGHLIGHT] != 0) body.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"").append(hex(a[HIGHLIGHT])).append("\"/>");
        body.append("</w:rPr>");
        String[] parts = s.subSequence(i, j).toString().split("\t", -1);
        for (int k = 0; k < parts.length; k++) {
            if (k > 0) body.append("<w:tab/>");
            if (!parts[k].isEmpty()) body.append("<w:t xml:space=\"preserve\">").append(xml(parts[k])).append("</w:t>");
        }
        body.append("</w:r>");
        return j;
    }

    /** One border line in Word's terms: weight in eighths of a point and colour, or none. */
    private static void borderXml(StringBuilder b, String side, int edge) {
        b.append("<w:").append(side);
        // "none" rather than "nil": both mean no line in Word, and LibreOffice only honours "none".
        if (edge == 0) b.append(" w:val=\"none\" w:sz=\"0\" w:space=\"0\" w:color=\"auto\"/>");
        else b.append(" w:val=\"single\" w:sz=\"").append(Table.weight(edge)).append("\" w:space=\"0\" w:color=\"").append(hex(edge)).append("\"/>");
    }

    private static void tableXml(StringBuilder b, TableSpan span, int contentTwips) {
        Table t = span.table;
        b.append("<w:tbl><w:tblPr>");
        // Width: AutoFit to contents has none, AutoFit to window fills the line, otherwise a share of it.
        int tableTwips = Math.round(contentTwips * t.widthPct / 100f);
        if (t.autofit == Table.CONTENTS) b.append("<w:tblW w:w=\"0\" w:type=\"auto\"/>");
        else if (t.autofit == Table.WINDOW) b.append("<w:tblW w:w=\"5000\" w:type=\"pct\"/>");
        else if (t.widthPct >= 100) b.append("<w:tblW w:w=\"").append(contentTwips).append("\" w:type=\"dxa\"/>");
        else b.append("<w:tblW w:w=\"").append(t.widthPct * 50).append("\" w:type=\"pct\"/>");
        if (t.tableAlign != 0) b.append("<w:jc w:val=\"").append(t.tableAlign == 1 ? "center" : "right").append("\"/>");
        b.append("<w:tblBorders>");
        int plain = Table.edge(6, t.border);
        for (String side : new String[] {"top", "left", "bottom", "right", "insideH", "insideV"}) borderXml(b, side, plain);
        b.append("</w:tblBorders><w:tblLayout w:type=\"").append(t.autofit == Table.FIXED ? "fixed" : "autofit").append("\"/>");
        int mh = Math.round(t.padH * 20), mv = Math.round(t.padV * 20);
        b.append("<w:tblCellMar><w:top w:w=\"").append(mv).append("\" w:type=\"dxa\"/><w:left w:w=\"").append(mh)
                .append("\" w:type=\"dxa\"/><w:bottom w:w=\"").append(mv).append("\" w:type=\"dxa\"/><w:right w:w=\"").append(mh)
                .append("\" w:type=\"dxa\"/></w:tblCellMar>");
        int look = (t.headerRows > 0 ? 0x20 : 0) | (t.totalRow ? 0x40 : 0) | (t.firstColumn ? 0x80 : 0) | (t.lastColumn ? 0x100 : 0)
                | (t.bandedRows ? 0 : 0x200) | (t.bandedColumns ? 0 : 0x400);
        b.append("<w:tblLook w:val=\"").append(String.format(Locale.ROOT, "%04X", look)).append("\" w:firstRow=\"").append(t.headerRows > 0 ? 1 : 0)
                .append("\" w:lastRow=\"").append(t.totalRow ? 1 : 0).append("\" w:firstColumn=\"").append(t.firstColumn ? 1 : 0)
                .append("\" w:lastColumn=\"").append(t.lastColumn ? 1 : 0).append("\" w:noHBand=\"").append(t.bandedRows ? 0 : 1)
                .append("\" w:noVBand=\"").append(t.bandedColumns ? 0 : 1).append("\"/>");
        b.append("</w:tblPr><w:tblGrid>");
        int[] w = new int[t.columns()];
        for (int c = 0; c < w.length; c++) {
            w[c] = Math.max(1, Math.round(t.cols[c] * tableTwips));
            b.append("<w:gridCol w:w=\"").append(w[c]).append("\"/>");
        }
        b.append("</w:tblGrid>");
        String[] jc = {"left", "center", "right"}, va = {"top", "center", "bottom"};
        for (int r = 0; r < t.rows(); r++) {
            b.append("<w:tr>");
            boolean head = r < t.headerRows;
            if (head || t.rowRule[r] != Table.AUTO) {
                b.append("<w:trPr>");
                if (t.rowRule[r] != Table.AUTO) {
                    b.append("<w:trHeight w:val=\"").append(Math.round(t.rowPt[r] * 20)).append("\" w:hRule=\"")
                            .append(t.rowRule[r] == Table.EXACTLY ? "exact" : "atLeast").append("\"/>");
                }
                if (head) b.append("<w:tblHeader/>");
                b.append("</w:trPr>");
            }
            for (int c = 0; c < t.columns(); ) {
                // A merged area is written as one cell spanning its columns in its first row,
                // and as cells that continue it ("vMerge") in the rows below.
                int[] e = t.extent(r, c);
                int span0 = e[3] - e[1] + 1, tw = 0;
                for (int i = e[1]; i <= e[3]; i++) tw += w[i];
                int a = t.align[e[0]][e[1]], f = t.fill[e[0]][e[1]], d = t.dir[e[0]][e[1]];
                int[] sides = t.edges[e[0]][e[1]];
                b.append("<w:tc><w:tcPr><w:tcW w:w=\"").append(tw).append("\" w:type=\"dxa\"/>");
                if (span0 > 1) b.append("<w:gridSpan w:val=\"").append(span0).append("\"/>");
                if (e[0] != e[2]) b.append(r == e[0] ? "<w:vMerge w:val=\"restart\"/>" : "<w:vMerge/>");
                b.append("<w:tcBorders>");
                borderXml(b, "top", r == e[0] ? sides[Table.TOP] : 0);
                borderXml(b, "left", sides[Table.LEFT]);
                borderXml(b, "bottom", r == e[2] ? sides[Table.BOTTOM] : 0);
                borderXml(b, "right", sides[Table.RIGHT]);
                b.append("</w:tcBorders>");
                if (f != 0) b.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"").append(hex(f)).append("\"/>");
                if (t.nowrap[e[0]][e[1]]) b.append("<w:noWrap/>");
                if (d != Table.HORIZONTAL) b.append("<w:textDirection w:val=\"").append(d == Table.DOWN ? "tbRl" : "btLr").append("\"/>");
                if (a / 3 != 0) b.append("<w:vAlign w:val=\"").append(va[a / 3]).append("\"/>");
                b.append("</w:tcPr>");
                CharSequence raw = r == e[0] ? t.rich(r, e[1]) : "";
                Spanned cell = raw instanceof Spanned ? (Spanned) raw : new SpannableStringBuilder(raw);
                boolean bold = t.boldAt(e[0], e[1]);
                String formula = r == e[0] ? t.formula[e[0]][e[1]] : null;
                // One Word paragraph per line of the cell, each with its runs of formatting.
                for (int ps = 0; ; ) {
                    int pe = nextNewline(cell, ps);
                    b.append("<w:p><w:pPr><w:spacing w:after=\"0\"/>");
                    if (a % 3 != 0) b.append("<w:jc w:val=\"").append(jc[a % 3]).append("\"/>");
                    b.append("</w:pPr>");
                    if (formula != null) {
                        // Word's formula field, with its result as the field's text.
                        String fmt = t.format[e[0]][e[1]];
                        String instr = " " + formula + (fmt == null || fmt.isEmpty() ? "" : " \\# \"" + fmt + "\"") + " ";
                        b.append("<w:fldSimple w:instr=\"").append(xml(instr)).append("\">");
                        for (int i = 0; i < cell.length(); ) i = run(b, cell, i, cell.length(), bold);
                        b.append("</w:fldSimple></w:p>");
                        break;
                    }
                    for (int i = ps; i < pe; ) i = run(b, cell, i, pe, bold);
                    b.append("</w:p>");
                    if (pe >= cell.length()) break;
                    ps = pe + 1;
                }
                b.append("</w:tc>");
                c = e[3] + 1;
            }
            b.append("</w:tr>");
        }
        b.append("</w:tbl>");
    }

    private static void put(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static final HashMap<String, Integer> HIGHLIGHT_NAMES = new HashMap<>();
    static {
        String[][] h = {{"yellow", "FFFF00"}, {"green", "00FF00"}, {"cyan", "00FFFF"}, {"magenta", "FF00FF"}, {"blue", "0000FF"},
                {"red", "FF0000"}, {"darkBlue", "000080"}, {"darkCyan", "008080"}, {"darkGreen", "008000"}, {"darkMagenta", "800080"},
                {"darkRed", "800000"}, {"darkYellow", "808000"}, {"darkGray", "808080"}, {"lightGray", "C0C0C0"}, {"black", "000000"}};
        for (String[] e : h) HIGHLIGHT_NAMES.put(e[0], 0xFF000000 | Integer.parseInt(e[1], 16));
    }

    private static Integer color(String hex) {
        if (hex == null || hex.equalsIgnoreCase("auto") || hex.length() != 6) return null;
        try {
            int c = 0xFF000000 | Integer.parseInt(hex, 16);
            // Black and white follow the page colour instead, so text stays readable in both themes.
            int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
            if ((r < 40 && g < 40 && b < 40) || (r > 230 && g > 230 && b > 230)) return null;
            return c;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Reads a Word file's text and the formatting this editor supports. */
    /**
     * An XML parser that keeps prefixes in names ("w:p", attribute "w:val"), as the Word reading
     * code expects. Android's Xml.newPullParser() turns namespace processing on, which strips the
     * prefixes, so before v1.19 every Word file (and the autosaved draft) was read as empty.
     */
    static XmlPullParser parser() throws org.xmlpull.v1.XmlPullParserException {
        XmlPullParser p = Xml.newPullParser();
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        return p;
    }

    static SpannableStringBuilder fromDocx(InputStream in) throws Exception { return fromDocx(in, null); }

    /** @param page if not null, receives the page size and margins (as in toDocx) */
    static SpannableStringBuilder fromDocx(InputStream in, int[] page) throws Exception {
        String document = null, numbering = null, rels = null;
        HashMap<String, byte[]> media = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (name.equals("word/document.xml")) document = read(zip);
                else if (name.equals("word/numbering.xml")) numbering = read(zip);
                else if (name.equals("word/_rels/document.xml.rels")) rels = read(zip);
                else if (name.startsWith("word/media/")) media.put(name, bytes(zip));
            }
        }
        if (document == null) throw new IOException("Not a Word document");
        HashMap<String, String> formats = listFormats(numbering);
        HashMap<String, String> targets = relationTargets(rels);
        SpannableStringBuilder out = new SpannableStringBuilder();
        ArrayList<int[]> paras = new ArrayList<>();
        XmlPullParser p = parser();
        p.setInput(new StringReader(document));
        int type = NORMAL, pStart = 0, tStart = 0, count = 0, indentTwips = 0, ilvl = 0, align = LEFT;
        boolean inRun = false, inText = false, inPPr = false, checked = false, firstText = true, afterBreak = false;
        int[] run = new int[LAST + 1];
        // Drawings (pictures, text boxes) and fallbacks are read as one object, not as text.
        int drawing = 0, fallback = 0;
        long cx = 0, cy = 0;
        String embed = null;
        // Tables: cells as plain text; nested tables are flattened into their cell.
        int table = 0;
        ArrayList<ArrayList<WordCell>> rows = null;
        ArrayList<Integer> grid = null;
        SpannableStringBuilder cell = null;
        WordCell wc = null;
        int cellT = 0;
        boolean cellPara = false, inTcPr = false, inBorders = false, inTblPr = false, inCellMar = false, inTcBorders = false;
        WordTable wt = null;
        // Word's formula fields in cells: the instruction is collected between fldChar begin and separate.
        StringBuilder instr = null;
        boolean inInstr = false;
        int[] pageSize = {0, 0}, margins = {-1, -1, -1, -1};
        // Tables with a width in twips: made a share of the writing width once the page is known.
        ArrayList<Object[]> sized = new ArrayList<>();
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            String tag = p.getName();
            if (ev == XmlPullParser.START_TAG) {
                String val = p.getAttributeValue(null, "w:val");
                if (tag.equals("mc:Fallback")) fallback++;
                if (fallback > 0) continue;
                if (tag.equals("w:drawing") || tag.equals("w:pict")) {
                    if (drawing++ == 0) {
                        cx = cy = 0;
                        embed = null;
                    }
                    continue;
                }
                if (drawing > 0) {
                    if (tag.equals("wp:extent") && cx == 0) {
                        cx = parseLong(p.getAttributeValue(null, "cx"));
                        cy = parseLong(p.getAttributeValue(null, "cy"));
                    } else if (tag.equals("a:blip") && embed == null) {
                        embed = p.getAttributeValue(null, "r:embed");
                    }
                    continue;
                }
                if (tag.equals("w:tbl")) {
                    if (table++ == 0) {
                        rows = new ArrayList<>();
                        grid = new ArrayList<>();
                        wt = new WordTable();
                    }
                    continue;
                }
                if (table > 0) {
                    switch (tag) {
                        case "w:gridCol": if (table == 1) grid.add(parse(String.valueOf(p.getAttributeValue(null, "w:w")))); break;
                        case "w:tr":
                            if (table == 1) {
                                rows.add(new ArrayList<>());
                                wt.heights.add(new float[] {Table.AUTO, 0});
                                wt.header.add(false);
                            }
                            break;
                        case "w:tblHeader":
                            if (table == 1 && !rows.isEmpty() && on(val)) wt.header.set(rows.size() - 1, true);
                            break;
                        case "w:trHeight":
                            if (table == 1 && !rows.isEmpty() && val != null) {
                                String rule = p.getAttributeValue(null, "w:hRule");
                                float[] h = wt.heights.get(rows.size() - 1);
                                h[0] = "exact".equals(rule) ? Table.EXACTLY : "auto".equals(rule) ? Table.AUTO : Table.AT_LEAST;
                                h[1] = parse(val) / 20f;
                            }
                            break;
                        case "w:tblPr": if (table == 1) inTblPr = true; break;
                        case "w:tblStyle": if (table == 1 && inTblPr) wt.styled = true; break;
                        case "w:tblW":
                            if (table == 1 && inTblPr) {
                                wt.widthType = String.valueOf(p.getAttributeValue(null, "w:type"));
                                String ww = String.valueOf(p.getAttributeValue(null, "w:w"));
                                wt.width = ww.endsWith("%") ? Math.round(Float.parseFloat("0" + ww.replace("%", "").trim()) * 50) : parse(ww);
                            }
                            break;
                        case "w:tblLayout": if (table == 1 && inTblPr) wt.layout = String.valueOf(p.getAttributeValue(null, "w:type")); break;
                        case "w:tblCellMar": if (table == 1) inCellMar = true; break;
                        case "w:tcMar": inCellMar = true; break;
                        case "w:tblLook":
                            if (table == 1 && inTblPr) {
                                int v = val == null ? 0x04A0 : parseHex(val);
                                wt.look = new boolean[] {
                                        flag(p, "w:firstRow", (v & 0x20) != 0), flag(p, "w:lastRow", (v & 0x40) != 0),
                                        flag(p, "w:firstColumn", (v & 0x80) != 0), flag(p, "w:lastColumn", (v & 0x100) != 0),
                                        !flag(p, "w:noHBand", (v & 0x200) != 0), !flag(p, "w:noVBand", (v & 0x400) != 0)};
                            }
                            break;
                        case "w:tblBorders": if (table == 1) inBorders = true; break;
                        case "w:tcBorders": if (table == 1) inTcBorders = true; break;
                        case "w:noWrap": if (table == 1 && inTcPr && wc != null && on(val)) wc.nowrap = true; break;
                        case "w:textDirection":
                            if (table == 1 && inTcPr && wc != null && val != null) {
                                wc.dir = val.startsWith("tbRl") || val.equals("tbV") ? Table.DOWN : val.equals("btLr") ? Table.UP : Table.HORIZONTAL;
                            }
                            break;
                        case "w:fldSimple":
                            if (table == 1 && wc != null) wc.field(p.getAttributeValue(null, "w:instr"));
                            break;
                        case "w:fldChar": {
                            String kind = p.getAttributeValue(null, "w:fldCharType");
                            if ("begin".equals(kind)) instr = new StringBuilder();
                            else if ("separate".equals(kind) || "end".equals(kind)) {
                                if (instr != null && table == 1 && wc != null) wc.field(instr.toString());
                                instr = null;
                            }
                            break;
                        }
                        case "w:instrText": inInstr = instr != null; break;
                        case "w:tc":
                            if (table == 1) {
                                cell = new SpannableStringBuilder();
                                wc = new WordCell();
                                cellPara = false;
                            }
                            break;
                        case "w:tcPr": if (table == 1) inTcPr = true; break;
                        case "w:gridSpan":
                            if (table == 1 && inTcPr && wc != null && val != null) wc.span = Math.max(1, parse(val));
                            break;
                        case "w:vMerge":
                            if (table == 1 && inTcPr && wc != null) wc.vMerge = "restart".equals(val) ? 1 : 2;
                            break;
                        case "w:shd":
                            if (table == 1 && inTcPr && wc != null) wc.fill = cellColor(p.getAttributeValue(null, "w:fill"));
                            else if (inRun) run[HIGHLIGHT] = cellColor(p.getAttributeValue(null, "w:fill"));
                            break;
                        // Formatting of text in cells, as in the body.
                        case "w:r":
                            inRun = true;
                            Arrays.fill(run, 0);
                            break;
                        case "w:rFonts":
                            if (inRun) {
                                String f = p.getAttributeValue(null, "w:ascii");
                                if (f == null) f = p.getAttributeValue(null, "w:hAnsi");
                                run[FONT] = Math.max(0, fontIndex(f));
                            }
                            break;
                        case "w:b":
                            if (inRun) run[BOLD] = !on(val) ? 0 : "true".equals(val) ? 2 : 1;
                            break;
                        case "w:i": if (inRun) run[ITALIC] = on(val) ? 1 : 0; break;
                        case "w:u": if (inRun) run[UNDERLINE] = val != null && !val.equals("none") ? 1 : 0; break;
                        case "w:strike": if (inRun) run[STRIKE] = on(val) ? 1 : 0; break;
                        case "w:color": if (inRun) { Integer c = color(val); run[COLOR] = c == null ? 0 : c; } break;
                        case "w:highlight": if (inRun && val != null && HIGHLIGHT_NAMES.containsKey(val)) run[HIGHLIGHT] = HIGHLIGHT_NAMES.get(val); break;
                        case "w:sz": if (inRun && val != null) run[SIZE] = Math.round(parse(val) / 2f); break;
                        case "w:vAlign":
                            if (table == 1 && inTcPr && wc != null) wc.v = "center".equals(val) ? 1 : "bottom".equals(val) ? 2 : 0;
                            break;
                        case "w:jc":
                            if (table == 1 && inTblPr) wt.align = "center".equals(val) ? 1 : "right".equals(val) || "end".equals(val) ? 2 : 0;
                            else if (table == 1 && wc != null && wc.h < 0 && !inTcPr)
                                wc.h = "center".equals(val) ? 1 : "right".equals(val) || "end".equals(val) ? 2 : 0;
                            break;
                        case "w:p":
                            if (cell != null && cellPara) cell.append('\n');
                            cellPara = true;
                            break;
                        case "w:t":
                            inText = true;
                            if (cell != null) cellT = cell.length();
                            break;
                        case "w:tab": if (cell != null) cell.append('\t'); break;
                        default:
                            if (table != 1) break;
                            if (inCellMar) {
                                // Cell margins: left and right, top and bottom (a cell's own margins are not kept).
                                if (wt != null && !inTcPr) {
                                    int m = parse(String.valueOf(p.getAttributeValue(null, "w:w")));
                                    if (tag.equals("w:left") || tag.equals("w:start")) wt.padH = m / 20f;
                                    if (tag.equals("w:top")) wt.padV = m / 20f;
                                }
                            } else if (inBorders || inTcBorders) {
                                int side = wordSide(tag);
                                if (side < 0) break;
                                int edge = wordEdge(val, p.getAttributeValue(null, "w:sz"), p.getAttributeValue(null, "w:color"));
                                if (inTcBorders && wc != null) wc.edges[side] = edge;
                                else if (inBorders) wt.borders[side] = edge;
                            }
                            break;
                    }
                    continue;
                }
                switch (tag) {
                    case "w:p":
                        if (count++ > 0) out.append('\n');
                        pStart = out.length();
                        type = NORMAL;
                        indentTwips = ilvl = 0;
                        align = LEFT;
                        checked = false;
                        firstText = true;
                        afterBreak = false;
                        break;
                    case "w:pPr": inPPr = true; break;
                    case "w:pStyle": {
                        String v = String.valueOf(val).toLowerCase(Locale.ROOT).replace(" ", "");
                        if (v.equals("title")) type = TITLE;
                        else if (v.equals("heading1")) type = H1;
                        else if (v.equals("heading2") || v.equals("subtitle")) type = H2;
                        else if (v.startsWith("heading")) type = H3;
                        else if (v.startsWith("listnumber") || v.startsWith("listbullet")) {
                            type = v.startsWith("listnumber") ? NUMBER : BULLET;
                            // "List Bullet 2" is the second level.
                            String digits = v.replaceAll("\\D", "");
                            if (!digits.isEmpty()) ilvl = Math.max(0, parse(digits) - 1);
                        }
                        break;
                    }
                    case "w:ilvl": if (val != null) ilvl = parse(val); break;
                    case "w:numId":
                        if (val != null && !val.equals("0") && (type == NORMAL || isList(type))) {
                            type = "bullet".equals(formats.get(val)) || !formats.containsKey(val) ? BULLET : NUMBER;
                        }
                        break;
                    case "w:ind":
                        if (inPPr) {
                            String left = p.getAttributeValue(null, "w:left");
                            if (left == null) left = p.getAttributeValue(null, "w:start");
                            if (left != null) indentTwips = parse(left);
                        }
                        break;
                    case "w:jc":
                        if (inPPr && val != null) align = val.equals("center") ? CENTER : (val.equals("right") || val.equals("end")) ? RIGHT : LEFT;
                        break;
                    case "w:pgSz":
                        pageSize[0] = parse(String.valueOf(p.getAttributeValue(null, "w:w")));
                        pageSize[1] = parse(String.valueOf(p.getAttributeValue(null, "w:h")));
                        break;
                    case "w:pgMar": {
                        String[] sides = {"w:top", "w:right", "w:bottom", "w:left"};
                        for (int k = 0; k < 4; k++) {
                            String v = p.getAttributeValue(null, sides[k]);
                            if (v != null) margins[k] = Math.abs(parse(v));
                        }
                        break;
                    }
                    case "w:r":
                        inRun = true;
                        Arrays.fill(run, 0);
                        break;
                    case "w:rFonts":
                        if (inRun) {
                            String f = p.getAttributeValue(null, "w:ascii");
                            if (f == null) f = p.getAttributeValue(null, "w:hAnsi");
                            run[FONT] = Math.max(0, fontIndex(f));
                        }
                        break;
                    case "w:b": if (inRun) run[BOLD] = on(val) ? 1 : 0; break;
                    case "w:i": if (inRun) run[ITALIC] = on(val) ? 1 : 0; break;
                    case "w:u": if (inRun) run[UNDERLINE] = val != null && !val.equals("none") ? 1 : 0; break;
                    case "w:strike": if (inRun) run[STRIKE] = on(val) ? 1 : 0; break;
                    case "w:color": if (inRun) { Integer c = color(val); run[COLOR] = c == null ? 0 : c; } break;
                    case "w:highlight": if (inRun && val != null && HIGHLIGHT_NAMES.containsKey(val)) run[HIGHLIGHT] = HIGHLIGHT_NAMES.get(val); break;
                    case "w:shd":
                        if (inRun) {
                            String fill = p.getAttributeValue(null, "w:fill");
                            if (fill != null && !fill.equalsIgnoreCase("auto") && fill.length() == 6) {
                                try { run[HIGHLIGHT] = 0xFF000000 | Integer.parseInt(fill, 16); } catch (NumberFormatException notHex) { /* not a colour: no highlight */ }
                            }
                        }
                        break;
                    case "w:sz": if (inRun && val != null) run[SIZE] = Math.round(parse(val) / 2f); break;
                    case "w:t": inText = true; tStart = out.length(); break;
                    case "w:tab": if (inRun) out.append('\t'); break;
                    case "w:br": case "w:cr":
                        if (!inRun) break;
                        if ("page".equals(p.getAttributeValue(null, "w:type"))) {
                            // A page break gets a paragraph of its own; text before it keeps this paragraph's style.
                            if (out.length() > pStart) {
                                paras.add(new int[] {type, pStart, out.length(), level(type, ilvl, indentTwips), checked ? 1 : 0, align});
                                out.append('\n');
                            }
                            int at = out.length();
                            out.append(OBJ);
                            out.setSpan(new PageBreakSpan(), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                            paras.add(new int[] {NORMAL, at, at + 1, 0, 0, LEFT});
                            out.append('\n');
                            pStart = out.length();
                            firstText = true;
                            afterBreak = true;
                        } else {
                            out.append(' ');
                        }
                        break;
                    default: break;
                }
            } else if (ev == XmlPullParser.TEXT && inInstr && instr != null) {
                instr.append(p.getText());
            } else if (ev == XmlPullParser.TEXT && inText && fallback == 0 && drawing == 0) {
                String text = p.getText().replace('\n', ' ');
                if (table > 0) {
                    if (cell != null) cell.append(text);
                    continue;
                }
                if (firstText && out.length() == pStart && !text.isEmpty()) {
                    char c0 = text.charAt(0);
                    if (c0 == '☐' || c0 == '☑' || c0 == '☒') {
                        type = CHECK;
                        checked = c0 != '☐';
                        text = text.substring(text.length() > 1 && text.charAt(1) == ' ' ? 2 : 1);
                        tStart = out.length();
                    }
                }
                if (!text.isEmpty()) firstText = false;
                out.append(text);
            } else if (ev == XmlPullParser.END_TAG) {
                if (tag.equals("mc:Fallback")) {
                    fallback--;
                    continue;
                }
                if (fallback > 0) continue;
                if (tag.equals("w:drawing") || tag.equals("w:pict")) {
                    if (--drawing == 0 && table == 0 && embed != null) {
                        byte[] data = media.get(targets.get(embed));
                        String file = targets.get(embed);
                        if (data != null && cx > 0 && cy > 0) {
                            String ext = file.substring(file.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
                            if (ext.equals("jpg")) ext = "jpeg";
                            int at = out.length();
                            out.append(OBJ);
                            out.setSpan(new PictureSpan(new Picture(data, ext, null), cx / 12700f, cy / 12700f, pxPerPt),
                                    at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                            firstText = false;
                        }
                    }
                    continue;
                }
                if (drawing > 0) continue;
                if (table > 0) {
                    switch (tag) {
                        case "w:t":
                            inText = false;
                            if (table == 1 && cell != null && cell.length() > cellT) {
                                for (int k = BOLD; k <= LAST; k++) {
                                    if (run[k] == 0 || k == SIZE && run[k] == BASE_PT) continue;
                                    // Bold from the table's look, not the text's: kept aside in case the look has none.
                                    if (k == BOLD && run[k] == 2) {
                                        if (wc != null) wc.lookBold.add(new int[] {cellT, cell.length()});
                                        continue;
                                    }
                                    place(cell, inlineSpan(k, run[k]), cellT, cell.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                                }
                            }
                            break;
                        case "w:r": inRun = false; break;
                        case "w:tc":
                            if (table == 1 && cell != null && wc != null && !rows.isEmpty()) {
                                wc.text = cellText(cell);
                                rows.get(rows.size() - 1).add(wc);
                            }
                            if (table == 1) {
                                cell = null;
                                wc = null;
                            }
                            break;
                        case "w:tcPr": if (table == 1) inTcPr = false; break;
                        case "w:tblPr": if (table == 1) inTblPr = false; break;
                        case "w:tblCellMar": case "w:tcMar": inCellMar = false; break;
                        case "w:tblBorders": if (table == 1) inBorders = false; break;
                        case "w:tcBorders": if (table == 1) inTcBorders = false; break;
                        case "w:instrText": inInstr = false; break;
                        case "w:tbl":
                            if (--table == 0) {
                                TableSpan added = addTable(out, paras, rows, grid, wt, count++ > 0);
                                if (added != null && "dxa".equals(wt.widthType) && wt.width > 0) sized.add(new Object[] {added, wt.width});
                            }
                            break;
                        default: break;
                    }
                    continue;
                }
                switch (tag) {
                    case "w:pPr": inPPr = false; break;
                    case "w:t":
                        inText = false;
                        int end = out.length();
                        if (end > tStart) {
                            for (int k = BOLD; k <= LAST; k++) {
                                if (run[k] == 0) continue;
                                if (k == SIZE && (type != NORMAL && !isList(type) || run[k] == BASE_PT)) continue;
                                place(out, inlineSpan(k, run[k]), tStart, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                            }
                        }
                        break;
                    case "w:r": inRun = false; break;
                    case "w:p":
                        if (afterBreak && out.length() == pStart) {
                            // Nothing followed the page break in this paragraph.
                            out.delete(pStart - 1, pStart);
                            break;
                        }
                        paras.add(new int[] {type, pStart, out.length(), level(type, ilvl, indentTwips), checked ? 1 : 0, align});
                        break;
                    default: break;
                }
            }
        }
        for (int[] q : paras) {
            Object block = blockSpan(q[0], q[4] == 1);
            if (block != null) out.setSpan(block, q[1], q[2], flags(block));
            if (q[3] > 0) out.setSpan(new IndentSpan(q[3], margin), q[1], q[2], Spanned.SPAN_INCLUSIVE_INCLUSIVE);
            if (q[5] != LEFT) out.setSpan(new AlignSpan(q[5]), q[1], q[2], Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        }
        int contentTwips = pageSize[0] > 0 ? pageSize[0] - (margins[1] >= 0 ? margins[1] : 1440) - (margins[3] >= 0 ? margins[3] : 1440) : 9360;
        for (Object[] z : sized) {
            Table t = ((TableSpan) z[0]).table;
            t.widthPct = Math.max(10, Math.min(100, Math.round(100f * (Integer) z[1] / Math.max(1, contentTwips))));
        }
        if (page != null && pageSize[0] > 0 && pageSize[1] > 0) {
            page[0] = pageSize[0];
            page[1] = pageSize[1];
            int[] order = {2, 3, 4, 5};
            for (int k = 0; k < 4; k++) page[order[k]] = margins[k] >= 0 ? margins[k] : 1440;
        }
        extendInline(out);
        return out;
    }

    /** List level from Word's numbering level, or indent level from the left indent. */
    private static int level(int type, int ilvl, int indentTwips) {
        // Checklist items are written 360 twips further in, to leave room for the box.
        int lv = type == BULLET || type == NUMBER ? ilvl : Math.round((indentTwips - (type == CHECK ? 360 : 0)) / 720f);
        return Math.max(0, Math.min(8, lv));
    }

    /** A Word table cell as read: its text and the formatting Write keeps. */
    private static final class WordCell {
        CharSequence text = "";
        int span = 1, vMerge, fill, v, h = -1, dir;
        boolean nowrap;
        /** Top, right, bottom, left as Table edges; -1 where the cell names none. */
        final int[] edges = {-1, -1, -1, -1};
        String formula, format;
        /** Bold that came from the table's look, kept in case the table read back has no such look. */
        final ArrayList<int[]> lookBold = new ArrayList<>();

        /** A field in the cell: a formula ("=SUM(ABOVE) \# "0.00"") is kept, other fields are not. */
        void field(String instruction) {
            if (instruction == null) return;
            String f = instruction.trim();
            if (!f.startsWith("=")) return;
            int sw = f.indexOf("\\#");
            if (sw >= 0) {
                String rest = f.substring(sw + 2).trim();
                if (rest.startsWith("\"")) {
                    int q = rest.indexOf('"', 1);
                    format = q > 0 ? rest.substring(1, q) : rest.substring(1);
                } else {
                    format = rest.split("\\s+")[0];
                }
                f = f.substring(0, sw).trim();
            }
            int other = f.indexOf('\\');
            if (other >= 0) f = f.substring(0, other).trim();
            formula = f;
        }
    }

    /** A Word table's own properties as read. */
    private static final class WordTable {
        String widthType = "", layout = "";
        int width, align;
        float padH = -1, padV = -1;
        boolean styled;
        /** Header row, total row, first column, last column, banded rows, banded columns; null if not given. */
        boolean[] look;
        /** Top, right, bottom, left, inside horizontal, inside vertical; -1 where not given. */
        final int[] borders = {-1, -1, -1, -1, -1, -1};
        final ArrayList<float[]> heights = new ArrayList<>();
        final ArrayList<Boolean> header = new ArrayList<>();
    }

    private static int wordSide(String tag) {
        switch (tag) {
            case "w:top": return Table.TOP;
            case "w:right": case "w:end": return Table.RIGHT;
            case "w:bottom": return Table.BOTTOM;
            case "w:left": case "w:start": return Table.LEFT;
            case "w:insideH": return 4;
            case "w:insideV": return 5;
            default: return -1;
        }
    }

    /** A Word border as a Table edge: weight in eighths of a point and colour, 0 for none. */
    private static int wordEdge(String val, String sz, String color) {
        if (val == null || val.equals("nil") || val.equals("none")) return 0;
        int eighths = sz == null ? 4 : Math.max(1, parse(sz));
        int c = cellColor(color);
        return Table.edge(eighths, c == 0 ? Table.DEFAULT_BORDER : c);
    }

    private static boolean flag(XmlPullParser p, String name, boolean otherwise) {
        String v = p.getAttributeValue(null, name);
        return v == null ? otherwise : on(v);
    }

    private static int parseHex(String v) {
        try { return Integer.parseInt(v.trim(), 16); } catch (NumberFormatException e) { return 0; }
    }

    /** A colour written as six hex digits, opaque; 0 for "auto" or anything else. */
    private static int cellColor(String hex) {
        if (hex == null || hex.length() != 6) return 0;
        try {
            return 0xFF000000 | Integer.parseInt(hex, 16);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static TableSpan addTable(SpannableStringBuilder out, ArrayList<int[]> paras, ArrayList<ArrayList<WordCell>> rows,
            ArrayList<Integer> grid, WordTable wt, boolean newline) {
        int cols = 0;
        for (ArrayList<WordCell> r : rows) {
            int w = 0;
            for (WordCell c : r) w += c.span;
            cols = Math.max(cols, w);
        }
        if (rows.isEmpty() || cols == 0) return null;
        int n = rows.size();
        CharSequence[][] cells = new CharSequence[n][cols];
        int[][] fill = new int[n][cols], align = new int[n][cols];
        WordCell[][] from = new WordCell[n][cols];
        for (CharSequence[] row : cells) Arrays.fill(row, "");
        // Merged areas, grown downwards as cells that continue them ("vMerge") are met.
        ArrayList<int[]> areas = new ArrayList<>();
        // Each area's cells as read: the first one, and the last one (for the bottom border).
        java.util.IdentityHashMap<int[], WordCell[]> ends = new java.util.IdentityHashMap<>();
        for (int r = 0; r < n; r++) {
            int x = 0;
            for (WordCell wc : rows.get(r)) {
                int last = Math.min(cols - 1, x + wc.span - 1);
                int[] above = null;
                if (wc.vMerge == 2 && r > 0) {
                    for (int[] m : areas) if (m[1] == x && m[2] == r - 1) above = m;
                }
                if (above != null) {
                    above[2] = r;
                    ends.get(above)[1] = wc;
                    for (int c = x; c <= Math.min(cols - 1, above[3]); c++) {
                        fill[r][c] = fill[above[0]][above[1]];
                        align[r][c] = align[above[0]][above[1]];
                    }
                } else {
                    cells[r][x] = wc.text;
                    from[r][x] = wc;
                    int position = wc.v * 3 + Math.max(0, wc.h);
                    for (int c = x; c <= last; c++) {
                        fill[r][c] = wc.fill;
                        align[r][c] = position;
                    }
                    int[] area = {r, x, r, last};
                    areas.add(area);
                    ends.put(area, new WordCell[] {wc, wc});
                }
                x = last + 1;
                if (x >= cols) break;
            }
        }
        ArrayList<int[]> merges = new ArrayList<>();
        for (int[] m : areas) if (m[0] != m[2] || m[1] != m[3]) merges.add(m);
        float[] widths = equalColumns(cols);
        if (grid.size() == cols) {
            float sum = 0;
            for (int g : grid) sum += Math.max(0, g);
            if (sum > 0) for (int c = 0; c < cols; c++) widths[c] = Math.max(0, grid.get(c)) / sum;
        }
        int border = 0;
        for (int e : wt.borders) if (border == 0 && e > 0) border = Table.color(e);
        Table t = new Table(cells, widths, fill, align, merges, border == 0 ? Table.DEFAULT_BORDER : border, false);
        // Header rows: the rows at the top marked to repeat on each page.
        int head = 0;
        while (head < n && head < wt.header.size() && wt.header.get(head)) head++;
        t.headerRows = head;
        for (int r = 0; r < n && r < wt.heights.size(); r++) {
            t.rowRule[r] = Math.round(wt.heights.get(r)[0]);
            t.rowPt[r] = wt.heights.get(r)[1];
        }
        boolean auto = "autofit".equals(wt.layout);
        if (auto && "auto".equals(wt.widthType)) t.autofit = Table.CONTENTS;
        else if (auto && "pct".equals(wt.widthType) && wt.width >= 5000) t.autofit = Table.WINDOW;
        if ("pct".equals(wt.widthType) && wt.width > 0) t.widthPct = Math.max(10, Math.min(100, Math.round(wt.width / 50f)));
        t.tableAlign = wt.align;
        if (wt.padH >= 0) t.padH = wt.padH;
        if (wt.padV >= 0) t.padV = wt.padV;
        // Word's look options only mean something with a table style; tables without one are Write's own.
        if (wt.look != null && !wt.styled) {
            t.totalRow = wt.look[1];
            t.firstColumn = wt.look[2];
            t.lastColumn = wt.look[3];
            t.bandedRows = wt.look[4];
            t.bandedColumns = wt.look[5];
        }
        // Borders: the cell's own, else the table's (outside at the edges, inside between cells), else a plain line.
        boolean anyBorders = false;
        for (int e : wt.borders) if (e >= 0) anyBorders = true;
        for (int[] area : areas) {
            WordCell[] ab = ends.get(area);
            int r = area[0], c = area[1];
            int[] own = {ab[0].edges[Table.TOP], ab[0].edges[Table.RIGHT], ab[1].edges[Table.BOTTOM], ab[0].edges[Table.LEFT]};
            int[] fromTable = {
                    area[0] == 0 ? wt.borders[Table.TOP] : wt.borders[4],
                    area[3] == cols - 1 ? wt.borders[Table.RIGHT] : wt.borders[5],
                    area[2] == n - 1 ? wt.borders[Table.BOTTOM] : wt.borders[4],
                    area[1] == 0 ? wt.borders[Table.LEFT] : wt.borders[5]};
            for (int side = 0; side < 4; side++) {
                int v = own[side] >= 0 ? own[side] : fromTable[side] >= 0 ? fromTable[side] : anyBorders ? 0 : Table.edge(4, t.border);
                t.edges[r][c][side] = v;
            }
            WordCell wc = ab[0];
            for (int rr = area[0]; rr <= area[2]; rr++) {
                for (int cc = area[1]; cc <= area[3]; cc++) {
                    t.dir[rr][cc] = wc.dir;
                    t.nowrap[rr][cc] = wc.nowrap;
                }
            }
            if (wc.formula != null) {
                t.formula[r][c] = wc.formula;
                t.format[r][c] = wc.format;
            }
        }
        t.done();
        // Bold that the file marked as the table's own, in cells this table doesn't make bold.
        for (int r = 0; r < n; r++) {
            for (int c = 0; c < cols; c++) {
                WordCell wc = from[r][c];
                if (wc == null || wc.lookBold.isEmpty() || t.boldAt(r, c) || t.formula[r][c] != null) continue;
                SpannableStringBuilder e = new SpannableStringBuilder(t.text[r][c]);
                for (int[] range : wc.lookBold) {
                    if (range[1] <= e.length()) place(e, inlineSpan(BOLD, 1), range[0], range[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                t.text[r][c] = cellText(e);
            }
        }
        if (newline) out.append('\n');
        int at = out.length();
        out.append(OBJ);
        TableSpan span = new TableSpan(t, Math.round(6.5f * 72 * pxPerPt), pxPerPt);
        out.setSpan(span, at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        paras.add(new int[] {NORMAL, at, at + 1, 0, 0, LEFT});
        return span;
    }

    private static HashMap<String, String> relationTargets(String rels) throws Exception {
        HashMap<String, String> out = new HashMap<>();
        if (rels == null) return out;
        XmlPullParser p = parser();
        p.setInput(new StringReader(rels));
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev == XmlPullParser.START_TAG && p.getName().equals("Relationship")) {
                String id = p.getAttributeValue(null, "Id"), target = p.getAttributeValue(null, "Target");
                if (id == null || target == null) continue;
                out.put(id, target.startsWith("/") ? target.substring(1) : "word/" + target);
            }
        }
        return out;
    }

    private static long parseLong(String v) {
        try { return v == null ? 0 : Long.parseLong(v.trim()); } catch (NumberFormatException e) { return 0; }
    }

    private static byte[] bytes(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[16384];
        for (int n; (n = in.read(chunk)) > 0; ) {
            buffer.write(chunk, 0, n);
            if (buffer.size() > 64 * 1024 * 1024) throw new IOException("File is too large");
        }
        return buffer.toByteArray();
    }

    private static int parse(String v) {
        try { return Integer.parseInt(v.trim()); } catch (NumberFormatException e) { return 0; }
    }

    private static boolean on(String v) {
        return v == null || !(v.equals("0") || v.equals("false") || v.equals("off") || v.equals("none"));
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[16384];
        for (int n; (n = in.read(chunk)) > 0; ) {
            buffer.write(chunk, 0, n);
            if (buffer.size() > 64 * 1024 * 1024) throw new IOException("File is too large");
        }
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }

    /** numId to the list format ("bullet", "decimal", ...) of its first level. */
    private static HashMap<String, String> listFormats(String numbering) throws Exception {
        HashMap<String, String> abstractFormat = new HashMap<>(), result = new HashMap<>(), numToAbstract = new HashMap<>();
        if (numbering == null) return result;
        XmlPullParser p = parser();
        p.setInput(new StringReader(numbering));
        String abs = null, level = null, num = null;
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev == XmlPullParser.START_TAG) {
                switch (p.getName()) {
                    case "w:abstractNum": abs = p.getAttributeValue(null, "w:abstractNumId"); break;
                    case "w:lvl": level = p.getAttributeValue(null, "w:ilvl"); break;
                    case "w:numFmt":
                        if (abs != null && "0".equals(level)) abstractFormat.put(abs, p.getAttributeValue(null, "w:val"));
                        break;
                    case "w:num": num = p.getAttributeValue(null, "w:numId"); break;
                    case "w:abstractNumId":
                        if (num != null) numToAbstract.put(num, p.getAttributeValue(null, "w:val"));
                        break;
                    default: break;
                }
            } else if (ev == XmlPullParser.END_TAG) {
                if (p.getName().equals("w:abstractNum")) abs = null;
                else if (p.getName().equals("w:num")) num = null;
            }
        }
        for (java.util.Map.Entry<String, String> e : numToAbstract.entrySet()) {
            String f = abstractFormat.get(e.getValue());
            if (f != null) result.put(e.getKey(), f);
        }
        return result;
    }

    private RichText() { }
}
