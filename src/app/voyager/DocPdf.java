package app.voyager;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * A Write document laid out on its paper pages exactly as the editor shows them, and written as
 * a PDF. Text stays text (selectable and searchable, with its fonts embedded), so the file is
 * sharp at any zoom and small. The pages are laid out from the same spans the editor uses, so
 * every line, list, picture, table and page break lands where it is on screen.
 */
final class DocPdf {
    /** Pictures are kept at up to this many dots per inch of their size on the page. */
    static final int PICTURE_DPI = 300;

    final int widthPt, heightPt;
    private final Layout layout;
    private final RichText.PageSpan pages;
    private final int left, top, stride, content;
    /** Layout pixels per point: the editor's own, so every line and page break lands where it does on screen. */
    private final float scale;
    private final int count;

    /**
     * @param text the editor's text
     * @param editorPxPerPt the editor's scale, which the text's spans were made at
     * @param page width, height, top, right, bottom, left margins in twips
     * @param face the document's normal font
     */
    DocPdf(Spanned text, float editorPxPerPt, int[] page, Typeface face) {
        widthPt = Math.max(1, Math.round(page[0] / 20f));
        heightPt = Math.max(1, Math.round(page[1] / 20f));
        // Rounded the way WriteActivity.setGeometry rounds the editor's page.
        scale = editorPxPerPt;
        float px = scale / 20f;
        stride = Math.round(page[1] * px);
        top = Math.round(page[2] * px);
        left = Math.round(page[5] * px);
        int right = Math.round(page[3] * px), bottom = Math.round(page[4] * px);
        content = Math.max(1, stride - top - bottom);
        int width = Math.max(1, Math.round(page[0] * px) - left - right);

        // A fresh copy of every span: tables cache their layout, and the editor keeps using its own.
        SpannableStringBuilder copy = RichText.scaledCopy(text, 1);
        for (Object span : copy.getSpans(0, copy.length(), Object.class)) {
            // The old pagination, and the keyboard's marks: spelling underlines and words being typed.
            if (span instanceof RichText.PageSpan || span instanceof android.text.style.SuggestionSpan
                    || span.getClass().getSimpleName().equals("SpellCheckSpan")
                    || (copy.getSpanFlags(span) & Spanned.SPAN_COMPOSING) != 0) copy.removeSpan(span);
        }
        // The same pagination as the editor's, with no gap between pages.
        pages = new RichText.PageSpan(stride, content, 0.15f, Math.round(3 * RichText.BASE_PT * scale));
        copy.setSpan(pages, 0, copy.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        shrinkPictures(copy);

        TextPaint paint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
        paint.setTypeface(face);
        paint.setTextSize(RichText.BASE_PT * scale);
        paint.setColor(0xFF1F1F1F);
        // As the editor (an EditText) breaks lines: simple breaking, no hyphens.
        StaticLayout.Builder b = StaticLayout.Builder.obtain(copy, 0, copy.length(), paint, width)
                .setIncludePad(false)
                .setLineSpacing(0, 1)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
        // A text view makes room for taller fallback fonts (emoji, other scripts) from Android 9.
        if (android.os.Build.VERSION.SDK_INT >= 28) b.setUseLineSpacingFromFallbacks(true);
        layout = b.build();
        int h = layout.getHeight();
        count = h <= 0 ? 1 : (h - 1) / stride + 1;
    }

    int pages() { return count; }

    /** For tests: the page a character's line is on, and its line's top in points below the top margin. */
    int pageAt(int offset) { return pageOf(layout.getLineForOffset(offset)); }

    float topAt(int offset) {
        int line = layout.getLineForOffset(offset);
        return (pages.drawTop(layout, line) - pageOf(line) * stride) / scale;
    }

    /** For tests: where each line starts. */
    int[] lineStarts() {
        int[] starts = new int[layout.getLineCount()];
        for (int i = 0; i < starts.length; i++) starts[i] = layout.getLineStart(i);
        return starts;
    }

    /** The page a line's text is on (a line moved past a margin is on the next one). */
    private int pageOf(int line) {
        return pages.drawTop(layout, line) / stride;
    }

    /** Draws page k on a canvas measured in points, with the page's top left at 0, 0. */
    void drawPage(Canvas c, int k) {
        c.save();
        c.scale(1 / scale, 1 / scale);
        c.translate(left, top - k * stride);
        // Only this page's lines. A line moved onto the next page starts in this page's space,
        // so the clip ends where it starts; and a moved line at the top starts at its text.
        float clipTop = k * stride - top, clipBottom = (k + 1) * stride - top;
        int lines = layout.getLineCount();
        int first = firstLineOn(k);
        if (first < lines && pageOf(first) == k) {
            int raw = layout.getLineTop(first), own = pages.drawTop(layout, first);
            if (own != raw) clipTop = own;
        }
        int next = firstLineOn(k + 1);
        if (next < lines) clipBottom = Math.min(clipBottom, layout.getLineTop(next));
        c.clipRect(-left, clipTop, layout.getWidth() + left, Math.max(clipTop, clipBottom));
        layout.draw(c);
        c.restore();
    }

    /** The first line whose text is on page k or later. */
    private int firstLineOn(int k) {
        int lo = 0, hi = layout.getLineCount();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (pageOf(mid) < k) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /** Writes every page into a PDF. */
    void write(OutputStream out) throws IOException {
        PdfDocument doc = new PdfDocument();
        try {
            for (int k = 0; k < count; k++) {
                PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(widthPt, heightPt, k + 1).create());
                drawPage(page.getCanvas(), k);
                doc.finishPage(page);
            }
            doc.writeTo(out);
        } finally {
            doc.close();
        }
    }

    /** Pictures larger than 300 dpi at their size on the page are scaled down, to keep the file small. */
    private static void shrinkPictures(SpannableStringBuilder s) {
        for (RichText.PictureSpan p : s.getSpans(0, s.length(), RichText.PictureSpan.class)) {
            Bitmap b = p.picture.bitmap();
            if (b == null) continue;
            int w = Math.max(1, Math.round(p.widthPt / 72f * PICTURE_DPI));
            int h = Math.max(1, Math.round(p.heightPt / 72f * PICTURE_DPI));
            if (b.getWidth() <= w * 1.1f && b.getHeight() <= h * 1.1f) continue;
            Bitmap small = Bitmap.createScaledBitmap(b, Math.min(w, b.getWidth()), Math.min(h, b.getHeight()), true);
            int a = s.getSpanStart(p), e = s.getSpanEnd(p), f = s.getSpanFlags(p);
            s.removeSpan(p);
            s.setSpan(new RichText.PictureSpan(new RichText.Picture(null, p.picture.type, small), p.widthPt, p.heightPt,
                    p.pxPerPoint), a, e, f);
        }
    }

    // ---------------------------------------------------------------- Word files

    /**
     * What Write can't show from a Word file, in words for the person converting it, so a PDF
     * made from it isn't missing things silently. Empty when nothing is lost.
     */
    static ArrayList<String> wordGaps(byte[] docx) {
        ArrayList<String> gaps = new ArrayList<>();
        String document = "";
        boolean headers = false, footnotes = false, endnotes = false, comments = false;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(docx))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (name.equals("word/document.xml")) document = read(zip);
                else if (name.matches("word/(header|footer)\\d*\\.xml")) headers |= hasContent(read(zip));
                else if (name.equals("word/footnotes.xml")) footnotes = hasText(read(zip));
                else if (name.equals("word/endnotes.xml")) endnotes = hasText(read(zip));
                else if (name.equals("word/comments.xml")) comments = hasText(read(zip));
            }
        } catch (IOException e) {
            return gaps;
        }
        if (headers) gaps.add("headers and footers (and page numbers in them)");
        if (footnotes || endnotes) gaps.add(footnotes && endnotes ? "footnotes and endnotes" : footnotes ? "footnotes" : "endnotes");
        if (document.contains("<w:txbxContent")) gaps.add("text boxes");
        if (document.contains("<c:chart")) gaps.add("charts");
        if (document.contains("<m:oMath")) gaps.add("equations");
        if (document.contains("<wps:wsp") || document.contains("<v:shape ") && !document.contains("<v:imagedata")) gaps.add("shapes");
        if (document.contains("<wp:anchor")) gaps.add("pictures placed beside the text (they are shown in line)");
        Matcher cols = Pattern.compile("<w:cols [^>]*w:num=\"([2-9])\"").matcher(document);
        if (cols.find()) gaps.add("columns (the text is shown in one column)");
        if (document.contains("<w:del ") || document.contains("<w:ins ")) gaps.add("tracked changes (shown as accepted)");
        if (comments) gaps.add("comments");
        // Word's built-in table styles colour tables from a style sheet Write doesn't read; plain grids are fine.
        Matcher style = Pattern.compile("<w:tblStyle w:val=\"([^\"]+)\"").matcher(document);
        while (style.find()) {
            String name = style.group(1).replace(" ", "");
            if (!name.equalsIgnoreCase("TableGrid") && !name.equalsIgnoreCase("TableNormal")) {
                gaps.add("table styles (tables keep the colours set in their cells)");
                break;
            }
        }
        int sections = 0;
        for (int i = document.indexOf("<w:sectPr"); i >= 0; i = document.indexOf("<w:sectPr", i + 1)) sections++;
        if (sections > 1) gaps.add("a different page size or margins per section (one is used for the whole document)");
        return gaps;
    }

    /** The list as one sentence: "headers and footers, footnotes and text boxes". */
    static String join(ArrayList<String> items) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) b.append(i == items.size() - 1 ? " and " : ", ");
            b.append(items.get(i));
        }
        return b.toString();
    }

    private static boolean hasText(String xml) {
        return Pattern.compile("<w:t(?: [^>]*)?>[^<]*\\S").matcher(xml).find();
    }

    /** Text, a picture or a page number field. */
    private static boolean hasContent(String xml) {
        return hasText(xml) || xml.contains("<w:drawing") || xml.contains("<w:pict") || xml.contains("PAGE");
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] chunk = new byte[16384];
        for (int n; (n = in.read(chunk)) > 0; ) out.write(chunk, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
