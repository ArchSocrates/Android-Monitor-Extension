package app.voyager;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.net.Uri;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.widget.EditText;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Opens a Word file made by another program (test/fixtures/report.docx, from make_docx.py) in
 * Write and lays it out for PDF export. Checks every line is on the same page, at the same
 * height, as in the editor; that margins stay blank; and that Write names what it can't show
 * from a Word file. Saves each PDF page as a picture to build/screenshots/ to look at.
 *
 * Android's PdfDocument, which writes the file, doesn't work in Robolectric, so the PDF file
 * itself is only made on a device.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WritePdfTest {

    private static WriteActivity open(File docx) throws Exception {
        Intent i = new Intent(RuntimeEnvironment.getApplication(), WriteActivity.class).setData(Uri.fromFile(docx));
        WriteActivity a = Robolectric.buildActivity(WriteActivity.class, i).setup().get();
        MakePdfTest.waitFor(() -> a.editor().getText().toString().contains("Voyager field report")
                && a.editor().getLayout() != null);
        HomeLayoutTest.shot(a, "write-report");
        return a;
    }

    private static DocPdf layOut(WriteActivity a) {
        return new DocPdf(a.editor().getText(), RichText.pxPerPt, a.pageSetup(), Fonts.get(a).variant(0, false, false));
    }

    private void pagesMatchTheEditor(String name) throws Exception {
        WriteActivity a = open(new File("test/fixtures/report.docx"));
        EditText editor = a.editor();
        DocPdf pdf = layOut(a);

        Layout l = editor.getLayout();
        RichText.PageSpan g = PaperView.pageSpan(editor.getText());
        int[] starts = new int[l.getLineCount()];
        for (int i = 0; i < starts.length; i++) starts[i] = l.getLineStart(i);
        assertArrayEquals("the same line breaks as the editor", starts, pdf.lineStarts());
        int lastPage = 0;
        for (int i = 0; i < starts.length; i++) {
            int top = g.drawTop(l.getLineTop(i), l.getLineBottom(i)), page = top / g.stride;
            float y = (top - page * g.stride) / RichText.pxPerPt;
            assertEquals("page of line " + i, page, pdf.pageAt(starts[i]));
            assertEquals("height of line " + i, y, pdf.topAt(starts[i]), 0.01f);
            lastPage = page;
        }
        assertEquals("as many pages as the editor", lastPage + 1, pdf.pages());
        // Lines of a long paragraph stay evenly spaced (Android passed each line the last one's
        // spacing, which used to add up).
        int p1 = editor.getText().toString().indexOf("Paragraph 1."), first = l.getLineForOffset(p1);
        int height = l.getLineBottom(first) - l.getLineTop(first);
        for (int i = first + 1; i < first + 3; i++) assertEquals("spacing of line " + i, height, l.getLineBottom(i) - l.getLineTop(i));
        assertTrue("several pages: " + pdf.pages(), pdf.pages() >= 3);
        assertEquals("Letter", 612, pdf.widthPt);
        assertEquals("Letter", 792, pdf.heightPt);

        String text = editor.getText().toString();
        int before = text.indexOf("Before the break"), after = text.indexOf("After the break");
        assertEquals("a page break starts a new page", pdf.pageAt(before) + 1, pdf.pageAt(after));
        assertEquals("at the top", 0f, pdf.topAt(after), 0.01f);

        // Each page: some text, nothing in the 1" margins, and the picture somewhere.
        boolean picture = false;
        for (int k = 0; k < pdf.pages(); k++) {
            int s = 2, w = pdf.widthPt * s, h = pdf.heightPt * s;
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.drawColor(Color.WHITE);
            c.scale(s, s);
            pdf.drawPage(c, k);
            save(b, name + "-page" + (k + 1));
            int ink = 0, inMargin = 0, margin = (72 - 2) * s;
            for (int y = 0; y < h; y += 2) for (int x = 0; x < w; x += 2) {
                int p = b.getPixel(x, y);
                if (p == Color.WHITE) continue;
                ink++;
                if (y < margin || y >= h - margin || x < margin / 2 || x >= w - margin / 2) inMargin++;
                if (Math.abs(Color.red(p) - 227) < 6 && Math.abs(Color.green(p) - 168) < 6 && Math.abs(Color.blue(p) - 87) < 6) picture = true;
            }
            assertTrue("text on page " + (k + 1), ink > 200);
            assertEquals("margins of page " + (k + 1) + " stay blank", 0, inMargin);
        }
        assertTrue("the picture is drawn", picture);
        assertEquals(java.util.Collections.singletonList("headers and footers (and page numbers in them)"), a.wordGaps());
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    public void pagesMatchTheEditorOnAPhone() throws Exception { pagesMatchTheEditor("write-pdf-phone"); }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-hdpi")
    public void pagesMatchTheEditorOnATablet() throws Exception { pagesMatchTheEditor("write-pdf-tablet"); }

    @Test
    public void wordGapsNameWhatWriteCantShow() throws Exception {
        String body = "<w:document><w:body>"
                + "<w:p><w:r><w:t>Hello</w:t></w:r></w:p>"
                + "<w:p><w:r><w:drawing><wp:anchor><w:txbxContent><w:p><w:r><w:t>Box</w:t></w:r></w:p></w:txbxContent></wp:anchor></w:drawing></w:r></w:p>"
                + "<w:p><m:oMath><m:r><m:t>x</m:t></m:r></m:oMath></w:p>"
                + "<w:p><w:del w:id=\"1\"><w:r><w:delText>gone</w:delText></w:r></w:del></w:p>"
                + "<w:p><w:pPr><w:sectPr><w:cols w:num=\"2\"/></w:sectPr></w:pPr></w:p>"
                + "<w:sectPr><w:pgSz w:w=\"12240\" w:h=\"15840\"/></w:sectPr></w:body></w:document>";
        byte[] docx = zip("word/document.xml", body,
                "word/footnotes.xml", "<w:footnotes><w:footnote w:id=\"0\"><w:p><w:r><w:separator/></w:r></w:p></w:footnote>"
                        + "<w:footnote w:id=\"1\"><w:p><w:r><w:t>A source.</w:t></w:r></w:p></w:footnote></w:footnotes>",
                "word/comments.xml", "<w:comments><w:comment><w:p><w:r><w:t>Check this</w:t></w:r></w:p></w:comment></w:comments>",
                "word/header1.xml", "<w:hdr><w:p/></w:hdr>");
        ArrayList<String> gaps = DocPdf.wordGaps(docx);
        assertEquals(Arrays.asList("footnotes", "text boxes", "equations", "pictures placed beside the text (they are shown in line)",
                "columns (the text is shown in one column)", "tracked changes (shown as accepted)", "comments",
                "a different page size or margins per section (one is used for the whole document)"), gaps);
        assertEquals("headers and footers, footnotes and text boxes",
                DocPdf.join(new ArrayList<>(Arrays.asList("headers and footers", "footnotes", "text boxes"))));
    }

    /** Word files Write saves itself lose nothing. */
    @Test
    public void ownWordFilesHaveNoGaps() throws Exception {
        SpannableStringBuilder e = new SpannableStringBuilder("Title\nSome marked words\nA list item\n");
        RichText.normalize(e);
        RichText.setStyle(e, 0, 0, RichText.TITLE);
        RichText.setValue(e, 11, 17, RichText.HIGHLIGHT, 0xFFFFFF00);
        RichText.toggleList(e, 24, 24, RichText.BULLET);
        e.append("\n");
        e.setSpan(new RichText.TableSpan(new String[][] {{"a", "b"}, {"c", "d"}}, new float[] {0.5f, 0.5f}, 400, 2f),
                e.length() - 1, e.length(), 0);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        RichText.toDocx(e, out, RichText.LETTER.clone());
        assertEquals(new ArrayList<String>(), DocPdf.wordGaps(out.toByteArray()));
    }

    private static byte[] zip(String... nameAndText) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (int i = 0; i < nameAndText.length; i += 2) {
                z.putNextEntry(new ZipEntry(nameAndText[i]));
                z.write(nameAndText[i + 1].getBytes(StandardCharsets.UTF_8));
            }
        }
        return out.toByteArray();
    }

    private static void save(Bitmap b, String name) throws Exception {
        File dir = new File("build/screenshots");
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
