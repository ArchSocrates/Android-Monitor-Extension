package app.voyager;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Word-like tables in Write: the table model (merging, rows and columns), saving and reading
 * the formatting in .docx, and editing a table on the page through the table toolbar.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class TableTest {

    private static Table grid(int rows, int cols) {
        String[][] t = new String[rows][cols];
        for (int r = 0; r < rows; r++) for (int c = 0; c < cols; c++) t[r][c] = (char) ('a' + c) + "" + (r + 1);
        return new Table(t, RichText.equalColumns(cols));
    }

    // ---------------------------------------------------------------- the model

    @Test
    public void mergeKeepsTheTextAndSplitUndoesIt() {
        Table t = grid(3, 3).merge(new int[] {0, 0, 1, 1});
        assertEquals(1, t.merges.size());
        assertArrayEquals(new int[] {0, 0, 1, 1}, t.merges.get(0));
        assertEquals("a1\nb1\na2\nb2", t.at(0, 0));
        assertEquals("", t.at(1, 1));
        assertTrue(t.anchor(0, 0));
        assertTrue(!t.anchor(1, 0));
        assertArrayEquals(new int[] {0, 0, 1, 1}, t.extent(1, 1));
        // A selection that cuts a merged area grows to hold all of it.
        assertArrayEquals(new int[] {0, 0, 2, 1}, t.whole(1, 1, 2, 1));
        Table back = t.split(new int[] {1, 1, 1, 1});
        assertEquals(0, back.merges.size());
    }

    @Test
    public void rowsAndColumnsKeepMergedAreasWhole() {
        Table t = grid(3, 3).merge(new int[] {0, 0, 1, 1});
        // A row added inside the area widens it; one added above moves it down.
        assertArrayEquals(new int[] {0, 0, 2, 1}, t.insertRow(1).merges.get(0));
        assertArrayEquals(new int[] {1, 0, 2, 1}, t.insertRow(0).merges.get(0));
        assertArrayEquals(new int[] {0, 0, 1, 2}, t.insertColumn(1).merges.get(0));
        Table wider = t.insertColumn(3);
        assertEquals(4, wider.columns());
        float sum = 0;
        for (float c : wider.cols) sum += c;
        assertEquals(1f, sum, 0.001f);

        // Deleting the area's first row keeps its text in the row that is now first.
        Table less = t.deleteRows(0, 0);
        assertEquals(2, less.rows());
        assertEquals(0, less.merges.size() == 0 ? 0 : less.merges.get(0)[0]);
        assertEquals("a1\nb1\na2\nb2", less.at(0, 0));
        Table narrow = t.deleteColumns(1, 1);
        assertEquals(2, narrow.columns());
        assertEquals(0.5f, narrow.cols[0], 0.001f);
        assertTrue(narrow.merges.isEmpty() || narrow.merges.get(0)[3] == 0);
        assertNull("deleting every row leaves no table", t.deleteRows(0, 2));
    }

    @Test
    public void stylesShadeTheHeaderAndBands() {
        Table t = grid(4, 2).withStyle(Table.STYLES[1]);
        assertTrue(t.header);
        assertEquals(0xFFC08A2E, t.border);
        assertEquals(0xFFF3D39A, t.fill[0][0]);
        assertEquals(0, t.fill[1][0]);
        assertEquals(0xFFFBF0DC, t.fill[2][1]);
    }

    // ---------------------------------------------------------------- Word files

    private static Table formatted() {
        Table t = grid(4, 3).merge(new int[] {1, 0, 2, 0}).merge(new int[] {3, 0, 3, 2});
        t = t.withFill(new int[] {0, 0, 0, 2}, 0xFFF3D39A).withFill(new int[] {1, 1, 1, 1}, 0xFFC4DAF5);
        for (int p = 0; p < 3; p++) t = t.withAlign(new int[] {0, p, 0, p}, p == 0 ? 0 : p == 1 ? 4 : 8);
        t = t.withAlign(new int[] {1, 0, 2, 0}, 3).withAlign(new int[] {3, 0, 3, 2}, 7);
        return t.withBorder(0xFF4D6573).withHeader(true).withColumns(new float[] {0.5f, 0.3f, 0.2f});
    }

    private static byte[] docx(Table t) throws Exception {
        SpannableStringBuilder e = new SpannableStringBuilder("Before\nAfter");
        RichText.normalize(e);
        RichText.insertBlock(e, 7, new RichText.TableSpan(t, 900, RichText.pxPerPt));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        RichText.toDocx(e, out, RichText.LETTER.clone());
        return out.toByteArray();
    }

    @Test
    public void mergesColoursAndPositionsSurviveDocx() throws Exception {
        Table t = formatted();
        byte[] file = docx(t);
        new File("build").mkdirs();
        try (FileOutputStream f = new FileOutputStream("build/table-test.docx")) {
            f.write(file);
        }
        String xml = entry(file, "word/document.xml");
        assertTrue(xml.contains("<w:gridSpan w:val=\"3\"/>"));
        assertTrue(xml.contains("<w:vMerge w:val=\"restart\"/>"));
        assertTrue(xml.contains("<w:vMerge/>"));
        assertTrue(xml.contains("w:fill=\"F3D39A\""));
        assertTrue(xml.contains("<w:vAlign w:val=\"bottom\"/>"));
        assertTrue(xml.contains("<w:jc w:val=\"right\"/>"));
        assertTrue(xml.contains("<w:tblHeader/>"));
        assertTrue(xml.contains("w:color=\"4D6573\""));

        SpannableStringBuilder back = RichText.fromDocx(new ByteArrayInputStream(file));
        RichText.TableSpan[] tables = back.getSpans(0, back.length(), RichText.TableSpan.class);
        assertEquals(1, tables.length);
        Table b = tables[0].table;
        assertEquals(t.key(), b.key());
        // Write's own Word files don't report merged or shaded cells as something it can't show.
        assertEquals(new ArrayList<String>(), DocPdf.wordGaps(file));
    }

    /** Bold, italic, underline, strikethrough, colour, highlight, size and font inside a cell. */
    private static Table richTable() {
        SpannableStringBuilder cell = new SpannableStringBuilder("Big red bold\nsmall plain");
        RichText.place(cell, RichText.inlineSpan(RichText.BOLD, 1), 8, 12, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        RichText.place(cell, RichText.inlineSpan(RichText.COLOR, 0xFFC0392B), 4, 7, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        RichText.place(cell, RichText.inlineSpan(RichText.SIZE, 18), 0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        RichText.place(cell, RichText.inlineSpan(RichText.ITALIC, 1), 13, 18, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        RichText.place(cell, RichText.inlineSpan(RichText.UNDERLINE, 1), 19, 24, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        SpannableStringBuilder other = new SpannableStringBuilder("struck marked serif");
        RichText.place(other, RichText.inlineSpan(RichText.STRIKE, 1), 0, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        RichText.place(other, RichText.inlineSpan(RichText.HIGHLIGHT, 0xFFFFF59D), 7, 13, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        RichText.place(other, RichText.inlineSpan(RichText.FONT, 2), 14, 19, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return grid(2, 2).withText(0, 0, cell).withText(1, 1, other).withHeader(true);
    }

    @Test
    public void formattedCellTextSurvivesDocx() throws Exception {
        Table t = richTable();
        byte[] file = docx(t);
        try (FileOutputStream f = new FileOutputStream("build/table-rich.docx")) {
            f.write(file);
        }
        String xml = entry(file, "word/document.xml");
        assertTrue(xml.contains("<w:sz w:val=\"36\"/>"));
        assertTrue(xml.contains("<w:color w:val=\"C0392B\"/>"));
        assertTrue(xml.contains("<w:strike/>"));
        SpannableStringBuilder back = RichText.fromDocx(new ByteArrayInputStream(file));
        Table b = back.getSpans(0, back.length(), RichText.TableSpan.class)[0].table;
        assertEquals(t.key(), b.key());
        Spanned cell = (Spanned) b.rich(0, 0);
        assertNotNull("bold word", RichText.spanAt(cell, 9, RichText.BOLD));
        assertEquals(Integer.valueOf(18), RichText.valueAt(cell, 1, 2, RichText.SIZE));
        assertEquals(Integer.valueOf(2), RichText.valueAt((Spanned) b.rich(1, 1), 15, 16, RichText.FONT));
    }

    /** A table longer than a page carries on at the top of the next page, a whole row at a time. */
    @Test
    public void longTablesSplitBetweenRows() throws Exception {
        String[][] cells = new String[60][3];
        for (int r = 0; r < 60; r++) for (int c = 0; c < 3; c++) cells[r][c] = "Row " + (r + 1) + (c == 2 && r % 7 == 3 ? "\nwith a second line" : "");
        Table t = new Table(cells, RichText.equalColumns(3)).merge(new int[] {20, 0, 40, 0}).withStyle(Table.STYLES[3]);
        SpannableStringBuilder e = new SpannableStringBuilder("Before the table\nAfter the table");
        RichText.normalize(e);
        RichText.insertBlock(e, 17, new RichText.TableSpan(t, Math.round(6.5f * 72 * RichText.pxPerPt), RichText.pxPerPt));
        int[] letter = RichText.LETTER.clone();
        DocPdf pdf = new DocPdf(e, RichText.pxPerPt, letter, android.graphics.Typeface.DEFAULT);
        assertTrue("the table runs over more than one page", pdf.pages() >= 2);
        assertEquals("the table starts on the first page", 0, pdf.pageAt(17));
        int after = e.toString().indexOf("After");
        assertTrue("text after the table follows it on a later page", pdf.pageAt(after) >= 1);
        // Each page's writing area stays inside its margins: nothing is drawn in the bottom margin.
        for (int k = 0; k < pdf.pages(); k++) {
            Bitmap page = Bitmap.createBitmap(612, 792, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(page);
            c.drawColor(0xFFFFFFFF);
            pdf.drawPage(c, k);
            Bitmap big = Bitmap.createBitmap(1224, 1584, Bitmap.Config.ARGB_8888);
            Canvas bc = new Canvas(big);
            bc.drawColor(0xFFFFFFFF);
            bc.scale(2, 2);
            pdf.drawPage(bc, k);
            new File("build/screenshots").mkdirs();
            try (FileOutputStream out = new FileOutputStream("build/screenshots/write-table-split-page" + (k + 1) + ".png")) {
                big.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            for (int y = 792 - 70; y < 792; y++) for (int x = 0; x < 612; x += 3) assertEquals("blank bottom margin on page " + (k + 1), 0xFFFFFFFF, page.getPixel(x, y));
        }
    }

    private static String entry(byte[] zip, String name) throws Exception {
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                if (!e.getName().equals(name)) continue;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; (n = z.read(buf)) > 0; ) out.write(buf, 0, n);
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- editing on the page

    private static TextView find(View v, String text) {
        if (v instanceof TextView && text.contentEquals(((TextView) v).getText()) && v.isShown()) return (TextView) v;
        if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                TextView t = find(((ViewGroup) v).getChildAt(i), text);
                if (t != null) return t;
            }
        }
        return null;
    }

    private static RichText.TableSpan only(WriteActivity a) {
        Editable e = a.editor().getText();
        RichText.TableSpan[] t = e.getSpans(0, e.length(), RichText.TableSpan.class);
        assertEquals(1, t.length);
        return t[0];
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-hdpi")
    public void tablesAreEditedOnThePage() throws Exception {
        WriteActivity a = Robolectric.buildActivity(WriteActivity.class).setup().get();
        shadowOf(Looper.getMainLooper()).idle();
        a.editor().setText("Shopping\n");
        a.editor().setSelection(a.editor().length());
        a.insertTable(3, 3);
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500));
        TableEditor ed = a.tableEditor();
        assertNotNull(ed);
        assertNotNull("the table toolbar is showing", find(a.getWindow().getDecorView(), "Merge cells"));

        // Typing in a cell writes into the table on the page.
        ed.cell.setText("Item");
        ed.select(0, 1);
        ed.cell.setText("Count");
        ed.select(1, 0);
        ed.cell.setText("Apples");
        assertEquals("Item", only(a).table.at(0, 0));
        assertEquals("Count", only(a).table.at(0, 1));
        assertEquals("Apples", only(a).table.at(1, 0));

        // Formatting text in the cell being typed in, then in a whole selected row.
        ed.cell.setSelection(0, 3);
        HomeLayoutTest.tap(findByDescription(a.getWindow().getDecorView(), "Bold"));
        assertNotNull("bold in the cell", RichText.spanAt((Spanned) only(a).table.rich(1, 0), 1, RichText.BOLD));
        HomeLayoutTest.shot(a, "write-table-text");
        ed.selectRange(0, 0, 0, 2);
        HomeLayoutTest.tap(findByDescription(a.getWindow().getDecorView(), "Italic"));
        assertNotNull(RichText.spanAt((Spanned) only(a).table.rich(0, 0), 0, RichText.ITALIC));
        assertNotNull(RichText.spanAt((Spanned) only(a).table.rich(0, 1), 0, RichText.ITALIC));
        ed.select(0, 1);

        // Drag across two cells and merge them.
        ed.selectRange(2, 0, 2, 1);
        HomeLayoutTest.tap(find(a.getWindow().getDecorView(), "Merge cells"));
        assertEquals(1, only(a).table.merges.size());
        assertArrayEquals(new int[] {2, 0, 2, 1}, only(a).table.merges.get(0));
        assertNotNull("the merged cell can be split again", find(a.getWindow().getDecorView(), "Split cells"));

        HomeLayoutTest.tap(find(a.getWindow().getDecorView(), "Row below"));
        assertEquals(4, only(a).table.rows());
        HomeLayoutTest.tap(find(a.getWindow().getDecorView(), "Column right"));
        assertEquals(4, only(a).table.columns());
        HomeLayoutTest.tap(find(a.getWindow().getDecorView(), "Delete column"));
        assertEquals(3, only(a).table.columns());

        // Header row, a style, then the middle of the merged cell.
        ed.select(0, 0);
        HomeLayoutTest.tap(find(a.getWindow().getDecorView(), "Header row"));
        assertTrue(only(a).table.header);
        HomeLayoutTest.tap(find(a.getWindow().getDecorView(), "Align"));
        HomeLayoutTest.shot(a, "write-table-align");
        View centre = findByDescription(a.getWindow().getDecorView(), "Centre");
        assertNotNull(centre);
        HomeLayoutTest.tap(centre);
        assertEquals(Table.MIDDLE_CENTER, only(a).table.align[0][0]);
        HomeLayoutTest.tap(find(a.getWindow().getDecorView(), "Cell colour"));
        HomeLayoutTest.tap((View) find(a.getWindow().getDecorView(), "Teal").getParent());
        assertEquals(0xFFBFE6E0, only(a).table.fill[0][0]);
        HomeLayoutTest.shot(a, "write-table-editing");

        // Done gives the toolbar back.
        HomeLayoutTest.tap(find(a.getWindow().getDecorView(), "Done"));
        assertNull(a.tableEditor());
        assertNull(find(a.getWindow().getDecorView(), "Merge cells"));

        // The PDF draws what the page shows.
        DocPdf pdf = new DocPdf(a.editor().getText(), RichText.pxPerPt, a.pageSetup(), Fonts.get(a).variant(0, false, false));
        float[] size = {a.pageSetup()[0] / 20f, a.pageSetup()[1] / 20f};
        Bitmap page = Bitmap.createBitmap(Math.round(size[0] * 2), Math.round(size[1] * 2), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(page);
        c.drawColor(0xFFFFFFFF);
        c.scale(2, 2);
        pdf.drawPage(c, 0);
        int teal = 0;
        for (int y = 0; y < page.getHeight(); y += 2) for (int x = 0; x < page.getWidth(); x += 2) if (page.getPixel(x, y) == 0xFFBFE6E0) teal++;
        assertTrue("the shaded cell is in the PDF", teal > 20);
        new File("build/screenshots").mkdirs();
        try (FileOutputStream out = new FileOutputStream("build/screenshots/write-table-pdf.png")) {
            page.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-hdpi")
    public void longTablesSplitInTheEditor() throws Exception {
        WriteActivity a = Robolectric.buildActivity(WriteActivity.class).setup().get();
        shadowOf(Looper.getMainLooper()).idle();
        a.editor().setText("Inventory\n");
        a.editor().setSelection(a.editor().length());
        a.insertTable(3, 3);
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500));
        String[][] cells = new String[45][3];
        for (int r = 0; r < 45; r++) for (int c = 0; c < 3; c++) cells[r][c] = r == 0 ? new String[] {"Item", "Shelf", "Count"}[c] : "Item " + r;
        RichText.TableSpan old = only(a);
        RichText.TableSpan big = old.with(new Table(cells, RichText.equalColumns(3)).withStyle(Table.STYLES[1]));
        RichText.replace(a.editor().getText(), old, big);
        a.closeTable();
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
        android.text.Layout l = a.editor().getLayout();
        int line = l.getLineForOffset(a.editor().getText().getSpanStart(only(a)));
        RichText.PageSpan g = PaperView.pageSpan(a.editor().getText());
        assertTrue("the table line reaches onto the next page", l.getLineBottom(line) > g.stride);
        assertTrue("the editor's pages agree with the split", g.placed(l, line, false));
        // The same pages as the PDF.
        DocPdf pdf = new DocPdf(a.editor().getText(), RichText.pxPerPt, a.pageSetup(), Fonts.get(a).variant(0, false, false));
        assertArrayEquals(lineStarts(l), pdf.lineStarts());
        View scroll = (View) a.editor().getParent().getParent().getParent();
        scroll.scrollTo(0, g.stride - Ui.dp(320));
        HomeLayoutTest.shot(a, "write-table-split-editor");
    }

    private static int[] lineStarts(android.text.Layout l) {
        int[] starts = new int[l.getLineCount()];
        for (int i = 0; i < starts.length; i++) starts[i] = l.getLineStart(i);
        return starts;
    }

    private static View findByDescription(View v, String d) {
        if (d.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription()) && v.isShown()) return v;
        if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                View t = findByDescription(((ViewGroup) v).getChildAt(i), d);
                if (t != null) return t;
            }
        }
        return null;
    }
}
