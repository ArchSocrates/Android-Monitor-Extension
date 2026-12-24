package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.KeyEvent;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Draw: brushes, layers and blend modes, eraser mode, shapes, fill, the colour picker, undo,
 * OpenRaster files, drawings from version 3.2, Krita's keys, and the screen.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DrawTest {
    private ActivityController<DrawActivity> controller;

    @After
    public void tearDown() {
        if (controller != null) controller.pause().stop().destroy();
    }

    private static void idle() {
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3));
    }

    private static File folder() { return new File(RuntimeEnvironment.getApplication().getFilesDir(), "drawings"); }

    private DrawActivity start(boolean clean) {
        android.content.Context c = RuntimeEnvironment.getApplication();
        if (clean) {
            File[] old = folder().listFiles();
            if (old != null) for (File f : old) f.delete();
            c.getSharedPreferences("draw", 0).edit().clear().commit();
        }
        RuntimeEnvironment.setQualifiers("w400dp-h860dp-xhdpi");
        controller = Robolectric.buildActivity(DrawActivity.class).setup();
        idle();
        return controller.get();
    }

    /** Waits for saving on the worker thread. */
    private static void settle() throws Exception {
        for (int i = 0; i < 20; i++) {
            idle();
            Thread.sleep(100);
        }
        idle();
    }

    private static int at(Bitmap b, float fx, float fy) {
        return b.getPixel(Math.round(fx * (b.getWidth() - 1)), Math.round(fy * (b.getHeight() - 1)));
    }

    private static boolean reddish(int c) { return Color.red(c) > 170 && Color.green(c) < 140 && Color.blue(c) < 130; }

    @Test
    public void paintLayersUndoSaveAndOpen() throws Exception {
        DrawActivity a = start(true);
        PaintView v = a.canvas();
        Painting p = a.painting();
        assertEquals(1, p.layers.size());
        // A thick red line across the middle with the hard round brush.
        a.usePreset("Round, hard");
        v.color = 0xFFD0603F;
        v.size = p.width * 0.04f;
        v.strokeThrough(0.1f, 0.5f, 0.3f, 0.5f, 0.5f, 0.5f, 0.7f, 0.5f, 0.9f, 0.5f);
        idle();
        Bitmap b = a.render(400);
        assertTrue("red line painted: " + Integer.toHexString(at(b, 0.5f, 0.5f)), reddish(at(b, 0.5f, 0.5f)));
        assertEquals("paper elsewhere", 0xFFFFFFFF, at(b, 0.5f, 0.2f));

        // A new layer on top, set to multiply, with a filled blue rectangle across the line.
        a.key(KeyEvent.KEYCODE_INSERT, 0);
        assertEquals(2, p.layers.size());
        assertEquals(1, p.current);
        p.changeLayer(() -> p.layer().blend = 1);
        a.useTool(PaintView.SHAPE);
        v.shape = Brush.RECT;
        v.shapeFilled = true;
        v.color = 0xFF4F86B8;
        v.strokeThrough(0.4f, 0.3f, 0.6f, 0.7f);
        b = a.render(400);
        int both = at(b, 0.5f, 0.5f);
        // Multiply: blue over red is darker than either.
        assertTrue("multiplied: " + Integer.toHexString(both), Color.red(both) < 120 && Color.blue(both) < 120);
        assertTrue("blue on paper", Color.blue(at(b, 0.5f, 0.35f)) > 150 && Color.red(at(b, 0.5f, 0.35f)) < 110);

        // Eraser mode takes the blue off its layer only; the red stays.
        a.useTool(PaintView.BRUSH);
        a.eraser(true);
        v.size = p.width * 0.08f;
        v.strokeThrough(0.5f, 0.3f, 0.5f, 0.5f, 0.5f, 0.7f);
        b = a.render(400);
        assertTrue("red shows again: " + Integer.toHexString(at(b, 0.5f, 0.5f)), reddish(at(b, 0.5f, 0.5f)));
        a.doUndo();
        b = a.render(400);
        assertFalse("undo brings the blue back", reddish(at(b, 0.5f, 0.5f)));
        a.doRedo();
        assertTrue(reddish(at(a.render(400), 0.5f, 0.5f)));
        a.doUndo();
        a.eraser(false);

        // Hiding the layer, then undoing that.
        p.changeLayer(() -> p.layer().visible = false);
        assertTrue(reddish(at(a.render(400), 0.5f, 0.5f)));
        a.doUndo();
        assertFalse(reddish(at(a.render(400), 0.5f, 0.5f)));

        // The colour picker, then fill.
        a.useTool(PaintView.PICKER);
        v.strokeThrough(0.5f, 0.35f);
        assertTrue("picked the blue: " + Integer.toHexString(v.color), Color.blue(v.color) > 150 && Color.red(v.color) < 110);
        p.current = 0;
        a.useTool(PaintView.FILL);
        v.color = 0xFF6BAA4A;
        v.strokeThrough(0.1f, 0.1f);
        int green = at(a.render(400), 0.1f, 0.1f);
        assertTrue("filled green: " + Integer.toHexString(green), Color.green(green) > 150 && Color.red(green) < 130);
        assertTrue("the fill stops at the line", reddish(at(a.render(400), 0.2f, 0.5f)));
        CalendarTest.shot(a, "draw");

        // Saved as .ora, and opened again the same.
        p.layers.get(1).name = "Blue box";
        a.key(KeyEvent.KEYCODE_S, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON);
        settle();
        long id = a.drawingId();
        controller.pause().stop().destroy();
        controller = null;
        settle();
        File ora = new File(folder(), id + ".ora");
        assertTrue(ora.exists());
        try (ZipInputStream z = new ZipInputStream(new FileInputStream(ora))) {
            ZipEntry first = z.getNextEntry();
            assertEquals("mimetype comes first", "mimetype", first.getName());
            assertEquals(ZipEntry.STORED, first.getMethod());
        }
        DrawActivity again = start(false);
        Painting back = again.painting();
        assertEquals("opens the last drawing", 2, back.layers.size());
        assertEquals("Blue box", back.layers.get(1).name);
        assertEquals(1, back.layers.get(1).blend);
        assertTrue(Color.green(at(again.render(400), 0.1f, 0.1f)) > 150);
        assertTrue(new File(folder(), id + ".png").exists());
    }

    @Test
    public void everyBrushPaints() throws Exception {
        Brush.Preset[] all = Brush.presets();
        assertTrue(all.length >= 30);
        int cols = 3, w = 300, h = 90;
        Bitmap sheet = Bitmap.createBitmap(cols * w, ((all.length + cols - 1) / cols) * (h + 24), Bitmap.Config.ARGB_8888);
        Canvas sc = new Canvas(sheet);
        sc.drawColor(0xFF1A1716);
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(Color.WHITE);
        text.setTextSize(16);
        for (int i = 0; i < all.length; i++) {
            Brush.Preset p = all[i];
            Bitmap b = Brush.preview(p, 0xFF1C1512, w, h);
            Bitmap before = Brush.preview(new Brush.Preset(p.group, "nothing", 0.001f).o(0, 0).kind(p.kind), 0xFF1C1512, w, h);
            int changed = 0;
            for (int y = 0; y < h; y += 2) for (int x = 0; x < w; x += 2) if (b.getPixel(x, y) != before.getPixel(x, y)) changed++;
            assertTrue(p.name + " leaves a mark: " + changed, changed > 20);
            sc.drawBitmap(b, (i % cols) * w, (i / cols) * (h + 24) + 24, null);
            sc.drawText(p.group + " · " + p.name, (i % cols) * w + 6, (i / cols) * (h + 24) + 18, text);
        }
        save(sheet, "draw-brushes");

        // An eraser on a red layer makes holes.
        Painting pic = new Painting(200, 100);
        pic.addLayer("Red");
        pic.layer().bitmap.eraseColor(0xFFD0603F);
        Brush br = new Brush(pic);
        br.begin(byName(all, "Eraser, hard"), 0, 30, false, false, false);
        br.to(20, 50, 1);
        br.to(80, 50, 1);
        br.end();
        assertEquals(0, Color.alpha(pic.layer().bitmap.getPixel(50, 50)));
        assertEquals(255, Color.alpha(pic.layer().bitmap.getPixel(50, 10)));
        // Eraser mode does the same with a painting brush, here mirrored left and right.
        br.begin(byName(all, "Round, hard"), 0xFF000000, 16, true, true, false);
        br.to(10, 90, 1);
        br.to(40, 90, 1);
        br.end();
        assertEquals(0, Color.alpha(pic.layer().bitmap.getPixel(25, 90)));
        assertEquals("mirrored to the other side", 0, Color.alpha(pic.layer().bitmap.getPixel(174, 90)));
        // A smudge drags the red into the blue, and undoes.
        Painting two = new Painting(200, 100);
        two.addLayer("Two colours");
        Canvas c = new Canvas(two.layer().bitmap);
        Paint paint = new Paint();
        paint.setColor(0xFFD0603F);
        c.drawRect(0, 0, 100, 100, paint);
        paint.setColor(0xFF2E8BC0);
        c.drawRect(100, 0, 200, 100, paint);
        Brush sm = new Brush(two);
        sm.begin(byName(all, "Blender, smudge"), 0, 40, false, false, false);
        for (int x = 60; x <= 140; x += 4) sm.to(x, 50, 1);
        sm.end();
        int dragged = two.layer().bitmap.getPixel(112, 50);
        assertTrue("red dragged into the blue: " + Integer.toHexString(dragged), Color.red(dragged) > 80);
        assertEquals(1, two.done.size());
        two.undo();
        assertEquals(0xFF2E8BC0, two.layer().bitmap.getPixel(112, 50));
        // Pressure makes the G-pen thinner.
        Painting thin = new Painting(200, 100);
        thin.addLayer(null);
        Brush g = new Brush(thin);
        g.begin(byName(all, "G-pen"), 0xFF000000, 30, false, false, false);
        g.to(10, 30, 1);
        g.to(190, 30, 1);
        g.end();
        g.begin(byName(all, "G-pen"), 0xFF000000, 30, false, false, false);
        g.to(10, 75, 0.1f);
        g.to(190, 75, 0.1f);
        g.end();
        int hard = 0, light = 0;
        for (int y = 0; y < 100; y++) {
            if (Color.alpha(thin.layer().bitmap.getPixel(100, y)) > 128) {
                if (y < 52) hard++; else light++;
            }
        }
        assertTrue("light pressure, thinner line: " + hard + " vs " + light, light > 0 && light * 2 < hard);
    }

    private static Brush.Preset byName(Brush.Preset[] all, String n) {
        for (Brush.Preset p : all) if (p.name.equals(n)) return p;
        throw new AssertionError(n);
    }

    @Test
    public void openRasterRoundTripAndLayerUndo() throws Exception {
        Painting p = new Painting(120, 80);
        p.name = "Fox & \"hound\"";
        p.background = 0xFFF6EEDD;
        p.grid = 2;
        p.addLayer("Sketch");
        p.layer().bitmap.eraseColor(0x80FF0000);
        p.layer().opacity = 0.5f;
        p.addLayer("Colour");
        p.layer().blend = 1;
        p.layer().alphaLock = true;
        p.addLayer("Hidden");
        p.layer().visible = false;
        p.current = 1;
        ArrayList<byte[]> pngs = new ArrayList<>();
        for (Painting.Layer l : p.layers) pngs.add(Painting.png(l.bitmap));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Painting.writeOra(out, p.stackXml(), pngs, Painting.png(p.flatten(120)), Painting.png(p.flatten(60)));
        Painting back = Painting.readOra(new ByteArrayInputStream(out.toByteArray()), 4096);
        assertEquals(120, back.width);
        assertEquals(80, back.height);
        assertEquals(p.name, back.name);
        assertEquals(0xFFF6EEDD, back.background);
        assertEquals(2, back.grid);
        assertEquals(3, back.layers.size());
        assertEquals("Sketch", back.layers.get(0).name);
        assertEquals(0.5f, back.layers.get(0).opacity, 0.01f);
        assertEquals(1, back.layers.get(1).blend);
        assertTrue(back.layers.get(1).alphaLock);
        assertFalse(back.layers.get(2).visible);
        assertEquals(1, back.current);
        assertEquals(0x80, Color.alpha(back.layers.get(0).bitmap.getPixel(10, 10)), 2);
        // Too big for this phone: made smaller on the way in.
        Painting small = Painting.readOra(new ByteArrayInputStream(out.toByteArray()), 60);
        assertEquals(60, small.width);
        assertEquals(40, small.height);

        // Undo of layer changes: new, merge, delete, move.
        Painting u = new Painting(50, 50);
        u.addLayer("A");
        u.newLayer();
        u.layer().bitmap.eraseColor(0xFF00FF00);
        u.mergeDown();
        assertEquals(1, u.layers.size());
        assertEquals(0xFF00FF00, u.layer().bitmap.getPixel(5, 5));
        u.undo();
        assertEquals(2, u.layers.size());
        assertEquals(0, u.layers.get(0).bitmap.getPixel(5, 5));
        u.removeLayer();
        assertEquals(1, u.layers.size());
        u.undo();
        assertEquals(2, u.layers.size());
        u.current = 1;
        assertTrue(u.move(-1));
        assertEquals(0xFF00FF00, u.layers.get(0).bitmap.getPixel(5, 5));
        u.undo();
        assertEquals(0xFF00FF00, u.layers.get(1).bitmap.getPixel(5, 5));
    }

    @Test
    public void drawingsFromBeforeBecomeLayers() throws Exception {
        android.content.Context c = RuntimeEnvironment.getApplication();
        File[] old = folder().listFiles();
        if (old != null) for (File f : old) f.delete();
        folder().mkdirs();
        // A drawing saved by version 3.2: a thick red marker line across the middle.
        Sketch s = new Sketch();
        s.name = "Old one";
        s.aspect = 1.5f;
        Sketch.Mark m = new Sketch.Mark(Sketch.MARKER, 0xFFD0603F, 0.03f, false);
        m.add(0.1f, 0.5f, 1);
        m.add(0.5f, 0.5f, 1);
        m.add(0.9f, 0.5f, 1);
        s.marks.add(m);
        try (FileOutputStream out = new FileOutputStream(new File(folder(), "1234.json"))) {
            out.write(s.toJson().toString().getBytes("UTF-8"));
        }
        c.getSharedPreferences("draw", 0).edit().clear().putLong("last", 1234).commit();
        DrawActivity a = start(false);
        Painting p = a.painting();
        assertEquals("Old one", p.name);
        assertEquals(1.5f, p.aspect(), 0.01f);
        assertEquals("Ink", p.layer().name);
        assertTrue("the line is there", reddish(at(a.render(300), 0.5f, 0.5f)));
        settle();
        assertTrue(new File(folder(), "1234.ora").exists());
        assertTrue("the old file is kept, renamed", new File(folder(), "1234.json.v3.2").exists());
        assertFalse(new File(folder(), "1234.json").exists());
    }

    @Test
    public void kritaKeysPaletteAndSheets() throws Exception {
        DrawActivity a = start(true);
        PaintView v = a.canvas();
        a.usePreset("G-pen");
        v.color = 0xFF2E8BC0;
        a.key(KeyEvent.KEYCODE_X, 0);
        assertEquals(0xFFFFFFFF, v.color);
        a.key(KeyEvent.KEYCODE_X, 0);
        assertEquals(0xFF2E8BC0, v.color);
        a.key(KeyEvent.KEYCODE_D, 0);
        assertEquals(0xFF000000, v.color);
        float size = v.size;
        a.key(KeyEvent.KEYCODE_RIGHT_BRACKET, 0);
        assertTrue(v.size > size);
        a.key(KeyEvent.KEYCODE_E, 0);
        assertTrue(v.eraser);
        a.key(KeyEvent.KEYCODE_E, 0);
        assertFalse(v.eraser);
        a.usePreset("Pencil, HB");
        a.key(KeyEvent.KEYCODE_SLASH, 0);
        assertEquals("G-pen", a.presetName());
        a.key(KeyEvent.KEYCODE_INSERT, 0);
        a.key(KeyEvent.KEYCODE_INSERT, 0);
        assertEquals(3, a.painting().layers.size());
        a.key(KeyEvent.KEYCODE_E, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON);
        assertEquals(2, a.painting().layers.size());
        a.key(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON);
        assertEquals(3, a.painting().layers.size());
        a.key(KeyEvent.KEYCODE_M, 0);
        assertTrue(v.mirrored());
        a.key(KeyEvent.KEYCODE_6, 0);
        assertEquals(15, v.rotation(), 0.01f);
        a.key(KeyEvent.KEYCODE_2, 0);
        assertFalse(v.mirrored());
        assertEquals(0, v.rotation(), 0.01f);

        // Something to look at in the pictures.
        a.usePreset("Watercolour");
        v.color = 0xFF4F86B8;
        v.size = a.painting().width * 0.12f;
        v.strokeThrough(0.15f, 0.3f, 0.4f, 0.35f, 0.6f, 0.3f, 0.85f, 0.4f);
        a.usePreset("Chalk");
        v.color = 0xFFE3A857;
        v.size = a.painting().width * 0.06f;
        v.strokeThrough(0.1f, 0.8f, 0.4f, 0.75f, 0.6f, 0.85f, 0.9f, 0.78f);
        a.usePreset("G-pen");
        v.color = 0xFF1C1512;
        v.size = a.painting().width * 0.015f;
        v.strokeThrough(0.1f, 0.6f, 0.3f, 0.55f, 0.5f, 0.65f, 0.7f, 0.55f, 0.9f, 0.6f);
        idle();
        CalendarTest.shot(a, "draw-painted");
        a.palette();
        idle();
        assertTrue(a.paletteOpen());
        CalendarTest.shot(a, "draw-palette");
        a.runOnUiThread(a::onBackPressed);
        idle();
        assertFalse(a.paletteOpen());
        a.key(KeyEvent.KEYCODE_F6, 0);
        idle();
        CalendarTest.shot(a, "draw-brushes-sheet");
        a.runOnUiThread(a::onBackPressed);
        idle();
        a.key(KeyEvent.KEYCODE_F3, 0);
        idle();
        CalendarTest.shot(a, "draw-layer-settings");
        a.runOnUiThread(a::onBackPressed);
        idle();
        idle();
        CalendarTest.shot(a, "draw-layers");
    }

    private static void save(Bitmap b, String name) throws Exception {
        File dir = new File("build/screenshots");
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
