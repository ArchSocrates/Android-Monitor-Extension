package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextClock;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;

/** The widget maker: designs, the editor's handles and snapping, undo, and the widget that shows a design. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w412dp-h915dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WidgetMakerTest {

    private static void idle() {
        for (int i = 0; i < 4; i++) shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(40));
    }

    private static void save(Bitmap b, String name) throws Exception {
        File dir = new File("build/screenshots");
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private static void touch(View v, int action, float x, float y) {
        long t = SystemClock.uptimeMillis();
        MotionEvent e = MotionEvent.obtain(t, t, action, x, y, 0);
        v.dispatchTouchEvent(e);
        e.recycle();
    }

    private static void drag(View v, float x0, float y0, float x1, float y1) {
        touch(v, MotionEvent.ACTION_DOWN, x0, y0);
        for (int i = 1; i <= 4; i++) touch(v, MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * i / 4, y0 + (y1 - y0) * i / 4);
        touch(v, MotionEvent.ACTION_UP, x1, y1);
    }

    @Test
    public void designsAreKept() {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        for (int i = 0; i < WidgetDesign.TEMPLATES.length; i++) {
            WidgetDesign d = WidgetDesign.template(c, i);
            WidgetDesign back = WidgetDesign.fromJson(d.toJson());
            assertNotNull(back);
            assertEquals(d.toJson(), back.toJson());
            Bitmap b = d.thumbnail(c, 300);
            assertEquals(Math.round(300 * d.aspect()), b.getHeight());
        }
        WidgetDesign d = WidgetDesign.template(c, 5);
        assertTrue("stickers found for the board", d.elements.size() >= 3);
        d.save(c);
        assertEquals(d.name, WidgetDesign.load(c, d.id).name);
        assertEquals(1, WidgetDesign.all(c).size());
        d.delete(c);
        assertNull(WidgetDesign.load(c, d.id));
        assertNull(WidgetDesign.fromJson("not json"));
    }

    @Test
    public void templatesLookTheirPart() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        int w = 520;
        int total = 0;
        Bitmap[] all = new Bitmap[WidgetDesign.TEMPLATES.length];
        for (int i = 0; i < all.length; i++) {
            all[i] = WidgetDesign.template(c, i).thumbnail(c, w);
            total += all[i].getHeight() + 20;
        }
        Bitmap sheet = Bitmap.createBitmap(w + 40, total + 20, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(sheet);
        cv.drawColor(0xFF3A5A7A);
        int y = 20;
        for (Bitmap b : all) {
            cv.drawBitmap(b, 20, y, null);
            y += b.getHeight() + 20;
        }
        save(sheet, "widget-maker-templates");
    }

    @Test
    public void makeAWidgetLikeInADesignApp() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetDesign start = WidgetDesign.template(c, 0);
        start.style.color = 0xFF1D2A44;
        start.sizeKind = 1;
        start.save(c);
        ActivityController<DesignEditorActivity> ctl = Robolectric.buildActivity(DesignEditorActivity.class,
                new Intent(c, DesignEditorActivity.class).putExtra(DesignEditorActivity.DESIGN, start.id)).setup();
        DesignEditorActivity a = ctl.get();
        idle();
        DesignEditorActivity.DesignCanvas board = a.board;
        assertTrue(board.getWidth() > 0);

        // Text, added and written.
        a.add(WidgetDesign.TEXT);
        a.design.elements.get(0).text = "Hello there";
        a.commit();
        a.closeSheet();
        WidgetDesign.Element text = a.design.elements.get(0);
        assertEquals(0, board.selected);
        // Drag it towards the middle: it snaps there.
        board.invalidate();
        board.draw(new Canvas(Bitmap.createBitmap(board.getWidth(), board.getHeight(), Bitmap.Config.ARGB_8888)));
        float sx = board.ox + text.x * board.dw, sy = board.oy + text.y * board.dh;
        float tx = board.ox + board.dw * 0.5f + 4, ty = board.oy + board.dh * 0.3f;
        drag(board, sx, sy, tx, ty);
        assertEquals("snapped to the middle", 0.5f, text.x, 0.001f);
        assertEquals(0.3f, text.y, 0.03f);
        float yAfterDrag = text.y;

        // The corner handle makes it bigger.
        float before = text.size;
        float[] h = board.cornerOnScreen();
        float cx = board.ox + text.x * board.dw, cy = board.oy + text.y * board.dh;
        drag(board, h[0], h[1], cx + (h[0] - cx) * 1.5f, cy + (h[1] - cy) * 1.5f);
        assertTrue("bigger: " + text.size, text.size > before * 1.3f);

        // Undo twice: the size, then the place, come back. Redo does it again.
        a.undo();
        assertEquals(before, a.design.elements.get(0).size, 0.0001f);
        a.undo();
        assertTrue(Math.abs(a.design.elements.get(0).y - yAfterDrag) > 0.01f);
        a.redo();
        assertEquals(yAfterDrag, a.design.elements.get(0).y, 0.0001f);

        // A clock, a shape and a sticker; the shape goes behind.
        a.select(-1);
        a.add(WidgetDesign.CLOCK);
        a.add(WidgetDesign.SHAPE);
        WidgetDesign.Element shape = a.design.elements.get(2);
        shape.x = 0.5f;
        shape.y = 0.62f;
        shape.w = 0.9f;
        shape.h = 0.16f;
        shape.shape = 2;
        shape.color = 0x40FFFFFF;
        a.commit();
        View backward = HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Backward");
        assertNotNull(backward);
        backward.performClick();
        backward = HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Backward");
        backward.performClick();
        assertEquals(WidgetDesign.SHAPE, a.design.elements.get(0).type);
        WidgetDesign.Element clock = a.design.elements.get(2);
        assertEquals(WidgetDesign.CLOCK, clock.type);
        clock.y = 0.62f;
        clock.size = 0.1f;
        a.addSticker(Stickers.search(c, "rocket").get(0).id);
        WidgetDesign.Element rocket = a.design.elements.get(3);
        rocket.x = 0.86f;
        rocket.y = 0.3f;
        rocket.angle = 20;
        a.commit();
        idle();
        HomeLayoutTest.shot(a, "widget-maker-editor");

        // Tap on nothing: the tools to add come back.
        touch(board, MotionEvent.ACTION_DOWN, 2, 2);
        touch(board, MotionEvent.ACTION_UP, 2, 2);
        assertEquals(-1, board.selected);
        assertNotNull(HomeLayoutTestShim.find(a.getWindow().getDecorView(), "＋ Sticker"));

        // Kept on leaving.
        ctl.pause();
        WidgetDesign kept = WidgetDesign.load(c, start.id);
        assertEquals(4, kept.elements.size());
        assertEquals(Activity.RESULT_OK, shadowOf(a).getResultCode());
        ctl.stop().destroy();
    }

    @Test
    public void yourDesignOnTheHomeScreen() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int id = shadowOf(m).createWidget(CustomWidget.class, R.layout.widget_custom);
        // Without a design: an invitation.
        assertNotNull(Widgets.last.get(id));

        WidgetDesign d = WidgetDesign.template(c, 1);
        d.save(c);
        CustomWidget.assign(c, id, d.id);
        AppWidgetHostView host = new AppWidgetHostView(c);
        View v = Widgets.last.get(id).apply(c, host);
        host.addView(v);
        float dens = c.getResources().getDisplayMetrics().density;
        int w = Math.round(250 * dens), hh = Math.round(125 * dens);
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(hh, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, hh);
        // The clock keeps time by itself, in its font, where it was put.
        TextClock clock = v.findViewById(R.id.clock_1_0);
        assertEquals(View.VISIBLE, clock.getVisibility());
        assertEquals("h:mm", clock.getFormat12Hour().toString());
        assertTrue(clock.getPaddingTop() > 0);
        assertTrue("laid out across the widget, not far off to one side", clock.getLayout().getWidth() < w);
        TextClock date = v.findViewById(R.id.clock_0_0);
        assertEquals(View.VISIBLE, date.getVisibility());
        assertEquals("EEEE d MMMM", date.getFormat12Hour().toString());
        // Places to tap: the clock opens Voyager, the date the calendar.
        View z0 = v.findViewById(R.id.zone_0), z1 = v.findViewById(R.id.zone_1);
        assertEquals(View.VISIBLE, z0.getVisibility());
        assertEquals(View.VISIBLE, z1.getVisibility());
        assertTrue(z0.getWidth() > 0 && z0.getHeight() > 0);
        assertTrue(z0.hasOnClickListeners());
        Bitmap b = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        cv.drawColor(0xFF3A5A7A);
        v.draw(cv);
        save(b, "widget-custom");

        // Changing the design changes the widget.
        d.elements.remove(0);
        d.save(c);
        View v2 = Widgets.last.get(id).apply(c, new AppWidgetHostView(c));
        assertEquals(View.GONE, v2.findViewById(R.id.clock_1_0).getVisibility());

        // Deleting it: the widget asks for another.
        d.delete(c);
        new CustomWidget().onDeleted(c, new int[] {id});
        assertNull(CustomWidget.designOf(c, id));
    }

    @Test
    public void aNewWidgetPicksItsDesign() {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetDesign d = WidgetDesign.template(c, 4);
        d.name = "Morning words";
        d.save(c);
        int id = shadowOf(AppWidgetManager.getInstance(c)).createWidget(CustomWidget.class, R.layout.widget_custom);
        ActivityController<WidgetMakerActivity> ctl = Robolectric.buildActivity(WidgetMakerActivity.class,
                new Intent(c, WidgetMakerActivity.class).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)).setup();
        WidgetMakerActivity a = ctl.get();
        idle();
        // Not kept until a design is chosen.
        assertEquals(Activity.RESULT_CANCELED, shadowOf(a).getResultCode());
        View card = HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Morning words");
        assertNotNull(card);
        card.performClick();
        assertEquals(Activity.RESULT_OK, shadowOf(a).getResultCode());
        assertTrue(a.isFinishing());
        assertEquals(d.id, CustomWidget.designOf(c, id));
        ctl.pause().stop().destroy();
    }

    @Test
    @Config(qualifiers = "w1504dp-h1000dp-land-xhdpi")
    public void theMakerOnATablet() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        for (int i = 1; i < 4; i++) WidgetDesign.template(c, i).save(c);
        ActivityController<WidgetMakerActivity> g = Robolectric.buildActivity(WidgetMakerActivity.class).setup();
        idle();
        HomeLayoutTest.shot(g.get(), "pad8-widget-maker");
        assertFalse(g.get().choosing());
        g.pause().stop().destroy();
        WidgetDesign d = WidgetDesign.template(c, 2);
        d.save(c);
        ActivityController<DesignEditorActivity> e = Robolectric.buildActivity(DesignEditorActivity.class,
                new Intent(c, DesignEditorActivity.class).putExtra(DesignEditorActivity.DESIGN, d.id)).setup();
        idle();
        e.get().select(3);
        idle();
        HomeLayoutTest.shot(e.get(), "pad8-widget-editor");
        assertTrue(e.get().board.dw > 1000);
        e.pause().stop().destroy();
    }

    /** Finds views by what they say, for taps. */
    static final class HomeLayoutTestShim {
        static View find(View v, String said) {
            CharSequence d = v.getContentDescription();
            if (d != null && said.contentEquals(d) && v.isShown()) return v;
            if (v instanceof android.widget.TextView && said.contentEquals(((android.widget.TextView) v).getText()) && v.isShown()) return v;
            if (v instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) {
                    View f = find(g.getChildAt(i), said);
                    if (f != null) return f;
                }
            }
            return null;
        }
    }
}
