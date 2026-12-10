package app.voyager;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.SpannableStringBuilder;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Word's table tools (v2.5): split cells, draw lines, borders, sort, formulas, delete cells,
 * row heights, table width and alignment, text direction, and all of it kept in .docx.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class TableWordTest {

    private static Table grid(int rows, int cols) {
        String[][] t = new String[rows][cols];
        for (int r = 0; r < rows; r++) for (int c = 0; c < cols; c++) t[r][c] = (char) ('a' + c) + "" + (r + 1);
        return new Table(t, RichText.equalColumns(cols));
    }

    private static Table numbers(String[][] cells) { return new Table(cells, RichText.equalColumns(cells[0].length)); }

    // ---------------------------------------------------------------- layout

    @Test
    public void splitCellMakesColumnsAndRowsInsideOneCell() {
        Table t = grid(2, 2).splitCell(0, 0, 3, 2);
        assertEquals("two columns more", 4, t.columns());
        assertEquals("one row more", 3, t.rows());
        assertEquals("the text stays in the first part", "a1", t.at(0, 0));
        // The cell beside it still covers both its old rows and is as wide as before.
        assertArrayEquals(new int[] {0, 3, 1, 3}, t.extent(0, 3));
        // The row below spans the three new columns under the split cell.
        assertArrayEquals(new int[] {2, 0, 2, 2}, t.extent(2, 0));
        float left = t.cols[0] + t.cols[1] + t.cols[2];
        assertEquals(0.5f, left, 0.001f);
    }

    @Test
    public void drawnLinesDivideCells() {
        Table t = grid(2, 2).splitColumnAt(0, 0, 0.25f);
        assertEquals(3, t.columns());
        assertEquals(0.25f, t.cols[0], 0.001f);
        // Only the cell the line went through is divided; the one below spans both halves.
        assertArrayEquals(new int[] {1, 0, 1, 1}, t.extent(1, 0));
        Table u = grid(2, 2).splitRowAt(1, 1);
        assertEquals(3, u.rows());
        assertArrayEquals(new int[] {1, 0, 2, 0}, u.extent(1, 0));
        assertArrayEquals(new int[] {2, 1, 2, 1}, u.extent(2, 1));
    }

    @Test
    public void bordersFollowTheChoice() {
        int red = Table.edge(12, 0xFFB5573D);
        int[] all = {0, 0, 2, 2};
        Table t = grid(3, 3).withBorders(all, Table.NONE, 0).withBorders(all, Table.OUTSIDE, red);
        assertEquals(red, t.edges[0][1][Table.TOP]);
        assertEquals(red, t.edges[2][2][Table.RIGHT]);
        assertEquals("no line inside", 0, t.edges[1][1][Table.TOP]);
        t = t.withBorders(all, Table.INSIDE_H, Table.PLAIN_EDGE);
        assertEquals(Table.PLAIN_EDGE, t.edges[1][1][Table.TOP]);
        assertEquals("the cell above sees the same line", Table.PLAIN_EDGE, t.edges[0][1][Table.BOTTOM]);
        assertEquals(0, t.edges[1][1][Table.LEFT]);
    }

    @Test
    public void deleteCellsShiftsTheRestIn() {
        Table t = grid(2, 3).deleteCells(new int[] {0, 0, 0, 0}, true);
        assertEquals("b1", t.at(0, 0));
        assertEquals("c1", t.at(0, 1));
        assertEquals("", t.at(0, 2));
        assertEquals("a2", t.at(1, 0));
        Table u = grid(3, 2).deleteCells(new int[] {0, 1, 0, 1}, false);
        assertEquals("b2", u.at(0, 1));
        assertEquals("", u.at(2, 1));
    }

    @Test
    public void rowHeightsAndWidthChangeTheDrawing() {
        Paint p = new Paint();
        p.setTextSize(11 * RichText.pxPerPt);
        Table t = grid(3, 2);
        RichText.TableSpan plain = new RichText.TableSpan(t, 800, RichText.pxPerPt);
        int before = plain.height(p);
        RichText.TableSpan tall = new RichText.TableSpan(t.withRowHeight(1, 1, Table.EXACTLY, 60), 800, RichText.pxPerPt);
        float[] rows = tall.rowHeightsPt(p);
        assertEquals(60, rows[1], 0.6f);
        assertTrue(tall.height(p) > before);
        RichText.TableSpan narrow = new RichText.TableSpan(t.withLayout(50, 1), 800, RichText.pxPerPt);
        narrow.height(p);
        assertEquals(400, narrow.tableWidth());
        assertEquals("centred", 200, narrow.colX(0));
        RichText.TableSpan fit = new RichText.TableSpan(numbers(new String[][] {{"a", "a much longer bit of text"}}).withAutofit(Table.CONTENTS), 800, RichText.pxPerPt);
        float[] w = fit.drawnColumns(p);
        assertTrue("AutoFit gives the long text the wider column", w[1] > w[0] * 2);
        assertTrue(fit.tableWidth() < 800);
    }

    // ---------------------------------------------------------------- data

    @Test
    public void sortOrdersRowsBelowTheHeader() {
        Table t = numbers(new String[][] {{"Name", "Count"}, {"Pears", "12"}, {"Apples", "3"}, {"Figs", "100"}}).withHeaderRows(1);
        Table byCount = t.sort(1, true, true);
        assertEquals("Name", byCount.at(0, 0));
        assertEquals("Apples", byCount.at(1, 0));
        assertEquals("Figs", byCount.at(3, 0));
        Table byName = t.sort(0, false, true);
        assertEquals("Pears", byName.at(1, 0));
        assertEquals("Apples", byName.at(3, 0));
        assertNull("rows merged downwards can't be sorted", t.merge(new int[] {1, 0, 2, 0}).sort(1, true, true));
    }

    @Test
    public void formulasWorkLikeWord() {
        Table t = numbers(new String[][] {{"Item", "Price"}, {"Tea", "$2.50"}, {"Cake", "4"}, {"Total", ""}});
        t = t.withFormula(3, 1, "=SUM(ABOVE)", "$#,##0.00;($#,##0.00)");
        assertEquals("$6.50", t.at(3, 1));
        // Results follow the cells they use.
        t = t.withText(2, 1, "10");
        assertEquals("$12.50", t.at(3, 1));
        Table m = numbers(new String[][] {{"2", "3", ""}});
        assertEquals("6", m.withFormula(0, 2, "=A1*B1", null).at(0, 2));
        assertEquals("8", m.withFormula(0, 2, "=A1^B1", null).at(0, 2));
        assertEquals("2.5", m.withFormula(0, 2, "=AVERAGE(LEFT)", null).at(0, 2));
        assertEquals("3", m.withFormula(0, 2, "=MAX(A1:B1)", null).at(0, 2));
        assertEquals("0.67", m.withFormula(0, 2, "=A1/B1", null).at(0, 2));
        assertEquals("66.67%", m.withFormula(0, 2, "=A1/B1", "0.00%").at(0, 2));
        assertEquals("!Zero Divide", m.withFormula(0, 2, "=A1/0", null).at(0, 2));
        assertEquals("!Syntax Error", m.withFormula(0, 2, "=SUM(A1", null).at(0, 2));
        // Typing over the result replaces the formula.
        Table typed = m.withFormula(0, 2, "=A1+B1", null).withText(0, 2, "five");
        assertNull(typed.formula[0][2]);
        assertEquals("=SUM(LEFT)", TableFormula.suggest(m, 0, 2));
    }

    // ---------------------------------------------------------------- Word files

    /** Every v2.5 property at once. */
    private static Table everything() {
        Table t = numbers(new String[][] {
                {"Month", "Sales", "Notes"}, {"Units", "", ""}, {"Jan", "120", "cold"}, {"Feb", "80", "a long note that should not wrap"},
                {"Total", "", ""}});
        t = t.withHeaderRows(2).withStyleOptions(true, true, true, false, false, false);
        t = t.withFormula(4, 1, "=SUM(B3:B4)", "#,##0.00");
        t = t.withRowHeight(0, 0, Table.EXACTLY, 30).withRowHeight(2, 3, Table.AT_LEAST, 24);
        t = t.withLayout(80, 1).withMargins(8, 3);
        t = t.withDirection(new int[] {1, 0, 1, 0}, Table.UP).withDirection(new int[] {1, 2, 1, 2}, Table.DOWN);
        t = t.withWrap(new int[] {3, 2, 3, 2}, false);
        t = t.withBorders(new int[] {0, 0, 4, 2}, Table.OUTSIDE, Table.edge(18, 0xFF4F8A5B));
        t = t.withBorders(new int[] {2, 0, 3, 2}, Table.INSIDE_V, 0);
        t = t.withFill(new int[] {0, 0, 1, 2}, 0xFFCBE6C3);
        return t.withColumns(new float[] {0.3f, 0.3f, 0.4f});
    }

    private static byte[] docx(Table t) throws Exception {
        SpannableStringBuilder e = new SpannableStringBuilder("Before\nAfter");
        RichText.normalize(e);
        RichText.insertBlock(e, 7, new RichText.TableSpan(t, 900, RichText.pxPerPt));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        RichText.toDocx(e, out, RichText.LETTER.clone());
        return out.toByteArray();
    }

    private static String entry(byte[] zip, String name) throws Exception {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                if (!e.getName().equals(name)) continue;
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
                return b.toString("UTF-8");
            }
        }
        return null;
    }

    @Test
    public void everyTablePropertySurvivesDocx() throws Exception {
        Table t = everything();
        assertEquals("200.00", t.at(4, 1));
        byte[] file = docx(t);
        new File("build").mkdirs();
        try (FileOutputStream f = new FileOutputStream("build/table-word.docx")) {
            f.write(file);
        }
        String xml = entry(file, "word/document.xml");
        assertTrue(xml.contains("<w:tblW w:w=\"4000\" w:type=\"pct\"/>"));
        assertTrue(xml.contains("<w:jc w:val=\"center\"/>"));
        assertTrue(xml.contains("<w:trHeight w:val=\"600\" w:hRule=\"exact\"/>"));
        assertTrue(xml.contains("<w:textDirection w:val=\"btLr\"/>"));
        assertTrue(xml.contains("<w:noWrap/>"));
        assertTrue(xml.contains("w:instr=\" =SUM(B3:B4) \\# &quot;#,##0.00&quot; \""));
        assertTrue(xml.contains("w:sz=\"18\" w:space=\"0\" w:color=\"4F8A5B\""));
        assertTrue(xml.contains("<w:left w:w=\"160\" w:type=\"dxa\"/>"));

        SpannableStringBuilder back = RichText.fromDocx(new ByteArrayInputStream(file));
        Table b = back.getSpans(0, back.length(), RichText.TableSpan.class)[0].table;
        assertEquals(2, b.headerRows);
        assertEquals("=SUM(B3:B4)", b.formula[4][1]);
        assertEquals("200.00", b.at(4, 1));
        assertEquals(t.key(), b.key());
        assertEquals(new ArrayList<String>(), DocPdf.wordGaps(file));

        // The same table drawn as a page of the PDF, for a look.
        SpannableStringBuilder doc = new SpannableStringBuilder("Sales\n");
        RichText.normalize(doc);
        RichText.insertBlock(doc, doc.length(), new RichText.TableSpan(b, Math.round(6.5f * 72 * RichText.pxPerPt), RichText.pxPerPt));
        DocPdf pdf = new DocPdf(doc, RichText.pxPerPt, RichText.LETTER.clone(), null);
        Bitmap page = Bitmap.createBitmap(612 * 2, 792 * 2, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(page);
        c.drawColor(0xFFFFFFFF);
        c.scale(2, 2);
        pdf.drawPage(c, 0);
        int green = 0;
        for (int y = 0; y < page.getHeight(); y += 2) for (int x = 0; x < page.getWidth(); x += 2) if (page.getPixel(x, y) == 0xFF4F8A5B) green++;
        assertTrue("the thick green outside border is drawn", green > 100);
        new File("build/screenshots").mkdirs();
        try (FileOutputStream out = new FileOutputStream("build/screenshots/write-table-word.png")) {
            page.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    /** A table as Word writes it: style, tblLook, borders only in tblBorders, a complex formula field. */
    @Test
    public void wordsOwnTablesAreRead() throws Exception {
        String doc = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>"
                + "<w:tbl><w:tblPr><w:tblStyle w:val=\"TableGrid\"/><w:tblW w:w=\"4680\" w:type=\"dxa\"/>"
                + "<w:tblBorders><w:top w:val=\"single\" w:sz=\"4\" w:color=\"auto\"/><w:left w:val=\"single\" w:sz=\"4\" w:color=\"auto\"/>"
                + "<w:bottom w:val=\"single\" w:sz=\"4\" w:color=\"auto\"/><w:right w:val=\"single\" w:sz=\"4\" w:color=\"auto\"/>"
                + "<w:insideH w:val=\"nil\"/><w:insideV w:val=\"single\" w:sz=\"4\" w:color=\"auto\"/></w:tblBorders>"
                + "<w:tblLook w:val=\"04A0\" w:firstRow=\"1\" w:lastRow=\"0\" w:firstColumn=\"1\" w:lastColumn=\"0\" w:noHBand=\"0\" w:noVBand=\"1\"/></w:tblPr>"
                + "<w:tblGrid><w:gridCol w:w=\"2340\"/><w:gridCol w:w=\"2340\"/></w:tblGrid>"
                + "<w:tr><w:tc><w:p><w:r><w:t>One</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>5</w:t></w:r></w:p></w:tc></w:tr>"
                + "<w:tr><w:tc><w:p><w:r><w:t>Two</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>7</w:t></w:r></w:p></w:tc></w:tr>"
                + "<w:tr><w:tc><w:p><w:r><w:t>Sum</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r>"
                + "<w:r><w:instrText xml:space=\"preserve\"> =SUM(ABOVE) </w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r>"
                + "<w:r><w:t>12</w:t></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p></w:tc></w:tr>"
                + "</w:tbl><w:p/><w:sectPr><w:pgSz w:w=\"12240\" w:h=\"15840\"/><w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\"/></w:sectPr></w:body></w:document>";
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(zip)) {
            z.putNextEntry(new ZipEntry("word/document.xml"));
            z.write(doc.getBytes("UTF-8"));
            z.closeEntry();
        }
        SpannableStringBuilder back = RichText.fromDocx(new ByteArrayInputStream(zip.toByteArray()));
        Table t = back.getSpans(0, back.length(), RichText.TableSpan.class)[0].table;
        assertEquals("half the writing width", 50, t.widthPct);
        assertEquals("=SUM(ABOVE)", t.formula[2][1]);
        assertEquals("12", t.at(2, 1));
        assertEquals("no line between rows", 0, t.edges[0][0][Table.BOTTOM]);
        assertEquals(Table.edge(4, Table.DEFAULT_BORDER), t.edges[0][0][Table.RIGHT]);
        assertEquals(Table.edge(4, Table.DEFAULT_BORDER), t.edges[0][0][Table.TOP]);
        // A styled table's look is the style's business: its first column isn't made bold here.
        assertTrue(!t.firstColumn && !t.boldAt(1, 0));
    }
}
