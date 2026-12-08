package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Drives Make PDF as a person would: add pictures, pick a page size, save, and read the PDF back. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MakePdfTest {

    static Uri picture(File dir, String name, int w, int h, int color) throws Exception {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.eraseColor(color);
        File f = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.JPEG, 90, out); }
        return Uri.fromFile(f);
    }

    /** Runs main-thread work and waits for the screen's background workers, until done() is true. */
    static void waitFor(java.util.function.BooleanSupplier done) throws Exception {
        for (int i = 0; i < 400 && !done.getAsBoolean(); i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(25);
        }
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue("timed out", done.getAsBoolean());
    }

    /** Page sizes in points, from each page's /MediaBox, in page order. */
    static ArrayList<float[]> mediaBoxes(byte[] pdf) {
        String s = new String(pdf, StandardCharsets.ISO_8859_1);
        Matcher m = Pattern.compile("/MediaBox \\[0 0 ([0-9.]+) ([0-9.]+)\\]").matcher(s);
        ArrayList<float[]> out = new ArrayList<>();
        while (m.find()) out.add(new float[] {Float.parseFloat(m.group(1)), Float.parseFloat(m.group(2))});
        return out;
    }

    /** Adds pictures of the given sizes and waits until every page is laid out. */
    static PdfMakerActivity withPictures(int paper, int[][] sizes) throws Exception {
        File dir = Files.createTempDirectory("makepdf").toFile();
        PdfMakerActivity a = Robolectric.buildActivity(PdfMakerActivity.class).setup().get();
        a.getSharedPreferences("pdfmaker", 0).edit().putInt("paper", paper).putInt("quality", 0).commit();
        ClipData clip = null;
        for (int i = 0; i < sizes.length; i++) {
            Uri u = picture(dir, "p" + i + ".jpg", sizes[i][0], sizes[i][1], 0xFF336699 + i * 0x101010);
            if (clip == null) clip = ClipData.newRawUri("pictures", u);
            else clip.addItem(new ClipData.Item(u));
        }
        Intent picked = new Intent();
        picked.setClipData(clip);
        a.onActivityResult(1, Activity.RESULT_OK, picked);
        waitFor(a::loaded);
        return a;
    }

    /** Saves as one file in a format, as the Save as sheet does, and returns the file's bytes. */
    static byte[] save(PdfMakerActivity a, Export.Format f, String keepAs) throws Exception {
        File out = Files.createTempFile("made", "." + f.extension).toFile();
        out.delete();
        a.pending = f;
        a.onActivityResult(2, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(out)));
        waitFor(() -> !a.busy && out.length() > 0);
        File keep = new File("build/test-output");
        keep.mkdirs();
        Files.copy(out.toPath(), new File(keep, keepAs).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return Files.readAllBytes(out.toPath());
    }

    static ArrayList<float[]> makePdf(int paper, int[][] sizes) throws Exception {
        PdfMakerActivity a = withPictures(paper, sizes);
        return mediaBoxes(save(a, Export.Format.PDF, "make-pdf-paper" + paper + ".pdf"));
    }

    static final int[][] MIXED = {{600, 900}, {900, 600}, {800, 800}};

    @Test
    public void fitToImageGivesEachPageItsOwnShape() throws Exception {
        ArrayList<float[]> pages = makePdf(0, MIXED);
        assertEquals(3, pages.size());
        assertTrue("page 1 portrait", pages.get(0)[0] < pages.get(0)[1]);
        assertTrue("page 2 landscape", pages.get(1)[0] > pages.get(1)[1]);
        assertEquals("page 3 square", pages.get(2)[0], pages.get(2)[1], 1f);
    }

    @Test
    public void paperSizeTurnsEachPageToItsPicture() throws Exception {
        ArrayList<float[]> pages = makePdf(1, MIXED);
        assertEquals(3, pages.size());
        assertTrue("page 1 portrait", pages.get(0)[0] < pages.get(0)[1]);
        assertTrue("page 2 landscape", pages.get(1)[0] > pages.get(1)[1]);
    }

    @Test
    public void savesEveryFormatWithMixedPages() throws Exception {
        PdfMakerActivity a = withPictures(0, MIXED);
        ArrayList<float[]> print = mediaBoxes(save(a, Export.Format.PRINT_PDF, "make-print.pdf"));
        assertEquals(3, print.size());
        assertTrue(print.get(1)[0] > print.get(1)[1]);
        for (Export.Format f : new Export.Format[] {Export.Format.PPTX, Export.Format.DOCX}) {
            java.util.List<String> names = ExportTest.entries(save(a, f, "make-pdf." + f.extension));
            assertTrue(f + " " + names, names.toString().contains("image3.jpeg"));
        }
        byte[] jpg = save(a, Export.Format.JPG, "make-pdf.jpg");
        Bitmap b = android.graphics.BitmapFactory.decodeByteArray(jpg, 0, jpg.length);
        assertTrue("first page is portrait", b.getHeight() > b.getWidth());
    }

    @Test
    public void thumbnailsShowEachPagesShape() throws Exception {
        PdfMakerActivity a = withPictures(0, MIXED);
        android.widget.LinearLayout strip = findThumbs(a.getWindow().getDecorView());
        assertEquals(3, strip.getChildCount());
        android.view.ViewGroup.LayoutParams p0 = strip.getChildAt(0).getLayoutParams(), p1 = strip.getChildAt(1).getLayoutParams(), p2 = strip.getChildAt(2).getLayoutParams();
        assertTrue("portrait thumb", p0.width < p0.height);
        assertTrue("landscape thumb", p1.width > p1.height);
        assertEquals("square thumb", p2.width, p2.height);
        HomeLayoutTest.shot(a, "make-pdf-mixed");
    }

    static android.widget.LinearLayout findThumbs(android.view.View v) {
        if (v instanceof android.widget.HorizontalScrollView) return (android.widget.LinearLayout) ((android.view.ViewGroup) v).getChildAt(0);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.widget.LinearLayout found = findThumbs(g.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    static byte[] readQuietly(File f) {
        try { return Files.readAllBytes(f.toPath()); } catch (Exception e) { return new byte[0]; }
    }
}
