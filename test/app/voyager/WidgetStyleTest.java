package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAppWidgetManager;

import java.io.File;
import java.io.FileOutputStream;

/** Each widget's own look: colour, see-through, texture, effects, text colour and stickers. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w412dp-h915dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WidgetStyleTest {

    private static View shown(Context c, int id) {
        AppWidgetHostView host = new AppWidgetHostView(c);
        View v = Widgets.last.get(id).apply(c, host);
        host.addView(v);
        return v;
    }

    private static Bitmap draw(View v, int wDp, int hDp, int wallpaper) {
        float d = RuntimeEnvironment.getApplication().getResources().getDisplayMetrics().density;
        int w = Math.round(wDp * d), h = Math.round(hDp * d);
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(wallpaper);
        v.draw(c);
        return b;
    }

    private static void save(Bitmap b, String name) throws Exception {
        File dir = new File("build/screenshots");
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private static void idle() {
        // Frames come with time: let a few pass, so layouts settle.
        for (int i = 0; i < 4; i++) shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(40));
    }

    @Test
    public void aLookIsKeptAsWritten() {
        WidgetStyle s = new WidgetStyle();
        s.color = 0xFFF4A3B5;
        s.opacity = 40;
        s.texture = WidgetStyle.DOTS;
        s.effects = WidgetStyle.GLOW | WidgetStyle.SHEEN;
        s.ink = WidgetStyle.INK_DARK;
        s.accent = 0xFF3B2A5C;
        s.stickers.add(new WidgetStyle.Placed("pack:1f98a", 0.2f, 0.7f, 0.4f, 15));
        WidgetStyle back = WidgetStyle.fromJson(s.toJson());
        assertNotNull(back);
        assertEquals(s.toJson(), back.toJson());
        assertEquals(1, back.stickers.size());
        assertEquals(15f, back.stickers.get(0).angle, 0.001f);
        // Broken or old saves fall back to the usual look.
        assertNotNull(WidgetStyle.fromJson("{\"opacity\": 400}"));
        assertEquals(100, WidgetStyle.fromJson("{\"opacity\": 400}").opacity);
    }

    @Test
    public void everyTextureAndEffectDraws() {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetStyle plain = new WidgetStyle();
        plain.effects = 0;
        int[] base = pixels(plain.background(c, 200, 160, 24));
        for (int t = 0; t < WidgetStyle.TEXTURES.length - 1; t++) {
            WidgetStyle s = new WidgetStyle();
            s.effects = 0;
            s.texture = t;
            int[] px = pixels(s.background(c, 200, 160, 24));
            if (t != WidgetStyle.SMOOTH) assertTrue(WidgetStyle.TEXTURES[t] + " shows", differ(base, px) > 0.02f);
        }
        for (int e = 0; e < WidgetStyle.EFFECTS.length; e++) {
            WidgetStyle s = new WidgetStyle();
            s.effects = 1 << e;
            assertTrue(WidgetStyle.EFFECTS[e] + " shows", differ(base, pixels(s.background(c, 200, 160, 24))) > 0.02f);
        }
        // See-through: the corners are cut round, and a clear widget lets the wallpaper through.
        WidgetStyle clear = new WidgetStyle();
        clear.opacity = 10;
        Bitmap b = clear.background(c, 200, 160, 24);
        assertEquals(0, Color.alpha(b.getPixel(0, 0)));
        assertTrue(Color.alpha(b.getPixel(100, 80)) < 60);
        // Light colours get dark text, by themselves.
        WidgetStyle light = new WidgetStyle();
        light.color = 0xFFF6EFE6;
        assertTrue(light.darkInk());
        light.opacity = 20;
        assertTrue("on the wallpaper, light text", !light.darkInk());
    }

    private static int[] pixels(Bitmap b) {
        int[] px = new int[b.getWidth() * b.getHeight()];
        b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        return px;
    }

    private static float differ(int[] a, int[] b) {
        int n = 0;
        for (int i = 0; i < a.length; i++) {
            int d = Math.abs(Color.red(a[i]) - Color.red(b[i])) + Math.abs(Color.green(a[i]) - Color.green(b[i]))
                    + Math.abs(Color.blue(a[i]) - Color.blue(b[i])) + Math.abs(Color.alpha(a[i]) - Color.alpha(b[i]));
            if (d > 6) n++;
        }
        return n / (float) a.length;
    }

    @Test
    public void widgetsWearTheirLook() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        ShadowAppWidgetManager sm = shadowOf(m);
        String fox = Stickers.search(c, "fox").get(0).id;
        String star = Stickers.search(c, "glowing star").get(0).id;

        int notes = sm.createWidget(NotesWidget.class, R.layout.widget_notes);
        WidgetStyle paper = new WidgetStyle();
        paper.color = 0xFFF6EFE6;
        paper.opacity = 100;
        paper.texture = WidgetStyle.PAPER;
        paper.effects = WidgetStyle.SHADOW;
        paper.stickers.add(new WidgetStyle.Placed(fox, 0.84f, 0.80f, 0.34f, -12));
        paper.save(c, notes);
        Widgets.refreshAll(c);
        View n = shown(c, notes);
        TextView heading = n.findViewById(R.id.heading);
        assertTrue("dark text on paper", Theme.lightness(heading.getCurrentTextColor()) < 0.3f);
        ImageView deco = n.findViewById(R.id.style_deco);
        assertEquals(View.VISIBLE, deco.getVisibility());
        assertTrue(deco.getDrawable() instanceof BitmapDrawable);
        Bitmap nb = draw(n, 260, 240, 0xFF3A5A7A);
        assertTrue("light card", Theme.lightness(nb.getPixel(nb.getWidth() / 3, nb.getHeight() / 2)) > 0.7f);
        save(nb, "widget-style-paper");

        int agenda = sm.createWidget(AgendaWidget.class, R.layout.widget_agenda);
        WidgetStyle night = new WidgetStyle();
        night.color = 0xFF1D2A44;
        night.texture = WidgetStyle.STARS;
        night.effects = WidgetStyle.AURORA | WidgetStyle.GLOW;
        night.accent = 0xFF9BD1E5;
        night.stickers.add(new WidgetStyle.Placed(star, 0.86f, 0.22f, 0.26f, 10));
        night.save(c, agenda);
        int month = sm.createWidget(MonthWidget.class, R.layout.widget_month);
        WidgetStyle glass = new WidgetStyle();
        glass.color = 0xFFFFFFFF;
        glass.opacity = 18;
        glass.texture = WidgetStyle.FROSTED;
        glass.effects = WidgetStyle.SHEEN | WidgetStyle.OUTLINE;
        glass.save(c, month);
        int files = sm.createWidget(FilesWidget.class, R.layout.widget_files);
        WidgetStyle pink = new WidgetStyle();
        pink.color = 0xFFF4A3B5;
        pink.texture = WidgetStyle.DOTS;
        pink.effects = WidgetStyle.GRADIENT | WidgetStyle.SHEEN;
        pink.save(c, files);
        Widgets.refreshAll(c);

        View a = shown(c, agenda);
        TextView weekday = a.findViewById(R.id.weekday);
        assertEquals(0xFF9BD1E5, weekday.getCurrentTextColor());
        save(draw(a, 300, 240, 0xFF3A5A7A), "widget-style-night");
        View mo = shown(c, month);
        TextView mt = mo.findViewById(R.id.month_title);
        assertTrue("light text on clear glass", Theme.lightness(mt.getCurrentTextColor()) > 0.8f);
        save(draw(mo, 300, 300, 0xFF7A5A3A), "widget-style-glass");
        View f = shown(c, files);
        save(draw(f, 320, 300, 0xFF3A5A7A), "widget-style-dots");

        // Removing a widget forgets its look.
        new NotesWidget().onDeleted(c, new int[] {notes});
        assertEquals(WidgetStyle.COLORS[0], WidgetStyle.load(c, notes).color);
    }

    @Test
    public void chooseALookAndPlaceStickers() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int id = shadowOf(m).createWidget(NotesWidget.class, R.layout.widget_notes);
        Intent open = new Intent(c, WidgetStyleActivity.class).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        ActivityController<WidgetStyleActivity> ctl = Robolectric.buildActivity(WidgetStyleActivity.class, open).setup();
        WidgetStyleActivity a = ctl.get();
        idle();
        // Added from the home screen: the widget stays even if you leave straight away.
        assertEquals(Activity.RESULT_OK, shadowOf(a).getResultCode());
        assertEquals(id, shadowOf(a).getResultIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1));

        // Pick the texture and colour through the screen itself.
        View paper = find(a.getWindow().getDecorView(), "Paper");
        assertNotNull(paper);
        paper.performClick();
        View pink = find(a.getWindow().getDecorView(), String.format("Colour #%06X", 0xF4A3B5));
        assertNotNull(pink);
        pink.performClick();
        assertEquals(WidgetStyle.PAPER, a.styleForTest().texture);
        assertEquals(0xFFF4A3B5, a.styleForTest().color);
        // Saved straight away.
        assertEquals(WidgetStyle.PAPER, WidgetStyle.load(c, id).texture);

        String fox = Stickers.search(c, "fox").get(0).id;
        a.addSticker(fox);
        idle();
        assertEquals(0, a.selectedForTest());
        WidgetStyleActivity.Stage stage = a.stageForTest();
        assertTrue("stage laid out", stage.getWidth() > 0);
        WidgetStyle.Placed p = a.styleForTest().stickers.get(0);
        float sx = p.x * stage.getWidth(), sy = p.y * stage.getHeight();
        // Drag it to the middle: it snaps there.
        float tx = stage.getWidth() / 2f + 3, ty = stage.getHeight() / 2f - 2;
        touch(stage, MotionEvent.ACTION_DOWN, sx, sy);
        touch(stage, MotionEvent.ACTION_MOVE, (sx + tx) / 2, (sy + ty) / 2);
        touch(stage, MotionEvent.ACTION_MOVE, tx, ty);
        touch(stage, MotionEvent.ACTION_UP, tx, ty);
        assertEquals(0.5f, p.x, 0.001f);
        assertEquals(0.5f, p.y, 0.001f);
        // Its handle makes it bigger and turns it.
        float before = p.size;
        float[] h = stage.handleAt();
        touch(stage, MotionEvent.ACTION_DOWN, h[0], h[1]);
        float cx = stage.getWidth() / 2f, cy = stage.getHeight() / 2f;
        float hx = cx + (h[0] - cx) * 1.4f, hy = cy + (h[1] - cy) * 1.4f;
        touch(stage, MotionEvent.ACTION_MOVE, hx, hy);
        touch(stage, MotionEvent.ACTION_UP, hx, hy);
        assertTrue("bigger: " + p.size, p.size > before * 1.25f);
        // Tap on empty space: nothing chosen.
        touch(stage, MotionEvent.ACTION_DOWN, 4, 4);
        touch(stage, MotionEvent.ACTION_UP, 4, 4);
        assertEquals(-1, a.selectedForTest());
        a.addSticker(Stickers.search(c, "glowing star").get(0).id);
        idle();
        HomeLayoutTest.shot(a, "widget-style");

        ctl.pause();
        WidgetStyle kept = WidgetStyle.load(c, id);
        assertEquals(2, kept.stickers.size());
        assertEquals(0.5f, kept.stickers.get(0).x, 0.001f);
        View onHome = shown(c, id);
        assertEquals(View.VISIBLE, onHome.findViewById(R.id.style_deco).getVisibility());
        ctl.stop().destroy();
    }

    @Test
    @Config(qualifiers = "w1504dp-h1000dp-land-xhdpi")
    public void onATabletTheWidgetSitsBesideTheChoices() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        int id = shadowOf(AppWidgetManager.getInstance(c)).createWidget(AgendaWidget.class, R.layout.widget_agenda);
        WidgetStyle s = new WidgetStyle();
        s.color = 0xFF23382B;
        s.texture = WidgetStyle.LINEN;
        s.effects = WidgetStyle.GRADIENT | WidgetStyle.GLOW;
        s.save(c, id);
        ActivityController<WidgetStyleActivity> ctl = Robolectric.buildActivity(WidgetStyleActivity.class,
                new Intent(c, WidgetStyleActivity.class).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)).setup();
        WidgetStyleActivity a = ctl.get();
        idle();
        int[] at = new int[2];
        a.previewForTest().getLocationOnScreen(at);
        int width = a.getResources().getDisplayMetrics().widthPixels;
        assertTrue("drawn", a.previewForTest().getWidth() > 0);
        assertTrue("on the left", at[0] + a.previewForTest().getWidth() / 2 < width / 2);
        HomeLayoutTest.shot(a, "pad8-widget-style");
        ctl.pause().stop().destroy();
    }

    private static void touch(View v, int action, float x, float y) {
        long t = SystemClock.uptimeMillis();
        MotionEvent e = MotionEvent.obtain(t, t, action, x, y, 0);
        v.dispatchTouchEvent(e);
        e.recycle();
    }

    private static View find(View v, String description) {
        if (description.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())) return v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = find(g.getChildAt(i), description);
                if (f != null) return f;
            }
        }
        return null;
    }
}
