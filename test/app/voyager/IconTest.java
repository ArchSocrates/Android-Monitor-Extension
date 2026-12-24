package app.voyager;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Draws the app icon (the Voyager silhouette on black) and every line icon, and saves them to
 * build/screenshots/ to look at. Checks the silhouette has ink and stays inside the adaptive
 * icon's safe circle, so launchers that mask it round do not cut the spacecraft off.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class IconTest {
    @Test
    public void appIconIsTheSpacecraftOnBlack() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Drawable d = c.getDrawable(R.drawable.voyager_silhouette);
        assertNotNull(d);
        int size = 432;
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        canvas.drawColor(Color.BLACK);
        d.setBounds(0, 0, size, size);
        d.draw(canvas);
        save(b, "icon");

        int ink = 0, outside = 0;
        double safe = size * 33.0 / 108;   // the 66-unit safe zone of a 108-unit adaptive icon
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            if (Color.red(b.getPixel(x, y)) < 120) continue;
            ink++;
            if (Math.hypot(x - size / 2.0, y - size / 2.0) > safe + 0.5 * size / 108 * 18) outside++;
        }
        assertTrue("silhouette drawn: " + ink, ink > size * size / 40);
        assertTrue("silhouette inside the visible circle: " + outside, outside < ink / 50);
    }

    @Test
    public void lineIconsDraw() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        int cell = 120, cols = 7;
        int[] types = new int[GlyphIcon.COUNT];
        for (int i = 0; i < types.length; i++) types[i] = i;
        Bitmap sheet = Bitmap.createBitmap(cols * cell, (types.length + cols - 1) / cols * cell, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sheet);
        canvas.drawColor(0xFF1C1512);
        for (int i = 0; i < types.length; i++) {
            GlyphIcon g = new GlyphIcon(c, types[i], false, 1f);
            g.measure(android.view.View.MeasureSpec.makeMeasureSpec(cell, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(cell, android.view.View.MeasureSpec.EXACTLY));
            g.layout(0, 0, cell, cell);
            canvas.save();
            canvas.translate(i % cols * cell, i / cols * cell);
            g.draw(canvas);
            canvas.restore();
        }
        save(sheet, "line-icons");
    }

    static void save(Bitmap b, String name) throws Exception {
        File dir = new File("build/screenshots");
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
