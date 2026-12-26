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
import android.graphics.RectF;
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
import java.util.List;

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

        // The corner handle makes it bigger, from the opposite corner, which stays put.
        float before = text.size;
        float[] h = board.cornerOnScreen();
        float[] o = board.handleOnScreen(0);
        drag(board, h[0], h[1], o[0] + (h[0] - o[0]) * 1.5f, o[1] + (h[1] - o[1]) * 1.5f);
        assertTrue("bigger: " + text.size, text.size > before * 1.4f);
        float[] o2 = board.handleOnScreen(0);
        assertEquals(o[0], o2[0], 3f);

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
        HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Position").performClick();
        assertTrue(a.panelOpen());
        View backward = HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Backward");
        assertNotNull(backward);
        backward.performClick();
        backward = HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Backward");
        backward.performClick();
        a.closePanel();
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
        assertNotNull(HomeLayoutTestShim.find(a.getWindow().getDecorView(), "＋ Text"));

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

    @Test
    public void pagesSizesAndOldDesigns() {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetDesign d = WidgetDesign.page(WidgetDesign.PAPER_PX[1][0], WidgetDesign.PAPER_PX[1][1], 2);
        assertFalse(d.widget);
        assertEquals(297 / 210f, d.aspect(), 0.001f);
        assertEquals("210 mm", d.inUnit(d.pageW));
        assertEquals(0, d.radius(100, 100), 0);
        WidgetDesign.Element t = new WidgetDesign.Element(WidgetDesign.TEXT);
        t.text = "Page one";
        d.elements.add(t);
        d.addPage(true);
        assertEquals(2, d.pages.size());
        assertEquals(1, d.current);
        assertEquals("a copy has the same things", "Page one", d.elements.get(0).text);
        d.elements.get(0).text = "Page two";
        d.addPage(false);
        assertEquals(0, d.elements.size());
        assertEquals(0xFFFFFFFF, d.style.color);
        d.movePage(2, 0);
        assertEquals(0, d.current);
        d.showPage(1);
        assertEquals("Page one", d.elements.get(0).text);
        d.elements.get(0).locked = true;
        d.pages.get(1).notes = "Say hello";
        WidgetDesign back = WidgetDesign.fromJson(d.toJson());
        assertEquals(d.toJson(), back.toJson());
        assertEquals(3, back.pages.size());
        assertTrue(back.pages.get(1).elements.get(0).locked);
        assertEquals("Say hello", back.pages.get(1).notes);
        back.deletePage(0);
        assertEquals(2, back.pages.size());
        back.deletePage(0);
        back.deletePage(0);
        assertEquals("one page is always kept", 1, back.pages.size());

        // A design kept before there were pages still opens.
        String old = "{\"id\":\"old\",\"name\":\"Old\",\"size\":1,\"action\":1,\"style\":{\"color\":-15000000},"
                + "\"elements\":[{\"type\":1,\"x\":0.5,\"y\":0.5}]}";
        WidgetDesign o = WidgetDesign.fromJson(old);
        assertNotNull(o);
        assertTrue(o.widget);
        assertEquals(1, o.pages.size());
        assertEquals(WidgetDesign.CLOCK, o.elements.get(0).type);
        assertEquals(-15000000, o.style.color);

        // Hidden things are left out of the picture.
        WidgetDesign w = new WidgetDesign();
        w.style.opacity = 0;
        WidgetDesign.Element s = new WidgetDesign.Element(WidgetDesign.SHAPE);
        s.w = 1;
        s.h = 1;
        s.color = 0xFFFF0000;
        s.hidden = true;
        w.elements.add(s);
        assertEquals(0, w.thumbnail(c, 40).getPixel(20, 20) >>> 24);
        s.hidden = false;
        assertEquals(0xFFFF0000, w.thumbnail(c, 40).getPixel(20, 20));
    }

    @Test
    @Config(qualifiers = "w1504dp-h1000dp-land-xhdpi")
    public void craftLikeADesignApp() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetDesign start = WidgetDesign.page(794, 1123, 2);
        start.name = "Poster";
        start.save(c);
        ActivityController<DesignEditorActivity> ctl = Robolectric.buildActivity(DesignEditorActivity.class,
                new Intent(c, DesignEditorActivity.class).putExtra(DesignEditorActivity.DESIGN, start.id)).setup();
        DesignEditorActivity a = ctl.get();
        idle();
        DesignEditorActivity.DesignCanvas board = a.board;
        board.place();
        assertTrue(board.dh > 0);
        assertEquals("a page is A4 shaped", 1123 / 794f, board.dh / board.dw, 0.01f);

        // A square, lined up with the top and the left of the page.
        a.addShape(0);
        WidgetDesign.Element sq = a.chosen();
        a.alignToPage(0);
        a.alignToPage(3);
        RectF b = a.turnedBox(sq, a.design.widthPx(), a.design.heightPx());
        assertEquals(0, b.top, 0.5f);
        assertEquals(0, b.left, 0.5f);
        a.alignToPage(4);
        assertEquals(0.5f, sq.x, 0.001f);

        // Exact size and place, in pixels.
        a.design.unit = 0;
        a.setWidth(sq, 200);
        assertEquals(200, WidgetDesign.box(a, sq, 794, 1123).width(), 0.5f);
        assertEquals("ratio kept", 200, WidgetDesign.box(a, sq, 794, 1123).height(), 0.5f);
        a.setPlace(sq, 100, 300);
        assertEquals(100, WidgetDesign.box(a, sq, 794, 1123).left, 0.5f);
        assertEquals(300, WidgetDesign.box(a, sq, 794, 1123).top, 0.5f);

        // The side handle makes it wider; the other side stays.
        idle();
        board.draw(new Canvas(Bitmap.createBitmap(board.getWidth(), board.getHeight(), Bitmap.Config.ARGB_8888)));
        float[] right = board.sideOnScreen(2), left = board.sideOnScreen(0);
        drag(board, right[0], right[1], right[0] + 80, right[1]);
        assertEquals(left[0], board.sideOnScreen(0)[0], 2f);
        assertTrue(board.sideOnScreen(2)[0] > right[0] + 70);

        // The turn button turns it a quarter, and straightens near it.
        float[] turn = board.turnOnScreen();
        float cx = board.ox + sq.x * board.dw, cy = board.oy + sq.y * board.dh;
        float r = (float) Math.hypot(turn[0] - cx, turn[1] - cy);
        drag(board, turn[0], turn[1], cx - r, cy + 2);
        assertEquals(90, sq.angle, 0.01f);

        // Locked: it stays put.
        a.toggleLock();
        assertTrue(sq.locked);
        float x0 = sq.x;
        drag(board, cx, cy, cx + 100, cy + 100);
        assertEquals(x0, sq.x, 0.0001f);
        a.toggleLock();

        // Text on top; layers move it under the square; hiding it leaves it out.
        a.addText("Big summer fair", 0.075f, 2);
        WidgetDesign.Element title = a.chosen();
        title.y = 0.12f;
        a.commit();
        assertEquals(1, a.design.elements.indexOf(title));
        a.moveLayer(1, -1);
        assertEquals(0, a.design.elements.indexOf(title));
        title.hidden = true;
        a.commit();
        assertTrue("hidden things cannot be touched", board.hit(title.x * board.dw, title.y * board.dh) != a.design.elements.indexOf(title));
        title.hidden = false;
        a.moveLayer(0, 1);
        a.commit();

        // Pages: another, a copy, and the grid.
        a.addPage(false);
        assertEquals(2, a.design.pages.size());
        assertEquals(1, a.design.current);
        a.addText("Page two", 0.06f, 0);
        a.goToPage(0);
        assertEquals(2, a.design.elements.size());
        a.showGrid();
        idle();
        assertTrue(a.gridShown());
        assertNotNull(HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Page 2"));
        HomeLayoutTest.shot(a, "pad8-craft-pages");
        HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Page 1").performClick();
        assertFalse(a.gridShown());

        // Zoom: twice as big.
        float before = board.dw;
        a.setZoom(2);
        board.place();
        assertEquals(before * 2, board.dw, 1f);
        a.setZoom(1);

        // Undo comes back to the same page.
        a.undo();
        assertEquals(0, a.design.current);

        // The Position panel, open beside the page.
        // (Undo made a fresh copy of the design: the square is first on page 1.)
        assertEquals(WidgetDesign.SHAPE, a.design.elements.get(0).type);
        a.select(0);
        HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Position").performClick();
        idle();
        assertEquals("Position", a.panelShowing());
        assertNotNull(HomeLayoutTestShim.find(a.getWindow().getDecorView(), "To front"));
        HomeLayoutTest.shot(a, "pad8-craft-position");
        HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Layers").performClick();
        idle();
        assertNotNull(HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Background layer"));
        HomeLayoutTest.shot(a, "pad8-craft-layers");
        a.closePanel();
        idle();
        HomeLayoutTest.shot(a, "pad8-craft-editor");

        // Full screen: the page alone.
        a.present(true);
        idle();
        assertEquals(-1, board.selected);
        HomeLayoutTest.shot(a, "pad8-craft-present");
        a.present(false);
        ctl.pause().stop().destroy();
        WidgetDesign kept = WidgetDesign.load(c, start.id);
        assertEquals(2, kept.pages.size());
    }

    @Test
    public void craftStartsDesigns() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetDesign.page(794, 1123, 2).save(c);
        WidgetDesign.template(c, 1).save(c);
        ActivityController<WidgetMakerActivity> g = Robolectric.buildActivity(WidgetMakerActivity.class).setup();
        WidgetMakerActivity a = g.get();
        idle();
        assertNotNull(HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Custom size"));
        assertNotNull(HomeLayoutTestShim.find(a.getWindow().getDecorView(), "A4"));
        assertNotNull(HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Untitled design"));
        HomeLayoutTest.shot(a, "craft-home");
        a.openSheet(a.createPage());
        idle();
        HomeLayoutTest.shot(a, "craft-create");
        a.closeSheet();
        HomeLayoutTestShim.find(a.getWindow().getDecorView(), "A4").performClick();
        Intent next = shadowOf(a).getNextStartedActivity();
        assertNotNull(next);
        WidgetDesign made = WidgetDesign.load(c, next.getStringExtra(DesignEditorActivity.DESIGN));
        assertFalse(made.widget);
        assertEquals(793.7f, made.pageW, 0.1f);
        g.pause().stop().destroy();

        // The widget maker shows only widgets.
        ActivityController<WidgetMakerActivity> w = Robolectric.buildActivity(WidgetMakerActivity.class,
                new Intent(c, WidgetMakerActivity.class).putExtra(WidgetMakerActivity.WIDGETS, true)).setup();
        idle();
        assertNull(HomeLayoutTestShim.find(w.get().getWindow().getDecorView(), "Custom size"));
        assertNull(HomeLayoutTestShim.find(w.get().getWindow().getDecorView(), "Untitled design"));
        w.pause().stop().destroy();
    }

    @Test
    public void everyShapeDraws() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        int n = WidgetDesign.SHAPES.length, cols = 6, cell = 160;
        Bitmap sheet = Bitmap.createBitmap(cols * cell, ((n + cols - 1) / cols) * cell, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(sheet);
        cv.drawColor(0xFF2A2420);
        for (int i = 0; i < n; i++) {
            WidgetDesign.Element e = new WidgetDesign.Element(WidgetDesign.SHAPE);
            e.shape = i;
            e.color = 0xFFE3A857;
            e.strokeStyle = i % 3 == 0 ? 1 : 0;
            e.stroke = 0xFFFFFFFF;
            e.strokeW = 0.02f;
            float x = (i % cols) * cell, y = (i / cols) * cell;
            RectF b = i == WidgetDesign.LINE ? new RectF(x + 20, y + cell / 2f - 4, x + cell - 20, y + cell / 2f + 4) : new RectF(x + 24, y + 24, x + cell - 24, y + cell - 24);
            WidgetDesign.drawShape(cv, e, b, 400, 0, 0);
            // Each one puts something down in its cell.
            int painted = 0;
            for (int yy = (int) y; yy < y + cell; yy += 4) for (int xx = (int) x; xx < x + cell; xx += 4) if (sheet.getPixel(xx, yy) != 0xFF2A2420) painted++;
            assertTrue(WidgetDesign.SHAPES[i] + " drew", painted > 20);
        }
        save(sheet, "craft-shapes");
        // A ring is empty in the middle; a square is not.
        Bitmap one = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        WidgetDesign.Element ring = new WidgetDesign.Element(WidgetDesign.SHAPE);
        ring.shape = WidgetDesign.RING;
        ring.color = 0xFFFF0000;
        WidgetDesign.drawShape(new Canvas(one), ring, new RectF(0, 0, 100, 100), 100, 0, 0);
        assertEquals(0, one.getPixel(50, 50) >>> 24);
        assertEquals(0xFFFF0000, one.getPixel(50, 5));
    }

    @Test
    public void bordersLinesAndSides() {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        // No fill, a solid border: empty inside, the border's colour at the edge.
        Bitmap b = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        WidgetDesign.Element sq = new WidgetDesign.Element(WidgetDesign.SHAPE);
        sq.shape = WidgetDesign.SQUARE;
        sq.color = 0x00FFFFFF;
        sq.strokeStyle = 1;
        sq.stroke = 0xFF0000FF;
        sq.strokeW = 0.08f;
        WidgetDesign.drawShape(new Canvas(b), sq, new RectF(10, 10, 90, 90), 100, 0, 0);
        assertEquals(0, b.getPixel(50, 50) >>> 24);
        assertEquals(0xFF0000FF, b.getPixel(50, 10));
        // Kept, with all the new settings.
        sq.round = 0.4f;
        sq.sides = 7;
        WidgetDesign.Element back = WidgetDesign.Element.fromJson(sq.toJsonForTest());
        assertEquals(0.4f, back.round, 0.0001f);
        assertEquals(7, back.sides);
        assertEquals(0xFF0000FF, back.stroke);
        assertEquals(0x00FFFFFF, back.color);

        // A dashed line has gaps; a solid one has none.
        WidgetDesign.Element line = new WidgetDesign.Element(WidgetDesign.SHAPE);
        line.shape = WidgetDesign.LINE;
        line.color = 0xFF000000;
        line.strokeStyle = 2;
        Bitmap l = Bitmap.createBitmap(200, 20, Bitmap.Config.ARGB_8888);
        WidgetDesign.drawShape(new Canvas(l), line, new RectF(0, 8, 200, 12), 200, 0, 0);
        int gaps = 0;
        for (int x = 10; x < 190; x++) if ((l.getPixel(x, 10) >>> 24) == 0) gaps++;
        assertTrue("dashes leave gaps", gaps > 20);
        line.strokeStyle = 1;
        l.eraseColor(0);
        WidgetDesign.drawShape(new Canvas(l), line, new RectF(0, 8, 200, 12), 200, 0, 0);
        for (int x = 10; x < 190; x++) assertTrue((l.getPixel(x, 10) >>> 24) > 0);
        // An arrowhead is wider than the line.
        line.ends = 1;
        l.eraseColor(0);
        WidgetDesign.drawShape(new Canvas(l), line, new RectF(0, 8, 200, 12), 200, 0, 0);
        assertTrue((l.getPixel(195, 5) >>> 24) > 0 || (l.getPixel(190, 5) >>> 24) > 0);

        // More sides: a polygon of 3 and one of 10 are different shapes.
        WidgetDesign.Element p = new WidgetDesign.Element(WidgetDesign.SHAPE);
        p.shape = WidgetDesign.POLYGON;
        p.sides = 3;
        Bitmap t3 = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        WidgetDesign.drawShape(new Canvas(t3), p, new RectF(0, 0, 100, 100), 100, 0, 0);
        p.sides = 10;
        Bitmap t10 = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        WidgetDesign.drawShape(new Canvas(t10), p, new RectF(0, 0, 100, 100), 100, 0, 0);
        assertEquals("a triangle's top corners are empty", 0, t3.getPixel(15, 20) >>> 24);
        assertTrue("a ten-sided one fills them more", (t10.getPixel(15, 20) >>> 24) > 0 || (t10.getPixel(20, 25) >>> 24) > 0);
    }

    @Test
    public void textStyles() {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetDesign.Element t = new WidgetDesign.Element(WidgetDesign.TEXT);
        t.text = "milk\neggs\n\nbread";
        t.w = 0.9f;
        t.size = 0.05f;
        t.align = 0;
        t.list = 2;
        assertEquals("1.  milk\n2.  eggs\n\n3.  bread", WidgetDesign.styled(t.text, t));
        t.list = 1;
        assertTrue(WidgetDesign.styled(t.text, t).startsWith("•  milk"));
        t.list = 0;
        t.textCase = 1;
        assertEquals("MILK\nEGGS\n\nBREAD", WidgetDesign.styled(t.text, t));
        t.textCase = 3;
        t.text = "big summer fair";
        assertEquals("Big Summer Fair", WidgetDesign.styled(t.text, t));
        t.textCase = 0;
        float plain = WidgetDesign.textPaint(t, 400).measureText("Big summer fair");
        t.letter = 0.2f;
        assertTrue("letters further apart", WidgetDesign.textPaint(t, 400).measureText("Big summer fair") > plain * 1.1f);
        t.letter = 0;
        t.bold = true;
        t.underline = true;
        t.strike = true;
        t.italic = true;
        android.text.TextPaint p = WidgetDesign.textPaint(t, 400);
        assertTrue(p.isUnderlineText());
        assertTrue(p.isStrikeThruText());
        assertTrue(p.getTypeface().isBold() || p.isFakeBoldText());
        t.text = "one\ntwo";
        int tall = WidgetDesign.layout(c, t, 400).getHeight();
        t.line = 2f;
        assertTrue("more space between lines", WidgetDesign.layout(c, t, 400).getHeight() > tall * 1.4f);
        WidgetDesign.Element back = WidgetDesign.Element.fromJson(t.toJsonForTest());
        assertTrue(back.bold && back.italic && back.underline && back.strike);
        assertEquals(2f, back.line, 0.001f);

        // Colours typed by code or name.
        assertEquals(Integer.valueOf(0xFFE3A857), DesignEditorActivity.parseColour("#e3a857"));
        assertEquals(Integer.valueOf(0xFFAABBCC), DesignEditorActivity.parseColour("abc"));
        assertEquals(Integer.valueOf(0xFF00897B), DesignEditorActivity.parseColour(" Teal "));
        assertNull(DesignEditorActivity.parseColour("not a colour"));
    }

    @Test
    @Config(qualifiers = "w1504dp-h1000dp-land-xhdpi")
    public void craftShapesAndTextOnATablet() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetDesign start = WidgetDesign.page(1080, 1350, 0);
        start.name = "Bake sale";
        start.style.color = 0xFFF6ECDF;
        start.save(c);
        ActivityController<DesignEditorActivity> ctl = Robolectric.buildActivity(DesignEditorActivity.class,
                new Intent(c, DesignEditorActivity.class).putExtra(DesignEditorActivity.DESIGN, start.id)).setup();
        DesignEditorActivity a = ctl.get();
        idle();
        a.addShape(WidgetDesign.BURST);
        WidgetDesign.Element burst = a.chosen();
        burst.x = 0.74f;
        burst.y = 0.2f;
        burst.color = 0xFFD0603F;
        burst.strokeStyle = 2;
        burst.stroke = 0xFF22170F;
        a.addShape(WidgetDesign.SQUARE);
        WidgetDesign.Element card = a.chosen();
        card.x = 0.5f;
        card.y = 0.62f;
        card.w = 0.84f;
        card.h = 0.5f;
        card.round = 0.12f;
        card.color = 0xFFFFFFFF;
        card.strokeStyle = 1;
        card.stroke = 0xFFE3A857;
        card.strokeW = 0.006f;
        a.addLine(3, 0);
        WidgetDesign.Element dots = a.chosen();
        dots.y = 0.4f;
        dots.w = 0.6f;
        dots.color = 0xFF8A6A50;
        a.addText("Bake sale", 0.1f, 4);
        WidgetDesign.Element head = a.chosen();
        head.y = 0.24f;
        head.x = 0.4f;
        head.color = 0xFF22170F;
        head.bold = true;
        a.addText("Lemon cake\nBrownies\nScones with jam", 0.045f, 0);
        WidgetDesign.Element items = a.chosen();
        items.y = 0.62f;
        items.align = 0;
        items.list = 1;
        items.line = 1.4f;
        items.color = 0xFF22170F;
        a.commit();
        idle();
        // The bar for text has its styles.
        for (String s : new String[] {"Bold", "Italic", "Underline", "Strikethrough", "Letter case", "Spacing"}) {
            assertNotNull(s, HomeLayoutTestShim.find(a.getWindow().getDecorView(), s));
        }
        HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Italic").performClick();
        assertTrue(a.chosen().italic);
        a.undo();
        assertFalse(a.design.elements.get(4).italic);
        // The dropper takes the burst's colour for the text.
        a.select(4);
        DesignEditorActivity.DesignCanvas board = a.board;
        board.place();
        final int[] got = {0};
        board.dropper = v -> got[0] = v;
        float bx = board.ox + a.design.elements.get(0).x * board.dw, by = board.oy + a.design.elements.get(0).y * board.dh;
        touch(board, MotionEvent.ACTION_DOWN, bx, by);
        touch(board, MotionEvent.ACTION_UP, bx, by);
        assertEquals(0xFFD0603F, got[0]);
        assertNull(board.dropper);
        // A shape's bar: fill, border, corners, swap.
        a.select(1);
        for (String s : new String[] {"Fill colour", "Border colour", "Border", "Corners", "Shape"}) {
            assertNotNull(s, HomeLayoutTestShim.find(a.getWindow().getDecorView(), s));
        }
        HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Elements").performClick();
        idle();
        assertNotNull(HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Add a hexagon"));
        HomeLayoutTest.shot(a, "pad8-craft-elements");
        HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Border").performClick();
        idle();
        HomeLayoutTest.shot(a, "pad8-craft-border");
        a.select(4);
        HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Colour").performClick();
        idle();
        assertNotNull(HomeLayoutTestShim.find(a.getWindow().getDecorView(), "Colour code"));
        HomeLayoutTest.shot(a, "pad8-craft-colour");
        ctl.pause().stop().destroy();
    }

    @Test
    public void drawingsTablesAndCharts() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        // Two strokes fitted into one drawing, then out again where they were.
        WidgetDesign.Element d = new WidgetDesign.Element(WidgetDesign.DRAWING);
        java.util.List<float[]> strokes = new java.util.ArrayList<>();
        java.util.List<WidgetDesign.Ink> looks = new java.util.ArrayList<>();
        strokes.add(new float[] {0.1f, 0.2f, 0.3f, 0.4f});
        strokes.add(new float[] {0.5f, 0.2f, 0.6f, 0.3f});
        for (int i = 0; i < 2; i++) {
            WidgetDesign.Ink k = new WidgetDesign.Ink();
            k.width = 0.02f;
            k.color = 0xFF0000FF;
            looks.add(k);
        }
        WidgetDesign.fitInk(d, strokes, looks, 1.5f);
        assertEquals(0.52f, d.w, 0.001f);
        assertEquals(0.35f, d.x, 0.001f);
        assertEquals(0.3f / 1.5f, d.y, 0.001f);
        java.util.List<float[]> back = new java.util.ArrayList<>();
        java.util.List<WidgetDesign.Ink> lk = new java.util.ArrayList<>();
        WidgetDesign.Element kept = WidgetDesign.Element.fromJson(d.toJsonForTest());
        WidgetDesign.inkOut(kept, 1.5f, back, lk);
        assertEquals(2, back.size());
        assertEquals(0.6f, back.get(1)[2], 0.001f);
        assertEquals(0.02f, lk.get(0).width, 0.001f);
        Bitmap b = Bitmap.createBitmap(300, 450, Bitmap.Config.ARGB_8888);
        WidgetDesign.drawElement(c, new Canvas(b), kept, 300, 450);
        assertEquals(0xFF0000FF, b.getPixel(Math.round(0.2f * 300), Math.round(0.3f * 300)));

        // Tables: cells by tabs and new lines, kept the same way.
        String[][] cells = WidgetDesign.cells("a\tb\nc");
        assertEquals(2, cells.length);
        assertEquals("", cells[1][1]);
        cells[1][1] = "d\te";
        assertEquals("a\tb\nc\td e", WidgetDesign.joinCells(cells));
        // Charts: names and numbers, with commas, colons or tabs; other lines left out.
        java.util.List<Object[]> data = WidgetDesign.chartData("Rent, 650\nFood: 300\nnot a number\nFun\t50%");
        assertEquals(3, data.size());
        assertEquals("Food", data.get(1)[0]);
        assertEquals(50f, (Float) data.get(2)[1], 0.001f);

        // Every chart kind, a table and a sticky note draw something; a sheet to look at.
        int cell = 300;
        Bitmap sheet = Bitmap.createBitmap(cell * 4, cell * 2, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(sheet);
        cv.drawColor(0xFFF6F1EA);
        for (int i = 0; i < WidgetDesign.CHARTS.length + 2; i++) {
            WidgetDesign.Element e;
            if (i < WidgetDesign.CHARTS.length) {
                e = new WidgetDesign.Element(WidgetDesign.CHART);
                e.format = i;
                e.text = "Mon, 3\nTue, 5\nWed, 2\nThu, 6";
                e.fill = 0xFF4F8A8B;
                e.size = 0.05f;
            } else if (i == WidgetDesign.CHARTS.length) {
                e = new WidgetDesign.Element(WidgetDesign.TABLE);
                e.text = "Day\tJob\nMon\tShop\nTue\tGym";
                e.bold = true;
                e.size = 0.05f;
                e.stroke = 0x8822170F;
            } else {
                e = new WidgetDesign.Element(WidgetDesign.STICKY);
                e.text = "Call Sam";
                e.color = 0xFFFFE58A;
                e.stroke = 0xFF3A2A12;
                e.size = 0.08f;
                e.font = 6;
            }
            if (e.type != WidgetDesign.STICKY) e.color = 0xFF22170F;
            e.w = 0.84f;
            e.h = 0.7f;
            e.x = 0.5f;
            e.y = 0.5f;
            Bitmap one = Bitmap.createBitmap(cell, cell, Bitmap.Config.ARGB_8888);
            WidgetDesign.drawElement(c, new Canvas(one), e, cell, cell);
            int painted = 0;
            for (int y = 0; y < cell; y += 3) for (int x = 0; x < cell; x += 3) if ((one.getPixel(x, y) >>> 24) > 0) painted++;
            assertTrue(WidgetDesign.KINDS[e.type] + " " + i + " drew", painted > 150);
            cv.drawBitmap(one, (i % 4) * cell, (i / 4) * cell, null);
        }
        save(sheet, "craft-charts");
        // A donut is empty in the middle.
        WidgetDesign.Element donut = new WidgetDesign.Element(WidgetDesign.CHART);
        donut.format = 4;
        donut.labels = false;
        donut.text = "a, 1\nb, 1";
        donut.w = 1;
        donut.h = 1;
        Bitmap db = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888);
        WidgetDesign.drawElement(c, new Canvas(db), donut, 200, 200);
        assertEquals(0, db.getPixel(100, 100) >>> 24);
    }

    @Test
    @Config(qualifiers = "w1504dp-h1000dp-land-xhdpi")
    public void craftToolsOnATablet() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetDesign start = WidgetDesign.page(1123, 794, 2);
        start.name = "Plans";
        start.style.color = 0xFFF6F1EA;
        start.save(c);
        ActivityController<DesignEditorActivity> ctl = Robolectric.buildActivity(DesignEditorActivity.class,
                new Intent(c, DesignEditorActivity.class).putExtra(DesignEditorActivity.DESIGN, start.id)).setup();
        DesignEditorActivity a = ctl.get();
        idle();
        View root = a.getWindow().getDecorView();
        HomeLayoutTestShim.find(root, "Tools").performClick();
        idle();
        assertEquals("Tools", a.panelShowing());
        HomeLayoutTestShim.find(root, "Draw: pen, marker and highlighter").performClick();
        idle();
        assertTrue(a.drawing());
        DesignEditorActivity.DesignCanvas board = a.board;
        board.place();
        float x0 = board.ox + board.dw * 0.62f, y0 = board.oy + board.dh * 0.2f;
        // A wavy line, then a second stroke: both in the one drawing.
        touch(board, MotionEvent.ACTION_DOWN, x0, y0);
        for (int i = 1; i <= 20; i++) touch(board, MotionEvent.ACTION_MOVE, x0 + i * board.dw * 0.01f, y0 + (float) Math.sin(i / 3.0) * board.dh * 0.04f);
        touch(board, MotionEvent.ACTION_UP, x0 + board.dw * 0.2f, y0);
        assertEquals(1, a.design.elements.size());
        assertEquals(WidgetDesign.DRAWING, a.design.elements.get(0).type);
        touch(board, MotionEvent.ACTION_DOWN, x0, y0 + board.dh * 0.12f);
        touch(board, MotionEvent.ACTION_MOVE, x0 + board.dw * 0.1f, y0 + board.dh * 0.14f);
        touch(board, MotionEvent.ACTION_UP, x0 + board.dw * 0.2f, y0 + board.dh * 0.12f);
        assertEquals(1, a.design.elements.size());
        assertEquals(2, a.design.elements.get(0).ink.size());
        // The highlighter, then the eraser takes the second stroke away.
        HomeLayoutTestShim.find(root, "Highlighter").performClick();
        idle();
        assertEquals(2, a.brush);
        HomeLayoutTestShim.find(root, "Eraser").performClick();
        idle();
        touch(board, MotionEvent.ACTION_DOWN, x0 + board.dw * 0.1f, y0 + board.dh * 0.14f);
        touch(board, MotionEvent.ACTION_UP, x0 + board.dw * 0.1f, y0 + board.dh * 0.14f);
        assertEquals(1, a.design.elements.get(0).ink.size());
        a.undo();
        assertEquals(2, a.design.elements.get(0).ink.size());
        HomeLayoutTestShim.find(root, "Pen").performClick();
        idle();
        // Closing the panel: touches choose again.
        a.closePanel();
        assertFalse(a.drawing());
        WidgetDesign.Element dr = a.design.elements.get(0);
        RectF box = WidgetDesign.box(a, dr, board.dw, board.dh);
        touch(board, MotionEvent.ACTION_DOWN, board.ox + box.centerX(), board.oy + box.centerY());
        touch(board, MotionEvent.ACTION_UP, board.ox + box.centerX(), board.oy + box.centerY());
        assertEquals(0, board.selected);
        assertNotNull(HomeLayoutTestShim.find(root, "Ink colour"));
        assertNotNull(HomeLayoutTestShim.find(root, "Draw more"));

        // A table: typing in a cell shows on the page; a row more.
        a.select(-1);
        a.add(WidgetDesign.TABLE);
        idle();
        assertEquals("Table", a.panelShowing());
        WidgetDesign.Element t = a.chosen();
        t.x = 0.3f;
        t.y = 0.42f;
        t.w = 0.5f;
        t.h = 0.3f;
        android.widget.EditText cell = (android.widget.EditText) HomeLayoutTestShim.find(root, "Cell 2, 1");
        cell.setText("Paint the shed");
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(700));
        assertTrue(t.text.contains("Paint the shed"));
        HomeLayoutTestShim.find(root, "＋ Row").performClick();
        idle();
        assertEquals(5, WidgetDesign.cells(a.chosen().text).length);
        HomeLayoutTest.shot(a, "pad8-craft-table");
        // A chart and a sticky note.
        a.select(-1);
        a.add(WidgetDesign.CHART);
        idle();
        WidgetDesign.Element ch = a.chosen();
        ch.x = 0.75f;
        ch.y = 0.66f;
        ch.w = 0.4f;
        ch.h = 0.25f;
        HomeLayoutTestShim.find(root, "Pie").performClick();
        idle();
        assertEquals(3, a.chosen().format);
        a.closePanel();
        a.select(-1);
        a.add(WidgetDesign.STICKY);
        a.closeSheet();
        idle();
        WidgetDesign.Element st = a.chosen();
        st.x = 0.86f;
        st.y = 0.25f;
        st.text = "Buy paint!";
        a.commit();
        assertNotNull(HomeLayoutTestShim.find(root, "Note colour"));
        assertNotNull(HomeLayoutTestShim.find(root, "Text colour"));
        HomeLayoutTestShim.find(root, "Tools").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Signature").performClick();
        idle();
        assertEquals("Signature", a.panelShowing());
        HomeLayoutTest.shot(a, "pad8-craft-tools");

        // Templates: one added as a new page.
        HomeLayoutTestShim.find(root, "Templates").performClick();
        idle();
        HomeLayoutTest.shot(a, "pad8-craft-templates");
        HomeLayoutTestShim.find(root, "Template: Weekly planner").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Add as a new page").performClick();
        idle();
        assertEquals(2, a.design.pages.size());
        assertEquals(1, a.design.current);
        boolean table = false;
        for (WidgetDesign.Element e : a.design.elements) table |= e.type == WidgetDesign.TABLE;
        assertTrue(table);
        a.undo();
        assertEquals(1, a.design.pages.size());
        ctl.pause().stop().destroy();
        // All of it was kept.
        WidgetDesign keptDesign = WidgetDesign.load(c, start.id);
        assertEquals(4, keptDesign.elements.size());
    }

    @Test
    public void craftFoldersAndTemplates() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetDesign one = WidgetDesign.pageTemplate(c, 0);
        one.save(c);
        WidgetDesign two = WidgetDesign.pageTemplate(c, 3);
        two.save(c);
        assertTrue(WidgetDesign.addFolder(c, "School"));
        assertFalse(WidgetDesign.addFolder(c, "School"));
        assertFalse(WidgetDesign.addFolder(c, "  "));
        one.folder = "School";
        one.saveQuietly(c);
        assertEquals("School", WidgetDesign.load(c, one.id).folder);
        WidgetDesign.renameFolder(c, "School", "Class 4");
        assertEquals("Class 4", WidgetDesign.load(c, one.id).folder);
        assertEquals(java.util.Collections.singletonList("Class 4"), WidgetDesign.folders(c));
        for (int i = 0; i < WidgetDesign.PAGE_TEMPLATES.length; i++) {
            WidgetDesign t = WidgetDesign.pageTemplate(c, i);
            assertFalse(t.widget);
            assertTrue(t.elements.size() >= 2);
            assertNotNull(WidgetDesign.fromJson(t.toJson()));
        }
        ActivityController<WidgetMakerActivity> g = Robolectric.buildActivity(WidgetMakerActivity.class).setup();
        WidgetMakerActivity a = g.get();
        idle();
        View root = a.getWindow().getDecorView();
        assertNotNull(HomeLayoutTestShim.find(root, "Template: Birthday card"));
        HomeLayoutTestShim.find(root, "Folder Class 4").performClick();
        idle();
        assertEquals("Class 4", a.folderShown);
        // Only the folder's designs: the poster is in it, the quote is not.
        assertEquals(1, described(root, "Event poster"));
        assertEquals(0, described(root, "Quote post"));
        HomeLayoutTest.shot(a, "craft-home-folders");
        HomeLayoutTestShim.find(root, "Delete folder").performClick();
        idle();
        assertNull(a.folderShown);
        assertEquals("", WidgetDesign.load(c, one.id).folder);
        g.pause().stop().destroy();
    }

    @Test
    public void effectsAndAnimationModel() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        int cell = 220;
        int n = WidgetDesign.EFFECTS.length;
        Bitmap sheet = Bitmap.createBitmap(cell * 4, cell * ((n + 3) / 4) * 2, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(sheet);
        cv.drawColor(0xFFF6F1EA);
        for (int i = 0; i < n * 2; i++) {
            WidgetDesign.Element e;
            if (i < n) {
                e = new WidgetDesign.Element(WidgetDesign.TEXT);
                e.text = "Aa";
                e.size = 0.36f;
                e.w = 0.8f;
                e.font = 2;
                e.color = 0xFFD0603F;
            } else {
                e = new WidgetDesign.Element(WidgetDesign.SHAPE);
                e.shape = WidgetDesign.STAR;
                e.w = 0.5f;
                e.h = 0.5f;
                e.color = 0xFF4F8A8B;
            }
            e.effect = i % n;
            e.effectColor = WidgetDesign.defaultEffectColour(e, e.effect);
            if (e.effect == WidgetDesign.FX_NEON) e.color = 0xFFFF5FA2;
            Bitmap one = Bitmap.createBitmap(cell, cell, Bitmap.Config.ARGB_8888);
            WidgetDesign.drawElement(c, new Canvas(one), e, cell, cell);
            cv.drawBitmap(one, (i % 4) * cell, (i / 4) * cell, null);
            if (e.effect == 0) continue;
            // Each effect paints past the part's own box, or changes what is inside it.
            RectF b = WidgetDesign.box(c, e, cell, cell);
            WidgetDesign.Element plain = e.copyForPreview();
            plain.effect = 0;
            Bitmap base = Bitmap.createBitmap(cell, cell, Bitmap.Config.ARGB_8888);
            WidgetDesign.drawElement(c, new Canvas(base), plain, cell, cell);
            int differ = 0;
            for (int y = 0; y < cell; y += 2) for (int x = 0; x < cell; x += 2) if (one.getPixel(x, y) != base.getPixel(x, y)) differ++;
            assertTrue(WidgetDesign.EFFECTS[e.effect] + " on " + WidgetDesign.KINDS[e.type] + " shows", differ > 40);
        }
        save(sheet, "craft-effects");
        // A drop shadow falls below and right, in its colour.
        WidgetDesign.Element sq = new WidgetDesign.Element(WidgetDesign.SHAPE);
        sq.shape = WidgetDesign.SQUARE;
        sq.color = 0xFFFFFFFF;
        sq.w = 0.4f;
        sq.h = 0.4f;
        sq.effect = WidgetDesign.FX_DROP;
        sq.effectColor = 0xFF0000FF;
        sq.effectSize = 1;
        Bitmap d = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888);
        WidgetDesign.drawElement(c, new Canvas(d), sq, 200, 200);
        int below = d.getPixel(100, 145);
        assertTrue("shadow under the square", (below >>> 24) > 30 && (below & 0xFF) > ((below >> 16) & 0xFF));

        // Kept: effects, animations, a path and a page's way in.
        sq.anim = 3;
        sq.loop = 2;
        sq.onClick = true;
        sq.motion = new float[] {0.1f, 0.1f, 0.5f, 0.5f};
        WidgetDesign.Element back = WidgetDesign.Element.fromJson(sq.toJsonForTest());
        assertEquals(WidgetDesign.FX_DROP, back.effect);
        assertEquals(0xFF0000FF, back.effectColor);
        assertEquals(3, back.anim);
        assertEquals(2, back.loop);
        assertTrue(back.onClick);
        assertEquals(0.5f, back.motion[3], 0.0001f);
        WidgetDesign design = WidgetDesign.page(800, 600, 0);
        design.pages.get(0).transition = 4;
        assertEquals(4, WidgetDesign.fromJson(design.toJson()).pages.get(0).transition);

        // When parts come in: in turn; one waiting for a tap comes at it.
        java.util.List<WidgetDesign.Element> els = new java.util.ArrayList<>();
        for (int i = 0; i < 3; i++) {
            WidgetDesign.Element e = new WidgetDesign.Element(WidgetDesign.SHAPE);
            e.anim = 1;
            els.add(e);
        }
        els.get(2).onClick = true;
        float[] at = WidgetDesign.schedule(els, null);
        assertTrue(at[1] > at[0]);
        assertTrue(Float.isNaN(at[2]));
        assertEquals(1, WidgetDesign.clickCount(els));
        assertEquals(7f, WidgetDesign.schedule(els, new float[] {7f})[2], 0.001f);
        float[] mid = WidgetDesign.along(new float[] {0, 0, 1, 0, 1, 1}, 0.75f);
        assertEquals(1f, mid[0], 0.001f);
        assertEquals(0.5f, mid[1], 0.001f);
        // Before its time nothing is drawn; after, all of it.
        WidgetDesign.Element pop = new WidgetDesign.Element(WidgetDesign.SHAPE);
        pop.shape = WidgetDesign.SQUARE;
        pop.color = 0xFFFF0000;
        pop.anim = 2;
        Bitmap a = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        WidgetDesign.drawAnimated(c, new Canvas(a), pop, 100, 100, 0.5f, 1f);
        assertEquals(0, a.getPixel(50, 50) >>> 24);
        WidgetDesign.drawAnimated(c, new Canvas(a), pop, 100, 100, 1.3f, 1f);
        int half = a.getPixel(50, 50) >>> 24;
        assertTrue("fading in", half > 0 && half < 255);
        a.eraseColor(0);
        WidgetDesign.drawAnimated(c, new Canvas(a), pop, 100, 100, 3f, 1f);
        assertEquals(0xFFFF0000, a.getPixel(50, 50));
    }

    @Test
    public void craftSavesFiles() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetDesign d = WidgetDesign.pageTemplate(c, 3);
        d.addPage(true);
        d.pages.get(1).style.color = 0xFF4F8A8B;
        d.showPage(0);
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        CraftExport.write(c, d, Export.Format.PNG, java.util.Collections.singletonList(1), 0.5f, false, png);
        Bitmap got = android.graphics.BitmapFactory.decodeByteArray(png.toByteArray(), 0, png.size());
        assertEquals(540, got.getWidth());
        assertEquals(540, got.getHeight());
        assertEquals(0xFF4F8A8B, got.getPixel(5, 5));
        assertEquals(0, d.current);
        java.io.ByteArrayOutputStream pdf = new java.io.ByteArrayOutputStream();
        CraftExport.write(c, d, Export.Format.PDF, java.util.Arrays.asList(0, 1), 1, false, pdf);
        String head = new String(pdf.toByteArray(), 0, 5, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertEquals("%PDF-", head);
        String all = new String(pdf.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1);
        assertEquals("two pages", 2, all.split("/Type\\s*/Page[^s]", -1).length - 1);
        java.util.List<File> files = CraftExport.toFolder(c, d, Export.Format.JPG, java.util.Arrays.asList(0, 1), 1, false, new File(c.getFilesDir(), "exports"), "Quote");
        assertEquals(2, files.size());
        assertEquals("Quote 2.jpg", files.get(1).getName());
        assertTrue(files.get(0).length() > 1000);
        // See-through: a widget's corners stay clear in a PNG.
        WidgetDesign w = WidgetDesign.template(c, 1);
        java.io.ByteArrayOutputStream wp = new java.io.ByteArrayOutputStream();
        CraftExport.write(c, w, Export.Format.PNG, java.util.Collections.singletonList(0), 1, true, wp);
        Bitmap wb = android.graphics.BitmapFactory.decodeByteArray(wp.toByteArray(), 0, wp.size());
        assertEquals(0, wb.getPixel(0, 0) >>> 24);
    }

    @Test
    @Config(qualifiers = "w1504dp-h1000dp-land-xhdpi")
    public void craftEffectsAnimateAndPresent() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetDesign start = WidgetDesign.pageTemplate(c, 0);
        start.addPage(false);
        start.showPage(0);
        start.save(c);
        ActivityController<DesignEditorActivity> ctl = Robolectric.buildActivity(DesignEditorActivity.class,
                new Intent(c, DesignEditorActivity.class).putExtra(DesignEditorActivity.DESIGN, start.id)).setup();
        DesignEditorActivity a = ctl.get();
        idle();
        View root = a.getWindow().getDecorView();
        int head = -1;
        for (int i = 0; i < a.design.elements.size(); i++) if (a.design.elements.get(i).text.startsWith("Summer")) head = i;
        a.select(head);
        HomeLayoutTestShim.find(root, "Effects").performClick();
        idle();
        assertEquals("Effects", a.panelShowing());
        HomeLayoutTestShim.find(root, "Effect: Glitch").performClick();
        idle();
        assertEquals(WidgetDesign.FX_GLITCH, a.chosen().effect);
        assertNotNull(HomeLayoutTestShim.find(root, "Effect strength"));
        HomeLayoutTest.shot(a, "pad8-craft-effects");
        a.undo();
        assertEquals(0, a.design.elements.get(head).effect);
        a.redo();
        // Animate: a way in, a loop, and one that waits for a tap.
        a.select(head);
        HomeLayoutTestShim.find(root, "Animate").performClick();
        idle();
        assertEquals("Animate", a.panelShowing());
        HomeLayoutTestShim.find(root, "Rise").performClick();
        idle();
        assertEquals(1, a.chosen().anim);
        assertTrue(a.board.playing());
        HomeLayoutTestShim.find(root, "Pulse").performClick();
        idle();
        assertEquals(3, a.chosen().loop);
        HomeLayoutTestShim.find(root, "Appear on tap").performClick();
        idle();
        assertTrue(a.chosen().onClick);
        HomeLayoutTest.shot(a, "pad8-craft-animate");
        // A path: drag the part while recording.
        HomeLayoutTestShim.find(root, "Drag it along a path").performClick();
        idle();
        assertTrue(a.board.recordPath);
        DesignEditorActivity.DesignCanvas board = a.board;
        board.place();
        WidgetDesign.Element e = a.chosen();
        float sx = board.ox + e.x * board.dw, sy = board.oy + e.y * board.dh;
        touch(board, MotionEvent.ACTION_DOWN, sx, sy);
        for (int i = 1; i <= 10; i++) touch(board, MotionEvent.ACTION_MOVE, sx + i * board.dw * 0.02f, sy + (float) Math.sin(i / 2.0) * board.dh * 0.05f);
        touch(board, MotionEvent.ACTION_UP, sx + board.dw * 0.2f, sy);
        assertNotNull(a.chosen().motion);
        assertEquals(WidgetDesign.AN_PATH, a.chosen().anim);
        assertFalse(a.board.recordPath);
        float[] m = a.chosen().motion;
        assertEquals(a.chosen().x, m[m.length - 2], 0.01f);
        // The page's way in.
        a.select(-1);
        a.animTab = 0;
        a.openPanel(a.animatePanelForTest());
        idle();
        HomeLayoutTestShim.find(root, "Fade").performClick();
        idle();
        assertEquals(1, a.design.pages.get(0).transition);
        // Presenting: the waiting part first, then the next page; keys too.
        a.present(true);
        idle();
        assertEquals(0, a.board.taps.length);
        a.onKeyForTest(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_RIGHT));
        assertEquals(1, a.board.taps.length);
        assertEquals(0, a.design.current);
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(2500));
        HomeLayoutTest.shot(a, "pad8-craft-present");
        a.onKeyForTest(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_SPACE));
        assertEquals(1, a.design.current);
        a.onKeyForTest(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_LEFT));
        assertEquals(0, a.design.current);
        assertEquals(1, a.board.taps.length);
        a.onKeyForTest(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_ESCAPE));
        assertFalse(a.presenting);
        // Download or share.
        HomeLayoutTestShim.find(root, "Download or share").performClick();
        idle();
        assertNotNull(HomeLayoutTestShim.find(root, "Download"));
        assertNotNull(HomeLayoutTestShim.find(root, "See-through background"));
        assertNotNull(HomeLayoutTestShim.find(root, "Files are still pictures: animations play when you present."));
        HomeLayoutTest.shot(a, "pad8-craft-export");
        a.closeSheet();
        ctl.pause().stop().destroy();
    }

    /** How many shown views are described as this: design cards are, by their name. */
    private static int described(View v, String said) {
        int n = 0;
        CharSequence d = v.getContentDescription();
        if (d != null && said.contentEquals(d) && v.isShown()) n++;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) n += described(g.getChildAt(i), said);
        }
        return n;
    }

    /** Finds views by what they say, for taps. */
    @Test
    public void liveCalendarClockAndListParts() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        // Something on today and on a day later this month, so the calendar parts have dots and rows.
        new File(c.getFilesDir(), "calendar.json").delete();
        CalendarStore cal = CalendarStore.open(c);
        cal.events.clear();
        java.time.ZoneId z = java.time.ZoneId.systemDefault();
        java.time.LocalDate today = java.time.LocalDate.now();
        CalendarStore.Event ev = new CalendarStore.Event();
        ev.title = "Dentist";
        ev.start = today.atTime(23, 0).atZone(z).toInstant().toEpochMilli();
        ev.end = ev.start + 30 * 60_000L;
        ev.calendar = cal.calendars.get(0).id;
        cal.put(ev);
        CalendarStore.Event trip = new CalendarStore.Event();
        trip.title = "Trip to the coast";
        trip.allDay = true;
        trip.start = cal.startOfDay(today.plusDays(2));
        trip.end = cal.startOfDay(today.plusDays(3));
        trip.calendar = cal.calendars.get(0).id;
        cal.put(trip);
        cal.save();
        WidgetDesign.liveStamp++;

        // The things they work out.
        WidgetDesign.Element cd = new WidgetDesign.Element(WidgetDesign.COUNTDOWN);
        cd.text = "the holiday";
        cd.ref = today.plusDays(12).toString();
        assertEquals("12", WidgetDesign.countdownWords(cd)[0]);
        assertEquals("days to the holiday", WidgetDesign.countdownWords(cd)[1]);
        cd.ref = today.toString();
        assertEquals("Today", WidgetDesign.countdownWords(cd)[0]);
        cd.ref = "not a date";
        assertEquals(today.plusMonths(1), WidgetDesign.countdownDate(cd));
        WidgetDesign.Element wk = new WidgetDesign.Element(WidgetDesign.WEEK);
        wk.format = 1;
        assertEquals(java.time.DayOfWeek.MONDAY, WidgetDesign.firstDay(wk));
        wk.format = 2;
        assertEquals(java.time.DayOfWeek.SUNDAY, WidgetDesign.firstDay(wk));
        assertTrue(WidgetDesign.busyDays(c, today, today.plusDays(6)).contains(today.plusDays(2)));
        List<CalendarStore.Occurrence> up = WidgetDesign.upcoming(c, false);
        assertTrue(up.size() >= 2);
        assertEquals(1, WidgetDesign.upcoming(c, true).size());

        // Each part draws something, and keeps its settings when saved.
        int[] kinds = {WidgetDesign.MONTH, WidgetDesign.WEEK, WidgetDesign.AGENDA, WidgetDesign.COUNTDOWN, WidgetDesign.BADGE,
                WidgetDesign.ANALOG, WidgetDesign.CHECKLIST, WidgetDesign.STARRED, WidgetDesign.BUTTON};
        Bitmap sheet = Bitmap.createBitmap(1200, 1200, Bitmap.Config.ARGB_8888);
        Canvas sc = new Canvas(sheet);
        sc.drawColor(0xFF1D2A44);
        for (int i = 0; i < kinds.length; i++) {
            WidgetDesign.Element e = new WidgetDesign.Element(kinds[i]);
            e.color = 0xFFFFFFFF;
            e.fill = 0xFFE0A040;
            e.stroke = 0xFFFFFBF4;
            e.size = 0.025f;
            e.w = 0.3f;
            e.h = kinds[i] == WidgetDesign.WEEK ? 0.12f : kinds[i] == WidgetDesign.BUTTON ? 0.08f : 0.3f;
            e.x = 0.18f + (i % 3) * 0.32f;
            e.y = 0.18f + (i / 3) * 0.32f;
            if (kinds[i] == WidgetDesign.CHECKLIST) e.text = "[x] Water the plants\n[ ] Call Sam\n[ ] Buy bread";
            if (kinds[i] == WidgetDesign.COUNTDOWN) { e.text = "the holiday"; e.ref = today.plusDays(12).toString(); e.size = 0.04f; }
            if (kinds[i] == WidgetDesign.BUTTON) e.action = 3;
            if (kinds[i] == WidgetDesign.ANALOG) e.format = 1;
            e.format = kinds[i] == WidgetDesign.ANALOG ? 1 : e.format;
            assertTrue(e.live());
            Bitmap one = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888);
            WidgetDesign.Element solo = WidgetDesign.Element.fromJson(e.toJson());
            solo.x = 0.5f;
            solo.y = 0.5f;
            solo.w = 0.9f;
            solo.h = Math.min(0.9f, e.h * 3);
            WidgetDesign.drawElement(c, new Canvas(one), solo, 400, 400);
            int lit = 0;
            for (int y = 0; y < 400; y += 4) for (int x = 0; x < 400; x += 4) if ((one.getPixel(x, y) >>> 24) > 0) lit++;
            assertTrue(WidgetDesign.KINDS[kinds[i]] + " draws", lit > 20);
            WidgetDesign.drawElement(c, sc, e, 1200, 1200);
            WidgetDesign.Element back = WidgetDesign.Element.fromJson(e.toJson());
            assertEquals(e.type, back.type);
            assertEquals(e.format, back.format);
            assertEquals(e.text, back.text);
        }
        save(sheet, "craft-live-parts");

        // The widget templates for them.
        int first = java.util.Arrays.asList(WidgetDesign.TEMPLATES).indexOf("Month calendar");
        assertTrue(first > 0);
        Bitmap row = Bitmap.createBitmap(1500, 600, Bitmap.Config.ARGB_8888);
        Canvas rc = new Canvas(row);
        rc.drawColor(0xFF3A5A7A);
        float x = 20;
        for (int t = first; t < WidgetDesign.TEMPLATES.length; t++) {
            WidgetDesign d = WidgetDesign.template(c, t);
            float aspect = d.aspect(), w = aspect >= 1 ? 260 / aspect : 260, h = w * aspect;
            if (aspect < 1) { w = 380; h = w * aspect; }
            rc.save();
            rc.translate(x, 20);
            d.draw(c, rc, w, h, true);
            rc.restore();
            x += w + 30;
        }
        save(row, "craft-live-templates");

        // On the home screen: the analog clock is in the widget's picture, and the widget is drawn again each minute.
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int id = shadowOf(m).createWidget(CustomWidget.class, R.layout.widget_custom);
        WidgetDesign d = WidgetDesign.template(c, java.util.Arrays.asList(WidgetDesign.TEMPLATES).indexOf("Analog clock"));
        d.save(c);
        CustomWidget.assign(c, id, d.id);
        android.app.AlarmManager am = (android.app.AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        org.robolectric.shadows.ShadowAlarmManager.ScheduledAlarm tick = shadowOf(am).getNextScheduledAlarm();
        assertNotNull("a tick for the next minute", tick);
        long now = System.currentTimeMillis();
        assertTrue(tick.getTriggerAtMs() > now && tick.getTriggerAtMs() <= now + 61_000);
        AppWidgetHostView host = new AppWidgetHostView(c);
        View v = Widgets.last.get(id).apply(c, host);
        float dens = c.getResources().getDisplayMetrics().density;
        int w = Math.round(250 * dens), hh = Math.round(125 * dens);
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(hh, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, hh);
        Bitmap shot = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(shot));
        assertTrue("the face is in the picture", (shot.getPixel(w / 2, hh / 2 - hh / 4) >>> 24) > 0);
        save(shot, "widget-analog");
        // The tick draws it again.
        Widgets.last.remove(id);
        new CustomWidget().onReceive(c, new Intent(c, CustomWidget.class).setAction(CustomWidget.TICK));
        assertNotNull(Widgets.last.get(id));
        d.delete(c);
        new CustomWidget().onDeleted(c, new int[] {id});
    }

    @Test
    @Config(qualifiers = "w1504dp-h1000dp-land-xhdpi")
    public void craftLivePartsInTheEditor() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetDesign start = WidgetDesign.template(c, 0);
        start.sizeKind = 3;
        start.save(c);
        ActivityController<DesignEditorActivity> ctl = Robolectric.buildActivity(DesignEditorActivity.class,
                new Intent(c, DesignEditorActivity.class).putExtra(DesignEditorActivity.DESIGN, start.id)).setup();
        DesignEditorActivity a = ctl.get();
        idle();
        View root = a.getWindow().getDecorView();
        HomeLayoutTestShim.find(root, "Live").performClick();
        idle();
        assertEquals("Live", a.panelShowing());
        HomeLayoutTestShim.find(root, "Month").performClick();
        idle();
        assertEquals(WidgetDesign.MONTH, a.chosen().type);
        assertEquals("opens the calendar when tapped", 2, a.chosen().action);
        HomeLayoutTestShim.find(root, "Settings").performClick();
        idle();
        assertEquals("Month", a.panelShowing());
        HomeLayoutTestShim.find(root, "Sunday").performClick();
        idle();
        assertEquals(2, a.chosen().format);
        a.undo();
        assertEquals(0, a.chosen().format);

        // A checklist: ticking from the panel.
        HomeLayoutTestShim.find(root, "Live").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Checklist").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Edit list").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Call Sam").performClick();
        idle();
        assertTrue(a.chosen().text.contains("[x] Call Sam"));
        HomeLayoutTest.shot(a, "pad8-craft-checklist");

        // A button and where it goes.
        HomeLayoutTestShim.find(root, "Live").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Quick button").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Edit button").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Round, icon only").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Write").performClick();
        idle();
        assertEquals(1, a.chosen().format);
        assertEquals(7, a.chosen().action);

        // A countdown and an analog clock, with the panel.
        HomeLayoutTestShim.find(root, "Live").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Analog clock").performClick();
        idle();
        assertEquals(WidgetDesign.ANALOG, a.chosen().type);
        HomeLayoutTestShim.find(root, "Clock face").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Face: Numbers").performClick();
        idle();
        assertEquals(1, a.chosen().format);
        HomeLayoutTestShim.find(root, "Live").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Countdown").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Edit countdown").performClick();
        idle();
        assertNotNull(HomeLayoutTestShim.find(root, "Countdown date"));
        HomeLayoutTest.shot(a, "pad8-craft-live");
        WidgetDesign saved = WidgetDesign.load(c, start.id);
        int live = 0;
        for (WidgetDesign.Element e : saved.elements) if (e.live()) live++;
        assertEquals(5, live);
        ctl.stop().destroy();
    }

    @Test
    public void clockFacesCalendarOptionsAndGradients() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        // Every face, at ten past ten, in its own colours.
        int n = ClockFaces.NAMES.length;
        Bitmap sheet = Bitmap.createBitmap(6 * 200, ((n + 5) / 6) * 200, Bitmap.Config.ARGB_8888);
        Canvas sc = new Canvas(sheet);
        sc.drawColor(0xFF3A5A7A);
        java.util.HashSet<Integer> looks = new java.util.HashSet<>();
        for (int i = 0; i < n; i++) {
            WidgetDesign.Element f = new WidgetDesign.Element(WidgetDesign.ANALOG);
            f.format = i;
            f.fill = ClockFaces.COLOURS[i][0];
            f.color = ClockFaces.COLOURS[i][1];
            f.stroke = ClockFaces.COLOURS[i][2];
            float x = (i % 6) * 200, y = (i / 6) * 200;
            ClockFaces.draw(sc, f, new RectF(x + 15, y + 15, x + 185, y + 185), java.time.LocalTime.of(10, 9));
            Bitmap one = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888);
            ClockFaces.draw(new Canvas(one), f, new RectF(0, 0, 120, 120), java.time.LocalTime.of(10, 9));
            int sum = 0;
            for (int yy = 0; yy < 120; yy += 6) for (int xx = 0; xx < 120; xx += 6) sum = sum * 31 + one.getPixel(xx, yy);
            looks.add(sum);
            // Animals have ears or tufts above the round face.
            if (ClockFaces.animal(i)) {
                boolean above = false;
                for (int xx = 0; xx < 120; xx++) if ((one.getPixel(xx, 20) >>> 24) > 0) above = true;
                assertTrue(ClockFaces.NAMES[i] + " has ears", above);
            }
        }
        assertEquals("every face looks different", n, looks.size());
        save(sheet, "craft-clock-faces");
        // The hands move with the time.
        WidgetDesign.Element f = new WidgetDesign.Element(WidgetDesign.ANALOG);
        f.format = ClockFaces.PIXEL;
        f.fill = 0xFF000000;
        f.color = 0xFFFFFFFF;
        Bitmap a = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888), b = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        ClockFaces.draw(new Canvas(a), f, new RectF(0, 0, 100, 100), java.time.LocalTime.of(3, 0));
        ClockFaces.draw(new Canvas(b), f, new RectF(0, 0, 100, 100), java.time.LocalTime.of(9, 30));
        assertFalse(a.sameAs(b));

        // Calendar options change what is drawn, and are kept.
        WidgetDesign.Element m = new WidgetDesign.Element(WidgetDesign.MONTH);
        m.color = 0xFF22170F;
        m.fill = 0xFFD9573B;
        m.stroke = 0xFF2E8BFF;
        m.size = 0.05f;
        m.w = 0.9f;
        m.h = 0.8f;
        m.x = 0.5f;
        m.y = 0.5f;
        Bitmap plain = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888);
        WidgetDesign.drawElement(c, new Canvas(plain), m, 400, 400);
        m.opts = WidgetDesign.MO_WEEK_NUMBERS | WidgetDesign.MO_GRID | WidgetDesign.MO_WEEKENDS | WidgetDesign.MO_OTHER_DAYS | WidgetDesign.MO_DIM_PAST;
        m.look = 2;
        m.title = 2;
        m.shift = 1;
        WidgetDesign.Element back = WidgetDesign.Element.fromJson(m.toJson());
        assertEquals(m.opts, back.opts);
        assertEquals(2, back.look);
        assertEquals(2, back.title);
        assertEquals(1, back.shift);
        Bitmap full = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888);
        WidgetDesign.drawElement(c, new Canvas(full), back, 400, 400);
        assertFalse(plain.sameAs(full));
        WidgetDesign.Element ag = new WidgetDesign.Element(WidgetDesign.AGENDA);
        ag.days = 3;
        assertEquals(3, WidgetDesign.agendaDays(WidgetDesign.Element.fromJson(ag.toJson())));
        ag.days = 0;
        ag.format = 1;
        assertEquals("older designs keep today only", 1, WidgetDesign.agendaDays(ag));
        WidgetDesign.Element cd = new WidgetDesign.Element(WidgetDesign.COUNTDOWN);
        cd.text = "the trip";
        cd.ref = java.time.LocalDate.now().plusDays(16).toString();
        cd.opts = WidgetDesign.CD_WEEKS;
        assertEquals("2 weeks 2 days", WidgetDesign.countdownWords(cd)[0]);
        assertEquals("to the trip", WidgetDesign.countdownWords(cd)[1]);

        // Gradients: the colour runs from one to the other, across or out from the middle.
        WidgetDesign.Element sq = new WidgetDesign.Element(WidgetDesign.SHAPE);
        sq.shape = 0;
        sq.color = 0xFFFF0000;
        sq.color2 = 0xFF0000FF;
        sq.gradient = 1;
        sq.strokeStyle = 0;
        sq.w = 1;
        sq.h = 1;
        Bitmap g = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888);
        WidgetDesign.drawElement(c, new Canvas(g), sq, 200, 200);
        int left = g.getPixel(30, 100), right = g.getPixel(170, 100);
        assertTrue("red on the left", ((left >> 16) & 0xFF) > (left & 0xFF));
        assertTrue("blue on the right", (right & 0xFF) > ((right >> 16) & 0xFF));
        WidgetDesign.Element sqBack = WidgetDesign.Element.fromJson(sq.toJson());
        assertEquals(1, sqBack.gradient);
        assertEquals(0xFF0000FF, sqBack.color2);
        Bitmap gs = Bitmap.createBitmap(900, 300, Bitmap.Config.ARGB_8888);
        Canvas gc = new Canvas(gs);
        gc.drawColor(0xFFF6EFE6);
        WidgetDesign.Element word = new WidgetDesign.Element(WidgetDesign.TEXT);
        word.text = "Gradient";
        word.bold = true;
        word.size = 0.09f;
        word.w = 0.4f;
        word.x = 0.25f;
        word.y = 0.5f;
        word.color = 0xFFFF6FB5;
        word.color2 = 0xFF8A5CFF;
        word.gradient = 1;
        WidgetDesign.drawElement(c, gc, word, 900, 300);
        WidgetDesign.Element star = new WidgetDesign.Element(WidgetDesign.SHAPE);
        star.shape = WidgetDesign.STAR;
        star.color = 0xFFFFC94A;
        star.color2 = 0xFFFF7A59;
        star.gradient = 2;
        star.strokeStyle = 0;
        star.w = 0.25f;
        star.h = 0.25f;
        star.x = 0.62f;
        star.y = 0.5f;
        WidgetDesign.drawElement(c, gc, star, 900, 300);
        WidgetDesign.Element clock = new WidgetDesign.Element(WidgetDesign.ANALOG);
        clock.format = 1;
        clock.fill = 0xFF2E8BFF;
        clock.color2 = 0xFF6BE3D9;
        clock.gradient = 1;
        clock.gradAngle = 90;
        clock.color = 0xFFFFFFFF;
        clock.w = 0.28f;
        clock.h = 0.28f;
        clock.x = 0.86f;
        clock.y = 0.5f;
        WidgetDesign.drawElement(c, gc, clock, 900, 300);
        save(gs, "craft-gradients");
        save(full, "craft-month-options");
    }

    @Test
    @Config(qualifiers = "w1504dp-h1000dp-land-xhdpi")
    public void craftFacesAndGradientInTheEditor() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetDesign start = WidgetDesign.template(c, java.util.Arrays.asList(WidgetDesign.TEMPLATES).indexOf("Analog clock"));
        start.save(c);
        ActivityController<DesignEditorActivity> ctl = Robolectric.buildActivity(DesignEditorActivity.class,
                new Intent(c, DesignEditorActivity.class).putExtra(DesignEditorActivity.DESIGN, start.id)).setup();
        DesignEditorActivity a = ctl.get();
        idle();
        View root = a.getWindow().getDecorView();
        a.select(0);
        HomeLayoutTestShim.find(root, "Clock face").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Face: Cat").performClick();
        idle();
        assertEquals(ClockFaces.CAT, a.chosen().format);
        assertEquals(ClockFaces.COLOURS[ClockFaces.CAT][0], a.chosen().fill);
        HomeLayoutTest.shot(a, "pad8-craft-faces");
        a.undo();
        assertEquals(1, a.chosen().format);
        a.redo();
        HomeLayoutTestShim.find(root, "Gradient").performClick();
        idle();
        assertEquals("Gradient", a.panelShowing());
        HomeLayoutTestShim.find(root, "Sunset").performClick();
        idle();
        assertEquals(1, a.chosen().gradient);
        assertEquals(DesignEditorActivity.GRADIENTS[0][0], a.chosen().fill);
        ctl.stop().destroy();
    }

    /** A made-up photo: sky over a field, with a sun on the right. */
    private static String testPhoto(Context c, String name) throws Exception {
        Bitmap b = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setShader(new android.graphics.LinearGradient(0, 0, 0, 200, 0xFF5AA8E8, 0xFFBFE3F7, android.graphics.Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, 400, 200, p);
        p.setShader(null);
        p.setColor(0xFF5FB85A);
        cv.drawRect(0, 200, 400, 300, p);
        p.setColor(0xFFFFD84A);
        cv.drawCircle(320, 80, 40, p);
        File f = new File(WidgetDesign.photoDir(c), name + ".jpg");
        try (FileOutputStream out = new FileOutputStream(f)) {
            b.compress(Bitmap.CompressFormat.JPEG, 90, out);
        }
        WidgetDesign.forgetPhoto(f.getPath());
        return f.getPath();
    }

    @Test
    public void photoFramesShapesAndCrop() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        String pic = testPhoto(c, "test-field"), pic2 = testPhoto(c, "test-field-2");
        int n = PhotoFrames.FRAMES.length;
        Bitmap sheet = Bitmap.createBitmap(5 * 260, 2 * 340, Bitmap.Config.ARGB_8888);
        Canvas sc = new Canvas(sheet);
        sc.drawColor(0xFFE9DCC6);
        for (int i = 0; i < n; i++) {
            WidgetDesign.Element e = new WidgetDesign.Element(WidgetDesign.PHOTO);
            e.ref = pic;
            e.frame = i;
            if (i > 0) {
                e.fill = PhotoFrames.COLOURS[i][0];
                e.color = PhotoFrames.COLOURS[i][1];
            }
            e.text = "Our day";
            if (PhotoFrames.many(i)) e.more.add(pic2);
            float ratio = i == PhotoFrames.STRIP ? 2.6f : i == PhotoFrames.FILM ? 0.45f : i == PhotoFrames.POLAROID ? 1.2f : 0.85f;
            float bw = ratio > 1.2f ? 280 / ratio : 200, bh = bw * ratio;
            float x = (i % 5) * 260 + 130, y = (i / 5) * 340 + 170;
            RectF b = new RectF(x - bw / 2, y - bh / 2, x + bw / 2, y + bh / 2);
            PhotoFrames.draw(sc, e, b, 1300, 6, 3);
            // The photo shows in its window: the sky's blue somewhere in the middle of it.
            RectF w = PhotoFrames.window(e, b);
            int px = sheet.getPixel(Math.round(w.left + w.width() * 0.3f), Math.round(w.top + w.height() * 0.25f));
            assertTrue(PhotoFrames.FRAMES[i] + " shows the photo", (px & 0xFF) > ((px >> 16) & 0xFF));
            WidgetDesign.Element back = WidgetDesign.Element.fromJson(e.toJson());
            assertEquals(i, back.frame);
            assertEquals(e.more, back.more);
            assertEquals(e.fill, back.fill);
        }
        save(sheet, "craft-photo-frames");
        Bitmap shapes = Bitmap.createBitmap(PhotoFrames.MASKS.length * 140, 140, Bitmap.Config.ARGB_8888);
        Canvas shc = new Canvas(shapes);
        shc.drawColor(0xFF2B2118);
        for (int i = 0; i < PhotoFrames.MASKS.length; i++) {
            WidgetDesign.Element e = new WidgetDesign.Element(WidgetDesign.PHOTO);
            e.ref = pic;
            e.shape = i;
            PhotoFrames.draw(shc, e, new RectF(i * 140 + 10, 10, i * 140 + 130, 130), 1000, 4, 2);
        }
        save(shapes, "craft-photo-shapes");
        assertEquals("a circle leaves its corners empty", 0xFF2B2118, shapes.getPixel(140 + 12, 12));

        // Crop: zooming in makes the photo bigger than its window; moving shows its right side.
        Bitmap ph = WidgetDesign.photo(pic);
        RectF win = new RectF(0, 0, 100, 100);
        RectF fit = PhotoFrames.placed(ph, win, 1, 0, 0);
        assertEquals("it covers the window", 100, fit.height(), 0.5f);
        RectF zoomed = PhotoFrames.placed(ph, win, 2, 0, 0);
        assertEquals(200, zoomed.height(), 0.5f);
        RectF right = PhotoFrames.placed(ph, win, 2, 1, 0);
        assertEquals("its right edge at the window's", 100, right.right, 0.5f);
        RectF leftEdge = PhotoFrames.placed(ph, win, 2, -1, 0);
        assertEquals(0, leftEdge.left, 0.5f);
        WidgetDesign.Element e = new WidgetDesign.Element(WidgetDesign.PHOTO);
        e.zoom = 2.5f;
        e.panX = 0.4f;
        e.panY = -0.3f;
        WidgetDesign.Element back = WidgetDesign.Element.fromJson(e.toJson());
        assertEquals(2.5f, back.zoom, 0.001f);
        assertEquals(0.4f, back.panX, 0.001f);
        assertEquals(-0.3f, back.panY, 0.001f);
    }

    @Test
    @Config(qualifiers = "w1504dp-h1000dp-land-xhdpi")
    public void craftCropAndFrameInTheEditor() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetDesign start = WidgetDesign.pageTemplate(c, 3);
        WidgetDesign.Element ph = new WidgetDesign.Element(WidgetDesign.PHOTO);
        ph.ref = testPhoto(c, "test-editor");
        ph.x = 0.5f;
        ph.y = 0.5f;
        ph.w = 0.6f;
        ph.h = 0.45f;
        start.elements.add(ph);
        start.save(c);
        ActivityController<DesignEditorActivity> ctl = Robolectric.buildActivity(DesignEditorActivity.class,
                new Intent(c, DesignEditorActivity.class).putExtra(DesignEditorActivity.DESIGN, start.id)).setup();
        DesignEditorActivity a = ctl.get();
        idle();
        View root = a.getWindow().getDecorView();
        a.select(a.design.elements.size() - 1);
        HomeLayoutTestShim.find(root, "Crop").performClick();
        idle();
        assertEquals("Crop", a.panelShowing());
        a.chosen().zoom = 2;
        a.commit();
        // Dragging the photo to the left shows more of its right side.
        RectF b = WidgetDesign.box(c, a.chosen(), a.board.dw, a.board.dh);
        float sx = a.board.ox + b.centerX(), sy = a.board.oy + b.centerY();
        drag(a.board, sx, sy, sx - 120, sy);
        idle();
        assertTrue("moved inside its frame: " + a.chosen().panX, a.chosen().panX > 0.2f);
        assertEquals("the frame stays put", 0.5f, a.chosen().x, 0.001f);
        HomeLayoutTest.shot(a, "pad8-craft-crop");
        a.undo();
        assertEquals(0, a.chosen().panX, 0.001f);
        HomeLayoutTestShim.find(root, "Frame").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Frame: Polaroid").performClick();
        idle();
        assertEquals(PhotoFrames.POLAROID, a.chosen().frame);
        assertEquals("Our day", a.chosen().text);
        HomeLayoutTest.shot(a, "pad8-craft-frames");
        HomeLayoutTestShim.find(root, "Frame: None").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Shape").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Heart").performClick();
        idle();
        assertEquals(4, a.chosen().shape);
        ctl.stop().destroy();
    }

    @Test
    public void toysAndSlimWidgets() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        // Each toy drawn, still and part way through moving.
        int[] kinds = {WidgetDesign.SPINNER, WidgetDesign.SPINNER, WidgetDesign.SPINNER, WidgetDesign.DICE, WidgetDesign.COIN, WidgetDesign.COUNTER, WidgetDesign.BUBBLES};
        Bitmap sheet = Bitmap.createBitmap(kinds.length * 220, 220, Bitmap.Config.ARGB_8888);
        Canvas sc = new Canvas(sheet);
        sc.drawColor(0xFF2B2118);
        for (int i = 0; i < kinds.length; i++) {
            WidgetDesign.Element e = new WidgetDesign.Element(kinds[i]);
            e.fill = kinds[i] == WidgetDesign.DICE ? 0xFFFFFDF8 : kinds[i] == WidgetDesign.COIN ? 0xFFE3A857 : kinds[i] == WidgetDesign.BUBBLES ? 0xFFBFE3F7 : Theme.accent;
            e.color = kinds[i] == WidgetDesign.SPINNER ? 0xFFD9D4CC : kinds[i] == WidgetDesign.COUNTER ? 0xFFFFFFFF : 0xFF2B2118;
            e.stroke = kinds[i] == WidgetDesign.DICE ? 0xFFE8534A : 0xFF2B2118;
            e.format = kinds[i] == WidgetDesign.SPINNER ? i : 1;
            e.size = 0.03f;
            if (kinds[i] == WidgetDesign.DICE) e.state = 5;
            if (kinds[i] == WidgetDesign.COUNTER) {
                e.text = "Glasses of water";
                e.days = 8;
                e.state = 3;
            }
            if (kinds[i] == WidgetDesign.BUBBLES) e.state = 0b100101;
            RectF b = kinds[i] == WidgetDesign.COUNTER ? new RectF(i * 220 + 10, 70, i * 220 + 210, 150) : new RectF(i * 220 + 20, 20, i * 220 + 200, 200);
            Toys.draw(sc, e, b, 1000);
        }
        save(sheet, "craft-toys");
        int mid = sheet.getPixel(3 * 220 + 110, 110);
        assertTrue("the die's middle spot shows on five", (mid & 0xFF) < 0x80);

        // Playing: the die lands on a face, the counter counts, bubbles pop and come back, a checklist ticks.
        WidgetDesign.Element die = new WidgetDesign.Element(WidgetDesign.DICE);
        for (int k = 0; k < 20; k++) {
            assertTrue(Toys.play(die, 0));
            assertTrue(die.state >= 1 && die.state <= 6);
        }
        WidgetDesign.Element n = new WidgetDesign.Element(WidgetDesign.COUNTER);
        Toys.play(n, 1);
        Toys.play(n, 1);
        Toys.play(n, 0);
        assertEquals(1, n.state);
        Toys.play(n, 2);
        assertEquals(0, n.state);
        Toys.play(n, 0);
        assertEquals("never below nothing", 0, n.state);
        WidgetDesign.Element bw = new WidgetDesign.Element(WidgetDesign.BUBBLES);
        bw.format = 0;
        for (int k = 0; k < 6; k++) Toys.play(bw, k);
        assertEquals(0b111111, bw.state);
        Toys.play(bw, 2);
        assertEquals("all popped: fresh ones", 0, bw.state);
        WidgetDesign.Element list = new WidgetDesign.Element(WidgetDesign.CHECKLIST);
        list.text = "[ ] Milk\n\n[x] Bread\nEggs";
        Toys.play(list, 2);
        Toys.play(list, 1);
        assertEquals("[ ] Milk\n\n[ ] Bread\n[x] Eggs", list.text);
        assertEquals(1, WidgetDesign.Element.fromJson(n.toJson()).state + 1);

        // On the home screen: each bubble is its own place to tap; a tap pops it and is kept.
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int id = shadowOf(m).createWidget(CustomWidget.class, R.layout.widget_custom);
        WidgetDesign d = WidgetDesign.template(c, java.util.Arrays.asList(WidgetDesign.TEMPLATES).indexOf("Bubble wrap"));
        d.save(c);
        CustomWidget.assign(c, id, d.id);
        AppWidgetHostView host = new AppWidgetHostView(c);
        View v = Widgets.last.get(id).apply(c, host);
        for (int z = 0; z < 12; z++) assertEquals("bubble " + z, View.VISIBLE, v.findViewById(CustomWidget.zoneId(c, z)).getVisibility());
        Intent tap = shadowOf(CustomWidget.playIntent(c, id, 4, d.id, 0, 4)).getSavedIntent();
        new CustomWidget().onReceive(c, tap);
        assertEquals(1 << 4, WidgetDesign.load(c, d.id).elements.get(0).state);
        float dens = c.getResources().getDisplayMetrics().density;
        int w = Math.round(250 * dens), hh = Math.round(125 * dens);
        v = Widgets.last.get(id).apply(c, host);
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(hh, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, hh);
        Bitmap shot = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(shot));
        save(shot, "widget-bubbles");
        d.delete(c);
        new CustomWidget().onDeleted(c, new int[] {id});

        // A die rolls on the home screen: drawn again for a moment, then still.
        int id2 = shadowOf(m).createWidget(CustomWidget.class, R.layout.widget_custom);
        WidgetDesign dc = WidgetDesign.template(c, java.util.Arrays.asList(WidgetDesign.TEMPLATES).indexOf("Dice and coin"));
        dc.save(c);
        CustomWidget.assign(c, id2, dc.id);
        new CustomWidget().onReceive(c, shadowOf(CustomWidget.playIntent(c, id2, 0, dc.id, 0, 0)).getSavedIntent());
        assertTrue("it moves", Toys.started.containsKey(dc.id + ":0"));
        long until = System.currentTimeMillis() + 5000;
        while (Toys.started.containsKey(dc.id + ":0") && System.currentTimeMillis() < until) Thread.sleep(50);
        assertTrue("then it is still", !Toys.started.containsKey(dc.id + ":0"));
        int face = WidgetDesign.load(c, dc.id).elements.get(0).state;
        assertTrue(face >= 1 && face <= 6);
        dc.delete(c);
        new CustomWidget().onDeleted(c, new int[] {id2});

        // One row high: slim designs, in their own widget, drawn as the others are.
        int slim = shadowOf(m).createWidget(SlimWidget.class, R.layout.widget_custom);
        WidgetDesign sd = WidgetDesign.template(c, java.util.Arrays.asList(WidgetDesign.TEMPLATES).indexOf("Slim counter"));
        assertEquals("Slim (one row)", WidgetDesign.SIZES[sd.sizeKind]);
        sd.save(c);
        CustomWidget.assign(c, slim, sd.id);
        Widgets.last.remove(slim);
        CustomWidget.refresh(c);
        assertNotNull("a slim widget is drawn again with the rest", Widgets.last.get(slim));
        // Slim templates, side by side.
        String[] names = {"Slim clock", "Slim counter", "Slim next event", "Fidget spinner", "Bubble wrap", "Dice and coin"};
        Bitmap row = Bitmap.createBitmap(1400, 560, Bitmap.Config.ARGB_8888);
        Canvas rc = new Canvas(row);
        rc.drawColor(0xFF3A2C22);
        for (int i = 0; i < names.length; i++) {
            WidgetDesign t = WidgetDesign.template(c, java.util.Arrays.asList(WidgetDesign.TEMPLATES).indexOf(names[i]));
            float tw = i < 3 ? 620 : 300, th = tw * t.aspect();
            float x = i < 3 ? 20 : 660 + (i - 3) * 240, y = i < 3 ? 20 + i * 180 : 40;
            if (i >= 3) {
                tw = 220;
                th = tw * t.aspect();
            }
            rc.save();
            rc.translate(x, y);
            t.draw(c, rc, tw, th, true);
            rc.restore();
        }
        save(row, "craft-slim-and-toys");
        sd.delete(c);
        new CustomWidget().onDeleted(c, new int[] {slim});
    }

    @Test
    @Config(qualifiers = "w1504dp-h1000dp-land-xhdpi")
    public void craftToysInTheEditor() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        WidgetDesign start = WidgetDesign.template(c, 0);
        start.sizeKind = 1;
        start.save(c);
        ActivityController<DesignEditorActivity> ctl = Robolectric.buildActivity(DesignEditorActivity.class,
                new Intent(c, DesignEditorActivity.class).putExtra(DesignEditorActivity.DESIGN, start.id)).setup();
        DesignEditorActivity a = ctl.get();
        idle();
        View root = a.getWindow().getDecorView();
        HomeLayoutTestShim.find(root, "Live").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Fidget spinner").performClick();
        idle();
        assertEquals(WidgetDesign.SPINNER, a.chosen().type);
        HomeLayoutTestShim.find(root, "Spin").performClick();
        idle();
        assertTrue("it spins for a moment", Toys.playing(a.chosen()));
        a.chosen().x = 0.25f;
        HomeLayoutTestShim.find(root, "Live").performClick();
        idle();
        HomeLayoutTestShim.find(root, "Counter").performClick();
        idle();
        assertEquals(WidgetDesign.COUNTER, a.chosen().type);
        a.chosen().x = 0.68f;
        HomeLayoutTestShim.find(root, "Edit counter").performClick();
        idle();
        HomeLayoutTestShim.find(root, "＋ One more").performClick();
        idle();
        HomeLayoutTestShim.find(root, "＋ One more").performClick();
        idle();
        assertEquals(2, a.chosen().state);
        assertEquals("kept", 2, WidgetDesign.load(c, start.id).elements.get(1).state);
        HomeLayoutTest.shot(a, "pad8-craft-toys");
        ctl.stop().destroy();
    }

    @Test
    public void earbudsAndMusicParts() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        try {
            Bitmap cover = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
            new Canvas(cover).drawColor(0xFF7A3FB8);
            Phone.Song song = new Phone.Song();
            song.title = "Morning Light";
            song.artist = "The Lanterns";
            song.app = "Music";
            song.art = cover;
            song.playing = true;
            String[] cases = {"buds", "buds-ring", "buds-none", "buds-not-allowed", "music", "music-paused", "music-plain", "music-not-allowed"};
            Bitmap sheet = Bitmap.createBitmap(2 * 520, 4 * 200, Bitmap.Config.ARGB_8888);
            Canvas sc = new Canvas(sheet);
            sc.drawColor(0xFF1A1410);
            for (int i = 0; i < cases.length; i++) {
                String k = cases[i];
                Phone.fakeBluetoothAllowed = !k.equals("buds-not-allowed");
                Phone.fakeBuds = k.equals("buds-none") ? new java.util.ArrayList<>()
                        : java.util.Arrays.asList(new Phone.Buds("Pebble Buds", k.equals("buds-ring") ? 15 : 72), new Phone.Buds("Car", -1));
                Phone.fakeMusicAllowed = !k.equals("music-not-allowed");
                song.playing = !k.equals("music-paused");
                Phone.fakeSong = k.equals("music-not-allowed") ? null : song;
                WidgetDesign.liveStamp++;
                WidgetDesign.Element e = new WidgetDesign.Element(k.startsWith("buds") ? WidgetDesign.BUDS : WidgetDesign.MUSIC);
                e.fill = k.startsWith("buds") ? 0xFF5FB85A : Theme.accent;
                e.color = 0xFFFFFFFF;
                e.size = 0.03f;
                e.format = k.equals("buds-ring") || k.equals("music-plain") ? 1 : 0;
                float x = (i % 2) * 520 + 20, y = (i / 2) * 200 + 20;
                RectF b = k.equals("buds-ring") ? new RectF(x + 170, y, x + 330, y + 160) : new RectF(x, y + 20, x + 480, y + 140);
                if (k.startsWith("buds")) Phone.drawBuds(c, sc, e, b, 1000);
                else Phone.drawMusic(c, sc, e, b, 1000);
                if (k.equals("music")) {
                    int px = sheet.getPixel(Math.round(b.left + b.height() / 2), Math.round(b.centerY()));
                    assertEquals("the cover shows", 0xFF7A3FB8, px);
                }
            }
            save(sheet, "craft-phone-parts");

            // On the home screen: back, play and on are places to tap; play sends a play-or-pause.
            Phone.fakeMusicAllowed = true;
            Phone.fakeSong = song;
            WidgetDesign.liveStamp++;
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            int id = shadowOf(m).createWidget(CustomWidget.class, R.layout.widget_custom);
            WidgetDesign d = WidgetDesign.template(c, java.util.Arrays.asList(WidgetDesign.TEMPLATES).indexOf("Now playing"));
            d.save(c);
            CustomWidget.assign(c, id, d.id);
            View v = Widgets.last.get(id).apply(c, new AppWidgetHostView(c));
            for (int z = 0; z < 4; z++) assertEquals("music zone " + z, View.VISIBLE, v.findViewById(CustomWidget.zoneId(c, z)).getVisibility());
            assertEquals(View.GONE, v.findViewById(CustomWidget.zoneId(c, 4)).getVisibility());
            float dens = c.getResources().getDisplayMetrics().density;
            int w = Math.round(250 * dens), hh = Math.round(125 * dens);
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(hh, View.MeasureSpec.EXACTLY));
            v.layout(0, 0, w, hh);
            Bitmap shot = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(shot));
            save(shot, "widget-music");
            assertEquals("its cover", 0xFF7A3FB8, shot.getPixel(Math.round(w * 0.25f), hh / 2) | 0xFF000000);
            // A tap on play sends the phone's play-or-pause key, which the app playing answers.
            Phone.sent.clear();
            new CustomWidget().onReceive(c, new Intent(c, CustomWidget.class).setAction(CustomWidget.MUSIC).putExtra(CustomWidget.SPOT, Phone.PLAY_PAUSE));
            new CustomWidget().onReceive(c, new Intent(c, CustomWidget.class).setAction(CustomWidget.MUSIC).putExtra(CustomWidget.SPOT, Phone.NEXT));
            assertEquals(java.util.Arrays.asList(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, android.view.KeyEvent.KEYCODE_MEDIA_NEXT), Phone.sent);
            d.delete(c);
            new CustomWidget().onDeleted(c, new int[] {id});
            // Earbuds: tapping opens Bluetooth settings, and the widget looks again each minute.
            WidgetDesign bd = WidgetDesign.template(c, java.util.Arrays.asList(WidgetDesign.TEMPLATES).indexOf("Earbuds battery"));
            assertEquals("Bluetooth settings", WidgetDesign.ACTIONS[bd.elements.get(0).action]);
            assertEquals(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS, CustomWidget.intentFor(c, 12).getAction());
            // Without fakes, nothing is allowed yet and nothing breaks.
            Phone.fakeBuds = null;
            Phone.fakeBluetoothAllowed = null;
            Phone.fakeSong = null;
            Phone.fakeMusicAllowed = null;
            assertTrue(Phone.buds(c).isEmpty());
            assertTrue("music needs no access", Phone.musicAllowed(c));
            assertEquals("Music", Phone.song(c).title);
        } finally {
            Phone.fakeBuds = null;
            Phone.fakeBluetoothAllowed = null;
            Phone.fakeSong = null;
            Phone.fakeMusicAllowed = null;
        }
    }

    /** Play Protect blocks apps from outside the Play Store that declare these, so Voyager must not. */
    @Test
    public void manifestHasNothingPlayProtectBlocks() throws Exception {
        String m = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("AndroidManifest.xml")), java.nio.charset.StandardCharsets.UTF_8);
        for (String no : new String[] {"BIND_NOTIFICATION_LISTENER_SERVICE", "BIND_ACCESSIBILITY_SERVICE", "RECEIVE_SMS", "READ_SMS",
                "SEND_SMS", "READ_CALL_LOG", "android.permission.INTERNET"}) {
            assertTrue(no + " is not asked for", !m.contains(no));
        }
    }

    @Test
    public void liquidGlassBackground() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        // A busy night wallpaper, for the glass to sit on.
        Bitmap home = Bitmap.createBitmap(1200, 640, Bitmap.Config.ARGB_8888);
        Canvas hc = new Canvas(home);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setShader(new android.graphics.LinearGradient(0, 0, 0, 640, 0xFF0B1A3A, 0xFF2D5FB0, android.graphics.Shader.TileMode.CLAMP));
        hc.drawRect(0, 0, 1200, 640, p);
        p.setShader(null);
        java.util.Random r = new java.util.Random(3);
        for (int i = 0; i < 260; i++) {
            p.setColor(r.nextBoolean() ? 0xCCFFFFFF : 0xAA9CC4FF);
            hc.drawCircle(r.nextFloat() * 1200, r.nextFloat() * 640, 1 + r.nextFloat() * (i < 40 ? 22 : 3), p);
        }
        WidgetStyle st = new WidgetStyle();
        st.color = 0xFFDDE6F5;
        st.opacity = 80;
        st.texture = WidgetStyle.SMOOTH;
        st.effects = 0;
        st.turn(WidgetStyle.LIQUID, true);
        assertEquals("clear when turned on", 35, st.opacity);
        assertEquals(WidgetStyle.LIQUID, st.effects);
        assertEquals(WidgetStyle.LIQUID, WidgetStyle.fromJson(st.toJson()).effects);
        float d = c.getResources().getDisplayMetrics().density;
        int[][] boxes = {{40, 40, 260, 260}, {340, 40, 520, 260}, {900, 40, 260, 260}, {40, 360, 520, 240}};
        int[] tints = {0xFFDDE6F5, 0xFFDDE6F5, 0xFF101010, 0xFFF6EFE6};
        for (int i = 0; i < boxes.length; i++) {
            int[] bx = boxes[i];
            st.color = tints[i];
            st.opacity = i == 2 ? 30 : 22;
            Bitmap g = st.background(c, bx[2], bx[3], Math.min(bx[2], bx[3]) * 0.16f);
            hc.drawBitmap(g, bx[0], bx[1], null);
        }
        // The Glass clock template, drawn whole.
        WidgetDesign t = WidgetDesign.template(c, java.util.Arrays.asList(WidgetDesign.TEMPLATES).indexOf("Glass clock"));
        hc.save();
        hc.translate(640, 360);
        t.draw(c, hc, 480, 240, true);
        hc.restore();
        save(home, "widget-liquid-glass");
        // Clear: the wallpaper shows through the middle of the glass; the edge is lit.
        int mid = home.getPixel(150, 150), edge = home.getPixel(40 + 130, 41);
        assertTrue("see-through: " + Integer.toHexString(mid), (mid & 0xFF) > ((mid >> 16) & 0xFF));
        int out = home.getPixel(40 + 130, 30);
        assertTrue("a bright rim: " + Integer.toHexString(edge) + " by " + Integer.toHexString(out), ((edge >> 16) & 0xFF) > ((out >> 16) & 0xFF) + 80);
    }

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
