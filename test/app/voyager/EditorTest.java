package app.voyager;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;

/** The photo editor: its edits drawn on real pixels, and the screen driven as a person would. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class EditorTest {

    /** 400 × 200: red left half, blue right half, so turns and flips can be seen. */
    static Bitmap halves() {
        Bitmap b = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint();
        p.setColor(Color.RED);
        c.drawRect(0, 0, 200, 200, p);
        p.setColor(Color.BLUE);
        c.drawRect(200, 0, 400, 200, p);
        return b;
    }

    static boolean reddish(int c) { return Color.red(c) > 180 && Color.blue(c) < 80; }
    static boolean bluish(int c) { return Color.blue(c) > 180 && Color.red(c) < 80; }

    @Test
    public void turningMovesTheLeftHalfToTheTop() {
        PhotoEdit e = new PhotoEdit();
        e.turn();
        Bitmap out = e.render(halves(), 0, null, false);
        assertEquals(200, out.getWidth());
        assertEquals(400, out.getHeight());
        assertTrue("top is red", reddish(out.getPixel(100, 50)));
        assertTrue("bottom is blue", bluish(out.getPixel(100, 350)));
    }

    @Test
    public void flippingSwapsSidesEvenWhenTurned() {
        PhotoEdit e = new PhotoEdit();
        e.flip(true);
        Bitmap out = e.render(halves(), 0, null, false);
        assertTrue(bluish(out.getPixel(50, 100)));
        e = new PhotoEdit();
        e.turn();
        e.flip(false);   // top to bottom on the turned photo: red goes to the bottom
        out = e.render(halves(), 0, null, false);
        assertTrue(bluish(out.getPixel(100, 50)));
        assertTrue(reddish(out.getPixel(100, 350)));
    }

    @Test
    public void fourTurnsAndTwoFlipsChangeNothing() {
        PhotoEdit e = new PhotoEdit();
        e.crop = new float[] {0.1f, 0.2f, 0.6f, 0.9f};
        PhotoEdit.Layer t = new PhotoEdit.Layer(PhotoEdit.TEXT);
        t.x = 0.2f;
        t.y = 0.3f;
        e.layers.add(t);
        PhotoEdit start = e.copy();
        for (int i = 0; i < 4; i++) e.turn();
        e.flip(true);
        e.flip(true);
        assertEquals(0, e.rotation);
        assertArrayEquals(start.crop, e.crop, 1e-5f);
        assertEquals(0.2f, e.layers.get(0).x, 1e-5f);
        assertEquals(0.3f, e.layers.get(0).y, 1e-5f);
    }

    @Test
    public void cropKeepsThePartChosen() {
        PhotoEdit e = new PhotoEdit();
        e.crop = new float[] {0.5f, 0, 1, 1};   // the blue half
        Bitmap out = e.render(halves(), 0, null, false);
        assertEquals(200, out.getWidth());
        assertTrue(bluish(out.getPixel(10, 100)));
        assertTrue(bluish(out.getPixel(190, 100)));
        assertArrayEquals(new int[] {200, 200}, e.cropSize(400, 200));
    }

    @Test
    public void colourAdjustmentsChangeThePixels() {
        Bitmap src = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888);
        src.eraseColor(Color.rgb(200, 120, 60));
        PhotoEdit e = new PhotoEdit();
        e.filter = 2;   // Mono
        int mono = e.render(src, 0, null, false).getPixel(5, 5);
        assertEquals(Color.red(mono), Color.green(mono), 2);
        assertEquals(Color.green(mono), Color.blue(mono), 2);
        e = new PhotoEdit();
        e.adjust[PhotoEdit.BRIGHTNESS] = 0.5f;
        assertTrue(Color.green(e.render(src, 0, null, false).getPixel(5, 5)) > 140);
        e = new PhotoEdit();
        e.adjust[PhotoEdit.WARMTH] = 1;
        int warm = e.render(src, 0, null, false).getPixel(5, 5);
        assertTrue(Color.red(warm) > 200 && Color.blue(warm) < 60);
        for (int f = 0; f < PhotoEdit.FILTERS.length; f++) {
            e = new PhotoEdit();
            e.filter = f;
            int c = e.render(src, 0, null, false).getPixel(5, 5);
            if (f > 0) assertNotEquals(PhotoEdit.FILTERS[f] + " does something", Color.rgb(200, 120, 60), c);
        }
    }

    @Test
    public void textAndShapesAreDrawnWhereTheyArePlaced() {
        Bitmap src = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888);
        src.eraseColor(Color.BLACK);
        PhotoEdit e = new PhotoEdit();
        PhotoEdit.Layer box = new PhotoEdit.Layer(PhotoEdit.RECT);
        box.filled = true;
        box.color = Color.GREEN;
        box.x = 0.25f;
        box.y = 0.5f;
        box.size = 0.3f;
        e.layers.add(box);
        PhotoEdit.Layer text = new PhotoEdit.Layer(PhotoEdit.TEXT);
        text.text = "HI";
        text.color = Color.WHITE;
        text.x = 0.75f;
        text.size = 0.3f;
        e.layers.add(text);
        Bitmap out = e.render(src, 0, null, true);
        assertEquals(Color.GREEN, out.getPixel(100, 150) | 0xFF000000);
        int lit = 0;
        for (int x = 200; x < 400; x++) for (int y = 100; y < 200; y++) if (Color.red(out.getPixel(x, y)) > 200) lit++;
        assertTrue("text drawn: " + lit, lit > 200);
        assertEquals("nothing on the left top corner", Color.BLACK, out.getPixel(5, 5));
        // Picking: the box is found under its centre, the text under its.
        assertEquals(box, e.hit(100, 150, 400, 300, 0, null));
        assertEquals(text, e.hit(300, 150, 400, 300, 0, null));
        assertEquals(null, e.hit(200, 20, 400, 300, 0, null));
    }

    @Test
    public void anglesSnapToQuarterTurns() {
        assertEquals(90f, EditorActivity.snap(92), 0);
        assertEquals(0f, EditorActivity.snap(-3), 0);
        assertEquals(45f, EditorActivity.snap(45), 0);
    }

    // ---------------------------------------------------------------- the screen

    static Uri photo(int w, int h) throws Exception {
        File f = Files.createTempFile("photo", ".png").toFile();
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        // A sky, a sea and a sun, so the screenshots look like a photo.
        p.setShader(new android.graphics.LinearGradient(0, 0, 0, h, new int[] {0xFF2E6FB7, 0xFFF2A65A, 0xFF1C3D5A}, new float[] {0, 0.55f, 0.56f}, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        p.setColor(0xFFFFE08A);
        c.drawCircle(w * 0.65f, h * 0.45f, Math.min(w, h) * 0.12f, p);
        try (FileOutputStream out = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, out); }
        return Uri.fromFile(f);
    }

    static EditorActivity open(Uri u) throws Exception {
        EditorActivity a = Robolectric.buildActivity(EditorActivity.class, new Intent().setData(u)).setup().get();
        MakePdfTest.waitFor(() -> a.work != null && a.canvas() != null);
        MakePdfTest.waitFor(() -> !a.rendering());
        return a;
    }

    static byte[] save(EditorActivity a, Export.Format f) throws Exception {
        File out = Files.createTempFile("edited", "." + f.extension).toFile();
        out.delete();
        a.write(Uri.fromFile(out), f);
        MakePdfTest.waitFor(() -> !a.busy && out.length() > 0);
        File keep = new File("build/test-output");
        keep.mkdirs();
        Files.copy(out.toPath(), new File(keep, "editor." + f.extension).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return Files.readAllBytes(out.toPath());
    }

    @Test
    public void undoAndRedoStepThroughEdits() throws Exception {
        EditorActivity a = open(photo(600, 400));
        a.edit.filter = 3;
        a.commit();
        a.edit.turn();
        a.commit();
        assertEquals(1, a.edit.rotation);
        a.undo();
        assertEquals(0, a.edit.rotation);
        assertEquals(3, a.edit.filter);
        a.undo();
        assertEquals(0, a.edit.filter);
        a.redo();
        a.redo();
        assertEquals(1, a.edit.rotation);
        a.commit();   // nothing changed: nothing new to undo
        a.undo();
        assertEquals(0, a.edit.rotation);
    }

    @Test
    public void savesTheEditInEveryFormat() throws Exception {
        EditorActivity a = open(photo(1200, 800));
        a.edit.turn();                                   // now 800 × 1200, portrait
        a.edit.crop = new float[] {0, 0, 1, 0.5f};       // top half: 800 × 600, landscape
        PhotoEdit.Layer t = new PhotoEdit.Layer(PhotoEdit.TEXT);
        t.text = "Voyager";
        a.edit.layers.add(t);
        a.commit();
        a.getSharedPreferences("editor", 0).edit().putInt("size", 0).putInt("quality", 1).commit();

        byte[] jpg = save(a, Export.Format.JPG);
        Bitmap b = BitmapFactory.decodeByteArray(jpg, 0, jpg.length);
        assertEquals(800, b.getWidth());
        assertEquals(600, b.getHeight());
        byte[] png = save(a, Export.Format.PNG);
        assertEquals(800, BitmapFactory.decodeByteArray(png, 0, png.length).getWidth());

        a.getSharedPreferences("editor", 0).edit().putInt("size", 4).commit();   // 1080 px, but never larger than the photo
        jpg = save(a, Export.Format.JPG);
        assertEquals(800, BitmapFactory.decodeByteArray(jpg, 0, jpg.length).getWidth());

        ArrayList<float[]> pdf = MakePdfTest.mediaBoxes(save(a, Export.Format.PDF));
        assertEquals(1, pdf.size());
        assertEquals(792f, pdf.get(0)[0], 0.5f);
        assertEquals(594f, pdf.get(0)[1], 0.5f);
        assertTrue(ExportTest.entries(save(a, Export.Format.PPTX)).contains("ppt/slides/slide1.xml"));
        assertTrue(ExportTest.entries(save(a, Export.Format.DOCX)).contains("word/media/image1.jpeg"));
        assertFalse(a.busy);
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    public void screenshots() throws Exception {
        EditorActivity a = open(photo(1600, 1067));
        HomeLayoutTest.shot(a, "editor-adjust");
        a.setTab(EditorActivity.FILTER);
        MakePdfTest.waitFor(() -> a.filtersReady());
        a.edit.filter = 8;
        a.commit();
        a.requestRender();
        a.buildPanel();
        MakePdfTest.waitFor(() -> !a.rendering());
        HomeLayoutTest.shot(a, "editor-filter");
        PhotoEdit.Layer t = new PhotoEdit.Layer(PhotoEdit.TEXT);
        t.text = "Summer 2026";
        t.bold = true;
        t.y = 0.2f;
        t.size = 0.14f;
        a.edit.layers.add(t);
        PhotoEdit.Layer arrow = new PhotoEdit.Layer(PhotoEdit.ARROW);
        arrow.color = 0xFFFFD23F;
        arrow.x = 0.4f;
        arrow.y = 0.62f;
        arrow.size = 0.4f;
        arrow.angle = -20;
        a.edit.layers.add(arrow);
        a.selected = t;
        a.commit();
        a.setTab(EditorActivity.TEXT);
        a.redraw();
        HomeLayoutTest.shot(a, "editor-text");
        a.setTab(EditorActivity.CROP);
        HomeLayoutTest.shot(a, "editor-crop");
    }
}
