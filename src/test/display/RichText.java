package test.display;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.LeadingMarginSpan;
import android.text.style.MetricAffectingSpan;
import android.text.style.StyleSpan;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The writing app's document model: plain text with spans. Paragraph kinds (headings and
 * lists) are spans covering one paragraph each; bold and italic are StyleSpans.
 * Also reads and writes Markdown and simple Word (.docx) files.
 */
final class RichText {
    static final int NORMAL = 0, H1 = 1, H2 = 2, BULLET = 3, NUMBER = 4;

    /** Larger, bold text for headings. Size is relative, so it suits any view. */
    static final class HeadingSpan extends MetricAffectingSpan {
        final int level;
        HeadingSpan(int level) { this.level = level; }
        private void apply(TextPaint p) {
            p.setTextSize(p.getTextSize() * (level == 1 ? 1.6f : 1.3f));
            p.setTypeface(Typeface.create(p.getTypeface(), Typeface.BOLD));
        }
        @Override public void updateMeasureState(TextPaint p) { apply(p); }
        @Override public void updateDrawState(TextPaint p) { apply(p); }
    }

    /** Bullet or number in the left margin. Numbers count the list items above. */
    static final class ListSpan implements LeadingMarginSpan {
        final boolean numbered;
        final int margin;
        ListSpan(boolean numbered, int margin) {
            this.numbered = numbered;
            this.margin = margin;
        }
        @Override public int getLeadingMargin(boolean first) { return margin; }
        @Override
        public void drawLeadingMargin(Canvas c, Paint p, int x, int dir, int top, int baseline, int bottom,
                CharSequence text, int start, int end, boolean first, Layout layout) {
            if (!first || !(text instanceof Spanned)) return;
            Spanned s = (Spanned) text;
            if (!startsParagraph(s, start)) return;
            Paint.Style style = p.getStyle();
            p.setStyle(Paint.Style.FILL);
            if (numbered) {
                String label = number(s, start) + ".";
                c.drawText(label, x + dir * margin * 0.72f - (dir > 0 ? p.measureText(label) : 0), baseline, p);
            } else {
                float r = p.getTextSize() * 0.13f;
                c.drawCircle(x + dir * margin * 0.45f, baseline - p.getTextSize() * 0.32f, r, p);
            }
            p.setStyle(style);
        }
        private boolean startsParagraph(Spanned s, int start) {
            for (ListSpan l : s.getSpans(start, start, ListSpan.class)) if (s.getSpanStart(l) == start) return true;
            return false;
        }
    }

    /** Position of this numbered item: 1 + the numbered paragraphs directly above it. */
    static int number(Spanned s, int start) {
        int n = 1, pos = start;
        while (pos > 0) {
            int prevStart = lastNewline(s, pos - 2) + 1;
            if (blockAt(s, prevStart) != NUMBER) break;
            n++;
            pos = prevStart;
        }
        return n;
    }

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

    static Object make(int type, int margin) {
        switch (type) {
            case H1: return new HeadingSpan(1);
            case H2: return new HeadingSpan(2);
            case BULLET: return new ListSpan(false, margin);
            case NUMBER: return new ListSpan(true, margin);
            default: return null;
        }
    }

    static int typeOf(Object span) {
        if (span instanceof HeadingSpan) return ((HeadingSpan) span).level == 1 ? H1 : H2;
        if (span instanceof ListSpan) return ((ListSpan) span).numbered ? NUMBER : BULLET;
        return NORMAL;
    }

    private static boolean isBlock(Object span) { return span instanceof HeadingSpan || span instanceof ListSpan; }

    /** The kind of the paragraph starting at ps. */
    static int blockAt(Spanned s, int ps) {
        for (Object span : s.getSpans(ps, ps, Object.class)) {
            if (isBlock(span) && s.getSpanStart(span) <= ps && ps <= s.getSpanEnd(span)) return typeOf(span);
        }
        return NORMAL;
    }

    /**
     * Rebuilds paragraph spans so there is exactly one per paragraph. A span that grew over
     * several paragraphs (by typing Enter inside it) is handed to each of them.
     */
    static void normalize(Editable e, int margin) {
        ArrayList<int[]> found = new ArrayList<>();
        ArrayList<Object> spans = new ArrayList<>();
        for (Object span : e.getSpans(0, e.length(), Object.class)) {
            if (!isBlock(span)) continue;
            spans.add(span);
            found.add(new int[] {typeOf(span), e.getSpanStart(span), e.getSpanEnd(span)});
        }
        // Work out what each paragraph should be.
        ArrayList<int[]> wanted = new ArrayList<>();
        int ps = 0;
        while (true) {
            int pe = nextNewline(e, ps);
            for (int[] f : found) {
                if (f[1] <= ps && ps <= f[2]) {
                    wanted.add(new int[] {f[0], ps, pe});
                    break;
                }
            }
            if (pe >= e.length()) break;
            ps = pe + 1;
        }
        // Most keystrokes change nothing here; leave the spans alone so the text is not re-laid out.
        if (wanted.size() == found.size()) {
            boolean same = true;
            for (int[] w : wanted) {
                boolean match = false;
                for (int[] f : found) if (f[0] == w[0] && f[1] == w[1] && f[2] == w[2]) { match = true; break; }
                if (!match) { same = false; break; }
            }
            if (same) return;
        }
        for (Object span : spans) e.removeSpan(span);
        for (int[] w : wanted) e.setSpan(make(w[0], margin), w[1], w[2], Spanned.SPAN_INCLUSIVE_INCLUSIVE);
    }

    static void setBlock(Editable e, int ps, int type, int margin) {
        int pe = nextNewline(e, ps);
        for (Object span : e.getSpans(ps, pe, Object.class)) {
            if (isBlock(span) && e.getSpanStart(span) <= ps && ps <= e.getSpanEnd(span)) e.removeSpan(span);
        }
        if (type != NORMAL) e.setSpan(make(type, margin), ps, pe, Spanned.SPAN_INCLUSIVE_INCLUSIVE);
    }

    /** Applies a paragraph kind to every paragraph in the selection, or removes it if all have it. */
    static void toggleBlock(Editable e, int selStart, int selEnd, int type, int margin) {
        int first = paragraph(e, selStart)[0];
        int last = paragraph(e, selEnd)[0];
        boolean all = true;
        for (int ps = first; ; ) {
            if (blockAt(e, ps) != type) all = false;
            int pe = nextNewline(e, ps);
            if (ps >= last || pe >= e.length()) break;
            ps = pe + 1;
        }
        for (int ps = first; ; ) {
            setBlock(e, ps, all ? NORMAL : type, margin);
            int pe = nextNewline(e, ps);
            if (ps >= last || pe >= e.length()) break;
            ps = pe + 1;
        }
    }

    // ---------------------------------------------------------------- bold and italic

    private static boolean endInclusive(Spanned s, Object span) {
        int f = s.getSpanFlags(span) & Spanned.SPAN_POINT_MARK_MASK;
        return f == Spanned.SPAN_INCLUSIVE_INCLUSIVE || f == Spanned.SPAN_EXCLUSIVE_INCLUSIVE;
    }

    /** True if the character at i is in this style. */
    static boolean styledAt(Spanned s, int i, int style) {
        for (StyleSpan span : s.getSpans(i, i + 1, StyleSpan.class)) {
            if (span.getStyle() == style && s.getSpanStart(span) <= i && i < s.getSpanEnd(span)) return true;
        }
        return false;
    }

    /** True if text typed at the caret would get this style. */
    static boolean activeAt(Spanned s, int pos, int style) {
        for (StyleSpan span : s.getSpans(pos, pos, StyleSpan.class)) {
            if (span.getStyle() != style) continue;
            int a = s.getSpanStart(span), b = s.getSpanEnd(span);
            if ((a < pos && pos < b) || (a == b && a == pos) || (b == pos && a < pos && endInclusive(s, span))) return true;
        }
        return false;
    }

    static void toggleInline(Editable e, int start, int end, int style) {
        if (start == end) {
            boolean on = activeAt(e, start, style);
            if (!on) {
                e.setSpan(new StyleSpan(style), start, start, Spanned.SPAN_INCLUSIVE_INCLUSIVE);
                return;
            }
            for (StyleSpan span : e.getSpans(start, start, StyleSpan.class)) {
                if (span.getStyle() != style) continue;
                int a = e.getSpanStart(span), b = e.getSpanEnd(span);
                e.removeSpan(span);
                if (a < start) e.setSpan(new StyleSpan(style), a, start, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (start < b) e.setSpan(new StyleSpan(style), start, b, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
            }
            return;
        }
        boolean all = true;
        for (int i = start; i < end && all; i++) {
            if (e.charAt(i) != '\n' && !styledAt(e, i, style)) all = false;
        }
        for (StyleSpan span : e.getSpans(start, end, StyleSpan.class)) {
            if (span.getStyle() != style) continue;
            int a = e.getSpanStart(span), b = e.getSpanEnd(span);
            if (b < start || a > end) continue;
            e.removeSpan(span);
            if (a < start) e.setSpan(new StyleSpan(style), a, start, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (end < b) e.setSpan(new StyleSpan(style), end, b, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
        }
        if (!all) e.setSpan(new StyleSpan(style), start, end, Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
    }

    /** A copy with list margins rescaled, for showing the same text at another size. */
    static SpannableStringBuilder scaledCopy(Spanned s, float factor) {
        SpannableStringBuilder copy = new SpannableStringBuilder(s);
        for (ListSpan l : copy.getSpans(0, copy.length(), ListSpan.class)) {
            int a = copy.getSpanStart(l), b = copy.getSpanEnd(l), f = copy.getSpanFlags(l);
            copy.removeSpan(l);
            copy.setSpan(new ListSpan(l.numbered, Math.round(l.margin * factor)), a, b, f);
        }
        return copy;
    }

    // ---------------------------------------------------------------- Markdown

    /** @param blankLines separate paragraphs with blank lines (normal Markdown) or single newlines */
    static String toMarkdown(Spanned s, boolean blankLines) {
        StringBuilder out = new StringBuilder();
        int ps = 0, prevType = -1;
        while (true) {
            int pe = nextNewline(s, ps), type = blockAt(s, ps);
            if (ps > 0) {
                boolean listRun = (type == BULLET || type == NUMBER) && type == prevType;
                out.append(blankLines && !listRun ? "\n\n" : "\n");
            }
            if (type == H1) out.append("# ");
            else if (type == H2) out.append("## ");
            else if (type == BULLET) out.append("- ");
            else if (type == NUMBER) out.append(number(s, ps)).append(". ");
            boolean bold = false, italic = false;
            for (int i = ps; i < pe; i++) {
                boolean b = styledAt(s, i, Typeface.BOLD), it = styledAt(s, i, Typeface.ITALIC);
                if (italic && !it) { out.append('*'); italic = false; }
                if (bold && !b) {
                    if (italic) { out.append('*'); italic = false; }
                    out.append("**");
                    bold = false;
                }
                if (b && !bold) { out.append("**"); bold = true; }
                if (it && !italic) { out.append('*'); italic = true; }
                char c = s.charAt(i);
                if (c == '*' || c == '_' || c == '\\' || (i == ps && (c == '#' || c == '-' || c == '+'))) out.append('\\');
                out.append(c);
            }
            if (italic) out.append('*');
            if (bold) out.append("**");
            prevType = type;
            if (pe >= s.length()) break;
            ps = pe + 1;
        }
        return out.toString();
    }

    /** @param blankLines treat blank lines as paragraph breaks (normal Markdown) rather than empty paragraphs */
    static SpannableStringBuilder fromMarkdown(String md, boolean blankLines, int margin) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        ArrayList<int[]> blocks = new ArrayList<>();
        String[] lines = md.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        boolean firstPara = true;
        for (String line : lines) {
            if (blankLines && line.trim().isEmpty()) continue;
            int type = NORMAL;
            String body = line;
            java.util.regex.Matcher numbered = java.util.regex.Pattern.compile("^\\s*\\d+[.)]\\s+").matcher(line);
            if (line.startsWith("# ")) { type = H1; body = line.substring(2); }
            else if (line.matches("^#{2,6} .*")) { type = H2; body = line.substring(line.indexOf(' ') + 1); }
            else if (line.matches("^\\s*[-*+] .*")) { type = BULLET; body = line.substring(line.indexOf(' ', line.indexOf(line.trim().charAt(0))) + 1); }
            else if (numbered.find()) { type = NUMBER; body = line.substring(numbered.end()); }
            if (!firstPara) out.append('\n');
            firstPara = false;
            int ps = out.length();
            inline(out, body);
            if (type != NORMAL) blocks.add(new int[] {type, ps, out.length()});
        }
        for (int[] b : blocks) out.setSpan(make(b[0], margin), b[1], b[2], Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        return out;
    }

    private static void inline(SpannableStringBuilder out, String s) {
        int boldStart = -1, italicStart = -1;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                out.append(s.charAt(++i));
            } else if (s.startsWith("**", i) || s.startsWith("__", i)) {
                if (boldStart < 0) boldStart = out.length();
                else {
                    if (out.length() > boldStart) out.setSpan(new StyleSpan(Typeface.BOLD), boldStart, out.length(), Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
                    boldStart = -1;
                }
                i++;
            } else if (c == '*' || (c == '_' && (italicStart >= 0
                    ? i + 1 >= s.length() || !Character.isLetterOrDigit(s.charAt(i + 1))
                    : i == 0 || !Character.isLetterOrDigit(s.charAt(i - 1))))) {
                if (italicStart < 0) italicStart = out.length();
                else {
                    if (out.length() > italicStart) out.setSpan(new StyleSpan(Typeface.ITALIC), italicStart, out.length(), Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
                    italicStart = -1;
                }
            } else {
                out.append(c);
            }
        }
    }

    // ---------------------------------------------------------------- Word (.docx)

    private static String xml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    static void toDocx(Spanned s, OutputStream stream) throws IOException {
        StringBuilder body = new StringBuilder();
        StringBuilder nums = new StringBuilder();
        int nextNum = 3, listNum = 0, prevType = NORMAL;
        int ps = 0;
        while (true) {
            int pe = nextNewline(s, ps), type = blockAt(s, ps);
            body.append("<w:p>");
            if (type != NORMAL) {
                body.append("<w:pPr>");
                if (type == H1) body.append("<w:pStyle w:val=\"Heading1\"/>");
                else if (type == H2) body.append("<w:pStyle w:val=\"Heading2\"/>");
                else {
                    if (type == BULLET) listNum = 1;
                    else if (prevType != NUMBER) {
                        // Each separate numbered list starts again at 1.
                        listNum = nextNum++;
                        nums.append("<w:num w:numId=\"").append(listNum).append("\"><w:abstractNumId w:val=\"1\"/>")
                                .append("<w:lvlOverride w:ilvl=\"0\"><w:startOverride w:val=\"1\"/></w:lvlOverride></w:num>");
                    }
                    body.append("<w:pStyle w:val=\"ListParagraph\"/><w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"")
                            .append(listNum).append("\"/></w:numPr>");
                }
                body.append("</w:pPr>");
            }
            int i = ps;
            while (i < pe) {
                boolean b = styledAt(s, i, Typeface.BOLD), it = styledAt(s, i, Typeface.ITALIC);
                int j = i;
                while (j < pe && styledAt(s, j, Typeface.BOLD) == b && styledAt(s, j, Typeface.ITALIC) == it) j++;
                body.append("<w:r>");
                if (b || it) body.append("<w:rPr>").append(b ? "<w:b/>" : "").append(it ? "<w:i/>" : "").append("</w:rPr>");
                String[] parts = s.subSequence(i, j).toString().split("\t", -1);
                for (int k = 0; k < parts.length; k++) {
                    if (k > 0) body.append("<w:tab/>");
                    if (!parts[k].isEmpty()) body.append("<w:t xml:space=\"preserve\">").append(xml(parts[k])).append("</w:t>");
                }
                body.append("</w:r>");
                i = j;
            }
            body.append("</w:p>");
            prevType = type;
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
        put(zip, "word/styles.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<w:styles xmlns:w=\"" + W + "\">"
                + "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/>"
                + "<w:pPr><w:spacing w:after=\"160\" w:line=\"276\" w:lineRule=\"auto\"/></w:pPr><w:rPr><w:sz w:val=\"24\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Heading1\"><w:name w:val=\"heading 1\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:next w:val=\"Normal\"/><w:qFormat/><w:pPr><w:keepNext/><w:spacing w:before=\"360\" w:after=\"120\"/><w:outlineLvl w:val=\"0\"/></w:pPr>"
                + "<w:rPr><w:b/><w:sz w:val=\"40\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Heading2\"><w:name w:val=\"heading 2\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:next w:val=\"Normal\"/><w:qFormat/><w:pPr><w:keepNext/><w:spacing w:before=\"240\" w:after=\"80\"/><w:outlineLvl w:val=\"1\"/></w:pPr>"
                + "<w:rPr><w:b/><w:sz w:val=\"32\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"ListParagraph\"><w:name w:val=\"List Paragraph\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:pPr><w:spacing w:after=\"60\"/><w:ind w:left=\"720\"/></w:pPr></w:style>"
                + "</w:styles>");
        put(zip, "word/numbering.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<w:numbering xmlns:w=\"" + W + "\">"
                + "<w:abstractNum w:abstractNumId=\"0\"><w:lvl w:ilvl=\"0\"><w:start w:val=\"1\"/><w:numFmt w:val=\"bullet\"/>"
                + "<w:lvlText w:val=\"•\"/><w:lvlJc w:val=\"left\"/><w:pPr><w:ind w:left=\"720\" w:hanging=\"360\"/></w:pPr></w:lvl></w:abstractNum>"
                + "<w:abstractNum w:abstractNumId=\"1\"><w:lvl w:ilvl=\"0\"><w:start w:val=\"1\"/><w:numFmt w:val=\"decimal\"/>"
                + "<w:lvlText w:val=\"%1.\"/><w:lvlJc w:val=\"left\"/><w:pPr><w:ind w:left=\"720\" w:hanging=\"360\"/></w:pPr></w:lvl></w:abstractNum>"
                + "<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num>"
                + "<w:num w:numId=\"2\"><w:abstractNumId w:val=\"1\"/></w:num>"
                + nums
                + "</w:numbering>");
        put(zip, "word/document.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<w:document xmlns:w=\"" + W + "\"><w:body>" + body
                + "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/></w:sectPr>"
                + "</w:body></w:document>");
        zip.finish();
        zip.flush();
    }

    private static void put(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    /** Reads the text, headings, lists, bold and italic of a Word file. Everything else is dropped. */
    static SpannableStringBuilder fromDocx(InputStream in, int margin) throws Exception {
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
        ArrayList<int[]> blocks = new ArrayList<>();
        XmlPullParser p = Xml.newPullParser();
        p.setInput(new StringReader(document));
        int type = NORMAL, pStart = 0, tStart = 0, paragraphs = 0;
        boolean bold = false, italic = false, inRun = false, inText = false;
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            String tag = p.getName();
            if (ev == XmlPullParser.START_TAG) {
                switch (tag) {
                    case "w:p":
                        if (paragraphs++ > 0) out.append('\n');
                        pStart = out.length();
                        type = NORMAL;
                        break;
                    case "w:pStyle": {
                        String v = String.valueOf(p.getAttributeValue(null, "w:val")).toLowerCase().replace(" ", "");
                        if (v.equals("title") || v.equals("heading1")) type = H1;
                        else if (v.startsWith("heading") || v.equals("subtitle")) type = H2;
                        // Word often marks lists with a style rather than numbering codes.
                        else if (v.startsWith("listnumber")) type = NUMBER;
                        else if (v.startsWith("listbullet")) type = BULLET;
                        break;
                    }
                    case "w:numId": {
                        String id = p.getAttributeValue(null, "w:val");
                        if (id != null && !id.equals("0") && type == NORMAL) {
                            type = "bullet".equals(formats.get(id)) || !formats.containsKey(id) ? BULLET : NUMBER;
                        }
                        break;
                    }
                    case "w:r":
                        inRun = true;
                        bold = italic = false;
                        break;
                    case "w:b":
                        if (inRun) bold = on(p.getAttributeValue(null, "w:val"));
                        break;
                    case "w:i":
                        if (inRun) italic = on(p.getAttributeValue(null, "w:val"));
                        break;
                    case "w:t":
                        inText = true;
                        tStart = out.length();
                        break;
                    case "w:tab":
                        if (inRun) out.append('\t');
                        break;
                    case "w:br":
                    case "w:cr":
                        if (inRun) out.append(' ');
                        break;
                    default:
                        break;
                }
            } else if (ev == XmlPullParser.TEXT && inText) {
                out.append(p.getText().replace('\n', ' '));
            } else if (ev == XmlPullParser.END_TAG) {
                switch (tag) {
                    case "w:t":
                        inText = false;
                        if (out.length() > tStart) {
                            if (bold) out.setSpan(new StyleSpan(Typeface.BOLD), tStart, out.length(), Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
                            if (italic) out.setSpan(new StyleSpan(Typeface.ITALIC), tStart, out.length(), Spanned.SPAN_EXCLUSIVE_INCLUSIVE);
                        }
                        break;
                    case "w:r":
                        inRun = false;
                        break;
                    case "w:p":
                        if (type != NORMAL) blocks.add(new int[] {type, pStart, out.length()});
                        break;
                    default:
                        break;
                }
            }
        }
        for (int[] b : blocks) out.setSpan(make(b[0], margin), b[1], b[2], Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        return out;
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
