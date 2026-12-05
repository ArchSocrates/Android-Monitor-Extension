package test.display;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.AlignmentSpan;
import android.text.style.CharacterStyle;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.MetricAffectingSpan;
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
    static final int BOLD = 0, ITALIC = 1, UNDERLINE = 2, STRIKE = 3, COLOR = 4, HIGHLIGHT = 5, SIZE = 6;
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
            if (style != TITLE) p.setTypeface(Typeface.create(p.getTypeface(), Typeface.BOLD));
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
            default: return false;
        }
    }

    static Object inlineSpan(int kind, int value) {
        switch (kind) {
            case BOLD: return new StyleSpan(Typeface.BOLD);
            case ITALIC: return new StyleSpan(Typeface.ITALIC);
            case UNDERLINE: return new UnderlineSpan();
            case STRIKE: return new StrikethroughSpan();
            case COLOR: return new ForegroundColorSpan(value);
            case HIGHLIGHT: return new HighlightSpan(value);
            default: return new SizeSpan(value, pxPerPt);
        }
    }

    static int valueOf(Object o) {
        if (o instanceof ForegroundColorSpan) return ((ForegroundColorSpan) o).getForegroundColor();
        if (o instanceof HighlightSpan) return ((HighlightSpan) o).color;
        if (o instanceof SizeSpan) return ((SizeSpan) o).pt;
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
            if (a < start) e.setSpan(inlineSpan(kind, value), a, start, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (end < b) e.setSpan(inlineSpan(kind, value), end, b, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
        }
    }

    /** Bold, italic, underline or strikethrough on or off, like the toolbar buttons. */
    static void toggle(Editable e, int start, int end, int kind) {
        if (start == end) {
            boolean on = activeAt(e, start, kind) != null;
            cut(e, start, start, kind);
            if (!on) e.setSpan(inlineSpan(kind, 1), start, start, Spanned.SPAN_INCLUSIVE_INCLUSIVE);
            return;
        }
        boolean all = true;
        for (int i = start; i < end && all; i++) if (e.charAt(i) != '\n' && spanAt(e, i, kind) == null) all = false;
        cut(e, start, end, kind);
        if (!all) e.setSpan(inlineSpan(kind, 1), start, end, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
    }

    /** Sets colour, highlight or size on the selection (or for typing at the caret); null clears it. */
    static void setValue(Editable e, int start, int end, int kind, Integer value) {
        cut(e, start, end, kind);
        if (value == null) return;
        if (start == end) e.setSpan(inlineSpan(kind, value), start, start, Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        else e.setSpan(inlineSpan(kind, value), start, end, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
    }

    /** Current value for the toolbar: at the caret, or at the start of a selection. */
    static Integer valueAt(Spanned s, int start, int end, int kind) {
        Object span = start == end ? activeAt(s, start, kind) : spanAt(s, start, kind);
        return span == null ? null : valueOf(span);
    }

    static void clearFormatting(Editable e, int start, int end) {
        for (int kind = BOLD; kind <= SIZE; kind++) cut(e, start, end, kind);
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
            else for (int k = BOLD; k <= SIZE; k++) if (isKind(span, k) && a < e) parts.add(k + ":" + valueOf(span) + "@" + a + "-" + e);
        }
        java.util.Collections.sort(parts);
        for (String p : parts) b.append(p).append(';');
        return b.toString();
    }

    /** Character formats at i: bold, italic, underline, strike as 0/1; colour, highlight, size or 0. */
    static int[] attrs(Spanned s, int i) {
        int[] a = new int[7];
        for (Object span : s.getSpans(i, i + 1, Object.class)) {
            if (s.getSpanStart(span) > i || s.getSpanEnd(span) <= i) continue;
            for (int k = BOLD; k <= SIZE; k++) if (isKind(span, k)) a[k] = valueOf(span);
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
        for (String raw : lines) {
            if (blankLines && raw.trim().isEmpty()) continue;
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
        return out;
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
                    if (out.length() > bold) out.setSpan(new StyleSpan(Typeface.BOLD), bold, out.length(), Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
                    bold = -1;
                }
                i++;
            } else if (s.startsWith("~~", i)) {
                if (strike < 0) strike = out.length();
                else {
                    if (out.length() > strike) out.setSpan(new StrikethroughSpan(), strike, out.length(), Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
                    strike = -1;
                }
                i++;
            } else if (c == '*' || (c == '_' && (italic >= 0
                    ? i + 1 >= s.length() || !Character.isLetterOrDigit(s.charAt(i + 1))
                    : i == 0 || !Character.isLetterOrDigit(s.charAt(i - 1))))) {
                if (italic < 0) italic = out.length();
                else {
                    if (out.length() > italic) out.setSpan(new StyleSpan(Typeface.ITALIC), italic, out.length(), Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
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

    static void toDocx(Spanned s, OutputStream stream) throws IOException {
        StringBuilder body = new StringBuilder(), nums = new StringBuilder();
        int nextNum = 3, numberedList = 0;
        boolean prevList = false;
        int ps = 0;
        while (true) {
            int pe = nextNewline(s, ps), type = blockAt(s, ps), level = indentAt(s, ps), align = alignAt(s, ps);
            boolean list = isList(type);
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
                int[] a = attrs(s, i);
                int j = i + 1;
                while (j < pe && Arrays.equals(attrs(s, j), a)) j++;
                body.append("<w:r><w:rPr>");
                if (a[BOLD] != 0) body.append("<w:b/>");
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
                i = j;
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
                + "</Relationships>");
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
                + "<w:document xmlns:w=\"" + W + "\"><w:body>" + body
                + "<w:sectPr><w:pgSz w:w=\"12240\" w:h=\"15840\"/><w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" w:header=\"720\" w:footer=\"720\" w:gutter=\"0\"/></w:sectPr>"
                + "</w:body></w:document>");
        zip.finish();
        zip.flush();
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

    /** Reads a Word file's text and the formatting this editor supports. Tables become plain paragraphs. */
    static SpannableStringBuilder fromDocx(InputStream in) throws Exception {
        String document = null, numbering = null;
        try (ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.getName().equals("word/document.xml")) document = read(zip);
                else if (entry.getName().equals("word/numbering.xml")) numbering = read(zip);
            }
        }
        if (document == null) throw new IOException("Not a Word document");
        HashMap<String, String> formats = listFormats(numbering);
        SpannableStringBuilder out = new SpannableStringBuilder();
        ArrayList<int[]> paras = new ArrayList<>();
        XmlPullParser p = Xml.newPullParser();
        p.setInput(new StringReader(document));
        int type = NORMAL, pStart = 0, tStart = 0, count = 0, indentTwips = 0, ilvl = 0, align = LEFT;
        boolean inRun = false, inText = false, inPPr = false, checked = false, firstText = true;
        int[] run = new int[7];
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            String tag = p.getName();
            if (ev == XmlPullParser.START_TAG) {
                String val = p.getAttributeValue(null, "w:val");
                switch (tag) {
                    case "w:p":
                        if (count++ > 0) out.append('\n');
                        pStart = out.length();
                        type = NORMAL;
                        indentTwips = ilvl = 0;
                        align = LEFT;
                        checked = false;
                        firstText = true;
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
                    case "w:r":
                        inRun = true;
                        Arrays.fill(run, 0);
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
                                try { run[HIGHLIGHT] = 0xFF000000 | Integer.parseInt(fill, 16); } catch (NumberFormatException ignored) { }
                            }
                        }
                        break;
                    case "w:sz": if (inRun && val != null) run[SIZE] = Math.round(parse(val) / 2f); break;
                    case "w:t": inText = true; tStart = out.length(); break;
                    case "w:tab": if (inRun) out.append('\t'); break;
                    case "w:br": case "w:cr": if (inRun) out.append(' '); break;
                    default: break;
                }
            } else if (ev == XmlPullParser.TEXT && inText) {
                String text = p.getText().replace('\n', ' ');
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
                switch (tag) {
                    case "w:pPr": inPPr = false; break;
                    case "w:t":
                        inText = false;
                        int end = out.length();
                        if (end > tStart) {
                            for (int k = BOLD; k <= SIZE; k++) {
                                if (run[k] == 0) continue;
                                if (k == SIZE && (type != NORMAL && !isList(type) || run[k] == BASE_PT)) continue;
                                out.setSpan(inlineSpan(k, run[k]), tStart, end, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
                            }
                        }
                        break;
                    case "w:r": inRun = false; break;
                    case "w:p":
                        // Checklist items are written 360 twips further in, to leave room for the box.
                        int lv = type == BULLET || type == NUMBER ? ilvl
                                : Math.round((indentTwips - (type == CHECK ? 360 : 0)) / 720f);
                        paras.add(new int[] {type, pStart, out.length(), Math.max(0, Math.min(8, lv)), checked ? 1 : 0, align});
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
        return out;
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
        XmlPullParser p = Xml.newPullParser();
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
