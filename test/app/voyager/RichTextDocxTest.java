package app.voyager;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import android.text.SpannableStringBuilder;
import android.text.Spanned;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/** Writes documents to .docx with RichText, reads them back and checks nothing was lost. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class RichTextDocxTest {

    /** A4 portrait with 1" margins, in twips: width, height, top, right, bottom, left. */
    private static final int[] A4 = {11906, 16838, 1440, 1440, 1440, 1440};

    private static SpannableStringBuilder roundTrip(Spanned doc, int[] page) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        RichText.toDocx(doc, out, page);
        return RichText.fromDocx(new ByteArrayInputStream(out.toByteArray()), page.clone());
    }

    /** Finds text in the document, failing clearly if it is missing. */
    private static int at(CharSequence doc, String text) {
        int i = doc.toString().indexOf(text);
        if (i < 0) throw new AssertionError("missing: " + text);
        return i;
    }

    private static void format(SpannableStringBuilder e, String text, int kind, Integer value) {
        int a = at(e, text);
        if (value == null) RichText.toggle(e, a, a + text.length(), kind);
        else RichText.setValue(e, a, a + text.length(), kind, value);
    }

    @Test
    public void formattedTextSurvivesDocx() throws Exception {
        SpannableStringBuilder e = new SpannableStringBuilder(
                "Quarterly report\n"
                + "Summary\n"
                + "Details\n"
                + "Notes\n"
                + "Plain, bold, italic, underlined, struck, red, marked, large and mono words.\n"
                + "First bullet\n"
                + "Second bullet\n"
                + "Step one\n"
                + "Step two\n"
                + "Open task\n"
                + "Done task\n"
                + "Centred line\n"
                + "Right line\n"
                + "Indented line\n"
                + "Ünïcödé — “quotes” & <angle> brackets\n"
                + "Last line");
        RichText.normalize(e);
        RichText.setStyle(e, at(e, "Quarterly"), at(e, "Quarterly"), RichText.TITLE);
        RichText.setStyle(e, at(e, "Summary"), at(e, "Summary"), RichText.H1);
        RichText.setStyle(e, at(e, "Details"), at(e, "Details"), RichText.H2);
        RichText.setStyle(e, at(e, "Notes"), at(e, "Notes"), RichText.H3);
        format(e, "bold", RichText.BOLD, null);
        format(e, "italic", RichText.ITALIC, null);
        format(e, "underlined", RichText.UNDERLINE, null);
        format(e, "struck", RichText.STRIKE, null);
        format(e, "red", RichText.COLOR, 0xFFCC0000);
        format(e, "marked", RichText.HIGHLIGHT, 0xFFFFFF00);
        format(e, "large", RichText.SIZE, 18);
        format(e, "mono", RichText.FONT, RichText.fontIndex("Courier New"));
        RichText.toggleList(e, at(e, "First bullet"), at(e, "Second bullet"), RichText.BULLET);
        RichText.toggleList(e, at(e, "Step one"), at(e, "Step two"), RichText.NUMBER);
        RichText.toggleList(e, at(e, "Open task"), at(e, "Done task"), RichText.CHECK);
        RichText.toggleChecked(e, at(e, "Done task"));
        RichText.setAlign(e, at(e, "Centred"), at(e, "Centred"), RichText.CENTER);
        RichText.setAlign(e, at(e, "Right line"), at(e, "Right line"), RichText.RIGHT);
        RichText.changeIndent(e, at(e, "Indented"), at(e, "Indented"), 1);
        RichText.normalize(e);

        SpannableStringBuilder back = roundTrip(e, A4);
        assertEquals(e.toString(), back.toString());
        assertEquals(RichText.signature(e), RichText.signature(back));
        // Writing what was read gives the same document again.
        assertEquals(RichText.signature(back), RichText.signature(roundTrip(back, A4)));
    }

    @Test
    public void tableAndPageBreakSurviveDocx() throws Exception {
        SpannableStringBuilder e = new SpannableStringBuilder("Before\nAfter");
        RichText.normalize(e);
        int caret = RichText.insertBlock(e, at(e, "After"), new RichText.PageBreakSpan());
        String[][] cells = {{"Name", "Count"}, {"Apples", "3"}, {"Pears", ""}};
        RichText.insertBlock(e, caret, new RichText.TableSpan(cells, new float[] {0.7f, 0.3f}, 900, RichText.pxPerPt));

        SpannableStringBuilder back = roundTrip(e, A4);
        assertEquals(e.toString(), back.toString());
        assertEquals(1, back.getSpans(0, back.length(), RichText.PageBreakSpan.class).length);
        RichText.TableSpan[] tables = back.getSpans(0, back.length(), RichText.TableSpan.class);
        assertEquals(1, tables.length);
        assertArrayEquals(cells, tables[0].cells);
        assertEquals(0.7f, tables[0].cols[0], 0.01f);
        assertEquals(0.3f, tables[0].cols[1], 0.01f);
    }

    @Test
    public void pictureBytesAndSizeSurviveDocx() throws Exception {
        // Any bytes will do: the writer stores them as they are and does not decode them.
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 1, 2, 3, 4, 5};
        SpannableStringBuilder e = new SpannableStringBuilder("Caption");
        RichText.normalize(e);
        RichText.insertBlock(e, 0, new RichText.PictureSpan(new RichText.Picture(png, "png", null), 144f, 72f, RichText.pxPerPt));

        SpannableStringBuilder back = roundTrip(e, A4);
        assertEquals(e.toString(), back.toString());
        RichText.PictureSpan[] pictures = back.getSpans(0, back.length(), RichText.PictureSpan.class);
        assertEquals(1, pictures.length);
        assertArrayEquals(png, pictures[0].picture.data);
        assertEquals("png", pictures[0].picture.type);
        assertEquals(144f, pictures[0].widthPt, 0.5f);
        assertEquals(72f, pictures[0].heightPt, 0.5f);
    }

    @Test
    public void markdownFormatsStayOnTheirWords() {
        String md = "# Heading\n\nSome **bold**, *italic* and ~~struck~~ words.\n\n- one\n- two\n\nEnd";
        SpannableStringBuilder doc = RichText.fromMarkdown(md, true);
        int bold = at(doc, "bold");
        assertEquals(Integer.valueOf(1), RichText.valueAt(doc, bold, bold + 4, RichText.BOLD));
        // Typing straight after the bold word continues in bold, as in the editor.
        assertEquals(Integer.valueOf(1), RichText.valueAt(doc, bold + 4, bold + 4, RichText.BOLD));
        // The formats end with their words instead of running on to the end of the text.
        int end = at(doc, "End");
        assertEquals(null, RichText.spanAt(doc, end, RichText.BOLD));
        assertEquals(null, RichText.spanAt(doc, end, RichText.ITALIC));
        assertEquals(null, RichText.spanAt(doc, end, RichText.STRIKE));
        assertEquals(md, RichText.toMarkdown(doc, true));
    }

    @Test
    public void pageSetupSurvivesDocx() throws Exception {
        int[] landscapeLegal = {20160, 12240, 720, 720, 720, 720};
        SpannableStringBuilder e = new SpannableStringBuilder("Wide page");
        RichText.normalize(e);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        RichText.toDocx(e, out, landscapeLegal);
        int[] read = new int[6];
        RichText.fromDocx(new ByteArrayInputStream(out.toByteArray()), read);
        assertArrayEquals(landscapeLegal, read);
    }
}
