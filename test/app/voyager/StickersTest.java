package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.List;
import java.util.Random;

/** The sticker pack, the background finder, the sticker maker and the picker. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w412dp-h915dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class StickersTest {

    /** A subject (a circle and a box overlapping) on a background, with the true outline. */
    private static int[] scene(int w, int h, boolean twoTone, boolean[] truth) {
        int[] px = new int[w * h];
        Random r = new Random(7);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int base;
            if (twoTone) base = y < h * 0.62 ? blend(0xFF8FB8E8, 0xFFC9DDF2, y / (h * 0.62f)) : blend(0xFF5E8F45, 0xFF4A7536, (y - h * 0.62f) / (h * 0.38f));
            else base = blend(0xFFF2EEE8, 0xFFE2DDD5, x / (float) w);
            int n = r.nextInt(9) - 4;
            boolean in = Math.hypot(x - w * 0.45, y - h * 0.48) < h * 0.26 || (x > w * 0.5 && x < w * 0.72 && y > h * 0.35 && y < h * 0.8);
            truth[y * w + x] = in;
            int c = in ? (x > w * 0.5 && y > h * 0.35 ? 0xFF2B3A8C : 0xFFE0782E) : base;
            px[y * w + x] = Color.rgb(clamp(Color.red(c) + n), clamp(Color.green(c) + n), clamp(Color.blue(c) + n));
        }
        return px;
    }

    private static int blend(int a, int b, float t) { return Theme.mix(a, b, Math.max(0, Math.min(1, t))); }

    private static int clamp(int v) { return Math.max(0, Math.min(255, v)); }

    private static float overlap(byte[] alpha, boolean[] truth) {
        int both = 0, either = 0;
        for (int i = 0; i < truth.length; i++) {
            boolean a = (alpha[i] & 255) >= 128;
            if (a && truth[i]) both++;
            if (a || truth[i]) either++;
        }
        return both / (float) either;
    }

    @Test
    public void backgroundIsFoundOnAPlainWall() {
        int w = 320, h = 240;
        boolean[] truth = new boolean[w * h];
        Cutout.Result r = Cutout.find(scene(w, h, false, truth), w, h);
        float iou = overlap(r.alpha, truth);
        assertTrue("subject found: " + iou, iou > 0.95f);
        assertTrue(r.confident);
    }

    @Test
    public void backgroundIsFoundOnSkyAndGrass() {
        int w = 320, h = 240;
        boolean[] truth = new boolean[w * h];
        Cutout.Result r = Cutout.find(scene(w, h, true, truth), w, h);
        float iou = overlap(r.alpha, truth);
        assertTrue("subject found: " + iou, iou > 0.92f);
    }

    @Test
    public void thePackIsBuiltIn() {
        Context c = RuntimeEnvironment.getApplication();
        List<Stickers.Group> pack = Stickers.pack(c);
        assertEquals(9, pack.size());
        int all = 0;
        for (Stickers.Group g : pack) all += g.items.size();
        assertTrue("stickers: " + all, all > 1800);
        List<Stickers.Sticker> fox = Stickers.search(c, "fox");
        assertTrue(fox.size() >= 1);
        assertTrue(fox.get(0).name.toLowerCase().contains("fox"));
        Bitmap b = Stickers.load(c, fox.get(0).id);
        assertNotNull(b);
        assertEquals(256, b.getWidth());
        assertTrue("see-through corners", Color.alpha(b.getPixel(2, 2)) < 10);
        assertTrue(Stickers.search(c, "birthday cake").size() >= 1);
    }

    private static void waitFor(java.util.function.BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 200 && !done.getAsBoolean(); i++) {
            Thread.sleep(25);
            shadowOf(android.os.Looper.getMainLooper()).idle();
        }
    }

    @Test
    public void makeAStickerFromAPhoto() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        int w = 480, h = 360;
        boolean[] truth = new boolean[w * h];
        Bitmap photo = Bitmap.createBitmap(scene(w, h, true, truth), w, h, Bitmap.Config.ARGB_8888);
        ActivityController<StickerMakerActivity> ctl = Robolectric.buildActivity(StickerMakerActivity.class).setup();
        StickerMakerActivity a = ctl.get();
        a.setPhoto(photo);
        a.auto();
        waitFor(() -> Color.alpha(a.maskForTest().getPixel(4, 4)) < 30);
        Bitmap mask = a.maskForTest();
        assertTrue("corner taken away", Color.alpha(mask.getPixel(4, 4)) < 30);
        assertTrue("subject kept", Color.alpha(mask.getPixel(Math.round(w * 0.45f), Math.round(h * 0.48f))) > 220);
        HomeLayoutTest.shot(a, "sticker-maker");

        // Erase a stroke through the middle, then undo it.
        a.setErasingForTest(true);
        int cx = Math.round(w * 0.45f), cy = Math.round(h * 0.48f);
        a.maskForTest();
        a.paint(new float[] {cx - 20, cy, cx + 20, cy}, 12);
        assertTrue("erased", Color.alpha(a.maskForTest().getPixel(cx, cy)) < 30);
        // (The view remembers before each stroke; here we remember by hand.)
        a.setErasingForTest(false);
        a.paint(new float[] {cx - 20, cy, cx + 20, cy}, 12);
        assertTrue("restored", Color.alpha(a.maskForTest().getPixel(cx, cy)) > 220);

        Bitmap sticker = a.render();
        assertNotNull(sticker);
        assertTrue("trimmed to the subject", sticker.getWidth() < w && sticker.getHeight() < h);
        assertTrue("see-through around it", Color.alpha(sticker.getPixel(1, 1)) < 10);
        int before = Stickers.mine(c).size();
        a.save();
        assertEquals(before + 1, Stickers.mine(c).size());
        Intent result = shadowOf(a).getResultIntent();
        assertTrue(result.getStringExtra(StickerMakerActivity.RESULT).startsWith("mine:"));
        assertNotNull(Stickers.load(c, result.getStringExtra(StickerMakerActivity.RESULT)));
        save(sticker, "sticker-made");
        ctl.pause().stop().destroy();
    }

    @Test
    public void undoBringsBackTheBackground() throws Exception {
        ActivityController<StickerMakerActivity> ctl = Robolectric.buildActivity(StickerMakerActivity.class).setup();
        StickerMakerActivity a = ctl.get();
        Bitmap photo = Bitmap.createBitmap(200, 150, Bitmap.Config.ARGB_8888);
        new Canvas(photo).drawColor(0xFF8899AA);
        Paint p = new Paint();
        p.setColor(0xFFDD3311);
        new Canvas(photo).drawCircle(100, 75, 40, p);
        a.setPhoto(photo);
        a.auto();
        waitFor(() -> Color.alpha(a.maskForTest().getPixel(2, 2)) < 30);
        assertTrue(Color.alpha(a.maskForTest().getPixel(2, 2)) < 30);
        a.undo();
        assertTrue("whole photo again", Color.alpha(a.maskForTest().getPixel(2, 2)) > 250);
        a.auto();
        waitFor(() -> Color.alpha(a.maskForTest().getPixel(2, 2)) < 30);
        a.restoreAll();
        assertTrue(Color.alpha(a.maskForTest().getPixel(2, 2)) > 250);
        ctl.pause().stop().destroy();
    }

    @Test
    public void pickAStickerFromTheGrid() throws Exception {
        ActivityController<StickerPickerActivity> ctl = Robolectric.buildActivity(StickerPickerActivity.class).setup();
        StickerPickerActivity a = ctl.get();
        HomeLayoutTest.shot(a, "sticker-picker");
        assertTrue(a.shownForTest().size() > 100);
        a.selectTab(3);
        String first = a.shownForTest().get(0).id;
        a.choose(0);
        assertEquals(first, shadowOf(a).getResultIntent().getStringExtra(StickerPickerActivity.RESULT));
        ctl.pause().stop().destroy();
    }

    private static void save(Bitmap b, String name) throws Exception {
        java.io.File dir = new java.io.File("build/screenshots");
        dir.mkdirs();
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
