package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The PDF engine on real files made by other programs (test/fixtures/make.py): reading every
 * kind of cross-reference, then merging, splitting, turning, inking and compressing. The files
 * written are kept in build/test-output/ so PDF readers can check them too.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PdfToolsTest {

    static PdfFile open(String name) throws Exception {
        return new PdfFile(Files.readAllBytes(new File("test/fixtures/" + name).toPath()));
    }

    static byte[] write(String keepAs, List<PdfBuild.Part> parts, PdfBuild.Squeeze squeeze) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfBuild.write(parts, out, "Voyager test", squeeze, null);
        File dir = new File("build/test-output");
        dir.mkdirs();
        Files.write(new File(dir, keepAs).toPath(), out.toByteArray());
        return out.toByteArray();
    }

    static List<PdfBuild.Part> all(PdfFile f) {
        List<PdfBuild.Part> parts = new ArrayList<>();
        for (int i = 0; i < f.pageCount(); i++) parts.add(new PdfBuild.Part(f, i));
        return parts;
    }

    @Test
    public void readsEveryKindOfFile() throws Exception {
        assertEquals(3, open("plain.pdf").pageCount());
        assertEquals(3, open("objstm.pdf").pageCount());
        assertEquals(4, open("incremental.pdf").pageCount());
        PdfFile inherited = open("inherited.pdf");
        assertEquals(2, inherited.pageCount());
        assertEquals(90, inherited.pages.get(0).rotate);
        assertEquals(0, inherited.pages.get(1).rotate);
        assertTrue(Arrays.equals(new float[] {0, 0, 400, 600}, inherited.box(inherited.pages.get(0))));
        PdfFile damaged = open("damaged.pdf");
        assertTrue("table rebuilt", damaged.repaired);
        assertEquals(3, damaged.pageCount());
        try {
            open("protected.pdf");
            fail("protected files are refused");
        } catch (PdfFile.Protected expected) {
            // what the screen shows to the person
        }
    }

    @Test
    public void mergesFilesOfEveryKind() throws Exception {
        List<PdfBuild.Part> parts = new ArrayList<>();
        for (String f : new String[] {"plain.pdf", "objstm.pdf", "inherited.pdf", "incremental.pdf", "damaged.pdf"}) parts.addAll(all(open(f)));
        byte[] out = write("tools-merged.pdf", parts, null);
        PdfFile back = new PdfFile(out);
        assertEquals(3 + 3 + 2 + 4 + 3, back.pageCount());
        assertTrue(!back.repaired);
        // The inherited page keeps its turn and size once copied out of its page tree.
        assertEquals(90, back.pages.get(6).rotate);
        assertTrue(Arrays.equals(new float[] {0, 0, 400, 600}, back.box(back.pages.get(6))));
    }

    @Test
    public void reordersTurnsAndDeletes() throws Exception {
        PdfFile f = open("objstm.pdf");
        List<PdfBuild.Part> parts = new ArrayList<>();
        parts.add(new PdfBuild.Part(f, 2));
        parts.add(new PdfBuild.Part(f, 0, 90));   // page 2 is left out
        PdfFile back = new PdfFile(write("tools-reordered.pdf", parts, null));
        assertEquals(2, back.pageCount());
        assertEquals(0, back.pages.get(0).rotate);
        assertEquals(90, back.pages.get(1).rotate);
        assertEquals(420f, back.box(back.pages.get(0))[2], 1);   // A5 first now
    }

    @Test
    public void splitsIntoOneFilePerPage() throws Exception {
        PdfFile f = open("plain.pdf");
        for (int i = 0; i < f.pageCount(); i++) {
            byte[] one = write("tools-split-" + (i + 1) + ".pdf", Arrays.asList(new PdfBuild.Part(f, i)), null);
            assertEquals(1, new PdfFile(one).pageCount());
            // Only page 2 has the photo, so only its file is large.
            if (i == 1) assertTrue("page with photo: " + one.length, one.length > 50_000);
            else assertTrue("page without photo: " + one.length, one.length < 20_000);
        }
    }

    @Test
    public void compressMakesPicturesSmaller() throws Exception {
        PdfFile f = open("plain.pdf");
        int before = f.bytes.length;
        byte[] light = write("tools-compressed-light.pdf", all(f), PdfBuild.SQUEEZES[0]);
        byte[] strong = write("tools-compressed-strong.pdf", all(f), PdfBuild.SQUEEZES[2]);
        assertTrue("strong " + strong.length + " < before " + before, strong.length < before * 0.6);
        assertTrue("strong " + strong.length + " <= light " + light.length, strong.length <= light.length);
        String s = new String(strong, StandardCharsets.ISO_8859_1);
        assertTrue("picture scaled to 1000 px", s.contains("/Width 1000"));
        assertEquals(3, new PdfFile(strong).pageCount());
    }

    @Test
    public void inkIsAddedAsLinesAndTextStays() throws Exception {
        PdfFile f = open("plain.pdf"), turned = open("inherited.pdf");
        Stroke line = new Stroke(0xFFE5342B, 0.01f, false);
        line.add(0.1f, 0.5f);
        line.add(0.5f, 0.5f);
        line.add(0.9f, 0.5f);
        Stroke marker = new Stroke(0x66FFD60A, 0.03f, true);
        marker.add(0.1f, 0.1f);
        marker.add(0.6f, 0.1f);
        PdfBuild.Part p1 = new PdfBuild.Part(f, 0);
        p1.ink = Arrays.asList(line, marker);
        PdfBuild.Part p2 = new PdfBuild.Part(turned, 0);
        p2.ink = Arrays.asList(line);
        byte[] out = write("tools-annotated.pdf", Arrays.asList(p1, p2), null);
        String s = new String(out, StandardCharsets.ISO_8859_1);
        assertTrue(s.contains("/BM /Multiply"));
        assertTrue(s.contains(" RG "));
        assertEquals(2, new PdfFile(out).pageCount());
    }

    @Test
    public void inkLandsWhereItWasDrawnOnTurnedPages() {
        // A 400 × 600 page turned 90° shows as 600 wide, 400 tall. Its shown top-left corner is the page's bottom-left.
        float[] p = PdfBuild.toPage(0, 0, 90, 0, 0, 400, 600);
        assertEquals(0, p[0], 0.01);
        assertEquals(0, p[1], 0.01);
        p = PdfBuild.toPage(1, 0, 90, 0, 0, 400, 600);   // shown top-right: page's top-left
        assertEquals(0, p[0], 0.01);
        assertEquals(600, p[1], 0.01);
        p = PdfBuild.toPage(0, 0, 0, 0, 0, 400, 600);    // unturned: top-left
        assertEquals(0, p[0], 0.01);
        assertEquals(600, p[1], 0.01);
        p = PdfBuild.toPage(0, 0, 180, 0, 0, 400, 600);
        assertEquals(400, p[0], 0.01);
        assertEquals(0, p[1], 0.01);
        p = PdfBuild.toPage(0, 0, 270, 0, 0, 400, 600);
        assertEquals(400, p[0], 0.01);
        assertEquals(600, p[1], 0.01);
    }
}
