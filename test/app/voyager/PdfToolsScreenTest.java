package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** PDF tools driven as a person would: open two PDFs, arrange the pages, save, split, compress. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PdfToolsScreenTest {

    static Uri fixture(String name) { return Uri.fromFile(new File("test/fixtures/" + name).getAbsoluteFile()); }

    static PdfToolsActivity open(String... names) throws Exception {
        Intent i = new Intent();
        ClipData clip = null;
        for (String n : names) {
            if (clip == null) clip = ClipData.newRawUri("pdfs", fixture(n));
            else clip.addItem(new ClipData.Item(fixture(n)));
        }
        i.setClipData(clip);
        i.setData(fixture(names[0]));
        PdfToolsActivity a = Robolectric.buildActivity(PdfToolsActivity.class, i).setup().get();
        MakePdfTest.waitFor(() -> !a.busy && !a.order.isEmpty());
        return a;
    }

    static PdfFile save(PdfToolsActivity a, List<PdfToolsActivity.Entry> pages, PdfBuild.Squeeze squeeze, String keepAs) throws Exception {
        File out = Files.createTempFile("tools", ".pdf").toFile();
        a.writeFiles(Collections.singletonList(pages), squeeze, Uri.fromFile(out), false);
        MakePdfTest.waitFor(() -> !a.busy && out.length() > 0);
        File keep = new File("build/test-output");
        keep.mkdirs();
        Files.copy(out.toPath(), new File(keep, keepAs).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return new PdfFile(Files.readAllBytes(out.toPath()));
    }

    @Test
    public void mergesArrangesAndSaves() throws Exception {
        PdfToolsActivity a = open("plain.pdf", "objstm.pdf");
        assertEquals(6, a.order.size());
        HomeLayoutTest.shot(a, "pdf-tools");

        // Select the first page of the second file and the last page; turn, move first, delete one.
        a.order.get(3).selected = true;
        a.turn(90);
        assertEquals(90, a.order.get(3).turn);
        assertEquals("unselected pages stay", 0, a.order.get(0).turn);
        a.moveToEnd(true);
        assertTrue("second file's first page is now first", a.order.get(0).src == a.sources.get(1) && a.order.get(0).page == 0);
        for (PdfToolsActivity.Entry e : a.order) e.selected = false;
        a.order.get(5).selected = true;
        a.delete();
        assertEquals(5, a.order.size());
        a.undo();
        assertEquals(6, a.order.size());
        a.delete();
        HomeLayoutTest.shot(a, "pdf-tools-arranged");

        PdfFile back = save(a, new ArrayList<>(a.order), null, "tools-screen.pdf");
        assertEquals(5, back.pageCount());
        assertEquals("the moved page is turned", 90, back.pages.get(0).rotate);
    }

    @Test
    public void splitsAndCompresses() throws Exception {
        PdfToolsActivity a = open("plain.pdf");
        ArrayList<PdfToolsActivity.Entry> one = new ArrayList<>(a.order.subList(1, 2));
        PdfFile small = save(a, new ArrayList<>(a.order), PdfBuild.SQUEEZES[1], "tools-screen-compressed.pdf");
        assertEquals(3, small.pageCount());
        assertTrue(small.bytes.length < 115_000 * 0.6);
        assertEquals(1, save(a, one, null, "tools-screen-page2.pdf").pageCount());
    }

    @Test
    public void protectedFilesAreRefusedWithAReason() throws Exception {
        Intent i = new Intent().setData(fixture("protected.pdf"));
        PdfToolsActivity a = Robolectric.buildActivity(PdfToolsActivity.class, i).setup().get();
        MakePdfTest.waitFor(() -> !a.busy);
        assertTrue(a.order.isEmpty());
    }
}
