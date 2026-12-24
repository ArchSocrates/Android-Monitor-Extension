package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Color;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;

/** Draw: every tool, the eraser, undo and redo, saving and opening again, and the screen. */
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
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
    }

    private DrawActivity start() {
        android.content.Context c = RuntimeEnvironment.getApplication();
        File folder = new File(c.getFilesDir(), "drawings");
        File[] old = folder.listFiles();
        if (old != null) for (File f : old) f.delete();
        c.getSharedPreferences("draw", 0).edit().clear().commit();
        RuntimeEnvironment.setQualifiers("w400dp-h860dp-xhdpi");
        controller = Robolectric.buildActivity(DrawActivity.class).setup();
        idle();
        return controller.get();
    }

    private static int at(Bitmap b, float fx, float fy) {
        return b.getPixel(Math.round(fx * (b.getWidth() - 1)), Math.round(fy * (b.getHeight() - 1)));
    }

    @Test
    public void drawEraseUndoSaveAndOpen() throws Exception {
        DrawActivity a = start();
        DrawView v = a.canvas();
        // A thick red line across the middle.
        v.color = 0xFFD0603F;
        v.width = DrawActivity.SIZES[4];
        a.choose(Sketch.MARKER);
        v.drawThrough(0.1f, 0.5f, 0.3f, 0.5f, 0.5f, 0.5f, 0.7f, 0.5f, 0.9f, 0.5f);
        // A filled blue box at the top left.
        v.color = 0xFF2E8BC0;
        v.fill = true;
        a.choose(Sketch.BOX);
        v.drawThrough(0.05f, 0.05f, 0.25f, 0.25f);
        // A highlighter stroke, an arrow and an oval.
        a.choose(Sketch.HIGHLIGHTER);
        v.color = 0xFFF4D03F;
        v.drawThrough(0.1f, 0.8f, 0.5f, 0.82f, 0.9f, 0.8f);
        v.fill = false;
        v.color = 0xFF1C1512;
        v.width = DrawActivity.SIZES[2];
        a.choose(Sketch.ARROW);
        v.drawThrough(0.6f, 0.15f, 0.9f, 0.3f);
        a.choose(Sketch.OVAL);
        v.drawThrough(0.35f, 0.6f, 0.65f, 0.75f);
        a.choose(Sketch.PEN);
        v.drawThrough(0.3f, 0.3f, 0.35f, 0.25f, 0.4f, 0.3f, 0.45f, 0.25f);
        idle();
        assertEquals(6, a.sketch().marks.size());
        Bitmap b = a.render(800);
        assertTrue("red line drawn", Color.red(at(b, 0.5f, 0.5f)) > 180 && Color.green(at(b, 0.5f, 0.5f)) < 140);
        assertTrue("box filled", Color.blue(at(b, 0.15f, 0.15f)) > 150 && Color.red(at(b, 0.15f, 0.15f)) < 100);
        CalendarTest.shot(a, "draw");

        // The eraser takes the ink off and shows the white page.
        a.choose(Sketch.ERASER);
        v.drawThrough(0.5f, 0.4f, 0.5f, 0.6f);
        b = a.render(800);
        assertEquals("erased to the page", 0xFFFFFFFF, at(b, 0.5f, 0.5f));
        assertTrue("the rest stays", Color.red(at(b, 0.2f, 0.5f)) > 180);
        a.doUndo();
        b = a.render(800);
        assertTrue("undo brings the ink back", Color.red(at(b, 0.5f, 0.5f)) > 180 && Color.green(at(b, 0.5f, 0.5f)) < 140);
        assertEquals(1, a.sketch().undone.size());

        // Saved to the phone, and read back the same.
        a.save();
        idle();
        controller.pause().stop().destroy();
        controller = null;
        File folder = new File(RuntimeEnvironment.getApplication().getFilesDir(), "drawings");
        File[] saved = folder.listFiles((d, n) -> n.endsWith(".json"));
        assertEquals(1, saved.length);
        Sketch back = Sketch.fromJson(new JSONObject(new String(java.nio.file.Files.readAllBytes(saved[0].toPath()), "UTF-8")));
        assertEquals(6, back.marks.size());
        assertEquals(Sketch.BOX, back.marks.get(1).tool);
        assertTrue(back.marks.get(1).fill);
        controller = Robolectric.buildActivity(DrawActivity.class).setup();
        idle();
        assertEquals("opens the last drawing", 6, controller.get().sketch().marks.size());
        assertTrue(new File(folder, saved[0].getName().replace(".json", ".png")).exists());
    }
}
