package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Saves a portrait page and a landscape page in every format. The files are kept in
 * build/test-output/ so other programs (PDF readers, LibreOffice) can check them too.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ExportTest {

    /** A page filled with one colour and a black diagonal, so its orientation shows in a picture. */
    static Export.Page page(float wPt, float hPt, int color) {
        return new Export.Page() {
            public float widthPt() { return wPt; }
            public float heightPt() { return hPt; }
            public Bitmap render(int w, int h) {
                Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                c.drawColor(color);
                Paint p = new Paint();
                p.setStrokeWidth(Math.max(2, w / 50f));
                c.drawLine(0, 0, w, h, p);
                return b;
            }
        };
    }

    static List<Export.Page> twoPages() {
        List<Export.Page> pages = new ArrayList<>();
        pages.add(page(595, 842, 0xFF4F8FD6));   // A4 portrait
        pages.add(page(842, 595, 0xFFE0A030));   // A4 landscape
        return pages;
    }

    static byte[] save(Export.Format f, List<Export.Page> pages) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Export.write(f, pages, out, "Voyager test", null);
        File dir = new File("build/test-output");
        dir.mkdirs();
        try (FileOutputStream file = new FileOutputStream(new File(dir, "export-" + f.name().toLowerCase() + "." + f.extension))) {
            file.write(out.toByteArray());
        }
        return out.toByteArray();
    }

    static List<String> entries(byte[] zip) throws Exception {
        List<String> names = new ArrayList<>();
        try (ZipInputStream in = new ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) names.add(e.getName());
        }
        return names;
    }

    @Test
    public void pdfKeepsEachPagesShape() throws Exception {
        for (Export.Format f : new Export.Format[] {Export.Format.PDF, Export.Format.PRINT_PDF}) {
            ArrayList<float[]> boxes = MakePdfTest.mediaBoxes(save(f, twoPages()));
            assertEquals(2, boxes.size());
            assertEquals(595f, boxes.get(0)[0], 0.5f);
            assertEquals(842f, boxes.get(0)[1], 0.5f);
            assertEquals(842f, boxes.get(1)[0], 0.5f);
            assertEquals(595f, boxes.get(1)[1], 0.5f);
        }
    }

    @Test
    public void printPdfHasTwiceTheResolution() throws Exception {
        int standard = save(Export.Format.PDF, twoPages()).length, print = save(Export.Format.PRINT_PDF, twoPages()).length;
        assertTrue("print " + print + " > standard " + standard, print > standard);
        // A4 at 300 dpi: 2480 × 3508 pixels.
        int[] px = Export.pixels(twoPages().get(0), 300);
        assertEquals(2479, px[0], 2);
        assertEquals(3508, px[1], 2);
    }

    @Test
    public void picturesHaveThePagesPixels() throws Exception {
        for (Export.Format f : new Export.Format[] {Export.Format.JPG, Export.Format.PNG}) {
            List<Export.Page> one = new ArrayList<>();
            one.add(twoPages().get(1));
            byte[] data = save(f, one);
            Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length);
            int[] px = Export.pixels(one.get(0), f.dpi);
            assertEquals(px[0], b.getWidth());
            assertEquals(px[1], b.getHeight());
            assertTrue(b.getWidth() > b.getHeight());
        }
    }

    @Test
    public void powerPointHasASlidePerPage() throws Exception {
        List<String> names = entries(save(Export.Format.PPTX, twoPages()));
        assertTrue(names.contains("ppt/presentation.xml"));
        assertTrue(names.contains("ppt/slides/slide1.xml"));
        assertTrue(names.contains("ppt/slides/slide2.xml"));
        assertTrue(names.contains("ppt/media/image2.jpeg"));
    }

    @Test
    public void wordHasAPagePerPage() throws Exception {
        List<String> names = entries(save(Export.Format.DOCX, twoPages()));
        assertTrue(names.contains("word/document.xml"));
        assertTrue(names.contains("word/media/image1.jpeg"));
        assertTrue(names.contains("word/media/image2.jpeg"));
    }

    @Test
    public void hugePagesStayWithinMemoryLimit() {
        int[] px = Export.pixels(page(1008, 1440, 0), 300);   // 14" × 20" poster
        assertTrue(Math.max(px[0], px[1]) <= Export.MAX_SIDE);
    }
}
